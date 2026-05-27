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

package com.android.systemui.common.shared.colors

import android.content.Context
import com.android.internal.graphics.ColorUtils

object BlurPanelColors {

    @JvmStatic
    fun panelWithSE0(context: Context, blurSupported: Boolean): Int {
        return if (blurSupported) {
            ColorUtils.compositeColors(
                SurfaceEffectColors.surfaceEffect0(context),
                panelColor(context, true),
            )
        } else {
            panelColor(context, false)
        }
    }

    @JvmStatic
    fun panelColor(context: Context, blurSupported: Boolean): Int {
        return if (blurSupported) {
            panelStandard(context)
        } else {
            panelFallback(context)
        }
    }

    @JvmStatic
    private fun panelStandard(context: Context): Int {
        val layerAbove = context.getColor(com.android.internal.R.color.shade_panel_fg)
        val layerBelow = context.getColor(com.android.internal.R.color.shade_panel_bg)
        return ColorUtils.compositeColors(layerAbove, layerBelow)
    }

    @JvmStatic
    private fun panelFallback(context: Context): Int {
        return context.getColor(com.android.internal.R.color.shade_panel_fallback)
    }
}
