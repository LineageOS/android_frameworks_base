/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyguard.domain.interactor

import android.os.PowerManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_GLANCEABLE_HUB_V2
import com.android.systemui.Flags.FLAG_WAKEFULNESS_FOR_ANIMATIONS
import com.android.systemui.SysuiTestCase
import com.android.systemui.bouncer.data.repository.FakeKeyguardBouncerRepository
import com.android.systemui.bouncer.data.repository.fakeKeyguardBouncerRepository
import com.android.systemui.communal.data.repository.fakeCommunalSceneRepository
import com.android.systemui.communal.domain.interactor.communalSceneInteractor
import com.android.systemui.communal.domain.interactor.setCommunalV2Available
import com.android.systemui.communal.shared.model.CommunalScenes
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.integration.SystemUiIntegrationTest
import com.android.systemui.keyguard.data.repository.FakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepositorySpy
import com.android.systemui.keyguard.data.repository.keyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.BiometricUnlockMode
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.KeyguardState.GONE
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.keyguard.util.KeyguardTransitionRepositorySpySubject.Companion.assertThat
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmos
import com.google.common.truth.Truth
import junit.framework.Assert.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.reset
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@SystemUiIntegrationTest
@RunWith(ParameterizedAndroidJunit4::class)
class FromAodTransitionInteractorTest(flags: FlagsParameterization) : SysuiTestCase() {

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

    private val kosmos =
        testKosmos().apply {
            this.keyguardTransitionRepository = fakeKeyguardTransitionRepositorySpy
        }

    private val testScope = kosmos.testScope
    private lateinit var underTest: FromAodTransitionInteractor

    private lateinit var powerInteractor: PowerInteractor
    private lateinit var transitionRepository: FakeKeyguardTransitionRepository
    private lateinit var bouncerRepository: FakeKeyguardBouncerRepository

    @Before
    fun setup() {
        powerInteractor = kosmos.powerInteractor
        transitionRepository = kosmos.fakeKeyguardTransitionRepositorySpy
        bouncerRepository = kosmos.fakeKeyguardBouncerRepository
        underTest = kosmos.fromAodTransitionInteractor

        underTest.start()

        // Transition to AOD and set the power interactor asleep.
        powerInteractor.setAsleepForTest()
        runBlocking {
            kosmos.fakeKeyguardRepository.setKeyguardShowing(false)
            transitionRepository.sendTransitionSteps(
                from = KeyguardState.LOCKSCREEN,
                to = KeyguardState.AOD,
                testScope,
            )
            kosmos.fakeKeyguardRepository.setBiometricUnlockState(BiometricUnlockMode.NONE)
            reset(transitionRepository)
        }
    }

