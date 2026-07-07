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

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import com.android.systemui.log.core.Logger
import com.android.systemui.notifications.intelligence.rules.shared.model.AppModel

/** Helper for fetching information about installed apps. */
object InstalledAppHelper {
    /**
     * Transforms the app with the given [packageName] for the given [userId] into an [AppModel].
     */
    suspend fun fetchAppModel(
        packageName: String,
        userId: Int,
        packageManager: PackageManager,
        logger: Logger,
    ): AppModel? {
        try {
            return packageManager
                .getApplicationInfoAsUser(packageName, 0, userId)
                .toAppModel(packageManager)
        } catch (_: PackageManager.NameNotFoundException) {
            logger.w({ "Could not fetch app model for package=$str1 user=$int1" }) {
                str1 = packageName
                int1 = userId
            }
            return null
        }
    }

    /**
     * Transforms the external [ApplicationInfo] model into an internal representation of an app.
     */
    suspend fun ApplicationInfo.toAppModel(packageManager: PackageManager): AppModel {
        return AppModel(
            uid = this.uid,
            label = this.loadLabel(packageManager).toString(),
            packageName = this.packageName,
        )
    }

    /** Transforms [UserVisibleAppModel] into an internal representation of an app. */
    fun UserVisibleAppModel.toAppModel(): AppModel {
        return AppModel(
            uid = this.uid,
            label = this.launcherActivityInfo.label?.toString() ?: "",
            packageName = this.packageName,
        )
    }
}
