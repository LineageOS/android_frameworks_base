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

import com.android.systemui.agenticon.data.repository.ShortWhisperSceneRepository
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlin.time.Duration

@SysUISingleton
class ShortWhisperSceneInteractorImpl
@Inject
constructor(
    private val repository: ShortWhisperSceneRepository,
    private val agentIconInteractor: AgentIconInteractor,
) : ShortWhisperSceneInteractor {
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

    override fun dismiss() {
        agentIconInteractor.dismissWhisper()
    }
}
