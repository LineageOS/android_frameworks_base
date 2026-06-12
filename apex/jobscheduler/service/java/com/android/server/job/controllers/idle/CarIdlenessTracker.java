/*
 * Copyright (C) 2018 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.job.controllers.idle;

import android.annotation.NonNull;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.DeviceConfig;
import android.util.IndentingPrintWriter;
import android.util.Log;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;

import com.android.server.AppSchedulingModuleThread;
import com.android.server.am.ActivityManagerService;
import com.android.server.job.JobSchedulerService;
import com.android.server.job.StateControllerProto;

import java.io.PrintWriter;

/**
 * CarIdlenessTracker determines if a car is in an idle state.
 *
 * A car enters idle if any of the following conditions are met:
 * 1.  Idleness is forced (e.g., via {@link #ACTION_FORCE_IDLE}).
 * 2.  Garage Mode is active (indicated by {@link #ACTION_GARAGE_MODE_ON}).
 * 3.  The device has received an idle trigger ({@link ActivityManagerService#ACTION_TRIGGER_IDLE})
 *     while the screen was off.
 *
 * A car exits idle when *none* of the above conditions are met. Specifically:
 * 1.  Idleness is no longer forced (via {@link #ACTION_UNFORCE_IDLE}).
 * 2.  Garage Mode is exited (indicated by {@link #ACTION_GARAGE_MODE_OFF}).
 * 3.  If idle due to a trigger, the screen turning on will cause it to exit idle.
 */
public final class CarIdlenessTracker extends BroadcastReceiver implements IdlenessTracker {
    private static final String TAG = "JobScheduler.CarIdlenessTracker";
    private static final boolean DEBUG = JobSchedulerService.DEBUG
            || Log.isLoggable(TAG, Log.DEBUG);

    public static final String ACTION_GARAGE_MODE_ON =
            "com.android.server.jobscheduler.GARAGE_MODE_ON";
    public static final String ACTION_GARAGE_MODE_OFF =
            "com.android.server.jobscheduler.GARAGE_MODE_OFF";

    public static final String ACTION_FORCE_IDLE = "com.android.server.jobscheduler.FORCE_IDLE";
    public static final String ACTION_UNFORCE_IDLE = "com.android.server.jobscheduler.UNFORCE_IDLE";

    // After construction, mutations of idle/screen-on state will only happen
    // on the JobScheduler thread, either in onReceive() or in an alarm callback.
    private boolean mIdle;
    private boolean mGarageModeOn;
    private boolean mForced;
    private boolean mScreenOn;
    private boolean mIdleTriggered;
    private IdlenessListener mIdleListener;

    public CarIdlenessTracker() {
        // At boot we presume that the user has just "interacted" with the
        // device in some meaningful way.
        mIdle = false;
        mGarageModeOn = false;
        mForced = false;
        mScreenOn = true;
        mIdleTriggered = false;
    }

    @Override
    public boolean isIdle() {
        return mIdle;
    }

    @Override
    public void startTracking(Context context, JobSchedulerService service,
            IdlenessListener listener) {
        mIdleListener = listener;

        IntentFilter filter = new IntentFilter();

        // Screen state
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);

        // State of GarageMode
        filter.addAction(ACTION_GARAGE_MODE_ON);
        filter.addAction(ACTION_GARAGE_MODE_OFF);

        // Debugging/instrumentation
        filter.addAction(ACTION_FORCE_IDLE);
        filter.addAction(ACTION_UNFORCE_IDLE);
        filter.addAction(ActivityManagerService.ACTION_TRIGGER_IDLE);

