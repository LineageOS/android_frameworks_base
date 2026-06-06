/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import com.android.systemui.haptics.msdl.tileHapticsViewModelFactory
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.qs.panels.ui.viewmodel.detailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.editModeHapticsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.iconTilesViewModel
import com.android.systemui.qs.panels.ui.viewmodel.infiniteGridViewModelFactory
import com.android.systemui.qs.panels.ui.viewmodel.textFeedbackContentViewModelFactory
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor

val Kosmos.infiniteGridLayout by
    Kosmos.Fixture {
        InfiniteGridLayout(
            detailsViewModel,
            iconTilesViewModel,
            infiniteGridViewModelFactory,
            textFeedbackContentViewModelFactory,
            tileHapticsViewModelFactory,
            fakeShadeModeInteractor,
            editModeHapticsViewModel,
        )
    }
