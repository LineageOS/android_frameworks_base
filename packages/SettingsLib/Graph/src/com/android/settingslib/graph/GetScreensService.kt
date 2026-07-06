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

package com.android.settingslib.graph

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Build
import androidx.annotation.RequiresApi
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.ipc.AppOpApiPermissionChecker

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class GetScreensService : Service() {
    private lateinit var impl: GetScreensServiceImpl

    override fun onCreate() {
        super.onCreate()
        val permissionChecker = ApiPermissionChecker.of<GetScreensRequest>(
            android.Manifest.permission.READ_SYSTEM_PREFERENCES
        )
        val typeSpecsPermissionChecker = ApiPermissionChecker.of<GetTypeSpecsRequest>(
            android.Manifest.permission.READ_SYSTEM_PREFERENCES
        )
        val setPreferencesPermissionChecker = AppOpApiPermissionChecker<SetPreferencesRequest>(
            OPSTR_WRITE_SYSTEM_PREFERENCES,
            android.Manifest.permission.WRITE_SYSTEM_PREFERENCES
        )
        impl = GetScreensServiceImpl(
            application,
            permissionChecker,
            typeSpecsPermissionChecker,
            setPreferencesPermissionChecker
        )
    }

    override fun onBind(intent: Intent?): IBinder? {
        return impl
    }

    companion object {
        private const val OPSTR_WRITE_SYSTEM_PREFERENCES = "android:write_system_preferences"
    }
}
