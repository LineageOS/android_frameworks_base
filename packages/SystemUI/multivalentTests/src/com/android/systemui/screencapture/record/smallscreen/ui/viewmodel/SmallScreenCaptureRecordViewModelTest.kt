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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import android.media.projection.StopReason
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.screencapture.record.shared.model.ScreenRecordEvent
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import com.android.systemui.screenrecord.domain.interactor.screenRecordingServiceInteractor
import com.android.systemui.screenrecord.shared.model.ScreenRecordingParametersFactory
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class SmallScreenCaptureRecordViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest by lazy {
        kosmos.smallScreenCaptureRecordViewModelFactory.create().apply {
            activateIn(kosmos.testScope)
        }
    }

    @Test
    fun onPrimaryButtonTapped_whenNotRecording_logsStartedEvent() = kosmos.runTest {
        screenRecordingServiceInteractor.stopRecording(StopReason.STOP_HOST_APP)

        underTest.onPrimaryButtonTapped()

        // Verify event logged
        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(ScreenRecordEvent.SCREEN_RECORD_RECORDING_STARTED.id)
    }

    @Test
    fun onPrimaryButtonTapped_whenRecording_logsStoppedEvent() = kosmos.runTest {
        screenRecordingServiceInteractor.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        underTest.onPrimaryButtonTapped()

        assertThat(uiEventLoggerFake.eventId(0))
            .isEqualTo(ScreenRecordEvent.SCREEN_RECORD_RECORDING_STOPPED_TOOLBAR.id)
    }

    @Test
    fun getWindowState_whenNotRecording_toolbarAndOverlayShown() = kosmos.runTest {
        screenRecordingServiceInteractor.stopRecording(StopReason.STOP_HOST_APP)

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = true,
                    shouldBackAffectOverlay = true,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenNotRecording_onlyToolbarShown() = kosmos.runTest {
        screenRecordingServiceInteractor.stopRecording(StopReason.STOP_HOST_APP)

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = false,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = true,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenNotRecording_onlyOverlayShown() = kosmos.runTest {
        screenRecordingServiceInteractor.stopRecording(StopReason.STOP_HOST_APP)

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = false,
                    shouldShowOverlay = true,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = false,
                    shouldBackAffectOverlay = true,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenNotRecording_invisible() = kosmos.runTest {
        screenRecordingServiceInteractor.stopRecording(StopReason.STOP_HOST_APP)

        val windowState = underTest.getWindowState(ScreenCaptureUiDialogVisibilityState.invisible)

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = false,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenRecording_toolbarAndOverlayShown() = kosmos.runTest {
        screenRecordingServiceInteractor.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = true,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = true,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenRecording_onlyToolbarShown() = kosmos.runTest {
        screenRecordingServiceInteractor.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = true,
                    shouldShowOverlay = false,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = true,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = true,
                )
            )
    }

    @Test
    fun getWindowState_whenRecording_onlyOverlayShown() = kosmos.runTest {
        screenRecordingServiceInteractor.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        val windowState =
            underTest.getWindowState(
                ScreenCaptureUiDialogVisibilityState(
                    shouldShowToolbar = false,
                    shouldShowOverlay = true,
                )
            )

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = false,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = false,
                )
            )
    }

    @Test
    fun getWindowState_whenRecording_invisible() = kosmos.runTest {
        screenRecordingServiceInteractor.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        val windowState = underTest.getWindowState(ScreenCaptureUiDialogVisibilityState.invisible)

        assertThat(windowState)
            .isEqualTo(
                WindowState(
                    shouldBackAffectToolbar = false,
                    shouldBackAffectOverlay = false,
                    isWindowFocusable = false,
                )
            )
    }
}
