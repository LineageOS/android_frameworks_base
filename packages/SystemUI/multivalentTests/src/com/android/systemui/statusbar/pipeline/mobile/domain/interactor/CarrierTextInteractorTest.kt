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

package com.android.systemui.statusbar.pipeline.mobile.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.statusbar.pipeline.satellite.data.repository.deviceBasedSatelliteRepository
import com.android.systemui.statusbar.pipeline.satellite.shared.model.SatelliteConnectionState
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class CarrierTextInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest by Kosmos.Fixture { carrierTextInteractor }

    @Test
    fun isInSatelliteMode_satelliteModeActive_returnsTrue() = kosmos.runTest {
        deviceBasedSatelliteRepository.isSatelliteProvisioned.value = true
        deviceBasedSatelliteRepository.isSatelliteAllowedForCurrentLocation.value = true
        deviceBasedSatelliteRepository.connectionState.value = SatelliteConnectionState.Connected

        assertThat(underTest.isInSatelliteMode.value).isTrue()
    }

    @Test
    fun isInSatelliteMode_satelliteModeOff_returnsFalse() = kosmos.runTest {
        deviceBasedSatelliteRepository.connectionState.value = SatelliteConnectionState.Off

        assertThat(underTest.isInSatelliteMode.value).isFalse()
    }
}
