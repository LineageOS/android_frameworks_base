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

package com.android.systemui.agenticon.data.repository

import com.android.internal.annotations.GuardedBy
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@SysUISingleton
class AgentIconUiStateRepository @Inject constructor() {
    @GuardedBy("surfaceCounts") private val surfaceCounts = mutableMapOf<AgentIconLocation, Int>()

    private val _availableUi = MutableStateFlow(AvailableUi.NONE)
    val availableUi: StateFlow<AvailableUi> = _availableUi.asStateFlow()

    fun registerSurface(location: AgentIconLocation) {
        synchronized(surfaceCounts) {
            val currentCount = surfaceCounts[location] ?: 0
            surfaceCounts[location] = currentCount + 1
            updateActiveUiLocked()
        }
    }

    fun unregisterSurface(location: AgentIconLocation) {
        synchronized(surfaceCounts) {
            val currentCount = surfaceCounts[location] ?: 0
            if (currentCount <= 1) {
                surfaceCounts.remove(location)
            } else {
                surfaceCounts[location] = currentCount - 1
            }
            updateActiveUiLocked()
        }
    }

    @GuardedBy("surfaceCounts")
    private fun updateActiveUiLocked() {
        _availableUi.value =
            surfaceCounts.keys.maxByOrNull { it.supportedUi.order }?.supportedUi ?: AvailableUi.NONE
    }
}
