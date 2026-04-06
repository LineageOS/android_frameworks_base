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

import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.os.UserHandle
import android.os.fakeExecutorHandler
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.keyboard.shortcut.fakeLauncherApps
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.settings.userTracker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

val Kosmos.realUserVisibleAppsRepository: UserVisibleAppsRepository by
    Kosmos.Fixture {
        UserVisibleAppsRepositoryImpl(
            userTracker,
            fakeExecutor,
            fakeExecutorHandler,
            fakeLauncherApps.launcherApps,
        )
    }

val Kosmos.fakeUserVisibleAppsRepository by Kosmos.Fixture { FakeUserVisibleAppsRepository() }

class FakeUserVisibleAppsRepository : UserVisibleAppsRepository {
    val appsByUserId: MutableStateFlow<Map<Int, List<LauncherActivityInfo>>> =
        MutableStateFlow(emptyMap())
    val currentUserId = MutableStateFlow(0)

    override val userVisibleApps: Flow<List<LauncherActivityInfo>> =
        combine(appsByUserId, currentUserId) { apps, userId -> apps[userId] ?: emptyList() }

    override fun retrieveUserVisibleApps(userHandle: UserHandle): List<LauncherActivityInfo> {
        return appsByUserId.value[userHandle.identifier] ?: emptyList()
    }

    companion object {
        fun ApplicationInfo.toLauncherActivityInfo(): LauncherActivityInfo {
            val appInfo = this
            return mock<LauncherActivityInfo>().apply {
                whenever(this.applicationInfo).thenReturn(appInfo)
            }
        }
    }
}
