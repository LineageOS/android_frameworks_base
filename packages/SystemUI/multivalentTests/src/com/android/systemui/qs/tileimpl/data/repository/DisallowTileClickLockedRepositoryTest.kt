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

package com.android.systemui.qs.tileimpl.data.repository

import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.flags.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tiles.BluetoothTile
import com.android.systemui.qs.tiles.InternetTileNewImpl
import com.android.systemui.statusbar.policy.PolicyModule
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@EnableFlags(Flags.FLAG_QS_GLOBAL_LOCK)
@RunWith(AndroidJUnit4::class)
class DisallowTileClickLockedRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    val underTest = kosmos.disallowTileClickLockedRepository

    @Test
    fun settingEnabledOtherUser_notDisallowed() = kosmos.runTest {
        // Arrange
        fakeSettings.putBoolForUser(SETTINGS_KEY, true, ANOTHER_USER_ID)
        val tileSpec = TileSpec.create(BluetoothTile.TILE_SPEC)

        // Act
        val disallowed = underTest.isTileClickDisallowedWhenDeviceIsLocked(USER_ID, tileSpec)

        // Assert
        assertThat(disallowed).isFalse()
    }

    @Test
    fun settingEnabled_tileNotInBlockedList_allowed() = kosmos.runTest {
        // Arrange
        fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
        val tileSpec = TileSpec.create(PolicyModule.FLASHLIGHT_TILE_SPEC) // not in blockedList

        // Act
        val disallowed = underTest.isTileClickDisallowedWhenDeviceIsLocked(USER_ID, tileSpec)

        // Assert
        assertThat(disallowed).isFalse()
    }

    @Test
    fun settingDisabled_tileInBlockedList_allowed() = kosmos.runTest {
        // Arrange
        fakeSettings.putBoolForUser(SETTINGS_KEY, false, USER_ID)
        val tileSpec = TileSpec.create(BluetoothTile.TILE_SPEC)

        // Act
        val disallowed = underTest.isTileClickDisallowedWhenDeviceIsLocked(USER_ID, tileSpec)

        // Assert
        assertThat(disallowed).isFalse()
    }

    @Test
    fun settingEnabled_tileInBlockedList_disallowed() = kosmos.runTest {
        // Arrange
        fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
        val tileSpec = TileSpec.create(BluetoothTile.TILE_SPEC)

        // Act
        val disallowed = underTest.isTileClickDisallowedWhenDeviceIsLocked(USER_ID, tileSpec)

        // Assert
        assertThat(disallowed).isTrue()
    }

    @Test
    fun settingEnabled_internetTile_disallowed() = kosmos.runTest {
        // Arrange
        fakeSettings.putBoolForUser(SETTINGS_KEY, true, USER_ID)
        val tileSpec = TileSpec.create(InternetTileNewImpl.TILE_SPEC)

        // Act
        val disallowed = underTest.isTileClickDisallowedWhenDeviceIsLocked(USER_ID, tileSpec)

        // Assert
        assertThat(disallowed).isTrue()
    }

    private companion object {
        const val USER_ID = 0
        const val ANOTHER_USER_ID = 1

        const val SETTINGS_KEY = Settings.Secure.QS_TILES_DISALLOW_LOCKED
    }
}
