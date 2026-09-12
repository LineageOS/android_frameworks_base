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
import android.annotation.UserIdInt
import android.content.pm.PackageManager
import android.os.RemoteException
import com.android.internal.statusbar.IAgentStateScreenLocationCallback
import com.android.internal.statusbar.IAgentTaskCallback
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.commandqueue.CommandQueuePodCallback
import com.android.systemui.commandqueue.CommandQueuePodInterface
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SysUISingleton
class AgentIconApiInteractor
@Inject
constructor(
    private val agentIconInteractor: AgentIconInteractor,
    private val iconSceneRepository: IconSceneRepository,
    private val agentEgressInteractor: AgentEgressInteractor,
    private val commandQueue: CommandQueuePodInterface,
    @AgentIconLog logBuffer: LogBuffer,
    @Background private val backgroundScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val packageManager: PackageManager,
) : CoreStartable {
    private val logger = Logger(logBuffer, tag = "ApiInteractor")

    private val callback =
        object : CommandQueuePodCallback {
            override fun setAgentTask(
                request: AgentTaskUpdate?,
                callback: IAgentTaskCallback,
                packageName: String,
                userId: Int,
            ) {
                updateAgentState(request, callback, packageName, userId)
            }

            override fun getAgentStateScreenLocation(
                displayId: Int,
                callback: IAgentStateScreenLocationCallback,
            ) {
                try {
                    callback.onResult(iconSceneRepository.iconBounds[displayId])
                } catch (e: RemoteException) {
                    logger.e({ "Failed to send agent icon bounds for display $str1: $str2" }, e) {
                        str1 = displayId.toString()
                        str2 = e.message
                    }
                }
            }

            override fun notePccAppEgress(packageName: String, userId: Int) {
                agentEgressInteractor.notePccEgressFromApp(
                    AppEgressModel.Egress(packageName, userId)
                )
            }
        }

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !agentIconInteractor.isFeatureSupported) {
            return
        }

        commandQueue.addPodCallback(callback)
    }

    private fun updateAgentState(
        request: AgentTaskUpdate?,
        callback: IAgentTaskCallback,
        packageName: String,
        userId: Int,
    ) {
        StatusBarAgentIcon.expectInNewMode()

        backgroundScope.launch {
            logger.d({ "Received agent task from package=$str1 userId=$int1" }) {
                str1 = packageName
                int1 = userId
            }
            val agentTaskUpdate = request?.toInternalModel(packageName, userId)
            val outcome =
                try {
                    agentIconInteractor.setAgentTask(agentTaskUpdate, userId)
                } catch (e: Exception) {
                    SetAgentTaskResultModel.Error(e.message ?: "Error processing AgentTaskUpdate")
                }
            invokeAgentTaskCallback(callback, outcome)
        }
    }

    /** Invokes [callback] with the given [result]. */
    private fun invokeAgentTaskCallback(
        callback: IAgentTaskCallback,
        result: SetAgentTaskResultModel,
    ) {
        try {
            when (result) {
                is SetAgentTaskResultModel.Error -> {
                    callback.onError(result.error)
                }

                is SetAgentTaskResultModel.Outcome -> {
                    callback.onResult(result.toExternalModel())
                }
            }
        } catch (e: RemoteException) {
            logger.d("Could not invoke AgentTaskCallback", e)
        }
    }

    private suspend fun AgentTaskUpdate.toInternalModel(
        packageName: String,
        @UserIdInt userId: Int,
    ): AgentTaskUpdateModel {
        val state = agentTaskState?.toInternalModel(packageName, userId)
        val event = agentTaskEvent?.toInternalModel(packageName, userId)
        return AgentTaskUpdateModel(state = state, event = event)
    }

    private fun AgentTaskState.toInternalModel(
        packageName: String,
        @UserIdInt userId: Int,
    ): AgentTaskStateModel {
        return AgentTaskStateModel(
            icon =
                UntrustedIconModel(
                    icon = icon,
                    contentDescription = contentDescription.toString(),
                    appPackageName = packageName,
                    userId = userId,
                ),
            clickAction = clickAction,
            shouldLoopAnimation = shouldLoopAnimation(),
            shouldInterruptPreviousAnimation = shouldInterruptPreviousAnimation(),
        )
    }

    private suspend fun getAppName(packageName: String): String =
        withContext(backgroundDispatcher) {
            if (packageName.isEmpty()) {
                return@withContext ""
            }
            try {
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                packageName
            }
        }

    private suspend fun AgentTaskEvent.toInternalModel(
        packageName: String,
        @UserIdInt userId: Int,
    ): AgentTaskEventModel {
        val leadingIconModels = leadingIcons.map {
            UntrustedIconModel(
                icon = it,
                contentDescription = null,
                appPackageName = packageName,
                userId = userId,
            )
        }
        val trailingIconModels = trailingIcons.map {
            UntrustedIconModel(
                icon = it,
                contentDescription = null,
                appPackageName = packageName,
                userId = userId,
            )
        }
        return AgentTaskEventModel(
            mainContent =
                EventMainContentModel(
                    text = text?.toString(),
                    leadingIcons = leadingIconModels,
                    trailingIcons = trailingIconModels,
                ),
            background =
                background?.let {
                    UntrustedIconModel(
                        icon = it,
                        contentDescription = null,
                        appPackageName = packageName,
                        userId = userId,
                    )
                },
            clickAction = clickAction?.let { EventClickAction.PendingIntent(it) },
            contentDescription = contentDescription,
            instanceId = agentIconInteractor.generateInstanceId(),
            appName = getAppName(packageName),
        )
    }

    private fun SetAgentTaskResultModel.Outcome.toExternalModel(): AgentTaskOutcome {
        return AgentTaskOutcome.Builder()
            .setStateChanged(wasStateChanged)
            .setEventShown(wasEventShown)
            .build()
    }
}
