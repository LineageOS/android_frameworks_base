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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

class LargeScreenStatusBarViewModel
@AssistedInject
constructor(@Assisted val displayId: Int, private val sceneInteractor: SceneInteractor) :
    HydratedActivatable(enableEnqueuedActivations = true) {

    /** True if the DesktopStatusBar should be visible. */
    val isVisible: Boolean by derivedStateOf {
        Overlays.Bouncer !in sceneInteractor.transitionState.currentOverlays
    }

    /** Inject this to create the display-dependent view model */
    @AssistedFactory
    interface Factory {
        fun create(displayId: Int): LargeScreenStatusBarViewModel
    }
}
