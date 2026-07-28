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
package com.android.systemui.accessibility.accessibilitymenu.menu.domain.repository

import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut
import com.android.systemui.accessibility.accessibilitymenu.menu.data.model.A11yMenuShortcut.ShortcutId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Interface contract for accessing the list of menu shortcuts. */
interface ShortcutRepository {
    /** Returns the list of shortcuts. */
    fun getShortcuts(): Flow<List<A11yMenuShortcut>>
}

/** Default implementation of [ShortcutRepository]. */
class ShortcutRepositoryImpl : ShortcutRepository {

    override fun getShortcuts(): Flow<List<A11yMenuShortcut>> {
        // Returned as a Flow to support future customizable/reorderable shortcut features.
        return flowOf(shortcutListDefault)
    }

    companion object {
        private val shortcutListDefault =
            listOf(
                    ShortcutId.ID_ASSISTANT_VALUE,
                    ShortcutId.ID_A11YSETTING_VALUE,
                    ShortcutId.ID_POWER_VALUE,
                    ShortcutId.ID_RECENT_VALUE,
                    ShortcutId.ID_VOLUME_DOWN_VALUE,
                    ShortcutId.ID_VOLUME_UP_VALUE,
                    ShortcutId.ID_BRIGHTNESS_DOWN_VALUE,
                    ShortcutId.ID_BRIGHTNESS_UP_VALUE,
                    ShortcutId.ID_LOCKSCREEN_VALUE,
                    ShortcutId.ID_QUICKSETTING_VALUE,
                    ShortcutId.ID_NOTIFICATION_VALUE,
                    ShortcutId.ID_SCREENSHOT_VALUE,
                )
                .map { A11yMenuShortcut(it) }
    }
}
