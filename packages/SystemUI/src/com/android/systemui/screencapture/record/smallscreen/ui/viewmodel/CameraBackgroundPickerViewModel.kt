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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import com.android.systemui.screencapture.record.camera.domain.interactor.ScreenCaptureCameraTooltipsInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.ScreenRecordCameraInteractor
import com.android.systemui.screencapture.record.camera.domain.model.CameraBackground
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class CameraBackgroundPickerViewModel
@AssistedInject
constructor(
    private val drawableLoaderViewModel: DrawableLoaderViewModel,
    private val cameraInteractor: ScreenRecordCameraInteractor,
    private val screenCaptureCameraTooltipsInteractor: ScreenCaptureCameraTooltipsInteractor,
) :
    HydratedActivatable(),
    PickerViewModel<CameraBackground>,
    DrawableLoaderViewModel by drawableLoaderViewModel {

    override val options: List<PickerOptionViewModel<CameraBackground>> =
        cameraInteractor.cameraBackgrounds.map { background ->
            when (background) {
                is CameraBackground.Disabled ->
                    PickerOptionViewModel.Icon(
                        Icon.Resource(R.drawable.ic_transparent, null),
                        background,
                    )

                is CameraBackground.Enabled -> {
                    screenCaptureCameraTooltipsInteractor.setTooltip(CameraTooltip.ChangeShape)
                    PickerOptionViewModel.Color(Color(background.color), background)
                }
            }
        }
    override val selectedIndex: Int by
        cameraInteractor.cameraBackground
            .map { background -> indexOfModel(background) }
            .hydratedStateOf(
                "CameraBackgroundColorPickerViewModel#selectedIndex",
                indexOfModel(cameraInteractor.cameraBackground.value),
            )

    override fun onOptionSelected(option: PickerOptionViewModel<CameraBackground>) {
        cameraInteractor.setBackground(option.model)
    }

    @AssistedFactory
    interface Factory {
        fun create(): CameraBackgroundPickerViewModel
    }
}
