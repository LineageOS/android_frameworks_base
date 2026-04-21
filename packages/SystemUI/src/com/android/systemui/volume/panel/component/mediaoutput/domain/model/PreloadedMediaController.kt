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

package com.android.systemui.volume.panel.component.mediaoutput.domain.model

import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/**
 * [MediaController] proxies most of the methods over the binder, which degrade the performance when
 * done on the main thread. Is a preloaded static [MediaController] mirror, that has all the data in
 * the fields.
 */
data class PreloadedMediaController(
    val packageName: String,
    val sessionToken: MediaSession.Token,
    val playbackInfo: MediaController.PlaybackInfo,
    val playbackState: PlaybackState?,
) {

    companion object {

        suspend fun MediaController.preload(
            bgCoroutineContext: CoroutineContext
        ): PreloadedMediaController {
            return withContext(bgCoroutineContext) {
                PreloadedMediaController(
                    packageName = packageName,
                    sessionToken = sessionToken,
                    playbackInfo = playbackInfo,
                    playbackState = playbackState,
                )
            }
        }
    }
}
