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

package com.android.systemui.statusbar.quickactions.av.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.ButtonViewModel
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.StudioLookDrillInViewModel

@Composable
fun StudioLookDrillIn(
    viewModelFactory: StudioLookDrillInViewModel.Factory,
    returnToMainPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: StudioLookDrillInViewModel =
        rememberViewModel("StudioLookDrillIn.viewModel", key = returnToMainPage) {
            viewModelFactory.create(returnToMainPage)
        }
    DrillIn(
        drillInTitle = stringResource(viewModel.drillInTitle),
        returnToMainPage = { viewModel.returnToMainPage() },
        modifier = modifier,
    ) {
        val portraitRelightButtonViewModel =
            rememberViewModel("PortraitRelightButtonViewModel") {
                viewModel.portraitRelightButtonViewModelFactory.create()
            }
        val faceRetouchButtonViewModel =
            rememberViewModel("faceRetouchButtonViewModel") {
                viewModel.faceRetouchButtonViewModelFactory.create()
            }

        DrillInButtonColumn(
            buttonViewModels = listOf(portraitRelightButtonViewModel, faceRetouchButtonViewModel),
            buttonFactory = { shape: Shape, buttonViewModel: ButtonViewModel ->
                DrillInSwitch(shape = shape, viewModel = buttonViewModel)
            },
            splitSections = false,
        )
    }
}
