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

package com.android.systemui.statusbar.pipeline.shared.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.pipeline.shared.data.repository.connectivityRepository
import com.android.systemui.statusbar.pipeline.shared.data.repository.fake
import com.android.systemui.statusbar.pipeline.shared.domain.model.ConnectivityCapabilitiesModel
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ConnectivityInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.connectivityInteractor

    @Test
    fun connectedNetworkCapabilities_bothNull_returnsNull() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.connectedNetworkCapabilities)

            connectivityRepository.fake.defaultNetworkCapabilities.value = null
            connectivityRepository.fake.constrainedNetworkCapabilities.value = null

            assertThat(latest).isNull()
        }

    @Test
    fun connectedNetworkCapabilities_defaultNonNull_returnsDefault() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.connectedNetworkCapabilities)

            val defaultCaps =
                ConnectivityCapabilitiesModel(
                    hasSatelliteTransport = false,
                    isRestricted = false,
                    isConstrained = false,
                )
            connectivityRepository.fake.defaultNetworkCapabilities.value = defaultCaps
            connectivityRepository.fake.constrainedNetworkCapabilities.value = null

            assertThat(latest).isEqualTo(defaultCaps)
        }

    @Test
    fun connectedNetworkCapabilities_defaultNullConstrainedNonNull_returnsConstrained() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.connectedNetworkCapabilities)

            val constrainedCaps =
                ConnectivityCapabilitiesModel(
                    hasSatelliteTransport = true,
                    isRestricted = true,
                    isConstrained = true,
                )
            connectivityRepository.fake.defaultNetworkCapabilities.value = null
            connectivityRepository.fake.constrainedNetworkCapabilities.value = constrainedCaps

            assertThat(latest).isEqualTo(constrainedCaps)
        }

    @Test
    fun connectedNetworkCapabilities_bothNonNull_returnsDefault() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.connectedNetworkCapabilities)

            val defaultCaps =
                ConnectivityCapabilitiesModel(
                    hasSatelliteTransport = false,
                    isRestricted = false,
                    isConstrained = false,
                )
            val constrainedCaps =
                ConnectivityCapabilitiesModel(
                    hasSatelliteTransport = true,
                    isRestricted = true,
                    isConstrained = true,
                )
            connectivityRepository.fake.defaultNetworkCapabilities.value = defaultCaps
            connectivityRepository.fake.constrainedNetworkCapabilities.value = constrainedCaps

            assertThat(latest).isEqualTo(defaultCaps)
        }
}
