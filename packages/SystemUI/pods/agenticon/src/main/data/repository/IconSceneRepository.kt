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

import android.app.PendingIntent
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@SysUISingleton
class IconSceneRepository
@Inject
constructor(@AgentIconLog logBuffer: LogBuffer, private val timeSource: TimeSource) {
    private val logger = Logger(logBuffer, "IconSceneRepo")

    /**
     * Used to track whether the icon has already animated once because Agent Icons should only
     * animate once and show the final frame of the animation sequence when the Status Bar is made
     * visible after having been made invisible, e.g. when the Shade scene expands and collapses, or
     * STL goes from the Gone scene to the Lockscreen scene.
     */
    var iconAnimatedAtLeastOnce by mutableStateOf(false)

    /** The [TimeMark] when the currently displayed icon began its animation. */
    var animationStartedAt by mutableStateOf<TimeMark?>(null)
        private set

    /**
     * Returns the existing start [TimeMark] for the current icon animation, or records the current
     * time if the animation is just beginning.
     *
     * Different surfaces (Status Bar, Shade Header, Lockscreen) mount and unmount separate Agent
     * Icon Composables as the user navigates the system. Storing a single start time in this
     * repository allows every surface to calculate the exact same elapsed time against a shared
     * timeline.
     */
    fun getOrSetAnimationStartTime(): TimeMark =
        synchronized(this) {
            animationStartedAt ?: timeSource.markNow().also { animationStartedAt = it }
        }

    var isShowingDefaultState by mutableStateOf(false)
        private set

    var icon by mutableStateOf<UntrustedIconModel?>(null)
        private set

    var clickIntent by mutableStateOf<PendingIntent?>(null)
        private set

    var shouldLoopAnimation by mutableStateOf<Boolean?>(null)
        private set

    var shouldPlayAnimation by mutableStateOf<Boolean?>(null)
        private set

    var onCurrentAnimationFinished: (() -> Unit)? = null
        private set

    fun onStateIconAnimationFinished(forIcon: UntrustedIconModel?) {
        if (forIcon == this.icon) {
            iconAnimatedAtLeastOnce = true
            val callback = onCurrentAnimationFinished
            onCurrentAnimationFinished = null
            callback?.invoke()
        }
    }

    private val _iconBounds = ConcurrentHashMap<Int, Rect>()

    /**
     * On-screen bounds of the agent state icon UI in screen pixels. The key is the display ID, and
     * the value is the current on-screen Rect.
     */
    val iconBounds: Map<Int, Rect>
        get() = _iconBounds.toMap()

    /**
     * Updates the on-screen bounds of the agent state icon UI in screen pixels for the given
     * display. Use `null` for [bounds] if the agent state icon UI is completely disabled on the
     * given display.
     */
    fun updateAgentIconBounds(displayId: Int, bounds: Rect?) {
        if (bounds != null) {
            _iconBounds[displayId] = bounds
        } else {
            _iconBounds.remove(displayId)
        }
    }

    fun setToTaskIcon(taskState: AgentTaskStateModel, onAnimationFinished: (() -> Unit)? = null) {
        logger.d({ "Icon changed to task: $str1" }) { str1 = taskState.icon.contentDescription }
        onCurrentAnimationFinished = onAnimationFinished
        icon = taskState.icon
        clickIntent = taskState.clickAction
        shouldLoopAnimation = taskState.shouldLoopAnimation
        shouldPlayAnimation = true
        isShowingDefaultState = false
        iconAnimatedAtLeastOnce = false
        animationStartedAt = null
    }

    fun setToDefaultIcon(defaultState: AgentDefaultStateModel) {
        logger.d({ "Icon changed to default: $str1" }) {
            str1 = defaultState.icon.contentDescription
        }
        icon = defaultState.icon
        clickIntent = defaultState.clickAction
        shouldLoopAnimation = false
        shouldPlayAnimation = false
        isShowingDefaultState = true
        iconAnimatedAtLeastOnce = false
        onCurrentAnimationFinished = null
        animationStartedAt = null
    }

    fun clearIcon() {
        logger.d("Icon cleared")
        icon = null
        clickIntent = null
        shouldLoopAnimation = null
        shouldPlayAnimation = null
        isShowingDefaultState = false
        iconAnimatedAtLeastOnce = false
        onCurrentAnimationFinished = null
        animationStartedAt = null
    }
}
