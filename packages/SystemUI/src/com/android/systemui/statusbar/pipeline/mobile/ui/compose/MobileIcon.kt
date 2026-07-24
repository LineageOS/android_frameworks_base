/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.mobile.ui.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.load
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.model.NetworkType
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconState
import com.android.systemui.statusbar.pipeline.shared.ui.composable.ActivityIndicators

/** Composable for displaying a single mobile icon. */
@Composable
fun MobileIcon(state: MobileIconState, modifier: Modifier = Modifier) {
    val isVisible = state.isVisible

    if (!isVisible) return

    val iconModel = state.icon
    val contentDescription = state.contentDescription
    val context = LocalContext.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription?.let {
                    this.contentDescription = it.loadContentDescription(context)
                }
            },
    ) {
        when (iconModel) {
            is SignalIconModel.CellularTypeIconModel ->
                MobileIcon(state = state, iconModel = iconModel)
            is SignalIconModel.Satellite -> {
                Icon(iconModel.icon)
            }
        }
    }
}

@Composable
private fun MobileIcon(state: MobileIconState, iconModel: SignalIconModel.CellularTypeIconModel) {
    val networkTypeIcon = state.networkTypeIcon
    val roaming = state.roaming
    val activityInVisible = state.activityInVisible
    val activityOutVisible = state.activityOutVisible
    val activityContainerVisible = state.activityContainerVisible
    val contentColor = LocalContentColor.current
    val spacing = with(LocalDensity.current) { MobileIconDimensions.IconSpacingSp.toDp() }
    val netTypeSpacing =
        with(LocalDensity.current) { MobileIconDimensions.NetworkTypeIconSpacing.toDp() }

    if (activityContainerVisible) {
        Column {
            ActivityIndicators(
                isActivityInVisible = activityInVisible,
                isActivityOutVisible = activityOutVisible,
                color = contentColor,
            )
        }

        Spacer(Modifier.size(spacing))
    }

    networkTypeIcon?.let { networkIcon ->
        val height = with(LocalDensity.current) { MobileIconDimensions.IconHeightSp.toDp() }

        // Provide the RAT context needed for the resource overlays
        key(state.mobileContext) {
            CompositionLocalProvider(LocalContext provides state.mobileContext) {
                Box(modifier = Modifier.height(height), contentAlignment = Alignment.Center) {
                    when (networkIcon) {
                        is NetworkType.Drawable -> {
                            Image(
                                painter = painterResource(networkIcon.wrapped.resId),
                                contentDescription = networkIcon.wrapped.contentDescription?.load(),
                                modifier = Modifier.height(height),
                                colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
                                contentScale = ContentScale.FillHeight,
                            )
                        }

                        is NetworkType.Text -> {
                            networkIcon.text.load()?.let { TextIcon(it) }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.size(netTypeSpacing))
    }

    MobileSignalIcon(viewModel = iconModel, color = contentColor)

    if (roaming) {
        Spacer(Modifier.size(spacing))

        val height = with(LocalDensity.current) { MobileIconDimensions.RoamingIconHeightSp.toDp() }
        val paddingTop =
            with(LocalDensity.current) { MobileIconDimensions.RoamingIconPaddingTopSp.toDp() }
        Image(
            painter = painterResource(R.drawable.stat_sys_roaming_updated),
            contentDescription = stringResource(R.string.data_connection_roaming),
            modifier = Modifier.height(height).offset(y = paddingTop),
            colorFilter = ColorFilter.tint(contentColor, BlendMode.SrcIn),
            contentScale = ContentScale.FillHeight,
        )
    }
}

/** Composable for rendering the mobile signal strength */
@Composable
private fun MobileSignalIcon(
    viewModel: SignalIconModel.CellularTypeIconModel,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val height = with(LocalDensity.current) { MobileIconDimensions.IconHeightSp.toDp() }

    val numberOfBars = viewModel.numberOfLevels - 1
    val dimensions =
        if (numberOfBars == 5) mobileSignalFiveBarsDimensions else mobileSignalFourBarsDimensions
    val width = with(LocalDensity.current) { dimensions.totalWidth.toDp() }

    Canvas(
        modifier.width(width).height(height).graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        scale(if (rtl) -1f else 1f, 1f) {
            val horizontalPaddingPx = dimensions.barsHorizontalPadding.roundToPx()
            val totalPaddingWidthPx = horizontalPaddingPx * (numberOfBars - 1)
            val barWidthPx = (size.width - totalPaddingWidthPx) / numberOfBars
            val barHeightsByIndex = dimensions.barHeightsByIndex

            var xOffsetPx = 0f
            // Iterate specifically over the `numberOfBars` defined in the dimension here so it's
            // safer to use the `!!` operator when iterating the map of per-bar heights
            for (bar in 1..dimensions.numberOfBars) {
                val barHeightPx = barHeightsByIndex[bar]!!.toPx()
                val barYOffsetPx = size.height - barHeightPx

                drawMobileSignalBar(
                    level = viewModel.level,
                    bar = bar,
                    topLeft = Offset(xOffsetPx, barYOffsetPx),
                    size = Size(barWidthPx, barHeightPx),
                    activeColor = color,
                )

                xOffsetPx += barWidthPx + horizontalPaddingPx
            }

            // Draw exclamation mark if needed
            if (viewModel.showExclamationMark) {
                drawSignalExclamationCutout(color)
            }
        }
    }
}

private fun DrawScope.drawMobileSignalBar(
    level: Int,
    bar: Int,
    topLeft: Offset,
    size: Size,
    activeColor: Color,
    inactiveColor: Color = activeColor.copy(alpha = .3f),
    cornerRadius: CornerRadius = CornerRadius(size.width / 2),
) {
    drawRoundRect(
        color = if (level >= bar) activeColor else inactiveColor,
        topLeft = topLeft,
        size = size,
        cornerRadius = cornerRadius,
    )
}

private fun DrawScope.drawSignalExclamationCutout(color: Color) {
    // Exclamation mark dimensions
    val exclamationDiameterPx = MobileSignalDimensions.ExclamationDiameterSp.toPx()
    val exclamationRadiusPx = exclamationDiameterPx / 2
    val exclamationHeightPx = MobileSignalDimensions.ExclamationHeightSp.toPx()
    val exclamationVerticalSpacingPx = MobileSignalDimensions.ExclamationVerticalSpacing.toPx()
    val exclamationTotalHeight =
        exclamationHeightPx + exclamationVerticalSpacingPx + exclamationDiameterPx
    val exclamationHorizontalOffsetPx = MobileSignalDimensions.ExclamationHorizontalOffset.toPx()

    // Position exclamation mark bottom-aligned with canvas
    val exclamationDotCenter =
        Offset(size.width - exclamationHorizontalOffsetPx, size.height - exclamationRadiusPx)
    val exclamationMarkTopLeft =
        Offset(exclamationDotCenter.x - exclamationRadiusPx, size.height - exclamationTotalHeight)
    val exclamationCornerRadius = CornerRadius(exclamationRadiusPx)
    val cutoutCenter = Offset(exclamationDotCenter.x, size.height - (exclamationTotalHeight / 2))

    // Transparent cutout
    drawCircle(
        color = Color.Transparent,
        radius = MobileSignalDimensions.ExclamationCutoutRadiusSp.toPx(),
        center = cutoutCenter,
        blendMode = BlendMode.SrcIn,
    )

    // Top bar for the exclamation mark
    drawRoundRect(
        color = color,
        topLeft = exclamationMarkTopLeft,
        size = Size(exclamationDiameterPx, exclamationHeightPx),
        cornerRadius = exclamationCornerRadius,
    )

    // Bottom circle for the exclamation mark
    drawCircle(color = color, center = exclamationDotCenter, radius = exclamationRadiusPx)
}

// Dimension class for mobile signal icon
private data class MobileSignalBarsDimensions(
    val totalWidth: TextUnit,
    val barsHorizontalPadding: TextUnit,
    /** 1-based index of the bar, so a level of N means N bars are highlighted */
    val numberOfBars: Int,
    val barHeightsByIndex: Map<Int, TextUnit>,
)

private val mobileSignalFourBarsDimensions =
    MobileSignalBarsDimensions(
        totalWidth = 16.sp,
        barsHorizontalPadding = 2.sp,
        numberOfBars = 4,
        barHeightsByIndex = mapOf(1 to 5.sp, 2 to 7.5.sp, 3 to 10.sp, 4 to 12.sp),
    )

private val mobileSignalFiveBarsDimensions =
    MobileSignalBarsDimensions(
        totalWidth = 20.5.sp,
        barsHorizontalPadding = 2.sp,
        numberOfBars = 5,
        barHeightsByIndex = mapOf(1 to 5.sp, 2 to 7.sp, 3 to 9.sp, 4 to 10.5.sp, 5 to 12.sp),
    )

private object MobileSignalDimensions {
    val ExclamationCutoutRadiusSp = 5.sp
    val ExclamationDiameterSp = 1.5.sp
    val ExclamationHeightSp = 4.5.sp
    val ExclamationVerticalSpacing = 1.sp
    val ExclamationHorizontalOffset = 1.sp
}

private object MobileIconDimensions {
    val IconHeightSp = 12.sp
    val IconSpacingSp = 2.sp
    val NetworkTypeIconSpacing = 6.sp
    val RoamingIconHeightSp = 10.sp
    val RoamingIconPaddingTopSp = 1.sp
}
