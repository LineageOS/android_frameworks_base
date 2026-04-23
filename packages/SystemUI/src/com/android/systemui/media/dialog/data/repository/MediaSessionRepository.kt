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
import com.android.media.flags.Flags.fixOutputSwitcherMultiuserSupport
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.media.controls.util.MediaControllerFactory
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.settings.UserTracker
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
    private val userTracker: UserTracker,
    private val mediaControllerFactory: MediaControllerFactory,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundHandler: Handler,
) {

    /**
     * Gets a [Flow] of [MediaMetadata] for a given media session.
     *
     * @param packageName The package name of the media session.
     * @param token The [MediaSession.Token] of the media session. If provided, it will be used to
     *   create the [MediaController].
     * @param userHandle The [UserHandle] of the user associated with the media session.
     * @return A [Flow] emitting [MediaMetadata] updates.
     */
    fun getMediaSessionState(
        packageName: String?,
        token: MediaSession.Token?,
        userHandle: UserHandle?,
    ): Flow<MediaMetadata?> =
        callbackFlow {
                val controller = getMediaController(packageName, token, userHandle)
                if (controller == null) {
                    if (DEBUG)
                        Log.d(TAG, "Could not find an active controller. Emitting empty state.")
                    trySend(null)
                    close()
                    return@callbackFlow
                }

                var cachedMetadata = controller.metadata
                var cachedPlaybackState = controller.playbackState

                fun sendCombinedState() {
                    val description = cachedMetadata?.description
                    val title = description?.title
                    val subtitle = description?.subtitle
                    val albumArt = description?.iconBitmap
                    val isPlaying = cachedPlaybackState?.state == PlaybackState.STATE_PLAYING

                    trySend(
                        MediaMetadata(
                            title = title,
                            subtitle = subtitle,
                            albumArt = albumArt,
                            isPlaying = isPlaying,
                        )
                    )
                }

                sendCombinedState()

                val callback =
                    object : MediaController.Callback() {
                        override fun onMetadataChanged(metadata: android.media.MediaMetadata?) {
                            if (DEBUG) Log.d(TAG, "onMetadataChanged")
                            cachedMetadata = metadata
                            sendCombinedState()
                        }

                        override fun onPlaybackStateChanged(state: PlaybackState?) {
                            if (cachedPlaybackState?.state == state?.state) return
                            if (DEBUG) Log.d(TAG, "onPlaybackStateChanged: ${state?.state}")
                            cachedPlaybackState = state
                            sendCombinedState()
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
        userHandle: UserHandle?,
    ): MediaController? {
        if (token != null) {
            return mediaControllerFactory.create(token)
        }
        if (packageName.isNullOrEmpty()) {
            return null
        }
        val targetUserHandle =
            if (fixOutputSwitcherMultiuserSupport() && userHandle != null) {
                userHandle
            } else {
                userTracker.userHandle
            }
        return mediaSessionManager
            .getActiveSessionsForUser(/* notificationListener= */ null, targetUserHandle)
            .firstOrNull { it.packageName == packageName }
    }

    companion object {
        private const val TAG = "MediaSessionRepository"
        private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
    }
}
