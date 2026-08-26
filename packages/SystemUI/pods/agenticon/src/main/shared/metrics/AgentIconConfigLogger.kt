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

package com.android.systemui.agenticon.shared.metrics

import android.app.StatsManager
import android.util.StatsEvent
import androidx.annotation.VisibleForTesting
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.shared.system.SysUiStatsLog
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Pulled atom callback that periodically logs the device configuration indicating whether the
 * status bar agent icon is enabled (or if not, whether at the device, assistant, or user preference
 * level).
 */
@SysUISingleton
class AgentIconConfigLogger
@Inject
constructor(
    private val agentIconRepository: AgentIconRepository,
    private val statsManager: StatsManager,
    @AgentIconLog logBuffer: LogBuffer,
    @Background private val backgroundExecutor: Executor,
) : CoreStartable {
    private val logger = Logger(logBuffer, tag = "ConfigLogger")

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }
        logger.i("registering pulled atom callback for AGENT_ICON_DEVICE_CONFIG")
        statsManager.setPullAtomCallback(
            SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG,
            /* metadata= */ null,
            backgroundExecutor,
            /* callback= */ pullAtomCallback,
        )
    }

    @VisibleForTesting
    val pullAtomCallback =
        object : StatsManager.StatsPullAtomCallback {
            override fun onPullAtom(atomTag: Int, data: MutableList<StatsEvent>): Int {
                if (atomTag != SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG) {
                    return StatsManager.PULL_SKIP
                }

                data.add(
                    buildAtom(
                        deviceEligible = agentIconRepository.isAgentIconFeatureSupported,
                        assistantSupported = agentIconRepository.defaultState != null,
                        settingEnabled = agentIconRepository.isAgentIconSettingEnabled,
                    )
                )
                return StatsManager.PULL_SUCCESS
            }

            private fun buildAtom(
                deviceEligible: Boolean,
                assistantSupported: Boolean,
                settingEnabled: Boolean,
            ): StatsEvent {
                logger.i({
                    "log agent icon config: deviceEligible=$bool1 assistantSupported=$bool2 " +
                        "settingEnabled=$bool3"
                }) {
                    bool1 = deviceEligible
                    bool2 = assistantSupported
                    bool3 = settingEnabled
                }

                return SysUiStatsLog.buildStatsEvent(
                    SysUiStatsLog.AGENT_ICON_DEVICE_CONFIG,
                    /* event_id = 1 */ AgentIconUiEvent.AGENT_ICON_DEVICE_CONFIG_PULLED.id,
                    /* device_eligible = 2 */ deviceEligible,
                    /* supported_by_assistant = 3 */ assistantSupported,
                    /* enabled_by_user = 4 */ settingEnabled,
                )
            }
        }
}
