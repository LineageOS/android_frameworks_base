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

import android.content.Context
import android.hardware.display.ColorDisplayManager
import androidx.compose.runtime.getValue
import com.android.systemui.accessibility.domain.interactor.NightDisplayButtonInteractor
import com.android.systemui.brightness.dialog.domain.interactor.BrightnessDialogVisibilityInteractor
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class BrightnessDialogViewModel
@AssistedInject
constructor(
    private val brightnessDialogVisibilityInteractor: BrightnessDialogVisibilityInteractor,
    private val nightDisplayButtonInteractor: NightDisplayButtonInteractor,
    @Application private val context: Context,
) : HydratedActivatable(enableEnqueuedActivations = true) {

    val isNightLightActivated by
        nightDisplayButtonInteractor.nightDisplayState
            .map { it.isActivated }
            .hydratedStateOf(initialValue = false)

    val isNightLightButtonVisible: Boolean
        get() =
            context.resources.getBoolean(
                R.bool.config_qsShowNightLightButtonNextToBrightnessSlider
            ) && ColorDisplayManager.isNightDisplayAvailable(context)

    fun toggleNightLight() {
        enqueueOnActivatedScope {
            nightDisplayButtonInteractor.setNightDisplayActivated(!isNightLightActivated)
        }
    }

    fun onUserInteraction(isPressed: Boolean) {
        brightnessDialogVisibilityInteractor.onUserInteraction(isPressed)
    }

    @AssistedFactory
    interface Factory {
        fun create(): BrightnessDialogViewModel
    }
}
