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

package com.android.systemui.keyguard.data.quickaffordance

import android.content.ComponentName
import android.content.Intent
import android.content.mockPackageManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.pm.launcherApps
import android.os.UserHandle
import android.os.UserManager
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.KeyguardQuickAffordanceRepository.Companion.ACTION_LAUNCH_QUICK_AFFORDANCE_APP_PICKER
import com.android.systemui.keyguard.data.repository.fakeAppLaunchQuickAffordanceRepository
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.keyguard.domain.interactor.appLaunchQuickAffordanceInteractor
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.res.R
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppLaunchQuickAffordanceConfigTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private lateinit var interactor: AppLaunchQuickAffordanceInteractor
    private val appLaunchQuickAffordanceRepository = kosmos.fakeAppLaunchQuickAffordanceRepository
    private val userRepository = kosmos.fakeUserRepository

    private val activityStarter = kosmos.activityStarter
    private val launcherApps = kosmos.launcherApps
    private val mockPackageManager = kosmos.mockPackageManager
    private val userManager = kosmos.userManager

    @Captor private lateinit var runnableCaptor: ArgumentCaptor<Runnable>

    private lateinit var underTest: AppLaunchQuickAffordanceConfig

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        mContext.addMockSystemService(LauncherApps::class.java, launcherApps)
        mContext.addMockSystemService(UserManager::class.java, userManager)
        mContext.setMockPackageManager(mockPackageManager)
        mContext.prepareCreateContextAsUser(UserHandle.of(0), mContext)

        userRepository.setUserUnlocked(0, true)
        whenever(userManager.isUserUnlocked(any<UserHandle>())).thenReturn(true)
        kosmos.setDeviceEntered(true)

        interactor = kosmos.appLaunchQuickAffordanceInteractor

        underTest =
            AppLaunchQuickAffordanceConfig(
                index = 0,
                context = mContext,
                appLaunchQuickAffordanceInteractor = interactor,
                activityStarter = activityStarter,
            )
    }

    @Test
    fun key_matchesPrefixAndIndex() {
        // When
        val result = underTest.key

        // Then
        assertThat(result).isEqualTo("app_launch_0")
    }

    @Test
    fun pickerIconResourceId_whenNotConfigured_isAddIcon() {
        // Given
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        val result = underTest.pickerIconResourceId

        // Then
        assertThat(result).isEqualTo(R.drawable.ic_add)
    }

    @Test
    fun pickerIconResourceId_whenConfigured_returnsInteractorIconId() {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to info)
        val appInfo = ApplicationInfo().apply { icon = 12345 }
        whenever(launcherApps.getApplicationInfo(eq("com.example.app"), any(), any()))
            .thenReturn(appInfo)

        // When
        val result = underTest.pickerIconResourceId

        // Then
        assertThat(result).isEqualTo(12345)
    }

    @Test
    fun pickerIconPackageName_whenNotConfigured_isNull() {
        // Given
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        val result = underTest.pickerIconPackageName()

        // Then
        assertThat(result).isNull()
    }

    @Test
    fun pickerIconPackageName_whenConfigured_returnsPackageName() {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to info)

        // When
        val result = underTest.pickerIconPackageName()

        // Then
        assertThat(result).isEqualTo("com.example.app")
    }

    @Test
    fun pickerName_whenNotConfigured_returnsDefaultName() {
        // Given
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        val result = underTest.pickerName()

        // Then
        assertThat(result)
            .isEqualTo(mContext.getString(R.string.app_launch_quick_affordance_default_name, 0))
    }

    @Test
    fun pickerName_whenConfigured_returnsShortcutLabel() {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to info)
        val appInfo = ApplicationInfo().apply { nonLocalizedLabel = "Example Label" }
        whenever(launcherApps.getApplicationInfo(eq("com.example.app"), any(), any()))
            .thenReturn(appInfo)
        whenever(mockPackageManager.getUserBadgedLabel(eq("Example Label"), any()))
            .thenReturn("Example Label")

        // When
        val result = underTest.pickerName()

        // Then
        assertThat(result).isEqualTo("Example Label")
    }

    @Test
    fun lockScreenState_whenNotConfigured_isHidden() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(0, emptyMap())
        runCurrent()

        // When
        val result by collectLastValue(underTest.lockScreenState)

        // Then
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.LockScreenState.Hidden)
    }

    @Test
    fun lockScreenState_whenConfiguredButIconDrawableIsNull_isHidden() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(
            0,
            mapOf("app_launch_0" to info),
        )
        whenever(launcherApps.isPackageEnabled(eq("com.example.app"), any())).thenReturn(true)
        runCurrent()

        // When
        val result by collectLastValue(underTest.lockScreenState)

        // Then
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.LockScreenState.Hidden)
    }

    @Test
    fun getPickerScreenState_whenNotConfigured_isUnavailableOnDevice() = kosmos.runTest {
        // Given
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value = emptyMap()

        // When
        val result = underTest.getPickerScreenState()

        // Then
        assertThat(result)
            .isEqualTo(KeyguardQuickAffordanceConfig.PickerScreenState.UnavailableOnDevice)
    }

    @Test
    fun getPickerScreenState_whenConfigured_isDefaultState() = kosmos.runTest {
        // Given
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to info)

        // When
        val result = underTest.getPickerScreenState()

        // Then
        assertThat(result)
            .isInstanceOf(KeyguardQuickAffordanceConfig.PickerScreenState.Default::class.java)
        val defaultState = result as KeyguardQuickAffordanceConfig.PickerScreenState.Default
        assertThat(defaultState.configureIntent).isNotNull()
        assertThat(defaultState.configureIntent?.action)
            .isEqualTo(ACTION_LAUNCH_QUICK_AFFORDANCE_APP_PICKER)
        assertThat(defaultState.configureIntent?.`package`).isEqualTo("com.android.systemui")
        assertThat(defaultState.configureIntent?.getStringExtra("extra_key"))
            .isEqualTo("app_launch_0")
    }

    @Test
    fun onTriggered_whenNotConfigured_returnsHandledFalse() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(0, emptyMap())

        // When
        val result = underTest.onTriggered(expandable = null)

        // Then
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(false))
    }

    @Test
    fun onTriggered_withShortcutIdAndCanShowWhenLocked_launchesShortcutDirectly() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, "shortcut_id")
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(
            0,
            mapOf("app_launch_0" to info),
        )
        whenever(launcherApps.isPackageEnabled(eq("com.example.app"), any())).thenReturn(true)
        whenever(launcherApps.getShortcuts(any(), any())).thenReturn(listOf(mock<ShortcutInfo>()))
        runCurrent()

        // When
        val result = underTest.onTriggered(expandable = null)

        // Then
        verify(activityStarter)
            .executeRunnableDismissingKeyguard(
                runnableCaptor.capture(),
                eq(null),
                eq(true),
                eq(false),
                eq(false),
            )
        runnableCaptor.value.run()
        verify(launcherApps)
            .startShortcut(
                eq("com.example.app"),
                eq("shortcut_id"),
                eq(null),
                eq(null),
                any<UserHandle>(),
            )
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true))
    }

    @Test
    fun onTriggered_withShortcutIdAndCannotShowWhenLocked_dismissesKeyguardAndLaunchesShortcut() =
        kosmos.runTest {
            // Given
            kosmos.setDeviceEntered(false)
            val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, "shortcut_id")
            appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(
                0,
                mapOf("app_launch_0" to info),
            )
            whenever(launcherApps.isPackageEnabled(eq("com.example.app"), any())).thenReturn(true)
            whenever(launcherApps.getShortcuts(any(), any()))
                .thenReturn(listOf(mock<ShortcutInfo>()))
            runCurrent()

            // When
            val result = underTest.onTriggered(expandable = null)

            // Then
            verify(activityStarter)
                .executeRunnableDismissingKeyguard(
                    runnableCaptor.capture(),
                    eq(null),
                    eq(true),
                    eq(false),
                    eq(false),
                )
            runnableCaptor.value.run()
            verify(launcherApps)
                .startShortcut(
                    eq("com.example.app"),
                    eq("shortcut_id"),
                    eq(null),
                    eq(null),
                    any<UserHandle>(),
                )
            assertThat(result)
                .isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true))
        }

    @Test
    fun onTriggered_withClassAndClassName_returnsStartActivity() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        val info =
            AppLaunchShortcutInfo(
                "app_launch_0",
                "com.example.app",
                "com.example.app.MainActivity",
                null,
            )
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(
            0,
            mapOf("app_launch_0" to info),
        )
        whenever(launcherApps.isPackageEnabled(eq("com.example.app"), any())).thenReturn(true)
        whenever(launcherApps.isActivityEnabled(any(), any())).thenReturn(true)
        val activityInfo = ActivityInfo().apply { flags = ActivityInfo.FLAG_SHOW_WHEN_LOCKED }
        whenever(mockPackageManager.getActivityInfo(any<ComponentName>(), any<Int>()))
            .thenReturn(activityInfo)
        runCurrent()

        // When
        val result = underTest.onTriggered(expandable = null)

        // Then
        val expectedIntent =
            Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName("com.example.app", "com.example.app.MainActivity")
            }
        assertThat(result.javaClass)
            .isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity::class.java)
        val startActivity = result as KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity
        assertThat(startActivity.intent.component).isEqualTo(expectedIntent.component)
        assertThat(startActivity.canShowWhileLocked).isTrue()
    }

    @Test
    fun onTriggered_withClassNoClassName_returnsStartActivityWithPackageIntent() = kosmos.runTest {
        // Given
        kosmos.setDeviceEntered(false)
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.setStoredAppLaunchShortcutInfos(
            0,
            mapOf("app_launch_0" to info),
        )
        whenever(launcherApps.isPackageEnabled(eq("com.example.app"), any())).thenReturn(true)
        val expectedIntent =
            Intent("custom_action").apply {
                component = ComponentName("com.example.app", "com.example.app.DefaultActivity")
            }
        whenever(mockPackageManager.getLaunchIntentForPackage("com.example.app"))
            .thenReturn(expectedIntent)
        val activityInfo = ActivityInfo().apply { flags = 0 }
        whenever(mockPackageManager.getActivityInfo(any<ComponentName>(), any<Int>()))
            .thenReturn(activityInfo)
        runCurrent()

        // When
        val result = underTest.onTriggered(expandable = null)

        // Then
        assertThat(result.javaClass)
            .isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity::class.java)
        val startActivity = result as KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity
        assertThat(startActivity.intent).isEqualTo(expectedIntent)
        assertThat(startActivity.canShowWhileLocked).isFalse()
    }
}
