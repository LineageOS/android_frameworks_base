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

package com.android.systemui.agenticon.shared.model

/** Represents the result to use for [android.app.StatusBarManager.setAgentTask]. */
sealed interface SetAgentTaskResultModel {
    /** There was an error. */
    data class Error(val error: String) : SetAgentTaskResultModel

    /**
     * The state & events were processed and shown if possible. Internal model equivalent of
     * [android.agenticon.AgentTaskOutcome].
     */
    data class Outcome(val wasStateChanged: Boolean, val wasEventShown: Boolean) :
        SetAgentTaskResultModel
}
