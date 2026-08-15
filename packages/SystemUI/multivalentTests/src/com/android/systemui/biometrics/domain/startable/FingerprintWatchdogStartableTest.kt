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

package com.android.systemui.biometrics.domain.startable

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.keyguard.logging.DeviceEntryLogger
import com.android.systemui.Flags.FLAG_FP_WATCHDOG_MOVE
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.fingerprintManager
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class FingerprintWatchdogStartableTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private lateinit var underTest: FingerprintWatchdogStartable

    @Before
    fun setUp() {
        underTest =
            FingerprintWatchdogStartable(
                bgScope = kosmos.backgroundScope,
                deviceEntryInteractor = kosmos.deviceEntryInteractor,
                fingerprintManager = kosmos.fingerprintManager,
                deviceEntryLogger = mock<DeviceEntryLogger>(),
            )
    }

    @Test
    @DisableFlags(FLAG_FP_WATCHDOG_MOVE)
    fun start_flagDisabled_doesNotScheduleWatchdogOnDeviceEntry() = kosmos.runTest {
        underTest.start()
        runCurrent()

        kosmos.setDeviceEntered(true)

        verify(fingerprintManager, never()).scheduleWatchdog()
    }

    @Test
    @EnableFlags(FLAG_FP_WATCHDOG_MOVE)
    fun start_flagEnabled_schedulesWatchdogWhenDeviceEntered() = kosmos.runTest {
        underTest.start()
        runCurrent()

        verify(fingerprintManager, never()).scheduleWatchdog()

        kosmos.setDeviceEntered(true)

        verify(fingerprintManager).scheduleWatchdog()
    }

    @Test
    @EnableFlags(FLAG_FP_WATCHDOG_MOVE)
    fun start_fingerprintManagerNull_doesNotCrashWhenDeviceEntered() = kosmos.runTest {
        val startableWithoutFpm =
            FingerprintWatchdogStartable(
                bgScope = kosmos.backgroundScope,
                deviceEntryInteractor = kosmos.deviceEntryInteractor,
                fingerprintManager = null,
                deviceEntryLogger = mock<DeviceEntryLogger>(),
            )

        startableWithoutFpm.start()
        runCurrent()

        kosmos.setDeviceEntered(true)

        verify(fingerprintManager, never()).scheduleWatchdog()
    }

    @Test
    @EnableFlags(FLAG_FP_WATCHDOG_MOVE)
    fun start_deviceNotEntered_doesNotScheduleWatchdog() = kosmos.runTest {
        underTest.start()
        runCurrent()

        kosmos.setDeviceEntered(false)

        verify(fingerprintManager, never()).scheduleWatchdog()
    }

    @Test
    @EnableFlags(FLAG_FP_WATCHDOG_MOVE)
    fun deviceEnteredMultipleTimes_schedulesWatchdogEachTime() = kosmos.runTest {
        underTest.start()
        runCurrent()

        kosmos.setDeviceEntered(true)
        verify(fingerprintManager).scheduleWatchdog()

        kosmos.setDeviceEntered(false)

        // Enter device again
        kosmos.setDeviceEntered(true)
        verify(fingerprintManager, times(2)).scheduleWatchdog()
    }
}
