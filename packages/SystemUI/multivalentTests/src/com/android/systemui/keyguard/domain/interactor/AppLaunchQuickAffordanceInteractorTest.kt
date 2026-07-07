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

package com.android.systemui.keyguard.domain.interactor

import android.content.ComponentName
import android.content.packageManager
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.UserInfo
import android.content.pm.launcherApps
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.UserHandle
import android.os.UserManager
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.quickaffordance.AppLaunchShortcutInfo
import com.android.systemui.keyguard.data.repository.fakeAppLaunchQuickAffordanceRepository
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppLaunchQuickAffordanceInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val repository = kosmos.fakeAppLaunchQuickAffordanceRepository
    private val userRepository = kosmos.fakeUserRepository

    private val launcherApps: LauncherApps = kosmos.launcherApps
    private val mockPackageManager: PackageManager = kosmos.packageManager
    private val userManager: UserManager = kosmos.userManager

    private lateinit var underTest: AppLaunchQuickAffordanceInteractor

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        mContext.addMockSystemService(LauncherApps::class.java, launcherApps)
        mContext.addMockSystemService(UserManager::class.java, userManager)
        mContext.setMockPackageManager(mockPackageManager)

        underTest = kosmos.appLaunchQuickAffordanceInteractor

        userRepository.setUserUnlocked(0, true)
        whenever(userManager.isUserUnlocked(any<UserHandle>())).thenReturn(true)
    }

    @Test
    fun activeShortcuts_initiallyEmpty() = kosmos.runTest {
        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).isEmpty()
    }

    @Test
    fun activeShortcuts_whenDeviceNotEntered_usesCommittedShortcuts() = kosmos.runTest {
        // Given
        val packageName = "com.committed.app"
        mockPackageEnabled(packageName, true)

        val userId = userRepository.getSelectedUserInfo().id
        repository.setStoredAppLaunchShortcutInfos(
            userId,
            mapOf("app_launch_0" to AppLaunchShortcutInfo("app_launch_0", packageName, null, null)),
        )

        kosmos.setDeviceEntered(false)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).hasSize(1)
        assertThat(result?.get("app_launch_0")?.packageName).isEqualTo(packageName)
    }

    @Test
    fun activeShortcuts_whenDeviceEntered_usesStagedShortcuts() = kosmos.runTest {
        // Given
        val packageName = "com.staged.app"
        mockPackageEnabled(packageName, true)
        repository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to AppLaunchShortcutInfo("app_launch_0", packageName, null, null))
        kosmos.setDeviceEntered(true)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).hasSize(1)
        assertThat(result?.get("app_launch_0")?.packageName).isEqualTo(packageName)
    }

    @Test
    fun activeShortcuts_filtersInvalidClassShortcuts() = kosmos.runTest {
        // Given
        val packageName = "com.committed.app"
        val className = "com.committed.app.MainActivity"
        mockPackageEnabled(packageName, true)
        whenever(launcherApps.isActivityEnabled(any(), any())).thenReturn(false)
        repository.stagedAppLaunchShortcutInfos.value =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", packageName, className, null)
            )
        kosmos.setDeviceEntered(true)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).isEmpty()

        // Given
        whenever(launcherApps.isActivityEnabled(any(), any())).thenReturn(true)
        val currentStaged = repository.stagedAppLaunchShortcutInfos.value
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()
        runCurrent()
        repository.stagedAppLaunchShortcutInfos.value = currentStaged
        runCurrent()

        // Then
        Mockito.verify(launcherApps, Mockito.atLeastOnce())
            .isActivityEnabled(any<ComponentName>(), any<UserHandle>())
        assertThat(result).hasSize(1)
    }

    @Test
    fun activeShortcuts_filtersInvalidAppShortcutId() = kosmos.runTest {
        // Given
        val packageName = "com.committed.app"
        val shortcutId = "shortcut_id"
        mockPackageEnabled(packageName, true)
        whenever(launcherApps.getShortcuts(any(), any())).thenReturn(emptyList())
        repository.stagedAppLaunchShortcutInfos.value =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", packageName, null, shortcutId)
            )
        kosmos.setDeviceEntered(true)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).isEmpty()

        // Given
        val mockShortcut: ShortcutInfo = mock()
        whenever(launcherApps.getShortcuts(any(), any())).thenReturn(listOf(mockShortcut))
        val currentStaged = repository.stagedAppLaunchShortcutInfos.value
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()
        runCurrent()
        repository.stagedAppLaunchShortcutInfos.value = currentStaged
        runCurrent()

        // Then
        Mockito.verify(launcherApps, Mockito.atLeastOnce())
            .getShortcuts(any<LauncherApps.ShortcutQuery>(), any<UserHandle>())
        assertThat(result).hasSize(1)
    }

    @Test
    fun activeShortcuts_refreshesOnUserChange() = kosmos.runTest {
        // Given
        val user10 = UserInfo(10, "User 10", 0)
        userRepository.setUserInfos(listOf(user10))
        userRepository.setSelectedUserInfo(user10)
        userRepository.setUserUnlocked(10, true)
        val packageUser10 = "com.user10.app"
        mockPackageEnabled(packageUser10, true)
        repository.setStoredAppLaunchShortcutInfos(
            10,
            mapOf(
                "app_launch_0" to AppLaunchShortcutInfo("app_launch_0", packageUser10, null, null)
            ),
        )
        kosmos.setDeviceEntered(false)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result?.get("app_launch_0")?.packageName).isEqualTo(packageUser10)

        // Given
        val user11 = UserInfo(11, "User 11", 0)
        userRepository.setUserInfos(listOf(user10, user11))
        userRepository.setSelectedUserInfo(user11)
        userRepository.setUserUnlocked(11, true)
        val packageUser11 = "com.user11.app"
        mockPackageEnabled(packageUser11, true)
        repository.setStoredAppLaunchShortcutInfos(
            11,
            mapOf(
                "app_launch_0" to AppLaunchShortcutInfo("app_launch_0", packageUser11, null, null)
            ),
        )
        runCurrent()

        // Then
        assertThat(result?.get("app_launch_0")?.packageName).isEqualTo(packageUser11)
    }

    @Test
    fun activeShortcuts_whenUserNotUnlocked_returnsEmptyMap() = kosmos.runTest {
        // Given
        val packageName = "com.staged.app"
        mockPackageEnabled(packageName, true)
        repository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to AppLaunchShortcutInfo("app_launch_0", packageName, null, null))
        kosmos.setDeviceEntered(true)
        userRepository.setUserUnlocked(0, false)
        runCurrent()

        // When
        val result by collectLastValue(underTest.activeShortcuts)

        // Then
        assertThat(result).isEmpty()
    }

    @Test
    fun stageShortcutChange_addsToStagedShortcuts() {
        // Given
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        underTest.stageShortcutChange(
            "com.example.app",
            "com.example.app.MainActivity",
            "shortcut_id_0",
            "app_launch_0",
        )

        // Then
        assertThat(repository.stagedAppLaunchShortcutInfos.value["app_launch_0"])
            .isEqualTo(
                AppLaunchShortcutInfo(
                    "app_launch_0",
                    "com.example.app",
                    "com.example.app.MainActivity",
                    "shortcut_id_0",
                )
            )
    }

    @Test
    fun stageShortcutChange_withoutKey_usesFirstAvailableKey() {
        // Given
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        underTest.stageShortcutChange("com.example.app", null, null, null)

        // Then
        assertThat(repository.stagedAppLaunchShortcutInfos.value["app_launch_0"])
            .isEqualTo(AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null))
    }

    @Test
    fun stageShortcutDeletion_removesFromStagedShortcuts() {
        // Given
        repository.stagedAppLaunchShortcutInfos.value =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
            )

        // When
        underTest.stageShortcutDeletion("app_launch_0")

        // Then
        assertThat(repository.stagedAppLaunchShortcutInfos.value).isEmpty()
    }

    @Test
    fun getPackageNameForIconResourceId_looksInStagedAndCommitted() {
        // Given
        val stagedInfo = AppLaunchShortcutInfo("app_launch_0", "com.staged.app", null, null)
        val committedInfo = AppLaunchShortcutInfo("app_launch_1", "com.committed.app", null, null)
        repository.stagedAppLaunchShortcutInfos.value = mapOf("app_launch_0" to stagedInfo)

        repository.setStoredAppLaunchShortcutInfos(0, mapOf("app_launch_1" to committedInfo))

        val stagedAppInfo = android.content.pm.ApplicationInfo().apply { icon = 123 }
        val committedAppInfo = android.content.pm.ApplicationInfo().apply { icon = 456 }
        whenever(launcherApps.getApplicationInfo(eq(stagedInfo.packageName), any(), any()))
            .thenReturn(stagedAppInfo)
        whenever(launcherApps.getApplicationInfo(eq(committedInfo.packageName), any(), any()))
            .thenReturn(committedAppInfo)

        // When/Then
        assertThat(underTest.getPackageNameForIconResourceId(123)).isEqualTo(stagedInfo.packageName)
        assertThat(underTest.getPackageNameForIconResourceId(456))
            .isEqualTo(committedInfo.packageName)
        assertThat(underTest.getPackageNameForIconResourceId(789)).isNull()
    }

    @Test
    fun applyChanges_writesStagedToCommitted() {
        // Given
        val stagedInfo = AppLaunchShortcutInfo("app_launch_0", "com.staged.app", null, null)
        repository.stagedAppLaunchShortcutInfos.value = mapOf("app_launch_0" to stagedInfo)

        // When
        underTest.applyChanges()

        // Then
        val committed = repository.getStoredAppLaunchShortcutInfos(0)
        assertThat(committed["app_launch_0"]).isEqualTo(stagedInfo)
    }

    @Test
    fun hasStagedChanges_returnsTrueWhenDifferent() {
        // Given
        val stagedInfo = AppLaunchShortcutInfo("app_launch_0", "com.staged.app", null, null)
        repository.stagedAppLaunchShortcutInfos.value = mapOf("app_launch_0" to stagedInfo)

        // When
        val result = underTest.hasStagedChanges()

        // Then
        assertThat(result).isTrue()
    }

    @Test
    fun resetChanges_resetsStagedToCommitted() {
        // Given
        val committedInfo = AppLaunchShortcutInfo("app_launch_0", "com.committed.app", null, null)
        repository.setStoredAppLaunchShortcutInfos(0, mapOf("app_launch_0" to committedInfo))

        repository.stagedAppLaunchShortcutInfos.value =
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", "com.staged.app", null, null)
            )

        // When
        underTest.resetChanges()

        // Then
        assertThat(repository.stagedAppLaunchShortcutInfos.value["app_launch_0"])
            .isEqualTo(committedInfo)
    }

    @Test
    fun getAppLaunchShortcutInfo_whenStaged_returnsStaged() {
        // Given
        val stagedInfo = AppLaunchShortcutInfo("app_launch_0", "com.staged.app", null, null)
        repository.stagedAppLaunchShortcutInfos.value = mapOf("app_launch_0" to stagedInfo)

        val userId = userRepository.getSelectedUserInfo().id
        repository.setStoredAppLaunchShortcutInfos(
            userId,
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", "com.committed.app", null, null)
            ),
        )

        // When
        val result = underTest.getAppLaunchShortcutInfo("app_launch_0")

        // Then
        assertThat(result).isEqualTo(stagedInfo)
    }

    @Test
    fun getAppLaunchShortcutInfo_whenNotStagedButCommitted_returnsCommitted() {
        // Given
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()

        val userId = userRepository.getSelectedUserInfo().id
        repository.setStoredAppLaunchShortcutInfos(
            userId,
            mapOf(
                "app_launch_0" to
                    AppLaunchShortcutInfo("app_launch_0", "com.committed.app", null, null)
            ),
        )

        // When
        val result = underTest.getAppLaunchShortcutInfo("app_launch_0")

        // Then
        assertThat(result?.packageName).isEqualTo("com.committed.app")
    }

    @Test
    fun getAppLaunchShortcutInfo_whenNeitherStagedNorCommitted_returnsNull() {
        // Given
        repository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        val result = underTest.getAppLaunchShortcutInfo("app_launch_0")

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun getShortcutIcon_whenAppShortcutIdExists_returnsShortcutIcon() {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, "shortcut_id")
        val shortcutInfo: ShortcutInfo = mock()
        whenever(launcherApps.getShortcuts(any(), any())).thenReturn(listOf(shortcutInfo))
        val mockDrawable = ColorDrawable(Color.RED)
        whenever(launcherApps.getShortcutIconDrawable(eq(shortcutInfo), any()))
            .thenReturn(mockDrawable)

        // When
        val result = underTest.getShortcutIcon(info)

        // Then
        assertThat(result).isNotNull()
    }

    @Test
    fun getShortcutIcon_whenAppShortcutIdIsNullAndClassNameExists_returnsActivityIcon() {
        // Given
        val info =
            AppLaunchShortcutInfo(
                "app_launch_0",
                "com.example.app",
                "com.example.app.Activity",
                null,
            )
        val mockDrawable = ColorDrawable(Color.BLUE)
        whenever(mockPackageManager.getActivityIcon(any<ComponentName>())).thenReturn(mockDrawable)

        // When
        val result = underTest.getShortcutIcon(info)

        // Then
        assertThat(result).isNotNull()
    }

    @Test
    fun getShortcutIcon_whenAppShortcutIdAndClassNameAreNull_returnsApplicationIcon() {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        val mockDrawable = ColorDrawable(Color.GREEN)
        whenever(mockPackageManager.getApplicationIcon(eq("com.example.app")))
            .thenReturn(mockDrawable)

        // When
        val result = underTest.getShortcutIcon(info)

        // Then
        assertThat(result).isNotNull()
    }

    @Test
    fun getAffordanceIconBitmap_returnsIconBitmap() {
        // Given
        val packageName = "com.example.app"
        val iconResId = 12345
        val user = UserHandle.of(0)

        val mockPackageContext: android.content.Context = mock()
        val mockDrawable = ColorDrawable(Color.RED)
        whenever(mockPackageContext.getDrawable(eq(iconResId))).thenReturn(mockDrawable)

        mContext.prepareCreatePackageContextAsUser(packageName, user, mockPackageContext)

        // When
        val result = underTest.getAffordanceIconBitmap(packageName, iconResId, user)

        // Then
        assertThat(result).isNotNull()
    }

    private fun mockPackageEnabled(packageName: String, enabled: Boolean) {
        whenever(launcherApps.isPackageEnabled(any(), any())).thenReturn(enabled)
    }
}
