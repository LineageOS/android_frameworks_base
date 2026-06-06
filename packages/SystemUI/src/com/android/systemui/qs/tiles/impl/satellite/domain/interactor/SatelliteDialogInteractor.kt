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

package com.android.systemui.qs.tiles.impl.satellite.domain.interactor

import android.content.Context
import com.android.settingslib.satellite.SatelliteDialogUtils
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/**
 * A wrapper interactor for [SatelliteDialogUtils] to make it mockable in tests, especially in
 * multivalent tests where static mocking is not available.
 */
@SysUISingleton
class SatelliteDialogInteractor @Inject constructor() {
    /**
     * Shows a satellite warning dialog if the device is currently in satellite mode.
     *
     * @param context The context to use for showing the dialog.
     * @param coroutineScope The scope to use for the dialog job.
     * @param type The type of dialog to show (e.g., TYPE_IS_WIFI).
     * @param callback A callback that will be invoked with `true` if the user allowed the action,
     *   or `false` if they cancelled.
     * @return The job representing the dialog operation, or `null` if no dialog was shown.
     */
    fun mayStartSatelliteWarningDialog(
        context: Context,
        coroutineScope: CoroutineScope,
        type: Int,
        callback: (Boolean) -> Unit,
    ): Job? {
        return SatelliteDialogUtils.mayStartSatelliteWarningDialog(
            context,
            coroutineScope,
            type,
            callback,
        )
    }
}
