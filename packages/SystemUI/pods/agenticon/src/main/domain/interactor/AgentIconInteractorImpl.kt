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
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.snapshotFlow
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.compose.animation.scene.SceneKey
import com.android.internal.logging.InstanceId
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.data.repository.AgentIconRepository
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.data.repository.ShortWhisperSceneRepository
import com.android.systemui.agenticon.domain.scheduler.AgentIconScheduler
import com.android.systemui.agenticon.domain.scheduler.model.ItemCategory
import com.android.systemui.agenticon.domain.scheduler.model.SchedulableItem
import com.android.systemui.agenticon.domain.scheduler.model.SchedulerState
import com.android.systemui.agenticon.domain.scheduler.model.schedule
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLogger
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.shared.model.WhisperEventModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dump.DumpManager
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SysUISingleton
class AgentIconInteractorImpl
@Inject
constructor(
    private val agentIconRepository: AgentIconRepository,
    private val iconSceneRepository: IconSceneRepository,
    private val shortWhisperSceneRepository: ShortWhisperSceneRepository,
    private val timeSource: TimeSource,
    @Background private val backgroundScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @AgentIconLog logBuffer: LogBuffer,
    private val eventLogger: AgentIconEventLogger,
    private val dumpManager: DumpManager,
    /** Dispatcher for scene transitions; defaults to [mainDispatcher], overridable in tests. */
    @Main private val uiDispatcher: CoroutineDispatcher = mainDispatcher,
    agentIconUiStateInteractor: AgentIconUiStateInteractor,
    private val accessibilityManager: AccessibilityManager,
) : AgentIconInteractor, CoreStartable {

    override val isFeatureSupported
        get() = agentIconRepository.isAgentIconFeatureSupported

    private val logger = Logger(logBuffer, tag = "Interactor")

    private var defaultState by agentIconRepository::defaultState

    private val scheduler =
        AgentIconScheduler(
            logBuffer = logBuffer,
            availableUi = agentIconUiStateInteractor.availableUi,
            timeSource = timeSource,
            backgroundScope = backgroundScope,
            backgroundDispatcher = backgroundDispatcher,
        )

    private val isAgentIconSettingEnabled by agentIconRepository::isAgentIconSettingEnabled

    private val supportsClick by agentIconRepository::doesAgentIconSupportClicks

    private val instanceIdSequence by agentIconRepository::instanceIdSequence

    override val stlState: HoistedSceneTransitionLayoutState
        get() = agentIconRepository.stlState

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !isFeatureSupported) {
            return
        }
        dumpManager.registerNormalDumpable("AgentIconScheduler", scheduler)
        scheduler.start()
        collectAgentIconSetting()
        collectSchedulerState()
        observeSceneSwipes()
    }

    private fun observeSceneSwipes() {
        agentIconRepository.onTransitionEnd = { transition ->
            val isFromShortWhisper = transition.fromContent == AgentIconStl.Scenes.ShortWhisper
            val isSettledOnRestingScene =
                transition.currentScene == AgentIconStl.Scenes.Icon ||
                    transition.currentScene == AgentIconStl.Scenes.Gone
            val isWhisperDismissedBySwipe =
                transition.isInitiatedByUserInput && isFromShortWhisper && isSettledOnRestingScene

            if (isWhisperDismissedBySwipe) {
                dismissWhisper(reason = WhisperDismissReason.USER_SWIPE)
            }
        }
    }

    private fun collectAgentIconSetting() {
        backgroundScope.launch {
            snapshotFlow { isAgentIconSettingEnabled }
                .collect { isEnabled -> onAgentIconSettingChanged(isEnabled) }
        }
    }

    private fun collectSchedulerState() {
        backgroundScope.launch(mainDispatcher) {
            scheduler.activeState.collect { state ->
                when (state) {
                    is SchedulerState.Idle -> transitionToRestingScene()
                    is SchedulerState.Active -> handleActiveState(state.event)
                }
            }
        }
    }

    private suspend fun handleActiveState(event: SchedulableItem) {
        when (event) {
            is SchedulableItem.TaskWhisper -> {
                shortWhisperSceneRepository.setToEvent(event.event, event.timeout)
                defaultState?.let { eventLogger.logTaskWhisperShown(it.packageName, event.event) }
                transitionToScene(AgentIconStl.Scenes.ShortWhisper)
            }
            is SchedulableItem.ContextualWhisper -> {
                shortWhisperSceneRepository.setToEvent(event.event, event.timeout)
                defaultState?.let {
                    eventLogger.logContextualWhisperShown(it.packageName, event.event)
                }
                transitionToScene(AgentIconStl.Scenes.ShortWhisper)
            }
            is SchedulableItem.StateIcon -> {
                iconSceneRepository.setToTaskIcon(event.state) {
                    event.onAnimationCompleted.complete(Unit)
                }
                transitionToScene(AgentIconStl.Scenes.Icon)
            }
            else -> {}
        }
    }

    private fun onAgentIconSettingChanged(isEnabled: Boolean) {
        if (!isEnabled) {
            logger.i({ "Agent Icon setting disabled; clearing UI state." }) {}
            resetAndTransitionToDefaultState()
        } else {
            logger.i({ "Agent Icon setting enabled; restoring default state." }) {}
            setDefaultIconIfAvailable()
            updateRestingSceneIfIdle()
        }
    }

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
        val resolvedDefaultState =
            if (supportsClick) newDefaultState else newDefaultState?.copy(clickAction = null)
        defaultState = resolvedDefaultState

        val isSamePackageAndUser =
            oldDefaultState != null &&
                resolvedDefaultState != null &&
                resolvedDefaultState.packageName == oldDefaultState.packageName &&
                resolvedDefaultState.userId == oldDefaultState.userId

        if (!isSamePackageAndUser) {
            resetAndTransitionToDefaultState()
            logDefaultStateChange(oldDefaultState, resolvedDefaultState)
        } else {
            if (iconSceneRepository.isShowingDefaultState) {
                setDefaultIconIfAvailable()
            }
            logSamePackageDefaultUpdate(resolvedDefaultState)
            updateRestingSceneIfIdle()
        }
    }

    override suspend fun setAgentTask(
        request: AgentTaskUpdateModel?,
        @UserIdInt userId: Int?,
    ): SetAgentTaskResultModel {
        StatusBarAgentIcon.expectInNewMode()

        validateRequestState(request, userId)?.let {
            return it
        }

        if (request == null) {
            val wasStateChanged = !iconSceneRepository.isShowingDefaultState
            setDefaultIconIfAvailable()
            clearTaskWhispersAndIcons()
            return SetAgentTaskResultModel.Outcome(
                wasStateChanged = wasStateChanged,
                wasEventShown = false,
            )
        }

        val event = request.event?.resolveClickAction()
        val state = request.state?.resolveClickAction()

        return try {
            val whisperDeferred = event?.let {
                val duration =
                    getRecommendedWhisperDuration(it, AgentIconConfig.Whisper.Task.defaultDuration)
                scheduler.schedule(it, duration = duration)
            }
            val stateDeferred = state?.let { scheduler.schedule(it) }

            val wasEventShown = whisperDeferred?.await() ?: false
            val wasStateChanged = stateDeferred?.await() ?: false

            SetAgentTaskResultModel.Outcome(
                wasStateChanged = wasStateChanged,
                wasEventShown = wasEventShown,
            )
        } catch (e: Exception) {
            logger.e({ "Error processing AgentTaskUpdate: $str1" }, e) { str1 = request.toString() }
            SetAgentTaskResultModel.Error(e.message ?: "Error processing AgentTaskUpdate")
        }
    }

    override suspend fun publishContextualEvent(event: AgentContextualEventModel): Boolean {
        if (!StatusBarAgentIcon.isEnabled) {
            logger.d("Processing contextual event with flag disabled")
            return false
        }

        validateRequestState(event)?.let {
            return false
        }

        val resolvedEvent = event.resolveClickAction()
        return try {
            val duration =
                getRecommendedWhisperDuration(
                    resolvedEvent,
                    AgentIconConfig.Whisper.Contextual.defaultDuration,
                )
            scheduler.schedule(resolvedEvent, duration = duration).await()
        } catch (e: Exception) {
            logger.e({ "Error when trying to publish contextual event: $str1" }, e) {
                str1 = event.toString()
            }
            false
        }
    }

    private fun getRecommendedWhisperDuration(
        event: WhisperEventModel,
        defaultDuration: Duration,
    ): Duration {
        val a11yFlags =
            AccessibilityManager.FLAG_CONTENT_TEXT or
                AccessibilityManager.FLAG_CONTENT_ICONS or
                (if (event.clickAction != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)

        val recommendedMs =
            accessibilityManager.getRecommendedTimeoutMillis(
                defaultDuration.inWholeMilliseconds.toInt(),
                a11yFlags,
            )
        return maxOf(defaultDuration, recommendedMs.milliseconds)
    }

    private suspend fun transitionToRestingScene() {
        if (!isAgentIconSettingEnabled || defaultState == null) {
            iconSceneRepository.clearIcon()
            transitionToScene(AgentIconStl.Scenes.Gone)
        } else {
            transitionToScene(AgentIconStl.Scenes.Icon)
        }
    }

    private fun updateRestingSceneIfIdle() {
        if (scheduler.activeState.value is SchedulerState.Idle) {
            backgroundScope.launch(mainDispatcher) { transitionToRestingScene() }
        }
    }

    private suspend fun transitionToScene(scene: SceneKey) {
        logSceneChange(newScene = scene)
        withContext(uiDispatcher) {
            stlState.uiBoundState?.setTargetScene(scene) ?: stlState.snapTo(scene)
        }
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

    private fun logDefaultStateChange(
        oldState: AgentDefaultStateModel?,
        newState: AgentDefaultStateModel?,
    ) {
        when {
            newState == null -> {
                logger.i("Default state changed to null; clearing active state and UI")
            }
            oldState == null -> {
                logger.i({ "Default state initialized for package: $str1" }) {
                    str1 = newState.packageName
                }
            }
            else -> {
                logger.i({
                    "Default assistant changed from $str1 to $str2; clearing active state"
                }) {
                    str1 = oldState.packageName
                    str2 = newState.packageName
                }
            }
        }
    }

    private fun logSamePackageDefaultUpdate(newState: AgentDefaultStateModel?) {
        val pkg = newState?.packageName ?: return
        if (scheduler.activeState.value is SchedulerState.Idle) {
            logger.i({ "Default state updated for package: $str1" }) { str1 = pkg }
        } else {
            logger.i({
                "Default state updated for package: $str1 while active event present; " +
                    "will update upon idle"
            }) {
                str1 = pkg
            }
        }
    }

    private suspend fun clearTaskWhispersAndIcons() {
        scheduler.clear {
            it.category == ItemCategory.TASK_WHISPER || it.category == ItemCategory.STATE_ICON
        }
    }

    private fun setDefaultIconIfAvailable() {
        defaultState?.let { iconSceneRepository.setToDefaultIcon(it) }
    }

    override fun resetAndTransitionToDefaultState() {
        setDefaultIconIfAvailable()
        backgroundScope.launch(backgroundDispatcher) { scheduler.clear() }
        updateRestingSceneIfIdle()
    }

    override fun dismissWhisper(reason: WhisperDismissReason) {
        logger.d({ "Whisper dismissed ($str1)" }) { str1 = reason.name }
        val activeState = scheduler.activeState.value
        if (activeState is SchedulerState.Active) {
            val activeEvent = activeState.event
            if (
                activeEvent is SchedulableItem.TaskWhisper ||
                    activeEvent is SchedulableItem.ContextualWhisper
            ) {
                if (reason.shouldLog) {
                    defaultState?.let {
                        when (activeEvent) {
                            is SchedulableItem.TaskWhisper ->
                                eventLogger.logTaskWhisperDismissed(
                                    it.packageName,
                                    shortWhisperSceneRepository.instanceId,
                                )

                            is SchedulableItem.ContextualWhisper ->
                                eventLogger.logContextualWhisperDismissed(
                                    it.packageName,
                                    shortWhisperSceneRepository.instanceId,
                                )
                        }
                    }
                }

                backgroundScope.launch(backgroundDispatcher) {
                    scheduler.clear { it === activeEvent }
                }
            }
        }
    }

    private fun AgentTaskStateModel.resolveClickAction(): AgentTaskStateModel {
        return if (!supportsClick) copy(clickAction = null) else this
    }

    private fun AgentTaskEventModel.resolveClickAction(): AgentTaskEventModel {
        return when {
            !supportsClick -> copy(clickAction = null)
            clickAction == null ->
                copy(
                    clickAction =
                        defaultState?.clickAction?.let { EventClickAction.PendingIntent(it) }
                )
            else -> this
        }
    }

    private fun AgentContextualEventModel.resolveClickAction(): AgentContextualEventModel {
        return if (!supportsClick) copy(clickAction = null) else this
    }

    private fun validateRequestState(
        request: Any?,
        @UserIdInt userId: Int? = null,
    ): SetAgentTaskResultModel.Error? {
        val error = isErrorState(userId) ?: return null
        logger.d({ "Error when processing $str1: $str2" }) {
            str1 = request.toString()
            str2 = error.toString()
        }
        return error
    }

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

    override fun generateInstanceId(): InstanceId {
        return instanceIdSequence.newInstanceId()
    }
}
