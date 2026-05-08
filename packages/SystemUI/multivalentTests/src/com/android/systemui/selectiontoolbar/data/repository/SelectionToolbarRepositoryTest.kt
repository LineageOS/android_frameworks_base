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

package com.android.systemui.selectiontoolbar.data.repository

import android.content.res.Configuration
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.selectiontoolbar.shared.model.ToolbarModel
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@RunWith(AndroidJUnit4::class)
@SmallTest
class SelectionToolbarRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val underTest = kosmos.selectionToolbarRepository

    @Test
    fun initial_toolbarByUid_isEmpty() =
        kosmos.runTest {
            val toolbarByUid by collectLastValue(underTest.toolbarByUid)
            assertThat(toolbarByUid).isEmpty()
        }

    @Test
    fun setToolbarState_addsModel() =
        kosmos.runTest {
            val toolbarByUid by collectLastValue(underTest.toolbarByUid)
            val model = createToolbarModel()
            underTest.setToolbarState(TEST_UID, model)
            assertThat(toolbarByUid).containsExactly(TEST_UID, model)
        }

    @Test
    fun removeToolbarState_removesModel() =
        kosmos.runTest {
            val toolbarByUid by collectLastValue(underTest.toolbarByUid)
            val model = createToolbarModel()
            underTest.setToolbarState(TEST_UID, model)
            underTest.removeToolbarState(TEST_UID)
            assertThat(toolbarByUid).isEmpty()
        }

    private fun createToolbarModel() =
        ToolbarModel(
            layoutRequired = false,
            menuItems = emptyList(),
            contentRect = TEST_RECT_EMPTY,
            suggestedWidth = 0,
            viewPortOnScreen = TEST_RECT_EMPTY,
            hostInputToken = mock(),
            isLightTheme = false,
            configuration = Configuration(),
        )

    companion object {
        private const val TEST_UID = 1
        private val TEST_RECT_EMPTY = Rect()
    }
}
