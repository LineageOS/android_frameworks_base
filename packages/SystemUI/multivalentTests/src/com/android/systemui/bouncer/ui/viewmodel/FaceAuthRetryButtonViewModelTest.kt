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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.bouncer.ui.viewmodel.FaceAuthRetryButtonViewModel.VisualState
import com.android.systemui.deviceentry.shared.FaceAuthUiEvent
import com.android.systemui.keyguard.data.repository.fakeDeviceEntryFaceAuthRepository
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class FaceAuthRetryButtonViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val repository = kosmos.fakeDeviceEntryFaceAuthRepository

    private lateinit var underTest: FaceAuthRetryButtonViewModel

    @Before
    fun setUp() {
        underTest = kosmos.faceAuthRetryButtonViewModel
        underTest.activateIn(kosmos.testScope)
    }

    @Test
    fun isVisible_matchesCanFaceAuthRun() =
        kosmos.runTest {
            repository.canRunFaceAuth.value = false
            runCurrent()
            assertThat(underTest.isVisible).isFalse()

            repository.canRunFaceAuth.value = true
            runCurrent()
            assertThat(underTest.isVisible).isTrue()
        }

    @Test
    fun visualState_matchesIsAuthRunning() =
        kosmos.runTest {
            repository.cancel()
            runCurrent()
            assertThat(underTest.visualState).isEqualTo(VisualState.FACE_AUTH_IDLE)

            repository.requestAuthenticate(
                uiEvent = FaceAuthUiEvent.FACE_AUTH_TRIGGERED_SWIPE_UP_ON_BOUNCER,
                fallbackToDetection = false,
            )
            runCurrent()
            assertThat(underTest.visualState).isEqualTo(VisualState.FACE_AUTH_RUNNING)
        }

    @Test
    fun onClicked_triggersFaceAuthRetry() =
        kosmos.runTest {
            underTest.onClicked()
            runCurrent()

            assertThat(repository.runningAuthRequest.value?.first)
                .isEqualTo(FaceAuthUiEvent.FACE_AUTH_TRIGGERED_RETRY_BUTTON_CLICKED)
        }
}
