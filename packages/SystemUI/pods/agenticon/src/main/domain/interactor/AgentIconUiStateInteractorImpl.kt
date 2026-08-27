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

package com.android.systemui.agenticon.domain.interactor

import com.android.systemui.agenticon.data.repository.AgentIconUiStateRepository
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AvailableUi
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.chips.domain.interactor.PrivacySensitiveChipInteractor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@SysUISingleton
class AgentIconUiStateInteractorImpl
@Inject
constructor(
    @Background private val backgroundScope: CoroutineScope,
    private val agentIconUiStateRepository: AgentIconUiStateRepository,
    privacySensitiveChipInteractor: PrivacySensitiveChipInteractor,
) : AgentIconUiStateInteractor {

    override val availableUi: StateFlow<AvailableUi> =
        combine(
                agentIconUiStateRepository.availableUi,
                privacySensitiveChipInteractor.hasPrivacySensitiveChip,
            ) { surfaceUi, hasPrivacyChip ->
                computeAvailableUi(surfaceUi, hasPrivacyChip)
            }
            .stateIn(
                scope = backgroundScope,
                started = SharingStarted.Eagerly,
                initialValue = agentIconUiStateRepository.availableUi.value,
            )

    private fun computeAvailableUi(surfaceUi: AvailableUi, hasPrivacyChip: Boolean): AvailableUi {
        return if (hasPrivacyChip) {
            // We are suppressing the UI to max AvailableUi.ICON when a privacy chip is shown
            when (surfaceUi) {
                AvailableUi.NONE -> AvailableUi.NONE
                AvailableUi.ICON,
                AvailableUi.SHORT_WHISPER -> AvailableUi.ICON
            }
        } else {
            surfaceUi
        }
    }

    override fun registerSurface(location: AgentIconLocation) {
        agentIconUiStateRepository.registerSurface(location)
    }

    override fun unregisterSurface(location: AgentIconLocation) {
        agentIconUiStateRepository.unregisterSurface(location)
    }
}
