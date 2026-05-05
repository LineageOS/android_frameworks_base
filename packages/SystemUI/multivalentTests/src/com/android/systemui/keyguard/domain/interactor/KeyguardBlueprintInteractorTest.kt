/*
 * Copyright (C) 2023 The Android Open Source Project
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
 *
 */

package com.android.systemui.keyguard.domain.interactor

import android.platform.test.annotations.DisableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.fakeFingerprintPropertyRepository
import com.android.systemui.biometrics.shared.model.FingerprintSensorType
import com.android.systemui.biometrics.shared.model.SensorStrength
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.keyguardBlueprintRepository
import com.android.systemui.keyguard.ui.view.layout.blueprints.DefaultKeyguardBlueprint
import com.android.systemui.keyguard.ui.view.layout.blueprints.SplitShadeKeyguardBlueprint
import com.android.systemui.kosmos.advanceUntilIdle
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.any
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class KeyguardBlueprintInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest by lazy { kosmos.keyguardBlueprintInteractor }

    @Before
    fun setup() {
        kosmos.fakeFingerprintPropertyRepository.setProperties(
            sensorId = 1,
            strength = SensorStrength.STRONG,
            sensorType = FingerprintSensorType.POWER_BUTTON,
            sensorLocations = mapOf(),
        )
    }

    @Test
    fun testAppliesDefaultBlueprint() {
        kosmos.runTest {
            val blueprintId by collectLastValue(underTest.blueprintId)
            enableSingleShade()

            runCurrent()
            advanceUntilIdle()
            assertThat(blueprintId).isEqualTo(DefaultKeyguardBlueprint.Companion.DEFAULT)
        }
    }

    @Test
    @DisableSceneContainer
    fun testAppliesSplitShadeBlueprint() {
        kosmos.runTest {
            val blueprintId by collectLastValue(underTest.blueprintId)
            enableSplitShade()

            runCurrent()
            advanceUntilIdle()
            assertThat(blueprintId).isEqualTo(SplitShadeKeyguardBlueprint.Companion.ID)
        }
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_DUAL_SHADE)
    fun testDoesNotApplySplitShadeBlueprint() {
        kosmos.runTest {
            val blueprintId by collectLastValue(underTest.blueprintId)
            enableSplitShade()

            runCurrent()
            advanceUntilIdle()
            assertThat(blueprintId).isEqualTo(DefaultKeyguardBlueprint.DEFAULT)
        }
    }

    @Test
    @DisableSceneContainer
    fun fingerprintPropertyInitialized_updatesBlueprint() {
        kosmos.runTest {
            underTest.start()
            reset(keyguardBlueprintRepository)

            fakeFingerprintPropertyRepository.supportsUdfps() // initialize properties

            runCurrent()
            advanceUntilIdle()
            verify(keyguardBlueprintRepository, times(2)).refreshBlueprint(any())
        }
    }

    @Test
    fun testRefreshFromConfigChange() {
        kosmos.runTest {
            underTest.start()
            runCurrent()
            reset(keyguardBlueprintRepository)

            fakeConfigurationRepository.onConfigurationChange()
            runCurrent()

            verify(keyguardBlueprintRepository).refreshBlueprint(any())
        }
    }
}
