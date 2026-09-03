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

import com.android.internal.logging.InstanceId
import com.android.internal.logging.UiEventLogger
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject

@SysUISingleton
class AgentIconEventLoggerImpl
@Inject
constructor(private val uiEventLogger: UiEventLogger, @AgentIconLog logBuffer: LogBuffer) :
    AgentIconEventLogger {
    private val logger = Logger(logBuffer, tag = "EventLogger")

    override fun logIconClick(icon: UntrustedIconModel?) {
        val pkg =
            icon?.appPackageName
                ?: run {
                    logger.w("attempted to log null icon click")
                    return
                }
        logger.i({ "log agent icon click for pkg=$str1" }) { str1 = pkg }
        uiEventLogger.log(AgentIconUiEvent.AGENT_ICON_CLICK, /* uid= */ 0, pkg)
    }

    override fun logTaskWhisperShown(packageName: String, event: AgentTaskEventModel) {
        logger.i({ "log task event appeared for pkg=$str1: $str2" }) {
            str1 = packageName
            str2 = event.mainContent.text
        }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_TASK_EVENT_APPEARED,
            /* uid= */ 0,
            packageName,
            event.instanceId,
        )
    }

    override fun logContextualWhisperShown(packageName: String, event: AgentContextualEventModel) {
        logger.i({ "log contextual event appeared for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_APPEARED,
            /* uid= */ 0,
            packageName,
            event.instanceId,
        )
    }

    override fun logTaskWhisperClicked(packageName: String, instanceId: InstanceId?) {
        logger.i({ "log task event clicked for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_TASK_EVENT_CLICKED,
            /* uid= */ 0,
            packageName,
            instanceId,
        )
    }

    override fun logContextualWhisperClicked(packageName: String, instanceId: InstanceId?) {
        logger.i({ "log contextual event clicked for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_CLICKED,
            /* uid= */ 0,
            packageName,
            instanceId,
        )
    }

    override fun logTaskWhisperDismissed(packageName: String, instanceId: InstanceId?) {
        logger.i({ "log task event dismissed for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_TASK_EVENT_DISMISSED,
            /* uid= */ 0,
            packageName,
            instanceId,
        )
    }

    override fun logContextualWhisperDismissed(packageName: String, instanceId: InstanceId?) {
        logger.i({ "log contextual event dismissed for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_DISMISSED,
            /* uid= */ 0,
            packageName,
            instanceId,
        )
    }

    override fun logContextualWhisperLongPressed(packageName: String, instanceId: InstanceId?) {
        logger.i({ "log contextual event long pressed for pkg=$str1" }) { str1 = packageName }
        uiEventLogger.logWithInstanceId(
            AgentIconUiEvent.AGENT_CONTEXTUAL_EVENT_LONG_PRESSED,
            /* uid= */ 0,
            packageName,
            instanceId,
        )
    }
}
