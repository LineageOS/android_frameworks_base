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

package com.android.systemui.notifications.visualalerts.briefs.domain.model

import com.android.systemui.notifications.content.shared.model.NotificationBriefContentModel
import com.android.systemui.notifications.data.repository.ActiveNotificationsStore

/** The content needed to render a notification brief. */
data class NotificationBriefModel(
    /** Notification content needed for the brief. */
    val model: NotificationBriefContentModel,
    /**
     * Unique key associated with this notification inside
     * [ActiveNotificationListRepository][com.android.systemui.notifications.data.repository.ActiveNotificationListRepository].
     */
    val key: ActiveNotificationsStore.Key.Individual,
)
