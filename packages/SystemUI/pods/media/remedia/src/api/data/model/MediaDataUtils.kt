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

package com.android.systemui.media.remedia.data.model

import android.media.session.PlaybackState

object MediaDataUtils {
    private val PAUSED_MEDIA_STATES = setOf(
        PlaybackState.STATE_NONE,
        PlaybackState.STATE_STOPPED,
        PlaybackState.STATE_PAUSED,
        PlaybackState.STATE_ERROR
    )

    private val CONNECTING_MEDIA_STATES = setOf(
        PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_BUFFERING
    )

    @JvmStatic
    fun isPlayingState(state: Int): Boolean {
        return state !in PAUSED_MEDIA_STATES && state !in CONNECTING_MEDIA_STATES
    }

    @JvmStatic
    fun isConnectingState(state: Int): Boolean {
        return state in CONNECTING_MEDIA_STATES
    }
}
