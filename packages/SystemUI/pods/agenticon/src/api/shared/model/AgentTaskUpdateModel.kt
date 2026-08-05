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
import android.text.TextUtils
import com.android.internal.logging.InstanceId
import kotlin.time.Duration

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
    val shouldInterruptPreviousAnimation: Boolean = false,
)

/** Common interface for task events and contextual events. */
sealed interface WhisperEventModel {
    /** The text and icons to display on the whisper. */
    val mainContent: EventMainContentModel

    /** A custom background for the event. Null if a default background should be used. */
    val background: UntrustedIconModel?

    /** The action or PendingIntent to execute when the whisper is clicked. */
    val clickAction: EventClickAction?

    /** The accessibility content description for the element. */
    val contentDescription: CharSequence?

    /** Duration the whisper remains visible on screen before hiding. */
    val duration: Duration

    /** Maximum time until the whisper becomes stale and returns an error. */
    val timeout: Duration

    /** Instance ID for this specific whisper. Used for UI event logging. */
    val instanceId: InstanceId?

    /** The name of the agent app sending the whisper. */
    val appName: String?
}

/** Represents an agent task event. */
data class AgentTaskEventModel(
    override val mainContent: EventMainContentModel,
    override val background: UntrustedIconModel? = null,
    override val clickAction: EventClickAction? = null,
    override val contentDescription: CharSequence? = null,
    override val instanceId: InstanceId? = null,
    override val appName: String? = null,
) : WhisperEventModel {
    override val duration: Duration = AgentIconConfig.Whisper.Task.defaultDuration
    override val timeout: Duration = AgentIconConfig.Whisper.Task.timeout
}

/** Represents an agent contextual event. These are sent internally inside of SystemUI. */
data class AgentContextualEventModel(
    override val mainContent: EventMainContentModel,
    override val background: UntrustedIconModel? = null,
    override val clickAction: EventClickAction? = null,
    override val contentDescription: CharSequence? = null,
    override val instanceId: InstanceId? = null,
    override val appName: String? = null,

    /**
     * Callback invoked to display attribution information (for example, a dialog) on special
     * interaction (for example, long press). Prefer `null` over empty lambda for proper semantics.
     */
    val attributionCallback: (() -> Unit)? = null,
) : WhisperEventModel {
    override val duration: Duration = AgentIconConfig.Whisper.Contextual.defaultDuration
    override val timeout: Duration = AgentIconConfig.Whisper.Contextual.timeout
}

/** Represents main content for an agent event. */
data class EventMainContentModel(
    val text: String?,
    val leadingIcons: List<UntrustedIconModel> = emptyList(),
    val trailingIcons: List<UntrustedIconModel> = emptyList(),
) {
    /**
     * Returns true if this model has some amount of content (icons or text). False if all the data
     * is empty.
     */
    fun hasData(): Boolean {
        return !TextUtils.isEmpty(text) || leadingIcons.isNotEmpty() || trailingIcons.isNotEmpty()
    }
}
