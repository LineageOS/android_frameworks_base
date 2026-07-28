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
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.view.Display;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class DesktopIdlenessTrackerTest {
    private static final long DEFAULT_INACTIVITY_THRESHOLD_60S = 60000L;
    private static final long DEFAULT_WINDOW_SLOP_60S = 60000L;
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
    private static final long UPDATED_WEAK_POWER_THRESHOLD_2M = 120000L;
    private static final long UPDATED_STABLE_POWER_THRESHOLD_3M = 180000L;
    private static final long UPDATED_WINDOW_SLOP_3M = 180000L;
    private static final long SMALL_THRESHOLD_10S = 10000L;
    private static final long LARGE_THRESHOLD_5H = 18000000L;
    private static final int EXTERNAL_DISPLAY_1 = 1;
    private static final long TEST_TIMEOUT_1S = 1000L;

    private DesktopIdlenessTracker mDesktopIdlenessTracker;
    private BroadcastReceiver mBroadcastReceiver;
    private AudioManager.AudioPlaybackCallback mAudioCallback;
    private DisplayManager.DisplayListener mDisplayListener;
    private UiModeManager.OnProjectionStateChangedListener mProjectionListener;

    private MockitoSession mMockingSession;
    @Mock private Context mContext;
    @Mock private JobSchedulerService mJobSchedulerService;
    @Mock private PowerManager mPowerManager;
    @Mock private Resources mResources;
    @Mock private IdlenessListener mIdleListener;
    @Mock private AudioManager mAudioManager;
    @Mock private DisplayManager mDisplayManager;
    @Mock private UiModeManager mUiModeManager;
    @Mock private AlarmManager mAlarmManager;
    @Mock private PendingIntent mMockPendingIntent;
    @Mock private Display mMockDefaultDisplay;
    @Mock private Display mMockExternalDisplay;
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
        when(mContext.getSystemService(Context.DISPLAY_SERVICE)).thenReturn(mDisplayManager);
        when(mContext.getSystemService(eq(DisplayManager.class))).thenReturn(mDisplayManager);
        when(mContext.getSystemService(Context.AUDIO_SERVICE)).thenReturn(mAudioManager);
        when(mContext.getSystemService(eq(AudioManager.class))).thenReturn(mAudioManager);
        when(mContext.getSystemService(Context.POWER_SERVICE)).thenReturn(mPowerManager);
        when(mContext.getSystemService(eq(PowerManager.class))).thenReturn(mPowerManager);
        when(mContext.getSystemService(Context.UI_MODE_SERVICE)).thenReturn(mUiModeManager);
        when(mContext.getSystemService(eq(UiModeManager.class))).thenReturn(mUiModeManager);
        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getUser()).thenReturn(UserHandle.SYSTEM);
        doReturn(mPowerManager).when(() -> LocalServices.getService(PowerManager.class));

        doReturn(mMockPendingIntent)
                .when(() -> PendingIntent.getBroadcast(any(), anyInt(), any(), anyInt()));

        // Set threshold to 1 min so we can test alarm scheduling
        when(mResources.getInteger(
                        com.android.internal.R.integer.config_jobSchedulerInactivityIdleThreshold))
                .thenReturn((int) WEAK_POWER_THRESHOLD_31M);
        when(mResources.getInteger(
                        com.android.internal.R.integer
                                .config_jobSchedulerIdleWindowSlop))
                .thenReturn((int) DEFAULT_WINDOW_SLOP_60S);
        when(mResources.getInteger(
                        com.android.internal.R.integer
                                .config_jobSchedulerInactivityIdleThresholdOnStablePower))
                .thenReturn((int) STABLE_POWER_THRESHOLD_21M);

        when(mMockDefaultDisplay.getDisplayId()).thenReturn(Display.DEFAULT_DISPLAY);
        when(mMockDefaultDisplay.getType()).thenReturn(Display.TYPE_INTERNAL);
        when(mMockExternalDisplay.getDisplayId()).thenReturn(1);
        when(mMockExternalDisplay.getType()).thenReturn(Display.TYPE_EXTERNAL);
        when(mMockExternalDisplay.getState()).thenReturn(Display.STATE_ON);
        when(mDisplayManager.getDisplays()).thenReturn(new Display[] {mMockDefaultDisplay});
        when(mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY)).thenReturn(mMockDefaultDisplay);
        when(mDisplayManager.getDisplay(EXTERNAL_DISPLAY_1)).thenReturn(mMockExternalDisplay);
        // Default NOT in maintenance window
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(true);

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
        ArgumentCaptor<AudioManager.AudioPlaybackCallback> audioCallbackCaptor =
                ArgumentCaptor.forClass(AudioManager.AudioPlaybackCallback.class);
        ArgumentCaptor<DisplayManager.DisplayListener> displayListenerCaptor =
                ArgumentCaptor.forClass(DisplayManager.DisplayListener.class);

        mDesktopIdlenessTracker.startTracking(mContext, mJobSchedulerService, mIdleListener);

        verify(mContext, atLeastOnce())
                .registerReceiver(broadcastReceiverCaptor.capture(), any(), any(), any(), anyInt());
        // The first receiver registered is the main receiver for screen and dream events.
        mBroadcastReceiver = broadcastReceiverCaptor.getValue();

        verify(mAudioManager).registerAudioPlaybackCallback(audioCallbackCaptor.capture(), any());
        mAudioCallback = audioCallbackCaptor.getValue();

        verify(mDisplayManager).registerDisplayListener(displayListenerCaptor.capture(), any());
        mDisplayListener = displayListenerCaptor.getValue();

        ArgumentCaptor<UiModeManager.OnProjectionStateChangedListener> projectionListenerCaptor =
                ArgumentCaptor.forClass(UiModeManager.OnProjectionStateChangedListener.class);
        verify(mUiModeManager).addOnProjectionStateChangedListener(
                anyInt(), any(), projectionListenerCaptor.capture());
        mProjectionListener = projectionListenerCaptor.getValue();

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

    private void setDockState(boolean idle) {
        Intent intent = new Intent(idle ? Intent.ACTION_DOCK_IDLE : Intent.ACTION_DOCK_ACTIVE);
        mBroadcastReceiver.onReceive(mContext, intent);
    }

    private void triggerAlarm(boolean isStablePower) {
        long thresholdMs = isStablePower ? STABLE_POWER_THRESHOLD_21M : WEAK_POWER_THRESHOLD_31M;
        advanceElapsedClock(thresholdMs + 1);
        Intent intent = new Intent("com.android.server.job.controllers.idle.ACTION_IDLE_WAKEUP");
        mBroadcastReceiver.onReceive(mContext, intent);
    }

    private void enterMaintenanceWindow() {
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(false);
        Intent idleModeIntent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        mBroadcastReceiver.onReceive(mContext, idleModeIntent);
    }

    private void exitMaintenanceWindow() {
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        when(mPowerManager.isInteractive()).thenReturn(true);
        Intent idleModeIntent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        mBroadcastReceiver.onReceive(mContext, idleModeIntent);
    }

    private void setBatteryState(
            int currentUa, int voltageMv, boolean charging, boolean batteryLow) {
        Intent intent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        intent.putExtra(
                BatteryManager.EXTRA_STATUS,
                charging
                        ? BatteryManager.BATTERY_STATUS_CHARGING
                        : BatteryManager.BATTERY_STATUS_DISCHARGING);
        intent.putExtra(
                BatteryManager.EXTRA_PLUGGED,
                charging ? BatteryManager.BATTERY_PLUGGED_USB : 0);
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

        List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        List<IntentFilter> filters = filterCaptor.getAllValues();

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

        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testStablePowerMaintainedWhenBatteryFullNotCharging() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // 1. Initially plugged into 50W (5A * 10V) charger and charging
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);

        // 2. Battery reaches 100% full: status becomes NOT_CHARGING (charging=false),
        // but still plugged into 50W charger (plugged != 0).
        Intent fullBatteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_NOT_CHARGING);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_CURRENT, STABLE_CURRENT_5A);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, STABLE_VOLTAGE_10V);
        fullBatteryIntent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);

        doReturn(fullBatteryIntent).when(mContext).registerReceiver(any(), any());
        mDesktopIdlenessTracker.onBatteryStateChanged(false, true);

        // 3. Screen off -> should schedule wakeup alarm because device is on stable power
        setScreenState(false);
        verify(mAlarmManager)
                .setAndAllowWhileIdle(
                        eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + STABLE_POWER_THRESHOLD_21M),
                        any());

        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testUnplugAfterBatteryFullResetsStablePower() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // 1. Initially plugged into 50W charger and charging
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);
        assertTrue(mDesktopIdlenessTracker.isStablePower());

        // 2. Battery reaches 100% full: status becomes NOT_CHARGING (charging=false), plugged != 0
        Intent fullBatteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_NOT_CHARGING);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_CURRENT, STABLE_CURRENT_5A);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, STABLE_VOLTAGE_10V);
        fullBatteryIntent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);

        doReturn(fullBatteryIntent).when(mContext).registerReceiver(any(), any());
        mDesktopIdlenessTracker.onBatteryStateChanged(false, true);
        assertTrue(mDesktopIdlenessTracker.isStablePower());

        // 3. Unplug cable -> ACTION_POWER_DISCONNECTED
        Intent unpluggedIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        unpluggedIntent.putExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        unpluggedIntent.putExtra(BatteryManager.EXTRA_PLUGGED, 0);
        unpluggedIntent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);
        doReturn(unpluggedIntent).when(mContext).registerReceiver(any(), any());

        Intent powerDisconnectedIntent = new Intent(Intent.ACTION_POWER_DISCONNECTED);
        mBroadcastReceiver.onReceive(mContext, powerDisconnectedIntent);

        assertFalse(mDesktopIdlenessTracker.isStablePower());
    }

    @Test
    public void testWeakPowerMaintainedWhenBatteryFullNotCharging() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // 1. Initially plugged into weak charger (7.5W)
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);
        assertFalse(mDesktopIdlenessTracker.isStablePower());

        // 2. Battery reaches 100% full: status becomes NOT_CHARGING (charging=false), plugged != 0
        Intent fullBatteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_NOT_CHARGING);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_CURRENT, WEAK_CURRENT_1_5A);
        fullBatteryIntent.putExtra(
                BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, WEAK_VOLTAGE_5V);
        fullBatteryIntent.putExtra(BatteryManager.EXTRA_BATTERY_LOW, false);

        doReturn(fullBatteryIntent).when(mContext).registerReceiver(any(), any());
        mDesktopIdlenessTracker.onBatteryStateChanged(false, true);

        // 3. Screen off -> should schedule wakeup alarm using weak power threshold (31M)
        clearInvocations(mAlarmManager);
        setScreenState(false);
        verify(mAlarmManager)
                .setAndAllowWhileIdle(
                        eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + WEAK_POWER_THRESHOLD_31M),
                        any());

        triggerAlarm(false);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testDreamingStateInteractive() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Screen is technically ON, but we are dreaming
        setScreenState(true);
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W

        Intent dreamIntent = new Intent(Intent.ACTION_DREAMING_STARTED);
        mBroadcastReceiver.onReceive(mContext, dreamIntent);

        assertFalse(mDesktopIdlenessTracker.isIdle()); // Waits for alarm

        verify(mAlarmManager)
                .setWindow(
                        eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + STABLE_POWER_THRESHOLD_21M),
                        eq(DEFAULT_WINDOW_SLOP_60S),
                        eq("JS idleness"),
                        any(),
                        any(AlarmManager.OnAlarmListener.class));

        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // Stop dreaming while interactive -> should exit idle
        when(mPowerManager.isInteractive()).thenReturn(true);
        Intent stopDreamIntent = new Intent(Intent.ACTION_DREAMING_STOPPED);
        mBroadcastReceiver.onReceive(mContext, stopDreamIntent);
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testDreamingStateNonInteractive() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        setScreenState(true);
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W

        Intent dreamIntent = new Intent(Intent.ACTION_DREAMING_STARTED);
        mBroadcastReceiver.onReceive(mContext, dreamIntent);

        assertFalse(mDesktopIdlenessTracker.isIdle()); // Waits for alarm
        triggerAlarm(true);
        // Stop dreaming while non-interactive (e.g. device going to sleep).
        // Should ignore the intent and stay idle to prevent exiting idle state
        // when the device is trying to sleep.
        when(mPowerManager.isInteractive()).thenReturn(false);
        Intent stopDreamIntent = new Intent(Intent.ACTION_DREAMING_STOPPED);
        mBroadcastReceiver.onReceive(mContext, stopDreamIntent);

        // Should stay idle
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testScreenOnExitsIdleAndCancelsAlarm() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        clearInvocations(mAlarmManager);

        // Screen turns on -> should exit idle and cancel alarm
        setScreenState(true);
        verify(mAlarmManager).cancel(eq(mMockPendingIntent));
        verify(mAlarmManager).cancel(any(AlarmManager.OnAlarmListener.class));
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testAlarmOnBatteryInMaintenanceWindow() {
        exitMaintenanceWindow();
        setBatteryState(0, 0, false, false); // On battery, not low
        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        enterMaintenanceWindow();
        // During maintenance window, opportunistic idle is TRUE
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(true);

        // Verify no alarm was scheduled
        verify(mAlarmManager, never()).setAndAllowWhileIdle(anyInt(), anyLong(), any());

        exitMaintenanceWindow();
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(false);

        // Screen on -> not idle
        setScreenState(true);
        assertFalse(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testMaintenanceWindowWhileScreenOnDoesNotTriggerIdle() {
        setBatteryState(0, 0, false, false); // On battery, not low
        setScreenState(true);

        enterMaintenanceWindow();

        // Should NOT be idle because screen is ON
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, never()).reportNewIdleState(true);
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

    @Test
    public void testNoAlarmOnBatteryInNonMaintenanceMode() {
        setBatteryState(0, 0, false, false); // On battery, not low
        exitMaintenanceWindow();

        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Should not schedule alarm
        verify(mAlarmManager, never())
                .setAndAllowWhileIdle(anyInt(), anyLong(), any());
    }

    // --- Display Tests ---

    @Test
    public void testDefaultDisplayEventDoesNotPreventIdle() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        clearInvocations(mIdleListener);

        // Default display "added" or "changed"
        mDisplayListener.onDisplayAdded(Display.DEFAULT_DISPLAY);

        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, never()).reportNewIdleState(false);
    }

    @Test
    public void testExternalDisplayEventsAffectIdleState() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        clearInvocations(mAlarmManager);

        // External display added
        when(mDisplayManager.getDisplays())
                .thenReturn(new Display[] {mMockDefaultDisplay, mMockExternalDisplay});
        mDisplayListener.onDisplayAdded(EXTERNAL_DISPLAY_1);
        verify(mAlarmManager).cancel(eq(mMockPendingIntent));

        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(false);

        // External display removed
        when(mDisplayManager.getDisplays()).thenReturn(new Display[] {mMockDefaultDisplay});
        mDisplayListener.onDisplayRemoved(EXTERNAL_DISPLAY_1);

        triggerAlarm(true); // After removing external display, we wait for alarm again
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testMultipleExternalDisplays() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        Display mockExternalDisplay2 = mock(Display.class);
        when(mockExternalDisplay2.getDisplayId()).thenReturn(2);
        when(mockExternalDisplay2.getType()).thenReturn(Display.TYPE_EXTERNAL);
        when(mockExternalDisplay2.getState()).thenReturn(Display.STATE_ON);
        when(mDisplayManager.getDisplay(2)).thenReturn(mockExternalDisplay2);

        // Add Display 1
        when(mDisplayManager.getDisplays())
                .thenReturn(new Display[] {mMockDefaultDisplay, mMockExternalDisplay});
        mDisplayListener.onDisplayAdded(EXTERNAL_DISPLAY_1);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Add Display 2
        when(mDisplayManager.getDisplays())
                .thenReturn(new Display[] {
                        mMockDefaultDisplay, mMockExternalDisplay, mockExternalDisplay2
                });
        mDisplayListener.onDisplayAdded(2);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Remove Display 1 -> Should still be active because Display 2 is still on
        when(mDisplayManager.getDisplays())
                .thenReturn(new Display[] {mMockDefaultDisplay, mockExternalDisplay2});
        mDisplayListener.onDisplayRemoved(EXTERNAL_DISPLAY_1);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Remove Display 2 -> Should wait for alarm again
        when(mDisplayManager.getDisplays()).thenReturn(new Display[] {mMockDefaultDisplay});
        mDisplayListener.onDisplayRemoved(2);
        assertFalse(mDesktopIdlenessTracker.isIdle());
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testExternalDisplayOffDoesNotPreventIdle() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);

        // External display added but it is OFF
        when(mDisplayManager.getDisplays())
                .thenReturn(new Display[] {mMockDefaultDisplay, mMockExternalDisplay});
        when(mMockExternalDisplay.getState()).thenReturn(Display.STATE_OFF);
        mDisplayListener.onDisplayAdded(EXTERNAL_DISPLAY_1);

        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    // --- Audio Tests ---

    @Test
    public void testAudioPlaybackPreventsIdle() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        clearInvocations(mAlarmManager);

        // Audible audio starts
        AudioPlaybackConfiguration mockConfig = mock(AudioPlaybackConfiguration.class);
        AudioAttributes mockAttributes = mock(AudioAttributes.class);
        when(mockConfig.isActive()).thenReturn(true);
        when(mockConfig.isMuted()).thenReturn(false);
        when(mockConfig.getAudioAttributes()).thenReturn(mockAttributes);
        when(mockAttributes.getUsage()).thenReturn(AudioAttributes.USAGE_MEDIA);

        List<AudioPlaybackConfiguration> configs = new ArrayList<>();
        configs.add(mockConfig);

        mAudioCallback.onPlaybackConfigChanged(configs);
        verify(mAlarmManager).cancel(eq(mMockPendingIntent));
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(false);
    }

    @Test
    public void testMutedAudioPlaybackDoesNotPreventIdle() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);

        // Muted audio starts
        AudioPlaybackConfiguration mockConfig = mock(AudioPlaybackConfiguration.class);
        AudioAttributes mockAttributes = mock(AudioAttributes.class);
        when(mockConfig.isActive()).thenReturn(true);
        when(mockConfig.isMuted()).thenReturn(true);
        when(mockConfig.getAudioAttributes()).thenReturn(mockAttributes);
        when(mockAttributes.getUsage()).thenReturn(AudioAttributes.USAGE_MEDIA);

        List<AudioPlaybackConfiguration> configs = new ArrayList<>();
        configs.add(mockConfig);

        mAudioCallback.onPlaybackConfigChanged(configs);

        // Should still wait for alarm
        assertFalse(mDesktopIdlenessTracker.isIdle());

        triggerAlarm(true);
        // Should become idle because audio is muted
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testAudioPlaybackTransitions() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // Start muted audio -> Verify not blocking idle
        AudioPlaybackConfiguration mockConfig = mock(AudioPlaybackConfiguration.class);
        AudioAttributes mockAttributes = mock(AudioAttributes.class);
        when(mockConfig.isActive()).thenReturn(true);
        when(mockConfig.isMuted()).thenReturn(true);
        when(mockConfig.getAudioAttributes()).thenReturn(mockAttributes);
        when(mockAttributes.getUsage()).thenReturn(AudioAttributes.USAGE_MEDIA);

        List<AudioPlaybackConfiguration> configs = new ArrayList<>();
        configs.add(mockConfig);

        mAudioCallback.onPlaybackConfigChanged(configs);
        assertTrue(mDesktopIdlenessTracker.isIdle()); // Still idle because muted

        // Unmute audio -> Verify blocks idle immediately
        when(mockConfig.isMuted()).thenReturn(false);
        mAudioCallback.onPlaybackConfigChanged(configs);
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(false);

        // Stop audio -> Verify waiting for alarm again
        when(mockConfig.isActive()).thenReturn(false);
        mAudioCallback.onPlaybackConfigChanged(configs);

        assertFalse(mDesktopIdlenessTracker.isIdle()); // Waits for alarm
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    // --- Battery & Power Tests ---

    @Test
    public void testLowBatteryPreventsIdle() {
        setScreenState(false);
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, true); // 50W, but battery LOW

        // Even if we trigger alarm, it should NOT be idle because low battery should count as
        // "active"
        triggerAlarm(true);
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
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S))
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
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
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S))
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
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
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S))
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + WEAK_POWER_THRESHOLD_31M), any());
    }

    @Test
    public void testTransitionFromStablePowerToBattery() {
        exitMaintenanceWindow();
        setScreenState(false);
        // First set to stable power
        setBatteryState(STABLE_CURRENT_5A, MIN_STABLE_VOLTAGE_15V, true, false); // 75W
        verify(mAlarmManager, timeout(TEST_TIMEOUT_1S).atLeastOnce())
                .setAndAllowWhileIdle(
                eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                eq(sElapsedRealtimeClock.millis() + STABLE_POWER_THRESHOLD_21M),
                any());

        clearInvocations(mAlarmManager);

        setBatteryState(0, 0, false, false); // On battery, not low

        // Should cancel alarm and not schedule new one
        verify(mAlarmManager).cancel(any(PendingIntent.class));
        verify(mAlarmManager).cancel(any(AlarmManager.OnAlarmListener.class));
        verify(mAlarmManager, never())
                .setAndAllowWhileIdle(anyInt(), anyLong(), any());
    }

    @Test
    public void testWeakPowerTriggersIdleOnAlarm() {
        setScreenState(false);
        // Weak power (7.5W) -> Not stable power, but IS charging
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false);

        // It's weak power, so it should schedule an alarm!
        verify(mAlarmManager)
                .setAndAllowWhileIdle(
                        eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + WEAK_POWER_THRESHOLD_31M),
                        any());

        // Should not be idle before alarm
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // On weak power, immediately report idle when the alarm fires
        triggerAlarm(false);
        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(true);
    }

    @Test
    public void testThresholdSwitchOnPowerTransition() {
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false); // 7.5W
        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());

        // Weak power threshold is 31 min. Advance clock by 25 minutes.
        advanceElapsedClock(Duration.ofMinutes(25).toMillis());
        // Trigger update to evaluate new time
        setScreenState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle()); // Still not idle

        // Switch to Stable Power (45W+). Threshold drops to 21 min.
        // 25 minutes > 21 minutes, so it should become idle immediately.
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W

        assertTrue(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener).reportNewIdleState(true);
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
        triggerAlarm(true);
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
    public void testProcessConstantStablePower() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false); // 50W
        setScreenState(true); // Ensure not inactive

        // Update thresholds via processConstant
        DeviceConfig.Properties properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_stable_power_threshold_ms",
                                UPDATED_STABLE_POWER_THRESHOLD_3M)
                        .build();
        mDesktopIdlenessTracker.processConstant(properties,
                "ic_dit_inactivity_idle_stable_power_threshold_ms");

        // Verify thresholds are updated by checking alarm scheduling
        // For stable power (current state), it should use UPDATED_STABLE_POWER_THRESHOLD_3M
        clearInvocations(mAlarmManager);
        setScreenState(false); // Should set mInactiveSince to now
        verify(mAlarmManager)
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + UPDATED_STABLE_POWER_THRESHOLD_3M),
                        any());
    }

    @Test
    public void testProcessConstantWeakPowerAndWindowSlop() {
        setBatteryState(WEAK_CURRENT_1_5A, WEAK_VOLTAGE_5V, true, false); // 7.5W
        setScreenState(true);

        // Update thresholds via processConstant
        DeviceConfig.Properties properties =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER)
                        .setLong("ic_dit_inactivity_idle_threshold_ms",
                                UPDATED_WEAK_POWER_THRESHOLD_2M)
                        .setLong("ic_dit_idle_window_slop_ms", UPDATED_WINDOW_SLOP_3M)
                        .build();
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_inactivity_idle_threshold_ms");
        mDesktopIdlenessTracker.processConstant(properties, "ic_dit_idle_window_slop_ms");

        clearInvocations(mAlarmManager);
        Intent dreamIntent = new Intent(Intent.ACTION_DREAMING_STARTED);
        mBroadcastReceiver.onReceive(mContext, dreamIntent);
        verify(mAlarmManager).setWindow(
                eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                eq(sElapsedRealtimeClock.millis() + UPDATED_WEAK_POWER_THRESHOLD_2M),
                eq(UPDATED_WINDOW_SLOP_3M),
                eq("JS idleness"),
                any(),
                any(AlarmManager.OnAlarmListener.class));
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
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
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
                .setAndAllowWhileIdle(eq(AlarmManager.ELAPSED_REALTIME_WAKEUP),
                        eq(sElapsedRealtimeClock.millis() + MAX_THRESHOLD_4H), any());
    }

    @Test
    public void testAutomotiveProjectionPreventsIdle() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // When automotive projection becomes active, device should exit idle.
        mProjectionListener.onProjectionStateChanged(
                UiModeManager.PROJECTION_TYPE_AUTOMOTIVE, Set.of("com.android.projection"));
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(false);

        // When projection ends, and conditions for idle still met,
        // it should transition back to idle upon alarm.
        mProjectionListener.onProjectionStateChanged(
                UiModeManager.PROJECTION_TYPE_NONE, Set.of());
        assertFalse(mDesktopIdlenessTracker.isIdle());
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }

    @Test
    public void testDockIdle() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);
        setScreenState(true);
        // When a device is placed into a dock (e.g., bedside charging dock or desk stand),
        // it may enter an ambient "Dock Idle" state (Intent.ACTION_DOCK_IDLE).
        // Even though the screen stays on (`mScreenOn` is true) to display a clock or
        // photo frame, the user is not actively interacting with the device.
        // Therefore, `mDockIdle` allows JobScheduler to transition into idle mode upon alarm.
        setDockState(true);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // When the user touches the screen or picks up the device (ACTION_DOCK_ACTIVE),
        // the device exits dock idle mode and immediately stops background idle jobs.
        setDockState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(false);
    }

    @Test
    public void testDockActiveDuringNonInteractiveScreenOn() {
        assertFalse(mDesktopIdlenessTracker.isIdle());

        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);
        setScreenState(true);

        // Simulate AOD: Screen is ON, but device is non-interactive
        when(mPowerManager.isInteractive()).thenReturn(false);

        // Put device into dock idle state
        setDockState(true);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // ACTION_DOCK_ACTIVE should clear the idle state
        // even if the device is non-interactive (AOD).
        setDockState(false);
        assertFalse(mDesktopIdlenessTracker.isIdle());
        verify(mIdleListener, atLeastOnce()).reportNewIdleState(false);
    }

    @Test
    public void testDockStateDuringScreenOff() {
        setBatteryState(STABLE_CURRENT_5A, STABLE_VOLTAGE_10V, true, false);
        setScreenState(false);
        triggerAlarm(true);
        assertTrue(mDesktopIdlenessTracker.isIdle());

        // ACTION_DOCK_ACTIVE should be ignored while screen is off.
        setDockState(false);
        assertTrue(mDesktopIdlenessTracker.isIdle());
    }
}
