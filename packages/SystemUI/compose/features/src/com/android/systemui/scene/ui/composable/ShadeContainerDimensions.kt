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

import android.content.res.Resources
import android.util.Log
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.min
import com.android.systemui.res.R
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.shade.shared.model.ShadeMode.Dual
import com.android.systemui.shade.shared.model.ShadeMode.Single
import com.android.systemui.shade.shared.model.ShadeMode.Split

/**
 * The dimensions of a shade container (either notifications or Quick Settings).
 *
 * @param horizontalAlignment The horizontal alignment of this shade container on the screen.
 * @param margins Indicates the distance of the shade container from the edges of the screen.
 *   Important: In a floating (i.e. not full-width) Dual Shade layout, only half of the screen width
 *   is available to the shade container to render in. In that case, [margins] indicates the
 *   distance from the edge of the screen on one side, and from the middle of the screen on the
 *   other side. Note that this is only the minimum distance; if [width] is smaller than the
 *   available space to render the shade container, the distance from the middle of the screen will
 *   be larger than the margin.
 * @param width The width of the shade container. Subtract [contentPaddingHorizontal] to determine
 *   the width of its content (e.g. notifications).
 * @param contentPaddingTop The distance between the top of the shade container and its content.
 * @param contentPaddingBottom The distance between the bottom of the shade container and its
 *   content.
 * @param contentPaddingHorizontal The distance between the left/right edges of the shade container
 *   and its content.
 */
@Immutable
data class ShadeContainerDimensions(
    val horizontalAlignment: Alignment.Horizontal,
    val margins: PaddingValues,
    val width: Dp,
    val contentPaddingTop: Dp,
    val contentPaddingBottom: Dp,
    val contentPaddingHorizontal: Dp,
)

@Immutable
data class SceneContainerPreloadedResourcesImpl(
    override val isFullWidthShade: Boolean,
    override val notificationsShadeDimens: ShadeContainerDimensions,
    override val quickSettingsShadeDimens: ShadeContainerDimensions,
) : SceneContainerPreloadedResources

/** Calculates and outputs the updated [SceneContainerPreloadedResources]. */
fun calculatePreloadedResources(
    resources: Resources,
    density: Density,
    screenWidth: Dp,
    isFullWidthShade: Boolean,
    shadeMode: ShadeMode,
    windowInsetStart: Dp,
    windowInsetTop: Dp,
    windowInsetEnd: Dp,
    windowInsetBottom: Dp,
): SceneContainerPreloadedResources {
    return with(density) {
        when (shadeMode) {
            Single ->
                calculateSingleShadeResources(
                    resources = resources,
                    screenWidth = screenWidth,
                    windowInsetBottom = windowInsetBottom,
                )
            Split ->
                calculateSplitShadeResources(
                    resources = resources,
                    screenWidth = screenWidth,
                    windowInsetBottom = windowInsetBottom,
                )
            Dual ->
                if (isFullWidthShade) {
                    calculateFullWidthDualShadeResources(
                        resources,
                        screenWidth,
                        windowInsetTop = windowInsetTop,
                        windowInsetBottom = windowInsetBottom,
                    )
                } else {
                    calculateFloatingDualShadeResources(
                        resources = resources,
                        screenWidth = screenWidth,
                        windowInsetStart = windowInsetStart,
                        windowInsetTop = windowInsetTop,
                        windowInsetEnd = windowInsetEnd,
                        windowInsetBottom = windowInsetBottom,
                    )
                }
        }
    }
}

private fun Density.calculateSingleShadeResources(
    resources: Resources,
    screenWidth: Dp,
    windowInsetBottom: Dp,
): SceneContainerPreloadedResources {
    val contentPadding = resources.getDimension(R.dimen.notification_side_paddings_single).toDp()
    val contentPaddingBottom = maxOf(contentPadding, windowInsetBottom)
    val marginHorizontal =
        resources.getDimension(R.dimen.notification_panel_margin_horizontal).toDp()
    val horizontalAlignment = Alignment.CenterHorizontally

    return SceneContainerPreloadedResourcesImpl(
        isFullWidthShade = true,
        notificationsShadeDimens =
            // In the context of single shade notifications, "margins" refers to the spacing outside
            // the shade scrim, whereas contentPadding is the spacing within it.
            ShadeContainerDimensions(
                horizontalAlignment = horizontalAlignment,
                margins = PaddingValues(horizontal = marginHorizontal),
                width = screenWidth - (marginHorizontal * 2),
                contentPaddingTop = contentPadding,
                contentPaddingBottom = contentPaddingBottom,
                contentPaddingHorizontal = contentPadding,
            ),
        quickSettingsShadeDimens =
            // Since there's no shade scrim in Quick Settings, the margins are zero.
            ShadeContainerDimensions(
                horizontalAlignment = horizontalAlignment,
                margins = PaddingValues.Zero,
                width = screenWidth,
                contentPaddingTop = contentPadding,
                contentPaddingBottom = contentPaddingBottom,
                contentPaddingHorizontal = marginHorizontal,
            ),
    )
}

