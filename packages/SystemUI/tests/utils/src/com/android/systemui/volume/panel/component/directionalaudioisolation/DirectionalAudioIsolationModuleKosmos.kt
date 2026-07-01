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

package com.android.systemui.volume.panel.component.directionalaudioisolation

import android.content.applicationContext
import com.android.internal.logging.uiEventLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.statusbar.quickactions.av.domain.interactor.desktopEffectInteractor
import com.android.systemui.volume.panel.component.button.ui.composable.ToggleButtonComponent
import com.android.systemui.volume.panel.component.directionalaudioisolation.domain.DirectionalAudioIsolationAvailabilityCriteria
import com.android.systemui.volume.panel.component.directionalaudioisolation.ui.viewmodel.directionalAudioIsolationViewModel

val Kosmos.directionalAudioIsolationComponent by
    Kosmos.Fixture {
        ToggleButtonComponent(
            directionalAudioIsolationViewModel.buttonViewModel,
            directionalAudioIsolationViewModel::setIsDirectionalAudioIsolationEnabled,
        )
    }

val Kosmos.directionalAudioIsolationAvailabilityCriteria by
    Kosmos.Fixture {
        DirectionalAudioIsolationAvailabilityCriteria(
            context = applicationContext,
            desktopEffectInteractor = desktopEffectInteractor,
            uiEventLogger = uiEventLogger,
        )
    }
