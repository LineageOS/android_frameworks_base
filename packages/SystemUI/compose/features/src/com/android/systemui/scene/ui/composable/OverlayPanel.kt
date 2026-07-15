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

package com.android.systemui.scene.ui.composable

import android.annotation.SuppressLint
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.modifiers.surfaceShadow
import com.android.compose.modifiers.thenIf
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.mechanics.behavior.verticalExpandContainerBackground
import com.android.mechanics.compose.modifier.motionDriver
import com.android.mechanics.compose.modifier.rememberMotionDriverState
import com.android.systemui.qs.ui.composable.TileRevealFlag
import com.android.systemui.res.R
import com.android.systemui.scene.ui.composable.OverlayPanel.Colors
import com.android.systemui.scene.ui.composable.OverlayPanel.Dimensions
import com.android.systemui.scene.ui.composable.OverlayPanel.Dimensions.HalfScreenWidth
import com.android.systemui.scene.ui.composable.OverlayPanel.Dimensions.PanelMarginFromMiddle
import com.android.systemui.scene.ui.composable.OverlayPanel.Dimensions.PanelMarginHorizontal
import com.android.systemui.scene.ui.composable.OverlayPanel.rememberPanelExpansionMotion
import com.android.systemui.shade.ui.ShadeColors.shadePanel
import com.android.systemui.shade.ui.composable.OverlayScrim
import com.android.systemui.shared.Flags.enableSurfaceShadow
import kotlin.math.min

/** Renders a lightweight, vertically-expandable UI container, as an overlay. */
@Composable
fun ContentScope.OverlayPanel(
    panelElement: ElementKey,
    alignmentOnWideScreens: Alignment.Horizontal,
    statusBarHeightPx: Int,
    enableTransparency: Boolean,
    addShadow: Boolean,
    onScrimClicked: () -> Unit,
    modifier: Modifier = Modifier,
    onBackgroundPlaced: (bounds: Rect, topRadius: Float, bottomRadius: Float) -> Unit = { _, _, _ ->
    },
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val isFullWidth = LocalSceneContainerPreloadedResources.current.isFullWidthShade
    val panelAlignment =
        when {
            isFullWidth -> Alignment.TopCenter
            alignmentOnWideScreens == Alignment.End -> Alignment.TopEnd
            else -> Alignment.TopStart
        }
    val panelSpec = rememberPanelExpansionMotion(isFullWidth)

    Box(modifier) {
        OverlayScrim(showBackgroundColor = enableTransparency, onClicked = onScrimClicked)

        Box(
            modifier =
                Modifier.fillMaxSize()
                    .panelContainerPadding(isFullWidth, alignmentOnWideScreens, statusBarHeightPx),
            contentAlignment = panelAlignment,
        ) {
            VerticalExpandContainer(
                panelElement = panelElement,
                panelSpec = panelSpec,
                enableTransparency = enableTransparency,
                addShadow = addShadow,
                onBackgroundPlaced = onBackgroundPlaced,
                header = header.takeIf { isFullWidth },
                content = content,
            )
        }

        if (!isFullWidth) {
            header()
        }
    }
}

/**
 * A container that is vertically expandable.
 *
 * This component applies a vertical overscroll effect and utilizes performance optimizations during
 * expansion/reveal animations.
 */
