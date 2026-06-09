/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the \"License\");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an \"AS IS\" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.brightness.dialog.ui.viewmodel

import android.content.testableContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.model.NightDisplayState
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.accessibility.data.repository.nightDisplayRepository
import com.android.systemui.brightness.dialog.domain.interactor.brightnessDialogVisibilityInteractor
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.policy.data.repository.fakeUserSetupRepository
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class BrightnessDialogViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.brightnessDialogViewModel

    @Before
    fun setUp() {
        kosmos.fakeAccessibilityRepository.setRecommendedTimeout(3.seconds)
        kosmos.shadeTestUtil.setQsExpansion(0f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onUserInteraction_isPressed_resetsTimeout() =
        kosmos.runTest {
            underTest.activateIn(testScope)
            val interactor = kosmos.brightnessDialogVisibilityInteractor
            interactor.show(triggeredByBrightnessKey = true, triggerWindowToken = null)

            testScope.testScheduler.advanceTimeBy(2000)
            underTest.onUserInteraction(isPressed = true)

            testScope.testScheduler.advanceTimeBy(2000)
            assertThat(interactor.state)
                .isInstanceOf(BrightnessDialogVisibilityModel.Visible::class.java)

            underTest.onUserInteraction(isPressed = false)
            testScope.testScheduler.advanceTimeBy(3001)
            assertThat(interactor.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun isNightLightActivated_tracksRepositoryState() =
        kosmos.runTest {
            val repository = kosmos.nightDisplayRepository
            val nightDisplayStateFlow = MutableStateFlow(NightDisplayState(isActivated = true))

            whenever(repository.nightDisplayState(any())).thenReturn(nightDisplayStateFlow)
            underTest.activateIn(testScope)
            runCurrent()
            assertThat(underTest.isNightLightActivated).isTrue()

            nightDisplayStateFlow.value = NightDisplayState(isActivated = false)
            runCurrent()
            assertThat(underTest.isNightLightActivated).isFalse()
        }

    @Test
    fun toggleNightLight_invokesRepositoryToggle() =
        kosmos.runTest {
            val repository = kosmos.nightDisplayRepository

            // Set active state to true initially
            whenever(repository.nightDisplayState(any()))
                .thenReturn(flowOf(NightDisplayState(isActivated = true)))
            underTest.activateIn(testScope)
            runCurrent()

            underTest.toggleNightLight()
            runCurrent()

            // Verify toggled with negative value
            verify(repository).setNightDisplayActivated(eq(false), any())
        }

    @Test
    fun isNightLightButtonVisible_configAndCapabilityMatching() =
        kosmos.runTest {
            // Set flag configurations
            kosmos.testableContext.orCreateTestableResources.addOverride(
                com.android.systemui.res.R.bool.config_qsShowNightLightButtonNextToBrightnessSlider,
                true,
            )
            kosmos.testableContext.orCreateTestableResources.addOverride(
                com.android.internal.R.bool.config_nightDisplayAvailable,
                true,
            )

            underTest.activateIn(testScope)
            runCurrent()
            assertThat(underTest.isNightLightButtonVisible).isTrue()
        }

    @Test
    fun isNightLightButtonVisible_falseWhenNotUserSetUp() =
        kosmos.runTest {
            // Set flag configurations
            kosmos.testableContext.orCreateTestableResources.addOverride(
                com.android.systemui.res.R.bool.config_qsShowNightLightButtonNextToBrightnessSlider,
                true,
            )
            kosmos.testableContext.orCreateTestableResources.addOverride(
                com.android.internal.R.bool.config_nightDisplayAvailable,
                true,
            )
            kosmos.fakeUserSetupRepository.setUserSetUp(false)

            underTest.activateIn(testScope)
            runCurrent()
            assertThat(underTest.isNightLightButtonVisible).isFalse()
        }
}
