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

package com.android.systemui.inputmethod.data.repository

import android.provider.Settings
import android.view.Display
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.inputmethod.shared.model.ImeSwitcherMenuModel
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeGlobalSettings
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

/** Tests for [ImeSwitcherMenuRepository]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class ImeSwitcherMenuRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val fakeSettings = kosmos.fakeSettings
    private val fakeGlobalSettings = kosmos.fakeGlobalSettings

    private val inputMethodManager = mock<InputMethodManager>()
    private val underTest =
        ImeSwitcherMenuRepositoryImpl(
            secureSettings = fakeSettings,
            globalSettings = fakeGlobalSettings,
            inputMethodManager = inputMethodManager,
            mainExecutor = kosmos.testDispatcher.asExecutor(),
        )

    /**
     * Verifies that shouldShowSettingsButton returns true when device is provisioned and user is
     * set up.
     */
    @Test
    fun shouldShowSettingsButton_deviceProvisionedAndUserSetup_returnsTrue() =
        testScope.runTest {
            fakeGlobalSettings.putInt(Settings.Global.DEVICE_PROVISIONED, 1)
            fakeSettings.putIntForUser(Settings.Secure.USER_SETUP_COMPLETE, 1, USER_ID)

            assertThat(underTest.shouldShowSettingsButton(USER_ID)).isTrue()
        }

    /** Verifies that shouldShowSettingsButton returns false when the device is not provisioned. */
    @Test
    fun shouldShowSettingsButton_deviceNotProvisioned_returnsFalse() =
        testScope.runTest {
            fakeGlobalSettings.putInt(Settings.Global.DEVICE_PROVISIONED, 0)
            fakeSettings.putIntForUser(Settings.Secure.USER_SETUP_COMPLETE, 1, USER_ID)

            assertThat(underTest.shouldShowSettingsButton(USER_ID)).isFalse()
        }

    /** Verifies that shouldShowSettingsButton returns false when the user is not set up. */
    @Test
    fun shouldShowSettingsButton_userNotSetup_returnsFalse() =
        testScope.runTest {
            fakeGlobalSettings.putInt(Settings.Global.DEVICE_PROVISIONED, 1)
            fakeSettings.putIntForUser(Settings.Secure.USER_SETUP_COMPLETE, 0, USER_ID)

            assertThat(underTest.shouldShowSettingsButton(USER_ID)).isFalse()
        }

    /**
     * Verifies that statusBarChipImeSwitcherMenuDisplayId() Flow reflects notifyVisibilityChanged()
     * updates for StatusBar chip entry point.
     */
    @Test
    fun statusBarChipImeSwitcherMenuDisplayId_statusBarChipEntryPoint() =
        testScope.runTest {
            assertThat(listOf(DISPLAY_ID, DISPLAY_ID_2, Display.INVALID_DISPLAY))
                .containsNoDuplicates()
            val model =
                MODEL.copy(entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP)

            val result by collectLastValue(underTest.statusBarChipImeSwitcherMenuDisplayId(USER_ID))
            val result2 by
                collectLastValue(underTest.statusBarChipImeSwitcherMenuDisplayId(USER_ID_2))

            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)
            assertThat(result2).isEqualTo(Display.INVALID_DISPLAY)

            // Showing ImeSwitcherMenu of USER_ID on DISPLAY_ID
            underTest.updateModelInternal(USER_ID, model)
            underTest.notifyVisibilityChanged(visible = true, DISPLAY_ID, USER_ID)

            assertThat(result).isEqualTo(DISPLAY_ID)
            assertThat(result2).isEqualTo(Display.INVALID_DISPLAY)

            // Showing ImeSwitcherMenu of USER_ID_2 on DISPLAY_ID_2
            underTest.updateModelInternal(USER_ID_2, model)
            underTest.notifyVisibilityChanged(visible = true, DISPLAY_ID_2, USER_ID_2)

            assertThat(result).isEqualTo(DISPLAY_ID)
            assertThat(result2).isEqualTo(DISPLAY_ID_2)

            // Hiding ImeSwitcherMenu of USER_ID on DISPLAY_ID
            underTest.notifyVisibilityChanged(visible = false, DISPLAY_ID, USER_ID)
            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)
            assertThat(result2).isEqualTo(DISPLAY_ID_2)

            // Showing ImeSwitcherMenu of USER_ID on DISPLAY_ID_2
            underTest.updateModelInternal(USER_ID, model)
            underTest.notifyVisibilityChanged(visible = true, DISPLAY_ID_2, USER_ID)

            assertThat(result).isEqualTo(DISPLAY_ID_2)
            assertThat(result2).isEqualTo(DISPLAY_ID_2)

            // Hiding ImeSwitcherMenu of USER_ID_2 on DISPLAY_ID_2
            underTest.notifyVisibilityChanged(visible = false, DISPLAY_ID_2, USER_ID_2)
            assertThat(result).isEqualTo(DISPLAY_ID_2)
            assertThat(result2).isEqualTo(Display.INVALID_DISPLAY)

            // Hiding ImeSwitcherMenu of USER_ID on DISPLAY_ID_2
            underTest.notifyVisibilityChanged(visible = false, DISPLAY_ID_2, USER_ID)

            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)
            assertThat(result2).isEqualTo(Display.INVALID_DISPLAY)
        }

    /**
     * Verifies that statusBarChipImeSwitcherMenuDisplayId() Flow does not include
     * notifyVisibilityChanged() updates for default entry point.
     */
    @Test
    fun statusBarChipImeSwitcherMenuDisplayId_defaultEntryPoint() =
        testScope.runTest {
            assertThat(DISPLAY_ID).isNotEqualTo(Display.INVALID_DISPLAY)
            underTest.updateModelInternal(USER_ID, MODEL)

            val result by collectLastValue(underTest.statusBarChipImeSwitcherMenuDisplayId(USER_ID))
            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)

            underTest.notifyVisibilityChanged(visible = true, DISPLAY_ID, USER_ID)
            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)
        }

    /**
     * Verifies that statusBarChipImeSwitcherMenuDisplayId() Flow does not include
     * notifyVisibilityChanged() updates for QuickSettings entry point.
     */
    @Test
    fun statusBarChipImeSwitcherMenuDisplayId_quickSettingsEntryPoint() =
        testScope.runTest {
            assertThat(DISPLAY_ID).isNotEqualTo(Display.INVALID_DISPLAY)
            underTest.updateModelInternal(
                USER_ID,
                MODEL.copy(entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS),
            )

            val result by collectLastValue(underTest.statusBarChipImeSwitcherMenuDisplayId(USER_ID))
            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)

            underTest.notifyVisibilityChanged(visible = true, DISPLAY_ID, USER_ID)
            assertThat(result).isEqualTo(Display.INVALID_DISPLAY)
        }

    companion object {
        private const val USER_ID = 100
        private const val USER_ID_2 = 200
        private const val DISPLAY_ID = 1
        private const val DISPLAY_ID_2 = 2

        private val MODEL =
            ImeSwitcherMenuModel(
                items = emptyList(),
                selectedImeId = null,
                selectedSubtypeIndex = -1,
                selectedImeSettingsIntent = null,
                isScreenLocked = false,
                entryPoint = InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT,
                displayId = DISPLAY_ID,
            )
    }
}
