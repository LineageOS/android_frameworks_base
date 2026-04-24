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

package com.android.systemui.scene.ui.viewmodel

import androidx.compose.runtime.Stable
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.notification.stack.domain.interactor.LockscreenNotificationsInteractor
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

private const val BOUNCER_CONTENTS_PASSIVE_AUTH_DELAY = 500

@Stable
class LockscreenNotificationsShadeViewModel
@AssistedInject
constructor(private val lockscreenNotificationsInteractor: LockscreenNotificationsInteractor) :
    HydratedActivatable(true) {
    val notifsHiddenByShowNotificationsOnLockscreenSetting by
        lockscreenNotificationsInteractor.notifsHiddenByShowNotificationsOnLockscreenSetting
            .hydratedStateOf(initialValue = false)

    fun requestAuthToShowShade(onCancelSceneKey: SceneKey) {
        enqueueOnActivatedScope {
            lockscreenNotificationsInteractor.requestAuthToShowShade(
                onCancelScene = onCancelSceneKey
            )
        }
    }

    fun createAuthRequest(transitionState: TransitionState?): ShadeAuthRequest {
        val transition = transitionState as? TransitionState.Transition
        val isTransitioningToShade =
            transition != null &&
                (transition.isTransitioning(to = Scenes.Shade) ||
                    transition.isTransitioning(to = Overlays.NotificationsShade))
        val shouldAuth =
            isTransitioningToShade &&
                notifsHiddenByShowNotificationsOnLockscreenSetting &&
                transition!!.progress > SHADE_TRANSITION_PROGRESS_THRESHOLD
        if (shouldAuth) {
            return ShadeAuthRequest(
                required = true,
                onCancelSceneKey =
                    when {
                        // If we're transitioning from a Scene, we should go back to it onCancel
                        transition?.fromContent is SceneKey -> transition.fromContent as SceneKey

                        // Else, we can use the current Scene - but make sure it's not the Shade
                        // (and if it is, instead the onCancel scene is the Lockscreen)
                        transition?.currentScene == Scenes.Shade -> Scenes.Lockscreen
                        else -> transition?.currentScene
                    },
            )
        } else {
            return ShadeAuthRequest(required = false)
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): LockscreenNotificationsShadeViewModel
    }

    companion object {
        const val SHADE_TRANSITION_PROGRESS_THRESHOLD = .8f
    }
}

data class ShadeAuthRequest(val required: Boolean, val onCancelSceneKey: SceneKey? = null)
