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
package com.android.systemui.media.dialog.data.repository

import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.UserHandle
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.controls.util.MediaControllerFactory
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.media.dialog.data.model.MediaSessionState
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** Repository for [MediaSession] interaction logic. */
@SysUISingleton
class MediaSessionRepository
@Inject
constructor(
    private val mediaSessionManager: MediaSessionManager,
    private val mediaControllerFactory: MediaControllerFactory,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundHandler: Handler,
) {

    /**
     * Gets a [Flow] of [MediaSessionState] for a given media session.
     *
     * @param packageName The package name of the media session.
     * @param token The [MediaSession.Token] of the media session. If provided, it will be used to
     *   create the [MediaController].
     * @param userHandle The [UserHandle] of the user associated with the media session.
     * @return A [Flow] emitting [MediaSessionState] updates.
     */
    fun getMediaSessionState(
        packageName: String?,
        token: MediaSession.Token?,
        userHandle: UserHandle,
    ): Flow<MediaSessionState> =
        callbackFlow {
                val controller = getMediaController(packageName, token, userHandle)
                if (controller == null) {
                    if (DEBUG)
                        Log.d(TAG, "Could not find an active controller. Emitting empty state.")
                    trySend(MediaSessionState(metadata = null, isStopped = false))
                    close()
                    return@callbackFlow
                }

                var cachedMetadata = controller.metadata
                var cachedPlaybackState = controller.playbackState

                fun sendCombinedState(isStopped: Boolean = false) {
                    val currentMetadata = cachedMetadata
                    val metadata =
                        if (currentMetadata == null) {
                            null
                        } else {
                            val description = currentMetadata.description
                            MediaMetadata(
                                title = description.title,
                                subtitle = description.subtitle,
                                albumArt = description.iconBitmap,
                            )
                        }

                    trySend(MediaSessionState(metadata = metadata, isStopped = isStopped))
                }

                sendCombinedState(isStopped = false)

                val callback =
                    object : MediaController.Callback() {
                        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) {
                            if (DEBUG) Log.d(TAG, "onMetadataChanged")
                            cachedMetadata = metadata
                            sendCombinedState()
                        }

                        // TODO(b/517695629): Decouple UI/dialog dismissal requirements from the
                        // domain repository layer.
                        // Shift toward exposing raw domain facts (e.g. playbackState:
                        // PlaybackState,
                        // isDestroyed: Boolean) and offload the dismissal transition decision to
                        // the ViewModel.
                        override fun onPlaybackStateChanged(state: PlaybackState?) {
                            val oldState = cachedPlaybackState?.state ?: PlaybackState.STATE_NONE
                            val newState = state?.state ?: PlaybackState.STATE_STOPPED

                            if (oldState == newState) return
                            if (DEBUG) Log.d(TAG, "onPlaybackStateChanged: $newState")
                            cachedPlaybackState = state

                            val transitionedToStopped =
                                (oldState != PlaybackState.STATE_STOPPED) &&
                                    (newState == PlaybackState.STATE_STOPPED)
                            sendCombinedState(isStopped = transitionedToStopped)
                        }

                        override fun onSessionDestroyed() {
                            if (DEBUG) Log.d(TAG, "onSessionDestroyed")
                            cachedMetadata = null
                            cachedPlaybackState = null
                            sendCombinedState(isStopped = true)
                        }
                    }

                controller.registerCallback(callback, backgroundHandler)

                awaitClose {
                    if (DEBUG) Log.d(TAG, "Unregistering callback for ${controller.packageName}")
                    controller.unregisterCallback(callback)
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    private fun getMediaController(
        packageName: String?,
        token: MediaSession.Token?,
        userHandle: UserHandle,
    ): MediaController? {
        if (token != null) {
            return mediaControllerFactory.create(token)
        }
        if (packageName.isNullOrEmpty()) {
            return null
        }
        return mediaSessionManager
            .getActiveSessionsForUser(/* notificationListener= */ null, userHandle)
            .firstOrNull { it.packageName == packageName }
    }

    companion object {
        private const val TAG = "MediaSessionRepository"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
    }
}
