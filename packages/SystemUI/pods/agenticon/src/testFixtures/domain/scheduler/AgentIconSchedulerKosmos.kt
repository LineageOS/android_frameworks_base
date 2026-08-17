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

package com.android.systemui.agenticon.domain.scheduler

import com.android.systemui.agenticon.shared.agentIconLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.statusbar.chips.domain.interactor.privacySensitiveChipInteractor
import com.android.systemui.util.time.timeSource

val Kosmos.agentIconScheduler: AgentIconScheduler by Kosmos.Fixture {
    AgentIconScheduler(
        logBuffer = agentIconLogger,
        isSuppressedFlow = privacySensitiveChipInteractor.hasPrivacySensitiveChip,
        timeSource = timeSource,
        backgroundScope = backgroundScope,
        backgroundDispatcher = testDispatcher,
    )
}
