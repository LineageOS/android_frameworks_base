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

import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger

/** UI Events logged from agent icon interactions. */
enum class AgentIconUiEvent(private val _id: Int) : UiEventLogger.UiEventEnum {
    @UiEvent(doc = "User clicked on the agent status bar icon") AGENT_ICON_CLICK(2933),
    @UiEvent(doc = "Task event chip appeared in the status bar") AGENT_TASK_EVENT_APPEARED(2934),
    @UiEvent(doc = "User clicked on the task event chip in the status bar")
    AGENT_TASK_EVENT_CLICKED(2935),
    @UiEvent(doc = "User dismissed task event chip from the status bar")
    AGENT_TASK_EVENT_DISMISSED(2936),
    @UiEvent(doc = "Contextual event appeared in the status bar")
    AGENT_CONTEXTUAL_EVENT_APPEARED(2937),
    @UiEvent(doc = "User clicked on the contextual event chip in the status bar")
    AGENT_CONTEXTUAL_EVENT_CLICKED(2938),
    @UiEvent(doc = "User dismissed the contextual event chip from the status bar")
    AGENT_CONTEXTUAL_EVENT_DISMISSED(2939),
    @UiEvent(doc = "User long pressed on the contextual event chip in the status bar")
    AGENT_CONTEXTUAL_EVENT_LONG_PRESSED(2940),
    @UiEvent(doc = "Agent icon device configuration pulled") AGENT_ICON_DEVICE_CONFIG_PULLED(2978);

    override fun getId() = _id
}
