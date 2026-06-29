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

import android.app.PendingIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject

@SysUISingleton
class IconSceneRepository @Inject constructor(@AgentIconLog logBuffer: LogBuffer) {
    private val logger = Logger(logBuffer, "IconSceneRepo")

    var isShowingDefaultState by mutableStateOf(false)
        private set

    var icon by mutableStateOf<UntrustedIconModel?>(null)
        private set

    var clickIntent by mutableStateOf<PendingIntent?>(null)
        private set

    fun setToTaskIcon(taskState: AgentTaskStateModel) {
        logger.d({ "Icon changed to task: $str1" }) { str1 = taskState.icon.contentDescription }
        icon = taskState.icon
        clickIntent = taskState.clickAction
        isShowingDefaultState = false
    }

    fun setToDefaultIcon(defaultState: AgentDefaultStateModel) {
        logger.d({ "Icon changed to default: $str1" }) {
            str1 = defaultState.icon.contentDescription
        }
        icon = defaultState.icon
        clickIntent = defaultState.clickAction
        isShowingDefaultState = true
    }

    fun clearIcon() {
        icon = null
        clickIntent = null
    }
}
