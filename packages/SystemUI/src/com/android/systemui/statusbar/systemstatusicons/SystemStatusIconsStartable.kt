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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Startable for system status icons to handle background activation of view models. */
@SysUISingleton
class SystemStatusIconsStartable
@Inject
constructor(
    private val airplaneModeIconViewModel: AirplaneModeIconViewModel,
    private val bluetoothIconViewModel: BluetoothIconViewModel,
    private val connectedDisplayIconViewModel: ConnectedDisplayIconViewModel,
    private val dataSaverIconViewModel: DataSaverIconViewModel,
    private val deviceBasedSatelliteIconViewModel: DeviceBasedSatelliteIconViewModel,
    private val ethernetIconViewModel: EthernetIconViewModel,
    private val headsetIconViewModel: HeadsetIconViewModel,
    private val hotspotIconViewModel: HotspotIconViewModel,
    private val managedProfileIconViewModel: ManagedProfileIconViewModel,
    private val mobileSystemStatusIconsViewModel: MobileSystemStatusIconsViewModel,
    private val muteIconViewModel: MuteIconViewModel,
    private val nextAlarmIconViewModel: NextAlarmIconViewModel,
    private val ttyIconViewModel: TtyIconViewModel,
    private val vibrateIconViewModel: VibrateIconViewModel,
    private val vpnIconViewModel: VpnIconViewModel,
    private val wifiIconViewModel: WifiIconViewModel,
    private val zenModeIconViewModel: ZenModeIconViewModel,
    @Application private val scope: CoroutineScope,
) : CoreStartable {

    override fun start() {
        scope.launch { airplaneModeIconViewModel.activate() }
        scope.launch { bluetoothIconViewModel.activate() }
        scope.launch { connectedDisplayIconViewModel.activate() }
        scope.launch { dataSaverIconViewModel.activate() }
        scope.launch { deviceBasedSatelliteIconViewModel.activate() }
        scope.launch { ethernetIconViewModel.activate() }
        scope.launch { headsetIconViewModel.activate() }
        scope.launch { hotspotIconViewModel.activate() }
        scope.launch { managedProfileIconViewModel.activate() }
        scope.launch { mobileSystemStatusIconsViewModel.activate() }
        scope.launch { muteIconViewModel.activate() }
        scope.launch { nextAlarmIconViewModel.activate() }
        scope.launch { ttyIconViewModel.activate() }
        scope.launch { vibrateIconViewModel.activate() }
        scope.launch { vpnIconViewModel.activate() }
        scope.launch { wifiIconViewModel.activate() }
        scope.launch { zenModeIconViewModel.activate() }
    }
}
