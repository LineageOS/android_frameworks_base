/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.promoted.shared.model

import android.app.Notification
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModel
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModels

class PromotedNotificationContentBuilder(val key: String) {
    private val sharedBuilder = PromotedNotificationContentModel.Builder(key)

    fun applyToShared(
        block: PromotedNotificationContentModel.Builder.() -> Unit
    ): PromotedNotificationContentBuilder {
        sharedBuilder.apply(block)
        return this
    }

    fun build(): PromotedNotificationContentModels {
        if (sharedBuilder.compactContent == null) {
            // PromotedNotificationContentModel MUST have a CompactContent, but many tests aren't
            // interested in that path, so provide a default here if nothing was specified.
            sharedBuilder.compactContent =
                Notification.ResolvedBasicCompactContent(
                    Notification.ResolvedCompactIcon(
                        Notification.ResolvedCompactIcon.SOURCE_SMALL_ICON,
                        null,
                    ),
                    /* text= */ null,
                    Notification.SEMANTIC_STYLE_UNSPECIFIED,
                )
        }

        val sharedModel = sharedBuilder.build()
        return PromotedNotificationContentModels(sharedModel, sharedModel)
    }
}
