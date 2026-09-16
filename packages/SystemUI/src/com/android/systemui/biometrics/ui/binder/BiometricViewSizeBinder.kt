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

import android.animation.Animator
import android.animation.ObjectAnimator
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
import android.transition.TransitionValues
import android.util.TypedValue
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewParent
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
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

// Clearance margin between the indicator message text and mid guideline in two-pane mode
private const val INDICATOR_MESSAGE_SAFETY_MARGIN_DP = 16
// Side padding for the resume/delayed button bar when prompt is in split/delayed mode
internal const val RESUME_BUTTON_SIDE_PADDING_DP = 24
// Tolerance threshold to determine whether app content dimensions are at or near maximum allowed
// dimension
internal const val MAX_DIMENSION_TOLERANCE_DP = 40
// Top padding applied to panel in small position above biometric icon
private const val SMALL_POSITION_TOP_PADDING_DP = 24
// Bottom margin to parent container in portrait/bottom mode
private const val BOTTOM_GUIDELINE_PADDING_DP = 40
// Margin for the close button from panel/scrollView bounds
private const val CLOSE_BUTTON_MARGIN_DP = 24
// Alpha threshold below which view animations are considered incomplete
private const val ALPHA_ANIMATION_COMPLETE_THRESHOLD = 0.99f
// Translation threshold in pixels above which view animations are considered incomplete
private const val TRANSLATION_ANIMATION_COMPLETE_THRESHOLD_PX = 1f

/** Helper for [BiometricViewBinder] to handle resize transitions. */
object BiometricViewSizeBinder {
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
        val isDesktop = viewModel.isDesktop
        val windowManager = WindowManagerUtils.getWindowManager(view.context)

