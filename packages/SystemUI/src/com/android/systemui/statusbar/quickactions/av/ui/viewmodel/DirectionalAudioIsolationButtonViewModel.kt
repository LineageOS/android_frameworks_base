/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.av.ui.viewmodel

import androidx.compose.runtime.getValue
import com.android.internal.logging.UiEventLogger
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import com.android.systemui.statusbar.quickactions.av.shared.uievents.AvQuickActionsUiEvent
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class DirectionalAudioIsolationButtonViewModel
@AssistedInject
constructor(
    private val desktopEffectInteractor: DesktopEffectInteractor,
    private val uiEventLogger: UiEventLogger,
) : ButtonViewModel, HydratedActivatable() {

    override val state by
        desktopEffectInteractor.model
            .map {
                ButtonUiState(
                    isEnabled = it.directionalAudioIsolation,
                    mainTitle = com.android.systemui.res.R.string.av_directional_audio_isolation,
                    image = com.android.systemui.res.R.drawable.ic_frame_person_mic,
                )
            }
            .hydratedStateOf(initialValue = ButtonUiState())

    override suspend fun onActivated() {
        uiEventLogger.log(AvQuickActionsUiEvent.AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_SHOWN)
    }

    override suspend fun onDeactivated() {
        uiEventLogger.log(AvQuickActionsUiEvent.AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_GONE)
    }

    override suspend fun onClick() {
        val nextState = !state.isEnabled
        uiEventLogger.logWithPosition(
            AvQuickActionsUiEvent.AV_QUICK_ACTIONS_DIRECTIONAL_AUDIO_ISOLATION_CLICKED,
            /* uid= */ 0,
            /* packageName= */ null,
            if (nextState) AvQuickActionsUiEvent.BUTTON_ENABLED
            else AvQuickActionsUiEvent.BUTTON_DISABLED,
        )
        desktopEffectInteractor.setDirectionalAudioIsolation(newValue = nextState)
    }

    /** A factory to be used to create view model instances. */
    @AssistedFactory
    interface Factory {
        fun create(): DirectionalAudioIsolationButtonViewModel
    }
}
