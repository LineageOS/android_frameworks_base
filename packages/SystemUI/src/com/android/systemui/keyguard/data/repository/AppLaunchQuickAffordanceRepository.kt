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

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.data.quickaffordance.AppLaunchShortcutInfo
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository.Companion.KEY_CLASS_SUFFIX
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository.Companion.KEY_PACKAGE_SUFFIX
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository.Companion.KEY_PREFIX
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository.Companion.KEY_SHORTCUT_SUFFIX
import com.android.systemui.keyguard.data.repository.AppLaunchQuickAffordanceRepository.Companion.MAX_APP_LAUNCH_SHORTCUTS
import com.android.systemui.settings.UserFileManager
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Source of truth for retention, storage and retrieval of App Launch Quick Affordances */
interface AppLaunchQuickAffordanceRepository {
    /**
     * Staged [AppLaunchShortcutInfo]s. Staged refers to temporarily changed, added or removed app
     * launch quick affordances, prior to permanent storage.
     */
    val stagedAppLaunchShortcutInfos: MutableStateFlow<Map<String, AppLaunchShortcutInfo>>

    /**
     * Stored [AppLaunchShortcutInfo]s. Stored refers to app launch quick affordances that can be
     * retrieved after device reboot and/or process death.
     */
    fun storedAppLaunchShortcutInfos(userId: Int): Flow<Map<String, AppLaunchShortcutInfo>>

    /** Retrieves the stored appLaunchShortcuts from sharedPreferences */
    fun getStoredAppLaunchShortcutInfos(userId: Int): Map<String, AppLaunchShortcutInfo>

    /** Writes the staged changes to storage. Until this is called, changes are temporary */
    fun applyChanges(userId: Int)

    /** Retrieves the first available key from the staged [AppLaunchShortcutInfo]s */
    fun getFirstAvailableStagedKey(userId: Int): String?

    companion object {
        const val APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME = "app_launch_shortcuts"
        const val MAX_APP_LAUNCH_SHORTCUTS = 10
        const val KEY_PREFIX = "app_launch_"
        const val KEY_PACKAGE_SUFFIX = "_package"
        const val KEY_CLASS_SUFFIX = "_class"
        const val KEY_SHORTCUT_SUFFIX = "_shortcut"
    }
}

@SysUISingleton
class AppLaunchQuickAffordanceRepositoryImpl
@Inject
constructor(
    private val userFileManager: UserFileManager,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : AppLaunchQuickAffordanceRepository {

    override val stagedAppLaunchShortcutInfos =
        MutableStateFlow<Map<String, AppLaunchShortcutInfo>>(emptyMap())

    override fun storedAppLaunchShortcutInfos(
        userId: Int
    ): Flow<Map<String, AppLaunchShortcutInfo>> {
        val currentPrefs = instantiateSharedPrefs(userId)
        return conflatedCallbackFlow {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    trySend(Unit)
                }
                currentPrefs.registerOnSharedPreferenceChangeListener(listener)
                trySend(Unit)
                awaitClose { currentPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            .map { getStoredAppLaunchShortcutInfos(userId) }
            .flowOn(backgroundDispatcher)
    }

    override fun getStoredAppLaunchShortcutInfos(userId: Int): Map<String, AppLaunchShortcutInfo> {
        val prefs = instantiateSharedPrefs(userId)
        val result = mutableMapOf<String, AppLaunchShortcutInfo>()
        for (i in 0 until AppLaunchQuickAffordanceRepository.MAX_APP_LAUNCH_SHORTCUTS) {
            val key = "${AppLaunchQuickAffordanceRepository.KEY_PREFIX}$i"
            val packageName =
                prefs.getString(
                    "$key${AppLaunchQuickAffordanceRepository.KEY_PACKAGE_SUFFIX}",
                    null,
                ) ?: continue
            val className =
                prefs.getString("$key${AppLaunchQuickAffordanceRepository.KEY_CLASS_SUFFIX}", null)
            val shortcutId =
                prefs.getString(
                    "$key${AppLaunchQuickAffordanceRepository.KEY_SHORTCUT_SUFFIX}",
                    null,
                )
            result[key] = AppLaunchShortcutInfo(key, packageName, className, shortcutId)
        }
        return result
    }

    /** Writes the staged changes to sharedPreferences */
    override fun applyChanges(userId: Int) {
        val prefs = instantiateSharedPrefs(userId)
        prefs.edit {
            clear()
            stagedAppLaunchShortcutInfos.value.values.forEach { info ->
                putString("${info.key}$KEY_PACKAGE_SUFFIX", info.packageName)
                if (info.className != null) {
                    putString("${info.key}$KEY_CLASS_SUFFIX", info.className)
                }
                if (info.appShortcutId != null) {
                    putString("${info.key}$KEY_SHORTCUT_SUFFIX", info.appShortcutId)
                }
            }
        }
    }

    override fun getFirstAvailableStagedKey(userId: Int): String? {
        val currentKeys = stagedAppLaunchShortcutInfos.value.keys
        for (i in 0 until MAX_APP_LAUNCH_SHORTCUTS) {
            val key = "$KEY_PREFIX$i"
            if (!currentKeys.contains(key)) {
                return key
            }
        }
        return null
    }

    private fun instantiateSharedPrefs(userId: Int): SharedPreferences {
        return userFileManager.getSharedPreferences(
            AppLaunchQuickAffordanceRepository.APP_LAUNCH_SHORTCUTS_SHARED_PREFERENCES_FILENAME,
            Context.MODE_PRIVATE,
            userId,
        )
    }
}
