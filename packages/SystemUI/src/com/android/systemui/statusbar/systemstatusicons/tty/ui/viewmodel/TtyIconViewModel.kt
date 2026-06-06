/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.systemstatusicons.tty.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.domain.interactor.TtyStatusInteractor
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel
import javax.inject.Inject

/**
 * View model for the TTY system status icon. Emits a TTY icon when TTY is enabled. Null icon
 * otherwise.
 */
@SysUISingleton
class TtyIconViewModel
@Inject
constructor(@Application context: Context, interactor: TtyStatusInteractor) :
    SystemStatusIconViewModel.Default, HydratedActivatable() {
    init {
        SystemStatusIconsInCompose.expectInNewMode()
    }

    override val slotName = context.getString(com.android.internal.R.string.status_bar_tty)

    override val visible by
        interactor.isEnabled.hydratedStateOf(
            traceName = "SystemStatus.ttyVisible",
            initialValue = false,
        )

    override val icon: Icon?
        get() = visible.toUiState()

    private fun Boolean.toUiState(): Icon? =
        if (this) {
            Icon.Resource(
                resId = R.drawable.stat_sys_tty_mode,
                contentDescription = ContentDescription.Resource(R.string.accessibility_tty_enabled),
            )
        } else {
            null
        }
}
