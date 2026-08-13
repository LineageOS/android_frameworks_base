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

package com.android.systemui.statusbar.chips.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.mediarouter.data.repository.fakeMediaRouterRepository
import com.android.systemui.screenrecord.data.model.ScreenRecordModel
import com.android.systemui.screenrecord.data.repository.screenRecordRepository
import com.android.systemui.statusbar.policy.CastDevice
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class PrivacySensitiveChipInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val testScope = kosmos.testScope
    private val screenRecordRepo = kosmos.screenRecordRepository
    private val mediaRouterRepo = kosmos.fakeMediaRouterRepository
    private val mediaProjectionRepo = kosmos.fakeMediaProjectionRepository

    private val underTest = kosmos.privacySensitiveChipInteractorImpl

    @Test
    fun hasPrivacySensitiveChip_allInactive_returnsFalse() = testScope.runTest {
        val latest by collectLastValue(underTest.hasPrivacySensitiveChip)

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.DoingNothing
        mediaRouterRepo.castDevices.value = emptyList()
        mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

        assertThat(latest).isFalse()
    }

    @Test
    fun hasPrivacySensitiveChip_screenRecordActive_returnsTrue() = testScope.runTest {
        val latest by collectLastValue(underTest.hasPrivacySensitiveChip)

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.Recording
        mediaRouterRepo.castDevices.value = emptyList()
        mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

        assertThat(latest).isTrue()

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.Starting(500)
        assertThat(latest).isTrue()

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.DoingNothing
        assertThat(latest).isFalse()
    }

    @Test
    fun hasPrivacySensitiveChip_mediaRouterActive_returnsTrue() = testScope.runTest {
        val latest by collectLastValue(underTest.hasPrivacySensitiveChip)

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.DoingNothing
        mediaRouterRepo.castDevices.value =
            listOf(
                CastDevice(
                    state = CastDevice.CastState.Connected,
                    id = "id",
                    name = "name",
                    description = "desc",
                    origin = CastDevice.CastOrigin.MediaRouter,
                )
            )
        mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting

        assertThat(latest).isTrue()

        mediaRouterRepo.castDevices.value = emptyList()
        assertThat(latest).isFalse()
    }

    @Test
    fun hasPrivacySensitiveChip_mediaProjectionActive_returnsTrue() = testScope.runTest {
        val latest by collectLastValue(underTest.hasPrivacySensitiveChip)

        screenRecordRepo.screenRecordState.value = ScreenRecordModel.DoingNothing
        mediaRouterRepo.castDevices.value = emptyList()
        mediaProjectionRepo.mediaProjectionState.value =
            MediaProjectionState.Projecting.EntireScreen("host.package")

        assertThat(latest).isTrue()

        mediaProjectionRepo.mediaProjectionState.value = MediaProjectionState.NotProjecting
        assertThat(latest).isFalse()
    }
}
