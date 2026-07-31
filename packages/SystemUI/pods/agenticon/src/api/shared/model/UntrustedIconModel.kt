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

package com.android.systemui.agenticon.shared.model

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.util.Log
import com.android.systemui.graphics.ImageLoader
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/** Represents an icon coming from an untrusted package. */
data class UntrustedIconModel(
    val icon: Icon,
    val contentDescription: String?,
    val appPackageName: String,
) {

    /**
     * Load the [icon] on the [coroutineContext]. Will use the [appPackageName] to load the icon,
     * and will return null if no [appPackageName] is set or if the icon could not be loaded.
     */
    suspend fun loadDrawable(
        context: Context,
        imageLoader: ImageLoader,
        coroutineContext: CoroutineContext,
        dimensions: ImageLoaderDimensions,
        allocator: Int = ImageDecoder.ALLOCATOR_DEFAULT,
    ): Drawable? {
        return withContext(coroutineContext) {
            try {
                if (appPackageName.isEmpty()) {
                    null
                } else {
                    // TODO: b/514310130 - Use `createPackageContextAsUser` to ensure the icon can
                    // be loaded for other users.
                    imageLoader.loadDrawable(
                        icon,
                        context.createPackageContext(appPackageName, /* flags= */ 0),
                        maxWidth = dimensions.widthPx,
                        maxHeight = dimensions.heightPx,
                        allocator = allocator,
                    )
                }
            } catch (e: Exception) {
                // TODO(b/514311839): Should this log to a logbuffer or stay in logcat?
                Log.e("AgentIcon", "Failed to load drawable", e)
                return@withContext null
            }
        }
    }
}
