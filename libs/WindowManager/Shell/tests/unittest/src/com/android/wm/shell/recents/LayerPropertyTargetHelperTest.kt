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

package com.android.wm.shell.recents

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.StubTransaction
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.windowdecor.OnTaskCornerRadiusChangeListener
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTarget
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTargetById
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
class LayerPropertyTargetHelperTest : ShellTestCase() {

    private val mockOnTaskCornerRadiusChangeListener = mock<OnTaskCornerRadiusChangeListener>()
    private val mockHandoverById = mock<TaskLayerPropertyHandoverTargetById>()
    private val mockHandoverTarget = mock<TaskLayerPropertyHandoverTarget>()

    private lateinit var handoverTargetHelper: LayerPropertyTargetHelper

    @Before
    fun setUp() {
        handoverTargetHelper = LayerPropertyTargetHelper(mockOnTaskCornerRadiusChangeListener)
        doReturn(CORNER_RADIUS).whenever(mockHandoverTarget).targetCornerRadius
        doReturn(mockHandoverTarget).whenever(mockHandoverById).getTarget(TASK_ID)
        handoverTargetHelper.taskLayerPropertyHandoverTargetById = mockHandoverById
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testNotSetListener_setsTaskLayerPropertyHandoverTargetById() {
        verify(mockHandoverById, never())
            .addOnTaskCornerRadiusChangeListener(mockOnTaskCornerRadiusChangeListener)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testSetsListener_setsTaskLayerPropertyHandoverTargetById() {
        verify(mockHandoverById)
            .addOnTaskCornerRadiusChangeListener(mockOnTaskCornerRadiusChangeListener)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testGetsZeroCornerRadius_flagsOff() {
        assertThat(handoverTargetHelper.getCornerRadius(TASK_ID)).isEqualTo(0)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testGetsCornerRadius() {
        assertThat(handoverTargetHelper.getCornerRadius(TASK_ID)).isEqualTo(CORNER_RADIUS)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testGetsCornerRadius_noneExists() {
        assertThat(handoverTargetHelper.getCornerRadius(ALTERNATIVE_TASK_ID)).isEqualTo(0)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testNotSetCornerRadiusToFinishTransaction_flagsOff() {
        handoverTargetHelper.setCornerRadiusToFinishTransaction(TASK_ID, StubTransaction())
        verify(mockHandoverTarget, never()).setTaskCornerRadiusAndHandOver(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testSetsCornerRadiusToFinishTransaction() {
        val t = StubTransaction()
        handoverTargetHelper.setCornerRadiusToFinishTransaction(TASK_ID, t)
        verify(mockHandoverTarget).setTaskCornerRadiusAndHandOver(t)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RECT_MAXIMIZED_WINDOWS)
    fun testSetsCornerRadiusToFinishTransaction_noneExists() {
        handoverTargetHelper.setCornerRadiusToFinishTransaction(
            ALTERNATIVE_TASK_ID,
            StubTransaction(),
        )
        verify(mockHandoverTarget, never()).setTaskCornerRadiusAndHandOver(any())
    }

    companion object {
        val TASK_ID = 1
        val ALTERNATIVE_TASK_ID = 2
        val CORNER_RADIUS = 20f
    }
}
