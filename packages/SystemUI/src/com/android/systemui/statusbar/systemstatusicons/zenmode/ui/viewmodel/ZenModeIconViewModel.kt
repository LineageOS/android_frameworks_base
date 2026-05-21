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

package com.android.systemui.statusbar.systemstatusicons.zenmode.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.statusbar.policy.domain.model.ZenModeInfo
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.IconSpecs
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel
import javax.inject.Inject

/**
 * ViewModel for the Zen Mode system status icon. Observes the current Zen mode state and provides
 * an appropriate [Icon] model for display.
 */
@SysUISingleton
class ZenModeIconViewModel
@Inject
constructor(@Application private val context: Context, interactor: ZenModeInteractor) :
    SystemStatusIconViewModel.Default, HydratedActivatable() {

    override val slotName = context.getString(com.android.internal.R.string.status_bar_zen)

    override val iconSpecs: IconSpecs =
        IconSpecs(heightRes = R.dimen.status_bar_composable_icon_height_with_embedded_padding)

    private val zenModeState: ZenModeInfo? by
        interactor.mainActiveMode.hydratedStateOf(
            traceName = "SystemStatus.zenModeState",
            initialValue = null,
        )

    override val visible: Boolean
        get() = zenModeState != null

    override val icon: Icon?
        get() = zenModeState?.icon
}
