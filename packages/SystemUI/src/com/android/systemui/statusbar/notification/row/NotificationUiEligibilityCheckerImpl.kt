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

package com.android.systemui.statusbar.notification.row

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.android.systemui.statusbar.notification.collection.coordinator.shared.AutomationNotificationUi
import javax.inject.Inject

open class NotificationUiEligibilityCheckerImpl @Inject constructor() :
    NotificationUiEligibilityChecker {

    override fun eligibleForAnimatedBackgroundUi(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        if (!AutomationNotificationUi.isEnabled) {
            return false
        }
        if (
            (notification.flags and Notification.FLAG_COMPUTER_CONTROL) !=
                Notification.FLAG_COMPUTER_CONTROL
        ) {
            return false
        }
        return true
    }
}
