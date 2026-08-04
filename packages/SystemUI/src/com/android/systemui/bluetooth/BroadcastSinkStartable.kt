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

package com.android.systemui.bluetooth

import android.util.Log
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.bluetooth.LocalBluetoothProfileManager
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

/** CoreStartable to start background monitoring of BroadcastSinkController at startup. */
@SysUISingleton
class BroadcastSinkStartable
@Inject
constructor(private val localBluetoothManager: LocalBluetoothManager?) : CoreStartable {

    private val serviceListener =
        object : LocalBluetoothProfileManager.ServiceListener {
            override fun onServiceConnected() {
                val profileManager = localBluetoothManager?.profileManager ?: return
                if (isBroadcastProfilesReady(profileManager)) {
                    Log.d(TAG, "Profiles ready, starting BroadcastSinkController monitoring...")
                    profileManager.broadcastSinkController?.startMonitoring()
                    profileManager.removeServiceListener(this)
                }
            }

            override fun onServiceDisconnected() {}
        }

    override fun start() {
        Log.d(TAG, "start() called")
        if (localBluetoothManager == null) {
            Log.e(TAG, "LocalBluetoothManager is null, cannot start monitoring!")
            return
        }
        val profileManager = localBluetoothManager.profileManager
        if (profileManager == null) {
            Log.e(TAG, "ProfileManager is null, cannot start monitoring!")
            return
        }

        profileManager.addServiceListener(serviceListener)

        if (isBroadcastProfilesReady(profileManager)) {
            Log.d(TAG, "Profiles ready at start, starting monitoring immediately...")
            profileManager.broadcastSinkController?.startMonitoring()
            profileManager.removeServiceListener(serviceListener)
        } else {
            Log.d(TAG, "Profiles not ready at start, waiting for callback...")
        }
    }

    private fun isBroadcastProfilesReady(profileManager: LocalBluetoothProfileManager): Boolean {
        val sinkProfile = profileManager.leAudioBroadcastSinkProfile
        val assistantProfile = profileManager.leAudioBroadcastAssistantProfile
        val sinkReady = sinkProfile?.isProfileReady == true
        val assistantReady = assistantProfile?.isProfileReady == true
        Log.d(
            TAG,
            "isBroadcastProfilesReady: sinkProfile exists=${sinkProfile != null}, " +
                "ready=$sinkReady; assistantProfile exists=${assistantProfile != null}, " +
                "ready=$assistantReady",
        )
        return sinkReady && assistantReady
    }

    companion object {
        private const val TAG = "BroadcastSinkStartable"
    }
}
