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

package com.android.systemui.agenticon.data.repository

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.logging.InstanceId
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.shared.model.WhisperEventModel
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlin.time.Duration

@SysUISingleton
class ShortWhisperSceneRepository @Inject constructor() {
    var mainContent by mutableStateOf<EventMainContentModel?>(null)
        private set

    var background by mutableStateOf<UntrustedIconModel?>(null)
        private set

    var clickAction by mutableStateOf<EventClickAction?>(null)
        private set

    var contentDescription by mutableStateOf<CharSequence?>(null)
        private set

    var attributionCallback by mutableStateOf<(() -> Unit)?>(null)
        private set

    var appName by mutableStateOf<String?>(null)
        private set

    /**
     * Timeout of the current whisper before we clean up its state.
     *
     * This is usually 5 seconds more than the duration on screen of the whisper.
     */
    var currentTimeout by mutableStateOf<Duration?>(null)
        private set

    var isShowingTaskWhisper by mutableStateOf<Boolean?>(null)
        private set

    var instanceId by mutableStateOf<InstanceId?>(null)
        private set

    fun setToEvent(event: WhisperEventModel, timeout: Duration) {
        mainContent = event.mainContent
        background = event.background
        clickAction = event.clickAction
        contentDescription = event.contentDescription
        attributionCallback = (event as? AgentContextualEventModel)?.attributionCallback
        currentTimeout = timeout
        isShowingTaskWhisper = event is AgentTaskEventModel
        instanceId = event.instanceId
        appName = event.appName
    }
}
