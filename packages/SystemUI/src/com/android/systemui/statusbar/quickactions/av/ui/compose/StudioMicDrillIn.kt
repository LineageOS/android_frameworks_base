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
import com.android.systemui.statusbar.quickactions.av.ui.viewmodel.StudioMicDrillInViewModel

/**
 * Composable UI for the studio mic drill-in page.
 *
 * This page displays detailed studio mic settings, providing toggle switches for individual audio
 * effects such as noise cancellation and studio-quality mic.
 *
 * @param viewModelFactory Factory used to instantiate the [StudioMicDrillInViewModel].
 * @param returnToMainPage Callback invoked when the user navigates back to the main page.
 * @param modifier Modifier to be applied to the drill-in layout.
 */
@Composable
fun StudioMicDrillIn(
    viewModelFactory: StudioMicDrillInViewModel.Factory,
    returnToMainPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: StudioMicDrillInViewModel =
        rememberViewModel("StudioMicDrillIn.viewModel", key = returnToMainPage) {
            viewModelFactory.create(returnToMainPage)
        }
    DrillIn(
        drillInTitle = stringResource(viewModel.drillInTitle),
        returnToMainPage = { viewModel.returnToMainPage() },
        modifier = modifier,
    ) {
        val noiseCancellationViewModel =
            rememberViewModel("NoiseCancellationButtonViewModel") {
                viewModel.noiseCancellationButtonViewModelFactory.create()
            }
        val studioQualityMicViewModel =
            rememberViewModel("StudioQualityMicButtonViewModel") {
                viewModel.studioQualityMicButtonViewModelFactory.create()
            }
        val buttonViewModels = buildList {
            add(noiseCancellationViewModel)
            add(studioQualityMicViewModel)
        }

        DrillInButtonColumn(
            buttonViewModels = buttonViewModels,
            buttonFactory = { shape: Shape, buttonViewModel: ButtonViewModel ->
                StudioLookSwitch(shape = shape, viewModel = buttonViewModel)
            },
            splitSections = false,
        )
    }
}
