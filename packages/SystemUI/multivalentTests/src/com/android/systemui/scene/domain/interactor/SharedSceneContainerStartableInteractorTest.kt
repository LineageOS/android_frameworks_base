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
import android.telephony.TelephonyManager
import android.telephony.telephonyManager
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.internal.policy.IKeyguardDismissCallback
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.bouncer.data.repository.fakeSimBouncerRepository
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryBypassRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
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
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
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
import org.mockito.kotlin.whenever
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

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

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
            biometricUnlockInteractor.setBiometricUnlockState(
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
    }

    @Test
    fun maybeShowLockscreenOnStart_showLockscreen() = kosmos.runTest {
        // GIVEN
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
        fakeDeviceProvisioningRepository.setDeviceProvisioned(true)

        // WHEN
        underTest.maybeShowLockscreenOnStart()

        // THEN
        verify(windowManagerLockscreenVisibilityManager)
            .setLockscreenShowing(eq(true), any(), any())
    }

    @Test
    fun maybeShowLockscreenOnStart_hideLockscreen() = kosmos.runTest {
        // GIVEN
        fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)

        // WHEN
        underTest.maybeShowLockscreenOnStart()

        // THEN
        verify(windowManagerLockscreenVisibilityManager)
            .setLockscreenShowing(eq(false), any(), any())
    }

    @Test
    fun handlePlatformManagedSimPin_simSecure_platformManaged_deviceUnlocked_locksDevice() =
        kosmos.runTest {
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()

            fakeSimBouncerRepository.setSubscriptionId(1)
            whenever(telephonyManager.getSimAutoPinManagementEnrollmentStatus())
                .thenReturn(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED)

            underTest.handlePlatformManagedSimPin(backgroundScope)

            fakeMobileConnectionsRepository.isAnySimSecure.value = true

            assertThat(deviceEntryInteractor.isUnlocked.value).isFalse()
        }

    @Test
    fun handlePlatformManagedSimPin_simSecure_notPlatformManaged_deviceUnlocked_doesNotLockDevice() =
        kosmos.runTest {
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()

            fakeSimBouncerRepository.setSubscriptionId(1)
            whenever(telephonyManager.getSimAutoPinManagementEnrollmentStatus())
                .thenReturn(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_MANUALLY_MANAGED)

            underTest.handlePlatformManagedSimPin(backgroundScope)

            fakeMobileConnectionsRepository.isAnySimSecure.value = true

            assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()
        }

    @Test
    fun handlePlatformManagedSimPin_simNotSecure_platformManaged_deviceUnlocked_doesNotLockDevice() =
        kosmos.runTest {
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()

            fakeSimBouncerRepository.setSubscriptionId(1)
            whenever(telephonyManager.getSimAutoPinManagementEnrollmentStatus())
                .thenReturn(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED)

            underTest.handlePlatformManagedSimPin(backgroundScope)

            fakeMobileConnectionsRepository.isAnySimSecure.value = false

            assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()
        }

    @Test
    fun handlePlatformManagedSimPin_simSecure_platformManaged_deviceAlreadyLocked_remainsLocked() =
        kosmos.runTest {
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(deviceEntryInteractor.isUnlocked.value).isFalse()

            fakeSimBouncerRepository.setSubscriptionId(1)
            whenever(telephonyManager.getSimAutoPinManagementEnrollmentStatus())
                .thenReturn(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED)

            underTest.handlePlatformManagedSimPin(backgroundScope)

            fakeMobileConnectionsRepository.isAnySimSecure.value = true

            assertThat(deviceEntryInteractor.isUnlocked.value).isFalse()
        }

    @Test
    fun handleBouncerHiding_authMethodChangedToNone_hidesBouncer() = kosmos.runTest {
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
        prepareState(
            authenticationMethod = AuthenticationMethodModel.Pin,
            initialSceneKey = Scenes.Lockscreen,
            initialOverlays = setOf(Overlays.Bouncer),
        )
        assertThat(currentOverlays).contains(Overlays.Bouncer)

        underTest.handleBouncerHiding(backgroundScope)

        fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)

        assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
    }

    @Test
    fun handleRestrictedMode_becomesActive_showsBouncerHidesShade() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)

        prepareState(
            isDeviceUnlocked = false,
            initialSceneKey = Scenes.Lockscreen,
            initialOverlays = setOf(Overlays.NotificationsShade),
        )
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        assertThat(currentOverlays).contains(Overlays.NotificationsShade)
        assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)

        underTest.handleRestrictedMode(backgroundScope)

        fakeMobileConnectionsRepository.isAnySimSecure.value = true

        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        assertThat(currentOverlays).contains(Overlays.Bouncer)
        assertThat(currentOverlays).doesNotContain(Overlays.NotificationsShade)
    }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceUnlockedNoSwipeRequired_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)

            // Start with restricted mode active (SIM locked)
            fakeMobileConnectionsRepository.isAnySimSecure.value = true
            prepareState(
                isDeviceUnlocked =
                    true, // device is unlocked via Fingerprint (dismisses lockscreen)
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
                authenticationMethod = AuthenticationMethodModel.Pin, // secure, so swipe not allowed
            )

            underTest.handleRestrictedMode(backgroundScope)

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            // Disable restricted mode
            fakeMobileConnectionsRepository.isAnySimSecure.value = false

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceLocked_remainsOnLockscreen() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)

        // Start with restricted mode active (SIM locked), device locked
        fakeMobileConnectionsRepository.isAnySimSecure.value = true
        prepareState(
            isDeviceUnlocked = false,
            initialSceneKey = Scenes.Lockscreen,
            initialOverlays = setOf(Overlays.Bouncer),
        )

        underTest.handleRestrictedMode(backgroundScope)

        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        assertThat(currentOverlays).contains(Overlays.Bouncer)

        // Disable restricted mode
        fakeMobileConnectionsRepository.isAnySimSecure.value = false

        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
    }

    @Test
    fun handleDeviceEntry_unlocksDevice_transitionsToGone() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.handleDeviceEntry()

        // Unlock device via fingerprint
        biometricUnlockInteractor.setBiometricUnlockState(
            unlockStateInt = BiometricUnlockController.MODE_DISMISS,
            biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
            userId = 0,
        )

        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    @Test
    fun handlePowerState_doubleTapPower_fromEntered_remainsGone() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
        assertThat(currentScene).isEqualTo(Scenes.Gone)

        underTest.handlePowerState(backgroundScope)

        fakePowerRepository.onPowerButtonLaunchEvent(PowerButtonLaunchEvent.LAUNCH_FROM_ENTERED)

        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    @Test
    fun handlePowerState_doubleTapPower_fromNotEntered_wakeToGoneAllowed_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(
                isDeviceUnlocked = true,
                initialSceneKey = Scenes.Lockscreen,
                isKeyguardEnabled = false,
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handlePowerState(backgroundScope)

            fakePowerRepository.onPowerButtonLaunchEvent(
                PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )

            assertThat(currentScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun handlePowerState_doubleTapPower_notEntered_wakeToGoneNotAllowed_doesNotTransitionToOccluded() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handlePowerState(backgroundScope)

            fakePowerRepository.onPowerButtonLaunchEvent(
                PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )

            // Don't transition to occluded in this case, as the activity could fail to launch.
            // Once the activity launches, KeyguardOcclusionRepository state will be updated, and
            // we will correctly transition to occluded.
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun handlePowerState_deviceGoesToSleep_transitionsToLockscreenAndNotifiesDismissCancelled() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone, startsAwake = true)
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            val mockCallback = mock<IKeyguardDismissCallback>()
            dismissCallbackRegistry.addCallback(mockCallback)

            underTest.handlePowerState(backgroundScope)

            powerInteractor.setAsleepForTest()
            fakeExecutor.runAllReady()

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            verify(mockCallback).onDismissCancelled()
        }

    @Test
    fun handlePowerState_doesNotIgnoreSleepEvents_transitionsToLockscreen() =
        testKosmos().useStandardTestDispatcher().runTest {
            val underTest = sharedSceneContainerStartableInteractor
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(
                isDeviceUnlocked = true,
                authenticationMethod = AuthenticationMethodModel.Pin,
                initialSceneKey = Scenes.Gone,
                startsAwake = true,
            )
            assertThat(currentScene).isEqualTo(Scenes.Gone)
            underTest.handlePowerState(backgroundScope)
            runCurrent()

            powerInteractor.setAsleepForTest()
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
            powerInteractor.setAwakeForTest()
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
            runCurrent()
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun handlePowerState_deviceWakesUp_canWakeDirectlyToGone_transitionsToGone() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(
            isDeviceUnlocked = true,
            initialSceneKey = Scenes.Lockscreen,
            isKeyguardEnabled = false,
            startsAwake = false,
        )
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.handlePowerState(backgroundScope)

        powerInteractor.setAwakeForTest()

        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    @Test
    fun handleOcclusionAndDreaming_dreamActivityStartsOnTop_transitionsToDream() = kosmos.runTest {
        assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.handleOcclusionAndDreaming(backgroundScope)

        // Set task info to Dream
        val dreamTaskInfo =
            RunningTaskInfo().apply { topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM }
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
            onTop = true,
            taskInfo = dreamTaskInfo,
        )

        assertThat(currentScene).isEqualTo(Scenes.Dream)
    }

    @Test
    fun handleOcclusionAndDreaming_appOcclusionStartsOnTop_transitionsToOccluded() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleOcclusionAndDreaming(backgroundScope)

            // Set occlusion state to app (isOnTop = true, taskInfo = null or non-dream)
            keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = RunningTaskInfo(), // default is not dream
            )

            assertThat(currentScene).isEqualTo(Scenes.Occluded)
        }

    @Test
    fun handleOcclusionAndDreaming_unocclude_deviceEntered_transitionsToGone() = kosmos.runTest {
        assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        // Start on Occluded, device unlocked
        prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Occluded)
        assertThat(currentScene).isEqualTo(Scenes.Occluded)

        underTest.handleOcclusionAndDreaming(backgroundScope)

        // Set occlusion state to none
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(onTop = false, taskInfo = null)

        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    @Test
    fun handleOcclusion_keyguardOccluded_transitionsToOccluded() = kosmos.runTest {
        assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.handleOcclusion(backgroundScope)

        // Set occluded to true
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(onTop = true, taskInfo = null)

        assertThat(currentScene).isEqualTo(Scenes.Occluded)
    }

    @Test
    fun handleOcclusion_keyguardUnoccluded_deviceLocked_transitionsToLockscreen() = kosmos.runTest {
        assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)

        // Start on lockscreen, device locked
        prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.handleOcclusion(backgroundScope)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
            onTop = true,
            taskInfo = RunningTaskInfo(),
        )
        assertThat(currentScene).isEqualTo(Scenes.Occluded)

        // Set occluded to false
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(onTop = false, taskInfo = null)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
    }

    @Test
    fun handleOcclusion_keyguardUnoccluded_deviceEntered_transitionsToGone() = kosmos.runTest {
        assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        // Start on Occluded, device unlocked
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
            onTop = true,
            taskInfo = RunningTaskInfo(),
        )
        prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Occluded)
        assertThat(currentScene).isEqualTo(Scenes.Occluded)

        underTest.handleOcclusion(backgroundScope)

        // Set occluded to false
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(onTop = false, taskInfo = null)

        assertThat(currentScene).isEqualTo(Scenes.Gone)
    }

    @Test
    fun handleKeyguardEnabledness_keyguardDisabled_notInLockdown_transitionsToGone() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Lockscreen)
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

            underTest.handleKeyguardEnabledness(backgroundScope)

            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(false)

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
            dismissCallbackRegistry.addCallback(mockCallback)

            underTest.notifyKeyguardDismissCancelledCallbacks(backgroundScope)

            // Remove Bouncer overlay
            setSceneTransition(ObservableTransitionState.Idle(Scenes.Lockscreen, emptySet()))
            fakeExecutor.runAllReady()

            verify(mockCallback).onDismissCancelled()
        }

    @Test
    fun lockWhenDeviceBecomesUntrusted_trustedLostWhileNotEntered_locksDevice() = kosmos.runTest {
        // Start with device trusted and not entered (unlocked on Lockscreen)
        prepareState(
            isDeviceUnlocked = false,
            initialSceneKey = Scenes.Lockscreen,
            authenticationMethod = AuthenticationMethodModel.Pin,
        )
        fakeTrustRepository.setCurrentUserTrusted(true)

        // Verify it is unlocked and not entered
        assertThat(deviceEntryInteractor.isUnlocked.value).isTrue()
        val isDeviceEntered by collectLastValue(deviceEntryInteractor.isDeviceEntered)
        assertThat(isDeviceEntered).isFalse()

        underTest.lockWhenDeviceBecomesUntrusted(backgroundScope)

        // Lose trust
        fakeTrustRepository.setCurrentUserTrusted(false)

        // Verify device is locked
        assertThat(deviceEntryInteractor.isUnlocked.value).isFalse()
    }

    @Test
    fun lockWhenKeyguardShowWhenAwake_timeoutWhileScreenOn_locksDeviceAndTransitionsToLockscreen() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            underTest.lockWhenKeyguardShowWhenAwake(backgroundScope)

            // Trigger timeout while screen on
            keyguardServiceShowLockscreenInteractor.onKeyguardServiceDoKeyguardTimeout()

            assertThat(deviceEntryInteractor.isUnlocked.value).isFalse()
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun handleRestrictedMode_becomesInactive_deviceUnlockedSwipeRequired_remainsOnLockscreen() =
        kosmos.runTest {
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)

            // Start with restricted mode active (SIM locked)
            fakeMobileConnectionsRepository.isAnySimSecure.value = true
            prepareState(
                isDeviceUnlocked = true,
                authenticationMethod = AuthenticationMethodModel.None,
                isKeyguardEnabled = true,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )

            underTest.handleRestrictedMode(backgroundScope)

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            // Disable restricted mode
            fakeMobileConnectionsRepository.isAnySimSecure.value = false

            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handlePowerState_deviceWakesUp_inRestrictedMode_showsBouncer() = kosmos.runTest {
        val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
        prepareState(
            isDeviceUnlocked = false,
            initialSceneKey = Scenes.Lockscreen,
            startsAwake = false,
        )
        fakeMobileConnectionsRepository.isAnySimSecure.value = true

        underTest.handlePowerState(backgroundScope)

        powerInteractor.setAwakeForTest()

        assertThat(currentOverlays).contains(Overlays.Bouncer)
    }

    @Test
    fun handlePowerState_deviceWakesUp_whileOccluded_transitionsToOccluded() = kosmos.runTest {
        val currentScene by collectLastValue(sceneInteractor.currentScene)
        prepareState(
            isDeviceUnlocked = false,
            initialSceneKey = Scenes.Lockscreen,
            startsAwake = false,
        )
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        // Set keyguard occluded
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
            onTop = true,
            taskInfo = RunningTaskInfo(),
        )

        underTest.handlePowerState(backgroundScope)
        if (DriveDreamStateFromOcclusion.isEnabled) {
            underTest.handleOcclusionAndDreaming(backgroundScope)
        } else {
            underTest.handleOcclusion(backgroundScope)
        }

        powerInteractor.setAwakeForTest()

        assertThat(currentScene).isEqualTo(Scenes.Occluded)
    }

    @Test
    fun handleOcclusionDreaming_dreamStartsWhileBouncerShowing_transitionsToDreamAndHidesBouncer() =
        kosmos.runTest {
            assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            prepareState(
                isDeviceUnlocked = false,
                initialSceneKey = Scenes.Lockscreen,
                initialOverlays = setOf(Overlays.Bouncer),
            )
            assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
            assertThat(currentOverlays).contains(Overlays.Bouncer)

            underTest.handleOcclusionAndDreaming(backgroundScope)

            // Set task info to Dream
            val dreamTaskInfo =
                RunningTaskInfo().apply {
                    topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM
                }
            keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = dreamTaskInfo,
            )

            assertThat(currentScene).isEqualTo(Scenes.Dream)
            assertThat(currentOverlays).doesNotContain(Overlays.Bouncer)
        }

    @Test
    fun handleOcclusion_keyguardUnoccluded_backStackContainsCommunal_transitionsToCommunal() =
        kosmos.runTest {
            assumeFalse(DriveDreamStateFromOcclusion.isEnabled)

            val currentScene by collectLastValue(sceneInteractor.currentScene)
            prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Occluded)
            keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
                onTop = true,
                taskInfo = RunningTaskInfo(),
            )
            assertThat(currentScene).isEqualTo(Scenes.Occluded)

            // Set back stack to contain Communal
            sceneBackInteractor.updateBackStack("test") { sceneStackOf(Scenes.Communal) }

            underTest.handleOcclusion(backgroundScope)

            // Set occluded to false
            keyguardOcclusionRepository.setOccludedFromRemoteAnimation(
                onTop = false,
                taskInfo = null,
            )

            assertThat(currentScene).isEqualTo(Scenes.Communal)
        }

    @Test
    fun handleOcclusionAndDreaming_lockToDream_goneToDream() = kosmos.runTest {
        assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        val dreamTaskInfo =
            RunningTaskInfo().apply { topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM }

        prepareState(isDeviceUnlocked = true, initialSceneKey = Scenes.Gone)
        underTest.handleOcclusionAndDreaming(backgroundScope)
        assertThat(currentScene).isEqualTo(Scenes.Gone)

        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(false, dreamTaskInfo)
        assertThat(currentScene).isEqualTo(Scenes.Dream)

        deviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = false, deviceUnlockSource = null)
        assertThat(currentScene).isEqualTo(Scenes.Dream)

        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(true, dreamTaskInfo)
        assertThat(currentScene).isEqualTo(Scenes.Dream)
    }

    @Test
    fun handleOcclusionAndDreaming_earlyUnocclude_dreamToLockscreen() = kosmos.runTest {
        assumeTrue(DriveDreamStateFromOcclusion.isEnabled)

        val currentScene by collectLastValue(sceneInteractor.currentScene)
        val dreamTaskInfo =
            RunningTaskInfo().apply { topActivityType = WindowConfiguration.ACTIVITY_TYPE_DREAM }

        prepareState(isDeviceUnlocked = false, initialSceneKey = Scenes.Dream)
        underTest.handleOcclusionAndDreaming(backgroundScope)
        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(true, dreamTaskInfo)
        assertThat(currentScene).isEqualTo(Scenes.Dream)

        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(false, dreamTaskInfo)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        keyguardOcclusionRepository.setOccludedFromRemoteAnimation(false, null)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)
    }
}
