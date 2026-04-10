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

package com.android.systemui.brightness.dialog.domain.interactor

import com.android.systemui.accessibility.data.repository.accessibilityRepository
import com.android.systemui.brightness.dialog.data.repository.brightnessDialogVisibilityRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.volume.dialog.data.repository.volumeDialogVisibilityRepository

val Kosmos.brightnessDialogVisibilityInteractorImpl by Fixture {
    BrightnessDialogVisibilityInteractorImpl(
        backgroundScope = backgroundScope,
        repository = brightnessDialogVisibilityRepository,
        shadeInteractor = shadeInteractor,
        volumeDialogVisibilityRepository = volumeDialogVisibilityRepository,
        accessibilityRepository = accessibilityRepository,
    )
}

val Kosmos.brightnessDialogVisibilityInteractor: BrightnessDialogVisibilityInteractor by Fixture {
    brightnessDialogVisibilityInteractorImpl
}
