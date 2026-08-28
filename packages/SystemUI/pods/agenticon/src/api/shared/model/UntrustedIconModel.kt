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

import android.animation.ValueAnimator
import android.annotation.UserIdInt
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.util.Log
import com.android.systemui.graphics.ImageLoader
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

/** Represents an icon coming from an untrusted package. */
data class UntrustedIconModel(
    val icon: Icon,
    val contentDescription: String?,
    val appPackageName: String,
    @UserIdInt val userId: Int,
) {

    /**
     * Load the [icon] on the [coroutineContext]. Will use the [appPackageName] to load the icon,
     * and will return null if no [appPackageName] is set or if the icon could not be loaded.
     *
     * @param preferMonochromeIfAdaptive if the loaded drawable is [AdaptiveIconDrawable], this
     *   controls whether we load the [AdaptiveIconDrawable.getMonochrome] version or the default
     */
    suspend fun loadDrawable(
        context: Context,
        imageLoader: ImageLoader,
        coroutineContext: CoroutineContext,
        dimensions: ImageLoaderDimensions,
        preferMonochromeIfAdaptive: Boolean,
        allocator: Int = ImageDecoder.ALLOCATOR_DEFAULT,
    ): Drawable? {
        return withContext(coroutineContext) {
            try {
                if (appPackageName.isEmpty()) {
                    null
                } else {
                    val loadedDrawable =
                        imageLoader.loadDrawable(
                            icon,
                            context.createPackageContextAsUser(
                                appPackageName,
                                /* flags= */ 0,
                                UserHandle.of(userId),
                            ),
                            maxWidth = dimensions.widthPx,
                            maxHeight = dimensions.heightPx,
                            allocator = allocator,
                        )

                    if (
                        preferMonochromeIfAdaptive &&
                            loadedDrawable is AdaptiveIconDrawable &&
                            loadedDrawable.monochrome != null
                    ) {
                        loadedDrawable.monochrome
                    } else {
                        loadedDrawable
                    }
                }
            } catch (e: Exception) {
                // TODO(b/514311839): Should this log to a logbuffer or stay in logcat?
                Log.e("AgentIcon", "Failed to load drawable", e)
                return@withContext null
            }
        }
    }

    companion object {
        @JvmStatic
        val canAnimate: Boolean
            get() = ValueAnimator.areAnimatorsEnabled()
    }
}
