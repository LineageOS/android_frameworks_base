/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.av.domain.interactor

import android.content.packageManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN
import com.android.systemui.Flags.FLAG_PRIVACY_INDICATOR_OOBE_HIDE
import com.android.systemui.Flags.FLAG_SHARE_SCREEN_PRIVACY_INDICATOR
import com.android.systemui.kosmos.runTest
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.notifications.content.icon.appIconProvider
import com.android.systemui.shade.data.repository.fakePrivacyChipRepository
import com.android.systemui.statusbar.data.repository.fakeStatusBarModePerDisplayRepository
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.flow.first
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class AvControlsChipInteractorImplTest() : AvControlsChipInteractorTestBase() {

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN)
    fun isCorrectSubclass() = kosmos.runTest {
        assertThat(underTest::class.java).isEqualTo(AvControlsChipInteractorImpl::class.java)
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN)
    fun defaultModelIsInactive() = kosmos.runTest {
        assertThat(lastModel()).isEqualTo(inactiveModel())
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraActiveModel() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        assertThat(lastModel()).isEqualTo(cameraModel())
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun microphoneActiveModel() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(microphoneItem))
        assertThat(lastModel()).isEqualTo(microphoneModel())
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraAndMicrophoneActiveModel() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem, microphoneItem))
        assertThat(lastModel()).isEqualTo(cameraAndMicrophoneModel())
    }

    @Test
    @EnableFlags(
        FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN,
        FLAG_PRIVACY_INDICATOR_OOBE_HIDE,
        FLAG_SHARE_SCREEN_PRIVACY_INDICATOR,
    )
    fun screenSharingActiveModel() = kosmos.runTest {
        whenever(kosmos.packageManager.checkPermission(anyString(), anyString()))
            .thenReturn(PackageManager.PERMISSION_DENIED)
        val applicationInfo = ApplicationInfo().apply { nonLocalizedLabel = "some.package" }
        whenever(kosmos.packageManager.getApplicationInfoAsUser(anyString(), anyInt(), anyInt()))
            .thenReturn(applicationInfo)
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.EntireScreen("some.package")
        val expectedIcon =
            kosmos.appIconProvider.getOrFetchAppIcon(
                "some.package",
                UserHandle.of(0),
                "AvControlsChipInteractor_ScreenShare",
            )
        val expectedModel = screenSharingModel()
        assertThat(lastModel())
            .isEqualTo(
                expectedModel.copy(
                    screenShareInfo = expectedModel.screenShareInfo?.copy(icon = expectedIcon)
                )
            )
    }

    @Test
    @EnableFlags(
        FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN,
        FLAG_PRIVACY_INDICATOR_OOBE_HIDE,
        FLAG_SHARE_SCREEN_PRIVACY_INDICATOR,
    )
    fun cameraAndScreenSharingActiveModel() = kosmos.runTest {
        whenever(kosmos.packageManager.checkPermission(anyString(), anyString()))
            .thenReturn(PackageManager.PERMISSION_DENIED)
        val applicationInfo = ApplicationInfo().apply { nonLocalizedLabel = "some.package" }
        whenever(
                kosmos.packageManager.getApplicationInfoAsUser(
                    eq("some.package"),
                    anyInt(),
                    anyInt(),
                )
            )
            .thenReturn(applicationInfo)
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        kosmos.fakeMediaProjectionRepository.mediaProjectionState.value =
            MediaProjectionState.Projecting.EntireScreen("some.package")
        val expectedIcon =
            kosmos.appIconProvider.getOrFetchAppIcon(
                "some.package",
                UserHandle.of(0),
                "AvControlsChipInteractor_ScreenShare",
            )
        val expectedModel = cameraAndScreenSharingModel()
        assertThat(lastModel())
            .isEqualTo(
                expectedModel.copy(
                    screenShareInfo = expectedModel.screenShareInfo?.copy(icon = expectedIcon)
                )
            )
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraActive_noFullscreen_shouldSuppressDot() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        fakeStatusBarModePerDisplayRepository.isInFullscreenMode.value = false
        assertThat(underTest.isShowingAvChip.first()).isEqualTo(true)
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraActive_fullscreen_shouldNotSuppressDot() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        fakeStatusBarModePerDisplayRepository.isInFullscreenMode.value = true
        assertThat(underTest.isShowingAvChip.first()).isEqualTo(false)
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN, FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraActive_deviceNotProvisioned_modelIsInactive() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(false)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        assertThat(lastModel()).isEqualTo(inactiveModel())
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN)
    @DisableFlags(FLAG_PRIVACY_INDICATOR_OOBE_HIDE)
    fun cameraActive_deviceNotProvisioned_flagDisabled_modelIsActive() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(false)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem))
        assertThat(lastModel()).isEqualTo(cameraModel())
    }

    @Test
    @EnableFlags(FLAG_EXPANDED_PRIVACY_INDICATORS_ON_LARGE_SCREEN)
    fun cameraStopsWhileMicrophoneActive_updatesModelAndSensorList() = kosmos.runTest {
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
        fakePrivacyChipRepository.setPrivacyItems(listOf(cameraItem, microphoneItem))
        assertThat(lastModel()).isEqualTo(cameraAndMicrophoneModel())

        fakePrivacyChipRepository.setPrivacyItems(listOf(microphoneItem))
        assertThat(lastModel()).isEqualTo(microphoneModel())
    }
}
