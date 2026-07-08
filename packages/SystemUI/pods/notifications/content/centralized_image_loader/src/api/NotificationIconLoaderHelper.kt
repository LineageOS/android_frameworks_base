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

import android.graphics.drawable.Icon
import com.android.internal.widget.NotificationIconManager

/**
 * Helper to update icon drawable through [NotificationIconManager] if active. Returns true if the
 * update was handled by the manager, false otherwise.
 */
fun setImageIconHelper(view: CentralizedNotificationDrawableConsumer, icon: Icon?): Boolean {
    val manager = view.getIconManager()
    if (manager != null) {
        manager.updateIcon(view, icon).run()
        return true
    }
    return false
}

/**
 * Helper to get a [Runnable] to update icon drawable asynchronously through
 * [NotificationIconManager] if active. Returns null if manager is not active.
 */
fun setImageIconAsyncHelper(view: CentralizedNotificationDrawableConsumer, icon: Icon?): Runnable? {
    val manager = view.getIconManager()
    if (manager != null) {
        return manager.updateIcon(view, icon)
    }
    return null
}
