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

import android.content.res.Resources
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.SetAgentTaskResultModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SysUISingleton
class AgentIconRepository
@Inject
constructor(
    @Main resources: Resources,
    private val secureSettings: SecureSettings,
    @Background private val backgroundScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    private val userRepository: UserRepository,
) : CoreStartable {
    /** SceneTransitionLayoutState of the AgentIcon STL. For scene see [AgentIconStl.Scenes]. */
    val stlState = HoistedSceneTransitionLayoutState(AgentIconStl.Scenes.Gone)

    /**
     * Represents the default state that should be used if no on-demand agent tasks have been sent.
     *
     * If null, then the agent icon UI will be effectively disabled, since an agent needs to set up
     * a default state in order to support on-demand task states.
     */
    var defaultState: AgentDefaultStateModel? = null

    /**
     * An interruptable job that holds a timer that will trigger a transition back from the Whisper
     * scene after the timer has run out.
     *
     * This job should be completed with the correct result value based on whether the whisper
     * and/or state was shown.
     */
    var whisperTimeoutJob: Deferred<SetAgentTaskResultModel>? = null

    /**
     * An interruptable job that tracks the time for the currently enqueued contextual event, while
     * task events are being processed.
     *
     * If this is cancelled, it means that the corresponding contextual event should not be shown.
     *
     * If this terminates with a Duration, it indicates how long that wait was.
     */
    var queuedContextualEventElapsedTimeJob: Deferred<Duration>? = null

    /**
     * Whether the feature is supported by this device and build. This is not expected to change
     * during runtime.
     */
    val isAgentIconFeatureSupported =
        resources.getBoolean(com.android.internal.R.bool.config_isAgentTaskFeatureSupported)

    /** Whether the feature supports clicks. This is not expected to change during runtime. */
    val doesAgentIconSupportClicks =
        resources.getBoolean(
            com.android.internal.R.bool.config_doesAgentTaskFeatureSupportLaunching
        )

    private val isAgentIconSettingEnabledDefault =
        if (
            resources.getBoolean(
                com.android.internal.R.bool.config_isAgentTaskSettingEnabledDefault
            )
        )
            1
        else 0

    /** Whether or not the user has enabled the Agent Icon setting in the Settings app. */
    var isAgentIconSettingEnabled by mutableStateOf(false)
        private set

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !isAgentIconFeatureSupported) {
            return
        }
        backgroundScope.launch {
            userRepository.selectedUser
                .flatMapLatestConflated { selectedUser ->
                    secureSettings
                        .observerFlow(
                            selectedUser.userInfo.id,
                            Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                        )
                        .onStart { emit(Unit) }
                        .map { selectedUser.userInfo.id }
                }
                .flowOn(backgroundDispatcher)
                .collect { setAgentIconEnabledSetting(it) }
        }
    }

    private suspend fun setAgentIconEnabledSetting(userId: Int) {
        withContext(backgroundDispatcher) {
            isAgentIconSettingEnabled =
                secureSettings.getIntForUser(
                    Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                    isAgentIconSettingEnabledDefault,
                    userId,
                ) == 1
        }
    }
}
