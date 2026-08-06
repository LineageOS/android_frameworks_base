/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.location.injector;

import static com.android.server.location.LocationManagerService.TAG;

import android.annotation.NonNull;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.flags.Flags;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.telephony.CarrierConfigManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.telephony.emergency.EmergencyNumber;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.telephony.TelephonyIntents;
import com.android.server.FgThread;

import java.util.Objects;

/**
 * Provides helpers for emergency sessions.
 */
public class SystemEmergencyHelper extends EmergencyHelper {

    // The max timer value that the platform can be in emergency SMS mode (5 minutes).
    private static final int EMERGENCY_SMS_TIMER_MAX_MS = 300000;

    private final Context mContext;
    private final EmergencyTelephonyCallback mEmergencyTelephonyCallback =
            new EmergencyTelephonyCallback();

    TelephonyManager mTelephonyManager;

    @GuardedBy("this")
    boolean mIsInEmergencyCall;
    @GuardedBy("this")
    boolean mEmergencyCallbackMode;
    @GuardedBy("this")
    long mEmergencyCallEndRealtimeMs = Long.MIN_VALUE;
    @GuardedBy("this")
    long mEmergencySmsExpirationRealtimeMs = Long.MIN_VALUE;

    public SystemEmergencyHelper(Context context) {
        mContext = context;
    }

    /** Called when system is ready. */
    public synchronized void onSystemReady() {
        if (mTelephonyManager != null) {
            return;
        }

        mTelephonyManager = Objects.requireNonNull(
                mContext.getSystemService(TelephonyManager.class));

        // TODO: this doesn't account for multisim phones

        mTelephonyManager.registerTelephonyCallback(FgThread.getExecutor(),
                mEmergencyTelephonyCallback);
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!Intent.ACTION_NEW_OUTGOING_CALL.equals(intent.getAction())) {
                    return;
                }

                try {
                    boolean isInEmergency = mTelephonyManager.isEmergencyNumber(
                            intent.getStringExtra(Intent.EXTRA_PHONE_NUMBER));
                    synchronized (SystemEmergencyHelper.this) {
                        mIsInEmergencyCall = isInEmergency;
                    }
                } catch (IllegalStateException | UnsupportedOperationException e) {
                    Log.w(TAG, "Failed to call TelephonyManager.isEmergencyNumber().", e);
                }

                dispatchEmergencyStateChanged();
            }
        }, new IntentFilter(Intent.ACTION_NEW_OUTGOING_CALL));

        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!TelephonyIntents.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED.equals(
                        intent.getAction())) {
                    return;
                }

                boolean emergencyCallbackMode = intent.getBooleanExtra(
                        TelephonyManager.EXTRA_PHONE_IN_ECM_STATE, false);
                synchronized (SystemEmergencyHelper.this) {
                    mEmergencyCallbackMode = emergencyCallbackMode;
                }

                dispatchEmergencyStateChanged();
            }
        }, new IntentFilter(TelephonyIntents.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED));
    }

    @Override
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public boolean isInEmergency(long extensionTimeMs) {
        if (mTelephonyManager == null) {
            return false;
        }

        boolean emergencyCallbackMode;
        boolean isInCallExtensionTime;
        boolean emergencySmsMode = false;

        if (!Flags.asyncEmergencySmsMode()) {
            PackageManager pm = mContext.getPackageManager();
            if (pm != null && pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)) {
                emergencySmsMode = mTelephonyManager.isInEmergencySmsMode();
            }
        }

        synchronized (this) {
            emergencyCallbackMode = mEmergencyCallbackMode;
            isInCallExtensionTime =
                    mEmergencyCallEndRealtimeMs != Long.MIN_VALUE
                            && (SystemClock.elapsedRealtime() - mEmergencyCallEndRealtimeMs)
                                    < extensionTimeMs;
            if (Flags.asyncEmergencySmsMode()) {
                emergencySmsMode =
                        mEmergencySmsExpirationRealtimeMs != Long.MIN_VALUE
                                && SystemClock.elapsedRealtime()
                                        <= mEmergencySmsExpirationRealtimeMs;
            }
            return mIsInEmergencyCall
                    || isInCallExtensionTime
                    || emergencyCallbackMode
                    || emergencySmsMode;
        }
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private int getEmergencySmsModeTimerMs(int subId) {
        CarrierConfigManager configManager = mContext.getSystemService(CarrierConfigManager.class);
        if (configManager != null) {
            PersistableBundle b = configManager.getConfigForSubId(subId,
                    CarrierConfigManager.KEY_EMERGENCY_SMS_MODE_TIMER_MS_INT);
            if (b != null) {
                return b.getInt(CarrierConfigManager.KEY_EMERGENCY_SMS_MODE_TIMER_MS_INT, 0);
            }
        }
        return 0;
    }

    private class EmergencyTelephonyCallback extends TelephonyCallback implements
            TelephonyCallback.CallStateListener,
            TelephonyCallback.OutgoingEmergencySmsListener {

        EmergencyTelephonyCallback() {}

        @Override
        public void onCallStateChanged(int state) {
            if (state == TelephonyManager.CALL_STATE_IDLE) {
                synchronized (SystemEmergencyHelper.this) {
                    if (mIsInEmergencyCall) {
                        mEmergencyCallEndRealtimeMs = SystemClock.elapsedRealtime();
                        mIsInEmergencyCall = false;
                    }
                }

                dispatchEmergencyStateChanged();
            }
        }

        @Override
        @SuppressWarnings("AndroidFrameworkRequiresPermission")
        public void onOutgoingEmergencySms(@NonNull EmergencyNumber sentEmergencyNumber,
                int subscriptionId) {
            if (!Flags.asyncEmergencySmsMode()) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            // This is identical to the logic in TelephonyManager.isInEmergencySmsMode(), where it
            // reads the carrier config for extension time, and capps it at 5 minutes.
            int eSmsTimerMs = getEmergencySmsModeTimerMs(subscriptionId);
            synchronized (SystemEmergencyHelper.this) {
                if (eSmsTimerMs > 0) {
                    if (eSmsTimerMs > EMERGENCY_SMS_TIMER_MAX_MS) {
                        eSmsTimerMs = EMERGENCY_SMS_TIMER_MAX_MS;
                    }
                    mEmergencySmsExpirationRealtimeMs = now + eSmsTimerMs;
                } else {
                    // Telephony explicitly treats emergency SMS mode as disabled when the timer is
                    // not set or set to 0.
                    mEmergencySmsExpirationRealtimeMs = Long.MIN_VALUE;
                }
            }

            dispatchEmergencyStateChanged();
        }
    }
}
