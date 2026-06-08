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

package com.android.systemui.qs.tileimpl.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.flags.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.statusbar.policy.keyguardStateController
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.whenever

@SmallTest
@EnableFlags(Flags.FLAG_QS_GLOBAL_LOCK)
@RunWith(AndroidJUnit4::class)
class TileLockedInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    @DisableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun keyguardLocked_tileInBlockedList_disallowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("bt") // "bt" is in blockedList
            whenever(keyguardStateController.isUnlocked).thenReturn(false)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isTrue()
        }

    @EnableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun deviceLocked_tileInBlockedList_disallowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("bt") // "bt" is in blockedList
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isTrue()
        }

    @DisableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun keyguardLocked_tileNotInBlockedList_allowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("random") // "random" is not in blockedList
            whenever(keyguardStateController.isUnlocked).thenReturn(false)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isFalse()
        }

    @EnableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun deviceLocked_tileNotInBlockedList_allowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("random") // "random" is not in blockedList
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isFalse()
        }

    @DisableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun keyguardUnlocked_tileNotInAllowlist_allowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("random")
            whenever(keyguardStateController.isUnlocked).thenReturn(true)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isFalse()
        }

    @EnableFlags(com.android.systemui.Flags.FLAG_SCENE_CONTAINER)
    @Test
    fun deviceUnlocked_tileNotInAllowlist_allowed() =
        kosmos.runTest {
            // Arrange
            fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
            val tileSpec = TileSpec.create("random")
            fakeDeviceEntryRepository.deviceUnlockStatus.value =
                DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
            val underTest = tileLockedInteractor

            // Act
            val disallowed = underTest.isTileClickDisallowed(USER_ID, tileSpec)

            // Assert
            assertThat(disallowed).isFalse()
        }

    private companion object {
        const val USER_ID = 0
        const val SETTINGS_KEY = Settings.Secure.QS_TILES_DISALLOW_LOCKED
    }
}
