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
import android.graphics.drawable.Drawable
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel

/** View model for the icon scene. */
interface IconSceneViewModel {

    /** The icon to display */
    val icon: UntrustedIconModel?

    /** True if the icon should animate at all. */
    val shouldPlayAnimation: Boolean

    /** True if the icon animation should loop (for both finite & infinite animations). */
    val shouldLoopAnimation: Boolean

    /** Whether to show current egress */
    val isEgressShowing: Boolean

    /** True if the current icon has a valid click action and false otherwise. */
    val hasClickAction: Boolean

    /** Launches the click action for the icon, which should show the agent UI. */
    fun launchAgentClickAction(bounds: Rect? = null)

    /**
     * Loads the icon drawable on the background thread. May return null if no icon is set or if the
     * icon could not be loaded.
     */
    suspend fun loadIconDrawable(context: Context, dimensions: ImageLoaderDimensions): Drawable?

    interface Factory {
        fun create(): IconSceneViewModel
    }
}
