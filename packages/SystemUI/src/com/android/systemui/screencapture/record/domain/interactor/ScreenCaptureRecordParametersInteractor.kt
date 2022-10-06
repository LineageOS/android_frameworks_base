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

package com.android.systemui.screencapture.record.domain.interactor

import android.net.Uri
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screencapture.record.data.repository.ScreenCaptureRecordParametersRepository
import com.android.systemui.screenrecord.ScreenRecordingAudioSource
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.screenrecord.shared.model.ScreenRecordingStatus
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@ScreenCaptureScope
class ScreenCaptureRecordParametersInteractor
@Inject
constructor(
    @ScreenCapture coroutineScope: CoroutineScope,
    @ScreenCapture parameters: ScreenCaptureUiParameters.Record,
    private val serviceInteractor: ScreenRecordingServiceInteractor,
    private val repository: ScreenCaptureRecordParametersRepository,
) {

    private val recordingUiParameters: RecordingUiParameters = parameters.recordingUiParameters

    val outputUri: Uri? = recordingUiParameters.outputUri

    val isDeviceAudioAllowed: Boolean = recordingUiParameters.deviceAudio.isAllowed

    val isMicrophoneAudioAllowed: Boolean = recordingUiParameters.micAudio.isAllowed

    val isSelfieAllowed: Boolean = recordingUiParameters.selfie.isAllowed

    val areTouchesAllowed: Boolean = recordingUiParameters.touches.isAllowed

    val isLowQualityAllowed: Boolean = recordingUiParameters.lowQuality.isAllowed

    val isLongerDurationAllowed: Boolean = recordingUiParameters.longerDuration.isAllowed

    val isHevcAllowed: Boolean = recordingUiParameters.hevc.isAllowed

    var audioSource: ScreenRecordingAudioSource
        set(value) {
            if (canChangeAudioSource.value) {
                repository.audioSource = value
            }
        }
        get() = repository.audioSource

    var shouldShowTaps: Boolean
        set(value) {
            if (!areTouchesAllowed) return
            serviceInteractor.updateShouldShowTaps(value)
            repository.shouldShowTaps = value
        }
        get() = repository.shouldShowTaps

    var shouldShowFrontCamera: Boolean
        set(value) {
            if (!isSelfieAllowed) return
            if (value) {
                audioSource = audioSource.withEnabledMic()
            }
            repository.shouldShowFrontCamera = value
        }
        get() = repository.shouldShowFrontCamera

    var lowQuality: Boolean
        set(value) {
            if (!isLowQualityAllowed) return
            repository.lowQuality = value
        }
        get() = repository.lowQuality

    var longerDuration: Boolean
        set(value) {
            if (!isLongerDurationAllowed) return
            repository.longerDuration = value
        }
        get() = repository.longerDuration

    var hevc: Boolean
        set(value) {
            if (!isHevcAllowed) return
            repository.hevc = value
        }
        get() = repository.hevc

    val canChangeAudioSource: StateFlow<Boolean> =
        serviceInteractor.status
            .map { it.canChangeAudioSource() && recordingUiParameters.canChangeAudioSource() }
            .stateIn(
                coroutineScope,
                SharingStarted.Eagerly,
                serviceInteractor.status.value.canChangeAudioSource() &&
                    recordingUiParameters.canChangeAudioSource(),
            )
}

private fun ScreenRecordingAudioSource.withEnabledMic(): ScreenRecordingAudioSource =
    when (this) {
        ScreenRecordingAudioSource.MIC -> this
        ScreenRecordingAudioSource.MIC_AND_INTERNAL -> this
        ScreenRecordingAudioSource.NONE -> ScreenRecordingAudioSource.MIC
        ScreenRecordingAudioSource.INTERNAL -> ScreenRecordingAudioSource.MIC_AND_INTERNAL
    }

private fun ScreenRecordingStatus.canChangeAudioSource(): Boolean =
    this is ScreenRecordingStatus.Stopped

private fun RecordingUiParameters.canChangeAudioSource(): Boolean =
    micAudio.isAllowed || deviceAudio.isAllowed
