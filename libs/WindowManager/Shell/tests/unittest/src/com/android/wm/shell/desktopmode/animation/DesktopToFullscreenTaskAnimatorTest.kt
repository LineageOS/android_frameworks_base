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

import android.animation.AnimatorTestRule
import android.app.ActivityManager.RunningTaskInfo
import android.graphics.Point
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.shared.R
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.Mockito.mock
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

/**
 * Tests for [DesktopToFullscreenTaskAnimator].
 *
 * Usage: atest WMShellUnitTests:DesktopToFullscreenTaskAnimatorTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DesktopToFullscreenTaskAnimatorTest : ShellTestCase() {
    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)

    private val onTaskResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private val startTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val updateTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishCallback = mock<Transitions.TransitionFinishCallback>()
    private val mockDisplayController = mock<DisplayController>()

    private lateinit var animator: DesktopToFullscreenTaskAnimator

    @Before
    fun setUp() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.to_fullscreen_animation_duration_ms,
                TO_FULLSCREEN_ANIMATION_DURATION_MS.toInt(),
            )
        animator =
            DesktopToFullscreenTaskAnimator(
                DesktopModeAnimationConfig(mContext, mockDisplayController),
                { updateTransaction },
                onTaskResizeAnimationListener,
            )
    }

    fun animate_startsAndEndsAnimation() {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(android.window.IWindowContainerToken::class.java))
            }
        val leash = mock(SurfaceControl::class.java)
        val startBounds = Rect(100, 100, 500, 500)
        val endBounds = Rect(0, 0, 1000, 1000)
        val change =
            TransitionInfo.Change(task.token, leash).apply {
                taskInfo = task
                startAbsBounds.set(startBounds)
                endAbsBounds.set(endBounds)
            }

        animator.animate(change, startTransaction, finishCallback)

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                taskId = eq(task.taskId),
                t = eq(startTransaction),
                bounds = eq(startBounds),
            )

        animatorTestRule.advanceTimeBy(TO_FULLSCREEN_ANIMATION_DURATION_MS)

        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(task.taskId))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun animate_withOverrideStartPosition_startsAtOverride() {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(android.window.IWindowContainerToken::class.java))
            }
        val leash = mock(SurfaceControl::class.java)
        val startBounds = Rect(100, 100, 500, 500)
        val endBounds = Rect(0, 0, 1000, 1000)
        val overrideStartPoint = Point(200, 200)
        val expectedStartBounds = Rect(200, 200, 600, 600)
        val change =
            TransitionInfo.Change(task.token, leash).apply {
                taskInfo = task
                startAbsBounds.set(startBounds)
                endAbsBounds.set(endBounds)
            }

        animator.animate(
            change,
            startTransaction,
            finishCallback,
            overrideStartPosition = overrideStartPoint,
        )

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                taskId = eq(task.taskId),
                t = eq(startTransaction),
                bounds = eq(expectedStartBounds),
            )
    }

    companion object {
        @JvmStatic val TO_FULLSCREEN_ANIMATION_DURATION_MS = 300L
    }
}
