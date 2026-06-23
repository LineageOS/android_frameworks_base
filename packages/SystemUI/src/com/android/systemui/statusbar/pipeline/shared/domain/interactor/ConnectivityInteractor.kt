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

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.pipeline.shared.data.model.ConnectivitySlot
import com.android.systemui.statusbar.pipeline.shared.data.repository.ConnectivityRepository
import com.android.systemui.statusbar.pipeline.shared.domain.model.ConnectivityCapabilitiesModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * Domain interactor for sharing connectivity state capabilities across SystemUI.
 *
 * It combines capabilities from standard default networks and bandwidth-constrained/restricted
 * networks (e.g. satellite).
 */
@SysUISingleton
class ConnectivityInteractor @Inject constructor(private val repository: ConnectivityRepository) {
    /** Observable for the current set of connectivity icons that should be force-hidden. */
    val forceHiddenSlots: StateFlow<Set<ConnectivitySlot>> = repository.forceHiddenSlots

    /** Observable for the active VCN subscription ID. */
    val vcnSubId: StateFlow<Int?> = repository.vcnSubId

    /**
     * Observable for the capabilities of the active network connection, defaulting to the
     * constrained network when the primary default network is unavailable.
     */
    val connectedNetworkCapabilities: Flow<ConnectivityCapabilitiesModel?> =
        combine(repository.defaultNetworkCapabilities, repository.constrainedNetworkCapabilities) {
            defaultCaps,
            constrainedCaps ->
            defaultCaps ?: constrainedCaps
        }
}
