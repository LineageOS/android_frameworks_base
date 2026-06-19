/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.record.smallscreen.domain.interactor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.screencapture.common.ScreenCaptureUi
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.record.camera.domain.interactor.ScreenRecordCameraInteractor
import com.android.systemui.screencapture.record.camera.domain.model.CameraBackground
import com.android.systemui.screencapture.record.camera.shared.model.CameraState
import com.android.systemui.screencapture.record.smallscreen.data.repository.RecordDetailsStateRepository
import com.android.systemui.screencapture.record.smallscreen.shared.model.Palette
import com.android.systemui.screencapture.record.smallscreen.shared.model.ScreenRecordingUiState
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

@ScreenCaptureUiScope
class RecordDetailsStateInteractor
@Inject
constructor(
    @ScreenCaptureUi coroutineScope: CoroutineScope,
    cameraInteractor: ScreenRecordCameraInteractor,
    private val repository: RecordDetailsStateRepository,
) {

    private var cameraBackground: CameraBackground by
        mutableStateOf(cameraInteractor.cameraBackground.value)
    private var cameraEnabled: Boolean by
        mutableStateOf(cameraInteractor.state.value == CameraState.Started)
    var state: ScreenRecordingUiState
        get() {
            if (repository.state.palette == Palette.Selfie) {
                if (cameraBackground is CameraBackground.Disabled) {
                    return repository.state.copy(palette = Palette.Invisible)
                }
                if (!cameraEnabled) {
                    return repository.state.copy(palette = Palette.Invisible)
                }
            }
            return repository.state
        }
        set(value) {
            repository.state = value
        }

    init {
        cameraInteractor.state
            .onEach { cameraEnabled = it == CameraState.Started }
            .launchIn(coroutineScope)
        cameraInteractor.cameraBackground.onEach { cameraBackground = it }.launchIn(coroutineScope)
    }
}
