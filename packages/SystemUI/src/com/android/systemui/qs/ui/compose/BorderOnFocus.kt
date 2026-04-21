/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.qs.ui.compose

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Provides a rounded rect border when the element is focused.
 *
 * This should be used for elements that are themselves rounded rects.
 */
fun Modifier.borderOnFocus(
    color: Color,
    cornerSize: CornerSize,
    strokeWidth: Dp = 3.dp,
    paddingHorizontal: Dp = 2.dp,
    paddingVertical: Dp = 2.dp,
) =
    this then
        BorderOnFocusElement(
            color = color,
            cornerSize = cornerSize,
            strokeWidth = strokeWidth,
            paddingHorizontal = paddingHorizontal,
            paddingVertical = paddingVertical,
            innerColor = null,
            innerWidth = 0.dp,
            innerInset = 0.dp,
        )

/**
 * Provides a circular focus ring for buttons, using [MaterialTheme.colorScheme.secondary]. This is
 * specifically for standard rounded buttons (capsules) and ensures the ring is not larger than the
 * button itself.
 *
 * Note: This uses a default padding of `-2.dp` (inset) to keep the focus ring strictly within the
 * view bounds, unlike the default `2.dp` padding in [borderOnFocus] which expands outward.
 */
@Composable
@ReadOnlyComposable
fun Modifier.roundBorderOnFocus(): Modifier {
    return this.borderOnFocus(
        color = MaterialTheme.colorScheme.secondary,
        cornerSize = CornerSize(percent = 50),
        paddingHorizontal = (-2).dp,
        paddingVertical = (-2).dp,
    )
}

/**
 * Provides a focus ring with a double-stroke effect (outer and inner border).
 *
 * This is typically used for filled buttons because they may have the same background color as the
 * focus ring. The double stroke effect creates a floating ring appearance and ensures the ring is
 * not larger than the button itself.
 *
 * @param percent The corner radius percentage (defaults to 50 for capsules/circles).
 * @param paddingVertical Vertical padding from the view bounds.
 * @param paddingHorizontal Horizontal padding from the view bounds.
 */
@Composable
@ReadOnlyComposable
fun Modifier.doubleBorderOnFocus(
    percent: Int = 50,
    paddingVertical: Dp = (-2).dp,
    paddingHorizontal: Dp = (-2).dp,
): Modifier {
    return this then
        BorderOnFocusElement(
            color = MaterialTheme.colorScheme.secondary,
            cornerSize = CornerSize(percent = percent),
            strokeWidth = 3.dp,
            paddingVertical = paddingVertical,
            paddingHorizontal = paddingHorizontal,
            innerColor = MaterialTheme.colorScheme.onPrimary,
            innerWidth = 3.dp,
            innerInset = 1.dp,
        )
}

private class BorderOnFocusNode(
    var color: Color,
    var cornerSize: CornerSize,
    var strokeWidth: Dp,
    var paddingHorizontal: Dp,
    var paddingVertical: Dp,
    var innerColor: Color?,
    var innerWidth: Dp,
    var innerInset: Dp,
) : FocusEventModifierNode, DrawModifierNode, Modifier.Node() {

    private var focused by mutableStateOf(false)

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.isFocused
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val focusOutline =
            Rect(
                left = -paddingHorizontal.toPx(),
                top = -paddingVertical.toPx(),
                right = size.width + paddingHorizontal.toPx(),
                bottom = size.height + paddingVertical.toPx(),
            )
        if (focused) {
            if (innerColor != null) {
                val innerOutline = focusOutline.inflate(-innerInset.toPx())
                drawRoundRect(
                    color = innerColor!!,
                    topLeft = innerOutline.topLeft,
                    size = innerOutline.size,
                    cornerRadius = CornerRadius(cornerSize.toPx(innerOutline.size, this)),
                    style = Stroke(innerWidth.toPx()),
                )
            }

            drawRoundRect(
                color = color,
                topLeft = focusOutline.topLeft,
                size = focusOutline.size,
                cornerRadius = CornerRadius(cornerSize.toPx(focusOutline.size, this)),
                style = Stroke(strokeWidth.toPx()),
            )
        }
    }
}

private data class BorderOnFocusElement(
    val color: Color,
    val cornerSize: CornerSize,
    val strokeWidth: Dp,
    val paddingHorizontal: Dp,
    val paddingVertical: Dp,
    val innerColor: Color?,
    val innerWidth: Dp,
    val innerInset: Dp,
) : ModifierNodeElement<BorderOnFocusNode>() {
    override fun create(): BorderOnFocusNode {
        return BorderOnFocusNode(
            color,
            cornerSize,
            strokeWidth,
            paddingHorizontal,
            paddingVertical,
            innerColor,
            innerWidth,
            innerInset,
        )
    }

    override fun update(node: BorderOnFocusNode) {
        node.color = color
        node.cornerSize = cornerSize
        node.strokeWidth = strokeWidth
        node.paddingHorizontal = paddingHorizontal
        node.paddingVertical = paddingVertical
        node.innerColor = innerColor
        node.innerWidth = innerWidth
        node.innerInset = innerInset
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "borderOnFocus"
        properties["color"] = color
        properties["cornerSize"] = cornerSize
        properties["strokeWidth"] = strokeWidth
        properties["paddingHorizontal"] = paddingHorizontal
        properties["paddingVertical"] = paddingVertical
        properties["innerColor"] = innerColor
        properties["innerWidth"] = innerWidth
        properties["innerInset"] = innerInset
    }
}
