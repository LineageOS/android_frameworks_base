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

package com.android.systemui.agenticon.ui.viewmodel

import android.view.Display
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.display.dagger.DisplayId
import com.android.systemui.display.dagger.PerDisplaySingleton
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@PerDisplaySingleton
class AgentIconSuppressionViewModelImpl
@Inject
constructor(
    @DisplayId private val thisDisplayId: Int,
    private val agentIconInteractor: AgentIconInteractor,
) : AgentIconSuppressionViewModel {

    override val isAgentWhispering: Flow<Boolean> =
        if (StatusBarAgentIcon.isEnabled && thisDisplayId == Display.DEFAULT_DISPLAY) {
            snapshotFlow {
                agentIconInteractor.stlState.currentScene == AgentIconStl.Scenes.ShortWhisper
            }
        } else {
            flowOf(false)
        }
}
