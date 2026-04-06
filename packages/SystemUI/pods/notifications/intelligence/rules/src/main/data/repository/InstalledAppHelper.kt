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
    ): AppModel {
        return packageManager
            .getApplicationInfoAsUser(packageName, 0, userId)
            .toAppModel(packageManager)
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
}
