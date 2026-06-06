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

package com.android.systemui.statusbar.systemstatusicons.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.android.app.displaylib.PerDisplayRepository
import com.android.internal.statusbar.StatusBarIcon
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.systemstatusicons.SystemStatusIconsInCompose
import com.android.systemui.statusbar.systemstatusicons.airplane.ui.viewmodel.AirplaneModeIconViewModel
import com.android.systemui.statusbar.systemstatusicons.alarm.ui.viewmodel.NextAlarmIconViewModel
import com.android.systemui.statusbar.systemstatusicons.bluetooth.ui.viewmodel.BluetoothIconViewModel
import com.android.systemui.statusbar.systemstatusicons.connecteddisplay.ui.viewmodel.ConnectedDisplayIconViewModel
import com.android.systemui.statusbar.systemstatusicons.datasaver.ui.viewmodel.DataSaverIconViewModel
import com.android.systemui.statusbar.systemstatusicons.devicesatellite.ui.viewmodel.DeviceBasedSatelliteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.ExternalSystemStatusIconInteractor
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.OrderedIconSlotNamesInteractor
import com.android.systemui.statusbar.systemstatusicons.domain.interactor.SystemStatusIconBlocklistInteractor
import com.android.systemui.statusbar.systemstatusicons.ethernet.ui.viewmodel.EthernetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.heaset.ui.viewmodel.HeadsetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.hotspot.ui.viewmodel.HotspotIconViewModel
import com.android.systemui.statusbar.systemstatusicons.mobile.ui.viewmodel.MobileSystemStatusIconsViewModel
import com.android.systemui.statusbar.systemstatusicons.profile.ui.viewmodel.ManagedProfileIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.MuteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.VibrateIconViewModel
import com.android.systemui.statusbar.systemstatusicons.shared.SharedSystemStatusIconCache
import com.android.systemui.statusbar.systemstatusicons.tty.ui.viewmodel.TtyIconViewModel
import com.android.systemui.statusbar.systemstatusicons.vpn.ui.viewmodel.VpnIconViewModel
import com.android.systemui.statusbar.systemstatusicons.wifi.ui.viewmodel.WifiIconViewModel
import com.android.systemui.statusbar.systemstatusicons.zenmode.ui.viewmodel.ZenModeIconViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.map

/**
 * ViewModel for managing and displaying a list of system status icons.
 *
 * This ViewModel is responsible for orchestrating the display of various system status icons.
 * Exposes a consolidated list of icons.
 */
interface SystemStatusIconsViewModel {
    /** A list of view models for all system status icons. Should be a hydrated value. */
    val iconViewModels: List<SystemStatusIconViewModel>

    /** Cache for shared system status icons. */
    val sharedSystemStatusIconCache: SharedSystemStatusIconCache

    interface Factory {
        fun create(
            context: Context,
            systemStatusIconBlocklistInteractor: SystemStatusIconBlocklistInteractor,
        ): SystemStatusIconsViewModel
    }
}

class SystemStatusIconsViewModelImpl
@AssistedInject
constructor(
    private val perDisplaySubcomponentRepository: PerDisplayRepository<SystemUIDisplaySubcomponent>,
    @Assisted private val context: Context,
    @Assisted private val systemStatusIconBlocklistInteractor: SystemStatusIconBlocklistInteractor,
    private val orderedIconSlotNamesInteractor: OrderedIconSlotNamesInteractor,
    private val externalSystemStatusIconInteractor: ExternalSystemStatusIconInteractor,
    airplaneModeIconViewModel: AirplaneModeIconViewModel,
    bluetoothIconViewModel: BluetoothIconViewModel,
    connectedDisplayIconViewModel: ConnectedDisplayIconViewModel,
    dataSaverIconViewModel: DataSaverIconViewModel,
    deviceBasedSatelliteIconViewModel: DeviceBasedSatelliteIconViewModel,
    ethernetIconViewModel: EthernetIconViewModel,
    headsetIconViewModel: HeadsetIconViewModel,
    hotspotIconViewModel: HotspotIconViewModel,
    managedProfileIconViewModel: ManagedProfileIconViewModel,
    mobileSystemStatusIconsViewModel: MobileSystemStatusIconsViewModel,
    muteIconViewModel: MuteIconViewModel,
    nextAlarmIconViewModel: NextAlarmIconViewModel,
    ttyIconViewModel: TtyIconViewModel,
    vibrateIconViewModel: VibrateIconViewModel,
    vpnIconViewModel: VpnIconViewModel,
    wifiIconViewModel: WifiIconViewModel,
    zenModeIconViewModel: ZenModeIconViewModel,
) : HydratedActivatable(), SystemStatusIconsViewModel {

    init {
        SystemStatusIconsInCompose.expectInNewMode()
    }

    override val sharedSystemStatusIconCache: SharedSystemStatusIconCache
        get() =
            perDisplaySubcomponentRepository[context.displayId]?.sharedSystemStatusIconCache
                ?: perDisplaySubcomponentRepository
                    .getOrDefault(context.displayId)
                    .sharedSystemStatusIconCache

    override val iconViewModels: List<SystemStatusIconViewModel> by derivedStateOf {
        buildList(capacity = externalIcons.size + unOrderedIconViewModels.size) {
            for (icon in externalIcons) {
                if (icon.visible) add(icon)
            }

            for (viewModel in unOrderedIconViewModels) {
                if (
                    viewModel.visible &&
                        viewModel.slotName !in slotNames &&
                        viewModel.slotName !in blockedSlots
                ) {
                    add(viewModel)
                }
            }

            for (slotName in slotNames) {
                if (slotName in blockedSlots) {
                    continue
                }

                val viewModel = viewModelMap[slotName]
                if (viewModel?.visible == true) {
                    add(viewModel)
                }
            }
        }
    }

    private val unOrderedIconViewModels: List<SystemStatusIconViewModel> =
        listOf(
            airplaneModeIconViewModel,
            bluetoothIconViewModel,
            connectedDisplayIconViewModel,
            dataSaverIconViewModel,
            deviceBasedSatelliteIconViewModel,
            ethernetIconViewModel,
            headsetIconViewModel,
            hotspotIconViewModel,
            managedProfileIconViewModel,
            mobileSystemStatusIconsViewModel,
            muteIconViewModel,
            nextAlarmIconViewModel,
            ttyIconViewModel,
            vibrateIconViewModel,
            vpnIconViewModel,
            wifiIconViewModel,
            zenModeIconViewModel,
        )

    private val viewModelMap: Map<String, SystemStatusIconViewModel> =
        unOrderedIconViewModels.associateBy { it.slotName }

    private val slotNames by
        orderedIconSlotNamesInteractor.orderedIconSlotNames.hydratedStateOf(
            initialValue = emptySet()
        )

    private val blockedSlots by
        systemStatusIconBlocklistInteractor.blockedIconSlots.hydratedStateOf(
            initialValue = emptySet()
        )

    private val externalIcons by
        externalSystemStatusIconInteractor.icons
            .map { icons -> icons.map { ExternalIconViewModel(it.slotName, it.icon) } }
            .hydratedStateOf(initialValue = emptyList())

    @AssistedFactory
    interface Factory : SystemStatusIconsViewModel.Factory {
        override fun create(
            context: Context,
            systemStatusIconBlocklistInteractor: SystemStatusIconBlocklistInteractor,
        ): SystemStatusIconsViewModelImpl
    }

    private data class ExternalIconViewModel(
        override val slotName: String,
        override val statusBarIcon: StatusBarIcon,
        override val visible: Boolean = true,
    ) : SystemStatusIconViewModel.External
}
