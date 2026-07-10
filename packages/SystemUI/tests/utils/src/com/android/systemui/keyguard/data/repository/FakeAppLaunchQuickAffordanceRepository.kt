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

package com.android.systemui.keyguard.data.repository

import com.android.systemui.keyguard.data.quickaffordance.AppLaunchShortcutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeAppLaunchQuickAffordanceRepository : AppLaunchQuickAffordanceRepository {
    override val stagedAppLaunchShortcutInfos =
        MutableStateFlow<Map<String, AppLaunchShortcutInfo>>(emptyMap())

    private val _storedAppLaunchShortcutInfos =
        MutableStateFlow<Map<Int, Map<String, AppLaunchShortcutInfo>>>(emptyMap())

    override fun storedAppLaunchShortcutInfos(
        userId: Int
    ): Flow<Map<String, AppLaunchShortcutInfo>> {
        return _storedAppLaunchShortcutInfos.map { it[userId] ?: emptyMap() }
    }

    override fun getStoredAppLaunchShortcutInfos(userId: Int): Map<String, AppLaunchShortcutInfo> {
        return _storedAppLaunchShortcutInfos.value[userId] ?: emptyMap()
    }

    fun setStoredAppLaunchShortcutInfos(userId: Int, infos: Map<String, AppLaunchShortcutInfo>) {
        _storedAppLaunchShortcutInfos.value =
            _storedAppLaunchShortcutInfos.value.toMutableMap().apply { put(userId, infos) }
    }

    override fun applyChanges(userId: Int) {
        setStoredAppLaunchShortcutInfos(userId, stagedAppLaunchShortcutInfos.value)
    }

    override fun getFirstAvailableStagedKey(userId: Int): String? {
        val currentKeys = stagedAppLaunchShortcutInfos.value.keys
        for (i in 0 until AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS) {
            val key = "${AppLaunchQuickAffordanceRepository.KEY_PREFIX}$i"
            if (!currentKeys.contains(key)) {
                return key
            }
        }
        return null
    }
}
