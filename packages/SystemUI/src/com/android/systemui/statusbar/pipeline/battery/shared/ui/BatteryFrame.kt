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

package com.android.systemui.statusbar.pipeline.battery.shared.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addSvg
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** Instead of reading from xml, we can define the battery here with a single Path */
object BatteryFrame {
    val bodyPathSpec: PathSpec =
        PathSpec(
            path =
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect =
                                Rect(
                                    left = protectionPathWidth,
                                    top = protectionPathWidth,
                                    right = (innerWidth + protectionPathWidth),
                                    bottom = (innerHeight + protectionPathWidth),
                                ),
                            topLeft = CornerRadius(cornerRadius),
                            topRight = CornerRadius(cornerRadius),
                            bottomRight = CornerRadius(cornerRadius),
                            bottomLeft = CornerRadius(cornerRadius),
                        )
                    )
                },
            viewportWidth = (innerWidth + 2 * protectionPathWidth).dp,
            viewportHeight = (innerHeight + 2 * protectionPathWidth).dp,
        )

    val capPathSpec: PathSpec =
        PathSpec(
            path =
                Path().apply {
                    addSvg(
                        "M0.3333,-0.0037L0,-0.0037L0,6.0234L0.3333,6.0234C0.9777,6.0234 1.5,5.5011 1.5,4.8567L1.5,1.163C1.5,0.5187 0.9777,-0.0037 0.3333,-0.0037Z"
                    )
                },
            viewportWidth = 1.5.dp,
            viewportHeight = 6.03.dp,
        )

    /** The width of the drawable that is usable for inside elements */
    const val innerWidth = 24f

    /** The height of the drawable that is usable for inside elements */
    const val innerHeight = 13f

    /**
     * How much space is reserved on the top and bottom of the drawable for the protection path. If
     * the path is enabled, it will draw at 2x this width, since the line will be centered on the
     * body path
     */
    const val protectionPathWidth = 1f

    /** Corner radius for the battery body */
    const val cornerRadius = 4f
}

/**
 * Encapsulates both the [Path] and the drawn dimensions of the internal SVG path. Use [scaleTo] to
 * determine the appropriate scale factor (x and y) to fit the frame into its container
 */
data class PathSpec(val path: Path, val viewportWidth: Dp, val viewportHeight: Dp) {
    /** Return the appropriate scale to achieve FIT_CENTER-type scaling */
    fun scaleTo(w: Float, h: Float): Float {
        // FIT_CENTER for the path, this determines how much we need to scale up to fit the bounds
        // without skewing
        val xScale = w / viewportWidth.value
        val yScale = h / viewportHeight.value

        return min(xScale, yScale)
    }

    fun scaledSize(scale: Float): Size =
        Size(width = viewportWidth.value * scale, height = viewportHeight.value * scale)
}
