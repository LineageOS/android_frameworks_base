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

package com.android.systemui.apps.apppicker.ui.viewmodel

import android.content.pm.LauncherActivityInfo
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import com.android.systemui.apps.apppicker.domain.AppPickerInteractor
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.lifecycle.HydratedActivatable
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class AppShortcutListViewModel
@AssistedInject
constructor(
    private val interactor: AppPickerInteractor,
    @Assisted private val componentName: ComponentName,
) : HydratedActivatable() {
    val app by
        interactor.processedData
            .map { it.appLookup[componentName] }
            .hydratedStateOf(initialValue = interactor.processedData.value.appLookup[componentName])

    val shortcuts by
        interactor.processedData
            .map { it.shortcuts[componentName] }
            .hydratedStateOf(initialValue = interactor.processedData.value.shortcuts[componentName])

    suspend fun loadShortcutIcon(shortcutInfo: ShortcutInfo): Drawable? {
        return interactor.loadShortcutIcon(shortcutInfo)
    }

    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return interactor.loadAppIcon(launcherActivityInfo)
    }

    @AssistedFactory
    interface Factory {
        fun create(componentName: ComponentName): AppShortcutListViewModel
    }
}
