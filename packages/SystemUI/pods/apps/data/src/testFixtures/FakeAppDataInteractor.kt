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

package com.android.systemui.apps.data

import android.content.pm.LauncherActivityInfo
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import com.android.systemui.apps.data.domain.AppDataInteractor
import com.android.systemui.apps.data.repository.AppShortcutsRepository
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.apps.shared.model.AppShortcutModel
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import kotlinx.coroutines.flow.Flow

class FakeAppDataInteractor(
    private val userVisibleAppsRepository: UserVisibleAppsRepository,
    private val appShortcutsRepository: AppShortcutsRepository,
) : AppDataInteractor {
    override val apps: Flow<List<UserVisibleAppModel>> = userVisibleAppsRepository.userVisibleApps
    override val shortcuts: Flow<List<AppShortcutModel>> = appShortcutsRepository.appShortcuts

    override suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return appShortcutsRepository.loadShortcutIcon(shortcutInfo)
    }

    override suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return userVisibleAppsRepository.loadAppIcon(launcherActivityInfo)
    }

    override suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence? {
        return userVisibleAppsRepository.loadLabel(launcherActivityInfo)
    }
}
