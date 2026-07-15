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

import android.agenticon.AgentTaskEvent
import android.agenticon.AgentTaskState
import android.agenticon.AgentTaskUpdate
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.android.systemui.res.R

fun createPendingIntent(context: Context, intent: Intent = Intent()): PendingIntent {
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
}

fun createIcon(context: Context, resId: Int = R.drawable.ic_cake): Icon {
    return Icon.createWithResource(context, resId)
}

fun createAgentTaskState(
    context: Context,
    icon: Icon = createIcon(context),
    contentDescription: CharSequence = "default desc",
    clickAction: PendingIntent = createPendingIntent(context),
    shouldLoopAnimation: Boolean = false,
): AgentTaskState {
    return AgentTaskState.Builder(icon, contentDescription)
        .setClickAction(clickAction)
        .setShouldLoopAnimation(shouldLoopAnimation)
        .build()
}

fun createAgentTaskEvent(
    context: Context,
    text: CharSequence? = "default text",
    clickAction: PendingIntent = createPendingIntent(context),
    textBackground: Icon? = null,
    leadingIcons: List<Icon> = emptyList(),
    trailingIcons: List<Icon> = emptyList(),
): AgentTaskEvent {
    val builder =
        if (text != null) {
            AgentTaskEvent.Builder(text)
        } else {
            AgentTaskEvent.Builder(leadingIcons, trailingIcons)
        }
    return builder
        .setText(text)
        .setLeadingIcons(leadingIcons)
        .setTrailingIcons(trailingIcons)
        .setClickAction(clickAction)
        .setBackground(textBackground)
        .build()
}

fun createAgentTaskUpdate(
    state: AgentTaskState? = null,
    event: AgentTaskEvent? = null,
): AgentTaskUpdate {
    return AgentTaskUpdate.Builder().setAgentTaskState(state).setAgentTaskEvent(event).build()
}
