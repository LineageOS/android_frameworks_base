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

package com.android.systemui.statusbar.systemstatusicons

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.statusbar.systemstatusicons.airplane.ui.viewmodel.AirplaneModeIconViewModel
import com.android.systemui.statusbar.systemstatusicons.alarm.ui.viewmodel.NextAlarmIconViewModel
import com.android.systemui.statusbar.systemstatusicons.bluetooth.ui.viewmodel.BluetoothIconViewModel
import com.android.systemui.statusbar.systemstatusicons.connecteddisplay.ui.viewmodel.ConnectedDisplayIconViewModel
import com.android.systemui.statusbar.systemstatusicons.datasaver.ui.viewmodel.DataSaverIconViewModel
import com.android.systemui.statusbar.systemstatusicons.devicesatellite.ui.viewmodel.DeviceBasedSatelliteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ethernet.ui.viewmodel.EthernetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.heaset.ui.viewmodel.HeadsetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.hotspot.ui.viewmodel.HotspotIconViewModel
import com.android.systemui.statusbar.systemstatusicons.mobile.ui.viewmodel.MobileSystemStatusIconsViewModel
import com.android.systemui.statusbar.systemstatusicons.profile.ui.viewmodel.ManagedProfileIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.MuteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.VibrateIconViewModel
import com.android.systemui.statusbar.systemstatusicons.tty.ui.viewmodel.TtyIconViewModel
import com.android.systemui.statusbar.systemstatusicons.vpn.ui.viewmodel.VpnIconViewModel
import com.android.systemui.statusbar.systemstatusicons.wifi.ui.viewmodel.WifiIconViewModel
import com.android.systemui.statusbar.systemstatusicons.zenmode.ui.viewmodel.ZenModeIconViewModel
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Startable for system status icons to handle background activation of view models. */
@SysUISingleton
class SystemStatusIconsStartable
@Inject
constructor(
    private val airplaneModeIconViewModel: Provider<AirplaneModeIconViewModel>,
    private val bluetoothIconViewModel: Provider<BluetoothIconViewModel>,
    private val connectedDisplayIconViewModel: Provider<ConnectedDisplayIconViewModel>,
    private val dataSaverIconViewModel: Provider<DataSaverIconViewModel>,
    private val deviceBasedSatelliteIconViewModel: Provider<DeviceBasedSatelliteIconViewModel>,
    private val ethernetIconViewModel: Provider<EthernetIconViewModel>,
    private val headsetIconViewModel: Provider<HeadsetIconViewModel>,
    private val hotspotIconViewModel: Provider<HotspotIconViewModel>,
    private val managedProfileIconViewModel: Provider<ManagedProfileIconViewModel>,
    private val mobileSystemStatusIconsViewModel: Provider<MobileSystemStatusIconsViewModel>,
    private val muteIconViewModel: Provider<MuteIconViewModel>,
    private val nextAlarmIconViewModel: Provider<NextAlarmIconViewModel>,
    private val ttyIconViewModel: Provider<TtyIconViewModel>,
    private val vibrateIconViewModel: Provider<VibrateIconViewModel>,
    private val vpnIconViewModel: Provider<VpnIconViewModel>,
    private val wifiIconViewModel: Provider<WifiIconViewModel>,
    private val zenModeIconViewModel: Provider<ZenModeIconViewModel>,
    @Application private val scope: CoroutineScope,
) : CoreStartable {

    override fun start() {
        if (!SystemStatusIconsInCompose.isEnabled) {
            return
        }
        scope.launch { airplaneModeIconViewModel.get().activate() }
        scope.launch { bluetoothIconViewModel.get().activate() }
        scope.launch { connectedDisplayIconViewModel.get().activate() }
        scope.launch { dataSaverIconViewModel.get().activate() }
        scope.launch { deviceBasedSatelliteIconViewModel.get().activate() }
        scope.launch { ethernetIconViewModel.get().activate() }
        scope.launch { headsetIconViewModel.get().activate() }
        scope.launch { hotspotIconViewModel.get().activate() }
        scope.launch { managedProfileIconViewModel.get().activate() }
        scope.launch { mobileSystemStatusIconsViewModel.get().activate() }
        scope.launch { muteIconViewModel.get().activate() }
        scope.launch { nextAlarmIconViewModel.get().activate() }
        scope.launch { ttyIconViewModel.get().activate() }
        scope.launch { vibrateIconViewModel.get().activate() }
        scope.launch { vpnIconViewModel.get().activate() }
        scope.launch { wifiIconViewModel.get().activate() }
        scope.launch { zenModeIconViewModel.get().activate() }
    }
}
