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

package com.android.systemui.scene.domain.interactor

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration
import android.platform.test.flag.junit.FlagsParameterization
import android.service.dreams.Flags.FLAG_DRIVE_DREAM_STATE_FROM_OCCLUSION
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.internal.policy.IKeyguardDismissCallback
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryBypassRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fake
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.fakeTrustRepository
import com.android.systemui.keyguard.data.repository.keyguardOcclusionRepository
import com.android.systemui.keyguard.data.windowManagerLockscreenVisibilityManager
import com.android.systemui.keyguard.dismissCallbackRegistry
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardServiceShowLockscreenInteractor
import com.android.systemui.keyguard.shared.DriveDreamStateFromOcclusion
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.power.data.model.PowerButtonLaunchEvent
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.data.model.sceneStackOf
import com.android.systemui.scene.data.repository.lockDevice
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fakeMobileConnectionsRepository
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@EnableSceneContainer
class SharedSceneContainerStartableInteractorTest(flags: FlagsParameterization) : SysuiTestCase() {

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(FLAG_DRIVE_DREAM_STATE_FROM_OCCLUSION)
        }
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope

    private lateinit var underTest: SharedSceneContainerStartableInteractor

    @Before
    fun setUp() {
        underTest = kosmos.sharedSceneContainerStartableInteractor
    }

    private fun Kosmos.prepareState(
        isDeviceUnlocked: Boolean = false,
        isBypassEnabled: Boolean = false,
        initialSceneKey: SceneKey? = null,
        initialOverlays: Set<OverlayKey> = emptySet(),
        authenticationMethod: AuthenticationMethodModel? = null,
        isKeyguardEnabled: Boolean = true,
        startsAwake: Boolean = true,
        isDeviceProvisioned: Boolean = true,
        isInteractive: Boolean = true,
        userId: Int = 0,
    ) {
        if (isDeviceUnlocked) {
            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = userId,
            )
        } else {
            lockDevice()
        }

        check(initialSceneKey != Scenes.Gone || isDeviceUnlocked) {
            "Cannot start on the Gone scene and have the device be locked at the same time."
        }

        fakeDeviceEntryBypassRepository.setBypassEnabled(isBypassEnabled)
        authenticationMethod?.let { fakeAuthenticationRepository.setAuthenticationMethod(it) }
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(isKeyguardEnabled)

        val initialScene = initialSceneKey ?: Scenes.Lockscreen
        if (isDeviceUnlocked && initialScene != Scenes.Gone) {
            setSceneTransition(ObservableTransitionState.Idle(Scenes.Gone))
            sceneBackInteractor.onSceneChange(from = Scenes.Gone, to = initialScene)
        }
        setSceneTransition(ObservableTransitionState.Idle(initialScene, initialOverlays))

        if (startsAwake) {
            powerInteractor.setAwakeForTest()
        } else {
            powerInteractor.setAsleepForTest()
        }
        fakePowerRepository.setInteractive(isInteractive)

        fakeDeviceProvisioningRepository.setDeviceProvisioned(isDeviceProvisioned)

        runCurrent()
    }

    @Test
    fun maybeShowLockscreenOnStart_showLockscreen() =
        kosmos.runTest {
            // GIVEN
            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
            runCurrent()

            // WHEN
            underTest.maybeShowLockscreenOnStart()

            // THEN
            verify(kosmos.windowManagerLockscreenVisibilityManager)
                .setLockscreenShowing(eq(true), any(), any())
        }

    @Test
    fun maybeShowLockscreenOnStart_hideLockscreen() =
        kosmos.runTest {
            // GIVEN
            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)
            runCurrent()

            // WHEN
            underTest.maybeShowLockscreenOnStart()

            // THEN
            verify(kosmos.windowManagerLockscreenVisibilityManager)
                .setLockscreenShowing(eq(false), any(), any())
        }

    @Test
    fun handleBouncerHiding_authMethodChangedToNone_hidesBouncer() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)
            prepareState(
                authenticationMethod = AuthenticationMethodModel.Pin,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            underTest.handleBouncerHiding(backgroundScope)
            runCurrent()

            kosmos.fakeAuthenticationRepository.setAuthenticationMethod(
                AuthenticationMethodModel.None
            )
            runCurrent()

            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handleRestrictedMode_becomesActive_showsBouncerHidesShade() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)

            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.NotificationsShade),
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.NotificationsShade)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)

            underTest.handleRestrictedMode(backgroundScope)
            runCurrent()

            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)
            assertThat(currentOverlays).doesNotContain(Overlays.NotificationsShade)
        }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceUnlockedNoSwipeRequired_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)

            // Start with restricted mode active (SIM locked)
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
            prepareState(
                isDeviceUnlocked =
                    true, // device is unlocked via Fingerprint (dismisses lockscreen)
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
                authenticationMethod = AuthenticationMethodModel.Pin, // secure, so swipe not allowed
            )
            runCurrent()

            underTest.handleRestrictedMode(backgroundScope)
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            // Disable restricted mode
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = false
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceLocked_remainsOnLockscreen() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)

            // Start with restricted mode active (SIM locked), device locked
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )

            underTest.handleRestrictedMode(backgroundScope)
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            // Disable restricted mode
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = false
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handleDeviceEntry_unlocksDevice_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleDeviceEntry()
            runCurrent()

            // Unlock device via fingerprint
            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handlePowerState_doubleTapPower_fromEntered_remainsGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.fakePowerRepository.onPowerButtonLaunchEvent(
                PowerButtonLaunchEvent.LAUNCH_FROM_ENTERED
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handlePowerState_doubleTapPower_fromNotEntered_wakeToGoneAllowed_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(
                isDeviceUnlocked = true,
                initialSceneKey = Scenes.Lockscreen,
                isKeyguardEnabled = false,
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.fakePowerRepository.onPowerButtonLaunchEvent(
                PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handlePowerState_doubleTapPower_notEntered_wakeToGoneNotAllowed_transitionsToOccluded() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.fakePowerRepository.onPowerButtonLaunchEvent(
                PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Occluded)
        }

    @Test
    fun handlePowerState_deviceGoesToSleep_transitionsToLockscreenAndNotifiesDismissCancelled() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone, startsAwake = true)
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            val mockCallback = mock<IKeyguardDismissCallback>()
            kosmos.dismissCallbackRegistry.addCallback(mockCallback)

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.powerInteractor.setAsleepForTest()
            runCurrent()
            kosmos.fakeExecutor.runAllReady()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            verify(mockCallback).onDismissCancelled()
        }

    @Test
    fun handlePowerState_deviceWakesUp_canWakeDirectlyToGone_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(
                isDeviceUnlocked = true,
                initialSceneKey = Scenes.Lockscreen,
                isKeyguardEnabled = false,
                startsAwake = false,
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.powerInteractor.setAwakeForTest()
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handleOcclusionAndDreaming_dreamActivityStartsOnTop_transitionsToDream() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleOcclusionAndDreaming(backgroundScope)
            runCurrent()

            // Set task info to Dream
            val dreamTaskInfo =
                RunningTaskInfo().apply {
                    topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM
                }
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = dreamTaskInfo,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Dream)
        }

    @Test
    fun handleOcclusionAndDreaming_appOcclusionStartsOnTop_transitionsToOccluded() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleOcclusionAndDreaming(backgroundScope)
            runCurrent()

            // Set occlusion state to app (isOnTop = true, taskInfo = null or non-dream)
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = RunningTaskInfo(), // default is not dream
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Occluded)
        }

    @Test
    fun handleOcclusionAndDreaming_unocclude_deviceEntered_transitionsToGone() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            // Start on Occluded, device unlocked
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Occluded)
            assertThat(currentScene).isEqualTo(Scenes.Occluded)

            underTest.handleOcclusionAndDreaming(backgroundScope)
            runCurrent()

            // Set occlusion state to none
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = false,
                taskInfo = null,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handleOcclusion_keyguardOccluded_transitionsToOccluded() =
        kosmos.runTest {
            assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleOcclusion(backgroundScope)
            runCurrent()

            // Set occluded to true
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = null,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Occluded)
        }

    @Test
    fun handleOcclusion_keyguardUnoccluded_deviceLocked_transitionsToLockscreen() =
        kosmos.runTest {
            assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            // Start on Occluded, device locked
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Occluded)
            assertThat(currentScene).isEqualTo(Scenes.Occluded)

            underTest.handleOcclusion(backgroundScope)
            runCurrent()

            // Set occluded to false
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = false,
                taskInfo = null,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun handleOcclusion_keyguardUnoccluded_deviceEntered_transitionsToGone() =
        kosmos.runTest {
            assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            // Start on Occluded, device unlocked
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Occluded)
            assertThat(currentScene).isEqualTo(Scenes.Occluded)

            underTest.handleOcclusion(backgroundScope)
            runCurrent()

            // Set occluded to false
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = false,
                taskInfo = null,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handleKeyguardEnabledness_keyguardDisabled_notInLockdown_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleKeyguardEnabledness(backgroundScope)
            runCurrent()

            kosmos.fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun keyguardDismissCancelledCallbacks_bouncerDismissedWhileLocked_notifiesDismissCancelled() =
        kosmos.runTest {
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )
            val mockCallback = mock<IKeyguardDismissCallback>()
            kosmos.dismissCallbackRegistry.addCallback(mockCallback)

            underTest.notifyKeyguardDismissCancelledCallbacks(backgroundScope)
            runCurrent()

            // Remove Bouncer overlay
            kosmos.setSceneTransition(ObservableTransitionState.Idle(Scenes.Lockscreen, emptySet()))
            runCurrent()
            kosmos.fakeExecutor.runAllReady()

            verify(mockCallback).onDismissCancelled()
        }

    @Test
    fun lockWhenDeviceBecomesUntrusted_trustedLostWhileNotEntered_locksDevice() =
        kosmos.runTest {
            // Start with device trusted and not entered (unlocked on Lockscreen)
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                authenticationMethod = AuthenticationMethodModel.Pin,
            )
            kosmos.fakeTrustRepository.setCurrentUserTrusted(true)
            runCurrent()

            // Verify it is unlocked and not entered
            assertThat(kosmos.deviceEntryInteractor.isUnlocked.value).isTrue()
            val isDeviceEntered by collectLastValue(kosmos.deviceEntryInteractor.isDeviceEntered)
            assertThat(isDeviceEntered).isFalse()

            underTest.lockWhenDeviceBecomesUntrusted(backgroundScope)
            runCurrent()

            // Lose trust
            kosmos.fakeTrustRepository.setCurrentUserTrusted(false)
            runCurrent()

            // Verify device is locked
            assertThat(kosmos.deviceEntryInteractor.isUnlocked.value).isFalse()
        }

    @Test
    fun lockWhenKeyguardShowWhenAwake_timeoutWhileScreenOn_locksDeviceAndTransitionsToLockscreen() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            underTest.lockWhenKeyguardShowWhenAwake(backgroundScope)
            runCurrent()

            // Trigger timeout while screen on
            kosmos.keyguardServiceShowLockscreenInteractor.onKeyguardServiceDoKeyguardTimeout()
            runCurrent()

            assertThat(kosmos.deviceEntryInteractor.isUnlocked.value).isFalse()
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceUnlockedSwipeRequired_remainsOnLockscreen() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)

            // Start with restricted mode active (SIM locked)
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
            prepareState(
                isDeviceUnlocked = true,
                authenticationMethod = AuthenticationMethodModel.None,
                isKeyguardEnabled = true,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )
            runCurrent()

            underTest.handleRestrictedMode(backgroundScope)
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            // Disable restricted mode
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = false
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handlePowerState_deviceWakesUp_inRestrictedMode_showsBouncer() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                startsAwake = false,
            )
            kosmos.fakeMobileConnectionsRepository.isAnySimSecure.value = true
            runCurrent()

            underTest.handlePowerState(backgroundScope)
            runCurrent()

            kosmos.powerInteractor.setAwakeForTest()
            runCurrent()

            assertThat(currentOverlays).contains(Overlays.Bouncer)
        }

    @Test
    fun handlePowerState_deviceWakesUp_whileOccluded_transitionsToOccluded() =
        kosmos.runTest {
            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                startsAwake = false,
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            // Set keyguard occluded
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = RunningTaskInfo(),
            )
            runCurrent()

            underTest.handlePowerState(backgroundScope)
            if (DriveDreamStateFromOcclusion.isEnabled) {
                underTest.handleOcclusionAndDreaming(backgroundScope)
            } else {
                underTest.handleOcclusion(backgroundScope)
            }
            runCurrent()

            kosmos.powerInteractor.setAwakeForTest()
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Occluded)
        }

    @Test
    fun handleOcclusionDreaming_dreamStartsWhileBouncerShowing_transitionsToDreamAndHidesBouncer() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(kosmos.sceneInteractor.currentOverlays)
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            underTest.handleOcclusionAndDreaming(backgroundScope)
            runCurrent()

            // Set task info to Dream
            val dreamTaskInfo =
                RunningTaskInfo().apply {
                    topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM
                }
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = dreamTaskInfo,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Dream)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handleOcclusion_keyguardUnoccluded_backStackContainsCommunal_transitionsToCommunal() =
        kosmos.runTest {
            assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(kosmos.sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Occluded)
            assertThat(currentScene).isEqualTo(Scenes.Occluded)

            // Set back stack to contain Communal
            kosmos.sceneBackInteractor.updateBackStack("test") { sceneStackOf(Scenes.Communal) }
            runCurrent()

            underTest.handleOcclusion(backgroundScope)
            runCurrent()

            // Set occluded to false
            kosmos.keyguardOcclusionRepository.fake.setOccludedFromRemoteAnimation(
                onTop = false,
                taskInfo = null,
            )
            runCurrent()

            assertThat(currentScene).isEqualTo(Scenes.Communal)
        }
}
