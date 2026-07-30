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

package com.android.systemui.screencapture.ui.viewmodel

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.TransitionState
import androidx.compose.runtime.getValue
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiState
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureOverlayStateInteractor
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class ScreenCaptureUiDialogViewModelImpl
@AssistedInject
constructor(
    @Assisted private val type: ScreenCaptureType,
    private val interactor: ScreenCaptureUiInteractor,
    private val overlayInteractor: ScreenCaptureOverlayStateInteractor,
) : HydratedActivatable(), ScreenCaptureUiDialogViewModel {

    val isLargeScreen: Boolean by
        interactor.isLargeScreen.hydratedStateOf("ScreenCaptureUiDialogViewModelImpl#isLargeScreen")

    override var isDismissed: Boolean = false
        private set

    private val _visibleTransitionState =
        MutableTransitionState(ScreenCaptureUiDialogVisibilityState.invisible)
    override val visibleTransitionState: TransitionState<ScreenCaptureUiDialogVisibilityState> =
        _visibleTransitionState

    override suspend fun onActivated() {
        coroutineScope {
            overlayInteractor.isVisible.onEach { setOverlayVisibility(it) }.launchIn(this)
            interactor
                .uiState(type)
                .onEach { setToolbarVisibility(it is ScreenCaptureUiState.Visible) }
                .launchIn(this)
        }
    }

    override fun dismiss() {
        _visibleTransitionState.targetState = ScreenCaptureUiDialogVisibilityState.invisible
        isDismissed = true
    }

    override fun show() {
        isDismissed = false
        setToolbarVisibility(true)
    }

    private fun setToolbarVisibility(visible: Boolean) {
        if (isDismissed) return
        _visibleTransitionState.targetState =
            _visibleTransitionState.targetState.copy(shouldShowToolbar = visible)
    }

    private fun setOverlayVisibility(visible: Boolean) {
        if (isDismissed) return
        _visibleTransitionState.targetState =
            _visibleTransitionState.targetState.copy(shouldShowOverlay = visible)
    }

    @AssistedFactory
    interface Factory {

        fun create(type: ScreenCaptureType): ScreenCaptureUiDialogViewModelImpl
    }
}
