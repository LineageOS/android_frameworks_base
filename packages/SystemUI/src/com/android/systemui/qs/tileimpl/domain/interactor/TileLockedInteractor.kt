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

package com.android.systemui.qs.tileimpl.domain.interactor

import androidx.annotation.WorkerThread
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.qs.flags.QSGlobalLock
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tileimpl.data.repository.DisallowTileClickLockedRepository
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject

@SysUISingleton
class TileLockedInteractor
@Inject
constructor(
    private val deviceUnlockedInteractor: DeviceUnlockedInteractor,
    private val keyguardStateController: KeyguardStateController,
    private val disallowTileClickRepository: DisallowTileClickLockedRepository,
) {
    /**
     * Will take into account whether device is locked or unlocked, and only when locked consults
     * the [DisallowTileClickLockedRepository] for exemptions and user settings.
     */
    @WorkerThread
    fun isTileClickDisallowed(forUser: Int, tileSpec: TileSpec): Boolean {
        return !QSGlobalLock.isUnexpectedlyInLegacyMode() &&
            !isDeviceUnlockedNow() && // don't bother blocking tiles if screen is unlocked
            disallowTileClickRepository.isTileClickDisallowedWhenDeviceIsLocked(forUser, tileSpec)
    }

    private fun isDeviceUnlockedNow(): Boolean =
        if (SceneContainerFlag.isEnabled) deviceUnlockedInteractor.isUnlocked
        else keyguardStateController.isUnlocked
}
