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

import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * ViewModel for the studio mic drill-in page in the AV quick actions UI.
 *
 * This ViewModel hosts the factories required to create ViewModels for the individual mic effects
 * (such as noise cancellation and studio-quality mic) and handles navigation back to the main page.
 *
 * @property noiseCancellationButtonViewModelFactory Factory for creating the noise cancellation
 *   button ViewModel.
 * @property studioQualityMicButtonViewModelFactory Factory for creating the studio-quality mic
 *   button ViewModel.
 * @property returnToMainPage Callback to navigate back to the main quick actions page.
 */
class StudioMicDrillInViewModel
@AssistedInject
constructor(
    val noiseCancellationButtonViewModelFactory: NoiseCancellationButtonViewModel.Factory,
    val studioQualityMicButtonViewModelFactory: StudioQualityMicButtonViewModel.Factory,
    @Assisted val returnToMainPage: () -> Unit,
) {

    val drillInTitle = com.android.systemui.res.R.string.av_studio_mic

    /** A factory to be used to create view model instances. */
    @AssistedFactory
    interface Factory {
        fun create(returnToMainPage: () -> Unit): StudioMicDrillInViewModel
    }
}
