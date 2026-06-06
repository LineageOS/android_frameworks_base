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

package com.android.systemui.notifications.shared

import android.graphics.drawable.Drawable
import java.util.Date

/** The result of attempting to load an image. */
sealed interface ImageResult {
    /** Indicates a null result from the image loading process, with a reason for debugging */
    data class Empty(val reason: String, val time: Date = Date()) : ImageResult

    /** Stores the drawable result of loading an image */
    data class Image(val drawable: Drawable) : ImageResult
}
