/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.media.dialog.data.repository

import android.content.ComponentName
import android.media.AudioDeviceAttributes
import android.os.UserHandle
import android.os.UserManager
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.media.LocalMediaManager
import com.android.settingslib.media.MediaDevice
import com.android.settingslib.media.MissingPermissionsInfo
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.audio.audioManager
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MediaRouterRepositoryTest : SysuiTestCase() {

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope
    private val userManager = kosmos.userManager
    private val audioManager = kosmos.audioManager
    private val localMediaManager: LocalMediaManager = mock()

    private lateinit var repository: MediaRouterRepository

    private fun createRepository(userHandle: UserHandle = UserHandle.of(0)): MediaRouterRepository =
        MediaRouterRepository(
            userHandle = userHandle,
            localMediaManager = localMediaManager,
            audioManager = audioManager,
            userManager = userManager,
            backgroundDispatcher = testDispatcher,
            scope = testScope.backgroundScope,
        )

    @Test
    fun routerState_onSubscription_emitsInitialDefaultState() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)

            runCurrent()

            assertThat(state).isNotNull()
            assertThat(state?.deviceList).isEmpty()
            assertThat(state?.currentConnectedDevice).isNull()
            assertThat(state?.sessionName).isNull()
            assertThat(state?.sessionVolume).isEqualTo(0)
            assertThat(state?.sessionVolumeMax).isEqualTo(0)
            assertThat(state?.sessionReleaseType).isEqualTo(0)
            assertThat(state?.isVolumeControlEnabled).isFalse()
            assertThat(state?.preferRouteListingOrdering).isFalse()
            assertThat(state?.linkedItemComponentName).isNull()
            assertThat(state?.missingPermissionsInfo).isNull()
            assertThat(state?.requestFailedReason).isNull()
        }

    @Test
    fun routerState_onSubscription_emitsCurrentMediaDevices() =
        testScope.runTest {
            val device = setUpDevice(id = "initial_id")
            localMediaManager.stub { on { getMediaDevices() } doReturn listOf(device) }
            repository = createRepository()

            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()

            assertThat(state?.deviceList).hasSize(1)
            assertThat(state?.deviceList?.get(0)?.id).isEqualTo("initial_id")
        }

    @Test
    fun routerState_onDeviceListUpdate_updatesDeviceList() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()
            val device = setUpDevice(id = "id1", name = "device1")

            captureCallback().onDeviceListUpdate(listOf(device))
            runCurrent()

            assertThat(state?.deviceList).hasSize(1)
            assertThat(state?.deviceList?.get(0)?.id).isEqualTo("id1")
        }

    @Test
    fun routerState_onSelectedDeviceStateChanged_updatesConnectedDevice() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()
            val device = setUpDevice(id = "id1")

            captureCallback()
                .onSelectedDeviceStateChanged(
                    device,
                    LocalMediaManager.MediaDeviceState.STATE_CONNECTING,
                )
            runCurrent()

            assertThat(state?.currentConnectedDevice?.id).isEqualTo("id1")
        }

    @Test
    fun routerState_onDeviceAttributesChanged_updatesSessionInfo() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()
            localMediaManager.stub {
                on { getSessionName() } doReturn "session"
                on { getSessionVolume() } doReturn 50
                on { getSessionVolumeMax() } doReturn 100
            }

            captureCallback().onDeviceAttributesChanged()
            runCurrent()

            assertThat(state?.sessionName).isEqualTo("session")
            assertThat(state?.sessionVolume).isEqualTo(50)
            assertThat(state?.sessionVolumeMax).isEqualTo(100)
        }

    @Test
    fun routerState_onRequestFailed_updatesRequestFailedReason() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()

            captureCallback().onRequestFailed(/* reason= */ 1)
            runCurrent()

            assertThat(state?.requestFailedReason).isEqualTo(1)
        }

    @Test
    fun routerState_onMissingPermissionsUpdated_updatesMissingPermissionsInfo() =
        testScope.runTest {
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()
            val info = MissingPermissionsInfo(ComponentName("pkg", "cls"), emptySet())

            captureCallback().onMissingPermissionsUpdated(info)
            runCurrent()

            assertThat(state?.missingPermissionsInfo).isEqualTo(info)
        }

    @Test
    fun routerState_onDeviceAttributesChanged_updatesSessionCapabilities() =
        testScope.runTest {
            val componentName = ComponentName("pkg", "class")
            localMediaManager.stub {
                on { isMediaSessionAvailableForVolumeControl() } doReturn true
                on { isPreferenceRouteListingExist() } doReturn true
                on { getLinkedItemComponentName() } doReturn componentName
            }
            repository = createRepository()
            val state by collectLastValue(repository.routerStateFlow)
            runCurrent()

            captureCallback().onDeviceAttributesChanged()
            runCurrent()

            assertThat(state?.isVolumeControlEnabled).isTrue()
            assertThat(state?.preferRouteListingOrdering).isTrue()
            assertThat(state?.linkedItemComponentName).isEqualTo(componentName)
        }

    @Test
    fun connectDevice_callsLocalMediaManager() =
        testScope.runTest {
            repository = createRepository()
            val device = setUpDevice(id = "id1")
            localMediaManager.stub { on { getMediaDeviceById("id1") } doReturn device }

            repository.connectDevice("id1")
            runCurrent()

            verify(localMediaManager).connectDevice(eq(device), any())
        }

    @Test
    fun adjustSessionVolume_callsLocalMediaManager() =
        testScope.runTest {
            repository = createRepository()
            repository.adjustSessionVolume(volume = 70)

            runCurrent()

            verify(localMediaManager).adjustSessionVolume(70)
        }

    @Test
    fun adjustDeviceVolume_callsLocalMediaManager() =
        testScope.runTest {
            val device = setUpDevice(id = "id1")
            localMediaManager.stub { on { getMediaDeviceById("id1") } doReturn device }
            repository = createRepository()

            repository.adjustDeviceVolume("id1", 40)
            runCurrent()

            verify(localMediaManager).adjustDeviceVolume(eq(device), eq(40))
        }

    @Test
    fun addDeviceToSession_callsLocalMediaManager() =
        testScope.runTest {
            val device = setUpDevice(id = "id1")
            localMediaManager.stub { on { getMediaDeviceById("id1") } doReturn device }
            repository = createRepository()

            repository.addDeviceToSession("id1")
            runCurrent()

            verify(localMediaManager).addDeviceToPlayMedia(eq(device), any())
        }

    @Test
    fun removeDeviceFromSession_callsLocalMediaManager() =
        testScope.runTest {
            val device = setUpDevice(id = "id1")
            localMediaManager.stub { on { getMediaDeviceById("id1") } doReturn device }
            repository = createRepository()

            repository.removeDeviceFromSession("id1")
            runCurrent()

            verify(localMediaManager).removeDeviceFromPlayMedia(eq(device), any())
        }

    @Test
    fun releaseSession_callsLocalMediaManager() =
        testScope.runTest {
            repository = createRepository()
            repository.releaseSession()

            runCurrent()

            verify(localMediaManager).releaseSession()
        }

    @Test
    fun startScan_callsLocalMediaManager() =
        testScope.runTest {
            repository = createRepository()

            repository.startScan()
            runCurrent()

            verify(localMediaManager).startScan()
        }

    @Test
    fun stopScan_callsLocalMediaManager() =
        testScope.runTest {
            repository = createRepository()

            repository.stopScan()
            runCurrent()

            verify(localMediaManager).stopScan()
        }

    @Test
    fun isVolumeAdjustmentRestricted_restrictedUser_returnsTrue() =
        testScope.runTest {
            val targetUser = UserHandle.of(0)
            setUpVolumeRestriction(userHandle = targetUser, isRestricted = true)
            repository = createRepository(userHandle = targetUser)

            val isRestricted = repository.isVolumeAdjustmentRestricted()

            assertThat(isRestricted).isTrue()
        }

    @Test
    fun isVolumeAdjustmentRestricted_differentUserStubbed_returnsFalse() =
        testScope.runTest {
            setUpVolumeRestriction(userHandle = UserHandle.of(1), isRestricted = true)
            setUpVolumeRestriction(userHandle = UserHandle.of(0), isRestricted = false)
            repository = createRepository(userHandle = UserHandle.of(0))

            val isRestricted = repository.isVolumeAdjustmentRestricted()

            assertThat(isRestricted).isFalse()
        }

    private fun setUpVolumeRestriction(userHandle: UserHandle, isRestricted: Boolean) {
        userManager.stub {
            on {
                hasUserRestrictionForUser(eq(UserManager.DISALLOW_ADJUST_VOLUME), eq(userHandle))
            } doReturn isRestricted
        }
    }

    @Test
    fun cancelMuteAwaitConnection_devicePresent_callsAudioManager() =
        testScope.runTest {
            val mockDevice = mock<AudioDeviceAttributes>()
            audioManager.setMutingExpectedDevice(mockDevice)
            repository = createRepository()

            repository.cancelMuteAwaitConnection()
            runCurrent()

            assertThat(audioManager.wasCancelMuteAwaitConnectionCalled).isTrue()
            assertThat(audioManager.lastCancelledMuteAwaitDevice).isEqualTo(mockDevice)
        }

    @Test
    fun cancelMuteAwaitConnection_noDevice_noAction() =
        testScope.runTest {
            audioManager.setMutingExpectedDevice(null)
            repository = createRepository()

            repository.cancelMuteAwaitConnection()
            runCurrent()

            assertThat(audioManager.wasCancelMuteAwaitConnectionCalled).isFalse()
        }

    private fun setUpDevice(
        id: String = "id",
        name: String = "name",
        isSelected: Boolean = false,
    ): MediaDevice {
        val device = mock<MediaDevice>()
        device.stub {
            on { getId() } doReturn id
            on { getName() } doReturn name
            on { isSelected() } doReturn isSelected
            on { state } doReturn 0
            on { selectionBehavior } doReturn 1
            on { isMutingExpectedDevice } doReturn false
            on { isSelectable } doReturn true
            on { isDeselectable } doReturn true
            on { isTransferable } doReturn true
            on { isInputDevice } doReturn false
            on { hasOngoingSession() } doReturn false
            on { isHostForOngoingSession } doReturn false
            on { isSuggestedDevice } doReturn false
            on { rangeZone } doReturn 0
            on { deviceType } doReturn 0
            on { currentVolume } doReturn 0
            on { maxVolume } doReturn 100
        }
        return device
    }

    private fun captureCallback(): LocalMediaManager.DeviceCallback {
        val captor = ArgumentCaptor.forClass(LocalMediaManager.DeviceCallback::class.java)
        verify(localMediaManager).registerCallback(captor.capture())
        return captor.value
    }
}
