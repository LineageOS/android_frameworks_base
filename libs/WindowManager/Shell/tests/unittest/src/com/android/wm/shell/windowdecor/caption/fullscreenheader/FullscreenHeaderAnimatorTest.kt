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

package com.android.wm.shell.windowdecor.caption.fullscreenheader

import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.View
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [FullscreenHeaderAnimator].
 *
 * Build/Install/Run: atest WMShellUnitTests:FullscreenHeaderAnimatorTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
class FullscreenHeaderAnimatorTest : ShellTestCase() {

    private lateinit var targetView: View
    private lateinit var animator: FullscreenHeaderAnimator

    @Before
    fun setUp() {
        targetView = mock()
        whenever(targetView.height).thenReturn(100)
        whenever(targetView.visibility).thenReturn(View.GONE)
        animator = FullscreenHeaderAnimator(targetView)
    }

    @Test
    fun animateVisibilityChange_toVisible_startsAnimationAndSetsVisible() {
        assertThat(animator.getAnimator()).isNull()

        animator.animateVisibilityChange(true)

        verify(targetView).visibility = View.VISIBLE
        assertThat(animator.getAnimator()).isNotNull()
        assertThat(animator.getAnimator()?.isRunning).isTrue()
    }

    @Test
    fun animateVisibilityChange_toInvisible_startsAnimation() {
        assertThat(animator.getAnimator()).isNull()
        whenever(targetView.visibility).thenReturn(View.VISIBLE)

        animator.animateVisibilityChange(false)

        assertThat(animator.getAnimator()).isNotNull()
        assertThat(animator.getAnimator()?.isRunning).isTrue()
    }

    @Test
    fun cancel_stopsAnimationAndClearsAnimator() {
        assertThat(animator.getAnimator()).isNull()
        animator.animateVisibilityChange(true)

        animator.cancel()

        assertThat(animator.getAnimator()).isNull()
    }

    @Test
    fun cancel_removesLayoutListener() {
        assertThat(animator.getAnimator()).isNull()
        whenever(targetView.height).thenReturn(0)

        var listener: View.OnLayoutChangeListener? = null
        doAnswer { invocation ->
                listener = invocation.arguments[0] as View.OnLayoutChangeListener
                null
            }
            .whenever(targetView)
            .addOnLayoutChangeListener(any())

        animator.animateVisibilityChange(true)

        verify(targetView).visibility = View.INVISIBLE
        assertThat(animator.getAnimator()).isNull()

        animator.cancel()

        verify(targetView).removeOnLayoutChangeListener(listener)
    }

    @Test
    fun animateVisibilityChange_heightNotKnown_waitsForLayout() {
        assertThat(animator.getAnimator()).isNull()
        whenever(targetView.height).thenReturn(0)

        var listener: View.OnLayoutChangeListener? = null
        doAnswer { invocation ->
                listener = invocation.arguments[0] as View.OnLayoutChangeListener
                null
            }
            .whenever(targetView)
            .addOnLayoutChangeListener(any())

        animator.animateVisibilityChange(true)

        verify(targetView).visibility = View.INVISIBLE
        assertThat(animator.getAnimator()).isNull()

        // Simulate layout pass
        whenever(targetView.height).thenReturn(100)
        listener?.onLayoutChange(targetView, 0, 0, 100, 100, 0, 0, 0, 0)

        assertThat(animator.getAnimator()).isNotNull()
        assertThat(animator.getAnimator()?.isRunning).isTrue()
    }

    @Test
    fun animateVisibilityChange_alreadyVisible_doesNothing() {
        whenever(targetView.visibility).thenReturn(View.VISIBLE)
        assertThat(animator.getAnimator()).isNull()

        animator.animateVisibilityChange(true)

        assertThat(animator.getAnimator()).isNull()
    }

    @Test
    fun animateVisibilityChange_alreadyInvisible_doesNothing() {
        whenever(targetView.visibility).thenReturn(View.GONE)
        assertThat(animator.getAnimator()).isNull()

        animator.animateVisibilityChange(false)

        assertThat(animator.getAnimator()).isNull()
    }

    @Test
    fun animationEnd_toInvisible_updatesVisibilityAndTranslation() {
        whenever(targetView.visibility).thenReturn(View.VISIBLE)
        animator.animateVisibilityChange(false)

        val runningAnimator = animator.getAnimator()
        assertThat(runningAnimator).isNotNull()

        clearInvocations(targetView)

        // Trigger end of animation
        runningAnimator?.end()

        verify(targetView).visibility = View.GONE
        verify(targetView, org.mockito.kotlin.times(2)).translationY = -100f
        assertThat(animator.getAnimator()).isNull()
    }
}
