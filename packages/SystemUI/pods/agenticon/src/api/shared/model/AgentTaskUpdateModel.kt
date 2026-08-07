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
import kotlin.time.Duration.Companion.seconds

/**
 * Represents an agent task update. See [android.agenticon.AgentTaskUpdate].
 *
 * If the [event] is a [AgentContextualEventModel], [state] must be `null`.
 */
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

/** The maximum time we allow for an icon to animate. */
val MAXIMUM_ICON_ANIMATION = 3.seconds

/** Common interface for task events and contextual events. */
sealed interface EventModel<T : EventModel<T>> {
    val mainContent: EventMainContentModel?
    val background: UntrustedIconModel?
    val clickAction: EventClickAction?
    val contentDescription: CharSequence?
    /**
     * Callback invoked to display attribution information (for example, a dialog) on special
     * interaction (for example, long press). Prefer `null` over empty lambda for proper semantics.
     */
    val attributionCallback: (() -> Unit)?

    fun copyWithNewAction(clickAction: EventClickAction?): T
}

/**
 * Represents an agent task event. See [android.agenticon.AgentTaskEvent].
 *
 * @param background a custom background for the event. Null if a default background should be used.
 */
data class AgentTaskEventModel(
    override val mainContent: EventMainContentModel? = null,
    override val background: UntrustedIconModel? = null,
    override val clickAction: EventClickAction?,
    override val contentDescription: CharSequence? = null,
) : EventModel<AgentTaskEventModel> {

    override val attributionCallback: (() -> Unit)? = null

    override fun copyWithNewAction(clickAction: EventClickAction?): AgentTaskEventModel {
        return copy(clickAction = clickAction)
    }
}

/**
 * Represents an agent contextual event. These are sent internally inside of SystemUI.
 *
 * @see android.agenticon.AgentTaskEvent for details on the fields
 */
data class AgentContextualEventModel(
    override val mainContent: EventMainContentModel? = null,
    override val background: UntrustedIconModel? = null,
    override val clickAction: EventClickAction?,
    override val contentDescription: CharSequence? = null,
    override val attributionCallback: (() -> Unit)? = null,
) : EventModel<AgentContextualEventModel> {
    override fun copyWithNewAction(clickAction: EventClickAction?): AgentContextualEventModel {
        return copy(clickAction = clickAction)
    }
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
