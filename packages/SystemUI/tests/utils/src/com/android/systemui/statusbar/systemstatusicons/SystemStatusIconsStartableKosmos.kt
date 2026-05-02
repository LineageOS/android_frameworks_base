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

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.statusbar.systemstatusicons.airplane.ui.viewmodel.airplaneModeIconViewModel
import com.android.systemui.statusbar.systemstatusicons.alarm.ui.viewmodel.nextAlarmIconViewModel
import com.android.systemui.statusbar.systemstatusicons.bluetooth.ui.viewmodel.bluetoothIconViewModel
import com.android.systemui.statusbar.systemstatusicons.connecteddisplay.ui.viewmodel.connectedDisplayIconViewModel
import com.android.systemui.statusbar.systemstatusicons.datasaver.ui.viewmodel.dataSaverIconViewModel
import com.android.systemui.statusbar.systemstatusicons.devicesatellite.ui.viewmodel.deviceBasedSatelliteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ethernet.ui.viewmodel.ethernetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.headset.ui.viewmodel.headsetIconViewModel
import com.android.systemui.statusbar.systemstatusicons.hotspot.ui.viewmodel.hotspotIconViewModel
import com.android.systemui.statusbar.systemstatusicons.mobile.ui.viewmodel.mobileSystemStatusIconsViewModel
import com.android.systemui.statusbar.systemstatusicons.profile.ui.viewmodel.managedProfileIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.muteIconViewModel
import com.android.systemui.statusbar.systemstatusicons.ringer.ui.viewmodel.vibrateIconViewModel
import com.android.systemui.statusbar.systemstatusicons.tty.ui.viewmodel.ttyIconViewModel
import com.android.systemui.statusbar.systemstatusicons.vpn.ui.viewmodel.vpnIconViewModel
import com.android.systemui.statusbar.systemstatusicons.wifi.ui.viewmodel.wifiIconViewModel
import com.android.systemui.statusbar.systemstatusicons.zenmode.ui.viewmodel.zenModeIconViewModel
import javax.inject.Provider

val Kosmos.systemStatusIconsStartable by
    Kosmos.Fixture {
        SystemStatusIconsStartable(
            airplaneModeIconViewModel = Provider { airplaneModeIconViewModel },
            bluetoothIconViewModel = Provider { bluetoothIconViewModel },
            connectedDisplayIconViewModel = Provider { connectedDisplayIconViewModel },
            dataSaverIconViewModel = Provider { dataSaverIconViewModel },
            deviceBasedSatelliteIconViewModel = Provider { deviceBasedSatelliteIconViewModel },
            ethernetIconViewModel = Provider { ethernetIconViewModel },
            headsetIconViewModel = Provider { headsetIconViewModel },
            hotspotIconViewModel = Provider { hotspotIconViewModel },
            managedProfileIconViewModel = Provider { managedProfileIconViewModel },
            mobileSystemStatusIconsViewModel = Provider { mobileSystemStatusIconsViewModel },
            muteIconViewModel = Provider { muteIconViewModel },
            nextAlarmIconViewModel = Provider { nextAlarmIconViewModel },
            ttyIconViewModel = Provider { ttyIconViewModel },
            vibrateIconViewModel = Provider { vibrateIconViewModel },
            vpnIconViewModel = Provider { vpnIconViewModel },
            wifiIconViewModel = Provider { wifiIconViewModel },
            zenModeIconViewModel = Provider { zenModeIconViewModel },
            scope = applicationCoroutineScope,
        )
    }
