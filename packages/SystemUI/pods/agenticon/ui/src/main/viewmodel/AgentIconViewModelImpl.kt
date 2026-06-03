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

import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Drawable
import com.android.compose.animation.scene.HoistedSceneTransitionLayoutState
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.plugins.ActivityStarter
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

class AgentIconViewModelImpl
@AssistedInject
constructor(
    val interactor: AgentIconInteractor,
    @UiBackground private val uiBackgroundCoroutineContext: CoroutineContext,
    private val activityStarter: ActivityStarter,
) : AgentIconViewModel, HydratedActivatable() {
    override val agentIconState: AgentIconModel
        get() = interactor.agentIconState

    override val stlState: HoistedSceneTransitionLayoutState
        get() = interactor.stlState

    override suspend fun loadDrawable(icon: UntrustedIconModel, context: Context): Drawable? {
        return withContext(uiBackgroundCoroutineContext) {
            // Using `loadDrawable` is safe here because we create a context for the icon's package,
            // which ensures we only access URIs that the icon's package can access. The icon is
            // also checked at the API level in `StatusBarManagerService` to verify the calling
            // package is allowed to access the icon URI.
            icon.icon.loadDrawable(
                context.createPackageContext(icon.appPackageName, /* flags= */ 0)
            )
        }
    }

    override fun launchAgentIntent(intent: PendingIntent) {
        activityStarter.postStartActivityDismissingKeyguard(intent)
    }

    @AssistedFactory
    interface Factory : AgentIconViewModel.Factory {
        override fun create(): AgentIconViewModelImpl
    }
}
