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
import com.android.systemui.agenticon.domain.interactor.AgentEgressInteractor
import com.android.systemui.agenticon.domain.interactor.AgentIconUiStateInteractor
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractor
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLogger
import com.android.systemui.agenticon.shared.model.AgentIconLocation
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import javax.inject.Inject
import kotlin.time.TimeMark

// TODO(b/514312074): this should be a @PerDisplaySingleton but is currently injected in
//  `StatusBarElementProvider` which is a @SysUISingleton
@SysUISingleton
class IconSceneViewModelImpl
@Inject
constructor(
    private val interactor: IconSceneInteractor,
    private val agentIconUiStateInteractor: AgentIconUiStateInteractor,
    private val egressInteractor: AgentEgressInteractor,
    private val agentIconViewModelHelper: AgentIconViewModelHelper,
    private val eventLogger: AgentIconEventLogger,
    @AgentIconLog logBuffer: LogBuffer,
) : IconSceneViewModel {
    private val logger = Logger(logBuffer, "IconSceneViewModel")
    override val icon: UntrustedIconModel?
        get() = interactor.icon

    override val iconAnimatedAtLeastOnce: Boolean
        get() = interactor.iconAnimatedAtLeastOnce

    override fun onIconAnimated(forIcon: UntrustedIconModel?, location: AgentIconLocation) {
        interactor.onIconAnimated(forIcon)
        // Only logging on STATUS_BAR as this viewmodel is a singleton, to avoid duplicate logs
        if (location == AgentIconLocation.STATUS_BAR) {
            if (forIcon == icon) {
                logger.i({ "Icon animation finished: $str1" }) {
                    str1 = forIcon?.contentDescription
                }
            } else {
                logger.d({ "Ignored animation finished for stale icon : $str1 (current: $str2)" }) {
                    str1 = forIcon?.contentDescription
                    str2 = icon?.contentDescription
                }
            }
        }
    }

    override fun getOrSetAnimationStartTime(): TimeMark {
        return interactor.getOrSetAnimationStartTime()
    }

    override val shouldLoopAnimation: Boolean
        get() = interactor.shouldLoopAnimation ?: false

    override val shouldPlayAnimation: Boolean
        get() = interactor.shouldPlayAnimation ?: false

    override val isEgressShowing: Boolean
        get() = resolveShowEgress(egressInteractor.egress, interactor.icon)

    override val hasClickAction: Boolean
        get() = interactor.clickIntent != null

    override fun launchAgentClickAction(bounds: Rect?) {
        val clickIntent = interactor.clickIntent ?: return
        eventLogger.logIconClick(icon)
        agentIconViewModelHelper.launchAgentIntent(clickIntent, bounds)
    }

    override fun registerSurface(location: AgentIconLocation) {
        agentIconUiStateInteractor.registerSurface(location)
    }

    override fun unregisterSurface(location: AgentIconLocation) {
        agentIconUiStateInteractor.unregisterSurface(location)
    }
}

private fun resolveShowEgress(egress: AppEgressModel, icon: UntrustedIconModel?): Boolean {
    return when {
        egress is AppEgressModel.None -> false
        icon == null -> false
        egress is AppEgressModel.Egress && egress.packageName == null -> true
        egress is AppEgressModel.Egress && egress.packageName == icon.appPackageName -> true
        else -> false
    }
}
