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

import android.content.Intent
import android.os.BatteryManager
import android.os.Handler
import android.os.PowerManager
import android.os.PowerSaveState
import android.os.testableLooper
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.dump.dumpManager
import com.android.systemui.mockDemoModeController
import com.android.systemui.power.EnhancedEstimates
import com.android.systemui.statusbar.policy.BatteryController.BatteryStateChangeCallback
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
class BatteryControllerImplTest : SysuiTestCase() {

    @get:Rule val mSetFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos()

    @Mock private lateinit var powerManager: PowerManager
    @Mock private lateinit var logger: BatteryControllerLogger
    @Mock private lateinit var enhancedEstimates: EnhancedEstimates
    @Mock private lateinit var estimateProvider: BatteryEstimateProvider

    private lateinit var batteryController: BatteryControllerImpl

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        setPowerSave(false)
        setAodPowerSave(false)
        setNightModePowerSave(false)

        batteryController =
            BatteryControllerImpl(
                context,
                enhancedEstimates,
                powerManager,
                kosmos.broadcastDispatcher,
                kosmos.mockDemoModeController,
                kosmos.dumpManager,
                logger,
                { estimateProvider },
                Handler(kosmos.testableLooper.looper),
                Handler(kosmos.testableLooper.looper),
            )
        batteryController.init()
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    fun batteryLevelChanged_sameState_doesNotTriggerCallback_whenFlagEnabled() {

        val cb = mock<BatteryStateChangeCallback>()
        batteryController.addCallback(cb)

        val intent =
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 50)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            }

        // First call should trigger callback
        batteryController.onReceive(context, intent)
        verify(cb).onBatteryLevelChanged(50, true, true)

        // Reset the mock
        reset(cb)

        // Second call with same data should not trigger callback
        batteryController.onReceive(context, intent)
        verify(cb, never()).onBatteryLevelChanged(50, true, true)
    }

    @Test
    @DisableFlags(Flags.FLAG_BATTERY_CHANGE_REPORT_DEDUPLICATION)
    fun batteryLevelChanged_sameState_triggersCallback_whenFlagDisabled() {
        val cb = mock<BatteryStateChangeCallback>()
        batteryController.addCallback(cb)

        val intent =
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 50)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            }

        // First call should trigger callback
        batteryController.onReceive(context, intent)
        verify(cb).onBatteryLevelChanged(50, true, true)

        // Reset the mock
        reset(cb)

        // Second call with same data should trigger callback again
        batteryController.onReceive(context, intent)
        verify(cb).onBatteryLevelChanged(50, true, true)
    }

    private fun setPowerSave(enabled: Boolean) {
        whenever(powerManager.isPowerSaveMode).thenReturn(enabled)
    }

    private fun setAodPowerSave(enabled: Boolean) {
        val state = PowerSaveState.Builder().setBatterySaverEnabled(enabled).build()
        whenever(powerManager.getPowerSaveState(PowerManager.ServiceType.AOD)).thenReturn(state)
    }

    private fun setNightModePowerSave(enabled: Boolean) {
        val state = PowerSaveState.Builder().setBatterySaverEnabled(enabled).build()
        whenever(powerManager.getPowerSaveState(PowerManager.ServiceType.NIGHT_MODE))
            .thenReturn(state)
    }
}
