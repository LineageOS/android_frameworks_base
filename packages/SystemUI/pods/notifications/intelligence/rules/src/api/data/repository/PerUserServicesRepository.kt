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

package com.android.systemui.notifications.intelligence.rules.data.repository

import android.app.NotificationManager
import android.app.people.IPeopleManager
import android.content.ContentResolver
import android.content.Context
import android.os.UserManager

/**
 * A repository that will update service references anytime the user changes.
 *
 * This is needed because [NotificationRulesActivity] is always launched in user 0, but it needs to
 * fetch values on a per-user basis.
 *
 * All notification rule-related repositories should only access data provided by this repository
 * and should never inject a system service directly. The injected services will only ever be for
 * user 0, but this repository is the correct source of truth for the current user.
 */
interface PerUserServicesRepository {
    val currentUserContext: Context
    val contentResolver: ContentResolver
    val notificationManager: NotificationManager?
    val peopleManager: IPeopleManager?
    val userManager: UserManager?
}
