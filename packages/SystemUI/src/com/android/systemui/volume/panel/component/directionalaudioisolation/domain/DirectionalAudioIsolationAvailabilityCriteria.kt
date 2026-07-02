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

package com.android.systemui.volume.panel.component.directionalaudioisolation.domain

import android.content.Context
import com.android.internal.logging.UiEventLogger
import com.android.systemui.Flags
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import com.android.systemui.volume.panel.dagger.scope.VolumePanelScope
import com.android.systemui.volume.panel.domain.ComponentAvailabilityCriteria
import com.android.systemui.volume.panel.ui.VolumePanelUiEvent
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

@VolumePanelScope
class DirectionalAudioIsolationAvailabilityCriteria
@Inject
constructor(
    private val context: Context,
    private val desktopEffectInteractor: DesktopEffectInteractor,
    private val uiEventLogger: UiEventLogger,
) : ComponentAvailabilityCriteria {

    private val availability =
        if (
            context.resources.getBoolean(
                com.android.systemui.res.R.bool.config_enableDesktopVCEffects
            ) && Flags.desktopAvControlsBeamforming()
        ) {
            desktopEffectInteractor.model
                .map { it.directionalAudioIsolationSupported }
                .distinctUntilChanged()
                .onEach { visible ->
                    if (visible) {
                        uiEventLogger.log(
                            VolumePanelUiEvent.VOLUME_PANEL_DIRECTIONAL_AUDIO_ISOLATION_SHOWN
                        )
                    }
                }
        } else {
            flowOf(false)
        }

    override fun isAvailable(): Flow<Boolean> = availability
}
