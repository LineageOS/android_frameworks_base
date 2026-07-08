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

package com.android.systemui.occluded.ui.viewmodel

import android.content.res.mainResources
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.scene.ui.viewmodel.OccludedUserActionsViewModel
import com.android.systemui.shade.domain.interactor.shadeModeInteractor

val Kosmos.occludedUserActionsViewModel by Fixture {
    OccludedUserActionsViewModel(
        shadeModeInteractor = shadeModeInteractor,
        resources = mainResources,
    )
}

val Kosmos.occludedUserActionsViewModelFactory by Fixture {
    object : OccludedUserActionsViewModel.Factory {
        override fun create(): OccludedUserActionsViewModel {
            return occludedUserActionsViewModel
        }
    }
}
