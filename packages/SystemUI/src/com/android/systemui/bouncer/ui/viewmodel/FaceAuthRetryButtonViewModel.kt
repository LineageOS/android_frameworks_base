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

package com.android.systemui.bouncer.ui.viewmodel

import androidx.compose.runtime.getValue
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryFaceAuthInteractor
import com.android.systemui.lifecycle.HydratedActivatable
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** Models the UI state for `FaceAuthRetryButton`. */
class FaceAuthRetryButtonViewModel
@AssistedInject
constructor(private val faceAuthInteractor: DeviceEntryFaceAuthInteractor) : HydratedActivatable() {

    /** Represents the current visual state of the button. */
    enum class VisualState {
        /** The button should indicate that face authentication can be started. */
        FACE_AUTH_IDLE,
        /** The button should indicate that face authentication is running. */
        FACE_AUTH_RUNNING,
    }

    val isVisible: Boolean by
        faceAuthInteractor.canFaceAuthRunFlow.hydratedStateOf(
            "FaceAuthRetryButtonViewModel#isVisible"
        )

    private val isAuthRunning: Boolean by
        faceAuthInteractor.isAuthRunningFlow.hydratedStateOf(
            "FaceAuthRetryButtonViewModel#isRunning"
        )

    val visualState: VisualState
        get() =
            if (isAuthRunning) {
                VisualState.FACE_AUTH_RUNNING
            } else {
                VisualState.FACE_AUTH_IDLE
            }

    val isEnabled: Boolean
        get() = isVisible && !isAuthRunning

    fun onClicked() {
        faceAuthInteractor.onRetryButtonClicked()
    }

    @AssistedFactory
    interface Factory {
        fun create(): FaceAuthRetryButtonViewModel
    }
}
