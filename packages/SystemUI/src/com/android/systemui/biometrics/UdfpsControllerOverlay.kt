/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.biometrics

import android.annotation.SuppressLint
import android.annotation.UiThread
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.biometrics.BiometricRequestConstants.REASON_AUTH_BP
import android.hardware.biometrics.BiometricRequestConstants.REASON_AUTH_KEYGUARD
import android.hardware.biometrics.BiometricRequestConstants.REASON_ENROLL_ENROLLING
import android.hardware.biometrics.BiometricRequestConstants.REASON_ENROLL_FIND_SENSOR
import android.hardware.biometrics.BiometricRequestConstants.RequestReason
import android.hardware.fingerprint.FingerprintSensorProperties.TYPE_UDFPS_ULTRASONIC
import android.hardware.fingerprint.IUdfpsOverlayControllerCallback
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.util.RotationUtils
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.View.OnAttachStateChangeListener
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener
import com.android.app.tracing.coroutines.TrackTracer
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.auth.biometrics.fingerprint.udfps.UdfpsDisplayModeProvider
import com.android.systemui.biometrics.dagger.UdfpsUiThread
import com.android.systemui.biometrics.domain.interactor.UdfpsOverlayInteractor
import com.android.systemui.biometrics.shared.model.UdfpsOverlayParams
import com.android.systemui.biometrics.ui.binder.UdfpsTouchOverlayBinder
import com.android.systemui.biometrics.ui.view.UdfpsTouchOverlay
import com.android.systemui.biometrics.ui.viewmodel.DefaultUdfpsTouchOverlayViewModel
import com.android.systemui.biometrics.ui.viewmodel.DeviceEntryUdfpsTouchOverlayViewModel
import com.android.systemui.biometrics.ui.viewmodel.PromptUdfpsTouchOverlayViewModel
import com.android.systemui.brightness.domain.interactor.BrightnessMirrorShowingInteractor
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.policy.KeyguardStateController
import dagger.Lazy
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

private const val TAG = "UdfpsControllerOverlay"

/**
 * Keeps track of the overlay state and UI resources associated with a single FingerprintService
 * request. This state can persist across configuration changes via the [show] and [hide] methods.
 */
