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
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractor
import com.android.systemui.agenticon.shared.metrics.AgentIconEventLogger
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject

// TODO(b/514312074): this should be a @PerDisplaySingleton but is currently injected in
//  `StatusBarElementProvider` which is a @SysUISingleton
@SysUISingleton
class IconSceneViewModelImpl
@Inject
constructor(
    private val interactor: IconSceneInteractor,
    private val egressInteractor: AgentEgressInteractor,
    private val agentIconViewModelHelper: AgentIconViewModelHelper,
    private val eventLogger: AgentIconEventLogger,
) : IconSceneViewModel {
    override val icon: UntrustedIconModel?
        get() = interactor.icon

    override val iconAnimatedAtLeastOnce: Boolean
        get() = interactor.iconAnimatedAtLeastOnce

    override fun onIconAnimated(forIcon: UntrustedIconModel?) {
        interactor.onIconAnimated(forIcon)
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
