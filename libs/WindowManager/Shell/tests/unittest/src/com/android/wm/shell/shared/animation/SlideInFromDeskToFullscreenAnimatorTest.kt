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

package com.android.wm.shell.shared.animation

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopTestHelpers
import com.android.wm.shell.shared.animation.SlideInFromDeskToFullscreenAnimator.DeskToFullscreenBoundsChange
import com.android.wm.shell.shared.animation.SlideInFromDeskToFullscreenAnimator.SlideInConfig
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

/**
 * Test class for [SlideInFromDeskToFullscreenAnimator].
 *
 * Usage: atest WMShellUnitTests:SlideInFromDeskToFullscreenAnimatorTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class SlideInFromDeskToFullscreenAnimatorTest : ShellTestCase() {

    private val mockTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val transactionSupplier = { mockTransaction }
    private val onAnimationEndedLatch = CountDownLatch(1)
    private val onAnimationEnd = onAnimationEndedLatch::countDown
    private val logger: (String) -> Unit = {}

    private fun createFullscreenTask(): RunningTaskInfo {
        return DesktopTestHelpers.createFullscreenTaskBuilder(displayId = DEFAULT_DISPLAY)
            .setWindowingMode(WINDOWING_MODE_FULLSCREEN)
            .build()
    }

    private fun createDeskContainerTask(taskId: Int): RunningTaskInfo {
        return DesktopTestHelpers.createFreeformTask(displayId = DEFAULT_DISPLAY, taskId = taskId)
    }

    private fun createDesktopTask(taskId: Int, parentTaskId: Int): RunningTaskInfo {
        return DesktopTestHelpers.createFreeformTask(
            displayId = DEFAULT_DISPLAY,
            taskId = taskId,
            parentTaskId = parentTaskId,
        )
    }

    private fun createChange(taskInfo: RunningTaskInfo, mode: Int) =
        TransitionInfo.Change(MockToken.token(), mock()).apply {
            this.taskInfo = taskInfo
            this.mode = mode
        }

    @Test
    fun startAnimation_deskHasChanged_deskIsAnimated() {
        val fullscreenTask = createFullscreenTask()
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val deskContainerTask = createDeskContainerTask(taskId = 10)
        val deskContainerChange = createChange(deskContainerTask, TRANSIT_TO_BACK)

        val desktopTask1 = createDesktopTask(taskId = 11, parentTaskId = 10)
        val desktopTask1Change = createChange(desktopTask1, TRANSIT_TO_BACK)

        val desktopTask2 = createDesktopTask(taskId = 12, parentTaskId = 10)
        val desktopTask2Change = createChange(desktopTask2, TRANSIT_TO_BACK)

        val boundsChange =
            DeskToFullscreenBoundsChange(
                fullscreenChange = fullscreenChange,
                deskChange = deskContainerChange,
                deskTasks = listOf(desktopTask1Change, desktopTask2Change),
            )

        val slideInConfig =
            SlideInConfig(
                changes = boundsChange,
                fullscreenStartBounds = FULLSCREEN_START_BOUNDS,
                fullscreenEndBounds = FULLSCREEN_END_BOUNDS,
                deskStartBounds = DESK_START_BOUNDS,
                deskEndBounds = DESK_END_BOUNDS,
            )

        val animator =
            SlideInFromDeskToFullscreenAnimator.createAnimator(
                config = slideInConfig,
                transactionSupplier = transactionSupplier,
                onAnimationEnd = onAnimationEnd,
                logger = logger,
            )

        InstrumentationRegistry.getInstrumentation().runOnMainSync { animator.start() }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockTransaction, atLeastOnce())
            .setPosition(fullscreenChange.leash, FULLSCREEN_END_BOUNDS.left.toFloat(), 0f)
        verify(mockTransaction, atLeastOnce())
            .setPosition(deskContainerChange.leash, DESK_END_BOUNDS.left.toFloat(), 0f)
    }

    @Test
    fun startAnimation_noDeskChange_animatesFullscreen() {
        val fullscreenTask = createFullscreenTask()
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val boundsChange =
            DeskToFullscreenBoundsChange(
                fullscreenChange = fullscreenChange,
                deskChange = null,
                deskTasks = emptyList(),
            )

        val slideInConfig =
            SlideInConfig(
                changes = boundsChange,
                fullscreenStartBounds = FULLSCREEN_START_BOUNDS,
                fullscreenEndBounds = FULLSCREEN_END_BOUNDS,
                deskStartBounds = DESK_START_BOUNDS,
                deskEndBounds = DESK_END_BOUNDS,
            )

        val animator =
            SlideInFromDeskToFullscreenAnimator.createAnimator(
                config = slideInConfig,
                transactionSupplier = transactionSupplier,
                onAnimationEnd = onAnimationEnd,
                logger = logger,
            )

        InstrumentationRegistry.getInstrumentation().runOnMainSync { animator.start() }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockTransaction, atLeastOnce())
            .setPosition(fullscreenChange.leash, FULLSCREEN_END_BOUNDS.left.toFloat(), 0f)
    }

    @Test
    fun startAnimation_waitAnimationEnd_callsJankMonitorEnd() {
        val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
        val cuj = com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE

        val fullscreenTask = createFullscreenTask()
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val boundsChange =
            DeskToFullscreenBoundsChange(
                fullscreenChange = fullscreenChange,
                deskChange = null,
                deskTasks = emptyList(),
            )

        val slideInConfig =
            SlideInConfig(
                changes = boundsChange,
                fullscreenStartBounds = FULLSCREEN_START_BOUNDS,
                fullscreenEndBounds = FULLSCREEN_END_BOUNDS,
                deskStartBounds = DESK_START_BOUNDS,
                deskEndBounds = DESK_END_BOUNDS,
            )

        val animator =
            SlideInFromDeskToFullscreenAnimator.createAnimator(
                config = slideInConfig,
                transactionSupplier = transactionSupplier,
                onAnimationEnd = onAnimationEnd,
                logger = logger,
            )

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            animator.start(mockInteractionJankMonitor, cuj)
        }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockInteractionJankMonitor).end(cuj)
    }

    @Test
    fun startAnimation_cancelAnimation_callsJankMonitorCancel() {
        val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
        val cuj = com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE

        val fullscreenTask = createFullscreenTask()
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val boundsChange =
            DeskToFullscreenBoundsChange(
                fullscreenChange = fullscreenChange,
                deskChange = null,
                deskTasks = emptyList(),
            )

        val slideInConfig =
            SlideInConfig(
                changes = boundsChange,
                fullscreenStartBounds = FULLSCREEN_START_BOUNDS,
                fullscreenEndBounds = FULLSCREEN_END_BOUNDS,
                deskStartBounds = DESK_START_BOUNDS,
                deskEndBounds = DESK_END_BOUNDS,
            )

        val animator =
            SlideInFromDeskToFullscreenAnimator.createAnimator(
                config = slideInConfig,
                transactionSupplier = transactionSupplier,
                onAnimationEnd = onAnimationEnd,
                logger = logger,
            )

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            animator.start(mockInteractionJankMonitor, cuj)
            animator.cancel()
        }

        verify(mockInteractionJankMonitor).cancel(cuj)
    }

    private companion object {
        const val ANIMATION_DELAY = 5L
        const val DISPLAY_WIDTH = 1920
        const val DISPLAY_HEIGHT = 1080

        val DISPLAY_BOUNDS = Rect(0, 0, DISPLAY_WIDTH, DISPLAY_HEIGHT)
        val FULLSCREEN_START_BOUNDS = Rect(DISPLAY_BOUNDS).apply { offset(-DISPLAY_WIDTH, 0) }
        val FULLSCREEN_END_BOUNDS = Rect(DISPLAY_BOUNDS)
        val DESK_START_BOUNDS = Rect(DISPLAY_BOUNDS)
        val DESK_END_BOUNDS = Rect(DISPLAY_BOUNDS).apply { offset(DISPLAY_WIDTH, 0) }
    }
}
