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

import android.graphics.Outline
import android.graphics.PixelFormat
import android.os.IBinder
import android.util.Log
import android.view.Surface
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityEvent
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.systemui.biometrics.domain.interactor.BiometricPromptView
import com.android.systemui.biometrics.ui.PromptPosition
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import kotlin.coroutines.resume
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private const val RETRY_HOST_TOKEN_CHECK_DELAY_MS = 15L
private const val TAG = "EmbeddedSurfaceViewBinder"

object EmbeddedSurfaceViewBinder {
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
        var currentPosition = PromptPosition.Bottom
        var currentPromptView = BiometricPromptView.BIOMETRIC

        surfaceView.setZOrderOnTop(true)
        surfaceView.holder.setFormat(PixelFormat.TRANSLUCENT)
        surfaceView.setEnableSurfaceClipping(true)
        val cornerRadiusPx =
            surfaceView.resources.getDimensionPixelSize(R.dimen.biometric_dialog_corner_size)

        surfaceView.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val rotation = view.context.display.rotation
                    when (rotation) {
                        Surface.ROTATION_90 -> {
                            outline.setRoundRect(
                                0,
                                0,
                                view.width + cornerRadiusPx,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                        Surface.ROTATION_270 -> {
                            outline.setRoundRect(
                                -cornerRadiusPx,
                                0,
                                view.width,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                        else -> {
                            outline.setRoundRect(
                                0,
                                0,
                                view.width,
                                view.height + cornerRadiusPx,
                                cornerRadiusPx.toFloat(),
                            )
                        }
                    }
                }
            }
        surfaceView.clipToOutline = true
        surfaceView.isFocusable = false
        surfaceView.isFocusableInTouchMode = false
        surfaceView.isClickable = false
        surfaceView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        surfaceView.isAccessibilityHierarchyEmbeddingEnabled = true

        fun tryAttachChildSurfacePackage(
            surfacePackage: SurfaceControlViewHost.SurfacePackage?,
            resolvedWidth: Int = 0,
            resolvedHeight: Int = 0,
        ) {
            if (surfacePackage == null || currentPromptView != BiometricPromptView.BIOMETRIC) {
                if (attachedPackage != null) {
                    surfaceView.clearChildSurfacePackage()
                    attachedPackage = null
                }
                return
            }

            if (attachedPackage === surfacePackage) {
                return
            }

            val isSurfaceValid = surfaceView.holder.surface.isValid
            if (isSurfaceValid) {
                surfaceView.setChildSurfacePackage(surfacePackage)
                attachedPackage = surfacePackage
                surfaceView.requestLayout()
                surfaceView.invalidate()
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
                surfaceView.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            }
        }

        surfaceView.holder.addCallback(
            object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    Log.d(TAG, "surfaceCreated: surface is valid, currentPosition=$currentPosition")
                    updateSurfaceViewLayout(biometricView, surfaceView, currentPosition, viewModel)

                    val (width, height) = viewModel.surfaceViewLayoutParams.value
                    val (maxWidth, maxHeight) = calculateAvailableDimensions(biometricView)
                    val resolvedWidth =
                        if (maxWidth > 0 && width > 0) minOf(width, maxWidth) else width
                    val resolvedHeight =
                        if (maxHeight > 0 && height > 0) minOf(height, maxHeight) else height
                    tryAttachChildSurfacePackage(
                        activeSurfacePackage,
                        resolvedWidth,
                        resolvedHeight,
                    )
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                    Log.d(TAG, "surfaceChanged: format=$format, w=$w, h=$h")
                    val (width, height) = viewModel.surfaceViewLayoutParams.value
                    val (maxWidth, maxHeight) = calculateAvailableDimensions(biometricView)
                    val resolvedWidth =
                        if (maxWidth > 0 && width > 0) minOf(width, maxWidth) else width
                    val resolvedHeight =
                        if (maxHeight > 0 && height > 0) minOf(height, maxHeight) else height
                    tryAttachChildSurfacePackage(
                        activeSurfacePackage,
                        resolvedWidth,
                        resolvedHeight,
                    )
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    Log.d(TAG, "surfaceDestroyed")
                    attachedPackage = null
                }
            }
        )

