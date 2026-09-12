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

package com.android.systemui.agenticon.ui.viewmodel

import android.content.Context
import android.graphics.Rect
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.ui.model.LoadedWhisperIcon
import com.android.systemui.agenticon.ui.model.WhisperBackground
import kotlin.time.Duration

/** View model for the short whisper scene. */
interface ShortWhisperSceneViewModel {
    val mainContent: EventMainContentModel?

    val background: UntrustedIconModel?

    val contentDescription: CharSequence?

    val hasAttributionCallback: Boolean

    val currentTimeout: Duration

    val hasClickAction: Boolean

    val appName: String?

    /**
     * Launches the click action for the whisper, which should show the agent UI, and dismisses it.
     */
    fun launchAgentClickAction(bounds: Rect? = null)

    /** Invokes the attribution callback for the whisper. */
    fun invokeAttributionCallback()

    /**
     * Loads the background asset and the text color that will best contrast with it on the
     * background thread. If no background is set or if the background could not be loaded, returns
     * [WhisperBackground.Default].
     */
    suspend fun loadBackground(
        context: Context,
        dimensions: ImageLoaderDimensions,
    ): WhisperBackground

    /**
     * Loads the given [icon] on the background thread. May return null if the icon could not be
     * loaded.
     */
    suspend fun loadIconDrawable(
        context: Context,
        icon: UntrustedIconModel,
        dimensions: ImageLoaderDimensions,
    ): LoadedWhisperIcon?

    /** Dismisses any current whisper. */
    fun dismiss(reason: WhisperDismissReason)
}
