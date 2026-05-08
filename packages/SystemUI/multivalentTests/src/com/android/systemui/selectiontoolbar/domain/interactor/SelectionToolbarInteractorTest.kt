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

package com.android.systemui.selectiontoolbar.domain.interactor

import android.content.res.Configuration
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.selectiontoolbar.data.repository.selectionToolbarRepository
import com.android.systemui.selectiontoolbar.shared.model.ToolbarModel
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@RunWith(AndroidJUnit4::class)
@SmallTest
class SelectionToolbarInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val repository = kosmos.selectionToolbarRepository
    private val underTest = kosmos.selectionToolbarInteractor

    @Test
    fun getToolbarState_reflectsRepository() =
        kosmos.runTest {
            val toolbarState by collectLastValue(underTest.getToolbarState(TEST_UID))
            assertThat(toolbarState).isNull()

            val model = createToolbarModel()
            repository.setToolbarState(TEST_UID, model)
            assertThat(toolbarState).isEqualTo(model)
        }

    @Test
    fun onShow_updatesRepository() =
        kosmos.runTest {
            val model = createToolbarModel()
            underTest.onShow(TEST_UID, model)
            assertThat(repository.toolbarByUid.value[TEST_UID]).isEqualTo(model)
        }

    @Test
    fun onUpdate_updatesRepository() =
        kosmos.runTest {
            val model = createToolbarModel()
            underTest.onUpdate(TEST_UID, model)
            assertThat(repository.toolbarByUid.value[TEST_UID]).isEqualTo(model)
        }

    @Test
    fun onDismiss_removesFromRepository() =
        kosmos.runTest {
            val model = createToolbarModel()
            repository.setToolbarState(TEST_UID, model)
            underTest.onDismiss(TEST_UID)
            assertThat(repository.toolbarByUid.value[TEST_UID]).isNull()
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
