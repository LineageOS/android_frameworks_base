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

package com.android.systemui.selectiontoolbar.ui.viewmodel

import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import android.view.selectiontoolbar.ShowInfo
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
class SelectionToolbarViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val repository = kosmos.selectionToolbarRepository
    private val underTest = kosmos.selectionToolbarViewModelFactory.create(TEST_UID)

    @Test
    fun showInfo_mapsToolbarModelToShowInfo() =
        kosmos.runTest {
            val showInfo by collectLastValue(underTest.showInfo)
            assertThat(showInfo).isNull()

            val hostToken = mock<IBinder>()
            val config = Configuration()
            val model =
                ToolbarModel(
                    layoutRequired = true,
                    menuItems = emptyList(),
                    contentRect = TEST_RECT,
                    suggestedWidth = 100,
                    viewPortOnScreen = TEST_VIEWPORT,
                    hostInputToken = hostToken,
                    isLightTheme = true,
                    configuration = config,
                )

            repository.setToolbarState(TEST_UID, model)

            val expectedShowInfo =
                ShowInfo().apply {
                    layoutRequired = true
                    menuItems = emptyList()
                    contentRect = TEST_RECT
                    suggestedWidth = 100
                    viewPortOnScreen = TEST_VIEWPORT
                    hostInputToken = hostToken
                    isLightTheme = true
                    configuration = config
                }
            assertThat(showInfo).isEqualTo(expectedShowInfo)
        }

    @Test
    fun showInfo_ignoresOtherUids() =
        kosmos.runTest {
            val showInfo by collectLastValue(underTest.showInfo)
            assertThat(showInfo).isNull()

            val model =
                ToolbarModel(
                    layoutRequired = true,
                    menuItems = emptyList(),
                    contentRect = TEST_RECT_EMPTY,
                    suggestedWidth = 100,
                    viewPortOnScreen = TEST_RECT_EMPTY,
                    hostInputToken = mock(),
                    isLightTheme = true,
                    configuration = Configuration(),
                )

            repository.setToolbarState(TEST_UID_OTHER, model) // Different UID
            assertThat(showInfo).isNull()
        }

    companion object {
        private const val TEST_UID = 1
        private const val TEST_UID_OTHER = 2
        private val TEST_RECT = Rect(10, 20, 30, 40)
        private val TEST_VIEWPORT = Rect(0, 0, 500, 500)
        private val TEST_RECT_EMPTY = Rect()
    }
}
