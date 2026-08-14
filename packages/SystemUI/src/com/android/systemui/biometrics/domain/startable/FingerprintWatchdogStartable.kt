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
 *
 */

package com.android.systemui.biometrics.domain.startable

import android.hardware.fingerprint.FingerprintManager
import android.os.Trace
import android.util.Log
import com.android.keyguard.logging.DeviceEntryLogger
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Schedules a watchdog for the fingerprint BiometricScheduler when necessary. This will cancel all
 * fingerprint operations in the schedule if it is hung.
 */
@SysUISingleton
class FingerprintWatchdogStartable
@Inject
constructor(
    @param:Background private val bgScope: CoroutineScope,
    private val deviceEntryInteractor: DeviceEntryInteractor,
    private val fingerprintManager: FingerprintManager?,
    private val deviceEntryLogger: DeviceEntryLogger,
) : CoreStartable {
    override fun start() {
        if (!Flags.fpWatchdogMove()) {
            return
        }

        scheduleWatchdogOnDeviceEntry()
    }

    private fun scheduleWatchdogOnDeviceEntry() {
        if (fingerprintManager == null) {
            Log.e(
                "FingerprintWatchdog",
                "Will not schedule any watchdogs FingerprintManager is null.",
            )
            return
        }

        bgScope.launch {
            deviceEntryInteractor.isDeviceEntered
                .filter { it }
                .collect {
                    Trace.beginSection("#startBiometricWatchdog")
                    deviceEntryLogger.d("Scheduling biometric watchdog for fingerprint")
                    try {
                        fingerprintManager.scheduleWatchdog()
                    } finally {
                        Trace.endSection()
                    }
                }
        }
    }
}
