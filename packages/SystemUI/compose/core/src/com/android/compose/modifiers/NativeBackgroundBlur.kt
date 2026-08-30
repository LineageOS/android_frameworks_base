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

package com.android.compose.modifiers

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable

/**
 * A modifier that draws a native hardware-accelerated background blur behind the composable using
 * [android.view.ViewRootImpl.createBackgroundBlurDrawable].
 *
 * The blur is performed and composited by SurfaceFlinger behind the window surface.
 *
 * Since Canvas clipping does not affect SurfaceFlinger, [cornerRadius] must be supplied directly to
 * clip the blur region.
 *
 * The blur radius is read from the [blurRadiusProvider] during the draw phase to avoid
 * recompositions during animations.
 *
 * @param cornerRadius The corner radius of the native blur region.
 * @param blurRadiusProvider A provider that returns the blur radius in pixels, evaluated with
 *   [Density].
 */
fun Modifier.nativeBackgroundBlur(
    cornerRadius: Dp,
    blurRadiusProvider: Density.() -> Int,
): Modifier = this then NativeBackgroundBlurElement(cornerRadius, blurRadiusProvider)

private data class NativeBackgroundBlurElement(
    val cornerRadius: Dp,
    val blurRadiusProvider: Density.() -> Int,
) : ModifierNodeElement<NativeBackgroundBlurNode>() {

    override fun create(): NativeBackgroundBlurNode =
        NativeBackgroundBlurNode(cornerRadius, blurRadiusProvider)

    override fun update(node: NativeBackgroundBlurNode) {
        node.cornerRadius = cornerRadius
        node.blurRadiusProvider = blurRadiusProvider
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "nativeBackgroundBlur"
        properties["cornerRadius"] = cornerRadius
    }
}

private class NativeBackgroundBlurNode(
    var cornerRadius: Dp,
    var blurRadiusProvider: Density.() -> Int,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var drawable: BackgroundBlurDrawable? = null

    override fun onAttach() {
        initDrawable()
    }

    override fun onDetach() {
        drawable?.setBlurRadius(0)
        drawable = null
    }

    override fun ContentDrawScope.draw() {
        if (drawable == null) {
            initDrawable()
        }

        drawable?.let { d ->
            val blurRadius = blurRadiusProvider()
            d.setCornerRadius(cornerRadius.toPx())
            d.setBounds(0, 0, size.width.toInt(), size.height.toInt())
            d.setBlurRadius(blurRadius)
            drawIntoCanvas { canvas -> d.draw(canvas.nativeCanvas) }
        }
        drawContent()
    }

    private fun initDrawable() {
        drawable =
            currentValueOf(LocalView).viewRootImpl?.createBackgroundBlurDrawable()?.apply {
                setBlurRadius(0)
                setXfermode(null)
            }
    }
}