        context.registerReceiver(this, filter, null, AppSchedulingModuleThread.getHandler());
    }

    /** Process the specified constant and update internal constants if relevant. */
    public void processConstant(@NonNull DeviceConfig.Properties properties,
            @NonNull String key) {
    }

    @Override
    public void onBatteryStateChanged(boolean isCharging, boolean isBatteryNotLow) {
    }

    @Override
    public void dump(PrintWriter pw) {
        pw.print("  mIdle: "); pw.println(mIdle);
        pw.print("  mGarageModeOn: "); pw.println(mGarageModeOn);
        pw.print("  mForced: "); pw.println(mForced);
        pw.print("  mScreenOn: "); pw.println(mScreenOn);
        pw.print("  mIdleTriggered: "); pw.println(mIdleTriggered);
    }

    @Override
    public void dump(ProtoOutputStream proto, long fieldId) {
        final long token = proto.start(fieldId);
        final long ciToken = proto.start(
                StateControllerProto.IdleController.IdlenessTracker.CAR_IDLENESS_TRACKER);

        proto.write(
                StateControllerProto.IdleController.IdlenessTracker
                        .CarIdlenessTracker.IS_IDLE,
                mIdle);
        proto.write(
                StateControllerProto.IdleController.IdlenessTracker
                        .CarIdlenessTracker.IS_GARAGE_MODE_ON,
                mGarageModeOn);
        proto.write(
                StateControllerProto.IdleController.IdlenessTracker
                        .CarIdlenessTracker.IS_IDLE_TRIGGERED,
                mIdleTriggered);

        proto.end(ciToken);
        proto.end(token);
    }

    @Override
    public void dumpConstants(IndentingPrintWriter pw) {
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        logIfDebug("Received action: " + action);

        // Mutate raw orthogonal state variables based on incoming events.
        if (action.equals(ACTION_FORCE_IDLE)) {
            logIfDebug("Forcing idle...");
            mForced = true;
        } else if (action.equals(ACTION_UNFORCE_IDLE)) {
            logIfDebug("Unforcing idle...");
            mForced = false;
        } else if (action.equals(Intent.ACTION_SCREEN_ON)) {
            logIfDebug("Screen is on...");
            mScreenOn = true;
            // Interaction reset: turning the screen on always invalidates and clears
            // any previously triggered ambient idleness.
            mIdleTriggered = false;
        } else if (action.equals(Intent.ACTION_SCREEN_OFF)) {
            logIfDebug("Screen is off...");
            mScreenOn = false;
            // Note: Screen-off alone does NOT trigger idleness. We must wait for
            // a maintenance idle trigger event from the system.
        } else if (action.equals(ACTION_GARAGE_MODE_ON)) {
            logIfDebug("GarageMode is on...");
            mGarageModeOn = true;
        } else if (action.equals(ACTION_GARAGE_MODE_OFF)) {
            logIfDebug("GarageMode is off...");
            mGarageModeOn = false;
        } else if (action.equals(ActivityManagerService.ACTION_TRIGGER_IDLE)) {
            logIfDebug("Idle trigger fired...");
            // Latch the ambient idleness trigger.
            // This represents a request to enter idleness once, which persists
            // until the screen turns back on. We only capture this if the screen is
            // off (user is not interacting).
            if (!mScreenOn) {
                mIdleTriggered = true;
            }
        }

        // Re-evaluate the consolidated idle state
        updateIdlenessState();
    }

    private void updateIdlenessState() {
        // Core Logic Gate Formula:
        // The car is considered idle if:
        // - Idleness is forced manually for debugging OR
        // - Garage Mode is active (keeps system awake for updates) OR
        // - We have received an idle trigger and the screen is still off (ambient idle).
        final boolean nextIdle = mForced || mGarageModeOn || (mIdleTriggered && !mScreenOn);

        if (DEBUG) {
            Slog.d(TAG, String.format(
                    "Idleness evaluation: [Forced=%b, GarageMode=%b, "
                            + "IdleTriggered=%b, ScreenOn=%b] "
                            + "-> Target Idle=%b (Current Idle=%b)",
                    mForced, mGarageModeOn, mIdleTriggered, mScreenOn,
                    nextIdle, mIdle));
        }

        // Apply state changes and notify the listener only when the final
        // evaluated state actually transitions.
        if (mIdle != nextIdle) {
            logIfDebug("Device idleness transitioned. New idle=" + nextIdle);
            mIdle = nextIdle;
            mIdleListener.reportNewIdleState(mIdle);
        } else {
            logIfDebug("Device idleness is unchanged. Current idle=" + nextIdle);
        }
    }

    private static void logIfDebug(String msg) {
        if (DEBUG) {
            Slog.v(TAG, msg);
        }
    }
}
