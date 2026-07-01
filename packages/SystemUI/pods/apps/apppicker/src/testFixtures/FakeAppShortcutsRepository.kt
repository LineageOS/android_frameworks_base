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

import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import com.android.systemui.apps.shared.model.AppShortcutModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeAppShortcutsRepository : AppShortcutsRepository {
    val shortcuts = MutableStateFlow<List<AppShortcutModel>>(emptyList())
    override val appShortcuts: Flow<List<AppShortcutModel>> = shortcuts

    override suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return null
    }
}
