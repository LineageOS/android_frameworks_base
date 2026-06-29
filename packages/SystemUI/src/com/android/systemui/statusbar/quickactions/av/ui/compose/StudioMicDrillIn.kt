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

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.Flags
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.res.R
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
    val typography = MaterialTheme.typography
    val colorScheme = MaterialTheme.colorScheme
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
        val directionalAudioIsolationViewModel =
            rememberViewModel("DirectionalAudioIsolationButtonViewModel") {
                viewModel.directionalAudioIsolationButtonViewModelFactory.create()
            }

        val buttonViewModels = buildList {
            add(noiseCancellationViewModel)
            add(studioQualityMicViewModel)
            if (Flags.desktopAvControlsBeamforming() && viewModel.showDirectionalAudioIsolation) {
                add(directionalAudioIsolationViewModel)
            }
        }

        DrillInButtonColumn(
            buttonViewModels = buttonViewModels,
            buttonFactory = { shape: Shape, buttonViewModel: ButtonViewModel ->
                DrillInSwitch(shape = shape, viewModel = buttonViewModel)
            },
            splitSections = false,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_info),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.av_effects_mic_warning),
                style = typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}
