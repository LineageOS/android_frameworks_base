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

import android.app.PendingIntent
import com.android.systemui.agenticon.data.repository.IconSceneRepository
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlin.time.TimeMark

@SysUISingleton
class IconSceneInteractorImpl @Inject constructor(private val repository: IconSceneRepository) :
    IconSceneInteractor {
    override val icon: UntrustedIconModel?
        get() = repository.icon

    override val clickIntent: PendingIntent?
        get() = repository.clickIntent

    override val shouldLoopAnimation: Boolean?
        get() = repository.shouldLoopAnimation

    override val shouldPlayAnimation: Boolean?
        get() = repository.shouldPlayAnimation

    override val iconAnimatedAtLeastOnce: Boolean
        get() = repository.iconAnimatedAtLeastOnce

    override fun getOrSetAnimationStartTime(): TimeMark {
        return repository.getOrSetAnimationStartTime()
    }

    override fun onIconAnimated(forIcon: UntrustedIconModel?) {
        repository.onStateIconAnimationFinished(forIcon)
    }
}
