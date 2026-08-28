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

package com.android.systemui.supervision.ui.composable

import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.supervision.domain.interactor.supervisionInteractor
import com.android.systemui.supervision.ui.viewmodel.SupervisionUserActionsViewModel
import com.android.systemui.supervision.ui.viewmodel.SupervisionViewModel

val Kosmos.supervisionViewModelFactory by Fixture {
    object : SupervisionViewModel.Factory {
        override fun create(): SupervisionViewModel {
            return SupervisionViewModel(
                supervisionInteractor = supervisionInteractor,
                deviceEntryInteractor = deviceEntryInteractor,
            )
        }
    }
}

val Kosmos.supervisionUserActionsViewModelFactory by Fixture {
    object : SupervisionUserActionsViewModel.Factory {
        override fun create(): SupervisionUserActionsViewModel {
            return SupervisionUserActionsViewModel(supervisionInteractor = supervisionInteractor)
        }
    }
}

val Kosmos.supervisionScene by Fixture {
    SupervisionScene(
        viewModelFactory = supervisionViewModelFactory,
        actionsViewModelFactory = supervisionUserActionsViewModelFactory,
    )
}
