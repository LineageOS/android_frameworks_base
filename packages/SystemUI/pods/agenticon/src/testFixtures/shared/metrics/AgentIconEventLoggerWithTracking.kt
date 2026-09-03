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

class AgentIconEventLoggerWithTracking(private val delegate: AgentIconEventLogger) :
    AgentIconEventLogger by delegate {
    var iconClicks: Int = 0
    var taskWhispersShown: Int = 0
    var taskWhispersClicked: Int = 0
    var taskWhispersDismissed: Int = 0
    var contextualWhispersShown: Int = 0
    var contextualWhispersClicked: Int = 0
    var contextualWhispersDismissed: Int = 0
    var contextualWhispersLongPressed: Int = 0

    override fun logIconClick(icon: UntrustedIconModel?) {
        iconClicks++
        delegate.logIconClick(icon)
    }

    override fun logTaskWhisperShown(packageName: String, event: AgentTaskEventModel) {
        taskWhispersShown++
        delegate.logTaskWhisperShown(packageName, event)
    }

    override fun logContextualWhisperShown(packageName: String, event: AgentContextualEventModel) {
        contextualWhispersShown++
        delegate.logContextualWhisperShown(packageName, event)
    }

    override fun logTaskWhisperClicked(packageName: String, instanceId: InstanceId?) {
        taskWhispersClicked++
        delegate.logTaskWhisperClicked(packageName, instanceId)
    }

    override fun logContextualWhisperClicked(packageName: String, instanceId: InstanceId?) {
        contextualWhispersClicked++
        delegate.logContextualWhisperClicked(packageName, instanceId)
    }

    override fun logTaskWhisperDismissed(packageName: String, instanceId: InstanceId?) {
        taskWhispersDismissed++
        delegate.logTaskWhisperDismissed(packageName, instanceId)
    }

    override fun logContextualWhisperDismissed(packageName: String, instanceId: InstanceId?) {
        contextualWhispersDismissed++
        delegate.logContextualWhisperDismissed(packageName, instanceId)
    }

    override fun logContextualWhisperLongPressed(packageName: String, instanceId: InstanceId?) {
        contextualWhispersLongPressed++
        delegate.logContextualWhisperLongPressed(packageName, instanceId)
    }
}
