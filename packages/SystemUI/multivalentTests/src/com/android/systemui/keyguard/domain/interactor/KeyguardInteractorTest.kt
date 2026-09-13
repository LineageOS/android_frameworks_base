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

import android.app.StatusBarManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.bouncer.data.repository.keyguardBouncerRepository
import com.android.systemui.bouncer.domain.interactor.bouncerIsNotShowing
import com.android.systemui.bouncer.domain.interactor.bouncerIsShowing
import com.android.systemui.common.ui.data.repository.fakeConfigurationRepository
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.coroutines.collectValues
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.keyguard.shared.model.CameraLaunchType
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.shared.model.DozeTransitionModel
import com.android.systemui.keyguard.shared.model.DreamStartReason
import com.android.systemui.keyguard.shared.model.DreamingModel
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.KeyguardState.AOD
import com.android.systemui.keyguard.shared.model.KeyguardState.DOZING
import com.android.systemui.keyguard.shared.model.KeyguardState.GONE
import com.android.systemui.keyguard.shared.model.KeyguardState.LOCKSCREEN
import com.android.systemui.keyguard.shared.model.KeyguardState.OCCLUDED
import com.android.systemui.keyguard.shared.model.StatusBarState
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionState.FINISHED
import com.android.systemui.keyguard.shared.model.TransitionState.RUNNING
import com.android.systemui.keyguard.shared.model.TransitionState.STARTED
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.testScope
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.data.repository.shadeRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class KeyguardInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val repository by lazy { kosmos.fakeKeyguardRepository }
    private val sceneInteractor by lazy { kosmos.sceneInteractor }
    private val configRepository by lazy { kosmos.fakeConfigurationRepository }
    private val bouncerRepository by lazy { kosmos.keyguardBouncerRepository }
    private val shadeRepository by lazy { kosmos.shadeRepository }
    private val keyguardRepository by lazy { kosmos.keyguardRepository }
    private val keyguardTransitionRepository by lazy { kosmos.fakeKeyguardTransitionRepository }

    private val transitionState: MutableStateFlow<ObservableTransitionState> =
        MutableStateFlow(ObservableTransitionState.Idle(Scenes.Gone))

    private val underTest by lazy { kosmos.keyguardInteractor }

    @Before
    fun setUp() {
        sceneInteractor.setTransitionState(transitionState)
    }

    @Test
    fun onCameraLaunchDetected() = testScope.runTest {
        val flow = underTest.onCameraLaunchDetected
        val cameraLaunchSource = collectLastValue(flow)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(cameraLaunchSource()!!.type).isEqualTo(CameraLaunchType.POWER_DOUBLE_TAP)

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_WIGGLE,
            isSecureCamera = true,
        )
        assertThat(cameraLaunchSource()!!.type).isEqualTo(CameraLaunchType.WIGGLE)

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_LIFT_TRIGGER,
            isSecureCamera = true,
        )
        assertThat(cameraLaunchSource()!!.type).isEqualTo(CameraLaunchType.LIFT_TRIGGER)

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_QUICK_AFFORDANCE,
            isSecureCamera = true,
        )
        assertThat(cameraLaunchSource()!!.type).isEqualTo(CameraLaunchType.QUICK_AFFORDANCE)
    }

    @Test
    @DisableSceneContainer
    fun testKeyguardGuardVisibilityStopsSecureCamera() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )

        assertThat(secureCameraActive()).isTrue()

        // Keyguard is showing but occluded
        repository.setKeyguardShowing(true)
        repository.setKeyguardOccluded(true)
        assertThat(secureCameraActive()).isTrue()

        // Keyguard is showing and not occluded
        repository.setKeyguardOccluded(false)
        assertThat(secureCameraActive()).isFalse()
    }

    @Test
    @DisableSceneContainer
    fun testBouncerShowingResetsSecureCameraState() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()

        // Keyguard is showing and not occluded
        repository.setKeyguardShowing(true)
        repository.setKeyguardOccluded(true)
        assertThat(secureCameraActive()).isTrue()

        bouncerRepository.setPrimaryShow(true)
        kosmos.bouncerIsShowing()
        assertThat(secureCameraActive()).isFalse()
    }

    @Test
    @DisableSceneContainer
    fun testGoneStateResetsCameraActive() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()

        keyguardTransitionRepository.sendTransitionSteps(from = OCCLUDED, to = GONE, testScope)
        assertThat(secureCameraActive()).isFalse()
    }

    @Test
    @EnableSceneContainer
    fun testScenesGoneStateResetsCameraActive() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()

        transitionState.value =
            ObservableTransitionState.Transition(
                fromScene = Scenes.Lockscreen,
                toScene = Scenes.Gone,
                currentScene = flowOf(Scenes.Gone),
                progress = flowOf(1f),
                isInitiatedByUserInput = false,
                isUserInputOngoing = flowOf(false),
            )
        runCurrent()

        assertThat(secureCameraActive()).isFalse()
    }

    /** Regression test for b/373700726. */
    @Test
    @DisableSceneContainer
    fun testSecureCameraStillFalseAfterDeviceUnlocked() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        // Launch camera
        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()

        // Go back to keyguard
        repository.setKeyguardShowing(true)
        repository.setKeyguardOccluded(false)
        assertThat(secureCameraActive()).isFalse()

        // WHEN device is unlocked (and therefore keyguard is no longer showing)
        repository.setKeyguardShowing(false)

        // THEN we still show secure camera as *not* active
        assertThat(secureCameraActive()).isFalse()
    }

    /** Regression test for b/373700726. */
    @Test
    @DisableSceneContainer
    fun testSecureCameraStillFalseAfterBouncerDismissed() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        // Launch camera
        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()

        // Show bouncer
        bouncerRepository.setPrimaryShow(true)
        kosmos.bouncerIsShowing()
        assertThat(secureCameraActive()).isFalse()

        // WHEN device is unlocked (and therefore the bouncer is no longer showing)
        bouncerRepository.setPrimaryShow(false)
        kosmos.bouncerIsNotShowing()

        // THEN we still show secure camera as *not* active
        assertThat(secureCameraActive()).isFalse()
    }

    @Test
    fun secureCameraRemainFalseOnInsecureCameraLaunch() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = false,
        )
        assertThat(secureCameraActive()).isFalse()

        underTest.onCameraLaunchDetected(
            StatusBarManager.CAMERA_LAUNCH_SOURCE_POWER_DOUBLE_TAP,
            isSecureCamera = true,
        )
        assertThat(secureCameraActive()).isTrue()
    }

    @Test
    @DisableSceneContainer
    fun keyguardVisibilityIsDefinedAsKeyguardShowingButNotOccluded() = runTest {
        val isVisible = collectLastValue(underTest.isKeyguardVisible)
        repository.setKeyguardShowing(true)
        repository.setKeyguardOccluded(false)

        assertThat(isVisible()).isTrue()

        repository.setKeyguardOccluded(true)
        assertThat(isVisible()).isFalse()

        repository.setKeyguardShowing(false)
        repository.setKeyguardOccluded(true)
        assertThat(isVisible()).isFalse()
    }

    @Test
    fun secureCameraIsNotActiveWhenNoCameraLaunchEventHasBeenFiredYet() = testScope.runTest {
        val secureCameraActive = collectLastValue(underTest.isSecureCameraActive)
        runCurrent()

        assertThat(secureCameraActive()).isFalse()
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha() = testScope.runTest {
        val dismissAlpha by collectLastValue(underTest.dismissAlpha)
        assertThat(dismissAlpha).isEqualTo(1f)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        repository.setStatusBarState(StatusBarState.KEYGUARD)
        // User begins to swipe up
        shadeRepository.setLegacyShadeExpansion(0.99f)

        // When not dismissable, the last alpha value should still be present
        repository.setKeyguardDismissible(false)
        assertThat(dismissAlpha).isEqualTo(1f)

        repository.setKeyguardDismissible(true)
        shadeRepository.setLegacyShadeExpansion(0.98f)
        assertThat(dismissAlpha).isGreaterThan(0.5f)
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha_whenShadeResetsEmitsOne() = testScope.runTest {
        val dismissAlpha by collectValues(underTest.dismissAlpha)
        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        // User begins to swipe up
        repository.setStatusBarState(StatusBarState.KEYGUARD)
        repository.setKeyguardDismissible(true)
        shadeRepository.setLegacyShadeExpansion(0.98f)

        assertThat(dismissAlpha[1]).isGreaterThan(0.5f)
        assertThat(dismissAlpha[1]).isLessThan(1f)
        assertThat(dismissAlpha.size).isEqualTo(2)

        // Now reset the shade
        shadeRepository.setLegacyShadeExpansion(1f)
        assertThat(dismissAlpha[2]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(3)
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha_doesNotEmitWhenNotDismissible() = testScope.runTest {
        val dismissAlpha by collectValues(underTest.dismissAlpha)
        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        // User begins to swipe up when not dimissible, which would show bouncer
        repository.setStatusBarState(StatusBarState.KEYGUARD)
        repository.setKeyguardDismissible(false)
        shadeRepository.setLegacyShadeExpansion(0.98f)

        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)

        // Shade reset should not affect dismiss alpha when not dismissible
        shadeRepository.setLegacyShadeExpansion(0f)
        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha_doesNotEmitWhenQsIsExpandedAndKeyguardDismissible() = testScope.runTest {
        val dismissAlpha by collectValues(underTest.dismissAlpha)
        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        // QS is fully expanded
        shadeRepository.setQsExpansion(1f)

        // User begins to swipe up when dimissible
        repository.setStatusBarState(StatusBarState.KEYGUARD)
        repository.setKeyguardDismissible(true)

        shadeRepository.setLegacyShadeExpansion(0.5f)
        runCurrent()

        shadeRepository.setLegacyShadeExpansion(0.98f)
        runCurrent()

        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha_onGlanceableHub_doesNotEmitWhenShadeResets() = testScope.runTest {
        val dismissAlpha by collectValues(underTest.dismissAlpha)
        assertThat(dismissAlpha[0]).isEqualTo(1f)
        assertThat(dismissAlpha.size).isEqualTo(1)

        keyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.AOD,
            to = KeyguardState.LOCKSCREEN,
            testScope,
        )

        // User begins to swipe up
        repository.setStatusBarState(StatusBarState.KEYGUARD)
        repository.setKeyguardDismissible(true)
        shadeRepository.setLegacyShadeExpansion(0.98f)

        assertThat(dismissAlpha[1]).isGreaterThan(0.5f)
        assertThat(dismissAlpha[1]).isLessThan(1f)
        assertThat(dismissAlpha.size).isEqualTo(2)

        keyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.LOCKSCREEN,
            to = KeyguardState.GLANCEABLE_HUB,
            testScope,
        )

        // Now reset the shade and verify we don't emit any new values
        shadeRepository.setLegacyShadeExpansion(1f)
        assertThat(dismissAlpha.size).isEqualTo(2)
    }

    @Test
    @DisableSceneContainer
    fun dismissAlpha_doesNotEmitWhileTransitioning() = testScope.runTest {
        val dismissAlpha by collectLastValue(underTest.dismissAlpha)
        assertThat(dismissAlpha).isEqualTo(1f)

        keyguardTransitionRepository.sendTransitionSteps(
            listOf(
                TransitionStep(
                    from = AOD,
                    to = KeyguardState.GONE,
                    value = 0f,
                    transitionState = STARTED,
                ),
                TransitionStep(
                    from = AOD,
                    to = KeyguardState.GONE,
                    value = 0.1f,
                    transitionState = TransitionState.RUNNING,
                ),
            ),
            testScope,
        )

        repository.setKeyguardDismissible(true)
        shadeRepository.setLegacyShadeExpansion(0.98f)

        // Should still be one
        assertThat(dismissAlpha).isEqualTo(1f)
    }

    @Test
    fun keyguardTranslationY_whenGoneEmitsZero() = testScope.runTest {
        val keyguardTranslationY by collectLastValue(underTest.keyguardTranslationY)

        configRepository.setDimensionPixelSize(R.dimen.keyguard_translate_distance_on_swipe_up, 100)
        configRepository.onAnyConfigurationChange()

        shadeRepository.setLegacyShadeExpansion(0f)

        keyguardTransitionRepository.sendTransitionSteps(
            from = AOD,
            to = KeyguardState.GONE,
            testScope,
        )

        assertThat(keyguardTranslationY).isEqualTo(0f)
    }

    @Test
    fun keyguardTranslationY_whenNotGoneAndShadeIsFullyCollapsedEmitsZero() = testScope.runTest {
        val keyguardTranslationY by collectLastValue(underTest.keyguardTranslationY)

        configRepository.setDimensionPixelSize(R.dimen.keyguard_translate_distance_on_swipe_up, 100)
        configRepository.onAnyConfigurationChange()

        shadeRepository.setLegacyShadeExpansion(0f)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        assertThat(keyguardTranslationY).isEqualTo(0f)
    }

    @Test
    fun keyguardTranslationY_whenNotGoneAndShadeIsReesetEmitsZero() = testScope.runTest {
        val keyguardTranslationY by collectLastValue(underTest.keyguardTranslationY)

        configRepository.setDimensionPixelSize(R.dimen.keyguard_translate_distance_on_swipe_up, 100)
        configRepository.onAnyConfigurationChange()

        shadeRepository.setLegacyShadeExpansion(1f)

        keyguardTransitionRepository.sendTransitionSteps(from = AOD, to = LOCKSCREEN, testScope)

        assertThat(keyguardTranslationY).isEqualTo(0f)
    }

    @Test
    @DisableSceneContainer
    fun keyguardTranslationY_whenTransitioningToGoneAndShadeIsExpandingEmitsNonZero() =
        testScope.runTest {
            val keyguardTranslationY by collectLastValue(underTest.keyguardTranslationY)

            configRepository.setDimensionPixelSize(
                R.dimen.keyguard_translate_distance_on_swipe_up,
                100,
            )
            configRepository.onAnyConfigurationChange()

            shadeRepository.setLegacyShadeExpansion(0.5f)

            keyguardTransitionRepository.sendTransitionSteps(
                listOf(
                    TransitionStep(
                        from = AOD,
                        to = KeyguardState.GONE,
                        value = 0f,
                        transitionState = STARTED,
                    ),
                    TransitionStep(
                        from = AOD,
                        to = KeyguardState.GONE,
                        value = 0.1f,
                        transitionState = TransitionState.RUNNING,
                    ),
                ),
                testScope,
            )

            assertThat(keyguardTranslationY).isGreaterThan(0f)
        }

    @Test
    fun dreamingModel_defaultValues() = testScope.runTest {
        val dreamingModel by collectLastValue(underTest.dreamingModel)

        assertThat(dreamingModel)
            .isEqualTo(
                DreamingModel(
                    isDreaming = false,
                    isOverlayActive = false,
                    lastStartReason = DreamStartReason.UNKNOWN,
                )
            )
    }

    @Test
    fun dreamingModel_setDreamingTrue_updatesIsDreamingAndLastStartReason() = testScope.runTest {
        val dreamingModel by collectLastValue(underTest.dreamingModel)

        underTest.setDreaming(true, DreamStartReason.POWER_BUTTON)

        assertThat(dreamingModel)
            .isEqualTo(
                DreamingModel(
                    isDreaming = true,
                    isOverlayActive = false,
                    lastStartReason = DreamStartReason.POWER_BUTTON,
                )
            )
    }

    @Test
    fun dreamingModel_setDreamingFalse_preservesLastStartReason() = testScope.runTest {
        val dreamingModel by collectLastValue(underTest.dreamingModel)

        underTest.setDreaming(true, DreamStartReason.POWER_BUTTON)
        underTest.setDreaming(false)

        assertThat(dreamingModel)
            .isEqualTo(
                DreamingModel(
                    isDreaming = false,
                    isOverlayActive = false,
                    lastStartReason = DreamStartReason.POWER_BUTTON,
                )
            )
    }

    @Test
    fun dreamingModel_setDreamOverlayActive_updatesIsOverlayActive() = testScope.runTest {
        val dreamingModel by collectLastValue(underTest.dreamingModel)

        underTest.setDreamOverlayActive(true)
        assertThat(dreamingModel?.isOverlayActive).isTrue()

        underTest.setDreamOverlayActive(false)
        assertThat(dreamingModel?.isOverlayActive).isFalse()
    }

    @Test
    fun isDreaming_trueWhenDreamServiceIsActive() = testScope.runTest {
        val isDreaming by collectLastValue(underTest.isDreaming)

        underTest.setDreaming(true)

        assertThat(isDreaming).isTrue()
    }

    @Test
    fun isDreaming_trueWhenDreamOverlayIsActive() = testScope.runTest {
        val isDreaming by collectLastValue(underTest.isDreaming)

        underTest.setDreamOverlayActive(true)

        assertThat(isDreaming).isTrue()
    }

    @Test
    fun isDreaming_trueWhenBothDreamServiceAndOverlayAreActive() = testScope.runTest {
        val isDreaming by collectLastValue(underTest.isDreaming)

        underTest.setDreaming(true)
        underTest.setDreamOverlayActive(true)

        assertThat(isDreaming).isTrue()
    }

    @Test
    fun isDreaming_falseWhenDreamServiceStopsAndOverlayInactive() = testScope.runTest {
        val isDreaming by collectLastValue(underTest.isDreaming)

        underTest.setDreaming(true)
        assertThat(isDreaming).isTrue()

        underTest.setDreaming(false)
        assertThat(isDreaming).isFalse()
    }

    @Test
    fun isDreaming_remainsTrueWhenDreamServiceStopsWhileOverlayStillActive() = testScope.runTest {
        val isDreaming by collectLastValue(underTest.isDreaming)

        underTest.setDreaming(true)
        underTest.setDreamOverlayActive(true)
        underTest.setDreaming(false)

        assertThat(isDreaming).isTrue()
    }

    @Test
    fun isDreamingNotDozing_falseWhenDozing() = testScope.runTest {
        val isDreamingNotDozing by collectLastValue(underTest.isDreamingNotDozing)

        repository.setDozeTransitionModel(
            DozeTransitionModel(from = DozeStateModel.INITIALIZED, to = DozeStateModel.DOZE_AOD)
        )

        assertThat(isDreamingNotDozing).isEqualTo(false)
    }

    @Test
    fun isDreamingNotDozing_falseWhenNotDozingAndNotDreaming() = testScope.runTest {
        val isDreamingNotDozing by collectLastValue(underTest.isDreamingNotDozing)

        repository.setDozeTransitionModel(
            DozeTransitionModel(from = DozeStateModel.DOZE, to = DozeStateModel.FINISH)
        )
        advanceTimeBy(1000L)

        assertThat(isDreamingNotDozing).isEqualTo(false)
    }

    @Test
    fun isDreamingNotDozing_trueWhenNotDozingAndIsDreaming_afterDelay() = testScope.runTest {
        val isDreamingNotDozing by collectLastValue(underTest.isDreamingNotDozing)
        runCurrent()

        repository.setDreaming(true)
        repository.setDozeTransitionModel(
            DozeTransitionModel(from = DozeStateModel.DOZE, to = DozeStateModel.FINISH)
        )
        // After some delay, still false
        advanceTimeBy(300L)
        assertThat(isDreamingNotDozing).isEqualTo(false)

        // After more delay, is true
        advanceTimeBy(300L)
        assertThat(isDreamingNotDozing).isEqualTo(true)

        // Also changes back after the minimal debounce
        repository.setDreaming(false)
        advanceTimeBy(55L)
        assertThat(isDreamingNotDozing).isEqualTo(false)
    }

    @Test
    @EnableSceneContainer
    fun animationDozingTransitions() = testScope.runTest {
        val isAnimate by collectLastValue(underTest.animateDozingTransitions)

        underTest.setAnimateDozingTransitions(true)
        runCurrent()
        assertThat(isAnimate).isTrue()

        underTest.setAnimateDozingTransitions(false)
        runCurrent()
        assertThat(isAnimate).isFalse()

        underTest.setAnimateDozingTransitions(true)
        transitionState.value =
            ObservableTransitionState.Transition(
                fromScene = Scenes.Gone,
                toScene = Scenes.Lockscreen,
                currentScene = flowOf(Scenes.Lockscreen),
                progress = flowOf(0f),
                isInitiatedByUserInput = false,
                isUserInputOngoing = flowOf(false),
            )
        runCurrent()
        assertThat(isAnimate).isFalse()
    }

    @Test
    @DisableSceneContainer
    fun dozeAmount_updatedByAodTransitionWhenAodEnabled() = testScope.runTest {
        val dozeAmount by collectLastValue(underTest.dozeAmount)

        keyguardRepository.setAodAvailable(true)

        sendTransitionStep(TransitionStep(to = AOD, value = 0f, transitionState = STARTED))
        assertThat(dozeAmount).isEqualTo(0f)

        sendTransitionStep(TransitionStep(to = AOD, value = 0.5f, transitionState = RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(to = AOD, value = 1f, transitionState = FINISHED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 0f, STARTED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 0.5f, RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 1f, FINISHED))
        assertThat(dozeAmount).isEqualTo(0f)
    }

    @Test
    @DisableSceneContainer
    fun dozeAmount_updatedByDozeTransitionWhenAodDisabled() = testScope.runTest {
        val dozeAmount by collectLastValue(underTest.dozeAmount)

        keyguardRepository.setAodAvailable(false)

        sendTransitionStep(TransitionStep(to = DOZING, value = 0f, transitionState = STARTED))
        assertThat(dozeAmount).isEqualTo(0f)

        sendTransitionStep(TransitionStep(to = DOZING, value = 0.5f, transitionState = RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(to = DOZING, value = 1f, transitionState = FINISHED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 0f, STARTED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 0.5f, RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 1f, FINISHED))
        assertThat(dozeAmount).isEqualTo(0f)
    }

    @Test
    @EnableSceneContainer
    fun dozeAmount_sceneContainer_updatedByAodTransitionWhenAodEnabled() = testScope.runTest {
        val dozeAmount by collectLastValue(underTest.dozeAmount)

        keyguardRepository.setAodAvailable(true)

        sendTransitionStep(TransitionStep(to = AOD, value = 0f, transitionState = STARTED))
        assertThat(dozeAmount).isEqualTo(0f)

        sendTransitionStep(TransitionStep(to = AOD, value = 0.5f, transitionState = RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(to = AOD, value = 1f, transitionState = FINISHED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 0f, STARTED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 0.5f, RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(AOD, LOCKSCREEN, 1f, FINISHED))
        assertThat(dozeAmount).isEqualTo(0f)
    }

    @Test
    @EnableSceneContainer
    fun dozeAmount_sceneContainer_updatedByDozeTransitionWhenAodDisabled() = testScope.runTest {
        val dozeAmount by collectLastValue(underTest.dozeAmount)

        keyguardRepository.setAodAvailable(false)

        sendTransitionStep(TransitionStep(to = DOZING, value = 0f, transitionState = STARTED))
        assertThat(dozeAmount).isEqualTo(0f)

        sendTransitionStep(TransitionStep(to = DOZING, value = 0.5f, transitionState = RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(to = DOZING, value = 1f, transitionState = FINISHED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 0f, STARTED))
        assertThat(dozeAmount).isEqualTo(1f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 0.5f, RUNNING))
        assertThat(dozeAmount).isEqualTo(0.5f)

        sendTransitionStep(TransitionStep(DOZING, LOCKSCREEN, 1f, FINISHED))
        assertThat(dozeAmount).isEqualTo(0f)
    }

    @Test
    @EnableSceneContainer
    fun dozeAmount_sceneContainer_returnsOneWhenDozingAndTransitioningBetweenOccludedAndLockscreen() =
        testScope.runTest {
            val dozeAmount by collectLastValue(underTest.dozeAmount)

            keyguardRepository.setAodAvailable(true)
            sendTransitionStep(TransitionStep(to = AOD, value = 0.5f, transitionState = RUNNING))
            assertThat(dozeAmount).isEqualTo(0.5f)

            transitionState.value =
                ObservableTransitionState.Transition(
                    fromScene = Scenes.Occluded,
                    toScene = Scenes.Lockscreen,
                    currentScene = flowOf(Scenes.Lockscreen),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            runCurrent()
            assertThat(dozeAmount).isEqualTo(1f)

            transitionState.value =
                ObservableTransitionState.Transition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Occluded,
                    currentScene = flowOf(Scenes.Occluded),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            runCurrent()
            assertThat(dozeAmount).isEqualTo(1f)

            transitionState.value = ObservableTransitionState.Idle(Scenes.Lockscreen)
            runCurrent()
            assertThat(dozeAmount).isEqualTo(0.5f)
        }

    @Test
    @EnableSceneContainer
    fun dozeAmount_sceneContainer_doesNotReturnOneWhenNotDozingAndTransitioningBetweenOccludedAndLockscreen() =
        testScope.runTest {
            val dozeAmount by collectLastValue(underTest.dozeAmount)

            keyguardRepository.setAodAvailable(true)
            sendTransitionStep(TransitionStep(to = AOD, value = 0f, transitionState = STARTED))
            assertThat(dozeAmount).isEqualTo(0f)

            transitionState.value =
                ObservableTransitionState.Transition(
                    fromScene = Scenes.Occluded,
                    toScene = Scenes.Lockscreen,
                    currentScene = flowOf(Scenes.Lockscreen),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            runCurrent()
            assertThat(dozeAmount).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun dozeAmount_sceneContainer_doesNotReturnOneWhenTransitioningBetweenOtherScenes() =
        testScope.runTest {
            val dozeAmount by collectLastValue(underTest.dozeAmount)

            keyguardRepository.setAodAvailable(true)
            sendTransitionStep(TransitionStep(to = AOD, value = 0.5f, transitionState = RUNNING))
            assertThat(dozeAmount).isEqualTo(0.5f)

            transitionState.value =
                ObservableTransitionState.Transition(
                    fromScene = Scenes.Gone,
                    toScene = Scenes.Lockscreen,
                    currentScene = flowOf(Scenes.Lockscreen),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            runCurrent()
            assertThat(dozeAmount).isEqualTo(0.5f)
        }

    @Test
    fun primaryBouncerShowing_initialValueFalse() = testScope.runTest {
        val primaryBouncerShowing by collectLastValue(underTest.primaryBouncerShowing)
        assertThat(primaryBouncerShowing).isFalse()
    }

    @Test
    fun primaryBouncerShowing_bouncerShow() = testScope.runTest {
        val primaryBouncerShowing by collectLastValue(underTest.primaryBouncerShowing)
        bouncerRepository.setPrimaryShow(true)
        kosmos.bouncerIsShowing()
        runCurrent()
        assertThat(primaryBouncerShowing).isTrue()
    }

    @Test
    fun primaryBouncerShowing_bouncerShowingSoon() = testScope.runTest {
        val primaryBouncerShowing by collectLastValue(underTest.primaryBouncerShowing)
        bouncerRepository.setPrimaryShowingSoon(true)
        kosmos.bouncerIsShowing()
        runCurrent()
        assertThat(primaryBouncerShowing).isTrue()
    }

    private suspend fun sendTransitionStep(step: TransitionStep) {
        keyguardTransitionRepository.sendTransitionStep(step)
        testScope.runCurrent()
    }
}
