/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the \"License\");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an \"AS IS\" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.brightness.dialog.ui.viewmodel

import android.content.applicationContext
import com.android.systemui.accessibility.domain.interactor.nightDisplayButtonInteractor
import com.android.systemui.brightness.dialog.domain.interactor.brightnessDialogVisibilityInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.volume.dialog.domain.interactor.expandedAudioTileDetailsFeatureInteractor

val Kosmos.brightnessDialogViewModelFactory by Fixture {
    object : BrightnessDialogViewModel.Factory {
        override fun create(): BrightnessDialogViewModel {
            return BrightnessDialogViewModel(
                brightnessDialogVisibilityInteractor = brightnessDialogVisibilityInteractor,
                nightDisplayButtonInteractor = nightDisplayButtonInteractor,
                context = applicationContext,
            )
        }
    }
}

val Kosmos.brightnessDialogViewModel by Fixture { brightnessDialogViewModelFactory.create() }

val Kosmos.brightnessDialogVisibilityViewModel by Fixture {
    BrightnessDialogVisibilityViewModel(
        interactor = brightnessDialogVisibilityInteractor,
        expandedAudioTileDetailsFeatureInteractor = expandedAudioTileDetailsFeatureInteractor,
    )
}
