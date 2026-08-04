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

package com.android.systemui.notifications.visualalerts.briefs.domain

import android.app.Notification
import androidx.annotation.WorkerThread
import com.android.systemui.notifications.content.shared.model.NotificationBriefContentModel
import com.android.systemui.notifications.shared.ImageModel
import com.android.systemui.notifications.shared.ImageModelProvider
import com.android.systemui.notifications.shared.ImageModelProvider.ImageSizeClass.SmallSquare
import com.android.systemui.notifications.util.extensions.text
import com.android.systemui.notifications.util.extensions.title
import com.android.systemui.notifications.visualalerts.briefs.shared.NotificationBriefs
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import javax.inject.Inject

class NotificationBriefContentExtractor @Inject constructor() {
    @WorkerThread
    fun extractContent(
        entry: NotificationEntry,
        imageModelProvider: ImageModelProvider,
    ): NotificationBriefContentModel? {
        if (NotificationBriefs.isUnexpectedlyInLegacyMode()) {
            return null
        }
        val notification =
            requireNotNull(entry.sbn.notification) {
                "Notification should not be null for entry ${entry.key}"
            }
        return NotificationBriefContentModel(
            title = notification.title(expanded = false),
            // TODO(492209301): Currently always empty for Metric Style notifs
            text = notification.text(false),
            icon = notification.smallIcon(imageModelProvider),
        )
    }
}

private fun Notification.smallIcon(imageModelProvider: ImageModelProvider): ImageModel? =
    imageModelProvider.getImageModel(smallIcon, SmallSquare)