        val panelView = view.requireViewById<View>(R.id.panel)
        val cornerRadiusPx =
            view.resources.getDimensionPixelSize(R.dimen.biometric_dialog_corner_size)
        val pxToDp =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                1f,
                view.resources.displayMetrics,
            )

        var currentPosition: PromptPosition = PromptPosition.Bottom
        var currentView: BiometricPromptView? = null
        var currentIsDelayed: Boolean = false
        var previousLayoutState: BiometricPromptLayoutState? = null
        var previousIsDelayed: Boolean? = null
        var previousTopBarrierTop: Int? = null
        var previousSurfaceViewLeft: Int? = null
        var previousSurfaceViewTop: Int? = null
        panelView.clipToOutline = true
        val panelOutlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (!isLargeScreen && currentView == BiometricPromptView.CREDENTIAL) {
                        outline.setRect(0, 0, view.width, view.height)
                        return
                    }
                    val isLargeScreenOrDesktop =
                        isDesktop || view.resources.configuration.smallestScreenWidthDp >= 600
                    if (currentView == BiometricPromptView.FALLBACK && !isLargeScreenOrDesktop) {
                        outline.setRoundRect(
                            0,
                            0,
                            view.width,
                            view.height + cornerRadiusPx,
                            cornerRadiusPx.toFloat(),
                        )
                        return
                    }
                    when (currentPosition) {
                        PromptPosition.Center -> {
                            // All 4 corners are rounded
                            outline.setRoundRect(
                                0,
                                0,
                                view.width,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }

                        PromptPosition.Right -> {
                            // Top-left and bottom-left corners are rounded
                            outline.setRoundRect(
                                0,
                                0,
                                view.width + cornerRadiusPx,
                                view.height,
                                cornerRadiusPx.toFloat(),
                            )
                        }

                        PromptPosition.Left -> {
                            // Top-right and bottom-right corners are rounded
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
                            // Top-left and top-right corners are rounded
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
        panelView.clipToOutline = true
        panelView.outlineProvider = panelOutlineProvider
        panelView.addOnLayoutChangeListener {
            v,
            left,
            top,
            right,
            bottom,
            oldLeft,
            oldTop,
            oldRight,
            oldBottom ->
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                v.invalidateOutline()
                view.findViewById<SurfaceView>(R.id.surface_view)?.invalidateOutline()
                view.findViewById<View>(R.id.fallback_view)?.invalidateOutline()
            }
        }

        view
            .findViewById<View>(R.id.compose_credential_view)
            ?.applyOutlineProvider(panelOutlineProvider)
        view.findViewById<View>(R.id.fallback_view)?.applyOutlineProvider(panelOutlineProvider)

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
            var activePreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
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
                        val isLandscapeLeftPromptPosition =
                            !isLargeScreen && currentState.position == PromptPosition.Left
                        val arePromptAnimationsComplete =
                            if (isLandscapeLeftPromptPosition) {
                                arePromptAnimationsComplete(view)
                            } else {
                                view.alpha >= 1f
                            }
                        val animate =
                            previousLayoutState != null &&
                                previousIsDelayed != null &&
                                view.alpha >= 1f &&
                                arePromptAnimationsComplete &&
                                (previousLayoutState != currentState ||
                                    previousIsDelayed != isDelayed)
                        if (animate && activePreDrawListener != null) {
                            if (view.viewTreeObserver.isAlive) {
                                view.viewTreeObserver.removeOnPreDrawListener(activePreDrawListener)
                            }
                            activePreDrawListener = null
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
                                isEmbedded ->
                                    intArrayOf(R.id.biometric_icon, R.id.indicator, R.id.button_bar)
                                else ->
                                    intArrayOf(
                                        R.id.scrollView,
                                        R.id.indicator,
                                        R.id.biometric_icon,
                                        R.id.button_bar,
                                    )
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
                        val midGuideline =
                            calculateMidGuideline(
                                view = view,
                                windowManager = windowManager,
                                currentState = currentState,
                                isEmbedded = isEmbedded,
                                isBiometric = isBiometric,
                                isDelayed = isDelayed,
                                pxToDp = pxToDp,
                            )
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
                                nextConstraintSet.setGuidelineBegin(R.id.midGuideline, midGuideline)
                            }
                        }

                        if (view.findViewById<View>(R.id.surface_view) != null) {
                            val position = currentState.position
                            if (embeddedBpApi() && isEmbedded && isBiometric) {
                                val surfaceViewVisibility = View.VISIBLE
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.START)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.END)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.BOTTOM)

                                if (
                                    position == PromptPosition.Right ||
                                        position == PromptPosition.Left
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
                                    nextConstraintSet.setVisibility(R.id.panel, View.VISIBLE)

                                    val isLandscape =
                                        view.context.resources.configuration.orientation ==
                                            Configuration.ORIENTATION_LANDSCAPE
                                    val maxPanelWidth =
                                        view.resources.getDimensionPixelSize(
                                            if (embeddedBpApi() && isEmbedded && isLandscape) {
                                                R.dimen.embedded_biometric_prompt_panel_max_size
                                            } else {
                                                R.dimen.biometric_prompt_panel_max_width
                                            }
                                        )

                                    val (customWidth, customHeight) =
                                        viewModel.surfaceViewLayoutParams.value
                                    val containerWidth =
                                        view.width.takeIf { it > 0 }
                                            ?: windowManager.currentWindowMetrics.bounds.width()
                                    val buttonBar = view.findViewById<View>(R.id.button_bar)
                                    val buttonBarWidth =
                                        EmbeddedSurfaceViewBinder.getButtonBarWidth(
                                            buttonBar,
                                            pxToDp,
                                            isDelayed,
                                        )
                                    val resumeButtonPadding =
                                        (RESUME_BUTTON_SIDE_PADDING_DP * pxToDp).toInt()
                                    val midValue = midGuideline

                                    val fallbackAvailable =
                                        if (isDelayed) {
                                            (containerWidth - buttonBarWidth - resumeButtonPadding)
                                        } else {
                                            containerWidth / 2
                                        }
                                    val availableWidth =
                                        if (position == PromptPosition.Right) {
                                            if (midValue > 0) midValue else fallbackAvailable
                                        } else {
                                            if (midValue > 0) {
                                                (containerWidth - midValue)
                                            } else {
                                                fallbackAvailable
                                            }
                                        }
                                    val panelWidth =
                                        if (position == PromptPosition.Right) {
                                            (containerWidth - midValue).coerceAtLeast(0)
                                        } else {
                                            midValue
                                        }
                                    val maxAllowedSurfaceWidth =
                                        (maxPanelWidth - panelWidth).coerceAtLeast(0)
                                    val columnWidth = minOf(availableWidth, maxAllowedSurfaceWidth)

                                    if (position == PromptPosition.Right) {
                                        nextConstraintSet.connect(
                                            R.id.surface_view,
                                            ConstraintSet.END,
                                            if (isDelayed) R.id.button_bar else R.id.midGuideline,
                                            ConstraintSet.START,
                                        )
                                        nextConstraintSet.connect(
                                            R.id.surface_view,
                                            ConstraintSet.START,
                                            ConstraintSet.PARENT_ID,
                                            ConstraintSet.START,
                                        )
                                        nextConstraintSet.setHorizontalBias(R.id.surface_view, 1f)
                                    } else {
                                        nextConstraintSet.connect(
                                            R.id.surface_view,
                                            ConstraintSet.START,
                                            if (isDelayed) R.id.button_bar else R.id.midGuideline,
                                            ConstraintSet.END,
                                        )
                                        nextConstraintSet.connect(
                                            R.id.surface_view,
                                            ConstraintSet.END,
                                            ConstraintSet.PARENT_ID,
                                            ConstraintSet.END,
                                        )
                                        nextConstraintSet.setHorizontalBias(R.id.surface_view, 0f)
                                    }
                                    if (customWidth > 0 && customHeight > 0) {
                                        // Bound the client app-provided dimensions by the
                                        // calculated available space
                                        val (maxWidthResumed, _) =
                                            EmbeddedSurfaceViewBinder.calculateAvailableDimensions(
                                                view,
                                                isDelayed = false,
                                            )
                                        val isFillingMaxWidth =
                                            isAtMaxDimension(
                                                customWidth,
                                                columnWidth,
                                                maxWidthResumed,
                                                MAX_DIMENSION_TOLERANCE_DP * pxToDp,
                                            )
                                        val resolvedWidth =
                                            if (isFillingMaxWidth) {
                                                ConstraintSet.MATCH_CONSTRAINT
                                            } else if (columnWidth > 0) {
                                                minOf(customWidth, columnWidth)
                                            } else {
                                                customWidth
                                            }
                                        val resolvedHeight = ConstraintSet.MATCH_CONSTRAINT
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
                                            ConstraintSet.WRAP_CONTENT,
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
                                    val topGuideline = view.findViewById<View>(R.id.topGuideline)
                                    val topTargetId = topGuideline?.id ?: ConstraintSet.PARENT_ID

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
                                    val (customWidth, customHeight) =
                                        viewModel.surfaceViewLayoutParams.value
                                    val panelAnchorId = R.id.surface_view
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.TOP,
                                        panelAnchorId,
                                        ConstraintSet.TOP,
                                    )
                                    val (maxWidth, maxHeight) =
                                        EmbeddedSurfaceViewBinder.calculateAvailableDimensions(
                                            view,
                                            isDelayed,
                                        )
                                    val (_, maxHeightResumed) =
                                        if (isDelayed) {
                                            EmbeddedSurfaceViewBinder.calculateAvailableDimensions(
                                                view,
                                                isDelayed = false,
                                            )
                                        } else {
                                            Pair(maxWidth, maxHeight)
                                        }
                                    val isFillingMaxHeight =
                                        isFillingMaxHeight(
                                            customHeight,
                                            maxHeight,
                                            maxHeightResumed,
                                        )

                                    nextConstraintSet.setVerticalBias(
                                        R.id.surface_view,
                                        if (isFillingMaxHeight) 0.0f else 1.0f,
                                    )

                                    if (customWidth > 0 && customHeight > 0) {
                                        // Bound the client app-provided dimensions by the
                                        // calculated available space
                                        val resolvedWidth = ConstraintSet.MATCH_CONSTRAINT
                                        val resolvedHeight =
                                            if (isFillingMaxHeight && maxHeight > 0) {
                                                maxHeight
                                            } else if (maxHeight > 0) {
                                                minOf(customHeight, maxHeight)
                                            } else {
                                                0
                                            }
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
                                        nextConstraintSet.constrainMaxWidth(
                                            R.id.surface_view,
                                            maxWidth,
                                        )
                                    }
                                    if (maxHeight > 0) {
                                        nextConstraintSet.constrainMaxHeight(
                                            R.id.surface_view,
                                            maxHeight,
                                        )
                                    }
                                }
                            } else {
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.START)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.END)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.BOTTOM)
                                nextConstraintSet.setVisibility(R.id.surface_view, View.GONE)
                                if (
                                    position == PromptPosition.Right ||
                                        position == PromptPosition.Left
                                ) {
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.TOP,
                                        ConstraintSet.PARENT_ID,
                                        ConstraintSet.TOP,
                                    )
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.BOTTOM,
                                        ConstraintSet.PARENT_ID,
                                        ConstraintSet.BOTTOM,
                                    )
                                    nextConstraintSet.constrainHeight(
                                        R.id.panel,
                                        ConstraintSet.MATCH_CONSTRAINT,
                                    )
                                } else if (!currentState.position.isCenter) {
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.TOP,
                                        R.id.topBarrier,
                                        ConstraintSet.TOP,
                                    )
                                }
                            }
                        }

                        // Handle content visibility
                        val isSmall = currentState.size.isSmall

                        // Handle center positioning for large screen or desktop
                        if (currentState.position.isCenter && (isLargeScreen || isDesktop)) {
                            val activeViewId =
                                when {
                                    isFallback -> R.id.fallback_view
                                    isCredential ->
                                        if (isLargeScreen) {
                                            R.id.compose_credential_view
                                        } else {
                                            R.id.credential_view
                                        }
                                    else -> R.id.biometric_flow
                                }

                            nextConstraintSet.clear(R.id.panel)
                            nextConstraintSet.clear(activeViewId)

                            if (activeViewId == R.id.biometric_flow) {
                                nextConstraintSet.setVisibility(R.id.biometric_flow, View.VISIBLE)
                                val flow = view.findViewById<Flow>(R.id.biometric_flow)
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
                                flow?.referencedIds = flowIds
                                nextConstraintSet.setReferencedIds(R.id.biometric_flow, *flowIds)
                                if (isDesktop) {
                                    flow?.setHorizontalAlign(Flow.HORIZONTAL_ALIGN_CENTER)
                                    flow?.setHorizontalBias(0.5f)
                                    val verticalGap =
                                        if (isEmbedded && isDelayed) {
                                            0
                                        } else {
                                            view.resources.getDimensionPixelSize(
                                                R.dimen.biometric_prompt_center_vertical_spacing
                                            )
                                        }
                                    flow?.setVerticalGap(verticalGap)
                                }
                            }

                            val verticalPaddingPx =
                                view.resources.getDimensionPixelSize(
                                    R.dimen.biometric_prompt_center_vertical_padding
                                )
                            val windowBounds =
                                if (isDesktop && embeddedBpApi() && isEmbedded && isBiometric) {
                                    EmbeddedSurfaceViewBinder.getDesktopLaunchingWindowBounds(
                                        view.context,
                                        viewModel.opPackageName.value,
                                    )
                                } else null
                            val screenWidth =
                                view.width.takeIf { it > 0 }
                                    ?: windowManager.currentWindowMetrics.bounds.width()
                            val screenHeight =
                                view.height.takeIf { it > 0 }
                                    ?: windowManager.currentWindowMetrics.bounds.height()

                            val topPadding =
                                if (windowBounds != null) {
                                    windowBounds.top + verticalPaddingPx
                                } else {
                                    verticalPaddingPx
                                }
                            val bottomPadding =
                                if (windowBounds != null) {
                                    (screenHeight - windowBounds.bottom).coerceAtLeast(0) +
                                        verticalPaddingPx
                                } else {
                                    verticalPaddingPx
                                }
                            val horizontalPaddingPx =
                                (EmbeddedSurfaceViewBinder.DESKTOP_WINDOW_HORIZONTAL_PADDING_DP *
                                        pxToDp)
                                    .toInt()
                            val startPadding =
                                if (windowBounds != null) {
                                    windowBounds.left + horizontalPaddingPx
                                } else {
                                    0
                                }
                            val endPadding =
                                if (windowBounds != null) {
                                    (screenWidth - windowBounds.right).coerceAtLeast(0) +
                                        horizontalPaddingPx
                                } else {
                                    0
                                }

                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.TOP,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.TOP,
                                topPadding,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                                bottomPadding,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.START,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.START,
                                startPadding,
                            )
                            nextConstraintSet.connect(
                                activeViewId,
                                ConstraintSet.END,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.END,
                                endPadding,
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

                            val maxPanelWidth =
                                if (isDesktop && embeddedBpApi() && isEmbedded && isBiometric) {
                                    val targetWindowWidth =
                                        windowBounds?.width()?.takeIf { it > 0 } ?: screenWidth
                                    val maxEmbeddedWidth =
                                        view.resources.getDimensionPixelSize(
                                            R.dimen.embedded_biometric_prompt_panel_max_size
                                        )
                                    val desktopHorizontalPaddingPx =
                                        (EmbeddedSurfaceViewBinder
                                                .DESKTOP_WINDOW_HORIZONTAL_PADDING_DP * pxToDp)
                                            .toInt()
                                    minOf(
                                            targetWindowWidth - (desktopHorizontalPaddingPx * 2),
                                            maxEmbeddedWidth,
                                        )
                                        .coerceAtLeast(0)
                                } else {
                                    view.resources.getDimensionPixelSize(
                                        R.dimen.biometric_prompt_panel_max_width
                                    )
                                }
                            val containerHeight =
                                view.height.takeIf { it > 0 }
                                    ?: windowManager.currentWindowMetrics.bounds.height()
                            val maxPanelHeight =
                                if (isDesktop && embeddedBpApi() && isEmbedded && isBiometric) {
                                    val targetWindowHeight =
                                        windowBounds?.height()?.takeIf { it > 0 } ?: containerHeight
                                    val maxEmbeddedHeight =
                                        view.resources.getDimensionPixelSize(
                                            R.dimen.embedded_biometric_prompt_panel_max_size
                                        )
                                    minOf(
                                            targetWindowHeight - (verticalPaddingPx * 2),
                                            maxEmbeddedHeight,
                                        )
                                        .coerceAtLeast(0)
                                } else if (embeddedBpApi() && isEmbedded && isBiometric) {
                                    val maxEmbeddedHeight =
                                        view.resources.getDimensionPixelSize(
                                            R.dimen.embedded_biometric_prompt_panel_max_size
                                        )
                                    minOf(
                                        containerHeight - (verticalPaddingPx * 2),
                                        maxEmbeddedHeight,
                                    )
                                } else {
                                    containerHeight - (verticalPaddingPx * 2)
                                }
                            nextConstraintSet.constrainMaxWidth(activeViewId, maxPanelWidth)
                            nextConstraintSet.constrainMaxHeight(activeViewId, maxPanelHeight)
                            nextConstraintSet.constrainHeight(R.id.panel, 0)
                            nextConstraintSet.constrainWidth(R.id.panel, 0)

                            if (isEmbedded && isBiometric) {
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.START)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.END)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.surface_view, ConstraintSet.BOTTOM)
                                val promptViewsHeight =
                                    if (isDesktop) {
                                        EmbeddedSurfaceViewBinder.getDesktopPromptViewsHeight(
                                            view,
                                            pxToDp,
                                            isDelayed,
                                        )
                                    } else {
                                        0
                                    }
                                val maxAllowedSurfaceHeight =
                                    if (isDesktop) {
                                        (maxPanelHeight - promptViewsHeight).coerceAtLeast(0)
                                    } else {
                                        maxPanelHeight
                                    }
                                val (_, customHeight) = surfaceViewLayoutParams
                                val resolvedWidth =
                                    if (maxPanelWidth > 0) {
                                        maxPanelWidth
                                    } else {
                                        ConstraintSet.MATCH_CONSTRAINT
                                    }
                                val resolvedHeight =
                                    if (maxAllowedSurfaceHeight > 0 && customHeight > 0) {
                                        minOf(customHeight, maxAllowedSurfaceHeight)
                                    } else if (maxAllowedSurfaceHeight > 0 && isDesktop) {
                                        maxAllowedSurfaceHeight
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
                                if (maxAllowedSurfaceHeight > 0) {
                                    nextConstraintSet.constrainMaxHeight(
                                        R.id.surface_view,
                                        maxAllowedSurfaceHeight,
                                    )
                                }
                                if (isDesktop) {
                                    nextConstraintSet.setHorizontalBias(R.id.surface_view, 0.5f)
                                    if (resolvedWidth > 0) {
                                        val minPanelWidth =
                                            view.resources.getDimensionPixelSize(
                                                R.dimen.biometric_dialog_width
                                            )
                                        val targetPanelWidth =
                                            minOf(
                                                maxOf(resolvedWidth, minPanelWidth),
                                                maxPanelWidth,
                                            )
                                        nextConstraintSet.constrainWidth(
                                            activeViewId,
                                            targetPanelWidth,
                                        )
                                    }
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

                        // Handle hidden views for small prompt, delayed/paused authentication,
                        // or embedded prompts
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
                        if (
                            isSmall &&
                                !(embeddedBpApi() && isEmbedded) &&
                                currentState.position != PromptPosition.Left &&
                                currentState.position != PromptPosition.Right
                        ) {
                            nextConstraintSet.setMargin(
                                R.id.panel,
                                ConstraintSet.TOP,
                                (-SMALL_POSITION_TOP_PADDING_DP * pxToDp).toInt(),
                            )
                        } else {
                            nextConstraintSet.setMargin(R.id.panel, ConstraintSet.TOP, 0)
                        }

                        // Legacy XML credential views (Automotive/Watch) always require
                        // fullscreen constraints regardless of PromptPosition.Bottom, while
                        // fallback views only go fullscreen on non-bottom positions.
                        if (
                            !isLargeScreen &&
                                (isCredential ||
                                    (isFallback && currentState.position != PromptPosition.Bottom))
                        ) {
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.START,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.END,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.END,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.TOP,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.TOP,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                            )
                            nextConstraintSet.constrainWidth(
                                R.id.panel,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.constrainHeight(
                                R.id.panel,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.constrainMaxWidth(R.id.panel, ConstraintSet.UNSET)
                            nextConstraintSet.constrainMaxHeight(R.id.panel, ConstraintSet.UNSET)

                            val activeCredentialId =
                                if (isFallback) {
                                    R.id.fallback_view
                                } else if (isLargeScreen) {
                                    R.id.compose_credential_view
                                } else {
                                    R.id.credential_view
                                }
                            nextConstraintSet.connect(
                                activeCredentialId,
                                ConstraintSet.START,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                activeCredentialId,
                                ConstraintSet.END,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.END,
                            )
                            nextConstraintSet.connect(
                                activeCredentialId,
                                ConstraintSet.TOP,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.TOP,
                            )
                            nextConstraintSet.connect(
                                activeCredentialId,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                            )
                            nextConstraintSet.constrainWidth(
                                activeCredentialId,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.constrainHeight(
                                activeCredentialId,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.constrainMaxWidth(
                                activeCredentialId,
                                ConstraintSet.UNSET,
                            )
                            nextConstraintSet.constrainMaxHeight(
                                activeCredentialId,
                                ConstraintSet.UNSET,
                            )

                            nextConstraintSet.setGuidelineBegin(R.id.leftGuideline, 0)
                            nextConstraintSet.setGuidelineEnd(
                                R.id.leftGuideline,
                                ConstraintSet.UNSET,
                            )
                            nextConstraintSet.setGuidelineBegin(R.id.topGuideline, 0)
                            nextConstraintSet.setGuidelineEnd(
                                R.id.topGuideline,
                                ConstraintSet.UNSET,
                            )
                            nextConstraintSet.setGuidelineEnd(R.id.rightGuideline, 0)
                            nextConstraintSet.setGuidelineBegin(
                                R.id.rightGuideline,
                                ConstraintSet.UNSET,
                            )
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
                            val isLandscapeEmbedded =
                                embeddedBpApi() &&
                                    isEmbedded &&
                                    isLandscape &&
                                    isBiometric &&
                                    (currentState.position == PromptPosition.Left ||
                                        currentState.position == PromptPosition.Right)
                            if (isLandscapeEmbedded) {
                                if (currentState.position == PromptPosition.Right) {
                                    // Panel extends from start of surface_view to rightGuideline
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.START,
                                        if (isBiometric) R.id.surface_view else R.id.leftGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.END,
                                        R.id.rightGuideline,
                                        ConstraintSet.END,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.panel, 1f)
                                } else if (currentState.position == PromptPosition.Left) {
                                    // Panel extends from left guideline to end of surface_view
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.START,
                                        R.id.leftGuideline,
                                        ConstraintSet.START,
                                    )
                                    nextConstraintSet.connect(
                                        R.id.panel,
                                        ConstraintSet.END,
                                        if (isBiometric) R.id.surface_view else R.id.rightGuideline,
                                        ConstraintSet.END,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.panel, 0f)
                                }
                                nextConstraintSet.connect(
                                    R.id.panel,
                                    ConstraintSet.TOP,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.TOP,
                                )
                                nextConstraintSet.connect(
                                    R.id.panel,
                                    ConstraintSet.BOTTOM,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.BOTTOM,
                                )
                                nextConstraintSet.constrainWidth(
                                    R.id.panel,
                                    ConstraintSet.MATCH_CONSTRAINT,
                                )
                                nextConstraintSet.constrainHeight(
                                    R.id.panel,
                                    ConstraintSet.MATCH_CONSTRAINT,
                                )
                                val maxPanelWidth =
                                    view.resources.getDimensionPixelSize(
                                        R.dimen.embedded_biometric_prompt_panel_max_size
                                    )
                                nextConstraintSet.constrainMaxWidth(R.id.panel, maxPanelWidth)
                            } else {
                                val maxPanelWidth =
                                    view.resources.getDimensionPixelSize(
                                        if (
                                            embeddedBpApi() &&
                                                isEmbedded &&
                                                isLandscape &&
                                                isBiometric
                                        ) {
                                            R.dimen.embedded_biometric_prompt_panel_max_size
                                        } else {
                                            R.dimen.biometric_prompt_panel_max_width
                                        }
                                    )
                                nextConstraintSet.constrainMaxWidth(R.id.panel, maxPanelWidth)
                            }
                        }

                        nextConstraintSet.setVisibility(
                            if (isLargeScreen) {
                                R.id.compose_credential_view
                            } else {
                                R.id.credential_view
                            },
                            if (isCredential) View.VISIBLE else View.GONE,
                        )
                        nextConstraintSet.setVisibility(
                            if (isLargeScreen) {
                                R.id.credential_view
                            } else {
                                R.id.compose_credential_view
                            },
                            View.GONE,
                        )
                        if (
                            isCredential &&
                                isLargeScreen &&
                                currentState.position == PromptPosition.Bottom
                        ) {
                            nextConstraintSet.clear(R.id.compose_credential_view, ConstraintSet.TOP)
                            nextConstraintSet.connect(
                                R.id.compose_credential_view,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                                (BOTTOM_GUIDELINE_PADDING_DP * pxToDp).toInt(),
                            )
                            nextConstraintSet.connect(
                                R.id.compose_credential_view,
                                ConstraintSet.START,
                                R.id.panel,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                R.id.compose_credential_view,
                                ConstraintSet.END,
                                R.id.panel,
                                ConstraintSet.END,
                            )
                            nextConstraintSet.constrainWidth(
                                R.id.compose_credential_view,
                                ConstraintSet.MATCH_CONSTRAINT,
                            )
                            nextConstraintSet.constrainHeight(
                                R.id.compose_credential_view,
                                ConstraintSet.WRAP_CONTENT,
                            )
                            nextConstraintSet.constrainedHeight(R.id.compose_credential_view, false)
                        }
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
                            val closeButtonMarginPx = (CLOSE_BUTTON_MARGIN_DP * pxToDp).toInt()
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.TOP)
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.END)
                            nextConstraintSet.clear(R.id.close_button, ConstraintSet.RIGHT)
                            nextConstraintSet.connect(
                                R.id.close_button,
                                ConstraintSet.TOP,
                                closeButtonAnchor,
                                ConstraintSet.TOP,
                                closeButtonMarginPx,
                            )
                            nextConstraintSet.connect(
                                R.id.close_button,
                                ConstraintSet.END,
                                closeButtonAnchor,
                                ConstraintSet.END,
                                closeButtonMarginPx,
                            )
                        }

                        // Handle icon and indicator visibility for embedded prompt
                        if (embeddedBpApi() && isEmbedded) {
                            if (isBiometric) {
                                val iconView = view.findViewById<View>(R.id.biometric_icon)
                                val indicatorView = view.findViewById<View>(R.id.indicator)
                                val isInitialDelayed = previousIsDelayed == null && isDelayed
                                val wasNotBiometric =
                                    (previousLayoutState != null &&
                                        previousLayoutState?.activeView !=
                                            BiometricPromptView.BIOMETRIC) ||
                                        iconView?.visibility == View.GONE
                                val iconVisibility =
                                    if (isDelayed && (isDesktop || isInitialDelayed)) {
                                        if (isDesktop) View.GONE else View.INVISIBLE
                                    } else if (wasNotBiometric) {
                                        if (isDelayed) {
                                            if (isDesktop) View.GONE else View.INVISIBLE
                                        } else {
                                            View.VISIBLE
                                        }
                                    } else {
                                        iconView?.visibility ?: View.VISIBLE
                                    }
                                val iconAlpha =
                                    if (isDelayed && (isDesktop || isInitialDelayed)) {
                                        0f
                                    } else if (wasNotBiometric) {
                                        if (isDelayed) 0f else 1f
                                    } else {
                                        iconView?.alpha ?: 1f
                                    }
                                val indicatorVisibility =
                                    if (isDelayed && (isDesktop || isInitialDelayed)) {
                                        if (isDesktop) View.GONE else View.INVISIBLE
                                    } else if (wasNotBiometric) {
                                        if (isDelayed) {
                                            if (isDesktop) View.GONE else View.INVISIBLE
                                        } else if (
                                            (indicatorView as? TextView)?.text?.isNotBlank() == true
                                        ) {
                                            View.VISIBLE
                                        } else {
                                            View.INVISIBLE
                                        }
                                    } else {
                                        indicatorView?.visibility ?: View.VISIBLE
                                    }
                                val indicatorAlpha =
                                    if (isDelayed && (isDesktop || isInitialDelayed)) {
                                        0f
                                    } else if (wasNotBiometric) {
                                        if (isDelayed) 0f else 1f
                                    } else {
                                        indicatorView?.alpha ?: 1f
                                    }

                                nextConstraintSet.setVisibility(R.id.biometric_icon, iconVisibility)
                                nextConstraintSet.setAlpha(R.id.biometric_icon, iconAlpha)
                                nextConstraintSet.setVisibility(R.id.indicator, indicatorVisibility)
                                nextConstraintSet.setAlpha(R.id.indicator, indicatorAlpha)
                            } else {
                                nextConstraintSet.setVisibility(R.id.biometric_icon, View.GONE)
                                nextConstraintSet.setVisibility(R.id.indicator, View.GONE)
                            }
                        } else {
                            val showIcon = isBiometric && !currentState.hideSensorIcon
                            nextConstraintSet.setVisibility(
                                R.id.biometric_icon,
                                if (showIcon) View.VISIBLE else View.GONE,
                            )
                        }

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

                        // Handle landscape panel horizontal bias
                        if (isFallback && !currentState.position.isCenter) {
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.START,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.START,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.END,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.END,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.TOP,
                                R.id.topBarrier,
                                ConstraintSet.TOP,
                            )
                            nextConstraintSet.connect(
                                R.id.panel,
                                ConstraintSet.BOTTOM,
                                ConstraintSet.PARENT_ID,
                                ConstraintSet.BOTTOM,
                            )
                            nextConstraintSet.setHorizontalBias(R.id.panel, 0.5f)
                            val maxPanelWidth =
                                view.resources.getDimensionPixelSize(
                                    R.dimen.biometric_prompt_panel_max_width
                                )
                            nextConstraintSet.constrainMaxWidth(R.id.panel, maxPanelWidth)
                        } else if (currentState.position == PromptPosition.Left) {
                            nextConstraintSet.setHorizontalBias(R.id.panel, 0.0f)
                        } else if (currentState.position == PromptPosition.Right) {
                            nextConstraintSet.setHorizontalBias(R.id.panel, 1.0f)
                        } else {
                            nextConstraintSet.setHorizontalBias(R.id.panel, 0.5f)
                        }

                        if (currentState.position.isLeft && !isEmbedded) {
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
                                    ConstraintSet.END,
                                )
                            }

                            if (isDelayed) {
                                val resumeButtonPadding =
                                    (RESUME_BUTTON_SIDE_PADDING_DP * pxToDp).toInt()
                                nextConstraintSet.constrainWidth(
                                    R.id.button_bar,
                                    ConstraintSet.WRAP_CONTENT,
                                )
                                if (currentState.position == PromptPosition.Right) {
                                    nextConstraintSet.connect(
                                        R.id.button_bar,
                                        ConstraintSet.END,
                                        R.id.rightGuideline,
                                        ConstraintSet.END,
                                        resumeButtonPadding,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.button_bar, 1.0f)
                                } else {
                                    nextConstraintSet.connect(
                                        R.id.button_bar,
                                        ConstraintSet.START,
                                        R.id.leftGuideline,
                                        ConstraintSet.START,
                                        resumeButtonPadding,
                                    )
                                    nextConstraintSet.setHorizontalBias(R.id.button_bar, 0.0f)
                                }
                                nextConstraintSet.clear(R.id.button_bar, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.button_bar, ConstraintSet.BOTTOM)
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.TOP,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.TOP,
                                )
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.BOTTOM,
                                    ConstraintSet.PARENT_ID,
                                    ConstraintSet.BOTTOM,
                                )
                                nextConstraintSet.setVerticalBias(R.id.button_bar, 0.5f)
                            } else {
                                nextConstraintSet.setMargin(R.id.button_bar, ConstraintSet.START, 0)
                                nextConstraintSet.setMargin(R.id.button_bar, ConstraintSet.END, 0)
                                nextConstraintSet.constrainWidth(
                                    R.id.button_bar,
                                    ConstraintSet.MATCH_CONSTRAINT,
                                )
                                nextConstraintSet.setHorizontalBias(R.id.button_bar, 0.5f)
                                nextConstraintSet.clear(R.id.button_bar, ConstraintSet.TOP)
                                nextConstraintSet.clear(R.id.button_bar, ConstraintSet.BOTTOM)
                                nextConstraintSet.connect(
                                    R.id.button_bar,
                                    ConstraintSet.BOTTOM,
                                    R.id.bottomGuideline,
                                    ConstraintSet.BOTTOM,
                                )
                                nextConstraintSet.setVerticalBias(R.id.button_bar, 1.0f)
                            }
                        }

                        if (!isBiometric) {
                            val iconView = view.findViewById<View>(R.id.biometric_icon)
                            val indicatorView = view.findViewById<View>(R.id.indicator)
                            iconView?.animate()?.cancel()
                            iconView?.visibility = View.GONE
                            indicatorView?.animate()?.cancel()
                            indicatorView?.visibility = View.GONE
                        } else {
                            val iconView = view.findViewById<View>(R.id.biometric_icon)
                            val indicatorView = view.findViewById<View>(R.id.indicator)
                            val wasNotBiometric =
                                (previousLayoutState != null &&
                                    previousLayoutState?.activeView !=
                                        BiometricPromptView.BIOMETRIC) ||
                                    iconView?.visibility == View.GONE
                            if (wasNotBiometric) {
                                iconView?.animate()?.cancel()
                                iconView?.visibility =
                                    if (isDelayed) {
                                        if (isDesktop) View.GONE else View.INVISIBLE
                                    } else {
                                        View.VISIBLE
                                    }
                                iconView?.alpha = if (isDelayed) 0f else 1f
                                indicatorView?.animate()?.cancel()
                                indicatorView?.visibility =
                                    if (isDelayed) {
                                        if (isDesktop) View.GONE else View.INVISIBLE
                                    } else if (
                                        (indicatorView as? TextView)?.text?.isNotBlank() == true
                                    ) {
                                        View.VISIBLE
                                    } else {
                                        View.INVISIBLE
                                    }
                                indicatorView?.alpha = if (isDelayed) 0f else 1f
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
                        val startSurfaceViewLeft =
                            if (
                                surfaceView != null &&
                                    animate &&
                                    isBiometric &&
                                    previousLayoutState?.activeView == BiometricPromptView.BIOMETRIC
                            ) {
                                surfaceView.left.takeIf { it > 0 } ?: previousSurfaceViewLeft
                            } else {
                                null
                            }
                        val startSurfaceViewTop =
                            if (
                                surfaceView != null &&
                                    animate &&
                                    isBiometric &&
                                    previousLayoutState?.activeView == BiometricPromptView.BIOMETRIC
                            ) {
                                surfaceView.top.takeIf { it > 0 } ?: previousSurfaceViewTop
                            } else {
                                null
                            }
                        if (
                            surfaceView != null &&
                                animate &&
                                isBiometric &&
                                previousLayoutState?.activeView == BiometricPromptView.BIOMETRIC
                        ) {
                            val startTopBarrierTop =
                                view.findViewById<View>(R.id.topBarrier)?.top?.takeIf { it > 0 }
                                    ?: previousTopBarrierTop
                            val buttonBar = view.findViewById<View>(R.id.button_bar)
                            val startButtonBarTop = buttonBar?.top
                            val startButtonBarLeft = buttonBar?.left
                            var animationStarted = false
                            val preDrawListener =
                                object : ViewTreeObserver.OnPreDrawListener {
                                    override fun onPreDraw(): Boolean {
                                        if (view.viewTreeObserver.isAlive) {
                                            view.viewTreeObserver.removeOnPreDrawListener(this)
                                        }
                                        activePreDrawListener = null
                                        val topBarrier = view.findViewById<View>(R.id.topBarrier)
                                        val isLandscape =
                                            currentState.position == PromptPosition.Left ||
                                                currentState.position == PromptPosition.Right
                                        val isCenter = currentState.position.isCenter
                                        val isLargeScreen =
                                            view.resources.configuration.smallestScreenWidthDp >=
                                                600

                                        if (
                                            isLandscape &&
                                                startSurfaceViewLeft != null &&
                                                !animationStarted &&
                                                embeddedBpApi() &&
                                                isEmbedded
                                        ) {
                                            animationStarted = true
                                            val currentSurfaceLeft = surfaceView.left
                                            val maxPanelWidth =
                                                view.resources
                                                    .getDimensionPixelSize(
                                                        R.dimen
                                                            .embedded_biometric_prompt_panel_max_size
                                                    )
                                                    .toFloat()
                                            val (customWidth, customHeight) =
                                                viewModel.surfaceViewLayoutParams.value
                                            val (maxWidth, maxHeight) =
                                                EmbeddedSurfaceViewBinder
                                                    .calculateAvailableDimensions(view, isDelayed)
                                            val (maxWidthResumed, _) =
                                                if (isDelayed) {
                                                    EmbeddedSurfaceViewBinder
                                                        .calculateAvailableDimensions(
                                                            view,
                                                            isDelayed = false,
                                                        )
                                                } else {
                                                    Pair(maxWidth, maxHeight)
                                                }
                                            val isAtMaxWidth =
                                                isAtMaxDimension(
                                                    customWidth,
                                                    maxWidth,
                                                    maxWidthResumed,
                                                    MAX_DIMENSION_TOLERANCE_DP * pxToDp,
                                                )
                                            val isLandscapeLeftPromptPosition =
                                                !isLargeScreen &&
                                                    currentState.position == PromptPosition.Left
                                            val rawDeltaX =
                                                if (
                                                    isLandscapeLeftPromptPosition &&
                                                        !arePromptAnimationsComplete(view)
                                                ) {
                                                    0f
                                                } else if (isLargeScreen && isAtMaxWidth) {
                                                    0f
                                                } else if (currentSurfaceLeft > 0) {
                                                    (startSurfaceViewLeft - currentSurfaceLeft)
                                                        .toFloat()
                                                } else {
                                                    0f
                                                }
                                            val startTranslationX =
                                                rawDeltaX.coerceIn(-maxPanelWidth, maxPanelWidth)
                                            surfaceView.translationX = startTranslationX
                                            surfaceView.translationY = 0f
                                            surfaceView.invalidateOutline()
                                            panelView.invalidateOutline()
                                            if (isLandscapeLeftPromptPosition) {
                                                EmbeddedSurfaceViewBinder.updateSurfaceClipping(
                                                    view,
                                                    surfaceView,
                                                    currentState.position,
                                                    isDelayed,
                                                )
                                            }

                                            previousSurfaceViewLeft = currentSurfaceLeft
                                            if (surfaceView.top > 0) {
                                                previousSurfaceViewTop = surfaceView.top
                                            }
                                            if (topBarrier != null && topBarrier.top > 0) {
                                                previousTopBarrierTop = topBarrier.top
                                            }
                                        } else if (!isLandscape && !isCenter && !animationStarted) {
                                            animationStarted = true
                                            val currentTop =
                                                topBarrier?.top?.takeIf { it > 0 }
                                                    ?: view
                                                        .findViewById<View>(R.id.scrollBarrier)
                                                        ?.top
                                                        ?.takeIf { it > 0 }
                                                    ?: view
                                                        .findViewById<View>(R.id.biometric_icon)
                                                        ?.top
                                                        ?.takeIf { it > 0 }
                                                    ?: view
                                                        .findViewById<View>(R.id.panel)
                                                        ?.top
                                                        ?.takeIf { it > 0 }
                                                    ?: 0
                                            val currentSurfaceTop = surfaceView.top
                                            val maxPanelHeight =
                                                view.resources
                                                    .getDimensionPixelSize(
                                                        R.dimen
                                                            .embedded_biometric_prompt_panel_max_size
                                                    )
                                                    .toFloat()
                                            val (customWidth, customHeight) =
                                                viewModel.surfaceViewLayoutParams.value
                                            val (maxWidth, maxHeight) =
                                                EmbeddedSurfaceViewBinder
                                                    .calculateAvailableDimensions(view, isDelayed)
                                            val (_, maxHeightResumed) =
                                                if (isDelayed) {
                                                    EmbeddedSurfaceViewBinder
                                                        .calculateAvailableDimensions(
                                                            view,
                                                            isDelayed = false,
                                                        )
                                                } else {
                                                    Pair(maxWidth, maxHeight)
                                                }
                                            val isAtMaxHeight =
                                                isAtMaxDimension(
                                                    customHeight,
                                                    maxHeight,
                                                    maxHeightResumed,
                                                    MAX_DIMENSION_TOLERANCE_DP * pxToDp,
                                                )
                                            val isLargeScreen =
                                                view.resources.configuration
                                                    .smallestScreenWidthDp >= 600
                                            val isFillingMaxHeight =
                                                isFillingMaxHeight(
                                                    customHeight,
                                                    maxHeight,
                                                    maxHeightResumed,
                                                )

                                            val rawPromptDeltaY =
                                                if (startTopBarrierTop != null && currentTop > 0) {
                                                    (startTopBarrierTop - currentTop).toFloat()
                                                } else {
                                                    0f
                                                }
                                            val promptTranslationY =
                                                rawPromptDeltaY.coerceIn(
                                                    -maxPanelHeight,
                                                    maxPanelHeight,
                                                )

                                            if (
                                                isLargeScreen &&
                                                    (isAtMaxHeight || isFillingMaxHeight)
                                            ) {
                                                surfaceView.translationY = 0f
                                            }

                                            if (!embeddedBpApi() || !isEmbedded) {
                                                val promptViews =
                                                    listOfNotNull(
                                                        view.findViewById<View>(R.id.scrollView),
                                                        view.findViewById<View>(R.id.biometric_icon),
                                                    )
                                                val indicatorView =
                                                    view.findViewById<View>(R.id.indicator)
                                                if (indicatorView != null) {
                                                    indicatorView.animate().cancel()
                                                    if (isDelayed) {
                                                        indicatorView.alpha = 1f
                                                        indicatorView
                                                            .animate()
                                                            .alpha(0f)
                                                            .setDuration(duration.toLong())
                                                            .setInterpolator(
                                                                DecelerateInterpolator()
                                                            )
                                                            .withEndAction {
                                                                indicatorView.visibility = View.GONE
                                                                indicatorView.alpha = 1f
                                                            }
                                                            .start()
                                                    } else {
                                                        indicatorView.visibility = View.VISIBLE
                                                        indicatorView.alpha = 0f
                                                        indicatorView
                                                            .animate()
                                                            .alpha(1f)
                                                            .setDuration(duration.toLong())
                                                            .setInterpolator(
                                                                DecelerateInterpolator()
                                                            )
                                                            .start()
                                                    }
                                                }

                                                if (isDelayed) {
                                                    promptViews.forEach { promptView ->
                                                        promptView.animate().cancel()
                                                        promptView.translationY = 0f
                                                        promptView.alpha = 1f
                                                        promptView
                                                            .animate()
                                                            .translationY(-promptTranslationY)
                                                            .alpha(0f)
                                                            .setDuration(duration.toLong())
                                                            .setInterpolator(
                                                                DecelerateInterpolator()
                                                            )
                                                            .withEndAction {
                                                                promptView.visibility = View.GONE
                                                                promptView.translationY = 0f
                                                                promptView.alpha = 1f
                                                            }
                                                            .start()
                                                    }
                                                } else {
                                                    promptViews.forEach { promptView ->
                                                        promptView.visibility = View.VISIBLE
                                                        promptView.animate().cancel()
                                                        promptView.translationY = promptTranslationY
                                                        promptView.alpha = 0f
                                                        promptView
                                                            .animate()
                                                            .translationY(0f)
                                                            .alpha(1f)
                                                            .setDuration(duration.toLong())
                                                            .setInterpolator(
                                                                DecelerateInterpolator()
                                                            )
                                                            .start()
                                                    }
                                                }
                                            }

                                            surfaceView.translationX = 0f
                                            if (currentSurfaceTop > 0) {
                                                previousSurfaceViewTop = currentSurfaceTop
                                            }
                                            if (currentTop > 0) {
                                                previousTopBarrierTop = currentTop
                                            }
                                        } else if (isLandscape || isCenter) {
                                            surfaceView.translationX = 0f
                                            surfaceView.translationY = 0f
                                        }
                                        return true
                                    }
                                }
                            view.viewTreeObserver.addOnPreDrawListener(preDrawListener)
                            activePreDrawListener = preDrawListener
                        } else if (surfaceView != null && !animate) {
                            val isLandscapeLeftPromptPosition =
                                !isLargeScreen && currentState.position == PromptPosition.Left
                            if (!isLandscapeLeftPromptPosition || surfaceView.translationX == 0f) {
                                surfaceView.animate().cancel()
                                surfaceView.translationX = 0f
                                surfaceView.translationY = 0f
                            }
                            if (surfaceView.left > 0) {
                                previousSurfaceViewLeft = surfaceView.left
                            } else {
                                surfaceView.doOnLayout {
                                    if (surfaceView.left > 0) {
                                        previousSurfaceViewLeft = surfaceView.left
                                    }
                                }
                            }
                            if (surfaceView.top > 0) {
                                previousSurfaceViewTop = surfaceView.top
                            } else {
                                surfaceView.doOnLayout {
                                    if (surfaceView.top > 0) {
                                        previousSurfaceViewTop = surfaceView.top
                                    }
                                }
                            }
                            val topBarrier = view.findViewById<View>(R.id.topBarrier)
                            if (topBarrier != null) {
                                val isLandscape =
                                    currentState.position == PromptPosition.Left ||
                                        currentState.position == PromptPosition.Right
                                val isCenter = currentState.position.isCenter
                                if (isLandscape || isCenter) {
                                    surfaceView.translationY = 0f
                                    surfaceView.translationX = 0f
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
                                ChangeBounds().apply {
                                    excludeTarget(R.id.surface_view, true)
                                    excludeTarget(R.id.indicator, true)
                                    if (
                                        isLargeScreen ||
                                            isDesktop ||
                                            (embeddedBpApi() && isEmbedded)
                                    ) {
                                        excludeTarget(R.id.biometric_icon, true)
                                        excludeTarget(R.id.button_bar, true)
                                        excludeChildren(R.id.button_bar, true)
                                        excludeTarget(R.id.button_delayed_auth, true)
                                        excludeTarget(R.id.button_negative, true)
                                        excludeTarget(R.id.button_cancel, true)
                                    }
                                    if (isDesktop) {
                                        excludeTarget(R.id.biometric_flow, true)
                                    }
                                }
                            val fadeOut =
                                Fade(Fade.OUT).apply {
                                    excludeTarget(R.id.surface_view, true)
                                    excludeTarget(R.id.indicator, true)
                                    if (
                                        isLargeScreen ||
                                            isDesktop ||
                                            (embeddedBpApi() && isEmbedded)
                                    ) {
                                        excludeTarget(R.id.scrollView, true)
                                        excludeTarget(R.id.biometric_icon, true)
                                        excludeTarget(R.id.button_bar, true)
                                        excludeChildren(R.id.button_bar, true)
                                        excludeTarget(R.id.button_delayed_auth, true)
                                        excludeTarget(R.id.button_negative, true)
                                        excludeTarget(R.id.button_cancel, true)
                                        excludeTarget(R.id.panel, true)
                                    }
                                    if (isDesktop) {
                                        excludeTarget(R.id.biometric_flow, true)
                                    }
                                }
                            val fadeIn =
                                Fade(Fade.IN).apply {
                                    excludeTarget(R.id.surface_view, true)
                                    excludeTarget(R.id.indicator, true)
                                    if (
                                        isLargeScreen ||
                                            isDesktop ||
                                            (embeddedBpApi() && isEmbedded)
                                    ) {
                                        excludeTarget(R.id.scrollView, true)
                                        excludeTarget(R.id.biometric_icon, true)
                                        excludeTarget(R.id.button_bar, true)
                                        excludeChildren(R.id.button_bar, true)
                                        excludeTarget(R.id.button_delayed_auth, true)
                                        excludeTarget(R.id.button_negative, true)
                                        excludeTarget(R.id.button_cancel, true)
                                        excludeTarget(R.id.panel, true)
                                    }
                                    if (isDesktop) {
                                        excludeTarget(R.id.biometric_flow, true)
                                    }
                                }
                            val surfaceViewTransition =
                                if (
                                    embeddedBpApi() &&
                                        isEmbedded &&
                                        surfaceView != null &&
                                        (startSurfaceViewTop != null ||
                                            startSurfaceViewLeft != null)
                                ) {
                                    object : Transition() {
                                        init {
                                            addTarget(R.id.surface_view)
                                        }

                                        override fun captureStartValues(
                                            transitionValues: TransitionValues
                                        ) {
                                            if (transitionValues.view.id == R.id.surface_view) {
                                                if (startSurfaceViewTop != null) {
                                                    transitionValues.values["surfaceViewTop"] =
                                                        startSurfaceViewTop
                                                }
                                                if (startSurfaceViewLeft != null) {
                                                    transitionValues.values["surfaceViewLeft"] =
                                                        startSurfaceViewLeft
                                                }
                                            }
                                        }

                                        override fun captureEndValues(
                                            transitionValues: TransitionValues
                                        ) {
                                            if (transitionValues.view.id == R.id.surface_view) {
                                                transitionValues.values["surfaceViewTop"] =
                                                    transitionValues.view.top
                                                transitionValues.values["surfaceViewLeft"] =
                                                    transitionValues.view.left
                                            }
                                        }

                                        override fun createAnimator(
                                            sceneRoot: ViewGroup,
                                            startValues: TransitionValues?,
                                            endValues: TransitionValues?,
                                        ): Animator? {
                                            if (startValues == null || endValues == null) {
                                                return null
                                            }
                                            val targetView = endValues.view
                                            if (targetView.id != R.id.surface_view) {
                                                return null
                                            }

                                            val isLandscape =
                                                currentState.position == PromptPosition.Left ||
                                                    currentState.position == PromptPosition.Right
                                            val isCenter = currentState.position.isCenter
                                            if (isCenter) return null

                                            val isLargeScreen =
                                                targetView.resources.configuration
                                                    .smallestScreenWidthDp >= 600

                                            if (isLandscape) {
                                                val startLeft =
                                                    startValues.values["surfaceViewLeft"] as? Int
                                                        ?: return null
                                                val endLeft =
                                                    endValues.values["surfaceViewLeft"] as? Int
                                                        ?: return null
                                                val deltaX = (startLeft - endLeft).toFloat()

                                                val (customWidth, _) =
                                                    viewModel.surfaceViewLayoutParams.value
                                                val (maxWidth, maxHeight) =
                                                    EmbeddedSurfaceViewBinder
                                                        .calculateAvailableDimensions(
                                                            view,
                                                            isDelayed,
                                                        )
                                                val (maxWidthResumed, _) =
                                                    if (isDelayed) {
                                                        EmbeddedSurfaceViewBinder
                                                            .calculateAvailableDimensions(
                                                                view,
                                                                isDelayed = false,
                                                            )
                                                    } else {
                                                        Pair(maxWidth, maxHeight)
                                                    }
                                                val isAtMaxWidth =
                                                    isAtMaxDimension(
                                                        customWidth,
                                                        maxWidth,
                                                        maxWidthResumed,
                                                        MAX_DIMENSION_TOLERANCE_DP * pxToDp,
                                                    )

                                                val isLandscapeLeftPromptPosition =
                                                    !isLargeScreen &&
                                                        currentState.position == PromptPosition.Left
                                                if (
                                                    isLandscapeLeftPromptPosition &&
                                                        !arePromptAnimationsComplete(view)
                                                ) {
                                                    targetView.translationX = 0f
                                                    targetView.translationY = 0f
                                                    return null
                                                }

                                                if (isLargeScreen && isAtMaxWidth) {
                                                    return null
                                                }

                                                if (deltaX == 0f) return null

                                                val maxPanelWidth =
                                                    view.resources
                                                        .getDimensionPixelSize(
                                                            R.dimen
                                                                .embedded_biometric_prompt_panel_max_size
                                                        )
                                                        .toFloat()
                                                val startTranslationX =
                                                    deltaX.coerceIn(-maxPanelWidth, maxPanelWidth)
                                                if (startTranslationX == 0f) return null

                                                targetView.translationX = startTranslationX
                                                targetView.translationY = 0f
                                                panelView.invalidateOutline()
                                                targetView.invalidateOutline()
                                                if (
                                                    isLandscapeLeftPromptPosition &&
                                                        targetView is SurfaceView
                                                ) {
                                                    EmbeddedSurfaceViewBinder.updateSurfaceClipping(
                                                        view,
                                                        targetView,
                                                        currentState.position,
                                                        isDelayed,
                                                    )
                                                }
                                                val animator =
                                                    ObjectAnimator.ofFloat(
                                                        targetView,
                                                        View.TRANSLATION_X,
                                                        startTranslationX,
                                                        0f,
                                                    )
                                                animator.addUpdateListener {
                                                    panelView.invalidateOutline()
                                                    targetView.invalidateOutline()
                                                    if (
                                                        isLandscapeLeftPromptPosition &&
                                                            targetView is SurfaceView
                                                    ) {
                                                        EmbeddedSurfaceViewBinder
                                                            .updateSurfaceClipping(
                                                                view,
                                                                targetView,
                                                                currentState.position,
                                                                isDelayed,
                                                            )
                                                    }
                                                }
                                                return animator
                                            } else {
                                                val startTop =
                                                    startValues.values["surfaceViewTop"] as? Int
                                                        ?: return null
                                                val endTop =
                                                    endValues.values["surfaceViewTop"] as? Int
                                                        ?: return null
                                                val deltaY = (startTop - endTop).toFloat()
                                                if (deltaY == 0f) return null

                                                val (_, customHeight) =
                                                    viewModel.surfaceViewLayoutParams.value
                                                val (maxWidth, maxHeight) =
                                                    EmbeddedSurfaceViewBinder
                                                        .calculateAvailableDimensions(
                                                            view,
                                                            isDelayed,
                                                        )
                                                val (_, maxHeightResumed) =
                                                    if (isDelayed) {
                                                        EmbeddedSurfaceViewBinder
                                                            .calculateAvailableDimensions(
                                                                view,
                                                                isDelayed = false,
                                                            )
                                                    } else {
                                                        Pair(maxWidth, maxHeight)
                                                    }
                                                val isAtMaxHeight =
                                                    isAtMaxDimension(
                                                        customHeight,
                                                        maxHeight,
                                                        maxHeightResumed,
                                                        MAX_DIMENSION_TOLERANCE_DP * pxToDp,
                                                    )
                                                val isFillingMaxHeight =
                                                    isFillingMaxHeight(
                                                        customHeight,
                                                        maxHeight,
                                                        maxHeightResumed,
                                                    )

                                                if (
                                                    isLargeScreen &&
                                                        (isAtMaxHeight || isFillingMaxHeight)
                                                ) {
                                                    return null
                                                }

                                                val maxPanelHeight =
                                                    view.resources
                                                        .getDimensionPixelSize(
                                                            R.dimen
                                                                .embedded_biometric_prompt_panel_max_size
                                                        )
                                                        .toFloat()
                                                val startTranslationY =
                                                    deltaY.coerceIn(-maxPanelHeight, maxPanelHeight)
                                                if (startTranslationY == 0f) return null

                                                targetView.translationX = 0f
                                                targetView.translationY = startTranslationY
                                                panelView.invalidateOutline()
                                                targetView.invalidateOutline()
                                                val animator =
                                                    ObjectAnimator.ofFloat(
                                                        targetView,
                                                        View.TRANSLATION_Y,
                                                        startTranslationY,
                                                        0f,
                                                    )
                                                animator.addUpdateListener {
                                                    panelView.invalidateOutline()
                                                    targetView.invalidateOutline()
                                                }
                                                return animator
                                            }
                                        }
                                    }
                                } else {
                                    null
                                }

                            val transition =
                                TransitionSet().apply {
                                    ordering = TransitionSet.ORDERING_TOGETHER
                                    addTransition(fadeOut)
                                    addTransition(changeBounds)
                                    addTransition(fadeIn)
                                    if (surfaceViewTransition != null) {
                                        addTransition(surfaceViewTransition)
                                    }
                                    setDuration(duration.toLong())
                                    setInterpolator(DecelerateInterpolator())
                                    if (embeddedBpApi() && isEmbedded) {
                                        addListener(
                                            object : TransitionListenerAdapter() {
                                                override fun onTransitionEnd(
                                                    transition: Transition
                                                ) {
                                                    surfaceView?.translationX = 0f
                                                    surfaceView?.translationY = 0f
                                                    val isLandscapeLeftPromptPosition =
                                                        !isLargeScreen &&
                                                            currentState.position ==
                                                                PromptPosition.Left
                                                    if (
                                                        (isLandscapeLeftPromptPosition ||
                                                            isDesktop) && surfaceView != null
                                                    ) {
                                                        EmbeddedSurfaceViewBinder
                                                            .updateSurfaceClipping(
                                                                view,
                                                                surfaceView,
                                                                currentState.position,
                                                                isDelayed,
                                                            )
                                                    }
                                                    surfaceView?.invalidate()
                                                    surfaceView?.invalidateOutline()
                                                    surfaceView?.sendAccessibilityEvent(
                                                        AccessibilityEvent
                                                            .TYPE_WINDOW_CONTENT_CHANGED
                                                    )
                                                }

                                                override fun onTransitionCancel(
                                                    transition: Transition
                                                ) {
                                                    surfaceView?.translationX = 0f
                                                    surfaceView?.translationY = 0f
                                                    val isLandscapeLeftPromptPosition =
                                                        !isLargeScreen &&
                                                            currentState.position ==
                                                                PromptPosition.Left
                                                    if (
                                                        (isLandscapeLeftPromptPosition ||
                                                            isDesktop) && surfaceView != null
                                                    ) {
                                                        EmbeddedSurfaceViewBinder
                                                            .updateSurfaceClipping(
                                                                view,
                                                                surfaceView,
                                                                currentState.position,
                                                                isDelayed,
                                                            )
                                                    }
                                                    surfaceView?.invalidate()
                                                    surfaceView?.invalidateOutline()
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

                        // Explicitly apply the referenced IDs to the actual Barrier view
                        // to ensure it is correctly re-evaluated by ConstraintLayout
                        val topBarrier = view.findViewById<Barrier>(R.id.topBarrier)
                        if (topBarrier != null) {
                            topBarrier.referencedIds = referencedIds
                        }

                        val buttonBar = view.findViewById<View>(R.id.button_bar)
                        val isLandscapeMobile =
                            embeddedBpApi() &&
                                isEmbedded &&
                                (currentState.position == PromptPosition.Left ||
                                    currentState.position == PromptPosition.Right)
                        val isDesktopDelayedTransition =
                            animate &&
                                previousIsDelayed != null &&
                                previousIsDelayed != isDelayed &&
                                isDesktop &&
                                embeddedBpApi() &&
                                isEmbedded
                        val isDesktopPause = isDesktopDelayedTransition && isDelayed
                        val isDesktopResume = isDesktopDelayedTransition && !isDelayed
                        if (
                            (isLandscapeMobile || (isDesktop && embeddedBpApi() && isEmbedded)) &&
                                isDelayed &&
                                buttonBar is ViewGroup
                        ) {
                            buttonBar.findViewById<View>(R.id.button_negative)?.visibility =
                                View.GONE
                            buttonBar.findViewById<View>(R.id.button_cancel)?.visibility = View.GONE
                            buttonBar.findViewById<View>(R.id.button_fallback)?.visibility =
                                View.GONE
                            buttonBar.findViewById<View>(R.id.button_use_credential)?.visibility =
                                View.GONE
                            buttonBar.findViewById<View>(R.id.button_confirm)?.visibility =
                                View.GONE
                            buttonBar.findViewById<View>(R.id.button_try_again)?.visibility =
                                View.GONE
                        }
                        val isDelayedTransition =
                            animate &&
                                previousIsDelayed != null &&
                                previousIsDelayed != isDelayed &&
                                isLandscapeMobile
                        val iconView = view.findViewById<View>(R.id.biometric_icon)
                        val indicatorView = view.findViewById<View>(R.id.indicator)
                        val oldIconTop = if (isDesktopPause) iconView?.top else null
                        val oldIconLeft = if (isDesktopPause) iconView?.left else null
                        val oldIndicatorTop = if (isDesktopPause) indicatorView?.top else null
                        val oldIndicatorLeft = if (isDesktopPause) indicatorView?.left else null
                        val oldButtonBarTop =
                            if (isDelayedTransition || isDesktopResume) buttonBar?.top else null
                        val oldButtonBarLeft =
                            if (isDelayedTransition || isDesktopResume) buttonBar?.left else null

                        nextConstraintSet.applyTo(view)

                        if (isDesktop && currentState.position.isCenter) {
                            val flow = view.findViewById<Flow>(R.id.biometric_flow)
                            val verticalGap =
                                if (isEmbedded && isDelayed) {
                                    0
                                } else {
                                    view.resources.getDimensionPixelSize(
                                        R.dimen.biometric_prompt_center_vertical_spacing
                                    )
                                }
                            flow?.setVerticalGap(verticalGap)
                        }

                        if (
                            isDesktopResume &&
                                buttonBar != null &&
                                oldButtonBarTop != null &&
                                oldButtonBarLeft != null
                        ) {
                            (buttonBar as? ViewGroup)?.clipChildren = false
                            (view as? ViewGroup)?.clipChildren = false
                            view.doOnLayout {
                                val deltaY = (oldButtonBarTop - buttonBar.top).toFloat()
                                val deltaX = (oldButtonBarLeft - buttonBar.left).toFloat()
                                val resumeButton =
                                    buttonBar.findViewById<View>(R.id.button_delayed_auth)
                                if (resumeButton != null) {
                                    resumeButton.translationY = deltaY
                                    resumeButton.translationX = deltaX
                                }
                            }
                        }

                        if (isDesktopPause) {
                            (view as? ViewGroup)?.clipChildren = false
                            view.doOnLayout {
                                if (iconView != null && oldIconTop != null && oldIconLeft != null) {
                                    val deltaY = (oldIconTop - iconView.top).toFloat()
                                    val deltaX = (oldIconLeft - iconView.left).toFloat()
                                    iconView.translationY = deltaY
                                    iconView.translationX = deltaX
                                }
                                if (
                                    indicatorView != null &&
                                        oldIndicatorTop != null &&
                                        oldIndicatorLeft != null
                                ) {
                                    val deltaY = (oldIndicatorTop - indicatorView.top).toFloat()
                                    val deltaX = (oldIndicatorLeft - indicatorView.left).toFloat()
                                    indicatorView.translationY = deltaY
                                    indicatorView.translationX = deltaX
                                }
                            }
                        }

                        if (
                            isDelayedTransition &&
                                buttonBar != null &&
                                oldButtonBarTop != null &&
                                oldButtonBarLeft != null
                        ) {
                            buttonBar.doOnLayout {
                                val deltaY = (oldButtonBarTop - buttonBar.top).toFloat()
                                val deltaX = (oldButtonBarLeft - buttonBar.left).toFloat()
                                if (deltaY != 0f || deltaX != 0f) {
                                    buttonBar.translationY = deltaY
                                    buttonBar.translationX = deltaX
                                    buttonBar
                                        .animate()
                                        .translationY(0f)
                                        .translationX(0f)
                                        .setStartDelay(
                                            BiometricViewBinder.EMBEDDED_DELAYED_AUTH_ENTER_DELAY_MS
                                        )
                                        .setDuration(0L)
                                        .withEndAction {
                                            buttonBar.translationY = 0f
                                            buttonBar.translationX = 0f
                                        }
                                        .start()
                                }
                            }
                        } else if (!isDelayedTransition && buttonBar != null) {
                            buttonBar.translationY = 0f
                            buttonBar.translationX = 0f
                        }

                        previousLayoutState = currentState
                        previousIsDelayed = isDelayed
                        currentPosition = currentState.position
                        currentIsDelayed = isDelayed
                        currentView = currentState.activeView

                        view.visibility = View.VISIBLE
                        panelView.visibility = View.VISIBLE
                        panelView.invalidateOutline()
                        view.findViewById<View>(R.id.compose_credential_view)?.invalidateOutline()
                        view.findViewById<View>(R.id.fallback_view)?.invalidateOutline()
                        view.findViewById<SurfaceView>(R.id.surface_view)?.invalidateOutline()
                    }
            } finally {
                if (activePreDrawListener != null) {
                    if (view.viewTreeObserver.isAlive) {
                        view.viewTreeObserver.removeOnPreDrawListener(activePreDrawListener)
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

/**
 * Whether alpha and translation animations of [view] and its parent containers are complete.
 *
 * This prevents calculating relative transition offsets or starting resize/bounds animations while
 * the prompt is still animating.
 */
private fun arePromptAnimationsComplete(view: View): Boolean {
    if (
        view.alpha < ALPHA_ANIMATION_COMPLETE_THRESHOLD ||
            abs(view.translationY) > TRANSLATION_ANIMATION_COMPLETE_THRESHOLD_PX ||
            abs(view.translationX) > TRANSLATION_ANIMATION_COMPLETE_THRESHOLD_PX
    ) {
        return false
    }
    var current: ViewParent? = view.parent
    while (current != null) {
        if (current is View) {
            if (
                current.alpha < ALPHA_ANIMATION_COMPLETE_THRESHOLD ||
                    abs(current.translationY) > TRANSLATION_ANIMATION_COMPLETE_THRESHOLD_PX ||
                    abs(current.translationX) > TRANSLATION_ANIMATION_COMPLETE_THRESHOLD_PX
            ) {
                return false
            }
        }
        current = current.parent
    }
    return true
}

private fun View.applyOutlineProvider(provider: ViewOutlineProvider) {
    clipToOutline = true
    outlineProvider = provider
    addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
            v.invalidateOutline()
        }
    }
}

private fun calculateMidGuideline(
    view: View,
    windowManager: WindowManager,
    currentState: BiometricPromptLayoutState,
    isEmbedded: Boolean,
    isBiometric: Boolean,
    isDelayed: Boolean,
    pxToDp: Float,
): Int {
    val bounds = currentState.guidelineBounds
    val left = if (bounds.left >= 0) abs(bounds.left) else view.width - abs(bounds.left)
    val right = if (bounds.right >= 0) view.width - abs(bounds.right) else abs(bounds.right)
    var mid = (left + right) / 2
    if (embeddedBpApi() && isEmbedded && isBiometric && !currentState.position.isCenter) {
        val containerWidth =
            view.width.takeIf { it > 0 } ?: windowManager.currentWindowMetrics.bounds.width()
        val buttonBar = view.findViewById<View>(R.id.button_bar)
        val buttonBarWidth =
            EmbeddedSurfaceViewBinder.getButtonBarWidth(buttonBar, pxToDp, isDelayed)
        val sensorCenter =
            if (currentState.position == PromptPosition.Left) {
                currentState.iconPosition.left + (currentState.iconSize.first / 2)
            } else {
                view.width - currentState.iconPosition.right - (currentState.iconSize.first / 2)
            }
        val halfIndicatorWidth =
            view.resources.getDimension(R.dimen.biometric_dialog_indicator_max_width) / 2
        val safetyMargin = (INDICATOR_MESSAGE_SAFETY_MARGIN_DP * pxToDp).toInt()

        val safeRight = if (right > 0) right else containerWidth
        val safeLeft = if (left > 0) left else 0
        val resumeButtonPadding = (RESUME_BUTTON_SIDE_PADDING_DP * pxToDp).toInt()
        if (currentState.position == PromptPosition.Left) {
            // Place mid guideline on the rightmost edge of the
            // indicator text (or right edge of button_bar when delayed)
            mid =
                if (isDelayed) {
                    (safeLeft + resumeButtonPadding + buttonBarWidth).coerceAtMost(containerWidth)
                } else {
                    (sensorCenter + halfIndicatorWidth + safetyMargin).toInt()
                }
        } else if (currentState.position == PromptPosition.Right) {
            // Place mid guideline on the leftmost edge of the
            // indicator text (or left edge of button_bar when delayed)
            mid =
                if (isDelayed) {
                    (safeRight - resumeButtonPadding - buttonBarWidth).coerceAtLeast(0)
                } else {
                    (sensorCenter - halfIndicatorWidth - safetyMargin).toInt()
                }
        }
    }
    return mid
}

private fun isAtMaxDimension(
    customDimension: Int,
    maxDimension: Int,
    maxDimensionResumed: Int,
    threshold: Float,
): Boolean =
    customDimension > 0 &&
        maxDimension > 0 &&
        (customDimension >= maxDimension || customDimension >= (maxDimensionResumed - threshold))

private fun isFillingMaxHeight(customHeight: Int, maxHeight: Int, maxHeightResumed: Int): Boolean =
    customHeight > 0 &&
        ((maxHeightResumed > 0 && customHeight >= maxHeightResumed) ||
            (maxHeight > 0 && customHeight >= maxHeight))
