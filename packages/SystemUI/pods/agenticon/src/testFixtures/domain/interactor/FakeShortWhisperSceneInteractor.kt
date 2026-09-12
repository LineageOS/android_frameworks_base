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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.logging.InstanceId
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import kotlin.String
import kotlin.time.Duration

class FakeShortWhisperSceneInteractor : ShortWhisperSceneInteractor {
    override var mainContent by mutableStateOf<EventMainContentModel?>(null)
    override var background by mutableStateOf<UntrustedIconModel?>(null)
    override var clickAction by mutableStateOf<EventClickAction?>(null)
    override var attributionCallback by mutableStateOf<(() -> Unit)?>(null)
    override var contentDescription by mutableStateOf<String?>(null)
    override var currentTimeout by mutableStateOf<Duration?>(null)
    override var instanceId by mutableStateOf<InstanceId?>(null)
    override var appName by mutableStateOf<String?>(null)

    var loggedClicks: Int = 0

    override fun logClick() {
        loggedClicks++
    }

    var loggedLongPresses: Int = 0

    override fun logLongPress() {
        loggedLongPresses++
    }
}
