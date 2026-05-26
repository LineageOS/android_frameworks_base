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

/**
 * Represents the combined state of a media session.
 *
 * This wrapper bundles the session's active metadata and a dismissal signal together. It is
 * designed to handle nullable metadata states (e.g. during session termination) while safely
 * propagating the close event to the UI.
 */
data class MediaSessionState(
    /**
     * The active media session [metadata]. Can be null if the session has been terminated or does
     * not exist.
     */
    val metadata: MediaMetadata?,
    /** True if the tracking media session is stopped or terminated. */
    val isStopped: Boolean,
)
