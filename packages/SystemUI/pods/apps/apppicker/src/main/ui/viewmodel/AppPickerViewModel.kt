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
import android.graphics.drawable.Drawable
import com.android.systemui.apps.apppicker.domain.AppPickerInteractor
import com.android.systemui.apps.apppicker.shared.model.AppModel
import com.android.systemui.lifecycle.HydratedActivatable
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class AppPickerViewModel @AssistedInject constructor(private val interactor: AppPickerInteractor) :
    HydratedActivatable() {

    val appList: List<AppModel> by
        interactor.processedData.map { it.sortedApps }.hydratedStateOf(initialValue = emptyList())

    /** Loads the shortcut icon on a background thread. */
    suspend fun loadAppIcon(launcherActivityInfo: LauncherActivityInfo): Drawable? {
        return interactor.loadAppIcon(launcherActivityInfo)
    }

    @AssistedFactory
    interface Factory {
        fun create(): AppPickerViewModel
    }
}