@UiThread
class UdfpsControllerOverlay
constructor(
    private val context: Context,
    private val inflater: LayoutInflater,
    private val windowManager: WindowManager,
    private val accessibilityManager: AccessibilityManager,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val keyguardStateController: KeyguardStateController,
    private var udfpsDisplayModeProvider: UdfpsDisplayModeProvider,
    val requestId: Long,
    @RequestReason val requestReason: Int,
    private val controllerCallback: IUdfpsOverlayControllerCallback,
    private val onTouch: (View, MotionEvent) -> Boolean,
    transitionInteractor: KeyguardTransitionInteractor,
    private val deviceEntryUdfpsTouchOverlayViewModel: Lazy<DeviceEntryUdfpsTouchOverlayViewModel>,
    private val defaultUdfpsTouchOverlayViewModel: Lazy<DefaultUdfpsTouchOverlayViewModel>,
    private val promptUdfpsTouchOverlayViewModel: Lazy<PromptUdfpsTouchOverlayViewModel>,
    private val shadeInteractor: ShadeInteractor,
    private val udfpsOverlayInteractor: UdfpsOverlayInteractor,
    private val powerInteractor: PowerInteractor,
    private val brightnessMirrorShowingInteractor: BrightnessMirrorShowingInteractor,
    @Application private val scope: CoroutineScope,
    sceneInteractor: Lazy<LegacySceneInteractor>,
    // TODO: b/505275270 - Use this handler to move UDFPS window ops off the main thread.
    @UdfpsUiThread private val udfpsUiHandler: Handler,
    @Main private val mainHandler: Handler,
) {
    private val currentStateUpdatedToOffAodDozingOrDreaming: Flow<Unit> =
        merge(
            transitionInteractor.currentKeyguardState
                .filter {
                    it == KeyguardState.OFF ||
                        it == KeyguardState.AOD ||
                        it == KeyguardState.DOZING ||
                        it == KeyguardState.DREAMING
                }
                .map {}, // map to Unit
            if (SceneContainerFlag.isEnabled) {
                sceneInteractor
                    .get()
                    .currentScene
                    .filter { it == Scenes.Dream }
                    .map {} // map to Unit
            } else {
                emptyFlow()
            },
        )

    private var listenForCurrentKeyguardState: Job? = null
    private var addViewRunnable: Runnable? = null
    private var overlayTouchView: UdfpsTouchOverlay? = null

    private val udfpsTracer = TrackTracer("Udfps")
    private var addViewTraceCloseable: Closeable? = null

    /**
     * Get the current UDFPS overlay touch view
     *
     * @return The view, when [isShowing], else null
     */
    fun getTouchOverlay(): View? {
        return overlayTouchView
    }

    private var overlayParams: UdfpsOverlayParams = UdfpsOverlayParams()
    private var sensorBounds: Rect = Rect()

    private var overlayTouchListener: TouchExplorationStateChangeListener? = null
    private var overlayAttachStateListener: OnAttachStateChangeListener? = null

    private val useFrameworkDimming = context.resources.getBoolean(
        com.android.systemui.res.R.bool.config_udfpsFrameworkDimming
    )

    private val udfpsHelper: UdfpsHelper? = if (useFrameworkDimming) {
        UdfpsHelper(context, windowManager, shadeInteractor, requestReason,
                brightnessMirrorShowingInteractor)
    } else {
        null
    }

    private val coreLayoutParams =
        WindowManager.LayoutParams(
                WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL,
                0 /* flags set in computeLayoutParams() */,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                title = TAG
                fitInsetsTypes = 0
                gravity = android.view.Gravity.TOP or android.view.Gravity.LEFT
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                flags = Utils.FINGERPRINT_OVERLAY_LAYOUT_PARAM_FLAGS
                privateFlags =
                    WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY or
                        WindowManager.LayoutParams.PRIVATE_FLAG_EXCLUDE_FROM_SCREEN_MAGNIFICATION
                // Avoid announcing window title.
                accessibilityTitle = " "
                inputFeatures = WindowManager.LayoutParams.INPUT_FEATURE_SPY
            }

    /** If the overlay is currently showing. */
    val isShowing: Boolean
        get() = getTouchOverlay() != null

    /** Opposite of [isShowing]. */
    val isHiding: Boolean
        get() = getTouchOverlay() == null

    private var touchExplorationEnabled = false

    fun show(params: UdfpsOverlayParams): Boolean {
        return show(params, null)
    }

    private fun setHandleTouchesDisregardingUdfpsOverlayViewLifecycle(): Boolean {
        return overlayParams.sensorType == TYPE_UDFPS_ULTRASONIC
    }

    /** Show the overlay or return false and do nothing if it is already showing. */
    @SuppressLint("ClickableViewAccessibility")
    fun show(params: UdfpsOverlayParams, attachListener: OnAttachStateChangeListener?): Boolean {
        if (getTouchOverlay() == null) {
            overlayParams = params
            overlayAttachStateListener = attachListener
            sensorBounds = Rect(params.sensorBounds)
            var udfpsTouchForwarder: UdfpsOverlayInteractor? = udfpsOverlayInteractor
            if (setHandleTouchesDisregardingUdfpsOverlayViewLifecycle()) {
                // don't use the overlayTouchView to handle the lifecycle of forwarding
                // shouldHandleTouches to the HAL
                udfpsTouchForwarder = null
                when (requestReason) {
                    REASON_AUTH_KEYGUARD ->
                        udfpsOverlayInteractor.setTouchHandlingViewModel(
                            deviceEntryUdfpsTouchOverlayViewModel.get()
                        )
                    REASON_AUTH_BP ->
                        udfpsOverlayInteractor.setTouchHandlingViewModel(
                            promptUdfpsTouchOverlayViewModel.get()
                        )
                    else ->
                        udfpsOverlayInteractor.setTouchHandlingViewModel(
                            defaultUdfpsTouchOverlayViewModel.get()
                        )
                }
            }
            try {
                overlayTouchView =
                    (inflater.inflate(R.layout.udfps_touch_overlay, null, false)
                            as UdfpsTouchOverlay)
                        .apply {
                            setUdfpsDisplayModeProvider(udfpsDisplayModeProvider)
                            // This view overlaps the sensor area
                            // prevent it from being selectable during a11y
                            if (requestReason.isImportantForAccessibility()) {
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            }

                            overlayAttachStateListener?.let { addOnAttachStateChangeListener(it) }
                            addViewNowOrLater(this, null)
                            when (requestReason) {
                                REASON_AUTH_KEYGUARD ->
                                    UdfpsTouchOverlayBinder.bind(
                                        view = this,
                                        viewModel = deviceEntryUdfpsTouchOverlayViewModel.get(),
                                        udfpsOverlayInteractor = udfpsTouchForwarder,
                                        udfpsUiHandler = udfpsUiHandler,
                                    )
                                REASON_AUTH_BP ->
                                    UdfpsTouchOverlayBinder.bind(
                                        view = this,
                                        viewModel = promptUdfpsTouchOverlayViewModel.get(),
                                        udfpsOverlayInteractor = udfpsTouchForwarder,
                                        udfpsUiHandler = udfpsUiHandler,
                                    )
                                else ->
                                    UdfpsTouchOverlayBinder.bind(
                                        view = this,
                                        viewModel = defaultUdfpsTouchOverlayViewModel.get(),
                                        udfpsOverlayInteractor = udfpsTouchForwarder,
                                        udfpsUiHandler = udfpsUiHandler,
                                    )
                            }
                            sensorRect = sensorBounds
                        }

                getTouchOverlay()?.apply {
                    touchExplorationEnabled = accessibilityManager.isTouchExplorationEnabled
                    overlayTouchListener = TouchExplorationStateChangeListener {
                        if (accessibilityManager.isTouchExplorationEnabled) {
                            setOnHoverListener { v, event -> wrapOnTouch(v, event) }
                            setOnTouchListener(null)
                            touchExplorationEnabled = true
                        } else {
                            setOnHoverListener(null)
                            setOnTouchListener { v, event -> wrapOnTouch(v, event) }
                            touchExplorationEnabled = false
                        }
                    }
                    accessibilityManager.addTouchExplorationStateChangeListener(
                        overlayTouchListener!!
                    )
                    overlayTouchListener?.onTouchExplorationStateChanged(true)
                }
            } catch (e: RuntimeException) {
                Log.e(TAG, "showUdfpsOverlay | failed to add window", e)
            }
            return true
        }

        Log.d(TAG, "showUdfpsOverlay | the overlay is already showing")
        return false
    }

    private fun addViewNowOrLater(view: View, animation: UdfpsAnimationViewController<*>?) {
        udfpsHelper?.addDimLayer()
        addViewRunnable =
            kotlinx.coroutines.Runnable {
                addViewTraceCloseable = udfpsTracer.traceAsyncBegin("addView")
                if (Build.IS_DEBUGGABLE) {
                    Log.d(TAG, "adding view=$view")
                }
                windowManager.addView(view, coreLayoutParams.updateDimensions(animation))
            }
        if (powerInteractor.detailedWakefulness.value.isAwake()) {
            // Device is awake, so we add the view immediately.
            addViewIfPending()
        } else {
            listenForCurrentKeyguardState?.cancel()
            listenForCurrentKeyguardState =
                scope.launch {
                    currentStateUpdatedToOffAodDozingOrDreaming.collect { addViewIfPending() }
                }
        }
    }

    private fun addViewIfPending() {
        addViewRunnable?.let { runnable ->
            listenForCurrentKeyguardState?.cancel()
            if (UdfpsDedicatedWindowThread.isEnabled) {
                udfpsUiHandler.post(runnable)
            } else {
                runnable.run()
            }
        }
        addViewRunnable = null
    }

    fun updateOverlayParams(updatedOverlayParams: UdfpsOverlayParams) {
        overlayParams = updatedOverlayParams
        sensorBounds = Rect(updatedOverlayParams.sensorBounds)
        overlayTouchView?.sensorRect = sensorBounds
        getTouchOverlay()?.let { view ->
            if (addViewRunnable == null) {
                // Only updateViewLayout if there's no pending view to add to WM.
                // If there is a pending view, that means the view hasn't been added yet so there's
                // no need to update any layouts. Instead the correct params will be used when the
                // view is eventually added.
                if (UdfpsDedicatedWindowThread.isEnabled) {
                    udfpsUiHandler.post {
                        windowManager.updateViewLayout(
                            view,
                            coreLayoutParams.updateDimensions(null),
                        )
                    }
                } else {
                    windowManager.updateViewLayout(view, coreLayoutParams.updateDimensions(null))
                }
            }
        }
    }

    /** Hide the overlay or return false and do nothing if it is already hidden. */
    fun hide(): Boolean {
        val wasShowing = isShowing
        Log.d(TAG, "hideUdfpsControllerOverlay wasShowing=$wasShowing")
        overlayTouchView?.apply {
            if (isDisplayConfigured) {
                unconfigureDisplay()
            }
        }
        udfpsOverlayInteractor.stopHandlingTouches()
        udfpsDisplayModeProvider.disable(null)
        if (wasShowing) {
            udfpsHelper?.removeDimLayer()
        }
        val touchListenerToRemove = overlayTouchListener
        getTouchOverlay()?.let { view ->
            if (UdfpsDedicatedWindowThread.isEnabled) {
                udfpsUiHandler.post { removeViewAndCleanUp(view, touchListenerToRemove) }
            } else {
                removeViewAndCleanUp(view)
            }
        }

        overlayTouchView = null
        overlayTouchListener = null
        listenForCurrentKeyguardState?.cancel()

        return wasShowing
    }

    /** Cancel this request. */
    fun cancel() {
        try {
            controllerCallback.onUserCanceled()
        } catch (e: RemoteException) {
            Log.e(TAG, "Remote exception", e)
        }
    }

    /** Checks if the id is relevant for this overlay. */
    fun matchesRequestId(id: Long): Boolean = requestId == -1L || requestId == id

    private fun WindowManager.LayoutParams.updateDimensions(
        animation: UdfpsAnimationViewController<*>?
    ): WindowManager.LayoutParams {
        val paddingX = animation?.paddingX ?: 0
        val paddingY = animation?.paddingY ?: 0

        val isEnrollmentOrBiometricPrompt =
            when (requestReason) {
                REASON_ENROLL_FIND_SENSOR,
                REASON_ENROLL_ENROLLING,
                REASON_AUTH_BP -> true
                else -> false
            }

        // Use expanded overlay unless touchExploration enabled and enrollment or BiometricPrompt
        // flow is active
        var rotatedBounds =
            if (accessibilityManager.isTouchExplorationEnabled && isEnrollmentOrBiometricPrompt) {
                Rect(overlayParams.sensorBounds)
            } else {
                Rect(0, 0, overlayParams.naturalDisplayWidth, overlayParams.naturalDisplayHeight)
            }

        val rot = overlayParams.rotation
        if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
            if (!shouldRotate()) {
                Log.v(
                    TAG,
                    "Skip rotating UDFPS bounds " +
                        Surface.rotationToString(rot) +
                        " animation=$animation" +
                        " isGoingToSleep=${keyguardUpdateMonitor.isGoingToSleep}" +
                        " isOccluded=${keyguardStateController.isOccluded}",
                )
            } else {
                Log.v(TAG, "Rotate UDFPS bounds " + Surface.rotationToString(rot))
                RotationUtils.rotateBounds(
                    rotatedBounds,
                    overlayParams.naturalDisplayWidth,
                    overlayParams.naturalDisplayHeight,
                    rot,
                )

                RotationUtils.rotateBounds(
                    sensorBounds,
                    overlayParams.naturalDisplayWidth,
                    overlayParams.naturalDisplayHeight,
                    rot,
                )
            }
        }

        x = rotatedBounds.left - paddingX
        y = rotatedBounds.top - paddingY
        height = rotatedBounds.height() + 2 * paddingX
        width = rotatedBounds.width() + 2 * paddingY

        return this
    }

    private fun removeViewAndCleanUp(
        view: View,
        touchListener: TouchExplorationStateChangeListener? = overlayTouchListener,
    ) {
        if (view.parent != null) {
            if (Build.IS_DEBUGGABLE) {
                Log.d(TAG, "removing view=$view")
            }
            windowManager.removeView(view)
        }
        addViewTraceCloseable?.close()
        addViewTraceCloseable = null
        view.setOnTouchListener(null)
        view.setOnHoverListener(null)
        overlayAttachStateListener?.let { view.removeOnAttachStateChangeListener(it) }
        touchListener?.let {
            accessibilityManager.removeTouchExplorationStateChangeListener(it)
        }
    }

    private fun shouldRotate(): Boolean {
        if (!keyguardStateController.isShowing) {
            // always rotate view if we're not on the keyguard
            return true
        }

        // The keyguard can rotate too; keep its touch overlay aligned with the display.
        // Avoid changing orientation during the transition to sleep.
        return !keyguardUpdateMonitor.isGoingToSleep
    }

    private fun assertIsUdfpsUiThread() {
        if (UdfpsDedicatedWindowThread.isEnabled) {
            check(android.os.Looper.myLooper() == udfpsUiHandler.looper) {
                "Must be called on UdfpsUiThread"
            }
        }
    }

    private fun wrapOnTouch(v: View, event: MotionEvent): Boolean {
        assertIsUdfpsUiThread()
        if (UdfpsDedicatedWindowThread.isEnabled) {
            val copy = MotionEvent.obtain(event)
            mainHandler.post {
                onTouch(v, copy)
                copy.recycle()
            }
            return true
        } else {
            return onTouch(v, event)
        }
    }
}

@RequestReason
private fun Int.isImportantForAccessibility() =
    this == REASON_ENROLL_FIND_SENSOR || this == REASON_ENROLL_ENROLLING || this == REASON_AUTH_BP
