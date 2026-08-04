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

package com.android.systemui.keyguard.ui.viewmodel

import android.platform.test.flag.junit.FlagsParameterization
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.fingerprintPropertyRepository
import com.android.systemui.auth.biometrics.fingerprint.udfps.interactor.deviceEntryUdfpsInteractor
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class LockscreenRootViewModelTest(flags: FlagsParameterization) : SysuiTestCase() {

    private val kosmos: Kosmos = testKosmos()
    private val activationJob = Job()
    private val Kosmos.underTest by Kosmos.Fixture { lockscreenRootViewModelFactory.create() }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf().andSceneContainer()
        }
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setup() {
        with(kosmos) {
            enableSingleShade()
            underTest.activateIn(testScope, activationJob)
        }
    }

    @Test
    fun isUdfpsSupported_withoutUdfps_false() =
        kosmos.runTest {
            val isUdfpsSupported by collectLastValue(deviceEntryUdfpsInteractor.isUdfpsSupported)

            fingerprintPropertyRepository.supportsRearFps()
            assertThat(isUdfpsSupported).isFalse()
            assertThat(underTest.isUdfpsSupported).isFalse()
        }

    @Test
    fun isOnAod_finishedInAod_true() =
        kosmos.runTest {
            kosmos.sceneInteractor.changeScene(Scenes.Lockscreen, "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.LOCKSCREEN,
                to = KeyguardState.AOD,
                kosmos.testScope,
            )
            runCurrent()

            assertThat(underTest.isOnAod).isTrue()
        }

    @Test
    fun isOnAod_transitioningToAod_true() =
        kosmos.runTest {
            kosmos.sceneInteractor.changeScene(Scenes.Lockscreen, "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionStepsThroughRunning(
                from = KeyguardState.LOCKSCREEN,
                to = KeyguardState.AOD,
                throughValue = 0.5f,
                testScope = kosmos.testScope,
            )
            runCurrent()
            assertThat(underTest.isOnAod).isTrue()
        }

    @Test
    fun isOnAod_transitioningAwayFromAod_true() =
        kosmos.runTest {
            kosmos.sceneInteractor.changeScene(Scenes.Lockscreen, "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionStepsThroughRunning(
                from = KeyguardState.AOD,
                to = KeyguardState.LOCKSCREEN,
                throughValue = 0.5f,
                testScope = kosmos.testScope,
            )
            runCurrent()

            assertThat(underTest.isOnAod).isTrue()
        }

    @Test
    fun isOnAod_whileDozing_false() =
        kosmos.runTest {
            kosmos.sceneInteractor.changeScene(Scenes.Lockscreen, "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                to = KeyguardState.LOCKSCREEN,
                from = KeyguardState.DOZING,
                testScope = kosmos.testScope,
            )
            runCurrent()
            assertThat(underTest.isOnAod).isFalse()
        }

    @Test
    fun isOnAod_whileOnLockscreen_false() =
        kosmos.runTest {
            kosmos.sceneInteractor.changeScene(Scenes.Lockscreen, "test")
            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.LOCKSCREEN,
                testScope = kosmos.testScope,
            )
            runCurrent()
            assertThat(underTest.isOnAod).isFalse()
        }

    @Test
    fun isUdfpsSupported_withUdfps_true() =
        kosmos.runTest {
            val isUdfpsSupported by collectLastValue(deviceEntryUdfpsInteractor.isUdfpsSupported)

            fingerprintPropertyRepository.supportsUdfps()
            assertThat(isUdfpsSupported).isTrue()
            assertThat(underTest.isUdfpsSupported).isTrue()
        }
}
