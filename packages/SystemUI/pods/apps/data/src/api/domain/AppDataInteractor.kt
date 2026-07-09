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
import com.android.systemui.apps.shared.model.AppShortcutModel
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import kotlinx.coroutines.flow.Flow

interface AppDataInteractor {
    val apps: Flow<List<UserVisibleAppModel>>
    val shortcuts: Flow<List<AppShortcutModel>>

    /** Loads the shortcut icon. */
    suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable?

    /** Loads the app activity icon on a background thread. */
    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable?

    /** Loads the launcher activity label. */
    suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence?
}
