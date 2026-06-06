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
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureMarkupInteractor
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class MarkupColorPickerViewModel
@AssistedInject
constructor(
    private val drawableLoaderViewModel: DrawableLoaderViewModel,
    private val markupInteractor: ScreenCaptureMarkupInteractor,
) :
    HydratedActivatable(),
    PickerViewModel<Int>,
    DrawableLoaderViewModel by drawableLoaderViewModel {

    override val options: List<PickerOptionViewModel<Int>> =
        markupInteractor.availableColors.map { color ->
            PickerOptionViewModel.Color(Color(color), color)
        }
    override val selectedIndex: Int by
        markupInteractor.color
            .map { indexOfModel(it) }
            .hydratedStateOf(
                "MarkupColorPickerViewModel#selectedIndex",
                indexOfModel(markupInteractor.color.value),
            )

    override fun onOptionSelected(option: PickerOptionViewModel<Int>) {
        markupInteractor.setColor(option.model)
    }

    @AssistedFactory
    interface Factory {
        fun create(): MarkupColorPickerViewModel
    }
}
