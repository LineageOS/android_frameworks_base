/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.biometrics.ui.binder

import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.IBinder
import android.util.Log
import android.util.TypedValue
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.VisibleForTesting
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.biometrics.domain.interactor.BiometricPromptView
import com.android.systemui.biometrics.ui.PromptPosition
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.utils.windowmanager.WindowManagerUtils
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private const val RETRY_HOST_TOKEN_CHECK_DELAY_MS = 15L
private const val TAG = "EmbeddedSurfaceViewBinder"

object EmbeddedSurfaceViewBinder {
    internal const val FALLBACK_BUTTON_BAR_WIDTH_DP = 120
    internal const val FALLBACK_BUTTON_BAR_HEIGHT_DP = 56
    internal const val INDICATOR_MESSAGE_HEIGHT_DP = 24
    internal const val BIOMETRIC_FLOW_TOTAL_VERTICAL_SPACING = 3
    internal const val PANEL_BOTTOM_SAFETY_MARGIN_DP = 16
    internal const val DESKTOP_WINDOW_HORIZONTAL_PADDING_DP = 24
    internal const val DEFAULT_LARGE_SCREEN_PROMPT_HEIGHT_DP = 340
    internal const val DEFAULT_PROMPT_HEIGHT_DP = 260
    private const val MAX_TASKS_TO_QUERY = 10

    var currentSurfacePackage: SurfaceControlViewHost.SurfacePackage? = null

