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

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.UserHandle
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.intelligence.rules.data.repository.InstalledAppHelper.fetchAppModel
import com.android.systemui.notifications.intelligence.rules.data.repository.InstalledAppHelper.toAppModel
import com.android.systemui.notifications.intelligence.rules.shared.NotificationRulesLog
import com.android.systemui.notifications.intelligence.rules.shared.model.AppModel
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@SysUISingleton
class InstalledAppsRepositoryImpl
@Inject
constructor(
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val packageManager: PackageManager,
    private val userRepository: UserRepository,
    private val userVisibleAppsRepository: UserVisibleAppsRepository,
    @NotificationRulesLog logBuffer: LogBuffer,
) : InstalledAppsRepository {
    private val logger = Logger(logBuffer, "InstalledAppsRepository")

    override suspend fun lookupApp(uid: Int, context: Context): AppModel? {
        val packageName = packageManager.getNameForUid(uid)
        if (packageName == null) {
            logger.e({ "Unable to find app with uid=$int1" }) { int1 = uid }
            return null
        }
        val userId = UserHandle.getUserId(uid)
        return fetchAppModel(
            packageName = packageName,
            userId = userId,
            packageManager = packageManager,
        )
    }

    @SuppressLint("QueryPermissionsNeeded")
    override suspend fun fetchInstalledApps(context: Context): List<AppModel> {
        return withContext(backgroundDispatcher) {
            val currentUser = userRepository.selectedUser.value.userInfo
            userVisibleAppsRepository.retrieveUserVisibleApps(currentUser.userHandle).map {
                it.applicationInfo.toAppModel(packageManager)
            }
        }
    }
}
