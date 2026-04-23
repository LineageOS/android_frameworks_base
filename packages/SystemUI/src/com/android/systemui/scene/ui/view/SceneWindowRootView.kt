package com.android.systemui.scene.ui.view

import android.content.Context
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.collection.buildIntSet
import androidx.collection.intSetOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.android.systemui.Flags
import com.android.systemui.Flags.blackScreenOnSceneContainerStartFix
import com.android.systemui.keyguard.ui.viewmodel.AuthRippleScrimViewModel
import com.android.systemui.scene.shared.model.SceneContainerConfig
import com.android.systemui.scene.shared.model.SceneDataSourceDelegator
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.scene.ui.composable.Scene
import com.android.systemui.scene.ui.viewmodel.SceneContainerViewModel
import com.android.systemui.shade.TouchLogger
import com.android.systemui.statusbar.notification.stack.ui.view.SharedNotificationContainer
import com.android.systemui.statusbar.phone.ui.TintedIconManager

/** A root view of the main SysUI window that supports scenes. */
class SceneWindowRootView(context: Context, attrs: AttributeSet?) : WindowRootView(context, attrs) {

    private var motionEventHandler: SceneContainerViewModel.MotionEventHandler? = null
    // TODO(b/298525212): remove once Compose exposes window inset bounds.
    private val windowInsets: MutableState<WindowInsets?> = mutableStateOf(null)

    /** The set of pointer IDs that are considered valid for the current gesture. */
    private var validPointerIds = intSetOf()

    /** Flag indicating that a pointer anomaly (unexpected DOWN) was detected. */
    private var pointerAnomalyDetected = false

    fun init(
        viewModelFactory: SceneContainerViewModel.Factory,
        containerConfig: SceneContainerConfig,
        sharedNotificationContainer: SharedNotificationContainer,
        scenes: Set<Scene>,
        overlays: Set<Overlay>,
        layoutInsetController: LayoutInsetsController,
        sceneDataSourceDelegator: SceneDataSourceDelegator,
        sceneJankMonitorFactory: SceneJankMonitor.Factory,
        sceneTransitionLatencyMonitor: SceneTransitionLatencyMonitor,
        windowRootViewKeyEventHandler: WindowRootViewKeyEventHandler,
        tintedIconManagerFactory: TintedIconManager.Factory,
        authRippleViewModelFactory: AuthRippleScrimViewModel.Factory,
    ) {
        if (blackScreenOnSceneContainerStartFix()) {
            super.setVisibility(View.INVISIBLE)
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
            return true
        }

        motionEventHandler?.onMotionEvent(ev)
        return super.dispatchTouchEvent(ev).also {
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
     */
    private fun isValidEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked

        val pointerIds = buildIntSet {
            (0 until ev.pointerCount).forEach { add(ev.getPointerId(it)) }
        }

        if (action == MotionEvent.ACTION_DOWN && validPointerIds.isNotEmpty()) {
            Log.w(
                TAG,
                "Detect anomaly: new DOWN while gesture in progress. " +
                    "pointerIds: $pointerIds validPointerIds: $validPointerIds",
            )
            pointerAnomalyDetected = true
            return false
        }

        // Filter only if anomaly was detected.
        if (pointerAnomalyDetected && !pointerIds.any { it in validPointerIds }) {
            // Drop events not containing the whitelisted pointers.
            return false
        }

        // Now we have valid pointers.

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            // Reset tracking on complete release.
            validPointerIds = intSetOf()
            pointerAnomalyDetected = false
        } else {
            // Tracking current pointers.
            validPointerIds = pointerIds
        }

        return true
    }

    companion object {
        private const val TAG = "SceneWindowRootView"
    }
}
