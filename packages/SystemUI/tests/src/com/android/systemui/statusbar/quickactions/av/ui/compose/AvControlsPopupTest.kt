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

import android.graphics.RectF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.statusbar.quickactions.av.domain.interactor.avControlsChipInteractor
import com.android.systemui.statusbar.quickactions.av.domain.interactor.fakeAvControlsChipInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.Sensor
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorAccess
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorActivityModel
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.avControlsPopupViewModelFactory
import com.android.systemui.statusbar.quickactions.data.repository.quickActionChipsRepository
import com.android.systemui.statusbar.quickactions.domain.interactor.quickActionsInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import com.android.systemui.testKosmosNew
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AvControlsPopupTest : SysuiTestCase() {

    @get:Rule val composeRule = createComposeRule()

    private val kosmos = testKosmosNew()
    private val testScope = kosmos.testScope
    private val avInteractor = kosmos.fakeAvControlsChipInteractor
    private val repository = kosmos.quickActionChipsRepository
    private val quickActionsInteractor = kosmos.quickActionsInteractor

    @Before
    fun setUp() {
        kosmos.avControlsChipInteractor = avInteractor
    }

    private fun showAvPopup() {
        val panel =
            QuickActionPanelModel(
                chipId = QuickActionChipId.AvControlsIndicator,
                anchorBounds = RectF(),
                panelContentViewModelFactory = kosmos.avControlsPopupViewModelFactory,
            )
        quickActionsInteractor.expand(panel)
    }

    @Test
    fun sensorActivityDrillIn_closesPanel_whenCloseAppClicked() =
        kosmos.runTest {
            avInteractor.model.value =
                AvControlsChipModel(
                    sensorActivityModel =
                        SensorActivityModel.Active(SensorActivityModel.Active.Sensors.CAMERA),
                    sensorAccessList = listOf(SensorAccess("com.pkg", "App Name", Sensor.CAMERA)),
                )
            showAvPopup()

            composeRule.setContent {
                Box(Modifier.size(500.dp, 800.dp)) {
                    val activePanel by repository.activePanel
                    if (activePanel != null) {
                        AvControlsChipPopup(
                            viewModel = kosmos.avControlsPopupViewModelFactory.create()
                        )
                    }
                }
            }

            // Navigate to drill-in
            composeRule.onNodeWithText("App Name", substring = true).performClick()

            // Click Close App
            composeRule
                .onNodeWithTag("SensorActivityDrillIn.CloseAppButton", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitForIdle()

            // Assert it disappeared
            composeRule.onNodeWithTag("SensorActivityDrillIn.CloseAppButton").assertDoesNotExist()
        }

    @Test
    fun sensorActivityDrillIn_closesPanel_whenSeeAllAccessClicked() =
        kosmos.runTest {
            avInteractor.model.value =
                AvControlsChipModel(
                    sensorActivityModel =
                        SensorActivityModel.Active(SensorActivityModel.Active.Sensors.CAMERA),
                    sensorAccessList = listOf(SensorAccess("com.pkg", "App Name", Sensor.CAMERA)),
                )
            showAvPopup()

            composeRule.setContent {
                Box(Modifier.size(500.dp, 800.dp)) {
                    val activePanel by repository.activePanel
                    if (activePanel != null) {
                        AvControlsChipPopup(
                            viewModel = kosmos.avControlsPopupViewModelFactory.create()
                        )
                    }
                }
            }

            // Navigate to drill-in first
            composeRule.onNodeWithText("App Name", substring = true).performClick()

            // Click See All Access
            composeRule
                .onNodeWithTag("SensorActivityDrillIn.SeeAllAccessButton", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitForIdle()

            // Assert it disappeared
            composeRule
                .onNodeWithTag("SensorActivityDrillIn.SeeAllAccessButton")
                .assertDoesNotExist()
        }

    @Test
    fun sensorActivityDrillIn_closesPanel_whenManageAccessClicked() =
        kosmos.runTest {
            avInteractor.model.value =
                AvControlsChipModel(
                    sensorActivityModel =
                        SensorActivityModel.Active(SensorActivityModel.Active.Sensors.CAMERA),
                    sensorAccessList = listOf(SensorAccess("com.pkg", "App Name", Sensor.CAMERA)),
                )
            showAvPopup()

            composeRule.setContent {
                Box(Modifier.size(500.dp, 800.dp)) {
                    val activePanel by repository.activePanel
                    if (activePanel != null) {
                        AvControlsChipPopup(
                            viewModel = kosmos.avControlsPopupViewModelFactory.create()
                        )
                    }
                }
            }

            // Navigate to drill-in
            composeRule.onNodeWithText("App Name", substring = true).performClick()

            // Click Manage access
            composeRule
                .onNodeWithTag("SensorActivityDrillIn.ManageAccessButton", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.OnClick)

            composeRule.waitForIdle()

            // Assert it disappeared
            composeRule
                .onNodeWithTag("SensorActivityDrillIn.ManageAccessButton")
                .assertDoesNotExist()
        }
}