        surfaceView.repeatWhenAttached {
            var lastSentWidth = -1
            var lastSentHeight = -1
            var lastSentRotation = -1

            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                            viewModel.position,
                            viewModel.currentView,
                            viewModel.surfaceViewLayoutParams,
                            viewModel.surfacePackage,
                            ::EmbeddedLayoutInfo,
                        )
                        .collectLatest { layoutInfo ->
                            val (position, currentView, layoutParams, surfacePackage) = layoutInfo
                            currentPosition = position
                            currentPromptView = currentView
                            activeSurfacePackage = surfacePackage

                            val (width, height) = layoutParams
                            var resolvedWidth = 0
                            var resolvedHeight = 0
                            Log.d(
                                TAG,
                                "position=$position, currentView=$currentView, layoutParams=($width, $height), hasPackage=${surfacePackage != null}",
                            )
                            if (width > 0 && height > 0) {
                                val (maxWidth, maxHeight) =
                                    calculateAvailableDimensions(biometricView)
                                resolvedWidth = if (maxWidth > 0) minOf(width, maxWidth) else 0
                                resolvedHeight = if (maxHeight > 0) minOf(height, maxHeight) else 0

                                if (resolvedWidth > 0 && resolvedHeight > 0) {
                                    val lp = surfaceView.layoutParams
                                    if (lp.width != resolvedWidth || lp.height != resolvedHeight) {
                                        lp.width = resolvedWidth
                                        lp.height = resolvedHeight
                                        surfaceView.layoutParams = lp
                                    }
                                }
                            }

                            if (
                                currentView == BiometricPromptView.BIOMETRIC &&
                                    surfacePackage != null
                            ) {
                                surfaceView.visibility = View.VISIBLE
                                surfaceView.alpha = 1.0f
                                tryAttachChildSurfacePackage(
                                    surfacePackage,
                                    resolvedWidth,
                                    resolvedHeight,
                                )
                            } else {
                                surfaceView.visibility = View.INVISIBLE
                                tryAttachChildSurfacePackage(null, 0, 0)
                            }
                        }
                }

                val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                    val (maxWidth, maxHeight) = calculateAvailableDimensions(biometricView)
                    Log.d(
                        TAG,
                        "globalLayoutListener: calculated (maxWidth, maxHeight)=($maxWidth, $maxHeight)",
                    )

                    if (maxWidth <= 0 || maxHeight <= 0) {
                        return@OnGlobalLayoutListener
                    }

                    // Securely update the SurfaceView layout params once layout dimensions are
                    // resolved
                    val (width, height) = viewModel.surfaceViewLayoutParams.value
                    var resolvedWidth = 0
                    var resolvedHeight = 0
                    if (width > 0 && height > 0) {
                        resolvedWidth = minOf(width, maxWidth)
                        resolvedHeight = minOf(height, maxHeight)
                        val lp = surfaceView.layoutParams
                        if (lp.width != resolvedWidth || lp.height != resolvedHeight) {
                            Log.d(
                                TAG,
                                "globalLayoutListener: updating surfaceView layoutParams from (${lp.width}, ${lp.height}) to ($resolvedWidth, $resolvedHeight)",
                            )
                            lp.width = resolvedWidth
                            lp.height = resolvedHeight
                            surfaceView.layoutParams = lp
                        }
                        if (currentPromptView == BiometricPromptView.BIOMETRIC) {
                            surfaceView.visibility = View.VISIBLE
                            surfaceView.alpha = 1.0f
                            tryAttachChildSurfacePackage(
                                activeSurfacePackage,
                                resolvedWidth,
                                resolvedHeight,
                            )
                        }
                    }

                    val rotation = surfaceView.context.display.rotation
                    // Report to SystemServer only if the available bounds changed
                    if (
                        maxWidth != lastSentWidth ||
                            maxHeight != lastSentHeight ||
                            rotation != lastSentRotation
                    ) {
                        lastSentWidth = maxWidth
                        lastSentHeight = maxHeight
                        lastSentRotation = rotation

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

    private fun updateSurfaceViewLayout(
        biometricView: View,
        surfaceView: SurfaceView,
        position: PromptPosition,
        viewModel: PromptViewModel,
    ) {
        val set = ConstraintSet()
        set.clone(biometricView as ConstraintLayout)

        set.clear(R.id.surface_view, ConstraintSet.START)
        set.clear(R.id.surface_view, ConstraintSet.END)
        set.clear(R.id.surface_view, ConstraintSet.TOP)
        set.clear(R.id.surface_view, ConstraintSet.BOTTOM)

        val (customWidth, customHeight) = viewModel.surfaceViewLayoutParams.value
        val (maxWidth, maxHeight) = calculateAvailableDimensions(biometricView)
        val resolvedWidth = if (maxWidth > 0 && customWidth > 0) minOf(customWidth, maxWidth) else 0
        val resolvedHeight =
            if (maxHeight > 0 && customHeight > 0) minOf(customHeight, maxHeight) else 0

        if (position == PromptPosition.Right || position == PromptPosition.Left) {
            set.connect(
                R.id.surface_view,
                ConstraintSet.TOP,
                ConstraintSet.PARENT_ID,
                ConstraintSet.TOP,
            )
            set.connect(
                R.id.surface_view,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM,
            )

            if (position == PromptPosition.Right) {
                // Put surface_view in the left column
                set.connect(
                    R.id.surface_view,
                    ConstraintSet.START,
                    R.id.leftGuideline,
                    ConstraintSet.START,
                )
                set.connect(
                    R.id.surface_view,
                    ConstraintSet.END,
                    R.id.midGuideline,
                    ConstraintSet.START,
                )
                set.setHorizontalBias(R.id.surface_view, 0f)
            } else {
                // Put surface_view in the right column
                set.connect(
                    R.id.surface_view,
                    ConstraintSet.START,
                    R.id.midGuideline,
                    ConstraintSet.START,
                )
                set.connect(
                    R.id.surface_view,
                    ConstraintSet.END,
                    R.id.rightGuideline,
                    ConstraintSet.START,
                )
                set.setHorizontalBias(R.id.surface_view, 1f)
            }

            if (resolvedWidth > 0 && resolvedHeight > 0) {
                set.constrainWidth(R.id.surface_view, resolvedWidth)
                set.constrainHeight(R.id.surface_view, resolvedHeight)
            } else {
                set.constrainHeight(R.id.surface_view, ConstraintSet.MATCH_CONSTRAINT)
                set.constrainWidth(R.id.surface_view, ConstraintSet.WRAP_CONTENT)
            }
        } else {
            val topHeaderView =
                biometricView.findViewById<View>(R.id.topHeaderGuideline)
                    ?: biometricView.findViewById<View>(R.id.topGuideline)
            val topTargetId = topHeaderView?.id ?: ConstraintSet.PARENT_ID

            set.connect(R.id.surface_view, ConstraintSet.START, R.id.panel, ConstraintSet.START)
            set.connect(R.id.surface_view, ConstraintSet.END, R.id.panel, ConstraintSet.END)
            set.connect(R.id.surface_view, ConstraintSet.TOP, topTargetId, ConstraintSet.TOP)
            set.connect(R.id.surface_view, ConstraintSet.BOTTOM, R.id.topBarrier, ConstraintSet.TOP)
            set.setVerticalBias(R.id.surface_view, 1.0f)

            if (resolvedWidth > 0 && resolvedHeight > 0) {
                set.constrainWidth(R.id.surface_view, resolvedWidth)
                set.constrainHeight(R.id.surface_view, resolvedHeight)
            } else {
                set.constrainHeight(R.id.surface_view, ConstraintSet.WRAP_CONTENT)
                set.constrainWidth(R.id.surface_view, ConstraintSet.MATCH_CONSTRAINT)
            }
        }

        set.applyTo(surfaceView.parent as ConstraintLayout)
        biometricView.requestLayout()
    }

    /**
     * Calculates the maximum available width and height based on the guidelines. Calculated
     * synchronously as it relies on dimensions guaranteed to exist during a layout pass.
     */
    fun calculateAvailableDimensions(biometricView: View): Pair<Int, Int> {
        val rotation = biometricView.context.display?.rotation ?: Surface.ROTATION_0

        val topHeaderGuideline =
            biometricView.findViewById<View>(R.id.topHeaderGuideline)
                ?: biometricView.findViewById<View>(R.id.topGuideline)
        val topBarrier = biometricView.findViewById<View>(R.id.topBarrier)
        val leftGuideline = biometricView.findViewById<View>(R.id.leftGuideline)
        val rightGuideline = biometricView.findViewById<View>(R.id.rightGuideline)
        val midGuideline = biometricView.findViewById<View>(R.id.midGuideline)
        val panel = biometricView.findViewById<View>(R.id.panel)

        var maxWidth = -1
        var maxHeight = -1

        if (midGuideline != null) {
            when (rotation) {
                Surface.ROTATION_90 -> { // PromptPosition.Right, surface_view is in left column
                    if (leftGuideline != null) {
                        maxWidth = midGuideline.left - leftGuideline.left
                        maxHeight = biometricView.height
                    }
                }
                Surface.ROTATION_270 -> { // PromptPosition.Left, surface_view is in right column
                    if (rightGuideline != null) {
                        maxWidth = rightGuideline.left - midGuideline.left
                        maxHeight = biometricView.height
                    }
                }
            }
        }

        if (maxWidth == -1 || maxHeight == -1) {
            if (topBarrier != null && topHeaderGuideline != null) {
                maxHeight = topBarrier.top - topHeaderGuideline.top
                val maxPanelWidth =
                    biometricView.resources.getDimensionPixelSize(
                        R.dimen.biometric_prompt_panel_max_width
                    )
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
                maxWidth = minOf(availableWidth, maxPanelWidth)
            }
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
)
