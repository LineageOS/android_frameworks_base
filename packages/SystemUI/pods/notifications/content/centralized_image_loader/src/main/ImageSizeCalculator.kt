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

package com.android.systemui.notifications.content.centralizedimageloader

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.util.Size
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import javax.inject.Inject

class ImageSizeCalculator @Inject constructor(@Application private val context: Context) {

    private val cache = mutableMapOf<Pair<TemplateSlot, CellState>, Size>()

    init {
        context.registerComponentCallbacks(
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    synchronized(cache) { cache.clear() }
                }

                override fun onLowMemory() {}
            }
        )
    }

    /**
     * Resolves the target size for loading and downsampling based on the TemplateSlot and active
     * CellState.
     */
    fun getPixelSize(slot: TemplateSlot, template: CellState): Size {
        val key = Pair(slot, template)
        synchronized(cache) {
            cache[key]?.let {
                return it
            }
        }

        var width = 0
        var height = 0

        when (slot) {
            TemplateSlot.LeftIcon -> {
                when (template) {
                    CellState.CompactHeadsUp -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen.notification_compact_icon_circle_size
                            )
                        width = size
                        height = size
                    }
                    else -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen.notification_small_icon_size
                            )
                        width = size
                        height = size
                    }
                }
            }
            TemplateSlot.RightIcon -> {
                width =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.notification_large_icon_width
                    )
                height =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.notification_large_icon_height
                    )
            }
            TemplateSlot.ConversationIcon -> {
                when (template) {
                    CellState.CompactHeadsUp -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen.notification_compact_icon_circle_size
                            )
                        width = size
                        height = size
                    }
                    CellState.SingleLine -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                R.dimen.notification_single_line_avatar_size
                            )
                        width = size
                        height = size
                    }
                    else -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen.notification_icon_circle_size
                            )
                        width = size
                        height = size
                    }
                }
            }
            TemplateSlot.BigPicture -> {
                width =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.notification_big_picture_max_width
                    )
                height =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.notification_big_picture_max_height
                    )
            }
            TemplateSlot.SenderAvatar -> {
                val size =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.notification_icon_circle_size
                    )
                width = size
                height = size
            }
            TemplateSlot.MessagingImage -> {
                width = 0
                height =
                    context.resources.getDimensionPixelSize(
                        com.android.internal.R.dimen.messaging_image_max_height
                    )
            }
            TemplateSlot.FacePileTop,
            TemplateSlot.FacePileBottom -> {
                when (template) {
                    CellState.CompactHeadsUp -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen
                                    .conversation_compact_face_pile_avatar_size
                            )
                        width = size
                        height = size
                    }
                    CellState.SingleLine -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                R.dimen.notification_single_line_face_pile_avatar_size
                            )
                        width = size
                        height = size
                    }
                    else -> {
                        val size =
                            context.resources.getDimensionPixelSize(
                                com.android.internal.R.dimen.notification_face_pile_avatar_size
                            )
                        width = size
                        height = size
                    }
                }
            }
        }

        val size = Size(width, height)
        synchronized(cache) { cache[key] = size }
        return size
    }
}
