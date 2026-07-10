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
import com.android.app.tracing.coroutines.launchInTraced
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiSource
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiState
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.control.ICallback
import com.android.systemui.screencapture.record.control.shared.model.RecordingTarget
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screencapture.record.control.shared.model.Status
import com.android.systemui.screencapture.record.largescreen.shared.model.ScreenCaptureRegion
import com.android.systemui.screencapture.record.shared.ScreenRecordingLogger
import com.android.systemui.screenrecord.data.repository.ScreenRecordingServiceRepository
import com.android.systemui.screenrecord.shared.model.ScreenRecording
import com.android.systemui.screenrecord.shared.model.ScreenRecordingStatus
import com.android.systemui.util.kotlin.pairwiseBy
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext

/**
 * This interactor handles communication between screen recording controlling api and the System UI.
 */
// Keep unscoped as the only instance create should be in the
// [com.android.systemui.screenrecord.service.ScreenRecordingControlService] and it's life span
// should be bound to that service
class ScreenRecordingControlServiceInteractor
@Inject
constructor(
    @param:Background private val bgCoroutineContext: CoroutineContext,
    private val screenRecordingServiceRepository: ScreenRecordingServiceRepository,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
    private val screenRecordingLogger: ScreenRecordingLogger,
) {

    suspend fun showScreenRecordingUi(
        parameters: RecordingUiParameters?,
        callback: ICallback?,
    ): Unit = coroutineScope {
        if (screenRecordingServiceRepository.status.value.isRecording) {
            callback?.notifyStatusChange(Status.Cancelled)
            return@coroutineScope
        }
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
        if (callback != null) {
            observeRecordingStateChanges(this, callback)
            observingUiStateChanges(this, callback)
        }
    }

    fun stopScreenRecording() {
        screenRecordingServiceRepository.stopRecording(StopReason.STOP_HOST_APP)
    }

    private fun observeRecordingStateChanges(scope: CoroutineScope, callback: ICallback) {
        screenRecordingServiceRepository.status
            .onEach {
                if (it is ScreenRecordingStatus.Started) {
                    callback.notifyStatusChange(Status.Started)
                }
            }
            .launchInTraced(
                spanName = "ScreenRecordingControlServiceInteractor#status",
                scope = scope,
            )
        screenRecordingServiceRepository.screenRecordings
            .onEach { screenRecording ->
                callback.notifyStatusChange(screenRecording.apiStatus)
                if (
                    screenRecording is ScreenRecording.Saved ||
                        screenRecording is ScreenRecording.NotSaved
                ) {
                    scope.cancel()
                }
            }
            .launchInTraced(
                spanName = "ScreenRecordingControlServiceInteractor#screenRecordings",
                scope = scope,
            )
    }

    private fun observingUiStateChanges(scope: CoroutineScope, callback: ICallback) {
        screenCaptureUiInteractor
            .uiState(ScreenCaptureType.RECORD)
            .pairwiseBy { old, new ->
                old is ScreenCaptureUiState.Visible && new is ScreenCaptureUiState.Invisible
            }
            .map { changedToInvisible ->
                val recordingCancelled =
                    changedToInvisible && !screenRecordingServiceRepository.status.value.isRecording
                if (recordingCancelled) {
                    callback.notifyStatusChange(Status.Cancelled)
                    scope.cancel()
                }
                recordingCancelled
            }
            .launchInTraced(
                spanName = "ScreenRecordingControlServiceInteractor#uiState",
                scope = scope,
            )
    }

    private suspend fun ICallback.notifyStatusChange(status: Status) {
        withContext(bgCoroutineContext) { onStatusChanged(status) }
        screenRecordingLogger.apiCallbackStatusSent(status)
    }
}

private fun Int.toCaptureRegion(): ScreenCaptureRegion? =
    when (this) {
        RecordingTarget.ENTIRE_SCREEN -> ScreenCaptureRegion.FULLSCREEN
        RecordingTarget.SINGLE_APP -> ScreenCaptureRegion.APP_WINDOW
        RecordingTarget.SCREEN_REGION -> ScreenCaptureRegion.PARTIAL
        else -> null
    }
