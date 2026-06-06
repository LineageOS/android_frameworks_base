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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.quickactions.av.domain.interactor.AvControlsChipInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.Sensor
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorAccess
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.PageType
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.SensorActivityViewModel
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class SensorActivityDrillInTest : SysuiTestCase() {
    @get:Rule val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        val mockInteractor = mock(AvControlsChipInteractor::class.java)
        val mockQuickActionsInteractor = mock(QuickActionsInteractor::class.java)

        val access =
            SensorAccess(
                packageName = "com.test.app",
                appName = "Test App",
                sensor = Sensor.CAMERA,
                icon = ColorDrawable(Color.RED),
            )
        val chipModel = AvControlsChipModel(sensorAccessList = listOf(access))
        val flow = MutableStateFlow(chipModel)
        whenever(mockInteractor.model).thenReturn(flow)

        val factory =
            object : SensorActivityViewModel.Factory {
                override fun create(setCurrentPage: (PageType) -> Unit): SensorActivityViewModel =
                    SensorActivityViewModel(
                        mockInteractor,
                        mockQuickActionsInteractor,
                        setCurrentPage,
                    )
            }

        composeTestRule.setContent {
            SensorActivityDrillIn(viewModelFactory = factory, setCurrentPage = {})
        }
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_DESKTOP_AV_CONTROLS_ICONS)
    fun iconIsDisplayed() {
        composeTestRule.onNodeWithTag("app_icon_image", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("app_icon_image", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_DESKTOP_AV_CONTROLS_ICONS)
    fun iconIsNotDisplayed() {
        composeTestRule.onNodeWithTag("app_icon_image", useUnmergedTree = true).assertDoesNotExist()
    }
}
