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

import static android.text.format.DateUtils.HOUR_IN_MILLIS;
import static android.text.format.DateUtils.MINUTE_IN_MILLIS;

import static com.android.server.job.JobSchedulerService.sElapsedRealtimeClock;

import android.annotation.NonNull;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.DeviceConfig;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;

import com.android.server.AppSchedulingModuleThread;
import com.android.server.am.ActivityManagerService;
import com.android.server.job.JobSchedulerService;

import java.io.PrintWriter;

/** DesktopIdlenessTracker implementation for Android Desktop devices. */
public final class DesktopIdlenessTracker extends BroadcastReceiver implements IdlenessTracker {
    private static final String TAG = "JobScheduler.DesktopIdlenessTracker";
    private static final boolean DEBUG = JobSchedulerService.DEBUG;

    private static final String KEY_INACTIVITY_IDLE_THRESHOLD_MS =
            "ic_dit_inactivity_idle_threshold_ms";
    private static final String KEY_INACTIVITY_IDLE_STABLE_POWER_THRESHOLD_MS =
            "ic_dit_inactivity_idle_stable_power_threshold_ms";

    private volatile boolean mIdle;
    private boolean mScreenOn;
    private boolean mDreaming;
    private boolean mDeviceIdleMode;
    private boolean mIsCharging;
    private volatile boolean mIsStablePower;
    private boolean mBatteryNotLow;

    private Context mContext;
    private IdlenessListener mIdleListener;
    private AlarmManager mAlarmManager;
    private PowerManager mPowerManager;
    private PendingIntent mIdleAlarmIntent;

    private long mInactivityThresholdMs;
    private long mInactivityThresholdOnStablePowerMs;
    private long mInactiveSince;

