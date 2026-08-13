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

package com.android.systemui.deviceentry.domain.interactor

import com.android.compose.animation.scene.SceneKey
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.SupervisionInteractor
import javax.inject.Inject

/**
 * Interactor for handling restricted mode for supervision.
 *
 * This interactor is responsible for determining if the device is in restricted supervision mode
 * and for redirecting to the supervision scene when necessary.
 */
@SysUISingleton
class SupervisionRestrictedModeInteractor
@Inject
constructor(
    private val supervisionInteractor: SupervisionInteractor,
    private val sceneInteractor: SceneInteractor,
) {
    /**
     * Returns true if the supervision lockscreen scene flag is enabled and the supervision
     * interactor reports that the device is in restricted mode.
     */
    val isRestricted: Boolean
        get() = Flags.supervisionLockscreenScene() && supervisionInteractor.isRestricted

    /**
     * Returns the scene to redirect to based on the current restriction mode and the target scene.
     */
    fun redirectScene(toScene: SceneKey): SceneKey {
        if (isRestricted && toScene == Scenes.Gone) {
            return Scenes.Supervision
        }
        return toScene
    }
}
