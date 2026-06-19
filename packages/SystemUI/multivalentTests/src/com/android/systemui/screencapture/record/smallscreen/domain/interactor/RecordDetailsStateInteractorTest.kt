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

package com.android.systemui.screencapture.record.smallscreen.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.screencapture.record.camera.data.repository.fakeScreenRecordCameraRepository
import com.android.systemui.screencapture.record.camera.domain.interactor.screenRecordCameraInteractor
import com.android.systemui.screencapture.record.camera.domain.model.CameraBackground
import com.android.systemui.screencapture.record.camera.shared.model.CameraState
import com.android.systemui.screencapture.record.smallscreen.data.repository.recordDetailsStateRepository
import com.android.systemui.screencapture.record.smallscreen.shared.model.Details
import com.android.systemui.screencapture.record.smallscreen.shared.model.Palette
import com.android.systemui.screencapture.record.smallscreen.shared.model.ScreenRecordingUiState
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class RecordDetailsStateInteractorTest : SysuiTestCase() {

    private val kosmos: Kosmos = testKosmosNew()

    private val underTest: RecordDetailsStateInteractor by lazy {
        kosmos.recordDetailsStateInteractor
    }

    @Test
    fun initialState_matchesRepository() =
        kosmos.runTest {
            val repoState =
                ScreenRecordingUiState(palette = Palette.Markup, details = Details.Settings)
            recordDetailsStateRepository.state = repoState

            assertThat(underTest.state).isEqualTo(repoState)
        }

    @Test
    fun setState_updatesRepository() =
        kosmos.runTest {
            val newState =
                ScreenRecordingUiState(palette = Palette.Markup, details = Details.ColorSelector)
            underTest.state = newState

            assertThat(recordDetailsStateRepository.state).isEqualTo(newState)
        }

    @Test
    fun paletteSelfie_cameraDisabled_returnsPaletteInvisible() =
        kosmos.runTest {
            recordDetailsStateRepository.state =
                ScreenRecordingUiState(palette = Palette.Selfie, details = Details.Settings)

            fakeScreenRecordCameraRepository.setCameraState(CameraState.Stopped)
            screenRecordCameraInteractor.setBackground(
                screenRecordCameraInteractor.cameraBackgrounds.first {
                    it is CameraBackground.Enabled
                }
            )

            assertThat(underTest.state.palette).isEqualTo(Palette.Invisible)
        }

    @Test
    fun paletteSelfie_backgroundDisabled_returnsPaletteInvisible() =
        kosmos.runTest {
            recordDetailsStateRepository.state =
                ScreenRecordingUiState(palette = Palette.Selfie, details = Details.Settings)

            fakeScreenRecordCameraRepository.setCameraState(CameraState.Started)
            screenRecordCameraInteractor.setBackground(CameraBackground.Disabled)

            assertThat(underTest.state.palette).isEqualTo(Palette.Invisible)
        }

    @Test
    fun paletteSelfie_cameraEnabledAndBackgroundEnabled_returnsPaletteSelfie() =
        kosmos.runTest {
            val originalState =
                ScreenRecordingUiState(palette = Palette.Selfie, details = Details.Settings)
            recordDetailsStateRepository.state = originalState

            fakeScreenRecordCameraRepository.setCameraState(CameraState.Started)
            screenRecordCameraInteractor.setBackground(
                screenRecordCameraInteractor.cameraBackgrounds.first {
                    it is CameraBackground.Enabled
                }
            )

            assertThat(underTest.state).isEqualTo(originalState)
        }

    @Test
    fun paletteNotSelfie_cameraDisabled_returnsOriginalPalette() =
        kosmos.runTest {
            val originalState =
                ScreenRecordingUiState(palette = Palette.Markup, details = Details.Settings)
            recordDetailsStateRepository.state = originalState

            fakeScreenRecordCameraRepository.setCameraState(CameraState.Stopped)
            screenRecordCameraInteractor.setBackground(CameraBackground.Disabled)

            assertThat(underTest.state).isEqualTo(originalState)
        }
}
