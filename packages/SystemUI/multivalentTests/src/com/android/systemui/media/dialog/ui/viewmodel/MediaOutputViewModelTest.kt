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

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.RouteListingPreference
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_GO_TO_APP
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_NONE
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_TRANSFER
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
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState.STATE_CONNECTING_FAILED
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.asIcon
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
import com.android.systemui.media.dialog.ui.model.ConnectionState
import com.android.systemui.media.dialog.ui.model.DeviceClickAction
import com.android.systemui.media.dialog.ui.model.GroupButtonState
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.media.dialog.ui.model.OngoingSessionState
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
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

    private fun createDeviceModel(
        id: String,
        name: String = "Device $id",
        isSelected: Boolean = false,
        isSelectable: Boolean = false,
        isDeselectable: Boolean = false,
        state: Int = MediaDeviceState.STATE_DISCONNECTED,
        selectionBehavior: Int = SELECTION_BEHAVIOR_NONE,
        isMutingExpectedDevice: Boolean = false,
        isInputDevice: Boolean = false,
        isRemote: Boolean = false,
        hasOngoingSession: Boolean = false,
        isHostForOngoingSession: Boolean = false,
    ) =
        MediaDeviceModel(
            id = id,
            name = name,
            icon = null,
            isSelected = isSelected,
            isSelectable = isSelectable,
            isDeselectable = isDeselectable,
            state = state,
            selectionBehavior = selectionBehavior,
            isMutingExpectedDevice = isMutingExpectedDevice,
            isInputDevice = isInputDevice,
            isRemote = isRemote,
            hasOngoingSession = hasOngoingSession,
            isHostForOngoingSession = isHostForOngoingSession,
        )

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

        mediaRouterRepository.stub { on { routerFlow } doReturn testRouterStateFlow }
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
        whenever(mediaNavigationRepository.getInAppRoutingIntent(any(), any())).thenAnswer {
            invocation ->
            val componentName = invocation.getArgument<ComponentName>(0)
            val routeId = invocation.getArgument<String>(1)
            Intent(RouteListingPreference.ACTION_TRANSFER_MEDIA).apply {
                component = componentName
                putExtra(RouteListingPreference.EXTRA_ROUTE_ID, routeId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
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
    fun uiStateFlow_nullTitleEmitted_mapsTitleToNull() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()
        val metadata = MediaMetadata(title = null, subtitle = "Test Artist", albumArt = null)

        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        assertThat(uiState?.metadata?.title).isNull()
    }

    @Test
    fun createUiMetadata_notificationIconsEmitted_mapsIconsCorrectly() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val metadata = MediaMetadata(title = "Title", subtitle = "Artist", albumArt = null)
        val realSmallIcon = Icon.createWithResource(mContext, android.R.drawable.ic_media_play)
        val realLargeIcon = Icon.createWithResource(mContext, android.R.drawable.ic_media_play)
        repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
        runCurrent()

        iconsFlow.tryEmit(NotificationIcons(realSmallIcon, realLargeIcon))
        runCurrent()

        val expectedAppIcon =
            realSmallIcon
                .loadDrawable(mContext)!!
                .asIcon(resId = realSmallIcon.resId, resPackage = realSmallIcon.resPackage)
        val expectedAlbumArt =
            realLargeIcon
                .loadDrawable(mContext)!!
                .asIcon(resId = realLargeIcon.resId, resPackage = realLargeIcon.resPackage)
        assertThat(uiState?.metadata?.appIcon).isEqualTo(expectedAppIcon)
        assertThat(uiState?.metadata?.albumArt).isEqualTo(expectedAlbumArt)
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
    fun createMediaItemList_inputRoutingEnabled_mapsDeselectableDeviceToRemove() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_enableInputRouting, true)
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()
            val deviceModel =
                createDeviceModel(
                    id = "device_1",
                    name = "Test Speaker",
                    isSelected = true,
                    isDeselectable = true,
                )
            val selectedOther = createDeviceModel(id = "device_2", name = "D2", isSelected = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel, selectedOther))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.title).isEqualTo("Test Speaker")
            assertThat(mappedItem?.connectionState).isEqualTo(ConnectionState.CONNECTED)
            assertThat(mappedItem?.groupButtonState).isEqualTo(GroupButtonState.REMOVE)
        }

    @Test
    fun createMediaItemList_groupSelectedDeviceNotDeselectable_mapsToConnectedNone() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            val device1 = createDeviceModel(id = "device_1", name = "D1", isSelected = true)
            val device2 = createDeviceModel(id = "device_2", name = "D2", isSelected = true)

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(device1, device2))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.connectionState).isEqualTo(ConnectionState.CONNECTED)
            assertThat(mappedItem?.groupButtonState).isEqualTo(GroupButtonState.NONE)
        }

    @Test
    fun createMediaItemList_unselectedDeviceNotSelectable_mapsToDisconnectedNone() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val deviceModel =
                createDeviceModel(
                    id = "device_1",
                    name = "D1",
                    isSelected = false,
                    isSelectable = false,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            runCurrent()

            val mappedItem =
                uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                    it.id == "device_1"
                }
            assertThat(mappedItem?.connectionState).isEqualTo(ConnectionState.DISCONNECTED)
            assertThat(mappedItem?.groupButtonState).isEqualTo(GroupButtonState.NONE)
        }

    @Test
    fun createMediaItemList_unselectedDeviceSelectable_mapsToDisconnectedAdd() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val deviceModel =
            createDeviceModel(id = "device_1", name = "D1", isSelected = false, isSelectable = true)

        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        runCurrent()

        val mappedItem =
            uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                it.id == "device_1"
            }
        assertThat(mappedItem?.connectionState).isEqualTo(ConnectionState.DISCONNECTED)
        assertThat(mappedItem?.groupButtonState).isEqualTo(GroupButtonState.ADD)
    }

    @Test
    fun createMediaItemList_selectionBehaviorNone_addsNoClickAction() = testScope.runTest {
        val deviceModel =
            createDeviceModel(
                id = "test_id",
                name = "Test Device",
                isSelected = false,
                selectionBehavior = SELECTION_BEHAVIOR_NONE,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        createViewModel()

        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        val item = items?.find { it.id == "test_id" }
        assertThat(item).isNotNull()
        assertThat(item?.statusIconResId).isNull()
        assertThat(item?.clickAction).isEqualTo(DeviceClickAction.None)
        assertThat(item?.isDisabled).isTrue()
    }

    @Test
    fun createMediaItemList_selectionBehaviorGoToApp_addsGoToAppClickAction() = testScope.runTest {
        val deviceModel =
            createDeviceModel(
                id = "test_id",
                name = "Test Device",
                isSelected = false,
                selectionBehavior = SELECTION_BEHAVIOR_GO_TO_APP,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        createViewModel()

        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        val item = items?.find { it.id == "test_id" }
        assertThat(item).isNotNull()
        assertThat(item?.statusIconResId).isEqualTo(R.drawable.media_output_status_help)
        assertThat(item?.clickAction).isEqualTo(DeviceClickAction.GoToApp("test_id"))
        assertThat(item?.isDisabled).isFalse()
    }

    @Test
    fun createMediaItemList_selectionBehaviorTransfer_addsTransferClickAction() =
        testScope.runTest {
            val deviceModel =
                createDeviceModel(
                    id = "test_id",
                    name = "Test Device",
                    isSelected = false,
                    selectionBehavior = SELECTION_BEHAVIOR_TRANSFER,
                )
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
            )
            createViewModel()

            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "test_id" }
            assertThat(item).isNotNull()
            assertThat(item?.statusIconResId).isNull()
            assertThat(item?.clickAction).isEqualTo(DeviceClickAction.Transfer)
            assertThat(item?.isDisabled).isFalse()
        }

    @Test
    fun createMediaItemList_isAnyDeviceTransferring_allOtherDevicesDisconnected() =
        testScope.runTest {
            val deviceConnecting =
                createDeviceModel(
                    id = "id_1",
                    name = "Connecting Device",
                    isSelected = false,
                    state = MediaDeviceState.STATE_CONNECTING,
                )
            val deviceDisconnected =
                createDeviceModel(
                    id = "id_2",
                    name = "Disconnected Device",
                    isSelected = false,
                    state = MediaDeviceState.STATE_DISCONNECTED,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(deviceConnecting, deviceDisconnected)
                )
            )
            createViewModel()

            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val connectingItem = items?.find { it.id == "id_1" }
            val disconnectedItem = items?.find { it.id == "id_2" }

            assertThat(connectingItem?.connectionState).isEqualTo(ConnectionState.CONNECTING)
            assertThat(connectingItem?.groupButtonState).isEqualTo(GroupButtonState.NONE)
            assertThat(disconnectedItem).isNotNull()
            assertThat(disconnectedItem?.connectionState).isEqualTo(ConnectionState.DISCONNECTED)
            assertThat(disconnectedItem?.groupButtonState).isEqualTo(GroupButtonState.NONE)
        }

    @Test
    fun createMediaItemList_mutingExpectedDevice_setsConnectedAndRestrictsVolume() =
        testScope.runTest {
            val deviceModel =
                createDeviceModel(
                    id = "muting_id",
                    name = "Muting Expected Device",
                    isSelected = false,
                    isMutingExpectedDevice = true,
                )
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(deviceModel),
                    currentConnectedDevice = null, // not remote
                )
            )
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "muting_id" }
            assertThat(item).isNotNull()
            assertThat(item?.connectionState).isEqualTo(ConnectionState.CONNECTED)
            assertThat(item?.groupButtonState).isEqualTo(GroupButtonState.NONE)
            assertThat(item?.isVolumeControlAllowed).isFalse()
            assertThat(item?.clickAction).isEqualTo(DeviceClickAction.Transfer)
        }

    @Test
    fun createMediaItemList_currentlyConnectedAndMutingExpectedExists_setsCancelMuteAwaitAction() =
        testScope.runTest {
            val deviceConnected =
                createDeviceModel(
                    id = "connected_id",
                    name = "Connected Device",
                    isSelected = false,
                    state = MediaDeviceState.STATE_CONNECTED,
                )
            val deviceMuting =
                createDeviceModel(
                    id = "muting_id",
                    name = "Muting Expected Device",
                    isSelected = false,
                    isMutingExpectedDevice = true,
                )
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(deviceConnected, deviceMuting),
                    currentConnectedDevice = deviceConnected, // not remote
                )
            )
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val connectedItem = items?.find { it.id == "connected_id" }
            assertThat(connectedItem).isNotNull()
            assertThat(connectedItem?.connectionState).isEqualTo(ConnectionState.DISCONNECTED)
            assertThat(connectedItem?.clickAction).isEqualTo(DeviceClickAction.CancelMuteAwait)
        }

    @Test
    fun createMediaItemList_stateGrouping_setsConnectingState() = testScope.runTest {
        val deviceModel =
            createDeviceModel(
                id = "grouping_id",
                name = "Grouping Device",
                isSelected = false,
                state = MediaDeviceState.STATE_GROUPING,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        val item = items?.find { it.id == "grouping_id" }
        assertThat(item).isNotNull()
        assertThat(item?.connectionState).isEqualTo(ConnectionState.CONNECTING)
        assertThat(item?.groupButtonState).isEqualTo(GroupButtonState.NONE)
    }

    @Test
    fun createMediaItemList_deviceStateConnectingFailed_setsFailedSubtitle() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val deviceModel =
            createDeviceModel(
                id = "device_1",
                name = "D1",
                isSelected = false,
                state = STATE_CONNECTING_FAILED,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        runCurrent()

        val mappedItem =
            uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()?.firstOrNull {
                it.id == "device_1"
            }
        assertThat(mappedItem?.subtitle)
            .isEqualTo(context.getString(R.string.media_output_dialog_connect_failed))
    }

    @Test
    fun cancelMuteAwaitConnection_callsRepositoryCancelMuteAwaitConnection() = testScope.runTest {
        createViewModel()

        mediaOutputViewModel.cancelMuteAwaitConnection()
        runCurrent()

        verify(mediaRouterRepository).cancelMuteAwaitConnection()
    }

    @Test
    fun createMediaItemList_deviceIsCurrentlyConnectedButNotSelected_resolvesToSelectedNone() =
        testScope.runTest {
            val connectedDevice =
                createDeviceModel(
                    id = "connected_id",
                    name = "Connected Device",
                    isSelected = false,
                )
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(connectedDevice),
                    currentConnectedDevice = connectedDevice,
                )
            )
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "connected_id" }
            assertThat(item).isNotNull()
            assertThat(item?.connectionState).isEqualTo(ConnectionState.CONNECTED)
            assertThat(item?.groupButtonState).isEqualTo(GroupButtonState.NONE)
        }

    @Test
    fun createMediaItemList_connectedNotSelected_groupingActive_mapsToConnectedNone() =
        testScope.runTest {
            val connectedDevice =
                createDeviceModel(
                    id = "connected_id",
                    name = "Connected Device",
                    isSelected = false,
                )
            val selectableDevice =
                createDeviceModel(
                    id = "selectable_id",
                    name = "Selectable Device",
                    isSelected = false,
                    isSelectable = true,
                )
            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(
                    deviceList = listOf(connectedDevice, selectableDevice),
                    currentConnectedDevice = connectedDevice,
                )
            )
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)

            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            val item = items?.find { it.id == "connected_id" }
            assertThat(item).isNotNull()
            assertThat(item?.connectionState).isEqualTo(ConnectionState.CONNECTED)
            assertThat(item?.groupButtonState).isEqualTo(GroupButtonState.NONE)
        }

    @Test
    fun toggleGroupList_flipsGroupCollapsedState() = testScope.runTest {
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val device1 = createDeviceModel(id = "device_1", name = "D1", isSelected = true)
        val device2 = createDeviceModel(id = "device_2", name = "D2", isSelected = true)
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
    fun createMediaItemList_switchingTypeOutput_containsOnlyOutputDevices() = testScope.runTest {
        createViewModel(requestedMediaSwitchingType = MediaSwitchingType.OUTPUT)
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val outputDevice = createDeviceModel(id = "device_out", name = "Out", isSelected = false)
        val inputDevice =
            createDeviceModel(
                id = "device_in",
                name = "In",
                isSelected = false,
                isInputDevice = true,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(outputDevice))
        )
        inputDeviceFlow.tryEmit(listOf(inputDevice))
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        assertThat(items?.map { it.id }).containsExactly("device_out")
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun createMediaItemList_switchingTypeInput_containsOnlyInputDevices() = testScope.runTest {
        createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        val outputDevice = createDeviceModel(id = "device_out", name = "Out", isSelected = false)
        val inputDevice =
            createDeviceModel(
                id = "device_in",
                name = "In",
                isSelected = false,
                isInputDevice = true,
            )
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(outputDevice))
        )
        inputDeviceFlow.tryEmit(listOf(inputDevice))
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        assertThat(items?.map { it.id }).containsExactly("device_in")
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun transferOutput_inputDevice_callsInputDeviceRepositorySelectDeviceById() =
        testScope.runTest {
            context
                .getOrCreateTestableResources()
                .addOverride(R.bool.config_enableInputRouting, true)
            createViewModel()
            val testDeviceId = "device_1"
            val deviceModel =
                createDeviceModel(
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

            mediaOutputViewModel.transferOutput(deviceItem)
            runCurrent()

            verify(inputDeviceRepository).selectDeviceById(eq(testDeviceId))
        }

    @Test
    fun transferOutput_mutingExpectedDevice_callsCancelMuteAwaitConnection() = testScope.runTest {
        createViewModel()
        val deviceModel =
            createDeviceModel(
                id = "device_1",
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

        mediaOutputViewModel.transferOutput(deviceItem)
        runCurrent()

        verify(mediaRouterRepository).cancelMuteAwaitConnection()
    }

    @Test
    fun transferOutput_outputDevice_callsMediaRouterRepositoryConnectDevice() = testScope.runTest {
        createViewModel()
        val deviceModel =
            createDeviceModel(
                id = "device_1",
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

        mediaOutputViewModel.transferOutput(deviceItem)
        runCurrent()

        verify(mediaRouterRepository).connectDevice(eq("device_1"))
    }

    @Test
    fun start_callsMediaRouterRepositoryStartScan() = testScope.runTest {
        createViewModel()

        runCurrent()

        verify(mediaRouterRepository).startScan()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun start_inputType_doesNotCallMediaRouterRepositoryStartScan() = testScope.runTest {
        createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)

        runCurrent()

        verify(mediaRouterRepository, never()).startScan()
    }

    @Test
    fun stop_callsMediaRouterRepositoryStopScan() = testScope.runTest {
        val job = createViewModel()

        job.cancel()
        runCurrent()

        verify(mediaRouterRepository).stopScan()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun stop_inputType_doesNotCallMediaRouterRepositoryStopScan() = testScope.runTest {
        val job = createViewModel(requestedMediaSwitchingType = MediaSwitchingType.INPUT)

        job.cancel()
        runCurrent()

        verify(mediaRouterRepository, never()).stopScan()
    }

    @Test
    fun releaseSession_callsMediaRouterRepositoryReleaseSession() = testScope.runTest {
        createViewModel()

        mediaOutputViewModel.releaseSession()
        runCurrent()

        verify(mediaRouterRepository).releaseSession()
    }

    @Test
    fun adjustDeviceVolume_callsMediaRouterRepositoryAdjustDeviceVolume() = testScope.runTest {
        createViewModel()

        mediaOutputViewModel.adjustDeviceVolume("device_1", 50)
        runCurrent()

        verify(mediaRouterRepository).adjustDeviceVolume(eq("device_1"), eq(50))
    }

    @Test
    fun adjustSessionVolume_callsMediaRouterRepositoryAdjustSessionVolume() = testScope.runTest {
        createViewModel()

        mediaOutputViewModel.adjustSessionVolume(30)
        runCurrent()

        verify(mediaRouterRepository).adjustSessionVolume(eq(30))
    }

    @Test
    fun addDeviceToSession_callsMediaRouterRepositoryAddDeviceToSession() = testScope.runTest {
        createViewModel()

        mediaOutputViewModel.addDeviceToSession("device_1")
        runCurrent()

        verify(mediaRouterRepository).addDeviceToSession(eq("device_1"))
    }

    @Test
    fun removeDeviceFromSession_callsMediaRouterRepositoryRemoveDeviceFromSession() =
        testScope.runTest {
            createViewModel()

            mediaOutputViewModel.removeDeviceFromSession("device_1")
            runCurrent()

            verify(mediaRouterRepository).removeDeviceFromSession(eq("device_1"))
        }

    @Test
    fun createMediaItemList_volumeRestricted_isVolumeControlAllowedFalse() = testScope.runTest {
        val deviceModel =
            createDeviceModel(id = "device_1", name = "Test Device", isSelected = false)
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        isVolumeAdjustmentRestrictedFlow.value = true
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        val item = items?.find { it.id == "device_1" }
        assertThat(item).isNotNull()
        assertThat(item?.isVolumeControlAllowed).isFalse()
    }

    @Test
    fun createMediaItemList_volumeUnrestricted_isVolumeControlAllowedTrue() = testScope.runTest {
        val deviceModel =
            createDeviceModel(id = "device_1", name = "Test Device", isSelected = false)
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(deviceList = listOf(deviceModel))
        )
        isVolumeAdjustmentRestrictedFlow.value = false
        createViewModel()
        val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
        runCurrent()

        val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
        val item = items?.find { it.id == "device_1" }
        assertThat(item).isNotNull()
        assertThat(item?.isVolumeControlAllowed).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    fun createMediaItemList_switchingTypeAll_containsHeadersAndBothDeviceTypes() =
        testScope.runTest {
            createViewModel(requestedMediaSwitchingType = MediaSwitchingType.ALL)
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val outputDevice = createDeviceModel(id = "device_out", name = "Out", isSelected = true)
            val inputDevice =
                createDeviceModel(
                    id = "device_in",
                    name = "In",
                    isSelected = false,
                    isInputDevice = true,
                )

            testRouterStateFlow.tryEmit(
                testRouterStateFlow.value.copy(deviceList = listOf(outputDevice))
            )
            inputDeviceFlow.tryEmit(listOf(inputDevice))
            runCurrent()

            val items = uiState?.mediaItemList
            assertThat(items).hasSize(4)

            assertThat(items?.get(0)).isInstanceOf(MediaItem.SectionTitleMediaItem::class.java)
            assertThat((items?.get(0) as MediaItem.SectionTitleMediaItem).titleResId)
                .isEqualTo(R.string.media_output_group_title)

            assertThat(items?.get(1)).isInstanceOf(MediaItem.DeviceMediaItem::class.java)
            assertThat((items?.get(1) as MediaItem.DeviceMediaItem).id).isEqualTo("device_out")

            assertThat(items?.get(2)).isInstanceOf(MediaItem.SectionTitleMediaItem::class.java)
            assertThat((items?.get(2) as MediaItem.SectionTitleMediaItem).titleResId)
                .isEqualTo(R.string.media_input_group_title)

            assertThat(items?.get(3)).isInstanceOf(MediaItem.DeviceMediaItem::class.java)
            assertThat((items?.get(3) as MediaItem.DeviceMediaItem).id).isEqualTo("device_in")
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
            val device = createDeviceModel(id = "1", name = "Phone", isSelected = true)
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
        val device = createDeviceModel(id = "1", name = "Cast", isSelected = true, isRemote = true)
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
        val device1 = createDeviceModel(id = "1", name = "D1", isSelected = true)
        val device2 = createDeviceModel(id = "2", name = "D2", isSelected = true)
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

        val device = createDeviceModel(id = "1", name = "Headphones", isSelected = true)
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
            val device = createDeviceModel(id = "1", name = "Phone", isSelected = true)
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

    @Test
    fun createMediaItemList_hasOngoingSessionHost_populatesOngoingSessionStateHost() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val device =
                createDeviceModel(
                    id = "device_id",
                    hasOngoingSession = true,
                    isHostForOngoingSession = true,
                )
            testRouterStateFlow.tryEmit(testRouterStateFlow.value.copy(deviceList = listOf(device)))
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            assertThat(items).hasSize(1)
            assertThat(items?.first()?.ongoingSessionState).isEqualTo(OngoingSessionState.HOST)
        }

    @Test
    fun createMediaItemList_hasOngoingSessionMember_populatesOngoingSessionStateMember() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val device =
                createDeviceModel(
                    id = "device_id",
                    hasOngoingSession = true,
                    isHostForOngoingSession = false,
                )
            testRouterStateFlow.tryEmit(testRouterStateFlow.value.copy(deviceList = listOf(device)))
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            assertThat(items).hasSize(1)
            assertThat(items?.first()?.ongoingSessionState).isEqualTo(OngoingSessionState.MEMBER)
        }

    @Test
    fun createMediaItemList_noOngoingSession_populatesOngoingSessionStateNone() =
        testScope.runTest {
            createViewModel()
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val device = createDeviceModel(id = "device_id", hasOngoingSession = false)
            testRouterStateFlow.tryEmit(testRouterStateFlow.value.copy(deviceList = listOf(device)))
            runCurrent()

            val items = uiState?.mediaItemList?.filterIsInstance<MediaItem.DeviceMediaItem>()
            assertThat(items).hasSize(1)
            assertThat(items?.first()?.ongoingSessionState).isEqualTo(OngoingSessionState.NONE)
        }

    @Test
    fun onOngoingSessionButtonClick_startsActivity() = testScope.runTest {
        createViewModel()
        val componentName = ComponentName("com.test.pkg", "com.test.pkg.Activity")
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(linkedItemComponentName = componentName)
        )
        runCurrent()

        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Device",
                connectionState = ConnectionState.DISCONNECTED,
            )

        mediaOutputViewModel.onOngoingSessionButtonClick(deviceItem)
        runCurrent()

        val intentCaptor = argumentCaptor<Intent>()
        verify(kosmos.activityStarter).startActivity(intentCaptor.capture(), eq(true))

        val intent = intentCaptor.firstValue
        assertThat(intent.action).isEqualTo(RouteListingPreference.ACTION_TRANSFER_MEDIA)
        assertThat(intent.component).isEqualTo(componentName)
        assertThat(intent.getStringExtra(RouteListingPreference.EXTRA_ROUTE_ID))
            .isEqualTo("device_id")
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun onOngoingSessionButtonClick_mismatchPackage_doesNotStartActivity() = testScope.runTest {
        createViewModel()
        val componentName = ComponentName("com.other.pkg", "com.other.pkg.Activity")
        testRouterStateFlow.tryEmit(
            testRouterStateFlow.value.copy(linkedItemComponentName = componentName)
        )
        runCurrent()

        val deviceItem =
            MediaItem.DeviceMediaItem(
                id = "device_id",
                title = "Device",
                connectionState = ConnectionState.DISCONNECTED,
            )

        mediaOutputViewModel.onOngoingSessionButtonClick(deviceItem)
        runCurrent()

        verify(kosmos.activityStarter, never()).startActivity(any(), any())
    }
}
