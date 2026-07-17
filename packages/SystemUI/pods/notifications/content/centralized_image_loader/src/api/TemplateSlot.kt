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

/** Represents the target visual slot in notification layout templates. */
enum class TemplateSlot {
    LeftIcon,
    RightIcon,
    ConversationIcon,
    BigPicture,
    SenderAvatar,
    MessagingImage,
    FacePileTop,
    FacePileBottom;

    companion object {
        /**
         * Resolves the [TemplateSlot] for a given [android.view.View] based on its ID or class
         * name. Throws [IllegalArgumentException] if the view cannot be resolved to any slot.
         */
        @JvmStatic
        fun resolve(view: android.view.View): TemplateSlot {
            return when (view.id) {
                com.android.internal.R.id.icon -> LeftIcon
                com.android.internal.R.id.right_icon -> RightIcon
                com.android.internal.R.id.conversation_icon -> ConversationIcon
                com.android.internal.R.id.big_picture -> BigPicture
                com.android.internal.R.id.message_icon -> SenderAvatar
                com.android.internal.R.id.message_text -> MessagingImage
                com.android.internal.R.id.conversation_face_pile_top -> FacePileTop
                com.android.internal.R.id.conversation_face_pile_bottom -> FacePileBottom
                else -> {
                    val idName =
                        try {
                            view.resources.getResourceName(view.id)
                        } catch (e: Exception) {
                            "unknown_id"
                        }
                    throw IllegalArgumentException(
                        "Unknown template slot for view id: ${view.id} ($idName) in view: $view"
                    )
                }
            }
        }
    }
}
