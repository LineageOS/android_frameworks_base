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

package com.android.systemui.keyguard.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.quickaffordance.AppLaunchShortcutInfo
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.settings.fakeUserFileManager
import com.android.systemui.settings.userFileManager
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppLaunchQuickAffordanceRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val Kosmos.underTest by Kosmos.Fixture {
        AppLaunchQuickAffordanceRepositoryImpl(
            userFileManager = userFileManager,
            backgroundDispatcher = testDispatcher,
        )
    }

    @Test
    fun storedAppLaunchShortcutInfos_initiallyEmpty() = kosmos.runTest {
        // When
        val result by collectLastValue(underTest.storedAppLaunchShortcutInfos(userId = 0))

        // Then
        assertThat(result).isEmpty()
    }

    @Test
    fun storedAppLaunchShortcutInfos_readsFromSharedPreferences() = kosmos.runTest {
        // Given
        val userId = 10
        val prefs =
            fakeUserFileManager.getSharedPreferences(
                AppLaunchQuickAffordanceRepository.APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME,
                0,
                userId,
            )
        prefs
            .edit()
            .putString("app_launch_0_package", "com.example.app")
            .putString("app_launch_0_class", "com.example.app.MainActivity")
            .putString("app_launch_0_shortcut", "shortcut_id_0")
            .commit()

        // When
        val result by collectLastValue(underTest.storedAppLaunchShortcutInfos(userId))

        // Then
        assertThat(result).hasSize(1)
        assertThat(result?.get("app_launch_0"))
            .isEqualTo(
                AppLaunchShortcutInfo(
                    key = "app_launch_0",
                    packageName = "com.example.app",
                    className = "com.example.app.MainActivity",
                    appShortcutId = "shortcut_id_0",
                )
            )
    }

    @Test
    fun storedAppLaunchShortcutInfos_distinctByUserId() = kosmos.runTest {
        // Given
        val prefs0 =
            fakeUserFileManager.getSharedPreferences(
                AppLaunchQuickAffordanceRepository.APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME,
                0,
                0,
            )
        prefs0.edit().putString("app_launch_0_package", "com.user0.app").commit()
        val prefs1 =
            fakeUserFileManager.getSharedPreferences(
                AppLaunchQuickAffordanceRepository.APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME,
                0,
                1,
            )
        prefs1.edit().putString("app_launch_0_package", "com.user1.app").commit()

        // When
        val result0 by collectLastValue(underTest.storedAppLaunchShortcutInfos(userId = 0))
        val result1 by collectLastValue(underTest.storedAppLaunchShortcutInfos(userId = 1))

        // Then
        assertThat(result0?.get("app_launch_0")?.packageName).isEqualTo("com.user0.app")
        assertThat(result1?.get("app_launch_0")?.packageName).isEqualTo("com.user1.app")
    }

    @Test
    fun getStoredAppLaunchShortcutInfos_readsFromSharedPreferences() = kosmos.runTest {
        // Given
        val userId = 10
        val prefs =
            fakeUserFileManager.getSharedPreferences(
                AppLaunchQuickAffordanceRepository.APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME,
                0,
                userId,
            )
        prefs
            .edit()
            .putString("app_launch_0_package", "com.example.app")
            .putString("app_launch_0_class", "com.example.app.MainActivity")
            .putString("app_launch_0_shortcut", "shortcut_id_0")
            .commit()

        // When
        val result = underTest.getStoredAppLaunchShortcutInfos(userId)

        // Then
        assertThat(result).hasSize(1)
        assertThat(result["app_launch_0"])
            .isEqualTo(
                AppLaunchShortcutInfo(
                    key = "app_launch_0",
                    packageName = "com.example.app",
                    className = "com.example.app.MainActivity",
                    appShortcutId = "shortcut_id_0",
                )
            )
    }

    @Test
    fun applyChanges_writesStagedShortcutsToSharedPreferences() = kosmos.runTest {
        // Given
        val userId = 10
        val map =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo(
                        "app_launch_0",
                        "com.example.app",
                        "com.example.app.MainActivity",
                        "shortcut_id_0",
                    )
            )
        underTest.stagedAppLaunchShortcutInfos.value = map

        // When
        underTest.applyChanges(userId)

        // Then
        val result = underTest.getStoredAppLaunchShortcutInfos(userId)
        assertThat(result).isEqualTo(map)
    }

    @Test
    fun getFirstAvailableKey_returnsFirstUnusedKey() = kosmos.runTest {
        // Given
        val userId = 10
        underTest.stagedAppLaunchShortcutInfos.value =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", "com.example.app0", null, null),
                "app_launch_1" to
                    AppLaunchShortcutInfo("app_launch_1", "com.example.app1", null, null),
            )

        // When
        val result = underTest.getFirstAvailableStagedKey(userId)

        // Then
        assertThat(result).isEqualTo("app_launch_2")
    }

    @Test
    fun getFirstAvailableKey_whenAllUsed_returnsNull() = kosmos.runTest {
        // Given
        val userId = 10
        val map = mutableMapOf<String, AppLaunchShortcutInfo>()
        for (i in 0 until AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS) {
            val key = "app_launch_$i"
            map[key] = AppLaunchShortcutInfo(key, "com.example.app$i", null, null)
        }
        underTest.stagedAppLaunchShortcutInfos.value = map

        // When
        val result = underTest.getFirstAvailableStagedKey(userId)

        // Then
        assertThat(result).isNull()
    }
}
