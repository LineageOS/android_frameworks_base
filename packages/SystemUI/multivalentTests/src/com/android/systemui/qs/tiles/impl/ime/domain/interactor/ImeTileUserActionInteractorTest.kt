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

package com.android.systemui.qs.tiles.impl.ime.domain.interactor

import android.content.Intent
import android.hardware.display.DisplayManagerGlobal
import android.provider.Settings
import android.view.Display
import android.view.DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS
import android.view.DisplayInfo
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.inputmethod.data.repository.InputMethodRepository
import com.android.systemui.kosmos.testScope
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.qs.tiles.base.domain.actions.FakeQSTileIntentUserInputHandler
import com.android.systemui.qs.tiles.base.domain.actions.intentInputs
import com.android.systemui.qs.tiles.base.domain.model.QSTileInputTestKtx
import com.android.systemui.qs.tiles.impl.ime.domain.model.ImeTileModel
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class ImeTileUserActionInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val panelInteractor = mock<PanelInteractor>()
    private val inputMethodRepository = mock<InputMethodRepository>()
    private val qsTileIntentUserActionHandler = FakeQSTileIntentUserInputHandler()

    private lateinit var underTest: ImeTileUserActionInteractor

    @Before
    fun setUp() {
        underTest =
            ImeTileUserActionInteractor(
                context,
                inputMethodRepository,
                panelInteractor,
                qsTileIntentUserActionHandler,
            )
    }

    @Test
    fun handleClick_showsInputMethodPicker() =
        testScope.runTest {
            overrideResource(R.bool.config_openSettingsOnImeQuickSettingsTileActivation, false)

            val testDisplayId = 3
            context.setDisplay(
                Display(
                    DisplayManagerGlobal.getInstance(),
                    testDisplayId,
                    DisplayInfo(),
                    DEFAULT_DISPLAY_ADJUSTMENTS,
                )
            )

            underTest.handleInput(QSTileInputTestKtx.click(ImeTileModel))

            verify(inputMethodRepository)
                .showInputMethodPicker(
                    /* showAuxiliarySubtypes= */ true,
                    InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS,
                    testDisplayId,
                )
        }

    @Test
    fun handleClick_withActiveImeLanguageSettings_launchesActiveImeLanguageSettings() =
        testScope.runTest {
            overrideResource(R.bool.config_openSettingsOnImeQuickSettingsTileActivation, true)

            val intent = Intent("test_intent")
            inputMethodRepository.stub {
                onBlocking { getCurrentImeLanguageSettingsIntent(any()) } doReturn intent
            }

            underTest.handleInput(QSTileInputTestKtx.click(ImeTileModel))

            assertThat(qsTileIntentUserActionHandler.intentInputs).hasSize(1)
            assertThat(qsTileIntentUserActionHandler.intentInputs[0].intent.action)
                .isEqualTo(intent.action)
        }

    @Test
    fun handleClick_withoutActiveImeLanguageSettings_launchesOverallImeSettings() =
        testScope.runTest {
            overrideResource(R.bool.config_openSettingsOnImeQuickSettingsTileActivation, true)

            inputMethodRepository.stub {
                onBlocking { getCurrentImeLanguageSettingsIntent(any()) } doReturn null
            }

            underTest.handleInput(QSTileInputTestKtx.click(ImeTileModel))

            assertThat(qsTileIntentUserActionHandler.intentInputs).hasSize(1)
            assertThat(qsTileIntentUserActionHandler.intentInputs[0].intent.action)
                .isEqualTo(Settings.ACTION_INPUT_METHOD_SETTINGS)
        }

    @Test
    fun handleLongClick_launchesOverallImeSettingsIntent() =
        testScope.runTest {
            underTest.handleInput(QSTileInputTestKtx.longClick(ImeTileModel))

            assertThat(qsTileIntentUserActionHandler.intentInputs).hasSize(1)
            assertThat(qsTileIntentUserActionHandler.intentInputs[0].intent.action)
                .isEqualTo(Settings.ACTION_INPUT_METHOD_SETTINGS)
        }
}
