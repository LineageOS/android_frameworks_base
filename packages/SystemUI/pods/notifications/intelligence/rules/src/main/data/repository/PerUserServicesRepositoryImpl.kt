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
import android.os.ServiceManager
import android.os.UserManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.notifications.intelligence.rules.shared.NmContextualDisplayLaunch
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@SysUISingleton
class PerUserServicesRepositoryImpl
@Inject
constructor(
    @Application private val applicationContext: Context,
    @Background private val backgroundScope: CoroutineScope,
    private val userRepository: UserRepository,
    startingNotificationManager: NotificationManager,
    startingPeopleManager: IPeopleManager?,
    startingUserManager: UserManager,
) : PerUserServicesRepository, CoreStartable {

    override var currentUserContext by mutableStateOf(applicationContext)
        private set

    override val contentResolver: ContentResolver
        get() = currentUserContext.contentResolver

    override var notificationManager by
        mutableStateOf<NotificationManager?>(startingNotificationManager)
        private set

    override var peopleManager by mutableStateOf(startingPeopleManager)
        private set

    override var userManager by mutableStateOf<UserManager?>(startingUserManager)
        private set

    override fun start() {
        if (!NmContextualDisplayLaunch.isEnabled) {
            return
        }

        backgroundScope.launch {
            userRepository.selectedUserContext.collect { userContext ->
                currentUserContext = userContext
                // Whenever the user changes, re-fetch services that are per-user.
                // Expensive fetches, like `Context.getSystemService(...)`, are manually fetched
                // here.
                // Cheap fetches, like `Context.contentResolver`, are "fetched" using a custom
                // getter where the service is defined.
                notificationManager = userContext.getSystemService(NotificationManager::class.java)
                // TODO: b/499290564 - IPeopleManager always uses the caller userId, so this still
                // doesn't support per-user querying of people.
                peopleManager =
                    IPeopleManager.Stub.asInterface(
                        ServiceManager.getService(Context.PEOPLE_SERVICE)
                    )
                userManager = userContext.getSystemService(UserManager::class.java)
            }
        }
    }
}
