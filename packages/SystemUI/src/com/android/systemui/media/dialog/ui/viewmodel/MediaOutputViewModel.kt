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

import android.app.WallpaperColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_GO_TO_APP
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_NONE
import android.media.RouteListingPreference.Item.SELECTION_BEHAVIOR_TRANSFER
import android.media.RoutingSessionInfo
import android.media.session.MediaSession
import android.os.UserHandle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import com.android.internal.R as InternalR
import com.android.internal.logging.InstanceId
import com.android.media.flags.Flags
import com.android.settingslib.R as SettingslibR
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState.STATE_CONNECTING
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState.STATE_CONNECTING_FAILED
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState.STATE_GROUPING
import com.android.settingslib.volume.data.repository.AudioSharingRepository
import com.android.systemui.common.shared.model.Icon as SysUiIcon
import com.android.systemui.common.shared.model.asIcon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.dialog.MediaOutputMetricLogger
import com.android.systemui.media.dialog.MediaSwitchingType
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.media.dialog.data.model.MediaRouterState
import com.android.systemui.media.dialog.data.model.NotificationIcons
import com.android.systemui.media.dialog.data.repository.InputDeviceRepository
import com.android.systemui.media.dialog.data.repository.MediaBluetoothRepository
import com.android.systemui.media.dialog.data.repository.MediaNavigationRepository
import com.android.systemui.media.dialog.data.repository.MediaNotificationRepository
import com.android.systemui.media.dialog.data.repository.MediaRouterRepositoryFactory
import com.android.systemui.media.dialog.data.repository.MediaSessionRepository
import com.android.systemui.media.dialog.data.repository.UserRestrictionsRepository
import com.android.systemui.media.dialog.ui.model.ConnectionState
import com.android.systemui.media.dialog.ui.model.DeviceClickAction
import com.android.systemui.media.dialog.ui.model.GroupButtonState
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.media.dialog.ui.model.MediaOutputUiState
import com.android.systemui.media.dialog.ui.model.OngoingSessionState
import com.android.systemui.media.dialog.ui.model.QuickAccessAction
import com.android.systemui.media.dialog.ui.model.QuickAccessShelfButton
import com.android.systemui.media.dialog.ui.model.StopActionState
import com.android.systemui.media.dialog.ui.model.UiMediaMetadata
import com.android.systemui.monet.ColorScheme
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.util.time.SystemClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * ViewModel for the Media Output Switcher.
 *
 * Coordinates data from various media repositories and exposes a unified UI state for Compose.
 */
