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
import android.graphics.drawable.Drawable
import com.android.systemui.agenticon.domain.interactor.IconSceneInteractor
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.plugins.ActivityStarter
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

class IconSceneViewModelImpl
@Inject
constructor(
    private val interactor: IconSceneInteractor,
    private val activityStarter: ActivityStarter,
    @UiBackground private val uiBackgroundCoroutineContext: CoroutineContext,
) : IconSceneViewModel {
    override val icon: UntrustedIconModel?
        get() = interactor.icon

    override val animateIndefinitely: Boolean
        get() = interactor.animateIndefinitely

    override fun onClick() {
        interactor.clickIntent?.let { activityStarter.postStartActivityDismissingKeyguard(it) }
    }

    override suspend fun loadDrawable(context: Context): Drawable? {
        val currentIcon = icon ?: return null
        return withContext(uiBackgroundCoroutineContext) {
            currentIcon.icon.loadDrawable(
                context.createPackageContext(currentIcon.appPackageName, /* flags= */ 0)
            )
        }
    }
}
