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

package com.android.systemui.notifications.content.icon

import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.annotation.WorkerThread

/**
 * A provider used to cache and fetch information about which icon should be displayed by
 * notifications.
 */
public interface NotificationIconStyleProvider {
    /**
     * Determines whether the [notification] should display the app icon instead of the small icon.
     * This can result in a binder call, and therefore should only be called from the background.
     */
    @WorkerThread
    public fun shouldShowAppIcon(notification: StatusBarNotification, context: Context): Boolean

    /**
     * Mark all the entries in the cache that are NOT in [wantedPackages] to be cleared. If they're
     * still not needed on the next call of this method (made after a timeout of 1s, in case they
     * happen more frequently than that), they will be purged. This can be done from any thread.
     */
    public fun purgeCache(wantedPackages: Collection<String>)
}
