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

package com.android.wm.shell.windowdecor

import android.animation.AnimatorTestRule
import android.graphics.Rect
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.verify
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Tests for [MoveToDesktopAnimator]. */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class MoveToDesktopAnimatorTest : ShellTestCase() {
    @get:Rule val setFlagsRule = SetFlagsRule()
    @JvmField @Rule val mAnimatorTestRule = AnimatorTestRule(this)

    private val windowDecor = mock<WindowDecorationWrapper>()
    private val transaction = mock<SurfaceControl.Transaction>(defaultAnswer = RETURNS_SELF)
    private val taskSurface = mock<SurfaceControl>()

    private val transactionFactory = { transaction }
    private val startBounds = Rect(0, 0, 1000, 1000)

    @Before
    fun setUp() {
        val taskInfo = TestRunningTaskInfoBuilder().build()
        whenever(windowDecor.taskInfo).thenReturn(taskInfo)
        whenever(windowDecor.taskSurface).thenReturn(taskSurface)

        doNothing().whenever(transaction).apply()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun constructor_rectMaximizedWindowsEnabled_addsUpdateListenerCallingCommitTaskCornerRadius() {
        val animator = MoveToDesktopAnimator(context, startBounds, windowDecor, transactionFactory)
        animator.startAnimation()
        mAnimatorTestRule.advanceTimeBy(16)

        verify(windowDecor, atLeastOnce())
            .commitTaskCornerRadius(
                transaction,
                onlyCommitWhenChanged = false,
                cornerRadius = animator.cornerRadius,
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun constructor_rectMaximizedWindowsDisabled_addsUpdateListenerCallingSetCornerRadius() {
        val animator = MoveToDesktopAnimator(context, startBounds, windowDecor, transactionFactory)
        animator.startAnimation()
        mAnimatorTestRule.advanceTimeBy(16)

        verify(transaction, atLeastOnce()).setCornerRadius(taskSurface, animator.cornerRadius)
    }
}
