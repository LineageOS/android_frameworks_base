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
package com.android.wm.shell.animation

import android.animation.AnimatorTestRule
import android.animation.PropertyValuesHolder
import android.app.ActivityManager.RunningTaskInfo
import android.graphics.Point
import android.graphics.Rect
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.IWindowContainerToken
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.internal.dynamicanimation.animation.SpringForce
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [SpringBoundsChangeAnimation].
 *
 * Usage: atest WMShellUnitTests:SpringBoundsChangeAnimationTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class SpringBoundsChangeAnimationTest : ShellTestCase() {

    @JvmField @Rule val animatorTestRule = AnimatorTestRule(this)

    private val onTaskResizeAnimationListener = mock<OnTaskResizeAnimationListener>()
    private val updateTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)

    private val positionSpringConfig =
        PhysicsAnimator.SpringConfig(
            SpringForce.STIFFNESS_LOW,
            SpringForce.DAMPING_RATIO_LOW_BOUNCY * 100f,
        )
    private val sizeSpringConfig =
        PhysicsAnimator.SpringConfig(
            SpringForce.STIFFNESS_LOW,
            SpringForce.DAMPING_RATIO_NO_BOUNCY * 100f,
        )

    private fun buildTaskResizeChange(): TransitionInfo.Change {
        val task =
            RunningTaskInfo().apply {
                taskId = 1
                token = WindowContainerToken(mock(IWindowContainerToken::class.java))
            }
        val leash = mock(SurfaceControl::class.java)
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

    private fun setupResizeListener(change: TransitionInfo.Change, onUpdated: () -> Unit) {
        val propertyName = "testProperty"
        val mockPropertyValuesHolder = PropertyValuesHolder.ofFloat(propertyName, 0f, 1f)
        val holder =
            SurfaceControlPropertyValuesHolder(mockPropertyValuesHolder) { _, _, _ -> onUpdated() }
        whenever(
                onTaskResizeAnimationListener.onAnimationCreate(
                    eq(change.taskInfo!!.taskId),
                    eq(change.startAbsBounds),
                    eq(change.endAbsBounds),
                )
            )
            .thenReturn(holder)
    }

    @Test
    fun animate_startsAndEndsAnimation() {
        val change = buildTaskResizeChange()

        val propertyUpdated = arrayOf(false)
        setupResizeListener(change) { propertyUpdated[0] = true }

        val startState = TransitionUtil.getStartAnimState(change, System.currentTimeMillis())

        val endCalled = arrayOf(false)

        val animator =
            SpringBoundsChangeAnimation(
                change,
                startState,
                { updateTransaction },
                onTaskResizeAnimationListener,
                positionSpringConfig,
                sizeSpringConfig,
                { _, _ -> },
            ) {
                endCalled[0] = true
            }
        animator.start(startTransaction = null)

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                eq(change.taskInfo!!.taskId),
                eq(updateTransaction),
                eq(change.startAbsBounds),
                any(),
            )

        animator.end()

        assertThat(propertyUpdated[0]).isTrue()
        assertThat(endCalled[0]).isTrue()
    }

    @Test
    fun animate_cancelAnimation() {
        val change = buildTaskResizeChange()

        val startState = TransitionUtil.getStartAnimState(change, System.currentTimeMillis())

        val endCalled = arrayOf(false)

        val animator =
            SpringBoundsChangeAnimation(
                change,
                startState,
                { updateTransaction },
                onTaskResizeAnimationListener,
                positionSpringConfig,
                sizeSpringConfig,
                { _, _ -> },
            ) {
                endCalled[0] = true
            }
        animator.start(startTransaction = null)

        verify(onTaskResizeAnimationListener)
            .onAnimationStart(
                eq(change.taskInfo!!.taskId),
                eq(updateTransaction),
                eq(change.startAbsBounds),
                any(),
            )

        animator.cancel()

        assertThat(endCalled[0]).isFalse()
    }

    @Test
    fun getAnimationFraction_returnsFraction() {
        val fraction =
            SpringBoundsChangeAnimation.getAnimationFraction(
                startBounds = Rect(0, 0, 0, 0),
                endBounds = Rect(0, 0, 10, 10),
                animBounds = Rect(0, 0, 5, 5),
            )
        assertThat(fraction).isWithin(TOLERANCE).of(0.5f)
    }

    @Test
    fun getAnimationFraction_animBoundsSameAsEnd_returnsOne() {
        val fraction =
            SpringBoundsChangeAnimation.getAnimationFraction(
                startBounds = Rect(0, 0, 0, 0),
                endBounds = Rect(0, 0, 10, 10),
                animBounds = Rect(0, 0, 10, 10),
            )
        assertThat(fraction).isWithin(TOLERANCE).of(1f)
    }

    @Test
    fun getAnimationFraction_startAndEndBoundsSameWidth_usesHeight() {
        val fraction =
            SpringBoundsChangeAnimation.getAnimationFraction(
                startBounds = Rect(0, 0, 10, 10),
                endBounds = Rect(0, 0, 10, 30),
                animBounds = Rect(0, 0, 10, 25),
            )
        assertThat(fraction).isWithin(TOLERANCE).of(0.75f)
    }

    @Test
    fun getAnimationFraction_startAndEndBoundsSame_returnsZero() {
        val fraction =
            SpringBoundsChangeAnimation.getAnimationFraction(
                startBounds = Rect(0, 0, 10, 10),
                endBounds = Rect(0, 0, 10, 10),
                animBounds = Rect(0, 0, 10, 25),
                noChange = 0f,
            )
        assertThat(fraction).isWithin(TOLERANCE).of(0f)
    }

    private companion object {
        private const val TOLERANCE = 1e-5f
    }
}
