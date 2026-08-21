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

package com.android.systemui.statusbar.quickactions.av.ui.viewmodel

import androidx.compose.runtime.getValue
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.av.domain.interactor.AvControlsChipInteractor
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorActivityModel
import com.android.systemui.statusbar.quickactions.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

/** ViewModel for the VC Privacy Chip */
class AvControlsChipViewModel
@AssistedInject
constructor(
    @DisplayAware avControlsChipInteractor: AvControlsChipInteractor,
    private val popupViewModelFactory: AvControlsPopupViewModel.Factory,
) : QuickActionChipViewModel, HydratedActivatable() {
    companion object {
        const val PRIVACY_CHIP_RES_ID = "privacy_chip"
        val CAMERA_DRAWABLE: Int = R.drawable.av_controls_chip_camera
        val MICROPHONE_DRAWABLE: Int = R.drawable.av_controls_chip_mic
        val SHARE_SCREEN_DRAWABLE: Int = R.drawable.ic_share_screen
    }

    override val chip: QuickActionChipModel by
        avControlsChipInteractor.model
            .map { toPopupChipModel(it) }
            .hydratedStateOf(
                initialValue = QuickActionChipModel.Hidden(QuickActionChipId.AvControlsIndicator)
            )

    private fun toPopupChipModel(avControlsChipModel: AvControlsChipModel): QuickActionChipModel {
        val chipId = QuickActionChipId.AvControlsIndicator
        val hasActiveSensors = avControlsChipModel.sensorActivityModel is SensorActivityModel.Active

        return if (hasActiveSensors || avControlsChipModel.isScreenSharing) {
            QuickActionChipModel.PopupChip(
                chipId = chipId,
                chipResId = PRIVACY_CHIP_RES_ID,
                icons = getChipIcons(avControlsChipModel),
                chipContent = null,
                colors = ChipColors.AvControlsTheme,
                contentDescription = contentDescription(avControlsChipModel),
                popupViewModelFactory = popupViewModelFactory,
            )
        } else {
            QuickActionChipModel.Hidden(chipId)
        }
    }

    private fun contentDescription(avControlsChipModel: AvControlsChipModel): ContentDescription {
        val sensorActivityModel = avControlsChipModel.sensorActivityModel
        val isSharing = avControlsChipModel.isScreenSharing

        val description =
            if (sensorActivityModel is SensorActivityModel.Active) {
                when (sensorActivityModel.sensors) {
                    SensorActivityModel.Active.Sensors.CAMERA ->
                        if (isSharing) R.string.accessibility_camera_and_screen_sharing_in_use
                        else R.string.accessibility_camera_in_use

                    SensorActivityModel.Active.Sensors.MICROPHONE ->
                        if (isSharing) R.string.accessibility_microphone_and_screen_sharing_in_use
                        else R.string.accessibility_microphone_in_use

                    SensorActivityModel.Active.Sensors.CAMERA_AND_MICROPHONE ->
                        if (isSharing)
                            R.string.accessibility_camera_microphone_and_screen_sharing_in_use
                        else R.string.accessibility_camera_and_microphone_in_use
                }
            } else {
                R.string.share_screen_privacy_indicator_accessibility_label
            }

        return ContentDescription.Resource(description)
    }

    private fun getChipIcons(avControlsChipModel: AvControlsChipModel): List<ChipIcon> {
        val iconList = mutableListOf<Int>()
        val sensorActivityModel = avControlsChipModel.sensorActivityModel

        if (sensorActivityModel is SensorActivityModel.Active) {
            when (sensorActivityModel.sensors) {
                SensorActivityModel.Active.Sensors.CAMERA -> iconList.add(CAMERA_DRAWABLE)
                SensorActivityModel.Active.Sensors.MICROPHONE -> iconList.add(MICROPHONE_DRAWABLE)
                SensorActivityModel.Active.Sensors.CAMERA_AND_MICROPHONE -> {
                    iconList.add(CAMERA_DRAWABLE)
                    iconList.add(MICROPHONE_DRAWABLE)
                }
            }
        }

        if (avControlsChipModel.isScreenSharing) {
            iconList.add(SHARE_SCREEN_DRAWABLE)
        }

        return iconList.map {
            // TODO(b/414566470): Add content description for accessibility.
            ChipIcon(Icon.Resource(resId = it, contentDescription = null))
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): AvControlsChipViewModel
    }
}
