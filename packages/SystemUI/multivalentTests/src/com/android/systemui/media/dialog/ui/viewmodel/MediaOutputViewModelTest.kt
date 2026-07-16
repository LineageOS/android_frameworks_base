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

package com.android.systemui.media.dialog.ui.viewmodel

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.RoutingSessionInfo
import android.media.session.MediaSession
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.media.flags.Flags
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.dialog.MediaSwitchingType
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.media.dialog.data.model.MediaRouterState
import com.android.systemui.media.dialog.data.model.MediaSessionState
import com.android.systemui.media.dialog.data.model.NotificationIcons
import com.android.systemui.media.dialog.data.repository.InputDeviceRepository
import com.android.systemui.media.dialog.data.repository.MediaBluetoothRepository
import com.android.systemui.media.dialog.data.repository.MediaNavigationRepository
import com.android.systemui.media.dialog.data.repository.MediaNotificationRepository
import com.android.systemui.media.dialog.data.repository.MediaRouterRepository
import com.android.systemui.media.dialog.data.repository.MediaRouterRepositoryFactory
import com.android.systemui.media.dialog.data.repository.MediaSessionRepository
import com.android.systemui.media.dialog.data.repository.UserRestrictionsRepository
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
import com.android.systemui.media.dialog.ui.model.SelectionAndGroupMemberState
import com.android.systemui.plugins.activityStarter
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.util.time.fakeSystemClock
import com.android.systemui.volume.data.repository.audioSharingRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputViewModelTest : SysuiTestCase() {

    private val packageName = "com.test.pkg"
    private val userHandle = UserHandle.of(0)
    private val token = MediaSession.Token(0, mock {})
    private val analyticsInstanceId = mock<InstanceId>()

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val testDispatcher = kosmos.testDispatcher

    private val mediaSessionRepository = mock<MediaSessionRepository>()
    private val mediaNotificationRepository = mock<MediaNotificationRepository>()
    private val inputDeviceRepository = mock<InputDeviceRepository>()
    private val inputDeviceRepositoryFactory =
        mock<InputDeviceRepository.Factory> {
            on { create(anyOrNull(), anyOrNull(), anyOrNull()) } doReturn inputDeviceRepository
        }
    private val mediaRouterRepository = mock<MediaRouterRepository>()
    private val mediaRouterRepositoryFactory =
        mock<MediaRouterRepositoryFactory> {
            on { create(anyOrNull(), anyOrNull(), any()) } doReturn mediaRouterRepository
        }
    private val userRestrictionsRepository = mock<UserRestrictionsRepository>()
    private val systemClock = kosmos.fakeSystemClock

    private val mediaNavigationRepository = mock<MediaNavigationRepository>()
    private val mediaBluetoothRepository = mock<MediaBluetoothRepository>()
    private val isBroadcastAssistantDeviceConnectedFlow = MutableStateFlow(false)

    private val repositoryFlow =
        MutableStateFlow(MediaSessionState(metadata = null, isStopped = false))
    private val iconsFlow = MutableStateFlow(NotificationIcons(null, null))
    private val inputDeviceFlow = MutableStateFlow<List<MediaDeviceModel>>(emptyList())
    private val testRouterStateFlow =
        MutableStateFlow(
            MediaRouterState(
                deviceList = emptyList(),
                currentConnectedDevice = null,
                sessionName = null,
                sessionVolume = 0,
                sessionVolumeMax = 100,
                sessionReleaseType = RoutingSessionInfo.RELEASE_UNSUPPORTED,
                isVolumeControlEnabled = false,
                preferRouteListingOrdering = false,
                linkedItemComponentName = null,
                missingPermissionsInfo = null,
            )
        )
    private val isVolumeAdjustmentRestrictedFlow = MutableStateFlow(false)

    private lateinit var mediaOutputViewModel: MediaOutputViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mediaSessionRepository.stub {
            on { getMediaSessionState(packageName, token, userHandle) } doReturn repositoryFlow
        }
        mediaNotificationRepository.stub {
            on { getNotificationIconsFlow(packageName, userHandle) } doReturn iconsFlow
        }
        inputDeviceRepository.stub { on { inputDeviceFlow } doReturn inputDeviceFlow }

        mediaRouterRepository.stub { on { routerStateFlow } doReturn testRouterStateFlow }
        userRestrictionsRepository.stub {
            on { isVolumeAdjustmentRestricted() } doReturn isVolumeAdjustmentRestrictedFlow
        }
        mediaBluetoothRepository.stub {
            on { isBroadcastAssistantDeviceConnected } doReturn
                isBroadcastAssistantDeviceConnectedFlow
        }
        runBlocking {
            whenever(mediaNavigationRepository.getBluetoothSettingsIntent())
                .thenReturn(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
        mediaNavigationRepository.stub {
            on { getAudioSharingIntent() } doReturn
                Intent("com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS")
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        requestedMediaSwitchingType: MediaSwitchingType? = null,
        useSystemColors: Boolean = false,
    ): Job {
        mediaOutputViewModel =
            MediaOutputViewModel(
                context = context,
                packageName = packageName,
                token = token,
                userHandle = userHandle,
                requestedMediaSwitchingType = requestedMediaSwitchingType,
                useSystemColors = useSystemColors,
                mediaSessionRepository = mediaSessionRepository,
                mediaNotificationRepository = mediaNotificationRepository,
                mediaRouterRepositoryFactory = mediaRouterRepositoryFactory,
                inputDeviceRepositoryFactory = inputDeviceRepositoryFactory,
                userRestrictionsRepository = userRestrictionsRepository,
                audioSharingRepository = kosmos.audioSharingRepository,
                activityStarter = kosmos.activityStarter,
                mediaNavigationRepository = mediaNavigationRepository,
                mediaBluetoothRepository = mediaBluetoothRepository,
                clock = systemClock,
                backgroundDispatcher = testDispatcher,
                analyticsInstanceId = analyticsInstanceId,
            )
        val job = mediaOutputViewModel.activateIn(testScope)
        testScope.runCurrent()
        return job
    }

    @Test
    fun uiStateFlow_initialState_isCorrect() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        assertThat(uiState?.metadata).isNull()
        assertThat(uiState?.mediaItemList).isEmpty()
        val buttons = uiState?.quickAccessShelfButtonList
        assertThat(buttons).hasSize(1)
        assertThat(buttons?.get(0)?.action).isEqualTo(QuickAccessAction.CONNECT_DEVICE)
        assertThat(buttons?.get(0)?.titleRes)
            .isEqualTo(R.string.media_output_dialog_button_connect_device)
        assertThat(buttons?.get(0)?.isActivated).isFalse()
    }

    @Test
    fun uiStateFlow_activeSessionEmitted_mapsMetadataCorrectly() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()
        val metadata =
            MediaMetadata(title = "Test Title", subtitle = "Test Artist", albumArt = null)

        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        assertThat(uiState?.metadata?.title).isEqualTo("Test Title")
        assertThat(uiState?.metadata?.subtitle).isEqualTo("Test Artist")
        assertThat(uiState?.metadata?.isStopped).isFalse()
    }

    @Test
    fun createUiMetadata_notificationIconsEmitted_mapsIconsCorrectly() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val metadata = MediaMetadata(title = "Title", subtitle = "Artist", albumArt = null)
        val mockSmallIcon = mock<Icon>()
        val mockLargeIcon = mock<Icon>()
        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        iconsFlow.tryEmit(NotificationIcons(mockSmallIcon, mockLargeIcon))
        runCurrent()

        assertThat(uiState?.metadata?.appIcon).isEqualTo(mockSmallIcon)
        assertThat(uiState?.metadata?.albumArt).isEqualTo(mockLargeIcon)
        assertThat(uiState?.seedColors).isEmpty()
    }

    @Test
    fun uiStateFlow_withBitmapIcon_returnsDynamicColorScheme() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val bitmap = Bitmap.createBitmap(/* width= */ 10, /* height= */ 10, Bitmap.Config.ARGB_8888)
        val metadata = MediaMetadata(title = "Title", subtitle = "Artist", albumArt = bitmap)

        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        assertThat(uiState?.seedColors).isNotEmpty()
    }

    @Test
    fun uiStateFlow_useSystemColorsTrue_usesSystemColors() = testScope.runTest {
        createViewModel(useSystemColors = true)
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val bitmap = Bitmap.createBitmap(/* width= */ 10, /* height= */ 10, Bitmap.Config.ARGB_8888)
        val metadata = MediaMetadata(title = "Title", subtitle = "Artist", albumArt = bitmap)

        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        assertThat(uiState?.seedColors).isEmpty()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun createMediaItemList_inputDeviceFlowEmitted_mapsCorrectly() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_enableInputRouting, true)
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()
            val mockIcon = mock<Drawable>()
            val deviceModel =
                MediaDeviceModel(
                    id = "device_1",
                    name = "Test Speaker",
                    icon = mockIcon,
                    isSelectable = true,
                    isSelected = false,
                    state = MediaDeviceState.STATE_CONNECTED,
                )

            inputDeviceFlow.tryEmit(listOf(deviceModel))
            runCurrent()

            assertThat(uiState?.mediaItemList).isNotEmpty()
            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem).isNotNull()
            assertThat(mappedItem?.title).isEqualTo("Test Speaker")
            assertThat(mappedItem?.icon).isEqualTo(mockIcon)
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.UNSELECTED_ADDABLE)
            assertThat(mappedItem?.isConnected).isTrue()
        }

    @Test
    fun toggleGroupList_flipsGroupCollapsedState() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            val device1 = MediaDeviceModel(id = "1", name = "D1", isSelected = true)
            val device2 = MediaDeviceModel(id = "2", name = "D2", isSelected = true)
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(device1, device2),
                    isVolumeControlEnabled = true,
                )
            )
            runCurrent()

            val initialList = uiState?.mediaItemList

            mediaOutputViewModel.toggleGroupList()
            runCurrent()

            val toggledList = uiState?.mediaItemList
            assertThat(toggledList).isNotEqualTo(initialList)

            mediaOutputViewModel.toggleGroupList()
            runCurrent()

            assertThat(uiState?.mediaItemList).isEqualTo(initialList)
        }

    @Test
    fun createMediaItemList_singleSelectedDevice_mapsToSelectedNone() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val device = MediaDeviceModel(id = "device_1", name = "D1", isSelected = true)

            testRouterStateFlow.tryEmit(testRouterStateFlow.value.copy(deviceList = listOf(device)))
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.SELECTED_NONE)
        }

    @Test
    fun createMediaItemList_groupSelectedDeviceAndDeselectable_mapsToSelectedRemovable() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val selectedRemovable =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = true,
                    isDeselectable = true,
                )
            val selectedOther = MediaDeviceModel(id = "device_2", name = "D2", isSelected = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(selectedRemovable, selectedOther)
                )
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.SELECTED_REMOVABLE)
        }

    @Test
    fun createMediaItemList_groupSelectedDeviceNotDeselectable_mapsToSelectedFixed() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val selectedFixed =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = true,
                    isDeselectable = false,
                )
            val selectedOther = MediaDeviceModel(id = "device_2", name = "D2", isSelected = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(selectedFixed, selectedOther))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.SELECTED_FIXED)
        }

    @Test
    fun createMediaItemList_unselectedDeviceNotSelectable_mapsToUnselected() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val unselected =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = false,
                    isSelectable = false,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(unselected))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.UNSELECTED_FIXED)
        }

    @Test
    fun createMediaItemList_unselectedDeviceSelectable_mapsToUnselectedAddable() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val unselectedAddable =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = false,
                    isSelectable = true,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(unselectedAddable))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.UNSELECTED_ADDABLE)
        }

    @Test
    fun createMediaItemList_switchingTypeOutput_containsOnlyOutputDevices() =
        testScope.runTest {
            createViewModel(requestedMediaSwitchingType = MediaSwitchingType.OUTPUT)
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            val outputDevice = MediaDeviceModel(id = "out_1", name = "Out", isSelected = false)
            val inputDevice =
                MediaDeviceModel(id = "in_1", name = "In", isSelected = false, isInputDevice = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(outputDevice))
            )
            inputDeviceFlow.tryEmit(listOf(inputDevice))
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            assertThat(items?.map { it.id }).containsExactly("out_1")
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun createMediaItemList_switchingTypeInput_containsOnlyInputDevices() =
        testScope.runTest {
            createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            val outputDevice = MediaDeviceModel(id = "out_1", name = "Out", isSelected = false)
            val inputDevice =
                MediaDeviceModel(id = "in_1", name = "In", isSelected = false, isInputDevice = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(outputDevice))
            )
            inputDeviceFlow.tryEmit(listOf(inputDevice))
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            assertThat(items?.map { it.id }).containsExactly("in_1")
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun selectDeviceById_callsInputDeviceRepositorySelectDeviceById() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_enableInputRouting, true)
            createViewModel()
            val testDeviceId = "bt_device_456"
            val deviceModel =
                MediaDeviceModel(id = testDeviceId, name = "Test Input Device", isSelected = false)
            inputDeviceFlow.tryEmit(listOf(deviceModel))
            runCurrent()

            mediaOutputViewModel.selectDeviceById(testDeviceId)
            runCurrent()

            verify(inputDeviceRepository).selectDeviceById(eq(testDeviceId))
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun connectDevice_inputDevice_callsInputDeviceRepositorySelectDeviceById() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_enableInputRouting, true)
            createViewModel()
            val testDeviceId = "bt_device_456"
            val deviceModel =
                MediaDeviceModel(
                    id = testDeviceId,
                    name = "Test Input Device",
                    isInputDevice = true,
                    isSelected = false,
                )
            inputDeviceFlow.tryEmit(listOf(deviceModel))
            runCurrent()

            val deviceItem =
                MediaItem.DeviceMediaItem(
                    id = deviceModel.id,
                    title = deviceModel.name,
                    isInputDevice = true,
                )
            mediaOutputViewModel.connectDevice(deviceItem)
            runCurrent()

            verify(inputDeviceRepository).selectDeviceById(eq(testDeviceId))
        }

    @Test
    fun start_callsMediaRouterRepositoryStartScan() =
        testScope.runTest {
            createViewModel()
            verify(mediaRouterRepository).startScan()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun start_inputType_doesNotCallMediaRouterRepositoryStartScan() =
        testScope.runTest {
            createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)
            verify(mediaRouterRepository, never()).startScan()
        }

    @Test
    fun stop_callsMediaRouterRepositoryStopScan() =
        testScope.runTest {
            val job = createViewModel()
            job.cancel()
            runCurrent()
            verify(mediaRouterRepository).stopScan()
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun stop_inputType_doesNotCallMediaRouterRepositoryStopScan() =
        testScope.runTest {
            val job = createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)
            job.cancel()
            runCurrent()
            verify(mediaRouterRepository, never()).stopScan()
        }

    @Test
    fun releaseSession_callsMediaRouterRepositoryReleaseSession() =
        testScope.runTest {
            createViewModel()
            mediaOutputViewModel.releaseSession()
            runCurrent()
            verify(mediaRouterRepository).releaseSession()
        }

    @Test
    fun connectDevice_mutingExpectedDevice_callsCancelMuteAwaitConnection() =
        testScope.runTest {
            createViewModel()
            val deviceModel =
                MediaDeviceModel(
                    id = "muting_expected_id",
                    name = "Test Output Device",
                    isMutingExpectedDevice = true,
                    isSelected = false,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            runCurrent()

            val deviceItem =
                MediaItem.DeviceMediaItem(
                    id = deviceModel.id,
                    title = deviceModel.name,
                    isMutingExpectedDevice = true,
                )
            mediaOutputViewModel.connectDevice(deviceItem)
            runCurrent()

            verify(mediaRouterRepository).cancelMuteAwaitConnection()
        }

    @Test
    fun connectDevice_outputDevice_callsMediaRouterRepositoryConnectDevice() =
        testScope.runTest {
            createViewModel()
            val deviceModel =
                MediaDeviceModel(
                    id = "test_id",
                    name = "Test Output Device",
                    isMutingExpectedDevice = false,
                    isSelected = false,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            runCurrent()

            val deviceItem =
                MediaItem.DeviceMediaItem(
                    id = deviceModel.id,
                    title = deviceModel.name,
                    isMutingExpectedDevice = false,
                )
            mediaOutputViewModel.connectDevice(deviceItem)
            runCurrent()

            verify(mediaRouterRepository).connectDevice(eq("test_id"))
        }

    @Test
    fun adjustDeviceVolume_callsMediaRouterRepositoryAdjustDeviceVolume() =
        testScope.runTest {
            createViewModel()
            mediaOutputViewModel.adjustDeviceVolume("test_id", /* volume= */ 50)
            runCurrent()
            verify(mediaRouterRepository).adjustDeviceVolume(eq("test_id"), eq(50))
        }

    @Test
    fun adjustSessionVolume_callsMediaRouterRepositoryAdjustSessionVolume() =
        testScope.runTest {
            createViewModel()
            mediaOutputViewModel.adjustSessionVolume(/* volume= */ 30)
            runCurrent()
            verify(mediaRouterRepository).adjustSessionVolume(eq(30))
        }

    @Test
    fun addDeviceToSession_callsMediaRouterRepositoryAddDeviceToSession() =
        testScope.runTest {
            createViewModel()
            mediaOutputViewModel.addDeviceToSession("test_id")
            runCurrent()
            verify(mediaRouterRepository).addDeviceToSession(eq("test_id"))
        }

    @Test
    fun removeDeviceFromSession_callsMediaRouterRepositoryRemoveDeviceFromSession() =
        testScope.runTest {
            createViewModel()
            mediaOutputViewModel.removeDeviceFromSession("test_id")
            runCurrent()
            verify(mediaRouterRepository).removeDeviceFromSession(eq("test_id"))
        }

    @Test
    fun createMediaItemList_volumeRestricted_isVolumeControlAllowedFalse() =
        testScope.runTest {
            val deviceModel =
                MediaDeviceModel(id = "test_id", name = "Test Device", isSelected = false)
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            isVolumeAdjustmentRestrictedFlow.value = true
            createViewModel()

            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "test_id" }
            assertThat(item).isNotNull()
            assertThat(item?.isVolumeControlAllowed).isFalse()
        }

    @Test
    fun createMediaItemList_volumeUnrestricted_isVolumeControlAllowedTrue() =
        testScope.runTest {
            val deviceModel =
                MediaDeviceModel(id = "test_id", name = "Test Device", isSelected = false)
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            isVolumeAdjustmentRestrictedFlow.value = false
            createViewModel()

            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "test_id" }
            assertThat(item).isNotNull()
            assertThat(item?.isVolumeControlAllowed).isTrue()
        }

    @Test
    fun createMediaItemList_invalidUnselectedDeselectable_fallsBackToUnselectedFixed() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val invalidDevice =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = false,
                    isSelectable = false,
                    isDeselectable = true,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(invalidDevice))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.UNSELECTED_FIXED)
        }

    @Test
    fun createMediaItemList_invalidUnselectedSelectableDeselectable_fallsBackToUnselectedAddable() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val invalidDevice =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = false,
                    isSelectable = true,
                    isDeselectable = true,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(invalidDevice))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.UNSELECTED_ADDABLE)
        }

    @Test
    fun createMediaItemList_invalidSelectedSelectableNotDeselectable_fallsBackToSelectedFixed() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val invalidDevice =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = true,
                    isSelectable = true,
                    isDeselectable = false,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(invalidDevice))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.SELECTED_FIXED)
        }

    @Test
    fun createMediaItemList_invalidSelectedSelectableDeselectable_fallsBackToSelectedRemovable() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val invalidDevice =
                MediaDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = true,
                    isSelectable = true,
                    isDeselectable = true,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(invalidDevice))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.selectionAndGroupMemberState)
                .isEqualTo(SelectionAndGroupMemberState.SELECTED_REMOVABLE)
        }

    @Test
    fun quickAccessShelfButtonList_switchingTypeInput_isEmpty() = testScope.runTest {
        createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        assertThat(uiState?.quickAccessShelfButtonList).isEmpty()
    }

    @Test
    fun quickAccessShelfButtonList_localSingleDevice_hasConnectDeviceButtonOnly() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            // Single local device selected
            val device =
                MediaDeviceModel(id = "1", name = "Phone", isSelected = true, isRemote = false)
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(device),
                    currentConnectedDevice = device,
                )
            )
            runCurrent()

            val buttons = uiState?.quickAccessShelfButtonList
            assertThat(buttons).hasSize(1)
            assertThat(buttons?.get(0)?.action).isEqualTo(QuickAccessAction.CONNECT_DEVICE)
            assertThat(buttons?.get(0)?.titleRes)
                .isEqualTo(R.string.media_output_dialog_button_connect_device)
            assertThat(buttons?.get(0)?.isActivated).isFalse()
        }

    @Test
    fun quickAccessShelfButtonList_remoteDevice_noConnectDeviceButton() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

        // Remote device selected
        val device = MediaDeviceModel(id = "1", name = "Cast", isSelected = true, isRemote = true)
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(
                deviceList = listOf(device),
                currentConnectedDevice = device,
            )
        )
        runCurrent()

        assertThat(uiState?.quickAccessShelfButtonList).isEmpty()
    }

    @Test
    fun quickAccessShelfButtonList_groupSelected_noConnectDeviceButton() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

        // Group selected (multiple devices)
        val device1 = MediaDeviceModel(id = "1", name = "D1", isSelected = true)
        val device2 = MediaDeviceModel(id = "2", name = "D2", isSelected = true)
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(device1, device2))
        )
        runCurrent()

        assertThat(uiState?.quickAccessShelfButtonList).isEmpty()
    }

    @Test
    fun quickAccessShelfButtonList_inAudioSharing_hasActiveSharingButton() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

        // In audio sharing
        kosmos.audioSharingRepository.setInAudioSharing(true)

        val device =
            MediaDeviceModel(id = "1", name = "Headphones", isSelected = true, isRemote = false)
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(
                deviceList = listOf(device),
                currentConnectedDevice = device,
            )
        )
        runCurrent()

        val buttons = uiState?.quickAccessShelfButtonList
        assertThat(buttons).hasSize(2)

        val sharingButton = buttons?.find {
            it.titleRes == R.string.media_output_dialog_button_sharing_audio
        }
        assertThat(sharingButton).isNotNull()
        assertThat(sharingButton?.action).isEqualTo(QuickAccessAction.AUDIO_SHARING)
        assertThat(sharingButton?.isActivated).isTrue()

        val connectButton = buttons?.find {
            it.titleRes == R.string.media_output_dialog_button_connect_device
        }
        assertThat(connectButton).isNotNull()
        assertThat(connectButton?.action).isEqualTo(QuickAccessAction.CONNECT_DEVICE)
    }

    @Test
    fun quickAccessShelfButtonList_notInSharingButBroadcastAssistantDeviceConnected_hasInactiveSharingButton() =
        testScope.runTest {
            // Setup mock bluetooth state
            isBroadcastAssistantDeviceConnectedFlow.value = true

            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            // We don't have a connected device in router state, so connect device button might not
            // be there unless we add it.
            // Let's add a local device to router state to have both buttons.
            val device =
                MediaDeviceModel(id = "1", name = "Phone", isSelected = true, isRemote = false)
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(device),
                    currentConnectedDevice = device,
                )
            )
            runCurrent()

            val buttons = uiState?.quickAccessShelfButtonList
            assertThat(buttons).hasSize(2)

            val sharingButton = buttons?.find {
                it.titleRes == R.string.media_output_dialog_button_share_audio
            }
            assertThat(sharingButton).isNotNull()
            assertThat(sharingButton?.action).isEqualTo(QuickAccessAction.AUDIO_SHARING)
            assertThat(sharingButton?.isActivated).isFalse()
        }

    @Test
    fun onQuickAccessButtonClick_connectDevice_launchesBluetoothSettings() = testScope.runTest {
        createViewModel()
        mediaOutputViewModel.onQuickAccessButtonClick(QuickAccessAction.CONNECT_DEVICE)
        runCurrent()

        val intentCaptor = argumentCaptor<Intent>()
        verify(kosmos.activityStarter).startActivity(intentCaptor.capture(), eq(true))

        val intent = intentCaptor.firstValue
        assertThat(intent.action).isEqualTo(Settings.ACTION_BLUETOOTH_SETTINGS)
    }

    @Test
    fun onQuickAccessButtonClick_audioSharing_launchesAudioSharing() = testScope.runTest {
        createViewModel()
        mediaOutputViewModel.onQuickAccessButtonClick(QuickAccessAction.AUDIO_SHARING)
        runCurrent()

        val intentCaptor = argumentCaptor<Intent>()
        verify(kosmos.activityStarter).startActivity(intentCaptor.capture(), eq(true))

        val intent = intentCaptor.firstValue
        assertThat(intent.action).isEqualTo("com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS")
    }
}
