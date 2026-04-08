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
import android.app.notificationManager
import android.app.people.IPeopleManager
import android.app.people.mockIPeopleManager
import android.content.ContentResolver
import android.content.Context
import android.content.applicationContext
import android.content.mockContentResolver
import android.os.UserManager
import android.os.userManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.kosmos.Kosmos

val Kosmos.fakePerUserServicesRepository by Kosmos.Fixture { FakePerUserServicesRepository(this) }

class FakePerUserServicesRepository(kosmos: Kosmos) : PerUserServicesRepository {
    override var contentResolver: ContentResolver by mutableStateOf(kosmos.mockContentResolver)

    override var currentUserContext: Context by mutableStateOf(kosmos.applicationContext)

    override var notificationManager: NotificationManager by
        mutableStateOf(kosmos.notificationManager)

    override var peopleManager: IPeopleManager? by mutableStateOf(kosmos.mockIPeopleManager)

    override val userManager: UserManager? by mutableStateOf(kosmos.userManager)
}
