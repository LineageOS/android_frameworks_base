/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.power.domain.interactor

import android.os.PowerManager
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.camera.cameraGestureHelper
import com.android.systemui.classifier.FalsingCollector
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.coroutines.collectValues
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.FakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.dozeInteractor
import com.android.systemui.kosmos.testScope
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.power.data.model.PowerButtonLaunchEvent
import com.android.systemui.power.data.repository.FakePowerRepository
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.shared.model.DozeScreenStateModel
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.phone.ScreenOffAnimationController
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.whenever
import com.google.common.truth.Truth.assertThat
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class PowerInteractorTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val cameraGestureHelper = kosmos.cameraGestureHelper
    private val repository: FakePowerRepository = kosmos.fakePowerRepository

    private lateinit var underTest: PowerInteractor
    private val keyguardRepository = FakeKeyguardRepository()
    @Mock private lateinit var falsingCollector: FalsingCollector
    @Mock private lateinit var screenOffAnimationController: ScreenOffAnimationController
    @Mock private lateinit var statusBarStateController: StatusBarStateController
    @Mock private lateinit var deviceEntryInteractor: DeviceEntryInteractor

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        underTest =
            PowerInteractor(
                    applicationScope = testScope.backgroundScope,
                    repository,
                    falsingCollector,
                    screenOffAnimationController,
                    statusBarStateController,
                    { cameraGestureHelper },
                    { deviceEntryInteractor },
                )
                .apply { start() }

        whenever(cameraGestureHelper.canCameraGestureBeLaunched(any())).thenReturn(true)
    }

    @Test
    fun isInteractive_screenTurnsOff() = testScope.runTest {
        repository.setInteractive(true)
        val isInteractive by collectLastValue(underTest.isInteractive)

        repository.setInteractive(false)
        assertThat(isInteractive).isFalse()
    }

    @Test
    fun isInteractive_becomesInteractive() = testScope.runTest {
        repository.setInteractive(false)
        val isInteractive by collectLastValue(underTest.isInteractive)

        repository.setInteractive(true)
        assertThat(isInteractive).isTrue()
    }

    @Test
    fun isAwakeEvents_handlesEachEvent() = testScope.runTest {
        val values by collectValues(underTest.isAwakeEvents)
        assertThat(values).isEqualTo(listOf(true))

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON)
        assertThat(values).isEqualTo(listOf(true, false))

        underTest.onFinishedGoingToSleep(false)
        assertThat(values).isEqualTo(listOf(true, false))

        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            powerButtonLaunchGestureTriggeredOnWakeUp = false,
        )
        assertThat(values).isEqualTo(listOf(true, false, true))

        underTest.onFinishedWakingUp()
        assertThat(values).isEqualTo(listOf(true, false, true))

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_TIMEOUT)
        underTest.onFinishedGoingToSleep(false)
        assertThat(values).isEqualTo(listOf(true, false, true, false))
    }

    @Test
    fun isAsleepEvents_handlesEachEvent() = testScope.runTest {
        val values by collectValues(underTest.isAsleepEvents)
        assertThat(values).isEqualTo(listOf(false))

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON)
        underTest.onFinishedGoingToSleep(false)
        assertThat(values).isEqualTo(listOf(false, true))

        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            powerButtonLaunchGestureTriggeredOnWakeUp = false,
        )
        underTest.onFinishedWakingUp()
        assertThat(values).isEqualTo(listOf(false, true, false))

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_TIMEOUT)
        assertThat(values).isEqualTo(listOf(false, true, false, true))

        underTest.onFinishedGoingToSleep(false)
        assertThat(values).isEqualTo(listOf(false, true, false, true))
    }

    @Test
    fun wakeUpIfDozing_notDozing_notWoken() {
        whenever(statusBarStateController.isDozing).thenReturn(false)
        whenever(screenOffAnimationController.allowWakeUpIfDozing()).thenReturn(true)

        underTest.wakeUpIfDozing("why", PowerManager.WAKE_REASON_TAP)

        assertThat(repository.lastWakeWhy).isNull()
        assertThat(repository.lastWakeReason).isNull()
    }

    @Test
    fun wakeUpIfDozing_notAllowed_notWoken() {
        whenever(screenOffAnimationController.allowWakeUpIfDozing()).thenReturn(false)
        whenever(statusBarStateController.isDozing).thenReturn(true)

        underTest.wakeUpIfDozing("why", PowerManager.WAKE_REASON_TAP)

        assertThat(repository.lastWakeWhy).isNull()
        assertThat(repository.lastWakeReason).isNull()
    }

    @Test
    fun wakeUpIfDozing_dozingAndAllowed_wokenAndFalsingNotified() {
        whenever(statusBarStateController.isDozing).thenReturn(true)
        whenever(screenOffAnimationController.allowWakeUpIfDozing()).thenReturn(true)

        underTest.wakeUpIfDozing("testReason", PowerManager.WAKE_REASON_GESTURE)

        assertThat(repository.lastWakeWhy).isEqualTo("testReason")
        assertThat(repository.lastWakeReason).isEqualTo(PowerManager.WAKE_REASON_GESTURE)
        verify(falsingCollector).onScreenOnFromTouch()
    }

    @Test
    fun wakeUpForFullScreenIntent_notGoingToSleepAndNotDozing_notWoken() {
        underTest.onFinishedWakingUp()
        whenever(statusBarStateController.isDozing).thenReturn(false)

        underTest.wakeUpForFullScreenIntent()

        assertThat(repository.lastWakeWhy).isNull()
        assertThat(repository.lastWakeReason).isNull()
    }

    @Test
    fun wakeUpForFullScreenIntent_startingToSleep_woken() {
        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_MIN)
        whenever(statusBarStateController.isDozing).thenReturn(false)

        underTest.wakeUpForFullScreenIntent()

        assertThat(repository.lastWakeWhy).isNotNull()
        assertThat(repository.lastWakeReason).isEqualTo(PowerManager.WAKE_REASON_APPLICATION)
    }

    @Test
    fun wakeUpForFullScreenIntent_dozing_woken() {
        whenever(statusBarStateController.isDozing).thenReturn(true)
        underTest.onFinishedWakingUp()
        underTest.wakeUpForFullScreenIntent()

        assertThat(repository.lastWakeWhy).isNotNull()
        assertThat(repository.lastWakeReason).isEqualTo(PowerManager.WAKE_REASON_APPLICATION)
    }

    @Test
    fun wakeUpIfDreaming_dreaming_woken() {
        // GIVEN device is dreaming
        whenever(statusBarStateController.isDreaming).thenReturn(true)

        // WHEN wakeUpIfDreaming is called
        underTest.wakeUpIfDreaming("testReason", PowerManager.WAKE_REASON_GESTURE)

        // THEN device is woken up
        assertThat(repository.lastWakeWhy).isEqualTo("testReason")
        assertThat(repository.lastWakeReason).isEqualTo(PowerManager.WAKE_REASON_GESTURE)
    }

    @Test
    fun wakeUpIfDreaming_notDreaming_notWoken() {
        // GIVEN device is not dreaming
        whenever(statusBarStateController.isDreaming).thenReturn(false)

        // WHEN wakeUpIfDreaming is called
        underTest.wakeUpIfDreaming("why", PowerManager.WAKE_REASON_TAP)

        // THEN device is not woken
        assertThat(repository.lastWakeWhy).isNull()
        assertThat(repository.lastWakeReason).isNull()
    }

    @Test
    fun onStartedGoingToSleep_clearsPowerButtonLaunchGestureTriggered() {
        underTest.onStartedWakingUp(PowerManager.WAKE_REASON_POWER_BUTTON, true)

        assertTrue(repository.wakefulness.value.powerButtonLaunchGestureTriggered)

        underTest.onFinishedWakingUp()

        assertTrue(repository.wakefulness.value.powerButtonLaunchGestureTriggered)

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON)

        assertFalse(repository.wakefulness.value.powerButtonLaunchGestureTriggered)
    }

    @Test
    fun onCameraLaunchGestureDetected_isNotTrueWhenCannotLaunch() {
        whenever(cameraGestureHelper.canCameraGestureBeLaunched(any())).thenReturn(false)
        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()
        underTest.onCameraLaunchGestureDetected()

        assertThat(repository.wakefulness.value.internalWakefulnessState)
            .isEqualTo(WakefulnessState.AWAKE)
        assertThat(repository.wakefulness.value.lastWakeReason)
            .isEqualTo(WakeSleepReason.POWER_BUTTON)
        assertFalse(repository.wakefulness.value.powerButtonLaunchGestureTriggered)
    }

    @Test
    fun onCameraLaunchGestureDetected_maintainsAllOtherState() {
        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()
        underTest.onCameraLaunchGestureDetected()

        assertThat(repository.wakefulness.value.internalWakefulnessState)
            .isEqualTo(WakefulnessState.AWAKE)
        assertThat(repository.wakefulness.value.lastWakeReason)
            .isEqualTo(WakeSleepReason.POWER_BUTTON)
        assertTrue(repository.wakefulness.value.powerButtonLaunchGestureTriggered)
    }

    @Test
    fun onCameraLaunchGestureDetected_stillTrue_ifGestureNotDetectedOnWakingUp() {
        underTest.onCameraLaunchGestureDetected()
        // Ensure that the 'false' here does not clear the direct launch detection call earlier.
        // This state should only be reset onStartedGoingToSleep.
        underTest.onFinishedGoingToSleep(/* powerButtonLaunchGestureTriggeredDuringSleep= */ false)
        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()

        assertThat(repository.wakefulness.value.internalWakefulnessState)
            .isEqualTo(WakefulnessState.AWAKE)
        assertThat(repository.wakefulness.value.lastWakeReason)
            .isEqualTo(WakeSleepReason.POWER_BUTTON)
        assertTrue(repository.wakefulness.value.powerButtonLaunchGestureTriggered)
    }

    @Test
    fun cameraLaunchDetectedOnGoingToSleep_stillTrue_ifGestureNotDetectedOnWakingUp() {
        underTest.onFinishedGoingToSleep(/* powerButtonLaunchGestureTriggeredDuringSleep= */ true)
        // Ensure that the 'false' here does not clear the direct launch detection call earlier.
        // This state should only be reset onStartedGoingToSleep.
        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()

        assertThat(repository.wakefulness.value.internalWakefulnessState)
            .isEqualTo(WakefulnessState.AWAKE)
        assertThat(repository.wakefulness.value.lastWakeReason)
            .isEqualTo(WakeSleepReason.POWER_BUTTON)
        assertTrue(repository.wakefulness.value.powerButtonLaunchGestureTriggered)
    }

    @Test
    @EnableSceneContainer
    fun deviceEnteredOnGoingToSleep_fromUnlockedShade_thenClearedOnNextStartedWakingUp() {
        kosmos.enableSingleShade()
        // Unlocked and in Shade
        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))
        kosmos.sceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Shade))
        )

        underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == true)
        underTest.onFinishedGoingToSleep(false)

        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)

        // Should still be false.
        underTest.onFinishedWakingUp()
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)
    }

    @Test
    @EnableSceneContainer
    fun deviceEnteredOnGoingToSleep_cameraLaunchBeforeStartedWaking_isLaunchFromEntered() =
        testScope.runTest {
            val powerLaunchEvents by collectValues(repository.powerButtonLaunchEvents)

            // Unlocked and in Gone
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))
            kosmos.sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.Gone))
            )

            underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
            underTest.onFinishedGoingToSleep(false)
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))

            assertEquals(0, powerLaunchEvents.size)
            underTest.onCameraLaunchGestureDetected()
            assertTrue(powerLaunchEvents.getOrNull(0) == PowerButtonLaunchEvent.LAUNCH_FROM_ENTERED)

            underTest.onStartedWakingUp(
                PowerManager.WAKE_REASON_POWER_BUTTON,
                /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
            )
            underTest.onFinishedWakingUp()
            assertEquals(1, powerLaunchEvents.size)
        }

    @Test
    @EnableSceneContainer
    fun deviceEnteredOnGoingToSleep_cameraLaunchBetweenStartedAndFinishedWaking_isLaunchFromNotEntered() =
        testScope.runTest {
            val powerLaunchEvents by collectValues(repository.powerButtonLaunchEvents)

            // Unlocked and in Gone
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))
            kosmos.sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.Gone))
            )

            underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
            underTest.onFinishedGoingToSleep(false)
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))

            underTest.onStartedWakingUp(
                PowerManager.WAKE_REASON_POWER_BUTTON,
                /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
            )

            assertEquals(0, powerLaunchEvents.size)
            underTest.onCameraLaunchGestureDetected()

            assertTrue(
                powerLaunchEvents.getOrNull(0) == PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )

            underTest.onFinishedWakingUp()
            assertEquals(1, powerLaunchEvents.size)
        }

    @Test
    @EnableSceneContainer
    fun deviceEnteredOnGoingToSleep_cameraLaunchAfterFinishedWaking_isLaunchFromNotEntered() =
        testScope.runTest {
            val powerLaunchEvents by collectValues(repository.powerButtonLaunchEvents)

            // Unlocked and in Gone
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))
            kosmos.sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.Gone))
            )

            underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
            underTest.onFinishedGoingToSleep(false)
            whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))

            underTest.onStartedWakingUp(
                PowerManager.WAKE_REASON_POWER_BUTTON,
                /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
            )

            assertEquals(0, powerLaunchEvents.size)

            underTest.onFinishedWakingUp()
            underTest.onCameraLaunchGestureDetected()
            assertTrue(
                powerLaunchEvents.getOrNull(0) == PowerButtonLaunchEvent.LAUNCH_FROM_NOT_ENTERED
            )
            assertEquals(1, powerLaunchEvents.size)
        }

    @Test
    @EnableSceneContainer
    fun deviceEnteredOnGoingToSleep_fromGone_thenClearedOnNextFinishedWakingUp() {
        // Unlocked and in Gone
        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))
        kosmos.sceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Gone))
        )

        underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == true)
        underTest.onFinishedGoingToSleep(false)

        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)
    }

    @Test
    @EnableSceneContainer
    fun deviceNotEnteredOnGoingToSleep_fromShade_stillNotEntered() {
        kosmos.enableSingleShade()
        // Unlocked and in Gone
        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))
        kosmos.sceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Shade))
        )

        underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)
        underTest.onFinishedGoingToSleep(false)

        underTest.onStartedWakingUp(
            PowerManager.WAKE_REASON_POWER_BUTTON,
            /*powerButtonLaunchGestureTriggeredDuringSleep= */ false,
        )
        underTest.onFinishedWakingUp()
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)

        kosmos.deviceEntryRepository.deviceUnlockStatus.value = DeviceUnlockStatus(false, null)
        kosmos.sceneInteractor.setTransitionState(
            flowOf(ObservableTransitionState.Idle(Scenes.Lockscreen))
        )

        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))
        underTest.onStartedGoingToSleep(PowerManager.WAKE_REASON_POWER_BUTTON)
        assertTrue(repository.wakefulness.value.asleepFromPreviouslyEnteredDevice() == false)
    }

    @Test
    fun dozeScreenState() = testScope.runTest {
        val dozeScreenState by collectLastValue(underTest.dozeScreenState)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.UNKNOWN)

        kosmos.dozeInteractor.setDozeScreenState(Display.STATE_OFF)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.OFF)

        kosmos.dozeInteractor.setDozeScreenState(Display.STATE_ON)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.ON)

        kosmos.dozeInteractor.setDozeScreenState(Display.STATE_DOZE)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.DOZE)

        kosmos.dozeInteractor.setDozeScreenState(Display.STATE_DOZE_SUSPEND)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.DOZE_SUSPEND)

        kosmos.dozeInteractor.setDozeScreenState(Display.STATE_ON_SUSPEND)
        assertThat(dozeScreenState).isEqualTo(DozeScreenStateModel.ON_SUSPEND)
    }

    @Test
    fun stateUpdatedWithFlows() = testScope.runTest {
        underTest.onStartedWakingUp(PowerManager.WAKE_REASON_POWER_BUTTON, false)
        runCurrent()
        assertTrue(underTest.isAwakeState)

        underTest.onStartedGoingToSleep(PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON)
        runCurrent()
        assertFalse(underTest.isAwakeState)
    }
}
