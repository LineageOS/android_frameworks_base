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

package com.android.systemui.agenticon.domain.interactor

import android.agenticon.AgentTaskUpdate
import com.android.internal.statusbar.IAgentTaskCallback
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.commandqueue.CommandQueuePodCallback
import com.android.systemui.commandqueue.CommandQueuePodInterface
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject

@SysUISingleton
class AgentIconApiInteractor
@Inject
constructor(
    private val commandQueue: CommandQueuePodInterface,
    @AgentIconLog logBuffer: LogBuffer,
) : CoreStartable {
    private val logger = Logger(logBuffer, tag = "Repo")

    private val callback =
        object : CommandQueuePodCallback {
            override fun setAgentTask(
                request: AgentTaskUpdate,
                callback: IAgentTaskCallback,
                packageName: String?,
                userId: Int,
            ) {
                // TODO: b/514310130 - Implement this method.
                logger.d({ "Received agent task from package=$str1" }) { str1 = packageName }
            }
        }

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }

        commandQueue.addPodCallback(callback)
    }
}
