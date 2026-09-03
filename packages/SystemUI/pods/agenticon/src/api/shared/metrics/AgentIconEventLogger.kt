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

package com.android.systemui.agenticon.shared.metrics

import com.android.internal.logging.InstanceId
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel

/**
 * AgentIconEventLogger logs UI events representing user interactions with the status bar agent icon
 * and task/contextual events.
 */
interface AgentIconEventLogger {

    /** Logs a click on the agent icon. */
    fun logIconClick(icon: UntrustedIconModel?)

    /** Logs when a task event (whisper) is shown. */
    fun logTaskWhisperShown(packageName: String, event: AgentTaskEventModel)

    /** Logs when a contextual event (whisper) is shown. */
    fun logContextualWhisperShown(packageName: String, event: AgentContextualEventModel)

    /** Logs when a task event (whisper) is clicked. */
    fun logTaskWhisperClicked(packageName: String, instanceId: InstanceId?)

    /** Logs when a contextual event (whisper) is clicked. */
    fun logContextualWhisperClicked(packageName: String, instanceId: InstanceId?)

    /** Logs when a task event (whisper) is dismissed. */
    fun logTaskWhisperDismissed(packageName: String, instanceId: InstanceId?)

    /** Logs when a contextual event (whisper) is dismissed. */
    fun logContextualWhisperDismissed(packageName: String, instanceId: InstanceId?)

    /**
     * Logs when a contextual event (whisper) is long pressed. Note that task events cannot be long
     * pressed, so there is no equivalent method for task events.
     */
    fun logContextualWhisperLongPressed(packageName: String, instanceId: InstanceId?)
}
