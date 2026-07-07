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

package com.android.systemui.screenrecord.domain.interactor

import android.media.projection.StopReason
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiSource
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.control.ICallback
import com.android.systemui.screencapture.record.control.shared.model.RecordingTarget
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screencapture.record.largescreen.shared.model.ScreenCaptureRegion
import com.android.systemui.screenrecord.data.repository.ScreenRecordingServiceRepository
import javax.inject.Inject

/**
 * This interactor handles communication between screen recording controlling api and the System UI.
 */
// Keep unscoped as the only instance create should be in the
// [com.android.systemui.screenrecord.service.ScreenRecordingControlService] and it's life span
// should be bound to that service
class ScreenRecordingControlServiceInteractor
@Inject
constructor(
    private val screenRecordingServiceRepository: ScreenRecordingServiceRepository,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
) {

    fun showScreenRecordingUi(parameters: RecordingUiParameters?, callback: ICallback?) {
        screenCaptureUiInteractor.show(
            parameters =
                ScreenCaptureUiParameters.Record(
                    recordingUiParameters = parameters ?: RecordingUiParameters(),
                    largeScreenParameters =
                        ScreenCaptureUiParameters.Record.LargeScreenCaptureUiParameters(
                            defaultCaptureRegion =
                                parameters?.defaultRecordingTarget?.toCaptureRegion()
                        ),
                ),
            source = ScreenCaptureUiSource.API,
        )
    }

    fun stopScreenRecording() {
        screenRecordingServiceRepository.stopRecording(StopReason.STOP_HOST_APP)
    }
}

private fun Int.toCaptureRegion(): ScreenCaptureRegion? =
    when (this) {
        RecordingTarget.ENTIRE_SCREEN -> ScreenCaptureRegion.FULLSCREEN
        RecordingTarget.SINGLE_APP -> ScreenCaptureRegion.APP_WINDOW
        RecordingTarget.SCREEN_REGION -> ScreenCaptureRegion.PARTIAL
        else -> null
    }
