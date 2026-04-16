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

package com.android.server.job.controllers.idle;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.server.job.JobSchedulerService.sElapsedRealtimeClock;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.DeviceConfig;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.AppSchedulingModuleThread;
import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService;
import com.android.server.job.JobSchedulerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;

@RunWith(AndroidJUnit4.class)
public class DesktopIdlenessTrackerTest {
    private static final long DEFAULT_INACTIVITY_THRESHOLD_60S = 60000L;
    private static final int STABLE_CURRENT_5A = 5000000;
    private static final int STABLE_VOLTAGE_10V = 10000000;
    private static final int WEAK_CURRENT_1_5A = 1500000;
    private static final int WEAK_VOLTAGE_5V = 5000000;
    private static final long CLOCK_OFFSET_24H = 24 * 3600 * 1000L;
    private static final long STABLE_POWER_THRESHOLD_21M = 1260000L;
    private static final long WEAK_POWER_THRESHOLD_31M = 1860000L;
    private static final int MIN_STABLE_CURRENT_3A = 3000000;
    private static final int MIN_STABLE_VOLTAGE_15V = 15000000;
    private static final int EDGE_WEAK_CURRENT_2_99A = 2990000;
    private static final long MAX_THRESHOLD_4H = 14400000L;
    private static final long BURST_THRESHOLD_2M = 120000L;
    private static final long BURST_STABLE_POWER_THRESHOLD_3M = 180000L;
    private static final long SMALL_THRESHOLD_10S = 10000L;
    private static final long LARGE_THRESHOLD_5H = 18000000L;
    private static final long TEST_TIMEOUT_1S = 1000L;

    private DesktopIdlenessTracker mDesktopIdlenessTracker;
    private BroadcastReceiver mBroadcastReceiver;

    private MockitoSession mMockingSession;
    @Mock private Context mContext;
    @Mock private JobSchedulerService mJobSchedulerService;
    @Mock private PowerManager mPowerManager;
    @Mock private Resources mResources;
    @Mock private IdlenessListener mIdleListener;
    @Mock private AlarmManager mAlarmManager;
    @Mock private PendingIntent mMockPendingIntent;
    @Mock private Handler mMockHandler;

    @Before
    public void setUp() {
        mMockingSession =
                mockitoSession()
                        .initMocks(this)
                        .strictness(Strictness.LENIENT)
                        .spyStatic(DeviceConfig.class)
                        .mockStatic(LocalServices.class)
                        .mockStatic(PendingIntent.class)
                        .mockStatic(AppSchedulingModuleThread.class)
                        .startMocking();

        when(AppSchedulingModuleThread.getHandler()).thenReturn(mMockHandler);
        when(mMockHandler.post(any()))
                .thenAnswer(
                        (Answer<Boolean>)
                                invocation -> {
                                    Runnable runnable = invocation.getArgument(0);
                                    runnable.run();
                                    return true;
                                });

        when(mContext.getSystemService(Context.ALARM_SERVICE)).thenReturn(mAlarmManager);
        when(mContext.getSystemService(eq(AlarmManager.class))).thenReturn(mAlarmManager);
        when(mContext.getSystemService(Context.POWER_SERVICE)).thenReturn(mPowerManager);
        when(mContext.getSystemService(eq(PowerManager.class))).thenReturn(mPowerManager);
        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getUser()).thenReturn(UserHandle.SYSTEM);
        doReturn(mPowerManager).when(() -> LocalServices.getService(PowerManager.class));

        doReturn(mMockPendingIntent)
                .when(() -> PendingIntent.getBroadcast(any(), anyInt(), any(), anyInt()));

        // Set threshold to 1 min so we can test alarm scheduling
        when(mResources.getInteger(
                        com.android.internal.R.integer.config_jobSchedulerInactivityIdleThreshold))
                .thenReturn((int) DEFAULT_INACTIVITY_THRESHOLD_60S);
        when(mResources.getInteger(
                        com.android.internal.R.integer
                                .config_jobSchedulerInactivityIdleThresholdOnStablePower))
                .thenReturn((int) DEFAULT_INACTIVITY_THRESHOLD_60S);

