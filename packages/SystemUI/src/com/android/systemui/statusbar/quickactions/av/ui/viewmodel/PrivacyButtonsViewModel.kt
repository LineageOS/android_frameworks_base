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

package com.android.systemui.statusbar.quickactions.av.ui.viewmodel

import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent.DisplayAware
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.quickactions.av.domain.interactor.AvControlsChipInteractor
import com.android.systemui.statusbar.quickactions.sharescreen.domain.interactor.ShareScreenPrivacyIndicatorInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

class PrivacyButtonsViewModel
@AssistedInject
constructor(
    @DisplayAware avControlsChipInteractor: AvControlsChipInteractor,
    shareScreenPrivacyIndicatorInteractor: ShareScreenPrivacyIndicatorInteractor,
) : HydratedActivatable() {

    val buttons: List<PrivacyButtonState> by
        avControlsChipInteractor.model
            .map {
                if (it.isScreenSharing) {
                    listOf(
                        PrivacyButtonState(
                            icon = AvControlsChipViewModel.SHARE_SCREEN_DRAWABLE,
                            contentDescription =
                                com.android.systemui.res.R.string
                                    .screen_share_privacy_indicator_stop_sharing,
                            onClick = { shareScreenPrivacyIndicatorInteractor.stopShare() },
                        )
                    )
                } else {
                    emptyList()
                }
            }
            .hydratedStateOf(initialValue = emptyList())

    @AssistedFactory
    interface Factory {
        fun create(): PrivacyButtonsViewModel
    }
}

data class PrivacyButtonState(val icon: Int, val contentDescription: Int, val onClick: () -> Unit)
