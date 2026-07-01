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

/**
 * ViewModel for the noise cancellation button in the AV quick actions UI.
 *
 * This button displays the state of the noise cancellation effect and allows the user to toggle the
 * effect on or off when clicked.
 *
 * @property desktopEffectInteractor The interactor providing the desktop audio effects state.
 */
class NoiseCancellationButtonViewModel
@AssistedInject
constructor(
    private val desktopEffectInteractor: DesktopEffectInteractor,
    private val uiEventLogger: UiEventLogger,
) : ButtonViewModel, HydratedActivatable() {

    override val state by
        desktopEffectInteractor.model
            .map {
                ButtonUiState(
                    isEnabled = it.noiseCancellation,
                    mainTitle = com.android.systemui.res.R.string.av_noise_cancellation,
                    image = com.android.systemui.res.R.drawable.ic_mic_noise_cancel_high,
                )
            }
            .hydratedStateOf(initialValue = ButtonUiState())

    override suspend fun onActivated() {
        uiEventLogger.log(AvQuickActionsUiEvent.AV_QUICK_ACTIONS_NOISE_CANCELLATION_SHOWN)
    }

    override suspend fun onDeactivated() {
        uiEventLogger.log(AvQuickActionsUiEvent.AV_QUICK_ACTIONS_NOISE_CANCELLATION_GONE)
    }

    override suspend fun onClick() {
        val nextState = !state.isEnabled
        uiEventLogger.logWithPosition(
            AvQuickActionsUiEvent.AV_QUICK_ACTIONS_NOISE_CANCELLATION_CLICKED,
            /* uid= */ 0,
            /* packageName= */ null,
            if (nextState) AvQuickActionsUiEvent.BUTTON_ENABLED
            else AvQuickActionsUiEvent.BUTTON_DISABLED,
        )
        desktopEffectInteractor.setNoiseCancellation(newValue = nextState)
    }

    /** A factory to be used to create view model instances. */
    @AssistedFactory
    interface Factory {
        fun create(): NoiseCancellationButtonViewModel
    }
}
