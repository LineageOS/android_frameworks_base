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
import android.os.UserHandle
import kotlinx.coroutines.flow.Flow

/** A repository for fetching apps that are visible to the user. */
interface UserVisibleAppsRepository {
    /** A flow emitting which apps are currently visible to the user. */
    val userVisibleApps: Flow<List<LauncherActivityInfo>>

    /**
     * Fetches which apps are currently visible to the provided user. Should be invoked on a
     * background thread because it could make a binder call.
     */
    @WorkerThread fun retrieveUserVisibleApps(userHandle: UserHandle): List<LauncherActivityInfo>
}
