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
import android.animation.PropertyValuesHolder
import android.app.ActivityManager.RunningTaskInfo
import android.graphics.Point
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.window.IWindowContainerToken
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.shared.R
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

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
    private val finishTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishCallback = mock<Transitions.TransitionFinishCallback>()
    private val mockDisplayController = mock<DisplayController>()
    private val desktopConfig = mock<DesktopConfig>()
    private val rootLeash = mock<SurfaceControl>()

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
                mContext,
                DesktopModeAnimationConfig(mContext, mockDisplayController),
                desktopConfig,
                { updateTransaction },
                onTaskResizeAnimationListener,
            )
    }

    @Test
    fun animate_startsAndEndsAnimation() {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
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

        animator.animate(change, rootLeash, startTransaction, finishTransaction, finishCallback)

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                taskId = eq(task.taskId),
                t = eq(startTransaction),
                bounds = eq(startBounds),
                shouldShowVeil = eq(true),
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
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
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
            rootLeash,
            startTransaction,
            finishTransaction,
            finishCallback,
            overrideStartPosition = overrideStartPoint,
        )

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                taskId = eq(task.taskId),
                t = eq(startTransaction),
                bounds = eq(expectedStartBounds),
                shouldShowVeil = eq(true),
            )
    }

    @Test
    fun animate_onAnimationCreateReturnsHolder_animatesAdditionalProperty() {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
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

        val propertyName = "testProperty"
        val mockPropertyValuesHolder = PropertyValuesHolder.ofFloat(propertyName, 0f, 1f)
        val mockPropertyUpdater = mock<(SurfaceControl.Transaction, String, Any) -> Unit>()
        val holder =
            SurfaceControlPropertyValuesHolder(mockPropertyValuesHolder, mockPropertyUpdater)

        whenever(
                onTaskResizeAnimationListener.onAnimationCreate(
                    eq(task.taskId),
                    eq(startBounds),
                    eq(endBounds),
                )
            )
            .thenReturn(holder)

        animator.animate(change, rootLeash, startTransaction, finishTransaction, finishCallback)

        // Advance animation to a point where we can check updates
        animatorTestRule.advanceTimeBy(TO_FULLSCREEN_ANIMATION_DURATION_MS / 2)

        verify(onTaskResizeAnimationListener)
            .onAnimationCreate(eq(task.taskId), eq(startBounds), eq(endBounds))
        verify(mockPropertyUpdater, atLeastOnce()).invoke(any(), eq(propertyName), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun animate_veilLessEnabled_usesVeilLessHelper() {
        whenever(desktopConfig.isVeiledResizeEnabled).thenReturn(false)

        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
            }
        val leash = mock(SurfaceControl::class.java)
        val snapshot = mock(SurfaceControl::class.java)
        val startBounds = Rect(100, 100, 500, 500)
        val endBounds = Rect(0, 0, 1000, 1000)
        val change =
            TransitionInfo.Change(task.token, leash).apply {
                taskInfo = task
                startAbsBounds.set(startBounds)
                endAbsBounds.set(endBounds)
                setSnapshot(snapshot, 0f)
            }

        animator.animate(change, rootLeash, startTransaction, finishTransaction, finishCallback)

        // Verify that we don't show veil (shouldShowVeil = false)
        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                taskId = eq(task.taskId),
                t = eq(startTransaction),
                bounds = eq(startBounds),
                shouldShowVeil = eq(false),
            )

        // Verify that startTransaction hides the taskLeash (done by VeilLessResizeAnimationHelper)
        verify(startTransaction).hide(leash)

        animatorTestRule.advanceTimeBy(TO_FULLSCREEN_ANIMATION_DURATION_MS)

        // Verify cleanup uses finishTransaction (VeilLessResizeAnimationHelper.cleanUp calls
        // remove)
        verify(finishTransaction, atLeastOnce()).remove(any())

        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(task.taskId))
        verify(finishCallback).onTransitionFinished(null)
    }

    companion object {
        @JvmStatic val TO_FULLSCREEN_ANIMATION_DURATION_MS = 300L
    }
}
