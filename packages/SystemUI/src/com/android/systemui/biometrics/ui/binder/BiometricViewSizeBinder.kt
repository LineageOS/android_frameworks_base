/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Outline
import android.hardware.biometrics.Flags.embeddedBpApi
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.Transition
import android.transition.TransitionListenerAdapter
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.util.TypedValue
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.helper.widget.Flow
import androidx.constraintlayout.widget.Barrier
import androidx.constraintlayout.widget.ConstraintHelper
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.constraintlayout.widget.Group
import androidx.constraintlayout.widget.Guideline
import androidx.core.view.doOnLayout
import com.android.systemui.biometrics.domain.interactor.BiometricPromptView
import com.android.systemui.biometrics.ui.BiometricPromptLayoutState
import com.android.systemui.biometrics.ui.PromptPosition
import com.android.systemui.biometrics.ui.isCenter
import com.android.systemui.biometrics.ui.isLeft
import com.android.systemui.biometrics.ui.isSmall
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.utils.windowmanager.WindowManagerUtils
import kotlin.math.abs
import kotlinx.coroutines.flow.combine

/** Helper for [BiometricViewBinder] to handle resize transitions. */
object BiometricViewSizeBinder {
    private const val LANDSCAPE_SAFETY_MARGIN_DP = 16
    private const val ANIMATE_DELAYED_DURATION_MS = 250
    private const val ANIMATE_SMALL_TO_MEDIUM_DURATION_MS = 150

    // TODO(b/201510778): make private when related misuse is fixed
    const val ANIMATE_MEDIUM_TO_LARGE_DURATION_MS = 450

    /** Resizes [BiometricPromptLayout] and the [panelViewController] via the [PromptViewModel]. */
    fun bind(
        view: View,
        viewModel: PromptViewModel,
        viewsToHideWhenSmall: List<View>,
        jankListener: BiometricJankListener,
    ) {
        val isLargeScreen =
            !view.context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH) &&
                !view.context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
        val isDesktop = view.context.packageManager.hasSystemFeature(PackageManager.FEATURE_PC)
        val windowManager = WindowManagerUtils.getWindowManager(view.context)

