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

package com.android.wm.shell.desktopmode.animation

import android.content.Context
import android.util.SparseArray
import android.view.Display
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.shared.R
import javax.inject.Inject

/** Configuration for desktop mode animations. */
@WMSingleton
class DesktopModeAnimationConfig
@Inject
constructor(private val context: Context, private val displayController: DisplayController) {

    private val configs = SparseArray<CachedConfig>()

    init {
        displayController.addDisplayWindowListener(
            object : DisplayController.OnDisplaysChangedListener {
                override fun onDisplayRemoved(displayId: Int) {
                    configs.remove(displayId)
                }
            }
        )
    }

    /** Returns the duration for the toggle resize animation on the specified display. */
    fun getToggleResizeDuration(displayId: Int = Display.DEFAULT_DISPLAY): Long =
        getDisplayConfig(displayId).toggleResizeDuration

    /** Returns the duration for the enter desktop animation on the specified display. */
    fun getToDesktopDuration(displayId: Int = Display.DEFAULT_DISPLAY): Long =
        getDisplayConfig(displayId).toDesktopDuration

    /**
     * Returns the duration for the exit desktop (to fullscreen) animation on the specified display.
     */
    fun getToFullscreenDuration(displayId: Int = Display.DEFAULT_DISPLAY): Long =
        getDisplayConfig(displayId).toFullscreenDuration

    /** Returns the default duration for minimizing a desktop window on the specified display. */
    fun getMinimizeWindowDuration(displayId: Int = Display.DEFAULT_DISPLAY): Long =
        getDisplayConfig(displayId).minimizeWindowDuration

    /**
     * Returns the taskbar vertical settle offset in dp for minimizing a desktop window on the
     * specified display.
     */
    fun getMinimizeWindowTaskbarOffsetDp(displayId: Int = Display.DEFAULT_DISPLAY): Long =
        getDisplayConfig(displayId).minimizeWindowTaskbarOffsetDp

    /** Returns the swap point fraction for veil-less resize animation during Scale-Up. */
    fun getResizeAnimationScaleUpSwapPoint(displayId: Int = Display.DEFAULT_DISPLAY): Float =
        getDisplayConfig(displayId).resizeAnimationScaleUpSwapPoint

    /** Returns the swap point fraction for veil-less resize animation during Scale-Down. */
    fun getResizeAnimationScaleDownSwapPoint(displayId: Int = Display.DEFAULT_DISPLAY): Float =
        getDisplayConfig(displayId).resizeAnimationScaleDownSwapPoint

    private fun getDisplayConfig(displayId: Int): CachedConfig {
        var config = configs.get(displayId)
        if (config == null) {
            val displayContext =
                if (displayId == Display.DEFAULT_DISPLAY) {
                    context
                } else {
                    val display = displayController.getDisplay(displayId)
                    if (display != null) {
                        context.createDisplayContext(display)
                    } else {
                        context
                    }
                }
            config = CachedConfig(displayContext)
            configs.put(displayId, config)
        }
        return config
    }

    private class CachedConfig(context: Context) {
        val toggleResizeDuration: Long =
            context.resources.getInteger(R.integer.desktop_mode_toggle_resize_duration_ms).toLong()
        val toDesktopDuration: Long =
            context.resources.getInteger(R.integer.to_desktop_animation_duration_ms).toLong()
        val toFullscreenDuration: Long =
            context.resources.getInteger(R.integer.to_fullscreen_animation_duration_ms).toLong()
        val minimizeWindowDuration: Long =
            context.resources
                .getInteger(R.integer.desktop_mode_default_minimize_duration_ms)
                .toLong()
        val minimizeWindowTaskbarOffsetDp: Long =
            context.resources.getInteger(R.integer.desktop_mode_default_minimize_offset_dp).toLong()
        val resizeAnimationScaleUpSwapPoint: Float =
            context.resources.getFloat(R.dimen.desktop_mode_resize_animation_scale_up_swap_point)
        val resizeAnimationScaleDownSwapPoint: Float =
            context.resources.getFloat(R.dimen.desktop_mode_resize_animation_scale_down_swap_point)
    }
}
