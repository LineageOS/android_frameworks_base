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

package com.android.systemui.qs.tileimpl.data.repository

import android.provider.Settings
import androidx.annotation.WorkerThread
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.qs.flags.QSGlobalLock
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.statusbar.policy.PolicyModule
import com.android.systemui.util.settings.SecureSettings
import javax.inject.Inject

@SysUISingleton
class DisallowTileClickLockedRepository
@Inject
constructor(private val secureSettings: SecureSettings) {
    /** Only cares about the setting and allowlist. Not the device state. */
    @WorkerThread
    fun isTileClickDisallowedWhenDeviceIsLocked(forUser: Int, tileSpec: TileSpec): Boolean {
        return !QSGlobalLock.isUnexpectedlyInLegacyMode() &&
            tileSpec !in allowList &&
            secureSettings.getBoolForUser(Settings.Secure.QS_TILES_DISALLOW_LOCKED, false, forUser)
    }

    private companion object {
        // always available for click even when other tiles are locked
        val allowList = setOf(TileSpec.create(PolicyModule.FLASHLIGHT_TILE_SPEC))
    }
}
