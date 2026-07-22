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

package com.android.systemui.screencapture.record.smallscreen.data.repository

import android.media.projection.StopReason
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.screencapture.record.smallscreen.shared.model.Details
import com.android.systemui.screencapture.record.smallscreen.shared.model.Palette
import com.android.systemui.screencapture.record.smallscreen.shared.model.ScreenRecordingUiState
import com.android.systemui.screenrecord.data.repository.screenRecordingServiceRepository
import com.android.systemui.screenrecord.shared.model.ScreenRecordingParametersFactory
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class RecordDetailsStateRepositoryTest : SysuiTestCase() {

    private val kosmos: Kosmos = testKosmosNew()

    private val underTest by lazy { kosmos.recordDetailsStateRepository }

    @Test
    fun initialState_whenNotRecording_isSettings() = kosmos.runTest {
        assertThat(underTest.state)
            .isEqualTo(
                ScreenRecordingUiState(palette = Palette.Invisible, details = Details.Settings)
            )
    }

    @Test
    fun initialState_whenRecordingStarted_isInvisible() = kosmos.runTest {
        screenRecordingServiceRepository.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )

        assertThat(underTest.state)
            .isEqualTo(
                ScreenRecordingUiState(palette = Palette.Invisible, details = Details.Invisible)
            )
    }

    @Test
    fun initialState_whenRecordingStarting_isInvisible() = kosmos.runTest {
        screenRecordingServiceRepository.startRecordingDelayed(
            ScreenRecordingParametersFactory.screenRecordingParameters(),
            3.seconds,
        )

        assertThat(underTest.state)
            .isEqualTo(
                ScreenRecordingUiState(palette = Palette.Invisible, details = Details.Invisible)
            )
    }

    @Test
    fun initialState_whenRecordingStopped_isSettings() = kosmos.runTest {
        screenRecordingServiceRepository.startRecording(
            ScreenRecordingParametersFactory.screenRecordingParameters()
        )
        screenRecordingServiceRepository.stopRecording(StopReason.STOP_HOST_APP)

        assertThat(underTest.state)
            .isEqualTo(
                ScreenRecordingUiState(palette = Palette.Invisible, details = Details.Settings)
            )
    }
}
