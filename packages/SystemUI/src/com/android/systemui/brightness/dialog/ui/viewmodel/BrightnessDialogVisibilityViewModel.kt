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

package com.android.systemui.brightness.dialog.ui.viewmodel

import com.android.systemui.brightness.dialog.domain.interactor.BrightnessDialogVisibilityInteractor
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.volume.dialog.domain.interactor.ExpandedAudioTileDetailsFeatureInteractor
import javax.inject.Inject

/** Viewmodel responsible for handling the visibility state of the brightness dialog */
@SysUISingleton
class BrightnessDialogVisibilityViewModel
@Inject
constructor(
    private val interactor: BrightnessDialogVisibilityInteractor,
    private val expandedAudioTileDetailsFeatureInteractor: ExpandedAudioTileDetailsFeatureInteractor,
) {
    val state: BrightnessDialogVisibilityModel
        get() = interactor.state

    val isExpandedAudioTileDetailsEnabled: Boolean =
        expandedAudioTileDetailsFeatureInteractor.isEnabled()

    fun hide() {
        interactor.hide()
    }
}
