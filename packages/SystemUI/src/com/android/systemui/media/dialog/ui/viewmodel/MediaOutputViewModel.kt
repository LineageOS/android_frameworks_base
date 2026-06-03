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

import android.content.Context
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.UserHandle
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.media.dialog.data.model.NotificationIcons
import com.android.systemui.media.dialog.data.repository.InputDeviceRepository
import com.android.systemui.media.dialog.data.repository.MediaNotificationRepository
import com.android.systemui.media.dialog.data.repository.MediaSessionRepository
import com.android.systemui.media.dialog.ui.model.DialogColorScheme
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.media.dialog.ui.model.MediaOutputUiState
import com.android.systemui.media.dialog.ui.model.StopActionState
import com.android.systemui.media.dialog.ui.model.UiMediaMetadata
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/**
 * ViewModel for the Media Output Switcher.
 *
 * Coordinates data from various media repositories and exposes a unified UI state for Compose. This
 * class is designed to be expanded with additional repositories (Router, Input, Nearby, etc.) in
 * future iterations.
 */
class MediaOutputViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    @Assisted private val packageName: String?,
    @Assisted private val token: MediaSession.Token?,
    @Assisted private val userHandle: UserHandle,
    mediaSessionRepository: MediaSessionRepository,
    mediaNotificationRepository: MediaNotificationRepository,
    inputDeviceRepositoryFactory: InputDeviceRepository.Factory,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private val inputDeviceRepository: InputDeviceRepository =
        inputDeviceRepositoryFactory.create(viewModelScope, packageName, token, userHandle)

    @AssistedFactory
    interface Factory {
        fun create(
            packageName: String?,
            token: MediaSession.Token?,
            userHandle: UserHandle,
        ): MediaOutputViewModel
    }

    /**
     * The unified UI state for the Media Output dialog. Driven reactively by combining the active
     * MediaSession state (metadata, playback status) and corresponding Notification icon updates.
     */
    val uiStateFlow: StateFlow<MediaOutputUiState> =
        combine(
                mediaSessionRepository.getMediaSessionState(packageName, token, userHandle),
                mediaNotificationRepository.getNotificationIconsFlow(packageName, userHandle),
                inputDeviceRepository.inputDeviceFlow,
            ) { sessionState, notificationIcons, inputDevices ->
                createUiState(
                    sessionState.metadata,
                    sessionState.isStopped,
                    notificationIcons,
                    inputDevices,
                )
            }
            .flowOn(backgroundDispatcher)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(),
                initialValue = createInitialState(),
            )

    private fun createUiState(
        metadata: MediaMetadata?,
        isStopped: Boolean,
        notificationIcons: NotificationIcons?,
        inputDevices: List<MediaDeviceModel>,
    ): MediaOutputUiState {
        return MediaOutputUiState(
            metadata = mapToUiMetadata(metadata, notificationIcons),
            colorScheme = createDialogColorScheme(),
            mediaItemList = mapToMediaItemList(inputDevices),
            quickAccessShelfButtonList = emptyList(),
            stopActionState = StopActionState.HiddenStopAction,
            isStopped = isStopped,
        )
    }

    private fun mapToMediaItemList(inputDevices: List<MediaDeviceModel>): List<MediaItem> =
        inputDevices.map { model ->
            MediaItem.DeviceMediaItem(
                id = model.id,
                title = model.name,
                icon = model.icon,
                isSelectable = model.isSelectable,
                isSelected = model.isSelected,
                isConnected = model.state == MediaDeviceState.STATE_CONNECTED,
            )
        }

    private fun createInitialState(): MediaOutputUiState {
        return MediaOutputUiState(
            metadata = null,
            colorScheme = createDialogColorScheme(),
            mediaItemList = emptyList(),
            quickAccessShelfButtonList = emptyList(),
            stopActionState = StopActionState.HiddenStopAction,
            isStopped = false,
        )
    }

    private fun mapToUiMetadata(
        metadata: MediaMetadata?,
        notificationIcons: NotificationIcons?,
    ): UiMediaMetadata? {
        if (metadata == null) return null

        // TODO: b/517346596 - Explore applying corner radius via Compose (Modifier.clip or
        // graphicsLayer) in the View layer to ensure resolution-independent, hardware-accelerated
        // rounded corners.
        val albumArt: Icon? =
            metadata.albumArt?.let { bitmap -> Icon.createWithBitmap(bitmap) }
                ?: notificationIcons?.largeIcon

        return UiMediaMetadata(
            title = metadata.title,
            subtitle = metadata.subtitle,
            albumArt = albumArt,
            appIcon = getAppIcon(notificationIcons),
        )
    }

    private fun createDialogColorScheme(): DialogColorScheme {
        // This would eventually use MediaOutputColorScheme.fromSystemColors(context)
        return DialogColorScheme(
            primary = 0,
            onPrimary = 0,
            secondary = 0,
            secondaryContainer = 0,
            surfaceContainer = 0,
            surfaceContainerHigh = 0,
            onSurface = 0,
            onSurfaceVariant = 0,
            outline = 0,
            outlineVariant = 0,
        )
    }

    private fun getAppIcon(notificationIcons: NotificationIcons?): Icon? {
        return notificationIcons?.smallIcon ?: getAppSourceIconFromPackage()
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

    /** Selects a device for input routing by its unique ID. */
    fun selectDeviceById(deviceId: String) {
        inputDeviceRepository.selectDeviceById(deviceId)
    }

    companion object {
        private const val TAG = "MediaOutputViewModel"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
    }
}