        JobSchedulerService.sElapsedRealtimeClock =
                getAdvancedClock(
                        Clock.fixed(SystemClock.elapsedRealtimeClock().instant(), ZoneOffset.UTC),
                        CLOCK_OFFSET_24H);

        // Mock battery intent for initial startTracking
        Intent batteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        batteryIntent.putExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        batteryIntent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);
        doReturn(batteryIntent)
                .when(mContext)
                .registerReceiver(any(), any(), any(), any(), anyInt());

        mDesktopIdlenessTracker = new DesktopIdlenessTracker();

        ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);

        mDesktopIdlenessTracker.startTracking(mContext, mJobSchedulerService, mIdleListener);

        verify(mContext, atLeastOnce())
                .registerReceiver(broadcastReceiverCaptor.capture(), any(), any(), any(), anyInt());
        // The first receiver registered is the main receiver for screen and dream events.
        mBroadcastReceiver = broadcastReceiverCaptor.getValue();

        // Initial state
        setScreenState(true);
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    private Clock getAdvancedClock(Clock clock, long incrementMs) {
        return Clock.offset(clock, Duration.ofMillis(incrementMs));
    }

    private void advanceElapsedClock(long incrementMs) {
        JobSchedulerService.sElapsedRealtimeClock =
                getAdvancedClock(JobSchedulerService.sElapsedRealtimeClock, incrementMs);
    }

    private void setScreenState(boolean on) {
        Intent intent = new Intent(on ? Intent.ACTION_SCREEN_ON : Intent.ACTION_SCREEN_OFF);
        mBroadcastReceiver.onReceive(mContext, intent);
    }

    private void triggerAlarm() {
        advanceElapsedClock(DEFAULT_INACTIVITY_THRESHOLD_60S + 1);
        Intent intent = new Intent("com.android.server.job.controllers.idle.ACTION_IDLE_WAKEUP");
        mBroadcastReceiver.onReceive(mContext, intent);
    }

    private void setBatteryState(
            int currentUa, int voltageMv, boolean charging, boolean batteryLow) {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(
                BatteryManager.EXTRA_STATUS,
                charging
                        ? BatteryManager.BATTERY_STATUS_CHARGING
                        : BatteryManager.BATTERY_STATUS_DISCHARGING);
        intent.putExtra(BatteryManager.EXTRA_MAX_CHARGING_CURRENT, currentUa);
        intent.putExtra(BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, voltageMv);
        intent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, batteryLow);

        // Mock the sticky intent query in onBatteryStateChanged
        doReturn(intent).when(mContext).registerReceiver(any(), any());

        mDesktopIdlenessTracker.onBatteryStateChanged(charging, !batteryLow);

        // Simulate broadcast to the dynamic battery receiver if it was registered.
        // We find it by looking for the receiver registered with ACTION_BATTERY_CHANGED filter.
        // The first receiver registered is the main idleness receiver (screen/dream).
        // The second one (if present) is the dynamic battery receiver.
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor = ArgumentCaptor.forClass(IntentFilter.class);
        verify(mContext, atLeastOnce())
                .registerReceiver(
                        receiverCaptor.capture(), filterCaptor.capture(), any(), any(), anyInt());

        java.util.List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        java.util.List<IntentFilter> filters = filterCaptor.getAllValues();

        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).hasAction(Intent.ACTION_BATTERY_CHANGED)) {
                receivers.get(i).onReceive(mContext, intent);
                break;
            }
        }
    }

    // --- Core Idleness Logic ---

    @Test
    public void testIdleStateWithScreenOffAndStablePower() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Screen off + Stable power (45W+)
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W (5A * 10V)
        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle()); // Waits for alarm

        triggerAlarm();
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testDreamingState() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Screen is technically ON, but we are dreaming
        setScreenState(true);
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W

        Intent dreamIntent = new Intent(Intent.ACTION_DREAMING_STARTED);
        mBroadcastReceiver.onReceive(mContext, dreamIntent);

        assertFalse(mDesktopIdlenessTracker.isIdle()); // Waits for alarm

        // We use ELAPSED_REALTIME (non-wakeup) for alarm when screen is ON
        verify(mAlarmManager)
                .setWindow(eq(AlarmManager.ELAPSED_REALTIME), anyLong(), anyLong(), any());

        triggerAlarm();
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // Stop dreaming -> should exit idle
        Intent stopDreamIntent = new Intent(Intent.ACTION_DREAMING_STOPPED);
        mBroadcastReceiver.onReceive(mContext, stopDreamIntent);
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testAlarmScheduledOnBattery() {
        clearInvocations(mAlarmManager);
        setScreenState(false);
        setBatteryState(0, 0, false, false); // On battery

        // Alarm should be scheduled even on battery
        verify(mAlarmManager, atLeastOnce())
                .setWindow(eq(AlarmManager.ELAPSED_REALTIME), anyLong(), anyLong(), any());
    }

    @Test
    public void testOpportunisticBatteryIdleness() {
        setBatteryState(0, 0, false, false); // On battery, not low
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false); // Doze maintenance window

        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Simulate alarm passed or rather, simulate time passed.
        // On battery there's a non-wakeup alarm scheduled.
        // It triggers idle when the alarm fires or isDeviceIdleMode() changes!
        // So let's change device idle mode to false and wait.
        // Let's trigger device idle mode OFF while time has passed.
        advanceElapsedClock(DEFAULT_INACTIVITY_THRESHOLD_60S + 1);
        Intent idleModeIntent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        mBroadcastReceiver.onReceive(mContext, idleModeIntent);

        // During maintenance window, idle mode is false -> opportunistic idle is TRUE
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(true);

        // If device idle mode turns ON, opportunistic idle turns FALSE
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        mBroadcastReceiver.onReceive(mContext, idleModeIntent);

        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(false);

        // Screen on -> not idle
        setScreenState(true);
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testActionTriggerIdle() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        Intent intent = new Intent(ActivityManagerService.ACTION_TRIGGER_IDLE);
        mBroadcastReceiver.onReceive(mContext, intent);

        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    // --- Battery & Power Tests ---

    @Test
    public void testLowBatteryPreventsIdle() {
        setScreenState(false);
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, true); // 50W, but battery LOW

        // Even if we trigger alarm, it should NOT be idle because low battery should count as
        // "active"
        triggerAlarm();
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testWattageThresholdDistinction() {
        // Mock config_jobSchedulerInactivityIdleThreshold to 31 minutes.
        when(mResources.getInteger(
                com.android.internal.R.integer.config_jobSchedulerInactivityIdleThreshold))
                .thenReturn((int) WEAK_POWER_THRESHOLD_31M);
        // Mock config_jobSchedulerInactivityIdleThresholdOnStablePower to 21 minutes.
        when(mResources.getInteger(
                com.android.internal.R.integer
                        .config_jobSchedulerInactivityIdleThresholdOnStablePower))
                .thenReturn((int) STABLE_POWER_THRESHOLD_21M);

        // Update the tracker's thresholds by calling processConstant for both
        // ic_dit_inactivity_idle_threshold_ms and ic_dit_inactivity_idle_stable_power_threshold_ms
        // with the new values.
        DeviceConfig.Properties properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_threshold_ms", WEAK_POWER_THRESHOLD_31M)
                        .setLong("ic_dit_inactivity_idle_stable_power_threshold_ms",
                                STABLE_POWER_THRESHOLD_21M)
                        .build();
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_inactivity_idle_threshold_ms");
        mDesktopIdlenessTracker.processConstant(
                properties, "ic_dit_inactivity_idle_stable_power_threshold_ms");

        // Verify Weak Power (7.5W):
        // - Set battery state to 1.5A, 5V (7.5W).
        // - Set screen state to OFF.
        // - Capture mAlarmManager.setAndAllowWhileIdle and verify the trigger time is
        // now + 31 minutes.
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);
        setScreenState(true);
        clearInvocations(mAlarmManager);
        setScreenState(false);
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S)).setAndAllowWhileIdle(anyInt(),
                eq(sElapsedRealtimeClock.millis() + WEAK_POWER_THRESHOLD_31M), any());

        // Verify Stable Power (45W):
        // - Set screen state to ON (to reset).
        // - Set battery state to 3A, 15V (45W).
        // - Set screen state to OFF.
        // - Capture mAlarmManager.setAndAllowWhileIdle and verify the trigger time is
        // now + 21 minutes.
        setScreenState(true);
        setBatteryState(MIN_STABLE_CURRENT_3A, MIN_STABLE_VOLTAGE_15V, true, false);
        clearInvocations(mAlarmManager);
        setScreenState(false);
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S)).setAndAllowWhileIdle(anyInt(),
                eq(sElapsedRealtimeClock.millis() + STABLE_POWER_THRESHOLD_21M), any());

        // Reset battery state to unplugged to clear the stable power latch
        setBatteryState(0, 0, false, false);

        // Verify Edge Weak Power (44.9W):
        // - Set screen state to ON (to reset).
        // - Set battery state to 2.99A, 15V (approx 44.85W).
        // - Set screen state to OFF.
        // - Capture mAlarmManager.setAndAllowWhileIdle and verify the trigger time is
        // now + 31 minutes.
        setScreenState(true);
        setBatteryState(EDGE_WEAK_CURRENT_2_99A, MIN_STABLE_VOLTAGE_15V, true, false);
        clearInvocations(mAlarmManager);
        setScreenState(false);
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S)).setAndAllowWhileIdle(anyInt(),
                eq(sElapsedRealtimeClock.millis() + WEAK_POWER_THRESHOLD_31M), any());
    }

    @Test
    public void testTransitionFromStablePowerToBattery() {
        setScreenState(false);
        // First set to stable power
        setBatteryState(STABLE_CURRENT_5A, MIN_STABLE_VOLTAGE_15V, true, false); // 75W

        // Then change to battery via onBatteryStateChanged
        mDesktopIdlenessTracker.onBatteryStateChanged(false, true);

        // Check if alarm is scheduled with the non-stable power threshold (mInactivityThresholdMs)
        // mInactivityThresholdMs is DEFAULT_INACTIVITY_THRESHOLD_60S in setUp
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S).atLeastOnce())
                .setWindow(anyInt(), anyLong(), eq(DEFAULT_INACTIVITY_THRESHOLD_60S), any());
    }

    @Test
    public void testWeakPowerTriggersIdleOnAlarm() {
        setScreenState(false);
        // Weak power (7.5W) -> Not stable power, but IS charging
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);

        // It's weak power, so it should schedule an alarm!
        verify(mAlarmManager)
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP), anyLong(), any());

        // Should not be idle before alarm
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // On weak power, immediately report idle when the alarm fires
        triggerAlarm();
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testWeakPowerIsNotStablePower() {
        setScreenState(false);
        // Low wattage (7.5W)
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);
        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testUnknownWattageIsNotStablePower() {
        setScreenState(false);
        // Unknown wattage
        setBatteryState(-1, -1, true, false);
        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testIsStablePowerMissingExtras() {
        setScreenState(false);
        // Missing extras -> should return false
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING);
        intent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);
        mBroadcastReceiver.onReceive(mContext, intent);

        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testIsStablePowerNonPositiveExtras() {
        setScreenState(false);
        // Non-positive extras -> should return false
        setBatteryState(0, STABLE_VOLTAGE_10V, true, false);
        assertFalse(mDesktopIdlenessTracker.isStablePower());

        setBatteryState(STABLE_CURRENT_5A, 0, true, false);
        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testMinimumStableWattageAllowsIdle() {
        setScreenState(false);
        // Exactly 45W (3A * 15V = 45W)
        setBatteryState(MIN_STABLE_CURRENT_3A, MIN_STABLE_VOLTAGE_15V, true, false);
        triggerAlarm();
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testStablePowerRecalculationOnBatteryStateChanged() {
        setScreenState(false);
        // Initially on stable power
        setBatteryState(STABLE_CURRENT_5A, MIN_STABLE_VOLTAGE_15V, true, false); // 75W
        assertTrue(mDesktopIdlenessTracker.isStablePower());

        // Change battery state to not charging, and mock battery intent to reflect this
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        intent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);
        doReturn(intent).when(mContext).registerReceiver(any(), any());

        mDesktopIdlenessTracker.onBatteryStateChanged(false, true);

        // Verify mIsStablePower is recalculated to false
        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testStablePowerLatchesDuringCharging() {
        setScreenState(false);

        // 1. Initially on stable power (75W)
        setBatteryState(STABLE_CURRENT_5A, MIN_STABLE_VOLTAGE_15V, true, false);
        assertTrue(mDesktopIdlenessTracker.isStablePower());

        // 2. Power drops to weak power (7.5W) simulating adaptive charging
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);

        // 3. Verify mIsStablePower LATCHES to true!
        assertTrue(mDesktopIdlenessTracker.isStablePower());

        // 4. Disconnect charger
        setBatteryState(0, 0, false, false);

        // 5. Verify mIsStablePower becomes false
        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    // --- Constants Tests ---

    @Test
    public void testProcessConstant() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(true); // Ensure not inactive

        // Update thresholds via processConstant
        DeviceConfig.Properties properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_threshold_ms", BURST_THRESHOLD_2M)
                        .setLong("ic_dit_inactivity_idle_stable_power_threshold_ms",
                                BURST_STABLE_POWER_THRESHOLD_3M)
                        .build();
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_inactivity_idle_threshold_ms");
        mDesktopIdlenessTracker.processConstant(
                properties, "ic_dit_inactivity_idle_stable_power_threshold_ms");

        // Verify thresholds are updated by checking alarm scheduling
        // For stable power (current state), it should use BURST_STABLE_POWER_THRESHOLD_3M
        clearInvocations(mAlarmManager);
        setScreenState(false); // Should set mInactiveSince to now
        verify(mAlarmManager)
                .setAndAllowWhileIdle(anyInt(),
                        eq(sElapsedRealtimeClock.millis() + BURST_STABLE_POWER_THRESHOLD_3M),
                        any());
    }

    @Test
    public void testProcessConstantBounds() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(true); // Ensure not inactive

        // 1. Test MIN_THRESHOLD (1 min = 60000ms)
        DeviceConfig.Properties properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_threshold_ms",
                                SMALL_THRESHOLD_10S) // Too small
                        .setLong(
                                "ic_dit_inactivity_idle_stable_power_threshold_ms",
                                SMALL_THRESHOLD_10S) // Too small
                        .build();
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_inactivity_idle_threshold_ms");
        mDesktopIdlenessTracker.processConstant(
                properties, "ic_dit_inactivity_idle_stable_power_threshold_ms");

        clearInvocations(mAlarmManager);
        setScreenState(false);
        // Should be bounded to 60s
        verify(mAlarmManager)
                .setAndAllowWhileIdle(anyInt(),
                        eq(sElapsedRealtimeClock.millis() + DEFAULT_INACTIVITY_THRESHOLD_60S),
                        any());

        // 2. Test MAX_THRESHOLD with 5 hours
        setScreenState(true); // Reset inactivity
        properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_threshold_ms",
                                LARGE_THRESHOLD_5H) // Too large
                        .setLong(
                                "ic_dit_inactivity_idle_stable_power_threshold_ms",
                                LARGE_THRESHOLD_5H) // Too large
                        .build();
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_inactivity_idle_threshold_ms");
        mDesktopIdlenessTracker.processConstant(
                properties, "ic_dit_inactivity_idle_stable_power_threshold_ms");

        clearInvocations(mAlarmManager);
        setScreenState(false);
        // Should be bounded to MAX_THRESHOLD_4H
        verify(mAlarmManager)
                .setAndAllowWhileIdle(anyInt(),
                        eq(sElapsedRealtimeClock.millis() + MAX_THRESHOLD_4H), any());
    }
}
