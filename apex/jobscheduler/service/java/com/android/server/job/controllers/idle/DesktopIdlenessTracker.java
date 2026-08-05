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

import static android.media.AudioAttributes.USAGE_MEDIA;
import static android.text.format.DateUtils.HOUR_IN_MILLIS;
import static android.text.format.DateUtils.MINUTE_IN_MILLIS;

import static com.android.server.job.JobSchedulerService.sElapsedRealtimeClock;

import android.annotation.NonNull;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.DeviceConfig;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;
import android.view.Display;

import com.android.server.AppSchedulingModuleThread;
import com.android.server.am.ActivityManagerService;
import com.android.server.job.JobSchedulerService;

import java.io.PrintWriter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** DesktopIdlenessTracker implementation for Android Desktop devices. */
public final class DesktopIdlenessTracker extends BroadcastReceiver implements IdlenessTracker {
    private static final String TAG = "JobScheduler.DesktopIdlenessTracker";
    private static final boolean DEBUG = JobSchedulerService.DEBUG;

    private static final String KEY_INACTIVITY_IDLE_THRESHOLD_MS =
            "ic_dit_inactivity_idle_threshold_ms";
    private static final String KEY_INACTIVITY_IDLE_STABLE_POWER_THRESHOLD_MS =
            "ic_dit_inactivity_idle_stable_power_threshold_ms";
    private static final String KEY_IDLE_WINDOW_SLOP_MS =
            "ic_dit_idle_window_slop_ms";

    private volatile boolean mIdle;
    private boolean mScreenOn;
    private boolean mDreaming;
    private boolean mInMaintenance;
    private boolean mIsCharging;
    private volatile boolean mIsStablePower;
    private boolean mIsAudibleMediaPlaying;
    private boolean mHasExternalDisplay;
    private boolean mBatteryNotLow;
    // True when automotive or system projection is active (e.g., Android Auto / wireless
    // projection). While projection is active, the user is interacting with the device via an
    // external display/head unit, so we prevent entering idle mode.
    private boolean mProjectionActive;
    // True when the device is docked in ambient/screen-saver mode (Intent.ACTION_DOCK_IDLE).
    // Even if the display stays on (`mScreenOn` is true) to show a desk clock or photo frame,
    // the user is not actively interacting, allowing JobScheduler to run idle maintenance.
    private boolean mDockIdle;
    private final Set<Integer> mActiveExternalDisplays = new HashSet<>();

    private Context mContext;
    private IdlenessListener mIdleListener;
    private AlarmManager mAlarmManager;
    private DisplayManager mDisplayManager;
    private PowerManager mPowerManager;
    private DeviceStateManager mDeviceStateManager;
    private PendingIntent mIdleAlarmIntent;
    private boolean mLidClosed;

    private long mInactivityThresholdMs;
    private long mInactivityThresholdOnStablePowerMs;
    private long mIdleWindowSlop;
    private long mInactiveSince;

    private static final long MIN_STABLE_WATTAGE_UW = 45_000_000;
    private static final String ACTION_IDLE_WAKEUP =
            "com.android.server.job.controllers.idle.ACTION_IDLE_WAKEUP";
    private static final IntentFilter BATTERY_CHANGED_FILTER =
            new IntentFilter(Intent.ACTION_BATTERY_CHANGED);

    private final DeviceStateManager.DeviceStateCallback mDeviceStateCallback =
            new DeviceStateManager.DeviceStateCallback() {
                @Override
                public void onDeviceStateChanged(@NonNull DeviceState state) {
                    boolean lidClosed = state.hasProperty(
                            DeviceState.PROPERTY_LAPTOP_HARDWARE_CONFIGURATION_LID_CLOSED);
                    updateDeviceState(lidClosed);
                }
            };

    private final AlarmManager.OnAlarmListener mIdleAlarmListener = () -> {
        AppSchedulingModuleThread.getHandler().post(this::updateIdleState);
    };

    private final UiModeManager.OnProjectionStateChangedListener mOnProjectionStateChangedListener =
            this::onProjectionStateChanged;


