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

import android.animation.PropertyValuesHolder
import android.testing.AndroidTestingRunner
import android.view.SurfaceControl
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.shared.animation.Interpolators
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

/**
 * Tests for [TaskSurfacePropertyAnimator].
 *
 * Build/Install/Run: atest WMShellUnitTests:TaskSurfacePropertyAnimatorTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class TaskSurfacePropertyAnimatorTest : ShellTestCase() {
    private val mockTransaction = mock<SurfaceControl.Transaction>()

    @Test
    fun testTargetValue_initializesCurrentValue() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        assertThat(animator.createPropertyValuesHolder()).isNull()
    }

    @Test
    fun testTargetValue_updatesTargetValue() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder = animator.createPropertyValuesHolder()
        assertThat(holder).isNotNull()
        assertThat(holder?.propertyValuesHolder).isNotNull()
        assertThat(holder?.propertyValuesHolder?.propertyName).isEqualTo(TEST_PROPERTY)

        val propertyValues = PropertyValuesHolder.PropertyValues()
        holder?.propertyValuesHolder?.getPropertyValues(propertyValues)
        assertThat(propertyValues.propertyName).isEqualTo(TEST_PROPERTY)
        assertThat(propertyValues.startValue).isEqualTo(10f)
        assertThat(propertyValues.endValue).isEqualTo(20f)
    }

    @Test
    fun testCallOnTargetValueChangeListener_updatesTargetValue() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        val mockListener1 = mock<OnTaskCornerRadiusChangeListener>()
        animator.addOnTargetValueChangeListener(mockListener1)

        animator.targetValue = 10f
        verify(mockListener1).onTaskCornerRadiusChanged(TEST_TASK_ID)

        val mockListener2 = mock<OnTaskCornerRadiusChangeListener>()
        animator.addOnTargetValueChangeListener(mockListener2)

        animator.targetValue = 20f
        verify(mockListener1, times(2)).onTaskCornerRadiusChanged(TEST_TASK_ID)
        verify(mockListener2).onTaskCornerRadiusChanged(TEST_TASK_ID)

        animator.targetValue = 20f
        verify(mockListener1, times(2)).onTaskCornerRadiusChanged(TEST_TASK_ID)
        verify(mockListener2).onTaskCornerRadiusChanged(TEST_TASK_ID)

        animator.removeTargetValueChangeListener(mockListener1)

        animator.targetValue = 30f
        verify(mockListener1, times(2)).onTaskCornerRadiusChanged(TEST_TASK_ID)
        verify(mockListener2, times(2)).onTaskCornerRadiusChanged(TEST_TASK_ID)
    }

    @Test
    fun testCommitToTransaction_callsUpdater() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.commitToTransaction(t = mockTransaction, onlyCommitWhenChanged = false)

        assertThat(updatedValue).isEqualTo(10f)
    }

    @Test
    fun testCommitToTransaction_skipAnimation_updatesCurrentValue() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        animator.commitToTransaction(
            t = mockTransaction,
            onlyCommitWhenChanged = true,
            skipAnimation = true,
        )

        assertThat(animator.createPropertyValuesHolder()).isNull()
    }

    @Test
    fun testCommitToTransaction_notOnlyCommitWhenChanged_updateWithNoChange() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.commitToTransaction(
            t = mockTransaction,
            onlyCommitWhenChanged = false,
            skipAnimation = true,
        )

        assertThat(updatedValue).isEqualTo(animator.targetValue)
    }

    @Test
    fun testCommitToTransaction_onlyCommitWhenChanged_noUpdateWithNoChange() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.commitToTransaction(
            t = mockTransaction,
            onlyCommitWhenChanged = true,
            skipAnimation = true,
        )

        assertThat(updatedValue).isNotEqualTo(animator.targetValue)
    }

    @Test
    fun testCreatePropertyValuesHolder_returnsNullIfNoChange() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        assertThat(animator.createPropertyValuesHolder()).isNull()
    }

    @Test
    fun testCreatePropertyValuesHolder_returnsHolderIfChanged() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder = animator.createPropertyValuesHolder()

        assertThat(holder).isNotNull()
    }

    @Test
    fun testCreatePropertyValuesHolder_callsUpdater() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder = animator.createPropertyValuesHolder()
        assertThat(holder?.propertyUpdater).isNotNull()
        holder?.propertyUpdater?.invoke(mockTransaction, TEST_PROPERTY, 15f)

        assertThat(updatedValue).isEqualTo(15f)
    }

    @Test
    fun testCreatePropertyValuesHolder_updatesCurrentValueAtEnd() {
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, _ ->
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder = animator.createPropertyValuesHolder()
        holder?.propertyUpdater?.invoke(mockTransaction, TEST_PROPERTY, 20f)

        assertThat(animator.createPropertyValuesHolder()).isNull()
    }

    @Test
    fun testCreatePropertyValuesHolder_ignoredIfObsolete() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder1 = animator.createPropertyValuesHolder()

        animator.targetValue = 30f
        val holder2 = animator.createPropertyValuesHolder()

        holder1?.propertyUpdater?.invoke(mockTransaction, TEST_PROPERTY, 15f)
        assertThat(updatedValue).isEqualTo(-1f)

        holder2?.propertyUpdater?.invoke(mockTransaction, TEST_PROPERTY, 25f)
        assertThat(updatedValue).isEqualTo(25f)
    }

    @Test
    fun testCreatePropertyValuesHolder_notIgnoredWithIdenticalTargetValueSet() {
        var updatedValue = -1f
        val animator =
            TaskSurfacePropertyAnimator.ofFloat(
                TEST_TASK_ID,
                TEST_PROPERTY,
                Interpolators.LINEAR,
            ) { _, v ->
                updatedValue = v
            }

        animator.targetValue = 10f
        animator.targetValue = 20f
        val holder1 = animator.createPropertyValuesHolder()

        animator.targetValue = 20f

        holder1?.propertyUpdater?.invoke(mockTransaction, TEST_PROPERTY, 15f)
        assertThat(updatedValue).isEqualTo(15f)
    }

    companion object {
        private const val TEST_TASK_ID = 9064
        private const val TEST_PROPERTY = "test_property"
    }
}
