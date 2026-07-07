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

package com.android.systemui.apps.data.domain

import android.content.pm.LauncherActivityInfo
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import com.android.systemui.apps.data.repository.AppShortcutsRepository
import com.android.systemui.apps.data.repository.UserVisibleAppsRepository
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

@SysUISingleton
class AppDataInteractor
@Inject
constructor(
    private val userVisibleAppsRepository: UserVisibleAppsRepository,
    private val appShortcutsRepository: AppShortcutsRepository,
) {
    val apps = userVisibleAppsRepository.userVisibleApps
    val shortcuts = appShortcutsRepository.appShortcuts

    /** Loads the shortcut icon. */
    suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return appShortcutsRepository.loadShortcutIcon(shortcutInfo)
    }

    /** Loads the app activity icon on a background thread. */
    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return userVisibleAppsRepository.loadAppIcon(launcherActivityInfo)
    }

    /** Loads the launcher activity label. */
    suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence? {
        return userVisibleAppsRepository.loadLabel(launcherActivityInfo)
    }
}
