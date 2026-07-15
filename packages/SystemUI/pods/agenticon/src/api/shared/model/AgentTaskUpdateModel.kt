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

import android.app.PendingIntent

/** Represents an agent task update. See [android.agenticon.AgentTaskUpdate]. */
data class AgentTaskUpdateModel(val state: AgentTaskStateModel?, val event: AgentTaskEventModel?)

/** Represents an agent state. See [android.agenticon.AgentTaskState]. */
data class AgentTaskStateModel(
    val icon: UntrustedIconModel,
    val clickAction: PendingIntent?,
    /**
     * True if the icon animation should loop (for both finite & infinite animations). See
     * [android.agenticon.AgentTaskState.shouldLoopAnimation].
     */
    val shouldLoopAnimation: Boolean = false,
)

/**
 * Represents an agent event. See [android.agenticon.AgentTaskEvent].
 *
 * @param background a custom background for the event. Null if a default background should be used.
 */
data class AgentTaskEventModel(
    val text: String?,
    val background: UntrustedIconModel? = null,
    val leadingIcons: List<UntrustedIconModel>,
    val trailingIcons: List<UntrustedIconModel>,
    val clickAction: PendingIntent?,
    val contentDescription: CharSequence? = null,
)
