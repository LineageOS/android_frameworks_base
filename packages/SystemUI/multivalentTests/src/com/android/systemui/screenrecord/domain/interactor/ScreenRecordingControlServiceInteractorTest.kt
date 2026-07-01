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
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiSource
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiState
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor
import com.android.systemui.screencapture.record.control.ICallback
import com.android.systemui.screencapture.record.control.shared.model.RecordingTarget
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters
import com.android.systemui.screencapture.record.control.shared.model.Status
import com.android.systemui.screencapture.record.largescreen.shared.model.ScreenCaptureRegion
import com.android.systemui.screenrecord.ScreenRecordingAudioSource
import com.android.systemui.screenrecord.data.repository.screenRecordingServiceRepository
import com.android.systemui.screenrecord.service.fakeScreenRecordingService
import com.android.systemui.screenrecord.shared.model.ScreenRecordingParameters
import com.android.systemui.screenrecord.shared.model.ScreenRecordingStatus
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenRecordingControlServiceInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val callback = FakeCallback()
    private val underTest by lazy { kosmos.screenRecordingControlServiceInteractor }

    @Test
    fun showScreenRecordingUi_withNullParameters_showsUiWithDefaultParams() =
        kosmos.runTest {
            val uiState by
                collectLastValue(screenCaptureUiInteractor.uiState(ScreenCaptureType.RECORD))

            applicationCoroutineScope.launch { underTest.showScreenRecordingUi(null, callback) }

            val expectedParams =
                ScreenCaptureUiParameters.Record(
                    recordingUiParameters = RecordingUiParameters(),
                    largeScreenParameters =
                        ScreenCaptureUiParameters.Record.LargeScreenCaptureUiParameters(
                            defaultCaptureRegion = null
                        ),
                )
            assertThat(uiState).isEqualTo(ScreenCaptureUiState.Visible(expectedParams))
            assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(uiEventLoggerFake.eventId(0)).isEqualTo(ScreenCaptureUiSource.API.event.id)
            assertThat(callback.statusHistory).isEmpty()
        }

    @Test
    fun showScreenRecordingUi_withParameters_showsUiWithMappedParams() =
        kosmos.runTest {
            val uiState by
                collectLastValue(screenCaptureUiInteractor.uiState(ScreenCaptureType.RECORD))
            val customParams =
                RecordingUiParameters(
                    isScreenshotAllowed = false,
                    defaultRecordingTarget = RecordingTarget.SINGLE_APP,
                    outputUri = "content://test".toUri(),
                )

            applicationCoroutineScope.launch {
                underTest.showScreenRecordingUi(customParams, callback)
            }

            val expectedParams =
                ScreenCaptureUiParameters.Record(
                    recordingUiParameters = customParams,
                    largeScreenParameters =
                        ScreenCaptureUiParameters.Record.LargeScreenCaptureUiParameters(
                            defaultCaptureRegion = ScreenCaptureRegion.APP_WINDOW
                        ),
                )
            assertThat(uiState).isEqualTo(ScreenCaptureUiState.Visible(expectedParams))
            assertThat(uiEventLoggerFake.numLogs()).isEqualTo(1)
            assertThat(uiEventLoggerFake.eventId(0)).isEqualTo(ScreenCaptureUiSource.API.event.id)
            assertThat(callback.statusHistory).isEmpty()
        }

    @Test
    fun stopScreenRecording_stopsRecordingInRepository() =
        kosmos.runTest {
            val status by collectLastValue(screenRecordingServiceRepository.status)
            screenRecordingServiceRepository.startRecording(
                ScreenRecordingParameters(
                    captureTarget = null,
                    audioSource = ScreenRecordingAudioSource.NONE,
                    displayId = 0,
                    shouldShowTaps = false,
                )
            )

            underTest.stopScreenRecording()

            assertThat(status).isEqualTo(ScreenRecordingStatus.Stopped(StopReason.STOP_HOST_APP))
        }

    @Test
    fun showScreenRecordingUi_alreadyRecording_notifiesCallbackCancelledAndDoesNotShowUi() =
        kosmos.runTest {
            screenRecordingServiceRepository.startRecording(
                ScreenRecordingParameters(
                    captureTarget = null,
                    audioSource = ScreenRecordingAudioSource.NONE,
                    displayId = 0,
                    shouldShowTaps = false,
                )
            )

            applicationCoroutineScope.launch { underTest.showScreenRecordingUi(null, callback) }

            assertThat(callback.statusHistory).containsExactly(Status.Cancelled)
        }

    @Test
    fun showScreenRecordingUi_withCallback_observesRecordingSaved() =
        kosmos.runTest {
            val recordingServiceStatus by collectLastValue(fakeScreenRecordingService.status)
            val uri = "content://test".toUri()
            // use testScope to timeout when showScreenRecordingUi doesn't finish for some reason
            testScope.launch {
                underTest.showScreenRecordingUi(RecordingUiParameters(outputUri = uri), callback)
            }
            screenRecordingServiceRepository.startRecording(
                ScreenRecordingParameters(
                    captureTarget = null,
                    audioSource = ScreenRecordingAudioSource.NONE,
                    displayId = 0,
                    shouldShowTaps = false,
                    outputUri = uri,
                )
            )
            underTest.stopScreenRecording()

            with(fakeScreenRecordingService.currentCallback!!) {
                onSavingRecording(uri, 1)
                onRecordingSaved(uri, mock {}, 1)
            }

            assertThat(callback.statusHistory)
                .containsExactly(Status.Started, Status.Stopped, Status.Saved(uri))
                .inOrder()
        }

    @Test
    fun showScreenRecordingUi_withCallback_uiDismissedWithoutRecording_notifiesCancelled() =
        kosmos.runTest {
            // use testScope to timeout when showScreenRecordingUi doesn't finish for some reason
            testScope.launch { underTest.showScreenRecordingUi(null, callback) }

            screenCaptureUiInteractor.hide(ScreenCaptureType.RECORD)

            assertThat(callback.statusHistory).containsExactly(Status.Cancelled).inOrder()
        }

    private class FakeCallback : ICallback.Stub() {
        val statusHistory = mutableListOf<Status>()

        override fun onStatusChanged(status: Status) {
            statusHistory.add(status)
        }
    }
}
