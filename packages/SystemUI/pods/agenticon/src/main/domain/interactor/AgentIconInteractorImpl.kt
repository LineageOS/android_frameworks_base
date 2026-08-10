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

package com.android.systemui.agenticon.domain.interactor

import android.annotation.UserIdInt
import android.graphics.Rect
import androidx.compose.runtime.snapshotFlow
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.data.repository.ShortWhisperSceneRepository
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor.Companion.withWhisperTimeout
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventModel
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.statusbar.chips.domain.interactor.PrivacySensitiveChipInteractor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlin.time.measureTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

@SysUISingleton
class AgentIconInteractorImpl
@Inject
constructor(
    private val agentIconRepository: AgentIconRepository,
    private val iconSceneRepository: IconSceneRepository,
    private val shortWhisperSceneRepository: ShortWhisperSceneRepository,
    private val privacySensitiveChipInteractor: PrivacySensitiveChipInteractor,
    private val timeSource: TimeSource,
    @Background private val backgroundScope: CoroutineScope,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @AgentIconLog logBuffer: LogBuffer,
    /** Dispatcher for scene transitions; defaults to [mainDispatcher], overridable in tests. */
    @Main private val uiDispatcher: CoroutineDispatcher = mainDispatcher,
) : AgentIconInteractor, CoreStartable {

    private val logger = Logger(logBuffer, tag = "Interactor")

    override val isFeatureSupported
        get() = agentIconRepository.isAgentIconFeatureSupported

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !isFeatureSupported) {
            return
        }

        backgroundScope.launch {
            snapshotFlow { isAgentIconSettingEnabled }
                .collect { isEnabled -> onAgentIconSettingChanged(isEnabled) }
        }
        backgroundScope.launch {
            privacySensitiveChipInteractor.hasPrivacySensitiveChip.collect { isWhisperSuppressed ->
                if (
                    isWhisperSuppressed && stlState.currentScene == AgentIconStl.Scenes.ShortWhisper
                ) {
                    launchTransitionToScene(getRestingScene())
                } else if (
                    !isWhisperSuppressed &&
                        whisperTimeoutJob?.isActive == true &&
                        stlState.currentScene != AgentIconStl.Scenes.ShortWhisper
                ) {
                    launchTransitionToScene(AgentIconStl.Scenes.ShortWhisper)
                }
            }
        }
    }

    private fun onAgentIconSettingChanged(isEnabled: Boolean) {
        if (isEnabled) {
            if (defaultState == null) {
                logger.i({
                    "Agent Icon setting enabled but defaultState is null; returning early."
                }) {}
                return
            }
            logger.i({ "Agent Icon setting enabled; restoring default state." }) {}
            transitionToDefaultStateIcon()
        } else {
            logger.i({ "Agent Icon setting disabled; clearing UI state." }) {}
            goBackToDefaultState()
        }
    }

    private var defaultState by agentIconRepository::defaultState

    private var whisperTimeoutJob by agentIconRepository::whisperTimeoutJob

    private var queuedContextualEventElapsedTimeJob by
        agentIconRepository::queuedContextualEventElapsedTimeJob

    private class PendingStateUpdate(
        val state: AgentTaskStateModel,
        val wasEventRequested: Boolean,
        val callback: (SetAgentTaskResultModel) -> Unit,
    )

    /**
     * A list of pending state updates (icons) that were received while a whisper was displaying.
     * These are buffered and will be processed sequentially in the icon queue once the active
     * whisper expires and the UI transitions back to the Icon scene.
     */
    private val pendingStatesAfterWhisper = mutableListOf<PendingStateUpdate>()

    /**
     * Tracks the specific state update that was requested as part of the currently active whisper
     * (i.e., the update that triggered the whisper). If the active whisper is dismissed or cleared
     * by the user (rather than expiring naturally), this reference allows us to identify its state
     * and resolve it with `wasEventShown = true`.
     */
    private var activeWhisperPendingState: PendingStateUpdate? = null

    private val isAgentIconSettingEnabled by agentIconRepository::isAgentIconSettingEnabled

    private val supportsClick by agentIconRepository::doesAgentIconSupportClicks

    override val stlState: HoistedSceneTransitionLayoutState
        get() = agentIconRepository.stlState

    override val isAgentWhispering: Boolean
        get() = stlState.currentScene == AgentIconStl.Scenes.ShortWhisper

    override fun updateAgentStateIconBounds(displayId: Int, bounds: Rect?) {
        iconSceneRepository.updateAgentIconBounds(displayId, bounds)
    }

    override fun setDefaultAgentState(newDefaultState: AgentDefaultStateModel?) {
        StatusBarAgentIcon.expectInNewMode()

        if (!isFeatureSupported) {
            logger.i("Cannot set default state. Feature not supported")
            return
        }

        val oldDefaultState = defaultState
        defaultState =
            if (supportsClick) {
                newDefaultState
            } else {
                newDefaultState?.copy(clickAction = null)
            }

        if (
            oldDefaultState != null &&
                newDefaultState != null &&
                newDefaultState.packageName == oldDefaultState.packageName
        ) {
            // The agent app itself hasn't changed, but the default state has.
            if (stlState.currentScene == AgentIconStl.Scenes.Gone) {
                logger.i("Default state changed while Gone; showing UI")
                transitionToDefaultStateIcon()
            } else if (iconSceneRepository.isShowingDefaultState) {
                logger.i(
                    "Default state changed while icon is in default state; updating to new default"
                )
                transitionToDefaultStateIcon()
            } else {
                logger.i("Default state changed while on-demand icon is present; no UI change")
            }
        } else {
            // The default state has changed in some meaningful way, so we should clear everything
            // and start over.
            goBackToDefaultState()

            if (newDefaultState == null) {
                logger.i("Default state changed to null; clearing UI")
                launchTransitionToScene(AgentIconStl.Scenes.Gone)
            } else if (oldDefaultState == null) {
                logger.i("Default state newly not null; showing UI")
                transitionToDefaultStateIcon()
            } else {
                logger.i("Current assistant app changed; updating to new default")
                transitionToDefaultStateIcon()
            }
        }
    }

    override suspend fun setAgentTask(
        request: AgentTaskUpdateModel?,
        @UserIdInt userId: Int?,
    ): SetAgentTaskResultModel {
        StatusBarAgentIcon.expectInNewMode()

        val possibleError = isErrorState(userId)
        if (possibleError != null) {
            logger.d({ "Error when processing $str1: $str2" }) {
                str1 = request.toString()
                str2 = possibleError.toString()
            }
            return possibleError
        }

        return if (request == null) {
            clearTaskWhisper()
            val stateChanged = transitionToDefaultStateIcon()
            SetAgentTaskResultModel.Outcome(wasStateChanged = stateChanged, wasEventShown = false)
        } else {
            try {
                setAgentUpdateInternal(AgentUpdate(request))
            } catch (e: WhisperCancellationException) {
                e.outcome
            } catch (e: Exception) {
                SetAgentTaskResultModel.Error(e.message ?: "Error processing AgentTaskUpdate")
            }
        }
    }

    override suspend fun publishContextualEvent(event: AgentContextualEventModel): Boolean {
        if (!StatusBarAgentIcon.isEnabled) {
            logger.d("Processing contextual event with flag disabled")
            return false
        }

        val possibleError = isErrorState()
        if (possibleError != null) {
            logger.d({ "Error when processing $str1: $str2" }) {
                str1 = event.toString()
                str2 = possibleError.toString()
            }
            return false
        }

        val result =
            try {
                setAgentUpdateInternal(AgentUpdate(event))
            } catch (e: WhisperCancellationException) {
                e.outcome
            } catch (e: Exception) {
                logger.e({ "Error when trying to publish $str1" }, e) { str1 = event.toString() }
                throw e
            }
        return when (result) {
            is SetAgentTaskResultModel.Error -> false
            is SetAgentTaskResultModel.Outcome -> result.wasEventShown
        }
    }

    private suspend fun setAgentUpdateInternal(agentUpdate: AgentUpdate): SetAgentTaskResultModel {
        val event = agentUpdate.event?.resolveClickAction()
        val state = agentUpdate.state?.resolveClickAction()
        return if (event != null) {
            // Events take priority over states
            processTaskEventAndState(event, state)
        } else {
            processTaskStateOnly(state)
        }
    }

    private suspend fun processTaskEventAndState(
        event: EventModel<*>,
        state: AgentTaskStateModel?,
        durationOverride: Duration? = null,
    ): SetAgentTaskResultModel {
        val isContextualEvent = event is AgentContextualEventModel
        val isTaskWhisperActive =
            shortWhisperSceneRepository.isShowingTaskWhisper == true &&
                whisperTimeoutJob?.isActive == true

        if (isContextualEvent && isTaskWhisperActive) {
            if (state != null) {
                logger.e("State should be null with a contextual event")
            }
            queuedContextualEventElapsedTimeJob?.cancel()
            return waitForTaskWhispersToBeCompletedAndResendContextualEvent(event)
        }

        if (isContextualEvent) {
            queuedContextualEventElapsedTimeJob?.cancel()
            queuedContextualEventElapsedTimeJob = null
        }

        val duration =
            durationOverride
                ?: if (isContextualEvent) {
                    AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION
                } else {
                    AgentIconInteractor.TASK_WHISPER_DURATION
                }
        val timeout = duration.withWhisperTimeout()

        // If there was a previous whisper showing, cancel it.
        cancelActiveWhisper(alsoRemoveAssociatedState = false)

        shortWhisperSceneRepository.setToEvent(event, timeout)

        val whisperJob =
            backgroundScope.async(mainDispatcher) {
                if (!privacySensitiveChipInteractor.hasPrivacySensitiveChip.value) {
                    transitionToScene(AgentIconStl.Scenes.ShortWhisper)
                } else {
                    logger.i({ "Whisper hidden due to headline suppression" }) {}
                }

                delay(duration)

                activeWhisperPendingState = null

                val pending = pendingStatesAfterWhisper.toList()
                pendingStatesAfterWhisper.clear()

                if (pending.isNotEmpty()) {
                    launchTransitionToScene(AgentIconStl.Scenes.Icon)
                    var index = 0
                    try {
                        while (index < pending.size) {
                            val item = pending[index]
                            val result = iconSceneRepository.setToTaskIcon(item.state)
                            val outcome =
                                if (result is SetAgentTaskResultModel.Outcome) {
                                    result.copy(wasEventShown = item.wasEventRequested)
                                } else {
                                    result
                                }
                            item.callback(outcome)
                            index++
                        }
                    } finally {
                        if (index < pending.size) {
                            for (i in index until pending.size) {
                                pending[i].callback(
                                    SetAgentTaskResultModel.Outcome(
                                        wasStateChanged = false,
                                        wasEventShown = pending[i].wasEventRequested,
                                    )
                                )
                            }
                        }
                    }
                } else {
                    transitionToScene(getRestingScene())
                }
                SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = true)
            }
        whisperTimeoutJob = whisperJob

        return if (state != null) {
            suspendCancellableCoroutine { continuation ->
                val pendingUpdate =
                    PendingStateUpdate(
                        state,
                        wasEventRequested = true,
                        callback = { result ->
                            if (continuation.isActive) {
                                continuation.resume(result)
                            }
                        },
                    )
                activeWhisperPendingState = pendingUpdate
                pendingStatesAfterWhisper.add(pendingUpdate)
            }
        } else {
            withTimeoutOrNull(timeout) { whisperJob.await() }
                ?: SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
        }
    }

    /**
     * Creates a deferred job that will wait until all task whispers have been processed. Once that
     * happens, it will trigger the contextual state to be processed for the remaining duration.
     */
    private suspend fun waitForTaskWhispersToBeCompletedAndResendContextualEvent(
        event: AgentContextualEventModel
    ): SetAgentTaskResultModel {
        // Wait for all task events to complete, but don't wait more than the duration of the
        // contextual whisper
        val waitDeferred =
            backgroundScope.async(mainDispatcher) {
                withTimeout(AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION) {
                    timeSource.measureTime {
                        var currentJob = whisperTimeoutJob
                        while (
                            currentJob != null &&
                                shortWhisperSceneRepository.isShowingTaskWhisper == true
                        ) {
                            currentJob.join()

                            val nextJob = whisperTimeoutJob
                            if (nextJob === currentJob) {
                                break
                            }
                            currentJob = nextJob
                        }
                    }
                }
            }
        queuedContextualEventElapsedTimeJob = waitDeferred
        val elapsed =
            try {
                waitDeferred.await()
            } catch (e: CancellationException) {
                null
            }

        if (elapsed == null) {
            return SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
        }
        val remaining = AgentIconInteractor.CONTEXTUAL_WHISPER_DURATION - elapsed
        logger.i({ "Contextual event showing with remaining time $long1 ms" }) {
            long1 = remaining.inWholeMilliseconds
        }
        return if (remaining > Duration.ZERO) {
            processTaskEventAndState(event = event, state = null, durationOverride = remaining)
        } else {
            SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
        }
    }

    private suspend fun processTaskStateOnly(state: AgentTaskStateModel?): SetAgentTaskResultModel {
        if (state == null) {
            return SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
        }

        val activeJob = whisperTimeoutJob
        val isWhisperShowing = activeJob != null && !activeJob.isCompleted

        if (isWhisperShowing) {
            return suspendCancellableCoroutine { continuation ->
                pendingStatesAfterWhisper.add(
                    PendingStateUpdate(
                        state,
                        wasEventRequested = false,
                        callback = { result ->
                            if (continuation.isActive) {
                                continuation.resume(result)
                            }
                        },
                    )
                )
            }
        }

        if (state.shouldInterruptPreviousAnimation) {
            iconSceneRepository.clearIconQueue()
            val cleared = pendingStatesAfterWhisper.toList()
            pendingStatesAfterWhisper.clear()
            cleared.forEach {
                it.callback(
                    SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = false)
                )
            }
        }

        transitionToIconIfNoWhisper()
        return iconSceneRepository.setToTaskIcon(state)
    }

    private fun transitionToDefaultStateIcon(): Boolean {
        if (!isAgentIconSettingEnabled) {
            logger.i("Skipping transition to default state because setting disabled")
            return false
        }
        val currentDefaultState =
            defaultState
                ?: throw IllegalStateException(
                    "#setIconToDefaultState invoked when default state is null"
                )
        val changed = !iconSceneRepository.isShowingDefaultState
        iconSceneRepository.setToDefaultIcon(currentDefaultState)
        transitionToIconIfNoWhisper()
        return changed
    }

    private fun transitionToIconIfNoWhisper() {
        if (whisperTimeoutJob == null) {
            launchTransitionToScene(AgentIconStl.Scenes.Icon)
        }
    }

    private suspend fun transitionToScene(scene: SceneKey) {
        logSceneChange(newScene = scene)
        withContext(uiDispatcher) {
            stlState.uiBoundState?.setTargetScene(scene) ?: stlState.snapTo(scene)
        }
    }

    private fun launchTransitionToScene(scene: SceneKey) {
        backgroundScope.launch(mainDispatcher) { transitionToScene(scene) }
    }

    private fun logSceneChange(newScene: SceneKey) {
        when (newScene) {
            AgentIconStl.Scenes.ShortWhisper -> {
                logger.i({ "Transitioned to short whisper: $str1" }) {
                    str1 = shortWhisperSceneRepository.mainContent?.text
                }
            }
            AgentIconStl.Scenes.Icon -> {
                logger.i({ "Transitioned to icon: $str1" }) {
                    str1 = iconSceneRepository.icon?.contentDescription
                }
            }
            AgentIconStl.Scenes.Gone -> {
                if (stlState.currentScene != AgentIconStl.Scenes.Gone) {
                    logger.i({ "Transitioned to gone" }) {}
                }
            }
        }
    }

    override fun goBackToDefaultState(reason: String) {
        // Cancel the active whisper and its job
        cancelActiveWhisper()

        // Clear the remaining pending updates in the queue
        val cleared = pendingStatesAfterWhisper.toList()
        pendingStatesAfterWhisper.clear()
        cleared.forEach {
            it.callback(
                SetAgentTaskResultModel.Outcome(
                    wasStateChanged = false,
                    wasEventShown = it.wasEventRequested,
                )
            )
        }

        if (isAgentIconSettingEnabled && defaultState != null) {
            transitionToDefaultStateIcon()
        } else {
            iconSceneRepository.clearIcon()
            launchTransitionToScene(AgentIconStl.Scenes.Gone)
        }
    }

    private fun clearTaskWhisper() {
        if (shortWhisperSceneRepository.isShowingTaskWhisper == true) {
            // Cancel the active whisper and its job
            cancelActiveWhisper()

            // Clear the remaining pending updates in the queue
            val cleared = pendingStatesAfterWhisper.toList()
            pendingStatesAfterWhisper.clear()
            cleared.forEach {
                it.callback(
                    SetAgentTaskResultModel.Outcome(
                        wasStateChanged = false,
                        wasEventShown = it.wasEventRequested,
                    )
                )
            }
        }
    }

    private fun cancelActiveWhisper(alsoRemoveAssociatedState: Boolean = true) {
        val activeState = activeWhisperPendingState
        if (activeState != null) {
            if (alsoRemoveAssociatedState) {
                pendingStatesAfterWhisper.remove(activeState)
                activeState.callback(
                    SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = true)
                )
            }
            activeWhisperPendingState = null
        }

        shortWhisperSceneRepository.clearWhisper()
        whisperTimeoutJob?.cancel(
            WhisperCancellationException(
                SetAgentTaskResultModel.Outcome(wasStateChanged = false, wasEventShown = true)
            )
        )
        whisperTimeoutJob = null
    }

    private fun AgentTaskStateModel.resolveClickAction(): AgentTaskStateModel {
        return when {
            !supportsClick && clickAction != null -> copy(clickAction = null)
            else -> this
        }
    }

    private fun EventModel<*>.resolveClickAction(): EventModel<*> {
        return when {
            !supportsClick && clickAction != null -> copyWithNewAction(clickAction = null)
            supportsClick && clickAction == null ->
                copyWithNewAction(
                    clickAction =
                        defaultState?.clickAction?.let { EventClickAction.PendingIntent(it) }
                )
            else -> this
        }
    }

    private fun getRestingScene(): SceneKey =
        if (iconSceneRepository.icon != null) AgentIconStl.Scenes.Icon else AgentIconStl.Scenes.Gone

    /**
     * Check if there is any possible error when trying to set the state
     *
     * Passing a non-`null` [userId] will check against the current user (user in the default
     * state).
     */
    private fun isErrorState(@UserIdInt userId: Int? = null): SetAgentTaskResultModel.Error? {
        if (!isFeatureSupported) {
            return SetAgentTaskResultModel.Error("Agent Icon feature not supported")
        }

        if (!isAgentIconSettingEnabled) {
            return SetAgentTaskResultModel.Error(
                "User has disabled Agent Icon setting; " +
                    "see `SecureSettings.STATUS_BAR_AGENT_ICON_ENABLED`."
            )
        }

        val defaultState =
            defaultState
                ?: return SetAgentTaskResultModel.Error(
                    "No default state was provided in manifest; " +
                        "see `StatusBarManager.ACTION_AGENT_TASK_MAIN`."
                )

        if (userId != null && userId != defaultState.userId) {
            return SetAgentTaskResultModel.Error(
                "The request is for user $userId, but the current user is ${defaultState.userId}."
            )
        }

        return null
    }
}

/** Single internal class to group agent task updates and contextual updates */
private data class AgentUpdate
private constructor(val state: AgentTaskStateModel? = null, val event: EventModel<*>? = null) {
    constructor(
        agentTaskUpdate: AgentTaskUpdateModel
    ) : this(state = agentTaskUpdate.state, event = agentTaskUpdate.event)

    constructor(
        contextualEventModel: AgentContextualEventModel
    ) : this(state = null, event = contextualEventModel)

    init {
        check(!(event is AgentContextualEventModel && state != null)) {
            "State must be null if event is AgentContextualEventModel"
        }
    }
}

/**
 * If a whisper had to be hidden before it fully expired, this exception will be sent along with a
 * final result value.
 */
private data class WhisperCancellationException(val outcome: SetAgentTaskResultModel) :
    CancellationException("Whisper cancelled by new whisper")
