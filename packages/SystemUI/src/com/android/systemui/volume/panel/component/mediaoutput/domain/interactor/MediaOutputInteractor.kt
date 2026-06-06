/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.volume.panel.component.mediaoutput.domain.interactor

import android.content.pm.PackageManager
import android.media.VolumeProvider
import android.media.session.MediaController
import android.util.Log
import com.android.settingslib.media.MediaDevice
import com.android.settingslib.volume.data.repository.LocalMediaRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.data.repository.MediaControllerRepository
import com.android.systemui.volume.panel.component.mediaoutput.data.repository.LocalMediaRepositoryFactory
import com.android.systemui.volume.panel.component.mediaoutput.domain.model.MediaDeviceSessions
import com.android.systemui.volume.panel.component.mediaoutput.domain.model.PreloadedMediaController
import com.android.systemui.volume.panel.component.mediaoutput.domain.model.PreloadedMediaController.Companion.preload
import com.android.systemui.volume.panel.component.mediaoutput.shared.model.MediaDeviceSession
import com.android.systemui.volume.shared.VolumeLogger
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

/** Provides observable models about the current media session state. */
@SysUISingleton
class MediaOutputInteractor
@Inject
constructor(
    private val localMediaRepositoryFactory: LocalMediaRepositoryFactory,
    private val packageManager: PackageManager,
    @param:Application private val coroutineScope: CoroutineScope,
    @param:Background private val backgroundCoroutineContext: CoroutineContext,
    mediaControllerRepository: MediaControllerRepository,
    private val mediaControllerInteractor: MediaControllerInteractor,
    private val logger: VolumeLogger,
) {

    private val activeMediaControllers: StateFlow<MediaControllers> =
        mediaControllerRepository.activeSessions
            .flatMapLatest { activeSessions: List<MediaController> ->
                val resolvedActiveSessions: List<Flow<PreloadedMediaController>> =
                    activeSessions.map { activeSession ->
                        activeSession.stateChanges().map { controller ->
                            controller.preload(backgroundCoroutineContext)
                        }
                    }
                combine(resolvedActiveSessions) { it.asList() }
            }
            .onEach { logger.onMediaSessionsChanged(it) }
            .map { activeSessions: Iterable<PreloadedMediaController> ->
                getMediaControllers(activeSessions)
            }
            .stateIn(coroutineScope, SharingStarted.Eagerly, MediaControllers(null, null))

    /** [MediaDeviceSessions] that contains currently active sessions. */
    val activeMediaDeviceSessions: StateFlow<MediaDeviceSessions> =
        activeMediaControllers
            .map {
                MediaDeviceSessions(
                    local = it.local?.mediaDeviceSession(isRemote = false),
                    remote = it.remote?.mediaDeviceSession(isRemote = true),
                )
            }
            .onEach { logger.onDefaultActiveMediaSessionChanged(it.default) }
            .stateIn(coroutineScope, SharingStarted.Eagerly, MediaDeviceSessions(null, null))

    private val localMediaRepository: Flow<LocalMediaRepository> =
        activeMediaDeviceSessions
            .map { it.default?.packageName }
            .distinctUntilChanged()
            .transformLatest {
                coroutineScope { emit(localMediaRepositoryFactory.create(it, this)) }
            }
            .flowOn(backgroundCoroutineContext)

    /** Currently connected [MediaDevice]. */
    val currentConnectedDevice: Flow<MediaDevice?> =
        localMediaRepository.flatMapLatest { it.currentConnectedDevice }.distinctUntilChanged()

    /** Finds local and remote media controllers. */
    private fun getMediaControllers(
        controllers: Iterable<PreloadedMediaController>
    ): MediaControllers {
        var localController: PreloadedMediaController? = null
        var remoteController: PreloadedMediaController? = null
        val remoteMediaSessions: MutableSet<String> = mutableSetOf()
        for (controller in controllers) {
            val playbackInfo: MediaController.PlaybackInfo = controller.playbackInfo
            when (playbackInfo.playbackType) {
                MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE -> {
                    // MediaController can't be local if there is a remote one for the same
                    // package
                    if (localController?.packageName.equals(controller.packageName)) {
                        localController = null
                    }
                    if (!remoteMediaSessions.contains(controller.packageName)) {
                        remoteMediaSessions.add(controller.packageName)
                        remoteController = chooseController(remoteController, controller)
                    }
                }
                MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL -> {
                    if (controller.packageName in remoteMediaSessions) continue
                    localController = chooseController(localController, controller)
                }
            }
        }
        return MediaControllers(local = localController, remote = remoteController)
    }

    private fun chooseController(
        currentController: PreloadedMediaController?,
        newController: PreloadedMediaController,
    ): PreloadedMediaController {
        if (currentController == null) {
            return newController
        }
        val isNewControllerActive = newController.playbackState?.isActive == true
        val isCurrentControllerActive = currentController.playbackState?.isActive == true
        if (isNewControllerActive && !isCurrentControllerActive) {
            return newController
        }
        return currentController
    }

    private suspend fun PreloadedMediaController.mediaDeviceSession(
        isRemote: Boolean
    ): MediaDeviceSession? {
        return withContext(backgroundCoroutineContext) {
            val applicationLabel =
                try {
                    packageManager
                        .getApplicationInfo(
                            packageName,
                            PackageManager.MATCH_DISABLED_COMPONENTS or
                                PackageManager.MATCH_ANY_USER,
                        )
                        .loadLabel(packageManager)
                } catch (_: PackageManager.NameNotFoundException) {
                    Log.e(TAG, "Unable to find info for package: $packageName")
                    null
                } ?: return@withContext null
            MediaDeviceSession(
                packageName = packageName,
                sessionToken = sessionToken,
                canAdjustVolume = playbackInfo.volumeControl != VolumeProvider.VOLUME_CONTROL_FIXED,
                appLabel = applicationLabel,
                isRemote = isRemote,
                playbackState = playbackState,
            )
        }
    }

    private fun MediaController.stateChanges(): Flow<MediaController> {
        return mediaControllerInteractor
            .stateChanges(this)
            .map { this }
            .onStart { emit(this@stateChanges) }
    }

    private data class MediaControllers(
        val local: PreloadedMediaController?,
        val remote: PreloadedMediaController?,
    )

    private companion object {
        const val TAG = "MediaOutputInteractor"
    }
}
