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

package com.android.systemui.statusbar.policy

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.fuelgauge.Estimate
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.power.EnhancedEstimates
import com.android.systemui.testKosmos
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BatteryEstimateProviderTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val testDispatcher = kosmos.testDispatcher

    @Mock private lateinit var enhancedEstimates: EnhancedEstimates

    private lateinit var underTest: BatteryEstimateProvider

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        underTest = BatteryEstimateProvider(context, enhancedEstimates, testDispatcher)
    }

    @Test
    fun testGetEstimate_callsEnhancedEstimates() =
        testScope.runTest {
            val estimate = Estimate(100, true, 1000)
            `when`(enhancedEstimates.estimate).thenReturn(estimate)

            var result: Estimate? = null
            underTest.getEstimate { res -> result = res }

            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(estimate, result)
            verify(enhancedEstimates).estimate
        }
}
