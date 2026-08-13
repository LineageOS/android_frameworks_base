package com.android.systemui.scene.ui.view

import android.content.Context
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.collection.MutableIntSet
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.android.systemui.Flags
import com.android.systemui.Flags.blackScreenOnSceneContainerStartFix
import com.android.systemui.keyguard.ui.viewmodel.AuthRippleScrimViewModel
import com.android.systemui.scene.shared.model.SceneContainerConfig
import com.android.systemui.scene.shared.model.SceneDataSourceDelegator
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.scene.ui.composable.Scene
import com.android.systemui.scene.ui.viewmodel.SceneContainerViewModel
import com.android.systemui.shade.TouchLogger
import com.android.systemui.statusbar.notification.stack.ui.view.SharedNotificationContainer
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.SharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.phone.ui.TintedIconManager
import com.android.tunable.TunableRegistry
import kotlin.coroutines.CoroutineContext

/** A root view of the main SysUI window that supports scenes. */
class SceneWindowRootView(context: Context, attrs: AttributeSet?) : WindowRootView(context, attrs) {

    private var motionEventHandler: SceneContainerViewModel.MotionEventHandler? = null
    // TODO(b/298525212): remove once Compose exposes window inset bounds.
    private val windowInsets: MutableState<WindowInsets?> = mutableStateOf(null)

    /** The set of pointer IDs that are considered valid for the current gesture session. */
    private val validPointerIds = MutableIntSet()

    /** Stores the handled state of the last valid motion event. */
    private var wasLastValidEventHandled = false

    override lateinit var composeCoroutineContext: CoroutineContext
        private set

    fun init(
        composeCoroutineContext: CoroutineContext,
        viewModelFactory: SceneContainerViewModel.Factory,
        containerConfig: SceneContainerConfig,
        sharedNotificationContainer: SharedNotificationContainer,
        sharedNotificationContainerBinderNotifier: SharedNotificationContainerBinderNotifier,
        scenes: Set<Scene>,
        overlays: Set<Overlay>,
        layoutInsetController: LayoutInsetsController,
        sceneDataSourceDelegator: SceneDataSourceDelegator,
        sceneJankMonitorFactory: SceneJankMonitor.Factory,
        sceneTransitionLatencyMonitor: SceneTransitionLatencyMonitor,
        windowRootViewKeyEventHandler: WindowRootViewKeyEventHandler,
        tintedIconManagerFactory: TintedIconManager.Factory,
        authRippleViewModelFactory: AuthRippleScrimViewModel.Factory,
        tunableRegistry: TunableRegistry,
    ) {
        this.composeCoroutineContext = composeCoroutineContext
        if (blackScreenOnSceneContainerStartFix()) {
            val isInitiallyVisible = containerConfig.initialSceneKey != Scenes.Gone
            super.setVisibility(if (isInitiallyVisible) View.VISIBLE else View.INVISIBLE)
        }
        setLayoutInsetsController(layoutInsetController)
        SceneWindowRootViewBinder.bind(
            view = this@SceneWindowRootView,
            viewModelFactory = viewModelFactory,
            motionEventHandlerReceiver = { motionEventHandler ->
                this.motionEventHandler = motionEventHandler
            },
            windowInsets = windowInsets,
            containerConfig = containerConfig,
            sharedNotificationContainer = sharedNotificationContainer,
            sharedNotificationContainerBinderNotifier = sharedNotificationContainerBinderNotifier,
            scenes = scenes,
            overlays = overlays,
            onVisibilityChangedInternal = { isVisible ->
                super.setVisibility(if (isVisible) View.VISIBLE else View.INVISIBLE)
            },
            dataSourceDelegator = sceneDataSourceDelegator,
            sceneJankMonitorFactory = sceneJankMonitorFactory,
            sceneTransitionLatencyMonitor = sceneTransitionLatencyMonitor,
            tintedIconManagerFactory = tintedIconManagerFactory,
            authRippleViewModelFactory = authRippleViewModelFactory,
            tunableRegistry = tunableRegistry,
        )
        setWindowRootViewKeyEventHandler(windowRootViewKeyEventHandler)
    }

    override fun setVisibility(visibility: Int) {
        // Do nothing. We don't want external callers to invoke this. Instead, we drive our own
        // visibility from our view-binder.
    }

    // TODO(b/298525212): remove once Compose exposes window inset bounds.
    override fun onApplyWindowInsets(windowInsets: WindowInsets): WindowInsets {
        this.windowInsets.value = windowInsets
        return windowInsets
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (Flags.sceneFilterMultipleTouchStreams() && !isValidEvent(ev)) {
            // Return the handled state of the last valid event to ensure the system continues to
            // route the gesture to this window.
            return wasLastValidEventHandled
        }

        motionEventHandler?.onMotionEvent(ev)
        return super.dispatchTouchEvent(ev).also {
            // Save the handled state to use if subsequent events are dropped.
            wasLastValidEventHandled = it
            TouchLogger.logDispatchTouch(TAG, ev, it)
            motionEventHandler?.onMotionEventComplete()
        }
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        event?.let { motionEventHandler?.onEmptySpaceMotionEvent(it) }
        return super.onTouchEvent(event)
    }

    /**
     * Workaround for b/496512353: Drop unexpected streams during gesture handoff. Handover from
     * Launcher can cause a second finger to arrive as a new ACTION_DOWN, breaking Compose's stream
     * expectation.
     *
     * Assumptions:
     * 1. A pointer ID will always be dispatched from the same stream.
     * 2. We will always receive a valid stream of events per pointer (DOWN + optional
     *    POINTER_DOWN + ... + UP).
     */
    private fun isValidEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked

        // ACTION_OUTSIDE events are delivered when a touch occurs outside the window bounds.
        // We need to allow them to pass through to handle dismissal of overlays.
        if (action == MotionEvent.ACTION_OUTSIDE) {
            return true
        }

        // Handle gestures that just started.
        if (action == MotionEvent.ACTION_DOWN) {
            val pointerId = ev.getPointerId(ev.actionIndex)

            if (validPointerIds.isEmpty()) {
                // First pointer in a clean state starts the valid gesture.
                validPointerIds.add(pointerId)
                return true
            } else if (!validPointerIds.contains(pointerId)) {
                Log.w(TAG, "Reset tracking. Pointer $pointerId, was not in $validPointerIds")
                validPointerIds.clear()
                validPointerIds.add(pointerId)
                return true
            } else {
                Log.w(TAG, "Dropping duplicate DOWN for pointer $pointerId")
                return false
            }
        }

        val hasValidPointer =
            (0 until ev.pointerCount).any { ev.getPointerId(it) in validPointerIds }
        if (!hasValidPointer) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                Log.w(TAG, "Stopped a multiple gesture streams")
            }

            return false
        }

        // Any event reaching here is guaranteed to be part of the valid stream.

        when (action) {
            MotionEvent.ACTION_POINTER_UP -> {
                validPointerIds.remove(ev.getPointerId(ev.actionIndex))
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                validPointerIds.add(ev.getPointerId(ev.actionIndex))
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                validPointerIds.clear()
            }
        }

        return true
    }

    companion object {
        private const val TAG = "SceneWindowRootView"
    }
}
