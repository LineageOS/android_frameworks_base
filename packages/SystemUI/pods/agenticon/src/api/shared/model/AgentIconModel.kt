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
import android.graphics.drawable.Icon as AndroidIcon

/** Represents the current agent icon indicator state. */
sealed interface AgentIconModel {
    /** No agent icon indicator is available. */
    data object Gone : AgentIconModel

    /**
     * The agent indicator should show just the provided icon.
     *
     * @param animateIndefinitely true if this icon has a finite animation but the animation should
     *   be repeated indefinitely until a new icon is sent.
     */
    data class Icon(
        val icon: UntrustedIconModel,
        val animateIndefinitely: Boolean,
        val clickAction: PendingIntent,
    ) : AgentIconModel

    /**
     * The agent indicator should show the provided text and background.
     *
     * @param background null if a default background should be used.
     */
    data class Whisper(
        val text: String,
        val background: UntrustedIconModel?,
        val clickAction: PendingIntent,
    ) : AgentIconModel
}

/** Represents an icon coming from an untrusted package. */
data class UntrustedIconModel(
    val icon: AndroidIcon,
    val contentDescription: String?,
    val appPackageName: String,
)