class MediaOutputViewModel
@AssistedInject
constructor(
    @Assisted private val packageName: String?,
    @Assisted private val token: MediaSession.Token?,
    @Assisted private val userHandle: UserHandle,
    @Assisted requestedMediaSwitchingType: MediaSwitchingType? = null,
    @Assisted(USE_SYSTEM_COLORS) private val useSystemColors: Boolean = false,
    @Assisted private val analyticsInstanceId: InstanceId,
    @Application private val context: Context,
    private val clock: SystemClock,
    mediaSessionRepository: MediaSessionRepository,
    mediaNotificationRepository: MediaNotificationRepository,
    mediaRouterRepositoryFactory: MediaRouterRepositoryFactory,
    inputDeviceRepositoryFactory: InputDeviceRepository.Factory,
    userRestrictionsRepository: UserRestrictionsRepository,
    private val audioSharingRepository: AudioSharingRepository,
    private val activityStarter: ActivityStarter,
    private val mediaNavigationRepository: MediaNavigationRepository,
    private val mediaBluetoothRepository: MediaBluetoothRepository,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : HydratedActivatable(enableEnqueuedActivations = true) {

    private fun enableInputRouting(): Boolean =
        Flags.enableAudioInputDeviceRoutingAndVolumeControl() &&
            context.resources.getBoolean(R.bool.config_enableInputRouting)

    private val mediaSwitchingType: MediaSwitchingType =
        requestedMediaSwitchingType
            ?: if (enableInputRouting()) {
                MediaSwitchingType.ALL
            } else {
                MediaSwitchingType.OUTPUT
            }

    private val inputDeviceRepository: InputDeviceRepository? =
        if (mediaSwitchingType != MediaSwitchingType.OUTPUT) {
            inputDeviceRepositoryFactory.create(packageName, token, userHandle)
        } else {
            null
        }

    /** Factory for creating [MediaOutputViewModel] instances. */
    @AssistedFactory
    interface Factory {
        /**
         * Creates a new [MediaOutputViewModel].
         *
         * @param packageName The package name of the app playing media.
         * @param token The media session token, or null if no session is active.
         * @param userHandle The user handle for which the routing session is created. If a media
         *   session is present, the handle is associated with that session; otherwise, it
         *   represents the currently logged-in user for a system session.
         * @param requestedMediaSwitchingType The specific type of media switching requested (for
         *   example, OUTPUT, INPUT, ALL), or null to determine automatically.
         * @param useSystemColors Whether to use system colors (from resources) instead of dynamic
         *   colors extracted from the media artwork.
         * @param analyticsInstanceId The unique instance ID used for tracking and analytics
         *   logging.
         */
        fun create(
            packageName: String?,
            token: MediaSession.Token?,
            userHandle: UserHandle,
            requestedMediaSwitchingType: MediaSwitchingType? = null,
            @Assisted(USE_SYSTEM_COLORS) useSystemColors: Boolean = false,
            analyticsInstanceId: InstanceId,
        ): MediaOutputViewModel
    }

    private val mediaRouterRepository =
        mediaRouterRepositoryFactory.create(packageName, token, userHandle)

    private val routerFlow = mediaRouterRepository.routerFlow

    private val routerState: MediaRouterState? by routerFlow.hydratedStateOf(initialValue = null)

    /** Set only during the initial render to lock the UI paradigm (grouped vs. individual). */
    private var hasInitialGroupSelectedItems: Boolean? = null

    private val isGroupListCollapsed = MutableStateFlow(true)

    private var startTime = 0L

    private val mediaOutputItemListProxy = MediaOutputItemListProxy()

    private val metricLogger = MediaOutputMetricLogger(context, packageName)

    private val cacheLock = Any()

    private val uiMetadataFlow: Flow<UiMediaMetadata?> =
        combine(
                mediaSessionRepository.getMediaSessionState(packageName, token, userHandle),
                mediaNotificationRepository.getNotificationIconsFlow(packageName, userHandle),
            ) { mediaSessionState, notificationIcons ->
                createUiMetadata(
                    mediaSessionState.metadata,
                    mediaSessionState.isStopped,
                    notificationIcons,
                )
            }
            .flowOn(backgroundDispatcher)

    private val mediaItemListFlow: Flow<List<MediaItem>> =
        combine(
            routerFlow,
            inputDeviceRepository?.inputDeviceFlow ?: flowOf(emptyList()),
            isGroupListCollapsed,
            userRestrictionsRepository.isVolumeAdjustmentRestricted(),
        ) { routerState, inputDevices, isGroupCollapsed, isVolumeRestricted ->
            createMediaItemList(routerState, inputDevices, isGroupCollapsed, isVolumeRestricted)
        }

    private val seedColorsFlow: Flow<List<Int>> =
        if (useSystemColors) {
            flowOf(emptyList())
        } else {
            uiMetadataFlow
                .map { getIconBitmap(it?.albumArt) }
                .distinctUntilChanged { old, new ->
                    (old == null && new == null) || old?.sameAs(new) == true
                }
                .map { bitmap -> getWallpaperColors(bitmap) }
                .map { wallpaperColors ->
                    if (wallpaperColors != null) {
                        ColorScheme.getSeedColors(wallpaperColors)
                    } else {
                        emptyList()
                    }
                }
                .flowOn(backgroundDispatcher)
        }

    private val quickAccessShelfButtonListFlow: Flow<List<QuickAccessShelfButton>> =
        if (mediaSwitchingType == MediaSwitchingType.INPUT) {
            flowOf(emptyList())
        } else {
            combine(
                routerFlow,
                audioSharingRepository.inAudioSharing,
                mediaBluetoothRepository.isBroadcastAssistantDeviceConnected,
            ) { routerState, inAudioSharing, isBroadcastAssistantDeviceConnected ->
                buildList {
                    createAudioSharingButton(inAudioSharing, isBroadcastAssistantDeviceConnected)
                        ?.let { add(it) }
                    createConnectDeviceButton(routerState)?.let { add(it) }
                }
            }
        }

    // TODO: b/517695629 - The isStopped business logic will be redesigned and migrated to this
    // class in a future update.
    /** The unified UI state for the Media Output dialog. */
    val uiStateFlow: Flow<MediaOutputUiState> =
        combine(
                uiMetadataFlow,
                mediaItemListFlow,
                seedColorsFlow,
                quickAccessShelfButtonListFlow,
            ) { metadata, mediaItemList, seedColors, quickAccessShelfButtonList ->
                MediaOutputUiState(
                    metadata = metadata,
                    seedColors = seedColors,
                    mediaItemList = mediaItemList,
                    quickAccessShelfButtonList = quickAccessShelfButtonList,
                    stopActionState = StopActionState.HiddenStopAction,
                )
            }
            .flowOn(backgroundDispatcher)

    override suspend fun onActivated() {
        startTime = clock.elapsedRealtime()
        if (mediaSwitchingType != MediaSwitchingType.INPUT) {
            mediaRouterRepository.startScan()
        }
    }

    override suspend fun onDeactivated() {
        if (mediaSwitchingType != MediaSwitchingType.INPUT) {
            mediaRouterRepository.stopScan()
        }
    }

    fun getInitialState(): MediaOutputUiState {
        return MediaOutputUiState(
            metadata = null,
            seedColors = emptyList(),
            mediaItemList = emptyList(),
            quickAccessShelfButtonList = emptyList(),
            stopActionState = StopActionState.HiddenStopAction,
        )
    }

    private fun createMediaItemList(
        routerState: MediaRouterState,
        inputDevices: List<MediaDeviceModel>,
        isGroupCollapsed: Boolean,
        isVolumeRestricted: Boolean,
    ): List<MediaItem> {
        return when (mediaSwitchingType) {
            MediaSwitchingType.OUTPUT ->
                getOutputDeviceList(routerState, isGroupCollapsed, isVolumeRestricted)
            MediaSwitchingType.INPUT -> getInputDeviceList(routerState, inputDevices)
            MediaSwitchingType.ALL ->
                buildList {
                    add(
                        MediaItem.SectionTitleMediaItem(
                            titleResId = R.string.media_output_group_title
                        )
                    )
                    addAll(getOutputDeviceList(routerState, isGroupCollapsed, isVolumeRestricted))
                    add(
                        MediaItem.SectionTitleMediaItem(
                            titleResId = R.string.media_input_group_title
                        )
                    )
                    addAll(getInputDeviceList(routerState, inputDevices))
                }
        }
    }

    private fun getInputDeviceList(
        routerState: MediaRouterState,
        inputDevices: List<MediaDeviceModel>,
    ): List<MediaItem> {
        return inputDevices.map {
            createMediaItem(deviceModel = it, routerState = routerState, isVolumeRestricted = true)
        }
    }

    private fun getOutputDeviceList(
        routerState: MediaRouterState,
        isGroupCollapsed: Boolean,
        isVolumeRestricted: Boolean,
    ): List<MediaItem> {
        val mediaItems = getOutputMediaItemList(routerState, isVolumeRestricted).toMutableList()
        addSeparatorForTheFirstGroupDivider(mediaItems)
        coalesceSelectedDevices(mediaItems, routerState, isGroupCollapsed)
        return mediaItems
    }

    private fun addSeparatorForTheFirstGroupDivider(mediaItems: MutableList<MediaItem>) {
        val firstDividerIndex = mediaItems.indexOfFirst { it is MediaItem.SectionTitleMediaItem }
        if (firstDividerIndex != -1) {
            val firstDivider = mediaItems[firstDividerIndex] as MediaItem.SectionTitleMediaItem
            mediaItems[firstDividerIndex] = firstDivider.copy(hasTopSeparator = true)
        }
    }

    private fun coalesceSelectedDevices(
        mediaItems: MutableList<MediaItem>,
        routerState: MediaRouterState,
        isGroupCollapsed: Boolean,
    ) {
        val selectedItems =
            mediaItems.filterIsInstance<MediaItem.DeviceMediaItem>().filter {
                it.connectionState == ConnectionState.CONNECTED
            }
        val hasGroupPlayback = selectedItems.size > 1

        if (hasInitialGroupSelectedItems == null) {
            hasInitialGroupSelectedItems = hasGroupPlayback && routerState.isVolumeControlEnabled
        }

        if (hasInitialGroupSelectedItems == true && hasGroupPlayback) {
            // Remove the individual selected devices
            mediaItems.removeAll(selectedItems)

            // Insert the coalesced group items at the top
            if (isGroupCollapsed) {
                mediaItems.add(
                    0,
                    MediaItem.DeviceGroupMediaItem(
                        title = routerState.sessionName?.toString(),
                        currentVolume = routerState.sessionVolume,
                        maxVolume = routerState.sessionVolumeMax,
                    ),
                )
            } else {
                mediaItems.addAll(0, selectedItems)
            }

            // Insert the section title at the top
            mediaItems.add(
                0,
                MediaItem.SectionTitleMediaItem(
                    titleResId = R.string.media_output_group_title_connected_speakers,
                    hasGroupExpandButton = true,
                    isGroupCollapsed = isGroupCollapsed,
                ),
            )
        }
    }

    private fun buildMediaItems(routerState: MediaRouterState) {
        synchronized(cacheLock) {
            val mediaDeviceList = routerState.deviceList.toMutableList()

            if (!routerState.preferRouteListingOrdering) {
                val selected = mediaDeviceList.filter { it.isSelected }
                mediaDeviceList.removeAll(selected)
                // TODO: b/522219583 - Create a new comparison function for the new
                // MediaDeviceModel.
                // The current approach undermines the unidirectional flow by going back to the
                // LocalMediaManager implementation. Also, MediaDevice.compareTo can result in
                // binder calls.
                mediaDeviceList.addAll(0, selected)
            }

            val needToHandleMutingExpectedDevice =
                containsMutingExpectedDevice(mediaDeviceList) &&
                    !isCurrentConnectedDeviceRemote(routerState)

            val connectedMediaDevice =
                if (needToHandleMutingExpectedDevice) null else routerState.currentConnectedDevice

            // The Output Switcher establishes device categories and sorting order during its
            // initial
            // render. However, because asynchronous MediaRouter callbacks may arrive shortly after
            // the dialog opens, a 2-second window is provided to allow full list rearrangement.
            // Once this window expires, the list becomes append-only to prevent jarring UI shifts.
            val isRearrangementAllowed =
                clock.elapsedRealtime() - startTime <= LIST_CHANGE_ALLOWED_TIMEOUT_MS
            if (isRearrangementAllowed) {
                mediaOutputItemListProxy.clear()
            }

            mediaOutputItemListProxy.updateMediaDevices(
                mediaDeviceList,
                connectedMediaDevice,
                needToHandleMutingExpectedDevice,
            )
        }
    }

    private fun containsMutingExpectedDevice(devices: List<MediaDeviceModel>): Boolean {
        return devices.any { it.isMutingExpectedDevice }
    }

    private fun getDeviceStatusIcon(deviceModel: MediaDeviceModel): Int? =
        if (deviceModel.state == STATE_CONNECTING_FAILED) {
            R.drawable.media_output_status_failed
        } else {
            getDeviceStatusIconBasedOnSelectionBehavior(deviceModel)
        }

    private fun getDeviceStatusIconBasedOnSelectionBehavior(deviceModel: MediaDeviceModel): Int? =
        when (deviceModel.selectionBehavior) {
            SELECTION_BEHAVIOR_GO_TO_APP -> R.drawable.media_output_status_help
            else -> null
        }

    private fun getDeviceIcon(deviceModel: MediaDeviceModel): Drawable? =
        deviceModel.icon ?: context.getDrawable(InternalR.drawable.ic_bt_headphones_a2dp)

    private fun getClickAction(deviceModel: MediaDeviceModel): DeviceClickAction {
        if (deviceModel.state == STATE_CONNECTING_FAILED) {
            return DeviceClickAction.Transfer
        }
        return when (deviceModel.selectionBehavior) {
            SELECTION_BEHAVIOR_NONE -> DeviceClickAction.None
            SELECTION_BEHAVIOR_TRANSFER -> DeviceClickAction.Transfer
            SELECTION_BEHAVIOR_GO_TO_APP -> DeviceClickAction.GoToApp(deviceModel.id)
            else -> DeviceClickAction.Transfer
        }
    }

    private fun getSubtitle(deviceModel: MediaDeviceModel): String? {
        return if (deviceModel.state == STATE_CONNECTING_FAILED) {
            context.getString(R.string.media_output_dialog_connect_failed)
        } else {
            deviceModel.subtitle
        }
    }

    private fun getGroupButtonState(
        deviceModel: MediaDeviceModel,
        hasGroupPlayback: Boolean,
    ): GroupButtonState =
        when {
            deviceModel.isSelected && hasGroupPlayback && deviceModel.isDeselectable ->
                GroupButtonState.REMOVE
            !deviceModel.isSelected && deviceModel.isSelectable -> GroupButtonState.ADD
            else -> GroupButtonState.NONE
        }

    private fun isCurrentConnectedDeviceRemote(routerState: MediaRouterState): Boolean =
        routerState.currentConnectedDevice?.isRemote == true

    private fun isAnyDeviceTransferring(devices: List<MediaDeviceModel>): Boolean = devices.any {
        it.state == STATE_CONNECTING
    }

    private fun getOutputMediaItemList(
        routerState: MediaRouterState,
        isVolumeRestricted: Boolean,
    ): List<MediaItem> {
        buildMediaItems(routerState)
        return mediaOutputItemListProxy.createOutputMediaItemList {
            createMediaItem(
                deviceModel = it,
                routerState = routerState,
                isVolumeRestricted = isVolumeRestricted,
            )
        }
    }

    private fun createMediaItem(
        deviceModel: MediaDeviceModel,
        routerState: MediaRouterState,
        isVolumeRestricted: Boolean,
    ): MediaItem.DeviceMediaItem {
        val hasGroupPlayback = routerState.deviceList.count { it.isSelected } > 1
        val isAnyTransferring = isAnyDeviceTransferring(routerState.deviceList)
        val isMutingExpectedExist = containsMutingExpectedDevice(routerState.deviceList)
        val isCurrentConnectedRemote = isCurrentConnectedDeviceRemote(routerState)
        val currentConnectedDevice = routerState.currentConnectedDevice

        val isSelected = deviceModel.isSelected
        val isSingleConnectedDevice =
            (deviceModel.id == currentConnectedDevice?.id) || (!hasGroupPlayback && isSelected)

        var clickAction: DeviceClickAction = DeviceClickAction.None
        var statusIconResId: Int? = null
        var restrictVolumeAdjustment = isVolumeRestricted
        var subtitle: String? = null
        var connectionState = ConnectionState.DISCONNECTED
        var groupButtonState = GroupButtonState.NONE
        var isDisabled = false

        if (isAnyTransferring) {
            if (deviceModel.state == STATE_CONNECTING) {
                connectionState = ConnectionState.CONNECTING
            }
        } else {
            if (deviceModel.isMutingExpectedDevice && !isCurrentConnectedRemote) {
                connectionState = ConnectionState.CONNECTED
                restrictVolumeAdjustment = true
                clickAction = DeviceClickAction.Transfer
            } else if (
                isSingleConnectedDevice && isMutingExpectedExist && !isCurrentConnectedRemote
            ) {
                clickAction = DeviceClickAction.CancelMuteAwait
            } else if (deviceModel.state == STATE_GROUPING) {
                connectionState = ConnectionState.CONNECTING
            } else {
                subtitle = getSubtitle(deviceModel)

                if (isSingleConnectedDevice || deviceModel.isSelected) {
                    connectionState = ConnectionState.CONNECTED
                } else { // disconnected
                    statusIconResId = getDeviceStatusIcon(deviceModel)
                    clickAction = getClickAction(deviceModel)
                    isDisabled = clickAction == DeviceClickAction.None
                }

                groupButtonState = getGroupButtonState(deviceModel, hasGroupPlayback)
            }
        }

        val ongoingSessionState =
            if (deviceModel.hasOngoingSession) {
                if (deviceModel.isHostForOngoingSession) {
                    OngoingSessionState.HOST
                } else {
                    OngoingSessionState.MEMBER
                }
            } else {
                OngoingSessionState.NONE
            }

        if (deviceModel.isInputDevice) {
            restrictVolumeAdjustment = true
        }

        return MediaItem.DeviceMediaItem(
            id = deviceModel.id,
            title = deviceModel.name,
            subtitle = subtitle,
            icon = getDeviceIcon(deviceModel),
            connectionState = connectionState,
            groupButtonState = groupButtonState,
            isInputDevice = deviceModel.isInputDevice,
            isMutingExpectedDevice = deviceModel.isMutingExpectedDevice,
            statusIconResId = statusIconResId,
            clickAction = clickAction,
            isDisabled = isDisabled,
            ongoingSessionState = ongoingSessionState,
            currentVolume = deviceModel.currentVolume,
            maxVolume = deviceModel.maxVolume,
            isVolumeControlAllowed = !restrictVolumeAdjustment,
        )
    }

    fun transferOutput(deviceItem: MediaItem.DeviceMediaItem) {
        when {
            deviceItem.isInputDevice -> {
                inputDeviceRepository?.selectDeviceById(deviceItem.id)
            }
            deviceItem.isMutingExpectedDevice -> {
                cancelMuteAwaitConnection()
            }
            else -> {
                // TODO: b/522099217 - Integrate updated MediaOutputMetricLogger here.
                enqueueOnActivatedScope { mediaRouterRepository.connectDevice(deviceItem.id) }
            }
        }
    }

    /** Triggers the navigation flow to launch the app-specific routing activity. */
    fun onGoToAppClicked(routeId: String) {
        // TODO: b/499025113 - Implement onGoToAppClicked when navigation events are integrated
    }

    /** Triggers the navigation flow when the ongoing session button is clicked. */
    fun onOngoingSessionButtonClick(deviceItem: MediaItem.DeviceMediaItem) {
        val componentName = routerState?.linkedItemComponentName
        if (componentName != null) {
            if (componentName.packageName != packageName) {
                Log.w(
                    TAG,
                    "onOngoingSessionButtonClick: ComponentName package does not match media app package. componentName: ${componentName.packageName}, packageName: $packageName",
                )
                return
            }
            val intent =
                mediaNavigationRepository.getInAppRoutingIntent(componentName, deviceItem.id)
            activityStarter.startActivity(intent, /* dismissShade= */ true)
        }
    }

    /** Toggles the expansion state of the connected speakers group. */
    fun toggleGroupList() {
        isGroupListCollapsed.value = !isGroupListCollapsed.value
    }

    /** Adjusts the volume of the active group session. */
    fun adjustSessionVolume(volume: Int) {
        enqueueOnActivatedScope { mediaRouterRepository.adjustSessionVolume(volume) }
    }

    /**
     * Cancels a pending switch to a new device and restores audio to the current one. Triggered
     * explicitly when the user clicks the cancel icon during a "Mute-Await" handshake.
     */
    fun cancelMuteAwaitConnection() {
        enqueueOnActivatedScope { mediaRouterRepository.cancelMuteAwaitConnection() }
        mediaOutputItemListProxy.removeMutingExpectedDevices()
    }

    /** Adjusts the volume of a specific device. */
    fun adjustDeviceVolume(deviceId: String, volume: Int) {
        // TODO: b/522099217 - Integrate updated MediaOutputMetricLogger here.
        enqueueOnActivatedScope { mediaRouterRepository.adjustDeviceVolume(deviceId, volume) }
    }

    /** Adds a device to the current routing group session. */
    fun addDeviceToSession(deviceId: String) {
        // TODO: b/522099217 - Integrate updated MediaOutputMetricLogger here.
        enqueueOnActivatedScope { mediaRouterRepository.addDeviceToSession(deviceId) }
    }

    /** Removes a device from the current routing group session. */
    fun removeDeviceFromSession(deviceId: String) {
        // TODO: b/522099217 - Integrate updated MediaOutputMetricLogger here.
        enqueueOnActivatedScope { mediaRouterRepository.removeDeviceFromSession(deviceId) }
    }

    /** Stops/releases the active media routing session. */
    fun releaseSession() {
        enqueueOnActivatedScope {
            if (
                mediaRouterRepository.getSessionReleaseType() ==
                    RoutingSessionInfo.RELEASE_TYPE_SHARING
            ) {
                metricLogger.logInteractionStopSharing()
            } else {
                metricLogger.logInteractionStopCasting()
            }
            mediaRouterRepository.releaseSession()
        }
    }

    private fun createUiMetadata(
        metadata: MediaMetadata?,
        isStopped: Boolean,
        notificationIcons: NotificationIcons?,
    ): UiMediaMetadata? {
        if (metadata == null) return null

        val albumArtIcon =
            if (metadata.albumArt != null) {
                metadata.albumArt.toDrawable(context.resources).asIcon()
            } else {
                convertToSysUiIcon(notificationIcons?.largeIcon)
            }

        return UiMediaMetadata(
            title = metadata.title,
            subtitle = metadata.subtitle,
            albumArt = albumArtIcon,
            appIcon = getAppIcon(notificationIcons),
            isStopped = isStopped,
        )
    }

    private fun getIconBitmap(icon: SysUiIcon?): Bitmap? {
        if (icon !is SysUiIcon.Loaded || icon.resId != null) return null
        val drawable = icon.drawable
        return if (drawable is BitmapDrawable) {
            drawable.bitmap
        } else {
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 1
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 1
            drawable.toBitmap(width, height)
        }
    }

    private fun getWallpaperColors(bitmap: Bitmap?): WallpaperColors? =
        if (bitmap == null || useSystemColors) null else WallpaperColors.fromBitmap(bitmap)

    private fun getAppIcon(notificationIcons: NotificationIcons?): SysUiIcon? {
        val frameworkIcon = notificationIcons?.smallIcon ?: getAppSourceIconFromPackage()
        return convertToSysUiIcon(frameworkIcon)
    }

    private fun getAppSourceIconFromPackage(): Icon? {
        if (packageName.isNullOrEmpty()) return null
        return try {
            val resId =
                context
                    .createContextAsUser(userHandle, /* flags= */ 0)
                    .packageManager
                    .getApplicationInfo(packageName, /* flags= */ 0)
                    .icon

            if (resId != 0) {
                Icon.createWithResource(packageName, resId)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load app source icon for $packageName", e)
            null
        }
    }

    private fun convertToSysUiIcon(icon: Icon?): SysUiIcon? {
        if (icon == null) return null
        // Only load drawables for safe icon types (bitmap, adaptive bitmap, resource) to avoid
        // loading unsafe content (e.g. URI-based icons) which may cause crashes or security issues.
        val isSafe =
            icon.type == Icon.TYPE_BITMAP ||
                icon.type == Icon.TYPE_ADAPTIVE_BITMAP ||
                icon.type == Icon.TYPE_RESOURCE
        if (!isSafe) return null

        return icon
            .loadDrawable(context)
            ?.asIcon(
                resId = icon.takeIf { it.type == Icon.TYPE_RESOURCE }?.resId,
                resPackage = icon.takeIf { it.type == Icon.TYPE_RESOURCE }?.resPackage,
            )
    }

    /** Selects a device for input routing by its unique ID. */
    fun selectDeviceById(deviceId: String) {
        inputDeviceRepository?.selectDeviceById(deviceId)
    }

    private fun launchBluetoothPairing() {
        metricLogger.logInteractionConnectNewDevice()
        enqueueOnActivatedScope {
            val intent = mediaNavigationRepository.getBluetoothSettingsIntent()
            activityStarter.startActivity(intent, /* dismissShade= */ true)
        }
    }

    private fun launchAudioSharing() {
        metricLogger.logInteractionShareAudio()
        val intent = mediaNavigationRepository.getAudioSharingIntent()
        activityStarter.startActivity(intent, /* dismissShade= */ true)
    }

    private fun createAudioSharingButton(
        inAudioSharing: Boolean,
        isBroadcastAssistantDeviceConnected: Boolean,
    ): QuickAccessShelfButton? {
        return if (inAudioSharing) {
            QuickAccessShelfButton(
                action = QuickAccessAction.AUDIO_SHARING,
                titleRes = R.string.media_output_dialog_button_sharing_audio,
                iconRes = SettingslibR.drawable.ic_bt_le_audio_sharing,
                isActivated = true,
            )
        } else if (isBroadcastAssistantDeviceConnected) {
            QuickAccessShelfButton(
                action = QuickAccessAction.AUDIO_SHARING,
                titleRes = R.string.media_output_dialog_button_share_audio,
                iconRes = SettingslibR.drawable.ic_bt_le_audio_sharing,
                isActivated = false,
            )
        } else {
            null
        }
    }

    private fun createConnectDeviceButton(routerState: MediaRouterState): QuickAccessShelfButton? {
        val isRemote = routerState.currentConnectedDevice?.isRemote == true
        val hasGroupPlayback = routerState.deviceList.filter { it.isSelected }.size > 1
        return if (!isRemote && !hasGroupPlayback) {
            QuickAccessShelfButton(
                action = QuickAccessAction.CONNECT_DEVICE,
                titleRes = R.string.media_output_dialog_button_connect_device,
                iconRes = R.drawable.ic_add,
                isActivated = false,
            )
        } else {
            null
        }
    }

    /** Handles click events for the quick access shelf buttons. */
    fun onQuickAccessButtonClick(action: QuickAccessAction) {
        when (action) {
            QuickAccessAction.CONNECT_DEVICE -> launchBluetoothPairing()
            QuickAccessAction.AUDIO_SHARING -> launchAudioSharing()
        }
    }

    companion object {
        private const val TAG = "MediaOutputViewModel"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
        private const val MAX_SUGGESTED_COUNT = 2
        /** Grace period (2 seconds) after opening the dialog where list items can be rearranged. */
        private const val LIST_CHANGE_ALLOWED_TIMEOUT_MS: Long = 2000
        private const val USE_SYSTEM_COLORS = "use_system_colors"
    }
}
