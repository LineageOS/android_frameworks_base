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

package com.android.systemui.notifications.content.ui.viewmodel

import android.content.Context
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import com.android.internal.widget.ImageResolver
import com.android.internal.widget.LocalImageResolver
import javax.inject.Inject

/** A wrapper around [LocalImageResolver] that implements [ImageResolver]. */
class SimpleImageResolver @Inject constructor(private val context: Context) : ImageResolver {
    override fun loadImage(uri: Uri): Drawable? {
        return try {
            LocalImageResolver.resolveImage(uri, context)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load image from URI: $uri", e)
            null
        }
    }

    companion object {
        private const val TAG = "SimpleImageResolver"
    }
}
