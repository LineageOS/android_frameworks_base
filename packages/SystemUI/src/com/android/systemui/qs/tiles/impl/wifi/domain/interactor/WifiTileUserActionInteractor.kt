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

package com.android.systemui.qs.tiles.impl.wifi.domain.interactor

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.android.settingslib.satellite.SatelliteDialogUtils.TYPE_IS_WIFI
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.qs.tiles.base.domain.actions.QSTileIntentUserInputHandler
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.dialog.InternetDialogManager
import com.android.systemui.qs.tiles.impl.satellite.domain.interactor.SatelliteDialogInteractor
import com.android.systemui.qs.tiles.impl.wifi.domain.model.WifiTileModel
import com.android.systemui.statusbar.connectivity.AccessPointController
import com.android.systemui.statusbar.pipeline.shared.ui.model.WifiToggleState
import com.android.systemui.statusbar.pipeline.wifi.data.repository.WifiRepository
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Handles wifi tile clicks. */
class WifiTileUserActionInteractor
@Inject
constructor(
    @Application private val context: Context,
    @Main private val mainContext: CoroutineContext,
    private val internetDialogManager: InternetDialogManager,
    private val accessPointController: AccessPointController,
    private val wifiRepository: WifiRepository,
    private val qsTileIntentUserActionHandler: QSTileIntentUserInputHandler,
    private val satelliteDialogInteractor: SatelliteDialogInteractor,
) : QSTileUserActionInteractor<WifiTileModel> {
    val longClickIntent = Intent(Settings.ACTION_WIFI_SETTINGS)

    private var clickJob: Job? = null

    override suspend fun handleInput(input: QSTileInput<WifiTileModel>): Unit =
        with(input) {
            when (action) {
                is QSTileUserAction.Click -> {
                    handleClick(action.expandable)
                }
                is QSTileUserAction.LongClick -> {
                    handleLongClick(action.expandable)
                }
                is QSTileUserAction.ToggleClick -> {
                    handleSecondaryClick(data, action.expandable)
                }
            }
        }

    suspend fun handleClick(expandable: Expandable?) {
        withContext(mainContext) {
            internetDialogManager.create(
                aboveStatusBar = true,
                accessPointController.canConfigMobileData(),
                accessPointController.canConfigWifi(),
                expandable,
            )
        }
    }

    private suspend fun handleLongClick(expandable: Expandable?) {
        withContext(mainContext) {
            qsTileIntentUserActionHandler.handle(expandable, Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    suspend fun handleSecondaryClick(expandable: Expandable?) =
        handleSecondaryClick(null, expandable)

    suspend fun handleSecondaryClick(model: WifiTileModel?, expandable: Expandable?) =
        coroutineScope {
            if (clickJob != null && clickJob?.isCompleted == false) {
                return@coroutineScope
            }

            when (wifiRepository.wifiToggleState.value) {
                WifiToggleState.Normal -> {
                    // If not in a transition, decide based on the Wi-Fi state.
                    if (!wifiRepository.isWifiEnabled.value) {
                        clickJob =
                            satelliteDialogInteractor.mayStartSatelliteWarningDialog(
                                context,
                                this,
                                TYPE_IS_WIFI,
                            ) { isAllowClick ->
                                if (isAllowClick) {
                                    wifiRepository.enableWifi()
                                }
                            }
                        return@coroutineScope
                    } else if (
                        !wifiRepository.isWifiConnectedWithValidSsid() &&
                            (model?.isRestricted ?: wifiRepository.isWifiRestricted.value)
                    ) {
                        wifiRepository.scanForWifi()
                    } else {
                        wifiRepository.pauseWifi()
                    }
                }
                WifiToggleState.Pausing -> {
                    // The user clicked again while it was in the middle of pausing.
                    // This cancels the disconnect action and starts scanning for wifi again.
                    wifiRepository.scanForWifi()
                }
                WifiToggleState.Scanning -> {
                    // The user clicked again while it was in the middle of Scanning.
                    // This cancels the scanning action and pauses wifi.
                    wifiRepository.pauseWifi()
                }
            }
        }
}
