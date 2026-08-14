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
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.collections.getValue
import kotlin.collections.setValue
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@SysUISingleton
class IconSceneRepository
@Inject
constructor(
    @Application private val applicationScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @AgentIconLog logBuffer: LogBuffer,
) : CoreStartable {
    private val logger = Logger(logBuffer, "IconSceneRepo")

    /**
     * Used to track whether the icon has already animated once because Agent Icons should only
     * animate once and show the final frame of the animation sequence when the Status Bar is made
     * visible after having been made invisible, e.g. when the Shade scene expands and collapses, or
     * STL goes from the Gone scene to the Lockscreen scene.
     */
    var iconAnimatedAtLeastOnce by mutableStateOf(false)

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

    private val queuedStateIconUpdates = Channel<QueuedStateIconUpdate>(capacity = 9)
    private var currentStateIconDeferred: CompletableDeferred<Unit>? = null

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }
        applicationScope.launch(mainDispatcher) {
            for (update in queuedStateIconUpdates) {
                processQueuedIcon(update)
            }
        }
    }

    /**
     * Enqueues a new [AgentTaskStateModel] to be displayed as the agent icon.
     *
     * This method suspends until the task state is processed (meaning the icon is set on-screen and
     * its animation begins). If the state has `shouldInterruptPreviousAnimation` set to true, any
     * pending icon state updates in the queue will be cleared first.
     *
     * @return a [SetAgentTaskResultModel] indicating the outcome of the request.
     */
    suspend fun setToTaskIcon(taskState: AgentTaskStateModel): SetAgentTaskResultModel =
        withContext(mainDispatcher) {
            suspendCancellableCoroutine { continuation ->
                logger.i({ "Received new task state: $str1" }) {
                    str1 = taskState.icon.contentDescription.toString()
                }
                if (taskState.shouldInterruptPreviousAnimation) {
                    clearIconQueue()
                }
                val sent =
                    queuedStateIconUpdates.trySend(
                        QueuedStateIconUpdate(
                            taskState,
                            callback = { result ->
                                if (continuation.isActive) {
                                    continuation.resume(result)
                                }
                            },
                        )
                    )
                if (!sent.isSuccess) {
                    logger.w({ "Queue full. Dropping task state update." }) {}
                    if (continuation.isActive) {
                        continuation.resume(
                            SetAgentTaskResultModel.Error("Queue capacity reached.")
                        )
                    }
                }
            }
        }

    private suspend fun processQueuedIcon(queuedIcon: QueuedStateIconUpdate) {
        logger.i({ "Processing queue item: $str1" }) {
            str1 = queuedIcon.state.icon.contentDescription
        }

        setToTaskIconInternal(queuedIcon.state)

        // Invoke the callback now that the icon is actually active on screen
        queuedIcon.callback(
            SetAgentTaskResultModel.Outcome(wasStateChanged = true, wasEventShown = false)
        )

        val deferred = CompletableDeferred<Unit>()
        currentStateIconDeferred = deferred
        try {
            withTimeoutOrNull(AgentIconConfig.Icon.maxAnimationDuration) { deferred.await() }
        } finally {
            currentStateIconDeferred = null
        }
    }

    fun clearIconQueue() {
        logger.i({ "Clearing icon queue" }) {}
        while (true) {
            val update = queuedStateIconUpdates.tryReceive().getOrNull() ?: break
            update.callback(
                SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
            )
        }
        currentStateIconDeferred?.complete(Unit)
    }

    fun onStateIconAnimationFinished(forIcon: UntrustedIconModel?) {
        if (forIcon == this.icon) {
            logger.i({ "Icon animation finished: $str1" }) { str1 = forIcon?.contentDescription }
            iconAnimatedAtLeastOnce = true
            currentStateIconDeferred?.complete(Unit)
        } else {
            logger.d({ "Ignored animation finished for stale icon: $str1 (current: $str2)" }) {
                str1 = forIcon?.contentDescription
                str2 = icon?.contentDescription
            }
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

    private fun setToTaskIconInternal(taskState: AgentTaskStateModel) {
        logger.d({ "Icon changed to task: $str1" }) { str1 = taskState.icon.contentDescription }
        icon = taskState.icon
        clickIntent = taskState.clickAction
        shouldLoopAnimation = taskState.shouldLoopAnimation
        shouldPlayAnimation = true
        isShowingDefaultState = false
        iconAnimatedAtLeastOnce = false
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
    }

    fun clearIcon() {
        clearIconQueue()
        icon = null
        clickIntent = null
        shouldLoopAnimation = null
        shouldPlayAnimation = null
        iconAnimatedAtLeastOnce = false
    }
}

private data class QueuedStateIconUpdate(
    val state: AgentTaskStateModel,
    val callback: (SetAgentTaskResultModel) -> Unit,
)
