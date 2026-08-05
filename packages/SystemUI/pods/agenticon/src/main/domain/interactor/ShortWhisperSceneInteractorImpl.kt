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

import com.android.internal.logging.InstanceId
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.data.repository.ShortWhisperSceneRepository
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLogger
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject
import kotlin.time.Duration

@SysUISingleton
class ShortWhisperSceneInteractorImpl
@Inject
constructor(
    private val repository: ShortWhisperSceneRepository,
    private val agentIconRepository: AgentIconRepository,
    private val eventLogger: AgentIconEventLogger,
    @AgentIconLog logBuffer: LogBuffer,
) : ShortWhisperSceneInteractor {
    private val logger = Logger(logBuffer, tag = "WhisperSceneInteractor")

    override val mainContent: EventMainContentModel?
        get() = repository.mainContent

    override val background: UntrustedIconModel?
        get() = repository.background

    override val clickAction: EventClickAction?
        get() = repository.clickAction

    override val contentDescription: CharSequence?
        get() = repository.contentDescription

    override val attributionCallback: (() -> Unit)?
        get() = repository.attributionCallback

    override val currentTimeout: Duration?
        get() = repository.currentTimeout

    override val instanceId: InstanceId?
        get() = repository.instanceId

    override val appName: String?
        get() = repository.appName

    override fun logClick() {
        agentIconRepository.defaultState?.let {
            when (repository.isShowingTaskWhisper) {
                true -> eventLogger.logTaskWhisperClicked(it.packageName, instanceId)
                false -> eventLogger.logContextualWhisperClicked(it.packageName, instanceId)
                null -> logger.w("attempted to log click with null isShowingTaskWhisper")
            }
        } ?: logger.w("attempted to log click with null defaultState")
    }

    override fun logLongPress() {
        agentIconRepository.defaultState?.let {
            when (repository.isShowingTaskWhisper) {
                true -> logger.w("attempted to log long press on task whisper")
                false -> eventLogger.logContextualWhisperLongPressed(it.packageName, instanceId)
                null -> logger.w("attempted to log long press with null isShowingTaskWhisper")
            }
        } ?: logger.w("attempted to log long press with null defaultState")
    }
}