    private final AudioManager.AudioPlaybackCallback mAudioPlaybackCallback =
            new AudioManager.AudioPlaybackCallback() {
                @Override
                public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    boolean isAudibleMediaPlaying = false;
                    for (AudioPlaybackConfiguration config : configs) {
                        if (config.isActive()
                                && !config.isMuted()
                                && config.getAudioAttributes().getUsage() == USAGE_MEDIA) {
                            isAudibleMediaPlaying = true;
                            break;
                        }
                    }
                    if (mIsAudibleMediaPlaying != isAudibleMediaPlaying) {
                        mIsAudibleMediaPlaying = isAudibleMediaPlaying;
                        updateIdleState();
                    }
                }
            };

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    Display display = mDisplayManager.getDisplay(displayId);
                    if (display != null) {
                        boolean isExternalOn = display.getType() != Display.TYPE_INTERNAL
                                && display.getState() == Display.STATE_ON;
                        updateExternalDisplayState(displayId, isExternalOn);
                    } else {
                        Slog.w(TAG, "onDisplayAdded: display is null for id " + displayId);
                    }
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    updateExternalDisplayState(displayId, false);
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    Display display = mDisplayManager.getDisplay(displayId);
                    if (display != null) {
                        boolean isExternalOn = display.getType() != Display.TYPE_INTERNAL
                                && display.getState() == Display.STATE_ON;
                        updateExternalDisplayState(displayId, isExternalOn);
                    } else {
                        Slog.w(TAG, "onDisplayChanged: display is null for id " + displayId);
                    }
                }
            };

    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                handleBatteryChanged(intent);
            }
        }
    };

    private void updateDeviceState(boolean lidClosed) {
        if (mLidClosed != lidClosed) {
            mLidClosed = lidClosed;
            updateIdleState();
        }
    }

    private boolean mIsBatteryReceiverRegistered = false;

    private void updateExternalDisplayState(int displayId, boolean isExternalOn) {
        if (isExternalOn) {
            mActiveExternalDisplays.add(displayId);
        } else {
            mActiveExternalDisplays.remove(displayId);
        }

        boolean hasExternalDisplay = !mActiveExternalDisplays.isEmpty();
        if (mHasExternalDisplay != hasExternalDisplay) {
            mHasExternalDisplay = hasExternalDisplay;
            updateIdleState();
        }
    }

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
        mDisplayManager = context.getSystemService(DisplayManager.class);
        mPowerManager = context.getSystemService(PowerManager.class);
        mDeviceStateManager = context.getSystemService(DeviceStateManager.class);

        if (mDeviceStateManager != null) {
            mDeviceStateManager.registerCallback(
                    AppSchedulingModuleThread.getExecutor(), mDeviceStateCallback);
        }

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

        mIdleWindowSlop =
                context.getResources()
                        .getInteger(
                                com.android.internal.R.integer.config_jobSchedulerIdleWindowSlop);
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
        filter.addAction(Intent.ACTION_DOCK_IDLE);
        filter.addAction(Intent.ACTION_DOCK_ACTIVE);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        context.registerReceiver(
                this,
                filter,
                null,
                AppSchedulingModuleThread.getHandler(),
                Context.RECEIVER_NOT_EXPORTED);

        mDockIdle = false;
        Intent dockIntent = context.registerReceiver(
                null, new IntentFilter(Intent.ACTION_DOCK_EVENT));
        if (dockIntent != null) {
            int dockState = dockIntent.getIntExtra(
                    Intent.EXTRA_DOCK_STATE, Intent.EXTRA_DOCK_STATE_UNDOCKED);
            if (dockState != Intent.EXTRA_DOCK_STATE_UNDOCKED) {
                // If already docked at startup, infer the idle state based on power interactivity
                mDockIdle = mPowerManager != null && !mPowerManager.isInteractive();
            }
        }

        final AudioManager audioManager = context.getSystemService(AudioManager.class);
        if (audioManager != null) {
            audioManager.registerAudioPlaybackCallback(
                    mAudioPlaybackCallback, AppSchedulingModuleThread.getHandler());
        }

        if (mDisplayManager != null) {
            mDisplayManager.registerDisplayListener(
                    mDisplayListener, AppSchedulingModuleThread.getHandler());

            // Initialize external display state
            for (Display display : mDisplayManager.getDisplays()) {
                if (display.getType() != Display.TYPE_INTERNAL
                        && display.getState() == Display.STATE_ON) {
                    mActiveExternalDisplays.add(display.getDisplayId());
                }
            }
            mHasExternalDisplay = !mActiveExternalDisplays.isEmpty();
        }

        final UiModeManager uiModeManager = context.getSystemService(UiModeManager.class);
        if (uiModeManager != null) {
            uiModeManager.addOnProjectionStateChangedListener(
                    UiModeManager.PROJECTION_TYPE_ALL, AppSchedulingModuleThread.getExecutor(),
                    mOnProjectionStateChangedListener);
            mProjectionActive = uiModeManager.getActiveProjectionTypes() !=
                    UiModeManager.PROJECTION_TYPE_NONE;
        } else {
            mProjectionActive = false;
        }

        mBatteryNotLow = service.isBatteryNotLow();
        mIsCharging = service.isBatteryCharging();
        updateStablePowerState(mIsCharging);

        mInMaintenance = isMaintenanceWindow();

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
            case KEY_IDLE_WINDOW_SLOP_MS:
                // Keep the slop in the range [1 minute, 15 minutes].
                mIdleWindowSlop = Math.max(MINUTE_IN_MILLIS, Math.min(15 * MINUTE_IN_MILLIS,
                        properties.getLong(key, mIdleWindowSlop)));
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
     * Implements a latching mechanism: once stable power is reached, it stays true until
     * the device is disconnected from power. This is designed to save power by avoiding
     * continuous monitoring of battery broadcasts. It also accounts for Power Delivery (PD)
     * behavior, where maximum power might not be negotiated immediately when plugged in.
     * We keep monitoring until stable power is achieved, and then we can stop monitoring.
     */
    private void updateStablePowerState(boolean isCharging) {
        final Intent intent = mContext.registerReceiver(null, BATTERY_CHANGED_FILTER);
        boolean isStableNow = calculateStablePower(intent);
        if (isStableNow) {
            mIsStablePower = true;
            unregisterBatteryReceiver();
        } else if (isCharging) {
            registerBatteryReceiver();
        } else {
            mIsStablePower = false;
            unregisterBatteryReceiver();
        }
    }

    private void onProjectionStateChanged(
            int activeProjectionTypes, Set<String> activeProjections) {
        boolean projectionActive = activeProjectionTypes != UiModeManager.PROJECTION_TYPE_NONE;
        AppSchedulingModuleThread.getHandler()
                .post(
                        () -> {
                            if (mProjectionActive == projectionActive) {
                                return;
                            }
                            if (DEBUG) {
                                Slog.v(TAG, "Projection state changed: " + projectionActive);
                            }
                            mProjectionActive = projectionActive;
                            updateIdleState();
                        });
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        if (Intent.ACTION_SCREEN_ON.equals(action)) {
            mScreenOn = true;
            mDockIdle = false;
        } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            mScreenOn = false;
            mDockIdle = false;
        } else if (Intent.ACTION_DOCK_IDLE.equals(action)) {
            if (!mScreenOn) {
                // Ignore this intent during screen off
                return;
            }
            mDockIdle = true;
        } else if (Intent.ACTION_DOCK_ACTIVE.equals(action)) {
            if (!mScreenOn) {
                // Ignore this intent during screen off
                return;
            }
            // Trust the DOCK_ACTIVE broadcast to clear dock idleness,
            // avoiding a stuck state if this fires during AOD/non-interactive states.
            mDockIdle = false;
        } else if (Intent.ACTION_DREAMING_STARTED.equals(action)) {
            mDreaming = true;
        } else if (Intent.ACTION_DREAMING_STOPPED.equals(action)) {
            mDreaming = false;
            // If the device is non-interactive (e.g., screen off), dreaming usually stops
            // as part of the sleep transition. We ignore the event here to avoid redundant
            // state updates, as ACTION_SCREEN_OFF or display listeners will handle the transition.
            // This also ensures we don't accidentally exit idle if an external display is active
            // but the main system is non-interactive.
            if (mPowerManager != null && !mPowerManager.isInteractive()) {
                return;
            }
        } else if (PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED.equals(action)) {
            mInMaintenance = isMaintenanceWindow();
        } else if (ActivityManagerService.ACTION_TRIGGER_IDLE.equals(action)) {
            mInactiveSince = sElapsedRealtimeClock.millis() - mInactivityThresholdMs;
        } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
            mIsCharging = false;
            mIsStablePower = false;
            unregisterBatteryReceiver();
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
        if (intent == null || !mBatteryNotLow) {
            return false;
        }
        // Return false only when physically unplugged (plugged == 0).
        // Prevents full battery (NOT_CHARGING) from being misclassified as unplugged.
        final int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        if (plugged == 0) {
            return false;
        }
        final int currentUa = intent.getIntExtra(BatteryManager.EXTRA_MAX_CHARGING_CURRENT, -1);
        final int voltageUv = intent.getIntExtra(BatteryManager.EXTRA_MAX_CHARGING_VOLTAGE, -1);
        if (currentUa <= 0 || voltageUv <= 0) {
            return mIsStablePower;
        }
        final long wattageUw = (long) currentUa * voltageUv / 1_000_000;
        // Retain stable power once threshold is met while connected to power.
        // Prevents unlatching on full battery, avoiding downgrade to non-wakeup alarms.
        return wattageUw >= MIN_STABLE_WATTAGE_UW || mIsStablePower;
    }

    private boolean isMaintenanceWindow() {
        // In maintenance window when not in deep doze mode and not interactive.
        return !mPowerManager.isDeviceIdleMode() && !mPowerManager.isInteractive();
    }

    private void updateIdleState() {
        // The device is considered active if any of the following conditions are true:
        // 1. The screen is on and the device is neither dreaming nor in ambient dock idle mode.
        // 2. Audible media is actively playing (user is listening).
        // 3. Any external display is connected and turned on, regardless of laptop lid state.
        // 4. Battery is low (we block idleness to conserve battery power).
        // 5. System or automotive projection is active (`mProjectionActive` is true).
        boolean active =
                (mScreenOn && !mDreaming && !mDockIdle)
                        || mIsAudibleMediaPlaying
                        || mHasExternalDisplay
                        || !mBatteryNotLow
                        || mProjectionActive;

        if (active) {
            mInactiveSince = 0;
            mAlarmManager.cancel(mIdleAlarmIntent);
            mAlarmManager.cancel(mIdleAlarmListener);
            setIdle(false);
            return;
        }

        Intent batteryIntent = mContext != null
                ? mContext.registerReceiver(null, BATTERY_CHANGED_FILTER)
                : null;
        int plugged = batteryIntent != null
                ? batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                : 0;
        // On battery only when cable is physically unplugged (plugged == 0).
        // Prevents full battery (NOT_CHARGING) on AC power from being treated as on-battery.
        boolean isOnBattery = (plugged == 0);

        // Idleness piggybacks on maintenance window when on battery.
        if (isOnBattery && mInMaintenance) {
            setIdle(true);
            mAlarmManager.cancel(mIdleAlarmIntent);
            mAlarmManager.cancel(mIdleAlarmListener);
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
            if (isOnBattery) {
                // On battery, only report isIdle = true during maintenance window
                isIdle = mInMaintenance;
            }
            setIdle(isIdle);
        } else {
            // Schedule an alarm
            if (mScreenOn || mDreaming) {
                // When screen on or dreaming, cpu is awake, so we don't hold Wakelock for alarm.
                mAlarmManager.setWindow(AlarmManager.ELAPSED_REALTIME_WAKEUP, idleTime,
                        mIdleWindowSlop, "JS idleness",
                        AppSchedulingModuleThread.getExecutor(), mIdleAlarmListener);
            } else {
                if (isOnBattery && !mInMaintenance) {
                    // Don't schedule alarm on battery and outside maintenance window.
                    // We wait for the device to enter maintenance window to report idleness.
                    setIdle(false);
                    mAlarmManager.cancel(mIdleAlarmIntent);
                    mAlarmManager.cancel(mIdleAlarmListener);
                    return;
                }
                // When screen off and no dreaming, cpu is in suspend, so we hold w/ WakeLock
                // for alarm.
                mAlarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, idleTime,
                        mIdleAlarmIntent);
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
                                + " inMaintenance="
                                + mInMaintenance
                                + " mediaPlaying="
                                + mIsAudibleMediaPlaying
                                + " externalDisplay="
                                + mHasExternalDisplay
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
        pw.print("    mInMaintenance: ");
        pw.println(mInMaintenance);
        pw.print("    mIsStablePower: ");
        pw.println(mIsStablePower);
        pw.print("    mIsCharging: ");
        pw.println(mIsCharging);
        pw.print("    mIsAudibleMediaPlaying: ");
        pw.println(mIsAudibleMediaPlaying);
        pw.print("    mHasExternalDisplay: ");
        pw.println(mHasExternalDisplay);
        pw.print("    mBatteryNotLow: ");
        pw.println(mBatteryNotLow);
        pw.print("    mProjectionActive: ");
        pw.println(mProjectionActive);
        pw.print("    mDockIdle: ");
        pw.println(mDockIdle);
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