    /** Returns the bounds of the launching window in desktop mode for the requesting package. */
    @JvmStatic
    @JvmOverloads
    fun getDesktopLaunchingWindowBounds(
        context: Context,
        opPackageName: String? = null,
        activityTaskManager: ActivityTaskManager = ActivityTaskManager.getInstance(),
    ): Rect? {
        if (opPackageName.isNullOrEmpty()) {
            return null
        }
        return try {
            val tasks = activityTaskManager.getTasks(MAX_TASKS_TO_QUERY)
            val task =
                tasks?.firstOrNull {
                    it.topActivity?.packageName == opPackageName &&
                        it.configuration.windowConfiguration.windowingMode ==
                            WindowConfiguration.WINDOWING_MODE_FREEFORM
                } ?: tasks?.firstOrNull { it.topActivity?.packageName == opPackageName }
            val appBounds = task?.configuration?.windowConfiguration?.appBounds
            if (appBounds != null && !appBounds.isEmpty) {
                appBounds
            } else {
                val bounds = task?.configuration?.windowConfiguration?.bounds
                if (bounds != null && !bounds.isEmpty) bounds else null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting desktop launching window bounds", e)
            null
        }
    }

    /** For use in screenshot tests to setup the ViewOutlineProvider on [surfaceView]. */
    @VisibleForTesting
    fun setupOutlineProvider(
        biometricView: View,
        surfaceView: SurfaceView,
        viewModel: PromptViewModel,
        coroutineScope: CoroutineScope,
    ) {
        var currentIsDelayed = false
        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.isAuthenticationDelayed.collect {
                currentIsDelayed = it
                surfaceView.invalidateOutline()
            }
        }
        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.position.collect { surfaceView.invalidateOutline() }
        }
        setupOutlineProvider(
            biometricView,
            surfaceView,
            positionProvider = { viewModel.position.value },
            isDelayedProvider = { currentIsDelayed },
        )
    }

    private fun setupOutlineProvider(
        biometricView: View,
        surfaceView: SurfaceView,
        positionProvider: () -> PromptPosition = { PromptPosition.Center },
        isDelayedProvider: () -> Boolean = { false },
    ) {
        val cornerRadiusPx =
            surfaceView.resources.getDimensionPixelSize(R.dimen.biometric_dialog_corner_size)

        val panel = biometricView.findViewById<View>(R.id.panel)
        surfaceView.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val currentPosition = positionProvider()
                    val currentIsDelayed = isDelayedProvider()
                    val panelBounds = computeRelativePanelBounds(panel, view)
                    val isLargeScreen = view.resources.configuration.smallestScreenWidthDp >= 600
                    val clipRect =
                        if (
                            !isLargeScreen &&
                                currentPosition == PromptPosition.Left &&
                                view is SurfaceView
                        ) {
                            updateSurfaceClipping(
                                biometricView,
                                view,
                                currentPosition,
                                currentIsDelayed,
                            )
                        } else {
                            null
                        }
                    val isTwoPaneLandscape =
                        currentPosition == PromptPosition.Right ||
                            currentPosition == PromptPosition.Left
                    val (localLeft, localRight) =
                        if (clipRect != null) {
                            Pair(clipRect.left, clipRect.right)
                        } else if (isTwoPaneLandscape) {
                            Pair(0, view.width)
                        } else {
                            Pair(panelBounds.localLeft, panelBounds.localRight)
                        }
                    val localTop = if (isTwoPaneLandscape) 0 else panelBounds.localTop
                    val localBottom =
                        if (isTwoPaneLandscape) view.height else panelBounds.localBottom

                    if (
                        view.width <= 0 ||
                            view.height <= 0 ||
                            localRight <= localLeft ||
                            localBottom <= localTop
                    ) {
                        outline.setEmpty()
                        if (!isLargeScreen && currentPosition == PromptPosition.Left) {
                            (view as? SurfaceView)?.clipBounds = null
                        }
                        return
                    }

                    when (currentPosition) {
                        PromptPosition.Center -> {
                            val isDesktop =
                                biometricView.context.packageManager.hasSystemFeature(
                                    PackageManager.FEATURE_PC
                                )
                            outline.setRoundRect(
                                localLeft,
                                localTop,
                                localRight,
                                if (isDesktop) localBottom + cornerRadiusPx else localBottom,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                        PromptPosition.Right -> {
                            outline.setRoundRect(
                                localLeft,
                                localTop,
                                localRight + cornerRadiusPx,
                                localBottom,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                        PromptPosition.Left -> {
                            outline.setRoundRect(
                                localLeft - cornerRadiusPx,
                                localTop,
                                localRight,
                                localBottom,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                        PromptPosition.Bottom,
                        PromptPosition.Top -> {
                            // Top-left and top-right corners are rounded
                            outline.setRoundRect(
                                localLeft,
                                localTop,
                                localRight,
                                localBottom + cornerRadiusPx,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                    }
                }
            }
        surfaceView.clipToOutline = true
    }

    /** Binds state for the new Embedded SurfaceView container. */
    @JvmStatic
    fun bind(
        biometricView: View,
        surfaceView: SurfaceView,
        viewModel: PromptViewModel,
        listener: HostTokenReadyListener,
    ) {
        var activeSurfacePackage: SurfaceControlViewHost.SurfacePackage? = null
        var attachedPackage: SurfaceControlViewHost.SurfacePackage? = null
        var currentPromptView = BiometricPromptView.BIOMETRIC
        var currentIsDelayed = false

        surfaceView.setZOrderOnTop(true)
        surfaceView.holder.setFormat(PixelFormat.TRANSLUCENT)
        surfaceView.setEnableSurfaceClipping(true)
        setupOutlineProvider(
            biometricView,
            surfaceView,
            positionProvider = { viewModel.position.value },
            isDelayedProvider = { currentIsDelayed },
        )
        surfaceView.isFocusable = false
        surfaceView.isFocusableInTouchMode = false
        surfaceView.isClickable = false
        surfaceView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        surfaceView.isAccessibilityHierarchyEmbeddingEnabled = true

        fun tryAttachChildSurfacePackage(surfacePackage: SurfaceControlViewHost.SurfacePackage?) {
            if (surfacePackage == null) {
                if (attachedPackage != null) {
                    surfaceView.clearChildSurfacePackage()
                    attachedPackage = null
                }
                return
            }

            if (currentPromptView != BiometricPromptView.BIOMETRIC) {
                return
            }

            val isScValid =
                try {
                    (surfacePackage.surfaceControl as SurfaceControl?)?.isValid == true
                } catch (e: Throwable) {
                    false
                }
            if (!isScValid) {
                return
            }

            if (
                attachedPackage === surfacePackage ||
                    surfaceView.childSurfacePackage === surfacePackage
            ) {
                attachedPackage = surfacePackage
                return
            }

            val isSurfaceValid = surfaceView.holder.surface.isValid
            if (isSurfaceValid) {
                try {
                    surfaceView.setChildSurfacePackage(surfacePackage)
                    attachedPackage = surfacePackage
                    surfaceView.requestLayout()
                    surfaceView.invalidate()
                    surfaceView.invalidateOutline()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to setChildSurfacePackage", e)
                }
            }
        }

        surfaceView.addOnLayoutChangeListener {
            _,
            left,
            top,
            right,
            bottom,
            oldLeft,
            oldTop,
            oldRight,
            oldBottom ->
            if (activeSurfacePackage != null && attachedPackage !== activeSurfacePackage) {
                tryAttachChildSurfacePackage(activeSurfacePackage)
            }
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                surfaceView.invalidateOutline()
                surfaceView.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            }
        }

        biometricView.addOnLayoutChangeListener {
            _,
            left,
            top,
            right,
            bottom,
            oldLeft,
            oldTop,
            oldRight,
            oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                surfaceView.invalidateOutline()
            }
        }

        surfaceView.repeatWhenAttached {
            var lastSentWidth = -1
            var lastSentHeight = -1
            var lastSentRotation = -1
            var lastSentIsDelayed: Boolean? = null
            fun resetTracking() {
                lastSentWidth = -1
                lastSentHeight = -1
                lastSentRotation = -1
                lastSentIsDelayed = null
            }

            fun attachActivePackage() {
                tryAttachChildSurfacePackage(activeSurfacePackage)
            }

            surfaceView.holder.addCallback(
                object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        resetTracking()
                        attachActivePackage()
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder,
                        format: Int,
                        w: Int,
                        h: Int,
                    ) {
                        attachActivePackage()
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        resetTracking()
                    }
                }
            )

            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                            viewModel.position,
                            viewModel.currentView,
                            viewModel.surfaceViewLayoutParams,
                            viewModel.surfacePackage,
                            viewModel.isAuthenticationDelayed,
                            ::EmbeddedLayoutInfo,
                        )
                        .collectLatest { layoutInfo ->
                            val (_, currentView, _, surfacePackage, isDelayed) = layoutInfo
                            currentPromptView = currentView
                            currentIsDelayed = isDelayed
                            activeSurfacePackage = surfacePackage
                            currentSurfacePackage = surfacePackage
                            surfaceView.invalidateOutline()

                            if (
                                currentView == BiometricPromptView.BIOMETRIC &&
                                    surfacePackage != null
                            ) {
                                surfaceView.visibility = View.VISIBLE
                                surfaceView.alpha =
                                    (biometricView.parent as? View)?.alpha ?: biometricView.alpha
                                tryAttachChildSurfacePackage(surfacePackage)
                            } else {
                                surfaceView.visibility = View.INVISIBLE
                                if (surfacePackage == null) {
                                    currentSurfacePackage = null
                                    tryAttachChildSurfacePackage(null)
                                }
                            }
                        }
                }

                val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                    val (maxWidth, maxHeight) =
                        calculateAvailableDimensions(
                            biometricView,
                            currentIsDelayed,
                            viewModel.opPackageName.value,
                        )

                    if (maxWidth <= 0 || maxHeight <= 0) {
                        return@OnGlobalLayoutListener
                    }

                    if (
                        currentPromptView == BiometricPromptView.BIOMETRIC &&
                            activeSurfacePackage != null
                    ) {
                        surfaceView.visibility = View.VISIBLE
                        surfaceView.alpha =
                            (biometricView.parent as? View)?.alpha ?: biometricView.alpha
                        tryAttachChildSurfacePackage(activeSurfacePackage)
                    }

                    val rotation = surfaceView.context.display?.rotation ?: Surface.ROTATION_0
                    // Report to SystemServer only if the available bounds or delayed state changed
                    if (
                        maxWidth != lastSentWidth ||
                            maxHeight != lastSentHeight ||
                            rotation != lastSentRotation ||
                            currentIsDelayed != lastSentIsDelayed
                    ) {
                        lastSentWidth = maxWidth
                        lastSentHeight = maxHeight
                        lastSentRotation = rotation
                        lastSentIsDelayed = currentIsDelayed

                        launch {
                            val hostToken = surfaceView.awaitHostToken()
                            listener.onHostTokenReady(hostToken, maxWidth, maxHeight)
                        }
                    }
                }

                biometricView.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)

                launch {
                    try {
                        awaitCancellation()
                    } finally {
                        biometricView.viewTreeObserver.removeOnGlobalLayoutListener(
                            globalLayoutListener
                        )
                    }
                }
            }
        }
    }

    private fun measureButtonWithSpacing(button: View, buttonBar: View?): Int {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        button.measure(widthSpec, heightSpec)
        val padding = (buttonBar?.paddingStart ?: 0) + (buttonBar?.paddingEnd ?: 0)
        val margin =
            (button.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
                it.marginStart + it.marginEnd
            } ?: 0
        return button.measuredWidth + padding + margin
    }

    fun getDelayedButtonBarWidth(buttonBar: View?, pxToDp: Float): Int {
        val delayedAuthButton = buttonBar?.findViewById<View>(R.id.button_delayed_auth)
        if (delayedAuthButton != null) {
            val measured = measureButtonWithSpacing(delayedAuthButton, buttonBar)
            if (measured > 0) {
                return measured
            }
        }
        val negativeButton =
            buttonBar?.findViewById<View>(R.id.button_negative)
                ?: buttonBar?.findViewById<View>(R.id.button_cancel)
        return if (negativeButton != null) {
            measureButtonWithSpacing(negativeButton, buttonBar)
        } else {
            (FALLBACK_BUTTON_BAR_WIDTH_DP * pxToDp).toInt()
        }
    }

    fun getButtonBarWidth(buttonBar: View?, pxToDp: Float, isDelayed: Boolean): Int =
        if (isDelayed) {
            getDelayedButtonBarWidth(buttonBar, pxToDp)
        } else {
            buttonBar?.width?.takeIf { it > 0 } ?: (FALLBACK_BUTTON_BAR_WIDTH_DP * pxToDp).toInt()
        }

    fun getDesktopPromptViewsHeight(
        biometricView: View,
        pxToDp: Float,
        isDelayed: Boolean = false,
    ): Int {
        val buttonBar = biometricView.findViewById<View>(R.id.button_bar)
        val unconstrainedSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

        val buttonBarHeight =
            buttonBar?.height?.takeIf { it > 0 }
                ?: run {
                    buttonBar?.measure(unconstrainedSpec, unconstrainedSpec)
                    buttonBar?.measuredHeight?.takeIf { it > 0 }
                }
                ?: (FALLBACK_BUTTON_BAR_HEIGHT_DP * pxToDp).toInt()

        val bottomMargin = (PANEL_BOTTOM_SAFETY_MARGIN_DP * pxToDp).toInt()

        if (isDelayed) {
            return buttonBarHeight + bottomMargin
        }

        val iconView = biometricView.findViewById<View>(R.id.biometric_icon)
        val indicatorView = biometricView.findViewById<View>(R.id.indicator)

        val iconHeight =
            iconView?.height?.takeIf { it > 0 }
                ?: run {
                    iconView?.measure(unconstrainedSpec, unconstrainedSpec)
                    iconView?.measuredHeight?.takeIf { it > 0 }
                }
                ?: biometricView.resources.getDimensionPixelSize(
                    R.dimen.biometric_dialog_fingerprint_icon_height
                )

        val indicatorHeight =
            indicatorView?.height?.takeIf { it > 0 }
                ?: run {
                    indicatorView?.measure(unconstrainedSpec, unconstrainedSpec)
                    indicatorView?.measuredHeight?.takeIf { it > 0 }
                }
                ?: (INDICATOR_MESSAGE_HEIGHT_DP * pxToDp).toInt()

        val flowGap =
            biometricView.resources.getDimensionPixelSize(
                R.dimen.biometric_prompt_center_vertical_spacing
            )

        return iconHeight +
            indicatorHeight +
            buttonBarHeight +
            (BIOMETRIC_FLOW_TOTAL_VERTICAL_SPACING * flowGap) +
            bottomMargin
    }

    private data class RelativePanelBounds(
        val hasPanel: Boolean,
        val visualPanelLeft: Float,
        val visualPanelRight: Float,
        val visualViewLeft: Float,
        val localLeft: Int,
        val localRight: Int,
        val localTop: Int,
        val localBottom: Int,
    )

    private fun computeRelativePanelBounds(panel: View?, targetView: View): RelativePanelBounds {
        val hasPanel = panel != null && panel.isVisible && panel.width > 0 && panel.height > 0
        val panelLeft = if (hasPanel) panel.left else 0
        val panelTop = if (hasPanel) panel.top else 0
        val panelRight = if (hasPanel) panel.right else targetView.width
        val panelBottom = if (hasPanel) panel.bottom else targetView.height
        val panelTranslationX = if (hasPanel) panel.translationX else 0f
        val panelTranslationY = if (hasPanel) panel.translationY else 0f
        val visualPanelLeft = panelLeft + panelTranslationX
        val visualPanelTop = panelTop + panelTranslationY
        val visualPanelRight = panelRight + panelTranslationX
        val visualPanelBottom = panelBottom + panelTranslationY

        val visualViewLeft = targetView.left + targetView.translationX
        val visualViewTop = targetView.top + targetView.translationY

        val localTop =
            if (hasPanel) {
                maxOf(0, (visualPanelTop - visualViewTop).toInt())
            } else {
                0
            }

        val localLeft =
            if (hasPanel) {
                maxOf(0, (visualPanelLeft - visualViewLeft).toInt())
            } else {
                0
            }
        val localRight =
            if (hasPanel) {
                maxOf(
                    localLeft,
                    minOf(targetView.width, (visualPanelRight - visualViewLeft).toInt()),
                )
            } else {
                targetView.width
            }

        val localBottom =
            if (hasPanel) {
                maxOf(
                    localTop,
                    minOf(targetView.height, (visualPanelBottom - visualViewTop).toInt()),
                )
            } else {
                targetView.height
            }

        return RelativePanelBounds(
            hasPanel = hasPanel,
            visualPanelLeft = visualPanelLeft,
            visualPanelRight = visualPanelRight,
            visualViewLeft = visualViewLeft,
            localLeft = localLeft,
            localRight = localRight,
            localTop = localTop,
            localBottom = localBottom,
        )
    }

    fun updateSurfaceClipping(
        biometricView: View,
        surfaceView: SurfaceView,
        currentPosition: PromptPosition,
        currentIsDelayed: Boolean,
    ): Rect? {
        val isLargeScreen = biometricView.resources.configuration.smallestScreenWidthDp >= 600
        if (isLargeScreen || currentPosition != PromptPosition.Left) {
            return null
        }
        val panel = biometricView.findViewById<View>(R.id.panel)
        val panelBounds = computeRelativePanelBounds(panel, surfaceView)

        val containerWidth =
            biometricView.width.takeIf { it > 0 }
                ?: biometricView.resources.displayMetrics.widthPixels
        val (availableMaxWidth, _) = calculateAvailableDimensions(biometricView, currentIsDelayed)
        val promptLimitRight =
            if (panelBounds.hasPanel) {
                val buttonBar = biometricView.findViewById<View>(R.id.button_bar)
                val dpToPx =
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        1f,
                        biometricView.resources.displayMetrics,
                    )
                val resumeButtonPadding = (RESUME_BUTTON_SIDE_PADDING_DP * dpToPx).toInt()
                val buttonBarWidth = getDelayedButtonBarWidth(buttonBar, dpToPx).toFloat()
                if (currentIsDelayed) {
                    panelBounds.visualPanelLeft + resumeButtonPadding + buttonBarWidth
                } else {
                    if (surfaceView.left == 0) {
                        (containerWidth - availableMaxWidth).toFloat()
                    } else {
                        panelBounds.visualViewLeft
                    }
                }
            } else {
                (containerWidth - availableMaxWidth).toFloat()
            }
        val panelLimitRight =
            if (panelBounds.hasPanel) panelBounds.visualPanelRight else containerWidth.toFloat()

        val expectedLeft = (promptLimitRight - panelBounds.visualViewLeft).toInt()
        val computedLeft = maxOf(0, expectedLeft)

        val expectedRight = (panelLimitRight - panelBounds.visualViewLeft).toInt()
        val computedRight = maxOf(computedLeft, minOf(surfaceView.width, expectedRight))

        val localTop = panelBounds.localTop
        val localBottom = panelBounds.localBottom

        if (
            surfaceView.width <= 0 ||
                surfaceView.height <= 0 ||
                computedRight <= computedLeft ||
                localBottom <= localTop
        ) {
            surfaceView.clipBounds = null
            applySurfaceControlCrop(surfaceView, null)
            return null
        }

        val needsCrop =
            computedLeft > 0 ||
                computedRight < surfaceView.width ||
                localTop > 0 ||
                localBottom < surfaceView.height
        val clipRect =
            if (needsCrop) {
                Rect(computedLeft, localTop, computedRight, localBottom)
            } else {
                null
            }

        if (surfaceView.clipBounds != clipRect) {
            surfaceView.clipBounds = clipRect
        }
        applySurfaceControlCrop(surfaceView, clipRect)
        return clipRect
    }

    private fun applySurfaceControlCrop(surfaceView: SurfaceView, cropRect: Rect?) {
        try {
            val transaction = SurfaceControl.Transaction()
            val isPkgScValid =
                try {
                    (currentSurfacePackage?.surfaceControl as SurfaceControl?)?.isValid == true
                } catch (e: Throwable) {
                    false
                }
            if (isPkgScValid) {
                currentSurfacePackage?.surfaceControl?.let { transaction.setCrop(it, cropRect) }
            }
            val scView = surfaceView.surfaceControl
            if (scView != null && scView.isValid) {
                transaction.setCrop(scView, cropRect)
            }
            transaction.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply SurfaceControl crop", e)
        }
    }

    /**
     * Calculates the maximum available width and height based on the guidelines and insets.
     * Calculated synchronously as it relies on dimensions guaranteed to exist during a layout pass.
     */
    fun calculateAvailableDimensions(
        biometricView: View,
        isDelayed: Boolean = false,
        opPackageName: String? = null,
    ): Pair<Int, Int> {
        val rotation = biometricView.context.display?.rotation ?: Surface.ROTATION_0
        val isLandscape =
            biometricView.context.resources.configuration.orientation ==
                Configuration.ORIENTATION_LANDSCAPE
        val maxPanelWidth =
            biometricView.resources.getDimensionPixelSize(
                if (isLandscape) {
                    R.dimen.embedded_biometric_prompt_panel_max_size
                } else {
                    R.dimen.biometric_prompt_panel_max_width
                }
            )
        val windowManager = WindowManagerUtils.getWindowManager(biometricView.context)
        val windowMetrics = windowManager.maximumWindowMetrics
        val insets = windowMetrics.windowInsets
        val topInset = insets.getInsets(WindowInsets.Type.statusBars()).top
        val bottomInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        val containerWidth = biometricView.width.takeIf { it > 0 } ?: windowMetrics.bounds.width()
        val containerHeight =
            biometricView.height.takeIf { it > 0 } ?: windowMetrics.bounds.height()

        val topGuideline = biometricView.findViewById<View>(R.id.topGuideline)
        val topBarrier = biometricView.findViewById<View>(R.id.topBarrier)
        val midGuideline = biometricView.findViewById<View>(R.id.midGuideline)
        val buttonBar = biometricView.findViewById<View>(R.id.button_bar)
        val pxToDp =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                1f,
                biometricView.resources.displayMetrics,
            )

        var maxWidth = -1
        var maxHeight = -1

        val isTwoPane =
            midGuideline != null &&
                (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270)
        if (isTwoPane) {
            maxHeight = containerHeight
            val actualButtonBarWidth = getButtonBarWidth(buttonBar, pxToDp, isDelayed)
            val rightGuideline = biometricView.findViewById<View>(R.id.rightGuideline)
            val leftGuideline = biometricView.findViewById<View>(R.id.leftGuideline)
            val resumeButtonPadding = (RESUME_BUTTON_SIDE_PADDING_DP * pxToDp).toInt()
            val mid =
                if (isDelayed) {
                    if (rotation == Surface.ROTATION_90) {
                        val right = rightGuideline?.left?.takeIf { it > 0 } ?: containerWidth
                        (right - resumeButtonPadding - actualButtonBarWidth).coerceAtLeast(0)
                    } else {
                        val left = leftGuideline?.left?.takeIf { it > 0 } ?: 0
                        (left + resumeButtonPadding + actualButtonBarWidth).coerceAtLeast(0)
                    }
                } else {
                    midGuideline?.left?.takeIf { it > 0 } ?: (containerWidth / 2)
                }
            when (rotation) {
                Surface.ROTATION_90 -> { // PromptPosition.Right, surface_view is in left column
                    val panelWidth = (containerWidth - mid).coerceAtLeast(0)
                    val maxAllowedSurfaceWidth = (maxPanelWidth - panelWidth).coerceAtLeast(0)
                    maxWidth = minOf(mid, maxAllowedSurfaceWidth)
                }
                Surface.ROTATION_270 -> { // PromptPosition.Left, surface_view is in right column
                    val panelWidth = mid.coerceAtLeast(0)
                    val maxAllowedSurfaceWidth = (maxPanelWidth - panelWidth).coerceAtLeast(0)
                    maxWidth = minOf(containerWidth - mid, maxAllowedSurfaceWidth)
                }
            }
        }

        if (maxWidth == -1 || maxHeight == -1) {
            val isDesktop =
                biometricView.context.packageManager.hasSystemFeature(PackageManager.FEATURE_PC)
            if (isDesktop) {
                val maxPanelSize =
                    biometricView.resources.getDimensionPixelSize(
                        R.dimen.embedded_biometric_prompt_panel_max_size
                    )
                val verticalPaddingPx =
                    biometricView.resources.getDimensionPixelSize(
                        R.dimen.biometric_prompt_center_vertical_padding
                    )
                val windowBounds =
                    getDesktopLaunchingWindowBounds(biometricView.context, opPackageName)
                val targetWindowWidth = windowBounds?.width()?.takeIf { it > 0 } ?: containerWidth
                val targetWindowHeight =
                    windowBounds?.height()?.takeIf { it > 0 } ?: containerHeight

                val promptViewsHeight =
                    getDesktopPromptViewsHeight(biometricView, pxToDp, isDelayed)
                val horizontalPaddingPx = (DESKTOP_WINDOW_HORIZONTAL_PADDING_DP * pxToDp).toInt()
                val maxAllowedPanelWidth =
                    minOf(targetWindowWidth - (horizontalPaddingPx * 2), maxPanelSize)
                        .coerceAtLeast(0)
                val maxAllowedPanelHeight =
                    minOf(targetWindowHeight - (verticalPaddingPx * 2), maxPanelSize)
                        .coerceAtLeast(0)

                maxWidth = maxAllowedPanelWidth
                maxHeight = (maxAllowedPanelHeight - promptViewsHeight).coerceAtLeast(0)
                return Pair(maxWidth, maxHeight)
            }

            val maxPanelHeight =
                biometricView.resources.getDimensionPixelSize(
                    R.dimen.embedded_biometric_prompt_panel_max_size
                )
            val buttonBar = biometricView.findViewById<View>(R.id.button_bar)
            val buttonBarHeight =
                buttonBar?.height?.takeIf { it > 0 }
                    ?: (FALLBACK_BUTTON_BAR_HEIGHT_DP * pxToDp).toInt()
            val isLargeScreen =
                biometricView.context.resources.configuration.smallestScreenWidthDp >= 600
            val defaultPromptHeight =
                if (isLargeScreen) {
                    (DEFAULT_LARGE_SCREEN_PROMPT_HEIGHT_DP * pxToDp).toInt()
                } else {
                    (DEFAULT_PROMPT_HEIGHT_DP * pxToDp).toInt()
                }

            val topBound =
                if (isLargeScreen) {
                    topGuideline?.top?.takeIf { it > 0 } ?: topInset
                } else {
                    topInset
                }

            val bottomGuideline = biometricView.findViewById<View>(R.id.bottomGuideline)
            val restingButtonBarTop =
                (bottomGuideline?.top?.takeIf { it > 0 } ?: (containerHeight - bottomInset)) -
                    buttonBarHeight

            if (isDelayed) {
                val availableHeight =
                    if (isLargeScreen) {
                        (restingButtonBarTop - topBound).coerceAtLeast(0)
                    } else if (buttonBar != null && buttonBar.top > 0) {
                        (buttonBar.top - topBound).coerceAtLeast(0)
                    } else {
                        (containerHeight - topInset - bottomInset - buttonBarHeight).coerceAtLeast(
                            0
                        )
                    }
                maxHeight =
                    if (isLargeScreen) {
                        availableHeight
                    } else {
                        minOf(availableHeight, maxPanelHeight).coerceAtLeast(0)
                    }
            } else {
                val promptTop =
                    listOfNotNull(
                            biometricView
                                .findViewById<View>(R.id.biometric_icon)
                                ?.takeIf { it.top > 0 && it.isVisible }
                                ?.top,
                            biometricView
                                .findViewById<View>(R.id.indicator)
                                ?.takeIf { it.top > 0 && it.isVisible }
                                ?.top,
                            biometricView
                                .findViewById<View>(R.id.scrollBarrier)
                                ?.takeIf { it.top > 0 && it.isVisible }
                                ?.top,
                            topBarrier?.takeIf { it.top > 0 }?.top,
                        )
                        .minOrNull()

                val availableHeight =
                    if (promptTop != null && promptTop > topBound) {
                        (promptTop - topBound).coerceAtLeast(0)
                    } else {
                        val top = if (isLargeScreen) topBound else topInset
                        (containerHeight - top - bottomInset - defaultPromptHeight).coerceAtLeast(0)
                    }
                maxHeight =
                    if (isLargeScreen) {
                        availableHeight
                    } else {
                        minOf(availableHeight, maxPanelHeight).coerceAtLeast(0)
                    }
            }
            val panel = biometricView.findViewById<View>(R.id.panel)
            val leftGuideline = biometricView.findViewById<View>(R.id.leftGuideline)
            val rightGuideline = biometricView.findViewById<View>(R.id.rightGuideline)
            val availableWidth =
                if (
                    leftGuideline != null &&
                        rightGuideline != null &&
                        rightGuideline.left > leftGuideline.left
                ) {
                    rightGuideline.left - leftGuideline.left
                } else if (panel != null && panel.width > 0) {
                    panel.width
                } else if (biometricView.width > 0) {
                    biometricView.width
                } else {
                    maxPanelWidth
                }
            maxWidth = minOf(availableWidth, maxPanelWidth).coerceAtLeast(0)
        }
        return Pair(maxWidth.coerceAtLeast(0), maxHeight.coerceAtLeast(0))
    }

    /**
     * Suspends execution until the SurfaceView is attached to a window and a valid host token is
     * assigned by the ViewRootImpl.
     */
    suspend fun SurfaceView.awaitHostToken(): IBinder {
        hostToken?.let {
            return it
        }

        if (!isAttachedToWindow) {
            suspendCancellableCoroutine { continuation ->
                val attachListener =
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            v.removeOnAttachStateChangeListener(this)
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onViewDetachedFromWindow(v: View) {
                            v.removeOnAttachStateChangeListener(this)
                            if (continuation.isActive) {
                                continuation.cancel(
                                    IllegalStateException(
                                        "SurfaceView detached before hostToken was ready"
                                    )
                                )
                            }
                        }
                    }
                addOnAttachStateChangeListener(attachListener)
                continuation.invokeOnCancellation {
                    removeOnAttachStateChangeListener(attachListener)
                }
            }
        }

        while (hostToken == null) {
            delay(RETRY_HOST_TOKEN_CHECK_DELAY_MS)
        }

        val token = hostToken!!
        return token
    }
}

interface HostTokenReadyListener {
    fun onHostTokenReady(hostToken: IBinder, width: Int, height: Int)
}

private data class EmbeddedLayoutInfo(
    val position: PromptPosition,
    val currentView: BiometricPromptView,
    val layoutParams: Pair<Int, Int>,
    val surfacePackage: SurfaceControlViewHost.SurfacePackage?,
    val isDelayed: Boolean,
)
