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

import android.content.res.mainResources
import android.content.testableContext
import com.android.systemui.agenticon.shared.agentIconLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.util.settings.fakeSettings
import com.android.systemui.util.time.timeSource

val Kosmos.agentIconRepository by Kosmos.Fixture {
    AgentIconRepository(
        mainResources,
        fakeSettings,
        timeSource,
        backgroundScope,
        testDispatcher,
        userRepository,
    )
}
val Kosmos.iconSceneRepository by Kosmos.Fixture {
    IconSceneRepository(
            applicationScope = applicationCoroutineScope,
            mainDispatcher = testDispatcher,
            logBuffer = agentIconLogger,
        )
        .also { it.start() }
}
val Kosmos.unstartedIconSceneRepository by Kosmos.Fixture {
    IconSceneRepository(
        applicationScope = applicationCoroutineScope,
        mainDispatcher = testDispatcher,
        logBuffer = agentIconLogger,
    )
}
val Kosmos.shortWhisperSceneRepository by Kosmos.Fixture { ShortWhisperSceneRepository() }

val Kosmos.agentEgressRepository by Kosmos.Fixture { AgentEgressRepository() }

/** This must be called before [agentIconRepository] is created to take effect. */
fun Kosmos.setAgentIconClickable(clickable: Boolean) {
    testableContext.orCreateTestableResources.addOverride(
        com.android.internal.R.bool.config_doesAgentTaskFeatureSupportLaunching,
        clickable,
    )
}

/** This must be called before [agentIconRepository] is created to take effect. */
fun Kosmos.setAgentIconSupported(supported: Boolean) {
    testableContext.orCreateTestableResources.addOverride(
        com.android.internal.R.bool.config_isAgentTaskFeatureSupported,
        supported,
    )
}
