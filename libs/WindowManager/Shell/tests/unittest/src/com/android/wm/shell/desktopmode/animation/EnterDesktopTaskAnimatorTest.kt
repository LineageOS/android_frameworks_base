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
import android.os.SystemClock
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.IWindowContainerToken
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.shared.R
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Assert.assertFalse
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
 * Tests for [EnterDesktopTaskAnimator].
 *
 * Usage: atest WMShellUnitTests:EnterDesktopTaskAnimatorTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class EnterDesktopTaskAnimatorTest : ShellTestCase() {

    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)

    private val onTaskResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private val startTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val updateTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishCallback = mock<Transitions.TransitionFinishCallback>()
    private val mockDisplayController = mock<DisplayController>()
    private val desktopConfig = mock<DesktopConfig>()
    private val rootLeash = mock<SurfaceControl>()

    private lateinit var animator: EnterDesktopTaskAnimator

    @Before
    fun setUp() {
        mContext
            .getOrCreateTestableResources()
            .addOverride(
                R.integer.to_desktop_animation_duration_ms,
                TO_DESKTOP_ANIMATION_DURATION_MS.toInt(),
            )
        animator =
            EnterDesktopTaskAnimator(
                mContext,
                DesktopModeAnimationConfig(mContext, mockDisplayController),
                desktopConfig,
                { updateTransaction },
                onTaskResizeAnimationListener,
            )
    }

    private fun buildTaskResizeChange(): TransitionInfo.Change {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
            }
        val leash = mock<SurfaceControl>()
        val startBounds = Rect(0, 0, 1000, 1000)
        val endBounds = Rect(100, 100, 500, 500)
        val endOffset = Point(100, 100)
        return TransitionInfo.Change(task.token, leash).apply {
            mode = TRANSIT_CHANGE
            taskInfo = task
            startAbsBounds.set(startBounds)
            endAbsBounds.set(endBounds)
            endRelOffset.set(endOffset.x, endOffset.y)
        }
    }

    @Test
    fun animate_startsAndEndsAnimation() {
        val change = buildTaskResizeChange()

        animator.animate(
            change = change,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = finishCallback,
        )

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                change = eq(change),
                t = eq(startTransaction),
                bounds = eq(change.startAbsBounds),
            )

        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS)

        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(change.taskInfo!!.taskId))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun animate_onAnimationCreateReturnsHolder_animatesAdditionalProperty() {
        val change = buildTaskResizeChange()

        val propertyName = "testProperty"
        val mockPropertyValuesHolder = PropertyValuesHolder.ofFloat(propertyName, 0f, 1f)
        val mockPropertyUpdater = mock<(SurfaceControl.Transaction, String, Any) -> Unit>()
        val holder =
            SurfaceControlPropertyValuesHolder(mockPropertyValuesHolder, mockPropertyUpdater)

        whenever(
                onTaskResizeAnimationListener.onAnimationCreate(
                    eq(change.taskInfo!!.taskId),
                    eq(change.startAbsBounds),
                    eq(change.endAbsBounds),
                )
            )
            .thenReturn(holder)

        animator.animate(
            change = change,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = finishCallback,
        )

        // Advance animation to a point where we can check updates
        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS / 2)

        verify(onTaskResizeAnimationListener)
            .onAnimationCreate(
                eq(change.taskInfo!!.taskId),
                eq(change.startAbsBounds),
                eq(change.endAbsBounds),
            )
        verify(mockPropertyUpdater, atLeastOnce()).invoke(any(), eq(propertyName), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_VEIL_LESS_WINDOW_MAXIMIZATION_FOR_LISTED_APPS)
    fun animate_veilLessEnabled_endsAnimationAndCleansUp() {
        whenever(desktopConfig.isVeiledResizeEnabled).thenReturn(false)

        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = mock<WindowContainerToken>()
            }
        val leash = mock<SurfaceControl>()
        val snapshot = mock<SurfaceControl>()
        val startBounds = Rect(0, 0, 1000, 1000)
        val endBounds = Rect(100, 100, 500, 500)
        val endOffset = Point(100, 100)
        val change =
            TransitionInfo.Change(task.token, leash).apply {
                taskInfo = task
                startAbsBounds.set(startBounds)
                endAbsBounds.set(endBounds)
                endRelOffset.set(endOffset.x, endOffset.y)
                setSnapshot(snapshot, 0f)
            }

        animator.animate(
            change = change,
            startTransaction = startTransaction,
            finishTransaction = finishTransaction,
            finishCallback = finishCallback,
        )

        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS)

        // Verify cleanup uses finishTransaction (VeilLessResizeAnimationHelper.cleanUp calls
        // remove)
        verify(finishTransaction, atLeastOnce()).remove(any())

        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(task.taskId))
        verify(finishCallback).onTransitionFinished(null)
    }

    @Test
    fun animate_onAnimationCreateReturnsHolder_interrupt_doesNotProduceEndState() {
        val change = buildTaskResizeChange()
        val startState = TransitionUtil.getStartAnimState(change, SystemClock.uptimeMillis())
        startState.bounds.set(20f, 20f, 800f, 800f)

        val reportedStartBounds = Rect()
        whenever(onTaskResizeAnimationListener.onAnimationStart(any(), any(), any())).thenAnswer {
            invocation ->
            val bounds = invocation.arguments[2] as Rect
            reportedStartBounds.set(bounds)
        }

        val endCalled = arrayOf(false)
        animator.animate(change = change, fromState = startState, { _, _, _ -> }) {
            endCalled[0] = true
        }

        // Advance animation to a point where we can check updates
        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS / 2)

        animator.cancel()
        assertFalse(endCalled[0])
        assertEquals(reportedStartBounds, Rect().also { startState.bounds.round(it) })
        assertNotEquals(reportedStartBounds, Rect().also { animator.animState.bounds.round(it) })
    }

    @Test
    fun animate_onAnimationCreateReturnsHolder_endImmediately_producesEndState() {
        val change = buildTaskResizeChange()
        val startState = TransitionUtil.getStartAnimState(change, SystemClock.uptimeMillis())

        val endCalled = arrayOf(false)
        animator.animate(change = change, fromState = startState, { _, _, _ -> }) {
            endCalled[0] = true
        }

        // Advance animation to middle somewhere
        animatorTestRule.advanceTimeBy(TO_DESKTOP_ANIMATION_DURATION_MS / 2)

        assertFalse(endCalled[0])
        animator.end()
        assertTrue(endCalled[0])
        assertEquals(change.endAbsBounds, Rect().also { animator.animState.bounds.round(it) })
        verify(onTaskResizeAnimationListener).onAnimationEnd(eq(change.taskInfo!!.taskId))
    }

    companion object {
        @JvmStatic val TO_DESKTOP_ANIMATION_DURATION_MS = 300L
    }
}
