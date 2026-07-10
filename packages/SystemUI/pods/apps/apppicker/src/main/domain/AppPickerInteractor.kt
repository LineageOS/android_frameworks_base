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
package com.android.systemui.apps.apppicker.domain

import android.content.pm.LauncherActivityInfo
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import com.android.systemui.apps.apppicker.shared.model.AppModel
import com.android.systemui.apps.apppicker.shared.model.AppShortcutModel
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.apps.apppicker.shared.model.ProcessedDataModel
import com.android.systemui.apps.data.domain.AppDataInteractor
import com.android.systemui.apps.shared.model.AppShortcutModel as SharedAppShortcutModel
import com.android.systemui.apps.shared.model.UserVisibleAppModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class AppPickerInteractor
@Inject
constructor(private val appDataInteractor: AppDataInteractor, @Application scope: CoroutineScope) {
    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return appDataInteractor.loadAppIcon(launcherActivityInfo)
    }

    suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return appDataInteractor.loadShortcutIcon(shortcutInfo)
    }

    suspend fun loadLabel(launcherActivityInfo: LauncherActivityInfo): CharSequence? {
        return appDataInteractor.loadLabel(launcherActivityInfo)
    }

    val processedData: StateFlow<ProcessedDataModel> =
        combine(appDataInteractor.apps, appDataInteractor.shortcuts) { rawApps, rawShortcuts ->
                val launcherActivitiesByPackage: Map<String, List<String>> =
                    rawApps
                        .groupBy { it.packageName }
                        .mapValues { (_, apps) -> apps.map { it.className } }
                val defaultActivityByPackage: Map<String, String?> =
                    rawApps
                        .groupBy { it.packageName }
                        .mapValues { (_, apps) -> apps.firstOrNull()?.className }
                val shortcutsMap = mutableMapOf<ComponentName, MutableList<AppShortcutModel>>()
                rawShortcuts.forEach { rawShortcut ->
                    val pkg = rawShortcut.packageName
                    val cls = rawShortcut.className
                    val launcherActivities = launcherActivitiesByPackage[pkg] ?: emptyList()
                    val defaultActivity = defaultActivityByPackage[pkg]
                    val resolvedCls =
                        if (cls != null && launcherActivities.contains(cls)) {
                            cls
                        } else {
                            defaultActivity
                        }
                    if (resolvedCls != null) {
                        val key = ComponentName(pkg, resolvedCls)
                        shortcutsMap
                            .getOrPut(key) { mutableListOf() }
                            .add(rawShortcut.toAppPickerShortcutModel())
                    }
                }
                val processedApps: List<AppModel> =
                    rawApps
                        .map {
                            val componentName = ComponentName(it.packageName, it.className)
                            it.toAppModel(componentName, shortcutsMap.containsKey(componentName))
                        }
                        .sortedBy { it.label }
                val processedAppsLookup: Map<ComponentName, AppModel> = processedApps.associateBy {
                    it.componentName
                }
                ProcessedDataModel(processedApps, processedAppsLookup, shortcutsMap)
            }
            .stateIn(
                scope = scope,
                initialValue =
                    ProcessedDataModel(
                        sortedApps = emptyList(),
                        appLookup = emptyMap(),
                        shortcuts = emptyMap(),
                    ),
                started = SharingStarted.WhileSubscribed(),
            )

    private suspend fun UserVisibleAppModel.toAppModel(
        cn: ComponentName,
        hasShortcuts: Boolean,
    ): AppModel {
        return AppModel(
            componentName = cn,
            label = loadLabel(this.launcherActivityInfo)?.toString() ?: "",
            hasShortcuts = hasShortcuts,
            launcherActivityInfo = this.launcherActivityInfo,
        )
    }

    private fun SharedAppShortcutModel.toAppPickerShortcutModel(): AppShortcutModel {
        return AppShortcutModel(
            shortcutId = this.shortcutId,
            label = this.label?.toString(),
            shortcutInfo = this.shortcutInfo,
        )
    }
}
