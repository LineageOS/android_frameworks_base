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

package com.android.systemui.power.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.kairos.awaitClose
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject

/**
 * Logic for interacting with the [BatteryController], which handles features such as power saving
 * mode ("Battery Saver" in settings).
 *
 * Not to be confused with [PowerInteractor].
 */
@SysUISingleton
class BatteryControllerInteractor
@Inject
constructor(private val batteryController: BatteryController) {

    /**
     * Whether power saving mode (also called "Battery Saver" in settings) is enabled. This disables
     * certain features such as always-on display and high refresh rate to save power.
     */
    val powerSaveEnabled = conflatedCallbackFlow {
        val callback =
            object : BatteryController.BatteryStateChangeCallback {
                override fun onPowerSaveChanged(isPowerSave: Boolean) {
                    trySend(isPowerSave)
                }
            }

        trySend(batteryController.isPowerSave)

        batteryController.addCallback(callback)
        awaitClose { batteryController.removeCallback(callback) }
    }
}
