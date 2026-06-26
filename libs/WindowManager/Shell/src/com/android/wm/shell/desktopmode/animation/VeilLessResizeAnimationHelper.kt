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

import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.view.SurfaceControl
import com.android.wm.shell.shared.R


/**
 * Helper to manage the snapshot and background layers during a veil-less resize transition. It
 * shows the snapshot at the start (while hiding the leash) and swaps them when the progress reaches
 * the swap point.
 */
class VeilLessResizeAnimationHelper(
    private val context: Context,
    private val taskLeash: SurfaceControl,
    private val snapshot: SurfaceControl, // Kept as sibling in transition root
    private val isScaleUp: Boolean,
    private val taskInfo: RunningTaskInfo,
    private val animationConfig: DesktopModeAnimationConfig,
) {
    private var snapshotBackground: SurfaceControl? = null
    private var snapshotVisible = false

    private val swapPoint =
        if (isScaleUp) {
            animationConfig.getResizeAnimationScaleUpSwapPoint(taskInfo.displayId)
        } else {
            animationConfig.getResizeAnimationScaleDownSwapPoint(taskInfo.displayId)
        }

    fun start(t: SurfaceControl.Transaction, rootLeash: SurfaceControl, initialBounds: Rect) {
        // Reparent snapshot to transition root to make it sibling of taskLeash
        t.reparent(snapshot, rootLeash)
        t.setLayer(snapshot, SNAPSHOT_LAYER)

        val cornerRadius =
            context.resources
                .getDimensionPixelSize(R.dimen.desktop_windowing_freeform_rounded_corner_radius)
                .toFloat()
        t.setCornerRadius(snapshot, cornerRadius)

        // Explicitly hide the leash while the snapshot is visible
        t.hide(taskLeash)

        // Position and crop snapshot to initial bounds
        t.setPosition(snapshot, initialBounds.left.toFloat(), initialBounds.top.toFloat())
        t.setWindowCrop(snapshot, initialBounds.width(), initialBounds.height())
        t.show(snapshot)

        // Set background color layer if available to fill empty spaces during scale-up.
        // If not set (0), fallback to Color.WHITE.
        val backgroundColorInt =
            taskInfo.taskDescription?.backgroundColor?.takeIf { it != 0 } ?: Color.WHITE
        val color = Color.valueOf(backgroundColorInt)
        val colorArray = floatArrayOf(color.red(), color.green(), color.blue())

        snapshotBackground =
            SurfaceControl.Builder()
                .setName("VeilLessResizeAnimationHelper snapshot background")
                .setColorLayer()
                // Parent to snapshot so it inherits visibility and corner radius cropping
                .setParent(snapshot)
                .setCallsite("VeilLessResizeAnimationHelper.start")
                .build()

        val background = checkNotNull(snapshotBackground) {
            "expected non-null snapshot background surface"
        }
        t.setColor(background, colorArray)
        t.setLayer(background, SNAPSHOT_BACKGROUND_LAYER) // Place below snapshot content
        t.show(background)

        snapshotVisible = true
    }

    /**
     * Updates the visibility and bounds of the snapshot, or reveals the leash. The caller (handler)
     * must pass the interpolated fraction and the current animating bounds.
     */
    fun update(t: SurfaceControl.Transaction, interpolatedFraction: Float, currentBounds: Rect) {
        if (!snapshotVisible) return

        if (interpolatedFraction < swapPoint) {
            t.hide(taskLeash)
            t.setPosition(snapshot, currentBounds.left.toFloat(), currentBounds.top.toFloat())
            t.setWindowCrop(snapshot, currentBounds.width(), currentBounds.height())
        } else {
            // Swap: Hide snapshot and reveal leash
            t.hide(snapshot)
            t.show(taskLeash)
            snapshotVisible = false
        }
    }

    fun cleanUp(t: SurfaceControl.Transaction) {
        if (snapshotVisible) {
            t.hide(snapshot)
            t.show(taskLeash)
        }
        snapshotBackground?.let {
            t.remove(it)
            it.release()
        }
        snapshotBackground = null
        snapshotVisible = false
    }

    companion object {
        // Layer for the snapshot, just below the max layer.
        private const val SNAPSHOT_LAYER = Integer.MAX_VALUE - 1

        // Layer for the snapshot background, placed below the snapshot content.
        private const val SNAPSHOT_BACKGROUND_LAYER = -1
    }
}