private fun Density.calculateSplitShadeResources(
    resources: Resources,
    screenWidth: Dp,
    windowInsetBottom: Dp,
): SceneContainerPreloadedResources {
    val contentPadding = resources.getDimension(R.dimen.notification_side_paddings_split).toDp()
    val marginHorizontal =
        resources.getDimension(R.dimen.notification_panel_margin_horizontal).toDp()
    val marginBottom = maxOf(contentPadding, windowInsetBottom)
    val panelWidth = screenWidth / 2 - marginHorizontal
    return SceneContainerPreloadedResourcesImpl(
        isFullWidthShade = false,
        notificationsShadeDimens =
            ShadeContainerDimensions(
                horizontalAlignment = Alignment.End,
                margins = PaddingValues(end = marginHorizontal, bottom = marginBottom),
                width = panelWidth,
                contentPaddingTop = contentPadding,
                contentPaddingBottom = contentPadding,
                contentPaddingHorizontal = contentPadding,
            ),
        quickSettingsShadeDimens =
            ShadeContainerDimensions(
                horizontalAlignment = Alignment.Start,
                margins = PaddingValues(start = marginHorizontal, bottom = marginBottom),
                width = panelWidth,
                contentPaddingTop = contentPadding,
                contentPaddingBottom = contentPadding,
                contentPaddingHorizontal = contentPadding,
            ),
    )
}

private fun Density.calculateFullWidthDualShadeResources(
    resources: Resources,
    screenWidth: Dp,
    windowInsetTop: Dp,
    windowInsetBottom: Dp,
): SceneContainerPreloadedResources {
    val contentPadding = resources.getDimension(R.dimen.notification_side_paddings_dual).toDp()
    val marginBottom = maxOf(windowInsetBottom, contentPadding)
    val fullWidthShadeDimensions =
        ShadeContainerDimensions(
            horizontalAlignment = Alignment.CenterHorizontally,
            margins = PaddingValues(bottom = marginBottom),
            width = screenWidth,
            contentPaddingTop = windowInsetTop,
            contentPaddingBottom = contentPadding,
            contentPaddingHorizontal = contentPadding,
        )
    return SceneContainerPreloadedResourcesImpl(
        isFullWidthShade = true,
        notificationsShadeDimens = fullWidthShadeDimensions,
        quickSettingsShadeDimens = fullWidthShadeDimensions,
    )
}

private fun Density.calculateFloatingDualShadeResources(
    resources: Resources,
    screenWidth: Dp,
    windowInsetStart: Dp,
    windowInsetTop: Dp,
    windowInsetEnd: Dp,
    windowInsetBottom: Dp,
): SceneContainerPreloadedResources {
    val alignNotificationsToEnd = resources.getBoolean(R.bool.config_notificationShadeOnTopEnd)

    return SceneContainerPreloadedResourcesImpl(
        isFullWidthShade = false,
        notificationsShadeDimens =
            calculateFloatingDualShadeDimensions(
                horizontalAlignment =
                    if (alignNotificationsToEnd) Alignment.End else Alignment.Start,
                resources = resources,
                screenWidth = screenWidth,
                windowInsetStart = windowInsetStart,
                windowInsetTop = windowInsetTop,
                windowInsetEnd = windowInsetEnd,
                windowInsetBottom = windowInsetBottom,
            ),
        quickSettingsShadeDimens =
            calculateFloatingDualShadeDimensions(
                horizontalAlignment = Alignment.End,
                resources = resources,
                screenWidth = screenWidth,
                windowInsetStart = windowInsetStart,
                windowInsetTop = windowInsetTop,
                windowInsetEnd = windowInsetEnd,
                windowInsetBottom = windowInsetBottom,
            ),
    )
}

private fun Density.calculateFloatingDualShadeDimensions(
    horizontalAlignment: Alignment.Horizontal,
    resources: Resources,
    screenWidth: Dp,
    windowInsetStart: Dp,
    windowInsetTop: Dp,
    windowInsetEnd: Dp,
    windowInsetBottom: Dp,
): ShadeContainerDimensions {
    val contentPadding = resources.getDimension(R.dimen.notification_side_paddings_dual).toDp()
    val minMarginHorizontalPx = resources.getDimension(R.dimen.overlay_panel_margin_horizontal)
    val marginFromStartEdge = maxOf(windowInsetStart, minMarginHorizontalPx.toDp())
    val marginFromEndEdge = maxOf(windowInsetEnd, minMarginHorizontalPx.toDp())
    val marginFromMiddle = resources.getDimension(R.dimen.overlay_panel_margin_from_middle).toDp()

    val (panelMarginStart, panelMarginEnd) =
        when (horizontalAlignment) {
            Alignment.Start -> marginFromStartEdge to marginFromMiddle
            Alignment.End -> marginFromMiddle to marginFromEndEdge
            else -> {
                Log.wtf(TAG, "Unexpected alignment in floating Dual Shade: $horizontalAlignment")
                marginFromStartEdge to marginFromEndEdge
            }
        }

    return ShadeContainerDimensions(
        horizontalAlignment = horizontalAlignment,
        margins =
            PaddingValues(
                start = panelMarginStart,
                top = maxOf(windowInsetTop, contentPadding),
                end = panelMarginEnd,
                bottom = maxOf(windowInsetBottom, contentPadding),
            ),
        width =
            min(
                resources.getDimension(R.dimen.overlay_panel_width).toDp(),
                (screenWidth / 2) - panelMarginStart - panelMarginEnd,
            ),
        contentPaddingTop = contentPadding,
        contentPaddingBottom = contentPadding,
        contentPaddingHorizontal = contentPadding,
    )
}

private const val TAG = "ShadeContainerDimensions"
