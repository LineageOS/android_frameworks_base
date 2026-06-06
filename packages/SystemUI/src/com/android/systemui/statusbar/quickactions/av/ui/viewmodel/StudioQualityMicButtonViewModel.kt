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
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

/**
 * ViewModel for the studio-quality mic button in the AV quick actions UI.
 *
 * This button displays the state of the studio-quality mic effect and allows the user to toggle the
 * effect on or off when clicked.
 *
 * @property desktopEffectInteractor The interactor providing the desktop audio effects state.
 */
class StudioQualityMicButtonViewModel
@AssistedInject
constructor(private val desktopEffectInteractor: DesktopEffectInteractor) :
    ButtonViewModel, HydratedActivatable() {

    override val state by
        desktopEffectInteractor.model
            .map {
                ButtonUiState(
                    isEnabled = it.studioQualityMic,
                    mainTitle = com.android.systemui.res.R.string.av_studio_quality_mic,
                    image = com.android.systemui.res.R.drawable.ic_voice_selection,
                )
            }
            .hydratedStateOf(initialValue = ButtonUiState())

    override suspend fun onClick() {
        desktopEffectInteractor.setStudioQualityMic(newValue = !state.isEnabled)
    }

    /** A factory to be used to create view model instances. */
    @AssistedFactory
    interface Factory {
        fun create(): StudioQualityMicButtonViewModel
    }
}
