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

/**
 * Contextual metadata resolved during layout inflation that is used by [CentralizedImageLoader] to
 * load, resize, and style notification drawables.
 *
 * @property notificationKey The unique key identifying the notification.
 * @property cellState The visual state of the notification row template (e.g. Collapsed, Expanded).
 * @property redactionState The privacy/redaction state of the notification (e.g. Public, Private).
 * @property templateSlot The specific layout slot where this view is placed (e.g. RightIcon,
 *   LeftIcon).
 */
data class ImageLocation(
    val notificationKey: String,
    val cellState: CellState,
    val redactionState: RedactionState,
    val templateSlot: TemplateSlot,
) {
    companion object {
        val DEFAULT =
            ImageLocation(
                notificationKey = "",
                cellState = CellState.Collapsed,
                redactionState = RedactionState.UnredactedPrivate,
                templateSlot = TemplateSlot.LeftIcon,
            )
    }
}
