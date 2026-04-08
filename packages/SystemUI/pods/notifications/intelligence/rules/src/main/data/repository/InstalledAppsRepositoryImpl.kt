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
import com.android.systemui.notifications.intelligence.rules.shared.model.InstalledAppsModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@SysUISingleton
class InstalledAppsRepositoryImpl
@Inject
constructor(
    private val perUserServicesRepository: PerUserServicesRepository,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val packageManager: PackageManager,
    private val userVisibleAppsRepository: UserVisibleAppsRepository,
    @NotificationRulesLog logBuffer: LogBuffer,
) : InstalledAppsRepository {
    private val logger = Logger(logBuffer, "InstalledAppsRepository")

    override suspend fun lookupApp(uid: Int, context: Context): List<AppModel> {
        val packageNames = packageManager.getPackagesForUid(uid)
        if (packageNames == null) {
            logger.e({ "Unable to find app with uid=$int1" }) { int1 = uid }
            return emptyList()
        }
        val userId = UserHandle.getUserId(uid)
        return packageNames.mapNotNull { packageName ->
            fetchAppModel(
                packageName = packageName,
                userId = userId,
                packageManager = packageManager,
                logger = logger,
            )
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    override suspend fun fetchInstalledApps(context: Context): InstalledAppsModel {
        return withContext(backgroundDispatcher) {
            val userManager = perUserServicesRepository.userManager
            if (userManager == null) {
                logger.e("UserManager was null when fetching installed apps")
                InstalledAppsModel(personalApps = emptyList(), workApps = emptyList())
            } else {
                // TODO: b/500084188 - [LauncherApps] inside [UserVisibleAppsRepository] always uses
                // the caller userId, so [UserVisibleAppsRepository] can't handle non-primary user
                // profiles right now. Instead, we fetch the profiles from the user-specific
                // [UserManager], which *can* handle non-primary user profiles.
                val profiles = userManager.userProfiles
                // TODO: b/478225883 - Figure out how to handle Private Spaces.
                val (workProfiles, personalProfiles) =
                    profiles.partition { userManager.isManagedProfile(it.identifier) }
                InstalledAppsModel(
                    workApps = workProfiles.getUserVisibleApps(),
                    personalApps = personalProfiles.getUserVisibleApps(),
                )
            }
        }
    }

    private suspend fun List<UserHandle>.getUserVisibleApps(): List<AppModel> {
        return this.flatMap { profile ->
            userVisibleAppsRepository.retrieveUserVisibleApps(profile).map {
                it.applicationInfo.toAppModel(packageManager)
            }
        }
    }
}
