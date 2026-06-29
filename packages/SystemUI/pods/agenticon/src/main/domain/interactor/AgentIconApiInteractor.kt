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

import android.agenticon.AgentTaskEvent
import android.agenticon.AgentTaskOutcome
import android.agenticon.AgentTaskState
import android.agenticon.AgentTaskUpdate
import com.android.internal.statusbar.IAgentTaskCallback
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.commandqueue.CommandQueuePodCallback
import com.android.systemui.commandqueue.CommandQueuePodInterface
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@SysUISingleton
class AgentIconApiInteractor
@Inject
constructor(
    private val agentIconInteractor: AgentIconInteractor,
    private val commandQueue: CommandQueuePodInterface,
    @AgentIconLog logBuffer: LogBuffer,
    @Background private val backgroundScope: CoroutineScope,
) : CoreStartable {
    private val logger = Logger(logBuffer, tag = "ApiInteractor")

    private val callback =
        object : CommandQueuePodCallback {
            override fun setAgentTask(
                request: AgentTaskUpdate,
                callback: IAgentTaskCallback,
                packageName: String,
                userId: Int,
            ) {
                updateAgentState(request, callback, packageName, userId)
            }
        }

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }

        commandQueue.addPodCallback(callback)
    }

    private fun updateAgentState(
        request: AgentTaskUpdate,
        callback: IAgentTaskCallback,
        packageName: String,
        userId: Int,
    ) {
        StatusBarAgentIcon.expectInNewMode()

        backgroundScope.launch {
            // TODO: b/514310130 - Implement better logging.
            logger.d({ "Received agent task from package=$str1" }) { str1 = packageName }
            val agentTaskUpdate = request.toInternalModel(packageName)
            if (agentTaskUpdate != null) {
                // TODO: b/514310130 - Only set this if demo mode is disabled.
                val outcome = agentIconInteractor.setAgentTask(agentTaskUpdate)
                invokeAgentTaskCallback(callback, outcome)
            } else {
                // TODO: b/515407627 - Support API that lets apps go back to the default icon if
                // they provide a null update.
                invokeAgentTaskCallback(
                    callback,
                    result =
                        SetAgentTaskResultModel.Outcome(
                            wasStateChanged = false,
                            wasEventShown = false,
                        ),
                )
            }
        }
    }

    /** Invokes [callback] with the given [result]. */
    private fun invokeAgentTaskCallback(
        callback: IAgentTaskCallback,
        result: SetAgentTaskResultModel,
    ) {
        when (result) {
            is SetAgentTaskResultModel.Error -> {
                callback.onError(result.error)
            }
            is SetAgentTaskResultModel.Outcome -> {
                callback.onResult(result.toExternalModel())
            }
        }
    }

    private fun AgentTaskUpdate.toInternalModel(packageName: String): AgentTaskUpdateModel? {
        val state = agentTaskState?.toInternalModel(packageName)
        val event = agentTaskEvent?.toInternalModel(packageName)
        if (state == null && event == null) {
            return null
        }
        return AgentTaskUpdateModel(state = state, event = event)
    }

    private fun AgentTaskState.toInternalModel(packageName: String): AgentTaskStateModel {
        // TODO: b/514310130 - Pass along shouldInterruptPreviousAnimation.
        return AgentTaskStateModel(
            icon =
                UntrustedIconModel(
                    icon = icon,
                    contentDescription = contentDescription.toString(),
                    appPackageName = packageName,
                ),
            clickAction = clickAction,
        )
    }

    private fun AgentTaskEvent.toInternalModel(packageName: String): AgentTaskEventModel {
        return AgentTaskEventModel(
            text = text.toString(),
            background =
                textBackground?.let {
                    UntrustedIconModel(
                        icon = it,
                        contentDescription = null,
                        appPackageName = packageName,
                    )
                },
            startIcon =
                icon?.let {
                    UntrustedIconModel(
                        icon = it,
                        // TODO: b/525214677 - Fill in content description from API.
                        contentDescription = null,
                        appPackageName = packageName,
                    )
                },
            clickAction = clickAction,
        )
    }

    private fun SetAgentTaskResultModel.Outcome.toExternalModel(): AgentTaskOutcome {
        return AgentTaskOutcome.Builder()
            .setStateChanged(wasStateChanged)
            .setEventShown(wasEventShown)
            .build()
    }
}