    private static final long MIN_STABLE_WATTAGE_UW = 45_000_000;
    private static final String ACTION_IDLE_WAKEUP =
            "com.android.server.job.controllers.idle.ACTION_IDLE_WAKEUP";
    private static final IntentFilter BATTERY_CHANGED_FILTER =
            new IntentFilter(Intent.ACTION_BATTERY_CHANGED);

    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                handleBatteryChanged(intent);
            }
        }
    };

    private boolean mIsBatteryReceiverRegistered = false;

    public DesktopIdlenessTracker() {
        mIdle = false;
        mScreenOn = true;
        mDreaming = false;
    }

    @Override
    public boolean isIdle() {
        return mIdle;
    }

    public boolean isStablePower() {
        return mIsStablePower;
    }

    @Override
    public void startTracking(
            Context context, JobSchedulerService service, IdlenessListener listener) {
        mContext = context;
        mIdleListener = listener;
        mAlarmManager = context.getSystemService(AlarmManager.class);
        mPowerManager = context.getSystemService(PowerManager.class);

        mInactivityThresholdMs =
                context.getResources()
                        .getInteger(
                                com.android.internal.R.integer
                                        .config_jobSchedulerInactivityIdleThreshold);
        mInactivityThresholdOnStablePowerMs =
                context.getResources()
                        .getInteger(
                                com.android.internal.R.integer
                                        .config_jobSchedulerInactivityIdleThresholdOnStablePower);

        Intent alarmIntent = new Intent(ACTION_IDLE_WAKEUP).setPackage("android");
        mIdleAlarmIntent =
                PendingIntent.getBroadcast(
                        context,
                        0,
                        alarmIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_DREAMING_STARTED);
        filter.addAction(Intent.ACTION_DREAMING_STOPPED);
        filter.addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        filter.addAction(ActivityManagerService.ACTION_TRIGGER_IDLE);
        filter.addAction(ACTION_IDLE_WAKEUP);
        Intent batteryIntent =
                context.registerReceiver(
                        this,
                        filter,
                        null,
                        AppSchedulingModuleThread.getHandler(),
                        Context.RECEIVER_NOT_EXPORTED);

        mBatteryNotLow = service.isBatteryNotLow();
        mIsCharging = service.isBatteryCharging();
        if (batteryIntent != null) {
            mIsStablePower = calculateStablePower(batteryIntent);
        } else {
            mIsStablePower = mIsCharging && mBatteryNotLow;
        }

        if (mPowerManager != null) {
            mDeviceIdleMode = mPowerManager.isDeviceIdleMode();
        }

        updateIdleState();
    }

    @Override
    public void processConstant(@NonNull DeviceConfig.Properties properties, @NonNull String key) {
        switch (key) {
            case KEY_INACTIVITY_IDLE_THRESHOLD_MS:
                // Keep the threshold in the range [1 minute, 4 hours].
                mInactivityThresholdMs =
                        Math.max(
                                MINUTE_IN_MILLIS,
                                Math.min(
                                        4 * HOUR_IN_MILLIS,
                                        properties.getLong(key, mInactivityThresholdMs)));
                updateIdleState();
                break;
            case KEY_INACTIVITY_IDLE_STABLE_POWER_THRESHOLD_MS:
                // Keep the threshold in the range [1 minute, 4 hours].
                mInactivityThresholdOnStablePowerMs =
                        Math.max(
                                MINUTE_IN_MILLIS,
                                Math.min(
                                        4 * HOUR_IN_MILLIS,
                                        properties.getLong(
                                                key, mInactivityThresholdOnStablePowerMs)));
                updateIdleState();
                break;
        }
    }

    @Override
    public void onBatteryStateChanged(boolean isCharging, boolean isBatteryNotLow) {
        AppSchedulingModuleThread.getHandler()
                .post(
                        () -> {
                            if (mBatteryNotLow != isBatteryNotLow || mIsCharging != isCharging) {
                                mBatteryNotLow = isBatteryNotLow;
                                mIsCharging = isCharging;
                                updateStablePowerState(isCharging);
                                updateIdleState();
                            }
                        });
    }

    /**
     * Updates the stable power state based on charging status and wattage.
     *
     * Implements a latching mechanism: once stable power is reached, it stays true
     * until charging stops. This is designed to save power by avoiding continuous
     * monitoring of battery broadcasts. It also accounts for Power Delivery (PD)
     * behavior, where maximum power might not be negotiated immediately when plugged in.
     * We keep monitoring until stable power is achieved, and then we can stop monitoring.
     */
    private void updateStablePowerState(boolean isCharging) {
        if (isCharging) {
            final Intent intent = mContext.registerReceiver(null, BATTERY_CHANGED_FILTER);
            boolean isStableNow = calculateStablePower(intent);
            if (isStableNow) {
                mIsStablePower = true;
                unregisterBatteryReceiver();
            } else {
                registerBatteryReceiver();
            }
        } else {
            mIsStablePower = false;
            unregisterBatteryReceiver();
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        if (Intent.ACTION_SCREEN_ON.equals(action)) {
            mScreenOn = true;
        } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            mScreenOn = false;
        } else if (Intent.ACTION_DREAMING_STARTED.equals(action)) {
            mDreaming = true;
        } else if (Intent.ACTION_DREAMING_STOPPED.equals(action)) {
            mDreaming = false;
        } else if (PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED.equals(action)) {
            if (mPowerManager != null) {
                mDeviceIdleMode = mPowerManager.isDeviceIdleMode();
            }
        } else if (ActivityManagerService.ACTION_TRIGGER_IDLE.equals(action)) {
            mInactiveSince = sElapsedRealtimeClock.millis() - mInactivityThresholdMs;
        } else if (ACTION_IDLE_WAKEUP.equals(action)) {
            // Alarm fired
        }
        updateIdleState();
    }

    private void handleBatteryChanged(Intent intent) {
        boolean isStableNow = calculateStablePower(intent);
        if (isStableNow) {
            mIsStablePower = true;
            unregisterBatteryReceiver();
            updateIdleState();
        }
    }

    private void registerBatteryReceiver() {
        if (!mIsBatteryReceiverRegistered) {
            mContext.registerReceiver(mBatteryReceiver,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    null, AppSchedulingModuleThread.getHandler(), Context.RECEIVER_NOT_EXPORTED);
            mIsBatteryReceiverRegistered = true;
        }
    }

    private void unregisterBatteryReceiver() {
        if (mIsBatteryReceiverRegistered) {
            mContext.unregisterReceiver(mBatteryReceiver);
            mIsBatteryReceiverRegistered = false;
        }
    }

    private boolean calculateStablePower(Intent intent) {
        if (intent == null || !mIsCharging || !mBatteryNotLow) {
            return false;
        }
        final int currentUa = intent.getIntExtra(BatteryManager.EXTRA_MAX_CHARGING_CURRENT, -1);
        final int voltageUv = intent.getIntExtra(BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, -1);
        if (currentUa <= 0 || voltageUv <= 0) {
            return false; // Fallback
        }
        final long wattageUw = (long) currentUa * voltageUv / 1_000_000;
        return wattageUw >= MIN_STABLE_WATTAGE_UW;
    }

    private void updateIdleState() {
        boolean active =
                (mScreenOn && !mDreaming)
                        || !mBatteryNotLow;

        if (active) {
            mInactiveSince = 0;
            mAlarmManager.cancel(mIdleAlarmIntent);
            setIdle(false);
            return;
        }

        long now = sElapsedRealtimeClock.millis();
        if (mInactiveSince == 0) {
            mInactiveSince = now;
        }

        long threshold =
                mIsStablePower ? mInactivityThresholdOnStablePowerMs : mInactivityThresholdMs;
        long idleTime = mInactiveSince + threshold;

        if (now >= idleTime) {
            // Reached inactivity threshold
            boolean isIdle = true;
            if (!mIsCharging) {
                // On battery, only report isIdle = true during Doze maintenance windows (when
                // isDeviceIdleMode() is false)
                isIdle = !mDeviceIdleMode;
            }
            setIdle(isIdle);
        } else {
            // Schedule an alarm
            setIdle(false);
            // If mScreenOn is true here, it implies we are dreaming (active is false but
            // screen is on). No need to wake up the CPU since the device is already awake.
            int alarmType =
                    mScreenOn
                            ? AlarmManager.ELAPSED_REALTIME
                            : AlarmManager.ELAPSED_REALTIME_WAKEUP;
            if (!mIsCharging) {
                alarmType = AlarmManager.ELAPSED_REALTIME;
            }
            if (alarmType == AlarmManager.ELAPSED_REALTIME) {
                long windowLength = mInactivityThresholdMs;
                mAlarmManager.setWindow(alarmType, idleTime, windowLength, mIdleAlarmIntent);
            } else {
                mAlarmManager.setAndAllowWhileIdle(alarmType, idleTime, mIdleAlarmIntent);
            }
        }
    }

    private void setIdle(boolean isIdle) {
        if (mIdle != isIdle) {
            if (DEBUG) {
                Slog.v(
                        TAG,
                        "updateIdleState: "
                                + mIdle
                                + " -> "
                                + isIdle
                                + " (screenOn="
                                + mScreenOn
                                + " dreaming="
                                + mDreaming
                                + " stablePower="
                                + mIsStablePower
                                + " deviceIdle="
                                + mDeviceIdleMode
                                + ")");
            }
            mIdle = isIdle;
            if (mIdleListener != null) {
                mIdleListener.reportNewIdleState(mIdle);
            }
        }
    }

    @Override
    public void dump(PrintWriter pw) {
        pw.println("  DesktopIdlenessTracker:");
        pw.print("    mIdle: ");
        pw.println(mIdle);
        pw.print("    mScreenOn: ");
        pw.println(mScreenOn);
        pw.print("    mDreaming: ");
        pw.println(mDreaming);
        pw.print("    mDeviceIdleMode: ");
        pw.println(mDeviceIdleMode);
        pw.print("    mIsStablePower: ");
        pw.println(mIsStablePower);
        pw.print("    mBatteryNotLow: ");
        pw.println(mBatteryNotLow);
    }

    @Override
    public void dump(ProtoOutputStream proto, long fieldId) {}

    @Override
    public void dumpConstants(IndentingPrintWriter pw) {
        pw.println("  DesktopIdlenessTracker Constants:");
        pw.print("    MIN_STABLE_WATTAGE_UW: ");
        pw.println(MIN_STABLE_WATTAGE_UW);
        pw.print("    mInactivityThresholdMs: ");
        pw.println(mInactivityThresholdMs);
        pw.print("    mInactivityThresholdOnStablePowerMs: ");
        pw.println(mInactivityThresholdOnStablePowerMs);
    }
}
