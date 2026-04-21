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

package com.android.systemui.media.dialog.data.model

import android.graphics.Bitmap

/** Data of the currently playing media. */
data class MediaMetadata(
    /** Title of the media used as a header title, usually song title. */
    val title: CharSequence?,
    /** Secondary text used as a header subtitle, usually artist or album name. */
    val subtitle: CharSequence?,
    /** Optional thumbnail of the album to be displayed. */
    val albumArt: Bitmap?,
    /** Media playing state. True if the media is currently playing */
    val isPlaying: Boolean,
)
