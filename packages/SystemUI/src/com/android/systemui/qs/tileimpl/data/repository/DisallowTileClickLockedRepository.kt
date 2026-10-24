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
import com.android.systemui.qs.tiles.AirplaneModeTile
import com.android.systemui.qs.tiles.BluetoothTile
import com.android.systemui.qs.tiles.InternetTileNewImpl
import com.android.systemui.qs.tiles.MobileDataTile
import com.android.systemui.qs.tiles.WifiTile
import com.android.systemui.util.settings.SecureSettings
import javax.inject.Inject

@SysUISingleton
class DisallowTileClickLockedRepository
@Inject
constructor(private val secureSettings: SecureSettings) {
    /** Only cares about the setting and blockedList. Not the device state. */
    @WorkerThread
    fun isTileClickDisallowedWhenDeviceIsLocked(forUser: Int, tileSpec: TileSpec): Boolean {
        return !QSGlobalLock.isUnexpectedlyInLegacyMode() &&
            tileSpec in blockedList &&
            secureSettings.getBoolForUser(Settings.Secure.QS_TILES_DISALLOW_LOCKED, false, forUser)
    }

    private companion object {
        val blockedList =
            setOf(
                TileSpec.create(BluetoothTile.TILE_SPEC),
                TileSpec.create(WifiTile.TILE_SPEC),
                TileSpec.create(InternetTileNewImpl.TILE_SPEC),
                TileSpec.create(MobileDataTile.TILE_SPEC),
                TileSpec.create(AirplaneModeTile.TILE_SPEC),
            )
    }
}
