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

import android.graphics.Rect
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import kotlin.time.TimeMark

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

    /**
     * Used to track whether the icon has already animated once because Agent Icons should only
     * animate once and show the final frame of the animation sequence when the Status Bar is made
     * visible after having been made invisible, e.g. when the Shade scene expands and collapses, or
     * STL goes from the Gone scene to the Lockscreen scene.
     */
    val iconAnimatedAtLeastOnce: Boolean

    /**
     * Returns the existing start [TimeMark] for the current icon animation, or records the current
     * time if the animation is just beginning.
     */
    fun getOrSetAnimationStartTime(): TimeMark

    /** Called after the icon has finished animating. */
    fun onIconAnimated(forIcon: UntrustedIconModel?, location: AgentIconLocation)

    /** True if the current icon has a valid click action and false otherwise. */
    val hasClickAction: Boolean

    /** Launches the click action for the icon, which should show the agent UI. */
    fun launchAgentClickAction(bounds: Rect? = null)

    /** Registers that an icon UI surface at [location] is currently active/attached. */
    fun registerSurface(location: AgentIconLocation)

    /** Unregisters an icon UI surface at [location] when it is detached or destroyed. */
    fun unregisterSurface(location: AgentIconLocation)
}
