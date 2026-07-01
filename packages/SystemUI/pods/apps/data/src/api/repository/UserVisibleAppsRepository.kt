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

package com.android.systemui.apps.data.repository

import android.annotation.WorkerThread
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import android.os.UserHandle
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import kotlinx.coroutines.flow.Flow

/**
 * A repository for fetching entry points (activities) that appear as individual "apps" to the user.
 *
 * **Note:** While a user perceives each icon in their launcher or app drawer as a distinct "app," a
 * single application package (APK) can declare multiple launcher entry points. Therefore, this
 * repository tracks individual launchable activities (represented by [UserVisibleAppModel]),
 * meaning a single package name may appear multiple times in the returned lists.
 */
interface UserVisibleAppsRepository {
    /**
     * A flow emitting the list of launchable activities currently visible to the user as distinct
     * app icons.
     */
    val userVisibleApps: Flow<List<UserVisibleAppModel>>

    /**
     * Fetches the list of launchable activities currently visible to the provided user.
     *
     * Should be invoked on a background thread because it performs binder calls to system services
     * to resolve the underlying activity components.
     */
    @WorkerThread fun retrieveUserVisibleApps(userHandle: UserHandle): List<UserVisibleAppModel>

    /** Loads the launchable activity icon. */
    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable?

    /** Loads the launcher label. */
    suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence?
}