        val panelView = view.requireViewById<View>(R.id.panel)
        val cornerRadius = view.resources.getDimension(R.dimen.biometric_dialog_corner_size)
        val pxToDp =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                1f,
                view.resources.displayMetrics,
            )
        val cornerRadiusPx = (pxToDp * cornerRadius).toInt()

        var currentPosition: PromptPosition = PromptPosition.Bottom
        var currentView: BiometricPromptView? = null
        var previousLayoutState: BiometricPromptLayoutState? = null
        var previousIsDelayed: Boolean? = null
        var previousTopBarrierTop: Int? = null
        panelView.clipToOutline = true
        val panelOutlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (!isLargeScreen && currentView == BiometricPromptView.CREDENTIAL) {
                        outline.setRect(0, 0, view.width, view.height)
                        return
                    }

                    when (currentPosition) {
                        PromptPosition.Center -> {
                            outline.setRoundRect(
                                0,
                                0,
                                view.width,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }

                        PromptPosition.Right -> {
                            outline.setRoundRect(
                                0,
                                0,
                                view.width + cornerRadiusPx,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }

                        PromptPosition.Left -> {
                            outline.setRoundRect(
                                -cornerRadiusPx,
                                0,
                                view.width,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }

                        PromptPosition.Bottom,
                        PromptPosition.Top -> {
                            if (
                                embeddedBpApi() &&
                                    viewModel.isEmbeddedPrompt.value &&
                                    currentView == BiometricPromptView.BIOMETRIC
                            ) {
                                outline.setRect(0, 0, view.width, view.height)
                            } else {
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
            }
        panelView.clipToOutline = true
        panelView.outlineProvider = panelOutlineProvider

        val composeCredentialView = view.findViewById<View>(R.id.compose_credential_view)
        if (composeCredentialView != null) {
            composeCredentialView.clipToOutline = true
            composeCredentialView.outlineProvider = panelOutlineProvider
        }

        // ConstraintSets for animating between prompt sizes
        val baseConstraintSet = ConstraintSet()
        baseConstraintSet.clone(view as ConstraintLayout)

        val mediumConstraintSet = ConstraintSet()
        mediumConstraintSet.clone(view as ConstraintLayout)

        val smallConstraintSet = ConstraintSet()
        smallConstraintSet.clone(mediumConstraintSet)

        val largeConstraintSet = ConstraintSet()
        largeConstraintSet.clone(mediumConstraintSet)
        largeConstraintSet.constrainMaxWidth(R.id.panel, 0)
        largeConstraintSet.setGuidelineBegin(R.id.leftGuideline, 0)
        largeConstraintSet.setGuidelineEnd(R.id.rightGuideline, 0)
        largeConstraintSet.setVisibility(R.id.auth_screen, View.GONE)
        largeConstraintSet.setVisibility(R.id.scrollView, View.GONE)
        largeConstraintSet.setVisibility(R.id.credential_view, View.VISIBLE)
        largeConstraintSet.setVisibility(R.id.fallback_view, View.GONE)

        view.repeatWhenAttached {
            var activeGlobalLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
            try {
                combine(
                        viewModel.layoutState,
                        viewModel.surfaceViewLayoutParams,
                        viewModel.isEmbeddedPrompt,
                        viewModel.isAuthenticationDelayed,
                        viewModel.contentView,
                    ) { layoutState, surfaceViewLayoutParams, isEmbedded, isDelayed, contentView ->
                        LayoutInfo(
                            layoutState,
                            surfaceViewLayoutParams,
                            isEmbedded,
                            isDelayed,
                            contentView != null,
                        )
                    }
                    .collect {
                        (
                            currentState,
                            surfaceViewLayoutParams,
                            isEmbedded,
                            isDelayed,
                            hasContentView) ->
                        val animate =
                            previousLayoutState != null &&
                                (previousLayoutState != currentState ||
                                    previousIsDelayed != isDelayed)
                        if (animate && activeGlobalLayoutListener != null) {
                            if (view.viewTreeObserver.isAlive) {
                                view.viewTreeObserver.removeOnGlobalLayoutListener(
                                    activeGlobalLayoutListener
                                )
                            }
                            activeGlobalLayoutListener = null
                        }
                        val nextConstraintSet = ConstraintSet()
                        nextConstraintSet.clone(baseConstraintSet)

                        val isCredential = currentState.activeView == BiometricPromptView.CREDENTIAL
                        val isFallback = currentState.activeView == BiometricPromptView.FALLBACK
                        val isBiometric = currentState.activeView == BiometricPromptView.BIOMETRIC
                        val referencedIds =
                            when {
                                isCredential -> {
                                    if (isLargeScreen) {
                                        intArrayOf(R.id.compose_credential_view)
                                    } else {
                                        intArrayOf(R.id.credential_view)
                                    }
                                }
                                isFallback -> intArrayOf(R.id.fallback_view)
                                isDelayed -> intArrayOf(R.id.button_bar)
                                else ->
                                    if (isEmbedded) {
                                        intArrayOf(
                                            R.id.biometric_icon,
                                            R.id.indicator,
                                            R.id.button_bar,
                                        )
                                    } else {
                                        intArrayOf(
                                            R.id.scrollView,
                                            R.id.indicator,
                                            R.id.biometric_icon,
                                            R.id.button_bar,
                                        )
                                    }
                            }

                        // Update topBarrier referenced IDs dynamically based on active view
                        // to prevent GONE views (like credential/fallback when in biometric
                        // mode)
                        // from pulling the topBarrier up to the topGuideline.
                        if (view.findViewById<View>(R.id.topBarrier) != null) {
                            nextConstraintSet.setReferencedIds(R.id.topBarrier, *referencedIds)
                        }

                        // Handle guidelines
                        val bottomInset =
                            windowManager.maximumWindowMetrics.windowInsets
                                .getInsets(WindowInsets.Type.navigationBars())
                                .bottom
                        val topInset =
                            windowManager.maximumWindowMetrics.windowInsets
                                .getInsets(WindowInsets.Type.statusBars())
                                .top
                        currentState.guidelineBounds.let { bounds ->
                            nextConstraintSet.setGuidelineEnd(R.id.bottomGuideline, bottomInset)

                            if (bounds.left >= 0) {
                                nextConstraintSet.setGuidelineBegin(R.id.leftGuideline, bounds.left)
                            } else if (bounds.left < 0) {
                                nextConstraintSet.setGuidelineEnd(
                                    R.id.leftGuideline,
                                    abs(bounds.left),
                                )
                            }
                            if (bounds.right >= 0) {
                                nextConstraintSet.setGuidelineEnd(R.id.rightGuideline, bounds.right)
                            } else if (bounds.right < 0) {
                                nextConstraintSet.setGuidelineBegin(
                                    R.id.rightGuideline,
                                    abs(bounds.right),
                                )
                            }

                            if (currentState.position == PromptPosition.Bottom) {
                                nextConstraintSet.setGuidelineBegin(R.id.topGuideline, topInset)
                            } else if (bounds.top >= 0) {
                                nextConstraintSet.setGuidelineBegin(R.id.topGuideline, bounds.top)
                            } else if (bounds.top < 0) {
                                nextConstraintSet.setGuidelineEnd(
                                    R.id.topGuideline,
                                    abs(bounds.top),
                                )
                            }

                            if (view.findViewById<View>(R.id.midGuideline) != null) {
                                val left =
                                    if (bounds.left >= 0) {
                                        abs(bounds.left)
                                    } else {
                                        view.width - abs(bounds.left)
                                    }
                                val right =
                                    if (bounds.right >= 0) {
                                        view.width - abs(bounds.right)
                                    } else {
                                        abs(bounds.right)
                                    }
                                var mid = (left + right) / 2
                                if (
                                    embeddedBpApi() && isEmbedded && !currentState.position.isCenter
                                ) {
                                    val sensorCenter =
                                        if (currentState.position == PromptPosition.Left) {
                                            currentState.iconPosition.left +
                                                (currentState.iconSize.first / 2)
                                        } else {
                                            view.width -
                                                currentState.iconPosition.right -
                                                (currentState.iconSize.first / 2)
                                        }
                                    val halfIndicatorWidth =
                                        view.resources.getDimension(
                                            R.dimen.biometric_dialog_indicator_max_width
                                        ) / 2
                                    val safetyMargin = (LANDSCAPE_SAFETY_MARGIN_DP * pxToDp).toInt()

                                    if (currentState.position == PromptPosition.Left) {
                                        // Place mid guideline on the rightmost edge of the
                                        // indicator text
                                        mid =
                                            (sensorCenter + halfIndicatorWidth + safetyMargin)
                                                .toInt()
                                    } else if (currentState.position == PromptPosition.Right) {
                                        // Place mid guideline on the leftmost edge of the
                                        // indicator text
                                        mid =
                                            (sensorCenter - halfIndicatorWidth - safetyMargin)
                                                .toInt()
                                    }
                                }
                                nextConstraintSet.setGuidelineBegin(R.id.midGuideline, mid)
                            }
                        }

                        if (view.findViewById<View>(R.id.surface_view) != null) {
                            val position = currentState.position
                            val surfaceViewVisibility =
                                if (embeddedBpApi() && isEmbedded && isBiometric) View.VISIBLE
                                else View.GONE
                            nextConstraintSet.clear(R.id.surface_view, ConstraintSet.START)
                            nextConstraintSet.clear(R.id.surface_view, ConstraintSet.END)
                            nextConstraintSet.clear(R.id.surface_view, ConstraintSet.TOP)
                            nextConstraintSet.clear(R.id.surface_view, ConstraintSet.BOTTOM)

                            if (
                                position == PromptPosition.Right || position == PromptPosition.Left
                            ) {
                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.TOP,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.TOP,
                                )
                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.BOTTOM,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.BOTTOM,
                                )
                                nextConstraintSet.connect(
                                    R.id.panel,
                                    ConstraintSet.TOP,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.TOP,
                                )

                                if (position == PromptPosition.Right) {
                                    // Put surface_view in the left column
                                    nextConstraintSet.connect(
                                        R.id.surface_view,
                                        ConstraintSet.START,
                                        R.id.leftGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.connect(
                                        R.id.surface_view,
                                        ConstraintSet.END,
                                        R.id.midGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.surface_view, 0f)
                                } else {
                                    // Put surface_view in the right column
                                    nextConstraintSet.connect(
                                        R.id.surface_view,
                                        ConstraintSet.START,
                                        R.id.midGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.connect(
                                        R.id.surface_view,
                                        ConstraintSet.END,
                                        R.id.rightGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.surface_view, 1f)
                                }
                                val (customWidth, customHeight) =
                                    viewModel.surfaceViewLayoutParams.value
                                val bounds = currentState.guidelineBounds
                                val left =
                                    if (bounds.left >= 0) abs(bounds.left)
                                    else view.width - abs(bounds.left)
                                val right =
                                    if (bounds.right >= 0) view.width - abs(bounds.right)
                                    else abs(bounds.right)
                                val mid = (left + right) / 2
                                var midValue = mid
                                if (
                                    embeddedBpApi() && isEmbedded && !currentState.position.isCenter
                                ) {
                                    val sensorCenter =
                                        if (currentState.position == PromptPosition.Left) {
                                            currentState.iconPosition.left +
                                                (currentState.iconSize.first / 2)
                                        } else {
                                            view.width -
                                                currentState.iconPosition.right -
                                                (currentState.iconSize.first / 2)
                                        }
                                    val halfIndicatorWidth =
                                        view.resources.getDimension(
                                            R.dimen.biometric_dialog_indicator_max_width
                                        ) / 2
                                    val safetyMargin = (LANDSCAPE_SAFETY_MARGIN_DP * pxToDp).toInt()

                                    if (currentState.position == PromptPosition.Left) {
                                        midValue =
                                            (sensorCenter + halfIndicatorWidth + safetyMargin)
                                                .toInt()
                                    } else if (currentState.position == PromptPosition.Right) {
                                        midValue =
                                            (sensorCenter - halfIndicatorWidth - safetyMargin)
                                                .toInt()
                                    }
                                }

                                val columnWidth =
                                    if (position == PromptPosition.Right) {
                                        midValue - left
                                    } else {
                                        right - midValue
                                    }

                                val (maxWidth, maxHeight) =
                                    EmbeddedSurfaceViewBinder.calculateAvailableDimensions(view)
                                if (customWidth > 0 && customHeight > 0) {
                                    // Securely bound the client-provided dimensions by the
                                    // calculated available space
                                    val resolvedWidth =
                                        if (columnWidth > 0) minOf(customWidth, columnWidth) else 0
                                    val resolvedHeight =
                                        if (maxHeight > 0) minOf(customHeight, maxHeight) else 0
                                    nextConstraintSet.constrainWidth(
                                        R.id.surface_view,
                                        resolvedWidth,
                                    )
                                    nextConstraintSet.constrainHeight(
                                        R.id.surface_view,
                                        resolvedHeight,
                                    )
                                    nextConstraintSet.setVisibility(
                                        R.id.surface_view,
                                        surfaceViewVisibility,
                                    )
                                } else {
                                    nextConstraintSet.constrainHeight(
                                        R.id.surface_view,
                                        ConstraintSet.MATCH_CONSTRAINT,
                                    )
                                    nextConstraintSet.constrainWidth(
                                        R.id.surface_view,
                                        ConstraintSet.MATCH_CONSTRAINT,
                                    )
                                    nextConstraintSet.setVisibility(
                                        R.id.surface_view,
                                        surfaceViewVisibility,
                                    )
                                }
                                if (columnWidth > 0) {
                                    nextConstraintSet.constrainMaxWidth(
                                        R.id.surface_view,
                                        columnWidth,
                                    )
                                }
                            } else {
                                val topHeaderView =
                                    view.findViewById<View>(R.id.topHeaderGuideline)
                                        ?: view.findViewById<View>(R.id.topGuideline)
                                val topTargetId = topHeaderView?.id ?: ConstraintSet.PARENT_ID

                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.START,
                                    R.id.panel,
                                    ConstraintSet.START,
                                )
                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.END,
                                    R.id.panel,
                                    ConstraintSet.END,
                                )
                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.TOP,
                                    topTargetId,
                                    ConstraintSet.TOP,
                                )
                                nextConstraintSet.connect(
                                    R.id.surface_view,
                                    ConstraintSet.BOTTOM,
                                    R.id.topBarrier,
                                    ConstraintSet.TOP,
                                )
                                nextConstraintSet.setVerticalBias(R.id.surface_view, 1.0f)
                                nextConstraintSet.connect(
                                    R.id.panel,
                                    ConstraintSet.TOP,
                                    R.id.topBarrier,
                                    ConstraintSet.TOP,
                                )

                                val (customWidth, customHeight) =
                                    viewModel.surfaceViewLayoutParams.value
                                val (maxWidth, maxHeight) =
                                    EmbeddedSurfaceViewBinder.calculateAvailableDimensions(view)
                                if (customWidth > 0 && customHeight > 0) {
                                    // Securely bound the client-provided dimensions by the
                                    // calculated available space
                                    val resolvedWidth =
                                        if (maxWidth > 0) minOf(customWidth, maxWidth) else 0
                                    val resolvedHeight =
                                        if (maxHeight > 0) minOf(customHeight, maxHeight) else 0
                                    nextConstraintSet.constrainWidth(
                                        R.id.surface_view,
                                        resolvedWidth,
                                    )
                                    nextConstraintSet.constrainHeight(
                                        R.id.surface_view,
                                        resolvedHeight,
                                    )
                                    nextConstraintSet.setVisibility(
                                        R.id.surface_view,
                                        surfaceViewVisibility,
                                    )
                                } else {
                                    nextConstraintSet.constrainHeight(
                                        R.id.surface_view,
                                        ConstraintSet.WRAP_CONTENT,
                                    )
                                    nextConstraintSet.constrainWidth(
                                        R.id.surface_view,
                                        ConstraintSet.MATCH_CONSTRAINT,
                                    )
                                    nextConstraintSet.setVisibility(
                                        R.id.surface_view,
                                        surfaceViewVisibility,
                                    )
                                }
                                if (maxWidth > 0) {
                                    nextConstraintSet.constrainMaxWidth(R.id.surface_view, maxWidth)
                                }
                                if (maxHeight > 0) {
                                    nextConstraintSet.constrainMaxHeight(
                                        R.id.surface_view,
                                        maxHeight,
                                    )
                                }
                            }
                        }

                        // Handle content visibility
                        val isSmall = currentState.size.isSmall

                        // Handle center positioning for large screen
                        if (currentState.position.isCenter && isLargeScreen) {
                            val activeViewId =
                                when {
                                    isFallback -> R.id.fallback_view
                                    isCredential -> R.id.compose_credential_view
                                    else -> R.id.biometric_flow
                                }

                            nextConstraintSet.clear(R.id.panel)
                            nextConstraintSet.clear(activeViewId)

                            if (activeViewId == R.id.biometric_flow) {
                                nextConstraintSet.setVisibility(R.id.biometric_flow, View.VISIBLE)
                                val flow = view.requireViewById<Flow>(R.id.biometric_flow)
                                val flowIds =
                                    if (isDelayed) {
                                        if (isEmbedded) {
                                            intArrayOf(R.id.surface_view, R.id.button_bar)
                                        } else {
                                            intArrayOf(R.id.button_bar)
                                        }
                                    } else if (isEmbedded) {
                                        intArrayOf(
                                            R.id.surface_view,
                                            R.id.biometric_icon,
                                            R.id.indicator,
                                            R.id.button_bar,
                                        )
                                    } else {
                                        intArrayOf(
                                            R.id.scrollView,
                                            R.id.biometric_icon,
                                            R.id.indicator,
                                            R.id.button_bar,
                                        )
                                    }
                                flow.referencedIds = flowIds
                                nextConstraintSet.setReferencedIds(R.id.biometric_flow, *flowIds)
                            }

                            val verticalPaddingPx =
                                view.resources.getDimensionPixelSize(
                                    R.dimen.biometric_prompt_center_vertical_padding
                                )

                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.TOP,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.TOP,
                                verticalPaddingPx,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                                verticalPaddingPx,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.START,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.END,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.END,
                            )

                            nextConstraintSet.constrainHeight(
                                activeViewId,
                                ConstraintSet.WRAP_CONTENT,
                            )
                            nextConstraintSet.constrainWidth(
                                activeViewId,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.setVerticalBias(activeViewId, 0.5f)
                            if (activeViewId != R.id.biometric_flow) {
                                nextConstraintSet.constrainedHeight(activeViewId, true)
                                nextConstraintSet.constrainedWidth(activeViewId, true)
                            }

                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.TOP,
                                activeViewId,
                                ConstraintSet.TOP,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.BOTTOM,
                                activeViewId,
                                ConstraintSet.BOTTOM,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.START,
                                activeViewId,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.END,
                                activeViewId,
                                ConstraintSet.END,
                            )

                            val isLandscape =
                                view.context.resources.configuration.orientation ==
                                    Configuration.ORIENTATION_LANDSCAPE
                            // Set the max width and height
                            val maxPanelWidth =
                                view.resources.getDimensionPixelSize(
                                    if (isDesktop && !isLandscape) {
                                        R.dimen.biometric_dialog_width
                                    } else {
                                        R.dimen.biometric_prompt_panel_max_width
                                    }
                                )
                            val containerHeight =
                                view.height.takeIf { it > 0 }
                                    ?: windowManager.currentWindowMetrics.bounds.height()
                            val maxPanelHeight = containerHeight - (verticalPaddingPx * 2)
                            nextConstraintSet.constrainMaxWidth(activeViewId, maxPanelWidth)
                            nextConstraintSet.constrainMaxHeight(activeViewId, maxPanelHeight)
                            nextConstraintSet.constrainHeight(R.id.panel, 0)
                            nextConstraintSet.constrainWidth(R.id.panel, 0)

                            if (isEmbedded && isBiometric) {
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.START)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.END)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.BOTTOM)
                                val (customWidth, customHeight) = surfaceViewLayoutParams
                                val resolvedWidth =
                                    if (maxPanelWidth > 0 && customWidth > 0) {
                                        minOf(customWidth, maxPanelWidth)
                                    } else if (maxPanelWidth > 0) {
                                        maxPanelWidth
                                    } else {
                                        customWidth
                                    }
                                val resolvedHeight =
                                    if (maxPanelHeight > 0 && customHeight > 0) {
                                        minOf(customHeight, maxPanelHeight)
                                    } else {
                                        customHeight
                                    }
                                if (resolvedWidth > 0 && resolvedHeight > 0) {
                                    nextConstraintSet.constrainWidth(
                                        R.id.surface_view,
                                        resolvedWidth,
                                    )
                                    nextConstraintSet.constrainHeight(
                                        R.id.surface_view,
                                        resolvedHeight,
                                    )
                                    nextConstraintSet.setVisibility(R.id.surface_view, View.VISIBLE)
                                } else {
                                    nextConstraintSet.constrainWidth(R.id.surface_view, 0)
                                    nextConstraintSet.constrainHeight(R.id.surface_view, 0)
                                    nextConstraintSet.setVisibility(R.id.surface_view, View.GONE)
                                }
                                if (maxPanelWidth > 0) {
                                    nextConstraintSet.constrainMaxWidth(
                                        R.id.surface_view,
                                        maxPanelWidth,
                                    )
                                }
                                if (maxPanelHeight > 0) {
                                    nextConstraintSet.constrainMaxHeight(
                                        R.id.surface_view,
                                        maxPanelHeight,
                                    )
                                }
                            } else if (!isEmbedded && isBiometric) {
                                nextConstraintSet.clear(R.id.scrollView, ConstraintSet.START)
                                nextConstraintSet.clear(R.id.scrollView, ConstraintSet.END)
                                nextConstraintSet.clear(R.id.scrollView, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.scrollView, ConstraintSet.BOTTOM)
                                nextConstraintSet.constrainedWidth(R.id.scrollView, false)
                                nextConstraintSet.constrainedHeight(R.id.scrollView, false)
                                val resolvedScrollWidth =
                                    if (maxPanelWidth > 0) {
                                        maxPanelWidth
                                    } else {
                                        ConstraintSet.WRAP_CONTENT
                                    }
                                nextConstraintSet.constrainWidth(
                                    R.id.scrollView,
                                    resolvedScrollWidth,
                                )
                                nextConstraintSet.constrainHeight(
                                    R.id.scrollView,
                                    ConstraintSet.WRAP_CONTENT,
                                )
                                nextConstraintSet.setVisibility(R.id.scrollView, View.VISIBLE)
                                if (maxPanelWidth > 0) {
                                    nextConstraintSet.constrainMaxWidth(
                                        R.id.scrollView,
                                        maxPanelWidth,
                                    )
                                }
                                if (maxPanelHeight > 0) {
                                    nextConstraintSet.constrainMaxHeight(
                                        R.id.scrollView,
                                        maxPanelHeight,
                                    )
                                }
                            }
                        }

                        // Handle hidden views for small prompt, delayed (paused) authentication,
                        // or embedded prompts (which host content inside surface_view)
                        val forceHide =
                            isSmall || !isBiometric || isDelayed || (embeddedBpApi() && isEmbedded)
                        viewsToHideWhenSmall.forEach { view ->
                            view.showContentOrHide(forceHide, nextConstraintSet, hasContentView)
                        }
                        if (!forceHide) {
                            nextConstraintSet.setVisibility(R.id.scrollView, View.VISIBLE)
                        }

                        // In small position, topBarrier anchors to biometric_icon.top,
                        // so apply a negative top margin to panel to give 24dp padding above
                        // the icon.
                        if (isSmall) {
                            nextConstraintSet.setMargin(
                                R.id.panel,
                                ConstraintSet.TOP,
                                (-24 * pxToDp).toInt(),
                            )
                        } else {
                            nextConstraintSet.setMargin(R.id.panel, ConstraintSet.TOP, 0)
                        }

                        // Handle fullscreen credential
                        if (!isLargeScreen && isCredential) {
                            nextConstraintSet.constrainMaxWidth(R.id.panel, 0)
                            nextConstraintSet.setGuidelineBegin(R.id.leftGuideline, 0)
                            nextConstraintSet.setGuidelineBegin(R.id.topGuideline, 0)
                            nextConstraintSet.setGuidelineEnd(R.id.rightGuideline, 0)
                        }

                        // Handle fallback or embedded max width
                        if (
                            isFallback ||
                                (isCredential && isLargeScreen) ||
                                (embeddedBpApi() && isEmbedded)
                        ) {
                            val isLandscape =
                                view.context.resources.configuration.orientation ==
                                    Configuration.ORIENTATION_LANDSCAPE
                            val maxPanelWidth =
                                view.resources.getDimensionPixelSize(
                                    if (isDesktop && !isLandscape) {
                                        R.dimen.biometric_dialog_width
                                    } else {
                                        R.dimen.biometric_prompt_panel_max_width
                                    }
                                )
                            nextConstraintSet.constrainMaxWidth(R.id.panel, maxPanelWidth)
                        }

                        // Handle current active view
                        nextConstraintSet.setVisibility(
                            if (isLargeScreen) {
                                R.id.compose_credential_view
                            } else {
                                R.id.credential_view
                            },
                            if (isCredential) View.VISIBLE else View.GONE,
                        )
                        nextConstraintSet.setVisibility(
                            R.id.fallback_view,
                            if (isFallback) View.VISIBLE else View.GONE,
                        )
                        nextConstraintSet.setVisibility(
                            R.id.auth_screen,
                            if (isBiometric) View.VISIBLE else View.GONE,
                        )
                        val showCloseButton = isBiometric && !viewModel.isEmbeddedPrompt.value
                        nextConstraintSet.setVisibility(
                            R.id.close_button,
                            if (showCloseButton) View.VISIBLE else View.GONE,
                        )
                        if (showCloseButton) {
                            val closeButtonAnchor = if (isSmall) R.id.panel else R.id.scrollView
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.TOP)
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.END)
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.RIGHT)
                            nextConstraintSet.connect(
                                R.id.close_button,
                                ConstraintSet.TOP,
                                closeButtonAnchor,
                                ConstraintSet.TOP,
                                (24 * pxToDp).toInt(),
                            )
                            nextConstraintSet.connect(
                                R.id.close_button,
                                ConstraintSet.END,
                                closeButtonAnchor,
                                ConstraintSet.END,
                                (24 * pxToDp).toInt(),
                            )
                        }

                        // Handle icon visibility
                        val showIcon = isBiometric && !currentState.hideSensorIcon
                        nextConstraintSet.setVisibility(
                            R.id.biometric_icon,
                            if (showIcon) View.VISIBLE else View.GONE,
                        )

                        // Handle icon position and size - center icon is positioned relative to
                        // view
                        nextConstraintSet.constrainWidth(
                            R.id.biometric_icon,
                            currentState.iconSize.first,
                        )
                        nextConstraintSet.constrainHeight(
                            R.id.biometric_icon,
                            currentState.iconSize.second,
                        )
                        if (!currentState.position.isCenter) {
                            currentState.iconPosition.let { iconPosition ->
                                nextConstraintSet.applyMarginConstraint(
                                    R.id.biometric_icon,
                                    ConstraintSet.LEFT,
                                    iconPosition.left,
                                    ConstraintSet.RIGHT,
                                )
                                nextConstraintSet.applyMarginConstraint(
                                    R.id.biometric_icon,
                                    ConstraintSet.RIGHT,
                                    iconPosition.right,
                                    ConstraintSet.LEFT,
                                )
                                nextConstraintSet.applyMarginConstraint(
                                    R.id.biometric_icon,
                                    ConstraintSet.TOP,
                                    iconPosition.top,
                                    ConstraintSet.BOTTOM,
                                )
                                nextConstraintSet.applyMarginConstraint(
                                    R.id.biometric_icon,
                                    ConstraintSet.BOTTOM,
                                    iconPosition.bottom,
                                    ConstraintSet.TOP,
                                )
                            }
                        }

                        // Handle landscape flip logic for embedded prompts
                        if (embeddedBpApi() && isEmbedded) {
                            if (currentState.position == PromptPosition.Left) {
                                nextConstraintSet.setHorizontalBias(R.id.panel, 0.0f)
                            } else if (currentState.position == PromptPosition.Right) {
                                nextConstraintSet.setHorizontalBias(R.id.panel, 1.0f)
                            } else {
                                nextConstraintSet.setHorizontalBias(R.id.panel, 0.5f)
                            }
                        }

                        if (currentState.position.isLeft) {
                            nextConstraintSet.clear(R.id.scrollView, ConstraintSet.LEFT)
                            nextConstraintSet.clear(R.id.scrollView, ConstraintSet.RIGHT)
                            nextConstraintSet.connect(
                                R.id.scrollView,
                                ConstraintSet.LEFT,
                                R.id.midGuideline,
                                ConstraintSet.LEFT,
                            )
                            nextConstraintSet.connect(
                                R.id.scrollView,
                                ConstraintSet.RIGHT,
                                R.id.rightGuideline,
                                ConstraintSet.RIGHT,
                            )
                        }

                        // Constrain button_bar and close_button to the prompt column in
                        // landscape
                        // to avoid overlapping surface_view for embedded prompts
                        if (
                            embeddedBpApi() &&
                                isEmbedded &&
                                (currentState.position == PromptPosition.Left ||
                                    currentState.position == PromptPosition.Right)
                        ) {
                            nextConstraintSet.clear(R.id.button_bar, ConstraintSet.START)
                            nextConstraintSet.clear(R.id.button_bar, ConstraintSet.END)
                            if (currentState.position == PromptPosition.Left) {
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.START,
                                    R.id.leftGuideline,
                                    ConstraintSet.START,
                                )
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.END,
                                    R.id.midGuideline,
                                    ConstraintSet.START,
                                )
                            } else {
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.START,
                                    R.id.midGuideline,
                                    ConstraintSet.START,
                                )
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.END,
                                    R.id.rightGuideline,
                                    ConstraintSet.START,
                                )
                            }
                        }

                        // Handle animation
                        val duration =
                            if (animate) {
                                val previousHide = previousLayoutState?.hideSensorIcon ?: false
                                val currentHide = currentState.hideSensorIcon
                                if (previousHide || currentHide) {
                                    ANIMATE_DELAYED_DURATION_MS
                                } else {
                                    ANIMATE_SMALL_TO_MEDIUM_DURATION_MS
                                }
                            } else {
                                0
                            }

                        val surfaceView = view.findViewById<SurfaceView>(R.id.surface_view)
                        if (surfaceView != null && animate) {
                            val startTopBarrierTop =
                                view.findViewById<View>(R.id.topBarrier)?.top?.takeIf { it > 0 }
                                    ?: previousTopBarrierTop
                            var animationStarted = false
                            val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                                val topBarrier = view.findViewById<View>(R.id.topBarrier)
                                if (topBarrier != null) {
                                    val isLandscape =
                                        currentState.position == PromptPosition.Left ||
                                            currentState.position == PromptPosition.Right
                                    val isCenter = currentState.position.isCenter
                                    val currentTop = topBarrier.top
                                    if (
                                        !isLandscape &&
                                            !isCenter &&
                                            startTopBarrierTop != null &&
                                            !animationStarted
                                    ) {
                                        animationStarted = true
                                        val startTranslationY =
                                            if (embeddedBpApi() && isEmbedded && isDelayed) {
                                                0f
                                            } else {
                                                (startTopBarrierTop - currentTop).toFloat()
                                            }
                                        if (startTranslationY != 0f) {
                                            surfaceView.translationY = startTranslationY
                                            surfaceView
                                                .animate()
                                                .translationY(0f)
                                                .setDuration(duration.toLong())
                                                .setInterpolator(DecelerateInterpolator())
                                                .withEndAction {
                                                    surfaceView.translationY = 0.0f
                                                    surfaceView.requestLayout()
                                                    surfaceView.invalidate()
                                                    surfaceView.sendAccessibilityEvent(
                                                        AccessibilityEvent
                                                            .TYPE_WINDOW_CONTENT_CHANGED
                                                    )
                                                }
                                                .start()
                                        } else {
                                            surfaceView.translationY = 0f
                                        }

                                        if (isLargeScreen) {
                                            val promptViews =
                                                if (embeddedBpApi() && isEmbedded) {
                                                    listOfNotNull(
                                                        view.findViewById<View>(
                                                            R.id.biometric_icon
                                                        ),
                                                        view.findViewById<View>(R.id.indicator),
                                                    )
                                                } else {
                                                    listOfNotNull(
                                                        view.findViewById<View>(R.id.scrollView),
                                                        view.findViewById<View>(
                                                            R.id.biometric_icon
                                                        ),
                                                        view.findViewById<View>(R.id.indicator),
                                                    )
                                                }
                                            if (isDelayed) {
                                                promptViews.forEach { promptView ->
                                                    promptView.animate().cancel()
                                                    promptView.translationY = 0f
                                                    promptView.alpha = 1f
                                                    promptView
                                                        .animate()
                                                        .alpha(0f)
                                                        .setDuration((duration * 2 / 3).toLong())
                                                        .setInterpolator(DecelerateInterpolator())
                                                        .start()
                                                }
                                            } else {
                                                promptViews.forEach { promptView ->
                                                    promptView.animate().cancel()
                                                    promptView.translationY = startTranslationY
                                                    promptView.alpha = 0f
                                                    promptView
                                                        .animate()
                                                        .translationY(0f)
                                                        .alpha(1f)
                                                        .setDuration(duration.toLong())
                                                        .setInterpolator(DecelerateInterpolator())
                                                        .start()
                                                }
                                            }
                                        }
                                    } else if (isLandscape || isCenter) {
                                        surfaceView.translationY = 0f
                                    }
                                    previousTopBarrierTop = currentTop
                                }
                            }
                            view.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
                            activeGlobalLayoutListener = globalLayoutListener
                        } else if (surfaceView != null && !animate) {
                            val topBarrier = view.findViewById<View>(R.id.topBarrier)
                            if (topBarrier != null) {
                                val isLandscape =
                                    currentState.position == PromptPosition.Left ||
                                        currentState.position == PromptPosition.Right
                                val isCenter = currentState.position.isCenter
                                if (isLandscape || isCenter) {
                                    surfaceView.translationY = 0f
                                }
                                if (topBarrier.top > 0) {
                                    previousTopBarrierTop = topBarrier.top
                                } else {
                                    topBarrier.doOnLayout {
                                        if (topBarrier.top > 0) {
                                            previousTopBarrierTop = topBarrier.top
                                        }
                                    }
                                }
                            }
                        }

                        if (animate) {
                            val changeBounds =
                                ChangeBounds().apply { excludeTarget(R.id.surface_view, true) }
                            val fadeOut =
                                Fade(Fade.OUT).apply {
                                    excludeTarget(R.id.surface_view, true)
                                    if (isLargeScreen || (embeddedBpApi() && isEmbedded)) {
                                        excludeTarget(R.id.scrollView, true)
                                        excludeTarget(R.id.biometric_icon, true)
                                        excludeTarget(R.id.indicator, true)
                                    }
                                }
                            val fadeIn =
                                Fade(Fade.IN).apply {
                                    excludeTarget(R.id.surface_view, true)
                                    if (isLargeScreen || (embeddedBpApi() && isEmbedded)) {
                                        excludeTarget(R.id.scrollView, true)
                                        excludeTarget(R.id.biometric_icon, true)
                                        excludeTarget(R.id.indicator, true)
                                    }
                                }
                            val transition =
                                TransitionSet().apply {
                                    ordering = TransitionSet.ORDERING_TOGETHER
                                    addTransition(fadeOut)
                                    addTransition(changeBounds)
                                    addTransition(fadeIn)
                                    setDuration(duration.toLong())
                                    setInterpolator(DecelerateInterpolator())
                                    excludeTarget(R.id.surface_view, true)
                                    if (embeddedBpApi() && isEmbedded) {
                                        addListener(
                                            object : TransitionListenerAdapter() {
                                                override fun onTransitionEnd(
                                                    transition: Transition
                                                ) {
                                                    surfaceView?.translationY = 0f
                                                    surfaceView?.requestLayout()
                                                    surfaceView?.invalidate()
                                                    surfaceView?.sendAccessibilityEvent(
                                                        AccessibilityEvent
                                                            .TYPE_WINDOW_CONTENT_CHANGED
                                                    )
                                                }

                                                override fun onTransitionCancel(
                                                    transition: Transition
                                                ) {
                                                    surfaceView?.translationY = 0f
                                                    surfaceView?.requestLayout()
                                                    surfaceView?.invalidate()
                                                    surfaceView?.sendAccessibilityEvent(
                                                        AccessibilityEvent
                                                            .TYPE_WINDOW_CONTENT_CHANGED
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            TransitionManager.beginDelayedTransition(view, transition)
                        }

                        nextConstraintSet.applyTo(view)

                        // Explicitly apply the referenced IDs to the actual Barrier view
                        // to ensure it is correctly re-evaluated by ConstraintLayout
                        val topBarrier = view.findViewById<Barrier>(R.id.topBarrier)
                        if (topBarrier != null) {
                            topBarrier.referencedIds = referencedIds
                        }

                        previousLayoutState = currentState
                        previousIsDelayed = isDelayed
                        currentPosition = currentState.position
                        currentView = currentState.activeView

                        val isWaitingForEmbeddedSurface =
                            isEmbedded &&
                                isBiometric &&
                                (surfaceViewLayoutParams.first <= 0 ||
                                    surfaceViewLayoutParams.second <= 0)

                        if (isWaitingForEmbeddedSurface) {
                            view.visibility = View.INVISIBLE
                            panelView.visibility = View.INVISIBLE
                        } else {
                            view.visibility = View.VISIBLE
                            panelView.visibility = View.VISIBLE
                        }
                        panelView.invalidateOutline()
                        composeCredentialView?.invalidateOutline()
                    }
            } finally {
                if (activeGlobalLayoutListener != null) {
                    if (view.viewTreeObserver.isAlive) {
                        view.viewTreeObserver.removeOnGlobalLayoutListener(
                            activeGlobalLayoutListener
                        )
                    }
                }
            }
        }
    }
}

private data class LayoutInfo(
    val layoutState: BiometricPromptLayoutState,
    val surfaceViewLayoutParams: Pair<Int, Int>,
    val isEmbedded: Boolean,
    val isDelayed: Boolean,
    val hasContentView: Boolean,
)

private fun View.showContentOrHide(
    forceHide: Boolean = false,
    constraintSet: ConstraintSet? = null,
    hasContentView: Boolean = false,
) {
    val isTextViewWithBlankText = this is TextView && this.text.isBlank()
    val isImageViewWithoutImage = this is ImageView && this.drawable == null
    val isViewGroupWithoutChildren =
        this is ViewGroup &&
            if (id == R.id.customized_view_container) {
                !hasContentView
            } else if (id == R.id.scrollView) {
                false
            } else {
                !this.hasVisibleChildren()
            }
    val newVisibility =
        if (
            forceHide ||
                isTextViewWithBlankText ||
                isImageViewWithoutImage ||
                isViewGroupWithoutChildren
        ) {
            View.GONE
        } else {
            View.VISIBLE
        }
    visibility = newVisibility
    if (id != View.NO_ID && constraintSet != null) {
        constraintSet.setVisibility(id, newVisibility)
    }
}

private fun ViewGroup.hasVisibleChildren(): Boolean {
    for (i in 0 until childCount) {
        val child = getChildAt(i)
        if (child is ConstraintHelper || child is Guideline || child is Barrier || child is Group) {
            continue
        }
        if (child.visibility == View.VISIBLE) {
            if (child is ViewGroup && !child.hasVisibleChildren()) {
                continue
            }
            return true
        }
    }
    return false
}

private fun ConstraintSet.applyMarginConstraint(
    viewId: Int,
    side: Int,
    margin: Int,
    oppositeSide: Int,
) {
    if (margin == 0) return
    clear(viewId, oppositeSide)
    if (side == ConstraintSet.LEFT || side == ConstraintSet.RIGHT) {
        connect(viewId, side, ConstraintSet.PARENT_ID, side)
    }
    setMargin(viewId, side, margin)
}
