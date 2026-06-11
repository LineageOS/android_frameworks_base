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

import android.content.pm.LauncherApps
import android.content.pm.launcherApps
import android.os.UserHandle
import android.os.UserManager
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository
import com.android.systemui.keyguard.data.repository.fakeAppLaunchQuickAffordanceRepository
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.keyguard.domain.interactor.appLaunchQuickAffordanceInteractor
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class AppLaunchSetupQuickAffordanceConfigTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private lateinit var interactor: AppLaunchQuickAffordanceInteractor
    private val appLaunchQuickAffordanceRepository = kosmos.fakeAppLaunchQuickAffordanceRepository
    private val userRepository = kosmos.fakeUserRepository

    private val launcherApps = kosmos.launcherApps
    private val userManager = kosmos.userManager

    private lateinit var underTest: AppLaunchSetupQuickAffordanceConfig

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        mContext.addMockSystemService(LauncherApps::class.java, launcherApps)
        mContext.addMockSystemService(UserManager::class.java, userManager)

        userRepository.setUserUnlocked(0, true)
        whenever(userManager.isUserUnlocked(any<UserHandle>())).thenReturn(true)
        kosmos.setDeviceEntered(true)

        interactor = kosmos.appLaunchQuickAffordanceInteractor

        underTest = AppLaunchSetupQuickAffordanceConfig(mContext, interactor)
    }

    @Test
    fun key_isSetupKey() {
        // When
        val result = underTest.key

        // Then
        assertThat(result).isEqualTo(BuiltInKeyguardQuickAffordanceKeys.APP_LAUNCH_SETUP)
    }

    @Test
    fun pickerIconResourceId_isAddIcon() {
        // When
        val result = underTest.pickerIconResourceId

        // Then
        assertThat(result).isEqualTo(R.drawable.ic_add)
    }

    @Test
    fun pickerName_returnsSetupString() {
        // When
        val result = underTest.pickerName()

        // Then
        assertThat(result)
            .isEqualTo(mContext.getString(R.string.app_launch_quick_affordance_setup_name))
    }

    @Test
    fun lockScreenState_isHidden() = runTest {
        // When
        val result by collectLastValue(underTest.lockScreenState)

        // Then
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.LockScreenState.Hidden)
    }

    @Test
    fun getPickerScreenState_whenNotFull_returnsDisabledWithRemainingCount() = kosmos.runTest {
        // Given
        whenever(launcherApps.isPackageEnabled(any(), any())).thenReturn(true)
        val info = AppLaunchShortcutInfo("app_launch_0", "com.example.app", null, null)
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value =
            mapOf("app_launch_0" to info)
        runCurrent()

        // When
        val result = underTest.getPickerScreenState()

        // Then
        val maxShortcuts = AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS
        val remaining = maxShortcuts - 1
        assertThat(result)
            .isInstanceOf(KeyguardQuickAffordanceConfig.PickerScreenState.Disabled::class.java)
        val disabledState = result as KeyguardQuickAffordanceConfig.PickerScreenState.Disabled
        assertThat(disabledState.enablementExplanation)
            .isEqualTo(
                mContext.getString(
                    R.string.app_launch_quick_affordance_setup_enablement_explanation,
                    maxShortcuts,
                    remaining,
                )
            )
    }

    @Test
    fun getPickerScreenState_whenFull_returnsDisabledWithLimitMessage() = kosmos.runTest {
        // Given
        whenever(launcherApps.isPackageEnabled(any(), any())).thenReturn(true)
        val fullMap = buildMap {
            for (i in 0 until AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS) {
                put(
                    "app_launch_$i",
                    AppLaunchShortcutInfo("app_launch_$i", "com.example.app", null, null),
                )
            }
        }
        appLaunchQuickAffordanceRepository.stagedAppLaunchShortcutInfos.value = fullMap
        runCurrent()

        // When
        val result = underTest.getPickerScreenState()

        // Then
        val maxShortcuts = AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS
        assertThat(result)
            .isInstanceOf(KeyguardQuickAffordanceConfig.PickerScreenState.Disabled::class.java)
        val disabledState = result as KeyguardQuickAffordanceConfig.PickerScreenState.Disabled
        assertThat(disabledState.enablementExplanation)
            .isEqualTo(
                mContext.getString(
                    R.string.app_launch_quick_affordance_setup_enablement_explanation_limit,
                    maxShortcuts,
                )
            )
    }

    @Test
    fun onTriggered_returnsHandled() {
        // When
        val result = underTest.onTriggered(expandable = null)

        // Then
        assertThat(result).isEqualTo(KeyguardQuickAffordanceConfig.OnTriggeredResult.Handled(true))
    }
}
