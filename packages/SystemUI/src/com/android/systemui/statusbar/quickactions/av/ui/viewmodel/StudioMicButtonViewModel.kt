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
import com.android.systemui.Flags
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.av.domain.interactor.DesktopEffectInteractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

/**
 * ViewModel for the studio mic button in the AV quick actions UI.
 *
 * This button displays the current summary state of studio mic effects (such as noise cancellation
 * and studio-quality mic) and navigates to the studio mic drill-in page when clicked.
 *
 * @property desktopEffectInteractor The interactor providing the desktop audio effects state.
 * @property setCurrentPage Callback to navigate to a different page in the quick actions UI.
 */
class StudioMicButtonViewModel
@AssistedInject
constructor(
    private val desktopEffectInteractor: DesktopEffectInteractor,
    @Assisted private val setCurrentPage: (PageType) -> Unit,
) : ButtonViewModel, HydratedActivatable() {
    override val state by
        desktopEffectInteractor.model
            .map {
                val activeEffectCount =
                    listOf(
                            it.noiseCancellation,
                            it.studioQualityMic,
                            Flags.desktopAvControlsBeamforming() &&
                                it.directionalAudioIsolationSupported &&
                                it.directionalAudioIsolation,
                        )
                        .count { it }

                var subTitleRes = R.string.av_studio_look_effects
                var subTitleArgVal: Int? = activeEffectCount

                if (Flags.desktopAvControlsStudioMicDrillIn()) {
                    subTitleRes =
                        when (activeEffectCount) {
                            1 ->
                                if (it.noiseCancellation) {
                                    R.string.av_noise_cancellation
                                } else if (it.studioQualityMic) {
                                    R.string.av_studio_quality_mic
                                } else {
                                    R.string.av_directional_audio_isolation
                                }
                            else -> R.string.av_studio_look_effects
                        }
                    subTitleArgVal = if (activeEffectCount > 1) activeEffectCount else null
                }

                ButtonUiState(
                    isEnabled = activeEffectCount > 0,
                    mainTitle = R.string.av_studio_mic,
                    subTitle = subTitleRes,
                    subTitleArg = subTitleArgVal,
                    image = R.drawable.gs_mic_detect_auto,
                )
            }
            .hydratedStateOf(initialValue = ButtonUiState())

    override suspend fun onClick() {
        setCurrentPage(PageType.STUDIO_MIC)
    }

    /** A factory to be used to create view model instances. */
    @AssistedFactory
    interface Factory {
        fun create(setCurrentPage: (PageType) -> Unit): StudioMicButtonViewModel
    }
}
