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

import androidx.compose.ui.graphics.Color as ComposeColor
import com.android.systemui.common.shared.model.Icon as IconModel

sealed interface PickerOptionViewModel<MODEL_TYPE> {

    val model: MODEL_TYPE

    data class Color<MODEL_TYPE>(val color: ComposeColor, override val model: MODEL_TYPE) :
        PickerOptionViewModel<MODEL_TYPE>

    data class Icon<MODEL_TYPE>(val icon: IconModel, override val model: MODEL_TYPE) :
        PickerOptionViewModel<MODEL_TYPE>
}

interface PickerViewModel<MODEL_TYPE> {

    val options: List<PickerOptionViewModel<MODEL_TYPE>>
    val selectedIndex: Int

    fun onOptionSelected(option: PickerOptionViewModel<MODEL_TYPE>)
}

fun <MODEL_TYPE> PickerViewModel<MODEL_TYPE>.indexOfModel(model: MODEL_TYPE): Int =
    options.indexOfFirst { it.model == model }

val <MODEL_TYPE> PickerViewModel<MODEL_TYPE>.selectedOption: PickerOptionViewModel<MODEL_TYPE>
    get() = options[selectedIndex]