@Composable
fun ContentScope.VerticalExpandContainer(
    panelElement: ElementKey,
    panelSpec: VerticalExpandContainerSpec,
    enableTransparency: Boolean,
    addShadow: Boolean,
    onBackgroundPlaced: (bounds: Rect, topRadius: Float, bottomRadius: Float) -> Unit = { _, _, _ ->
    },
    header: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val panelCornerRadiusPx = with(LocalDensity.current) { panelSpec.radius.toPx() }

    Panel(
        enableTransparency = enableTransparency,
        spec = panelSpec,
        modifier =
            Modifier.overscroll(verticalOverscrollEffect)
                .element(panelElement)
                .thenIf(addShadow) {
                    if (enableSurfaceShadow()) {
                        Modifier.surfaceShadow(shape = RoundedCornerShape(panelSpec.radius))
                    } else {
                        Modifier.shadow(
                            elevation = 6.dp,
                            shape = RoundedCornerShape(panelSpec.radius),
                        )
                    }
                }
                .then(
                    if (TileRevealFlag.isEnabledInDualShade) {
                        var containerHeight by remember { mutableFloatStateOf(Float.NaN) }
                        Modifier.onSizeChanged { containerHeight = it.height.toFloat() }
                            .motionDriver(
                                state = rememberMotionDriverState(input = { containerHeight }),
                                label = "VerticalExpandContainer",
                            )
                    } else Modifier
                )
                .width(Dimensions.PanelWidth)
                // TODO(440566878): Investigate if this can be optimized by replacing with
                // onLayoutRectChanged.
                .onPlaced { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    val isTopRounded = panelSpec.isFloating
                    val bottomRadius: Float =
                        min(
                            panelCornerRadiusPx,
                            if (isTopRounded) bounds.height / 2 else bounds.height,
                        )
                    val topRadius = if (isTopRounded) bottomRadius else 0f
                    onBackgroundPlaced(bounds, topRadius, bottomRadius)
                },
        header = header,
        content = {
            Box(
                Modifier
                    // Prevent this element from resizing during the container reveal
                    // animation. The parent clips the content, so remeasuring the
                    // children (especially text) on every frame is unnecessary and
                    // can cause performance issues (jank).
                    .approachLayout(
                        isMeasurementApproachInProgress = { layoutState.isTransitioning() }
                    ) { measurable, constraints ->
                        if (layoutState.currentTransition == null) {
                            return@approachLayout measurable.measure(constraints).run {
                                layout(width, height) { place(0, 0) }
                            }
                        }

                        // Make sure that this layout node has the same size than when we
                        // are at rest.
                        val widthAtRest = lookaheadSize.width
                        val fixedWidthConstraints =
                            constraints.copy(minWidth = widthAtRest, maxWidth = widthAtRest)
                        measurable.measure(fixedWidthConstraints).run {
                            layout(width, height) { place(IntOffset.Zero) }
                        }
                    }
            ) {
                content()
            }
        },
    )
}

@Composable
private fun ContentScope.Panel(
    enableTransparency: Boolean,
    spec: VerticalExpandContainerSpec,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .disableSwipesWhenScrolling()
                .verticalExpandContainerBackground(Colors.panelBackground(enableTransparency), spec)
                .consumePanelTaps()
    ) {
        Column {
            header?.invoke()
            content()
        }
    }
}

@Composable
private fun Modifier.consumePanelTaps(): Modifier = this.pointerInput(Unit) { detectTapGestures() }

@Composable
private fun Modifier.panelContainerPadding(
    isFullWidthPanel: Boolean,
    alignment: Alignment.Horizontal,
    statusBarHeightPx: Int,
): Modifier {
    if (isFullWidthPanel) {
        return this
    }
    val (startPadding, endPadding) =
        when (alignment) {
            // On wide screens, the overlay panel width is limited to half the screen width (minus
            // margins).
            Alignment.Start -> PanelMarginHorizontal to HalfScreenWidth + PanelMarginFromMiddle
            Alignment.End -> HalfScreenWidth + PanelMarginFromMiddle to PanelMarginHorizontal
            else -> PanelMarginHorizontal to PanelMarginHorizontal
        }
    val paddings = PaddingValues(start = startPadding, end = endPadding)
    val layoutDirection = LocalLayoutDirection.current
    return windowInsetsPadding(
        WindowInsets.safeDrawing
            .union(WindowInsets(top = statusBarHeightPx))
            .union(
                WindowInsets(
                    left = paddings.calculateLeftPadding(layoutDirection),
                    right = paddings.calculateRightPadding(layoutDirection),
                )
            )
    )
}

object OverlayPanel {
    object Colors {
        @Composable
        @ReadOnlyComposable
        fun panelBackground(transparencyEnabled: Boolean): Color {
            return Color(
                shadePanel(
                    context = LocalContext.current,
                    blurSupported = transparencyEnabled,
                    withScrim = false,
                )
            )
        }
    }

    object Dimensions {
        val PanelCornerRadius: Dp
            @Composable
            @ReadOnlyComposable
            get() = dimensionResource(R.dimen.overlay_panel_shape_radius)

        val PanelMarginHorizontal: Dp
            @Composable
            @ReadOnlyComposable
            get() = dimensionResource(R.dimen.overlay_panel_margin_horizontal)

        val PanelMarginFromMiddle: Dp
            @Composable
            @ReadOnlyComposable
            get() = dimensionResource(R.dimen.overlay_panel_margin_from_middle)

        val PanelWidth: Dp
            @Composable @ReadOnlyComposable get() = dimensionResource(R.dimen.overlay_panel_width)

        val HalfScreenWidth: Dp
            @Composable
            @ReadOnlyComposable
            @SuppressLint("ConfigurationScreenWidthHeight")
            get() = LocalConfiguration.current.screenWidthDp.dp / 2
    }

    @Composable
    fun rememberPanelExpansionMotion(isFullWidth: Boolean): VerticalExpandContainerSpec {
        val radius = Dimensions.PanelCornerRadius
        return remember(radius, isFullWidth) {
            VerticalExpandContainerSpec(isFloating = !isFullWidth, radius = radius)
        }
    }
}