    @Test
    @EnableSceneContainer
    fun testTransitionToLockscreen_onWakeup() =
        testScope.runTest {
            powerInteractor.setAwakeForTest()
            advanceTimeBy(100) // account for debouncing

            // Under default conditions, we should transition to LOCKSCREEN when waking up.
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.LOCKSCREEN)
        }

    @Test
    @DisableSceneContainer
    fun testWakeAndUnlock_transitionsToGone_evenIfBouncerShows() =
        testScope.runTest {
            kosmos.fakeKeyguardRepository.setBiometricUnlockState(
                BiometricUnlockMode.WAKE_AND_DISMISS
            )
            runCurrent()
            bouncerRepository.setPrimaryShow(true)
            runCurrent()
            powerInteractor.setAwakeForTest()
            runCurrent()

            // Waking up from wake and unlock should not start any transitions, we'll wait for the
            // dismiss call.
            assertThat(transitionRepository).noTransitionsStarted()

            underTest.dismissAod()
            advanceTimeBy(100) // account for debouncing

            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.GONE)
        }

    @Test
    @DisableSceneContainer
    fun testTransitionToOccluded_onWake() =
        testScope.runTest {
            kosmos.fakeKeyguardRepository.setKeyguardOccluded(true)
            kosmos.keyguardOcclusionInteractor.setOccludedFromWm(true)
            powerInteractor.setAwakeForTest()
            advanceTimeBy(100) // account for debouncing

            // Waking up from AOD while occluded should transition to OCCLUDED.
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.OCCLUDED)
        }

    @Test
    @DisableSceneContainer
    fun testTransitionToGone_onWakeUpFromAod_dismissibleKeyguard_securityNone() =
        testScope.runTest {
            kosmos.fakeKeyguardRepository.setKeyguardShowing(false)
            kosmos.fakeKeyguardRepository.setKeyguardDismissible(true)
            kosmos.keyguardDismissTransitionInteractor.startDismissKeyguardTransition()
            powerInteractor.setAwakeForTest()
            advanceTimeBy(100) // account for debouncing

            // We should head back to GONE since we started there.
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.GONE)
        }

    @Test
    @DisableSceneContainer
    fun testTransitionToGone_onWakeUp_ifPowerButtonGestureDetectedInAod_fromGone() =
        testScope.runTest {
            val isGone by
                collectLastValue(
                    kosmos.keyguardTransitionInteractor.isFinishedIn(Scenes.Gone, GONE)
                )
            powerInteractor.setAwakeForTest()
            transitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.GONE,
                testScope,
            )
            runCurrent()

            // Make sure we're GONE.
            assertEquals(true, isGone)

            // Start going to AOD on first button push
            powerInteractor.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_MIN)
            transitionRepository.sendTransitionSteps(
                listOf(
                    TransitionStep(
                        from = KeyguardState.GONE,
                        to = KeyguardState.AOD,
                        transitionState = TransitionState.STARTED,
                        value = 0f,
                    ),
                    TransitionStep(
                        from = KeyguardState.GONE,
                        to = KeyguardState.AOD,
                        transitionState = TransitionState.RUNNING,
                        value = 0.1f,
                    ),
                ),
                testScope = testScope,
            )

            // Detect a power gesture and then wake up.
            kosmos.fakeKeyguardRepository.setKeyguardDismissible(true)
            reset(transitionRepository)
            powerInteractor.onCameraLaunchGestureDetected()
            powerInteractor.setAwakeForTest()
            advanceTimeBy(100) // account for debouncing

            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.GONE)
        }

    @Test
    fun testTransitionToLockscreen_onWakeUpFromAod_dismissibleKeyguard_securitySwipe() =
        testScope.runTest {
            kosmos.fakeKeyguardRepository.setKeyguardShowing(true)
            kosmos.fakeKeyguardRepository.setKeyguardDismissible(true)
            powerInteractor.setAwakeForTest()
            advanceTimeBy(100) // account for debouncing

            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.LOCKSCREEN)
        }

    @Test
    @EnableFlags(FLAG_GLANCEABLE_HUB_V2)
    @DisableSceneContainer
    fun testTransitionToGlanceableHub_onWakeUpFromAod() =
        kosmos.runTest {
            setCommunalV2Available(true)

            val currentScene by collectLastValue(communalSceneInteractor.currentScene)
            fakeCommunalSceneRepository.changeScene(CommunalScenes.Blank)

            // Communal is not showing
            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Blank)

            powerInteractor.setAwakeForTest()
            testScope.advanceTimeBy(100) // account for debouncing

            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Communal)
            assertThat(transitionRepository).noTransitionsStarted()
        }

    @Test
    @EnableFlags(FLAG_GLANCEABLE_HUB_V2)
    @DisableSceneContainer
    fun testDoNotTransitionToGlanceableHub_onWakeUpFromAodDueToMotion() =
        kosmos.runTest {
            setCommunalV2Available(true)

            val currentScene by collectLastValue(communalSceneInteractor.currentScene)
            fakeCommunalSceneRepository.changeScene(CommunalScenes.Blank)

            // Communal is not showing
            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Blank)

            powerInteractor.setAwakeForTest(reason = PowerManager.WAKE_REASON_LIFT)
            testScope.advanceTimeBy(100) // account for debouncing

            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Blank)
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.LOCKSCREEN)
        }

    @Test
    @EnableFlags(FLAG_GLANCEABLE_HUB_V2)
    @DisableSceneContainer
    fun testTransitionToOccluded_onWakeUpFromAod_whenGlanceableHubEnabled() =
        kosmos.runTest {
            setCommunalV2Available(true)
            fakeKeyguardRepository.setKeyguardOccluded(true)

            val currentScene by collectLastValue(communalSceneInteractor.currentScene)
            fakeCommunalSceneRepository.changeScene(CommunalScenes.Blank)

            // Communal is not showing
            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Blank)

            powerInteractor.setAwakeForTest()
            advanceTimeBy(100.milliseconds) // account for debouncing

            Truth.assertThat(currentScene).isEqualTo(CommunalScenes.Blank)
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.OCCLUDED)
        }

    /** Regression test for b/348583197. */
    @Test
    @DisableSceneContainer
    fun testTransitionToAod_ifOccludedDuringTransitingToAod_fromGone() =
        testScope.runTest {
            val isGone by
                collectLastValue(
                    kosmos.keyguardTransitionInteractor.isFinishedIn(Scenes.Gone, GONE)
                )
            powerInteractor.setAwakeForTest()
            transitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.GONE,
                testScope,
            )
            runCurrent()

            // Make sure we're GONE.
            Truth.assertThat(isGone).isTrue()

            // Get part way to AOD.
            powerInteractor.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_MIN)
            runCurrent()

            transitionRepository.sendTransitionSteps(
                from = KeyguardState.GONE,
                to = KeyguardState.AOD,
                testScope = testScope,
                throughTransitionState = TransitionState.RUNNING,
            )

            // Set occluded.
            reset(transitionRepository)
            kosmos.fakeKeyguardRepository.setKeyguardOccluded(true)
            advanceTimeBy(100) // account for debouncing

            // Make sure stay at AoD.
            assertThat(transitionRepository).noTransitionsStarted()
        }

    /** Regression test for b/348583197. */
    @Test
    @DisableSceneContainer
    fun testTransitionToAod_ifOccludedAfterTransitingToAod_fromGone() =
        testScope.runTest {
            val isGone by
                collectLastValue(
                    kosmos.keyguardTransitionInteractor.isFinishedIn(Scenes.Gone, GONE)
                )
            powerInteractor.setAwakeForTest()
            transitionRepository.sendTransitionSteps(
                from = KeyguardState.AOD,
                to = KeyguardState.GONE,
                testScope,
            )
            runCurrent()

            // Make sure we're GONE.
            Truth.assertThat(isGone).isTrue()

            // Get all the way to AOD.
            powerInteractor.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_MIN)
            transitionRepository.sendTransitionSteps(
                from = KeyguardState.GONE,
                to = KeyguardState.AOD,
                testScope = testScope,
            )

            // Set occluded.
            reset(transitionRepository)
            kosmos.fakeKeyguardRepository.setKeyguardOccluded(true)
            advanceTimeBy(100) // account for debouncing

            // Make sure stay at AoD.
            assertThat(transitionRepository).noTransitionsStarted()
        }

    @Test
    @EnableFlags(FLAG_WAKEFULNESS_FOR_ANIMATIONS)
    @DisableSceneContainer
    fun testTransition_flagOn_onlyTriggersOnAwake_notOnStartingToWake() =
        testScope.runTest {
            // We start in AOD and asleep (from setup())

            // Start waking up
            powerInteractor.onStartedWakingUp(
                PowerManager.WAKE_REASON_POWER_BUTTON,
                /* powerButtonLaunchGestureTriggeredOnWakeUp = */ false,
            )
            runCurrent()

            // Ensure transition isn't playing yet
            assertThat(transitionRepository).noTransitionsStarted()

            // Finish waking up
            powerInteractor.onFinishedWakingUp()
            runCurrent()

            // Ensure transition plays
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.LOCKSCREEN)
        }

    @Test
    @DisableFlags(FLAG_WAKEFULNESS_FOR_ANIMATIONS) // Test legacy path
    @DisableSceneContainer
    fun testTransition_flagOff_triggersOnStartingToWake() =
        testScope.runTest {
            // We start in AOD and asleep (from setup())

            // Start waking up
            powerInteractor.onStartedWakingUp(
                PowerManager.WAKE_REASON_POWER_BUTTON,
                /* powerButtonLaunchGestureTriggeredOnWakeUp = */ false,
            )
            runCurrent()

            advanceTimeBy(100) // account for debouncing

            // Ensure transition plays
            assertThat(transitionRepository)
                .startedTransition(from = KeyguardState.AOD, to = KeyguardState.LOCKSCREEN)
        }
}
