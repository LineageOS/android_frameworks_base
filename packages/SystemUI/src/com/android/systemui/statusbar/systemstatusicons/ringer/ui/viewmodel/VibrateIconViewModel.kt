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

package com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel

import android.content.Context
import android.media.AudioManager
import androidx.compose.runtime.getValue
import com.android.settingslib.volume.domain.interactor.AudioVolumeInteractor
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.ui.viewmodel.SystemStatusIconViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.map

/**
 * View model for the vibrate system status icon. Emits an icon when the ringer is set to vibrate.
 * Null icon otherwise.
 */
@SysUISingleton
class VibrateIconViewModel
@Inject
constructor(@Application context: Context, interactor: AudioVolumeInteractor) :
    SystemStatusIconViewModel.Default, HydratedActivatable() {

    init {
        SystemStatusIconsInCompose.expectInNewMode()
    }

    override val slotName = context.getString(com.android.internal.R.string.status_bar_volume)

    override val visible: Boolean by
        interactor.ringerMode
            .map { it.value == AudioManager.RINGER_MODE_VIBRATE }
            .hydratedStateOf(traceName = "SystemStatus.vibrateVisible", initialValue = false)

    override val icon: Icon?
        get() = visible.toUiState()

    private fun Boolean.toUiState(): Icon? =
        if (this) {
            Icon.Resource(
                resId = R.drawable.stat_sys_ringer_vibrate,
                contentDescription =
                    ContentDescription.Resource(R.string.accessibility_ringer_vibrate),
            )
        } else {
            null
        }
}
