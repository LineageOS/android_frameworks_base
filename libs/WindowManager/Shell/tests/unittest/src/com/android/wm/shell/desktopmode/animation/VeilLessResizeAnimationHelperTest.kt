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
import android.app.ActivityManager.TaskDescription
import android.graphics.Color
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat

import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/** Tests for [VeilLessResizeAnimationHelper]. */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class VeilLessResizeAnimationHelperTest : ShellTestCase() {

    private val taskLeash = mock<SurfaceControl>()
    private val snapshot = mock<SurfaceControl>()
    private val rootLeash = mock<SurfaceControl>()
    private val animationConfig = mock<DesktopModeAnimationConfig>()

    private lateinit var taskInfo: RunningTaskInfo

    @Before
    fun setUp() {
        taskInfo =
            RunningTaskInfo().apply {
                displayId = 0
                taskDescription = TaskDescription.Builder().setBackgroundColor(Color.BLUE).build()
            }
    }

    @Test
    fun start_setsUpSnapshotAndBackground() {
        whenever(animationConfig.getResizeAnimationScaleUpSwapPoint(0)).thenReturn(0.5f)
        val helper =
            VeilLessResizeAnimationHelper(
                context = mContext,
                taskLeash = taskLeash,
                snapshot = snapshot,
                isScaleUp = true,
                taskInfo = taskInfo,
                animationConfig = animationConfig,
            )
        val initialBounds = Rect(0, 0, 100, 100)
        val startTx = mock<SurfaceControl.Transaction>()

        helper.start(startTx, rootLeash, initialBounds)

        // Verify snapshot setup
        verify(startTx).reparent(snapshot, rootLeash)
        verify(startTx).setLayer(snapshot, Integer.MAX_VALUE - 1)
        verify(startTx).hide(taskLeash)
        verify(startTx).setPosition(snapshot, 0f, 0f)
        verify(startTx).setWindowCrop(snapshot, 100, 100)

        // Verify show calls: one for snapshot, one for background
        val showCaptor = argumentCaptor<SurfaceControl>()
        verify(startTx, times(2)).show(showCaptor.capture())
        assertThat(showCaptor.allValues).contains(snapshot)

        // Verify background setup (color is BLUE)
        val expectedColor = Color.valueOf(Color.BLUE)
        val expectedColorArray =
            floatArrayOf(expectedColor.red(), expectedColor.green(), expectedColor.blue())
        val backgroundLeash = showCaptor.allValues.first { it != snapshot }
        verify(startTx).setColor(eq(backgroundLeash), eq(expectedColorArray))
        verify(startTx).setLayer(eq(backgroundLeash), eq(-1))
    }

    @Test
    fun update_fractionLessThanSwapPoint_keepsSnapshot() {
        whenever(animationConfig.getResizeAnimationScaleUpSwapPoint(0)).thenReturn(0.5f)
        val helper =
            VeilLessResizeAnimationHelper(
                context = mContext,
                taskLeash = taskLeash,
                snapshot = snapshot,
                isScaleUp = true,
                taskInfo = taskInfo,
                animationConfig = animationConfig,
            )
        val startTx = mock<SurfaceControl.Transaction>()
        helper.start(startTx, rootLeash, Rect(0, 0, 100, 100))

        val updateTx = mock<SurfaceControl.Transaction>()
        val currentBounds = Rect(0, 0, 120, 120)
        helper.update(updateTx, interpolatedFraction = 0.4f, currentBounds = currentBounds)

        // Verify updateTx interactions
        verify(updateTx).hide(taskLeash)
        verify(updateTx).setPosition(snapshot, 0f, 0f)
        verify(updateTx).setWindowCrop(snapshot, 120, 120)
        verify(updateTx, never()).hide(snapshot)
        verify(updateTx, never()).show(taskLeash)
    }

    @Test
    fun update_fractionGreaterThanSwapPoint_swapsToLeash() {
        whenever(animationConfig.getResizeAnimationScaleUpSwapPoint(0)).thenReturn(0.5f)
        val helper =
            VeilLessResizeAnimationHelper(
                context = mContext,
                taskLeash = taskLeash,
                snapshot = snapshot,
                isScaleUp = true,
                taskInfo = taskInfo,
                animationConfig = animationConfig,
            )
        val startTx = mock<SurfaceControl.Transaction>()
        helper.start(startTx, rootLeash, Rect(0, 0, 100, 100))

        val updateTx = mock<SurfaceControl.Transaction>()
        val currentBounds = Rect(0, 0, 180, 180)
        helper.update(updateTx, interpolatedFraction = 0.6f, currentBounds = currentBounds)

        // Should swap: hide snapshot, show task leash
        verify(updateTx).hide(snapshot)
        verify(updateTx).show(taskLeash)
    }

    @Test
    fun cleanUp_snapshotVisible_hidesSnapshotShowsLeash() {
        whenever(animationConfig.getResizeAnimationScaleUpSwapPoint(0)).thenReturn(0.5f)
        val helper =
            VeilLessResizeAnimationHelper(
                context = mContext,
                taskLeash = taskLeash,
                snapshot = snapshot,
                isScaleUp = true,
                taskInfo = taskInfo,
                animationConfig = animationConfig,
            )
        val startTx = mock<SurfaceControl.Transaction>()
        helper.start(startTx, rootLeash, Rect(0, 0, 100, 100))

        val cleanUpTx = mock<SurfaceControl.Transaction>()
        helper.cleanUp(cleanUpTx)

        verify(cleanUpTx).hide(snapshot)
        verify(cleanUpTx).show(taskLeash)
        // should remove background
        verify(cleanUpTx).remove(any())
    }

    @Test
    fun cleanUp_snapshotNotVisible_onlyRemovesBackground() {
        whenever(animationConfig.getResizeAnimationScaleUpSwapPoint(0)).thenReturn(0.5f)
        val helper =
            VeilLessResizeAnimationHelper(
                context = mContext,
                taskLeash = taskLeash,
                snapshot = snapshot,
                isScaleUp = true,
                taskInfo = taskInfo,
                animationConfig = animationConfig,
            )
        val startTx = mock<SurfaceControl.Transaction>()
        helper.start(startTx, rootLeash, Rect(0, 0, 100, 100))

        val updateTx = mock<SurfaceControl.Transaction>()
        helper.update(updateTx, interpolatedFraction = 0.6f, Rect(0, 0, 180, 180))

        val cleanUpTx = mock<SurfaceControl.Transaction>()
        helper.cleanUp(cleanUpTx)

        // Should NOT hide snapshot or show leash in cleanUpTx because it already happened in
        // updateTx
        verify(cleanUpTx, never()).hide(snapshot)
        verify(cleanUpTx, never()).show(taskLeash)

        // CleanUp should remove background
        verify(cleanUpTx).remove(any())
    }
}
