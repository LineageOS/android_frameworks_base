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

package com.android.server.security.authenticationpolicy.agent;

import static com.android.server.security.authenticationpolicy.agent.AgentSessionMap.Key;

import android.annotation.Hide;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.Flags;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.os.UserHandle;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.RemoteException;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.ICreateCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.IDeserializeCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.IParseCrossDeviceAuthenticationCallback;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.locksettings.LockSettingsInternal;
import com.android.server.security.authenticationpolicy.StrongAuthListener;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * This sub-service contains an internal authentication API for agents running on
 * a connected device. Agents may perform automated actions when the user's primary device
 * is locked. This service is responsible for deciding if an agent can continue to run in cases
 * like that by incorporating various "signals," such as the last time a user authenticated on
 * their device, connected device status, etc.
 *
 * This service is not meant to be exposed directly to an agent, but is an internal service
 * that higher-level Android services will use as a part of their overall orchestration.
 */
@Hide
@SuppressLint("MissingPermission")
public class AgentAuthService implements AgentAuthServiceInternal {
    private static final String TAG = "AgentAuthService";

    private static final long MESSAGE_VALIDITY_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private final Context mContext;
    private final Handler mHandler;
    private final StrongAuthListener mStrongAuthListener;

    private LockSettingsInternal mLockSettings;
    private BiometricManager mBiometricManager;
    private KeyguardManager mKeyguardManager;
    private CompanionDeviceManager mCompanionDeviceManager;

    private final Clock mClock;
    private final long mLastAuthTimeIntervalMillis;
    private CDMAgentMonitor mAgentMonitor;
    private int mCurrentUserId = UserHandle.USER_NULL;

    // session list, writes must be done on the Handler
    private AgentSessionMap mAgentSessionList;
    private CrossDeviceAuthenticatedMessageParser mPayloadHelper;

    AgentAuthService(@NonNull Context context, @NonNull Handler handler,
            @NonNull Clock clock, @IntRange(from = 0) long lastAuthTimeIntervalMillis) {
        mContext = context;
        mHandler = handler;
        mClock = clock;
        mLastAuthTimeIntervalMillis = lastAuthTimeIntervalMillis;
        mAgentSessionList = new AgentSessionMap(mContext, mCurrentUserId);
        mStrongAuthListener = new StrongAuthListener(mHandler, this::onStrongAuthForUser);
    }

    /** Start the service start monitoring for connected agents and init for current user. */
    void start() {
        mHandler.post(() -> {
            final KeyguardManager keyguardManager =
                Objects.requireNonNull(mContext.getSystemService(KeyguardManager.class));
            start(Objects.requireNonNull(LocalServices.getService(LockSettingsInternal.class)),
                    Objects.requireNonNull(mContext.getSystemService(BiometricManager.class)),
                    keyguardManager,
                    Objects.requireNonNull(mContext.getSystemService(CompanionDeviceManager.class)),
                    new CrossDeviceAuthenticatedMessageParser(
                        mContext.getPackageManager(), keyguardManager, mClock),
                    ActivityManager.getCurrentUser());
        });
    }

    @VisibleForTesting
    void start(@NonNull LockSettingsInternal lockSettings,
            @NonNull BiometricManager biometricManager,
            @NonNull KeyguardManager keyguardManager,
            @NonNull CompanionDeviceManager companionDeviceManager,
            @NonNull CrossDeviceAuthenticatedMessageParser payloadHelper,
            @UserIdInt int initialUserId) {
        mLockSettings = lockSettings;
        mBiometricManager = biometricManager;
        mKeyguardManager = keyguardManager;
        mCompanionDeviceManager = companionDeviceManager;
        mPayloadHelper = payloadHelper;

        mLockSettings.registerLockSettingsStateListener(
                mStrongAuthListener.asLockSettingsStateListener());
        mBiometricManager.registerAuthenticationStateListener(
                mStrongAuthListener.asAuthenticationStateListener());

        initInBackgroundForUser(initialUserId);
    }

    /** Refresh data for the given user (call when the foreground user changes). */
    void initInBackgroundForUser(@UserIdInt int userId) {
        mHandler.post(() -> {
            Slog.i(TAG, "Refreshing data for user: " + userId);

            onUserSwitched(userId);
        });
    }

    private void onUserSwitched(@UserIdInt int userId) {
        if (mCurrentUserId == userId) {
            Slog.i(TAG, "user did not change - ignore");
            return;
        }

        // shutdown any existing subscriptions
        if (mAgentMonitor != null) {
            Slog.d(TAG, "Stop listening for associated agents with user: " + mCurrentUserId);

            mAgentMonitor.stop();
            mAgentMonitor = null;
        }

        // reset list to an initial state
        mCurrentUserId = userId;
        mAgentSessionList.clear();
        mAgentSessionList = new AgentSessionMap(mContext, mCurrentUserId);
        mHandler.removeCallbacksAndMessages(null);
        Slog.d(TAG, "Reset sessions / dropped all pending updates");

        // subscribe to events for this new user
        if (userId >= 0 && mCompanionDeviceManager != null) {
            Slog.d(TAG, "Start listening for associated agents with user: " + mCurrentUserId);

            mAgentMonitor = new CDMAgentMonitor(mHandler, userId,
                    mCompanionDeviceManager, new CDMAgentMonitor.Listener() {
                @Override
                public void onAgentConnectionStarted(int associationId) {
                    final boolean authorized = isAuthorizedAtConnection();
                    if (authorized) {
                        Slog.d(TAG, "Start remote session (authorized): " + associationId);
                        mAgentSessionList.put(Key.ofRemote(associationId),
                                AgentSession.authorized(userId));
                    } else {
                        Slog.d(TAG, "Start remote session (not authorized): " + associationId);
                        mAgentSessionList.put(Key.ofRemote(associationId),
                                AgentSession.notAuthorized(userId));
                    }
                }

                @Override
                public void onAgentConnectionStopped(int associationId) {
                    Slog.d(TAG, "End remote session (if any) for associationId: " + associationId);
                    mAgentSessionList.remove(Key.ofRemote(associationId));
                }
            });
            mAgentMonitor.start();
        }
    }

    private void onStrongAuthForUser(@UserIdInt int userId) {
        if (mCurrentUserId != userId) {
            return;
        }

        mAgentSessionList.authorizeAll(userId);
    }

    private boolean isAuthorizedAtConnection() {
        if (!mKeyguardManager.isDeviceLocked(mCurrentUserId)) {
            return true;
        }

        // no custom interval for the normal case
        return hasRecentStrongAuth(0);
    }

    private boolean hasRecentStrongAuth(@IntRange(from = 0) int intervalMillis) {
        try {
            final long now = mClock.millis();
            final long interval = intervalMillis > 0 ? Math.min(intervalMillis,
                    mLastAuthTimeIntervalMillis) : mLastAuthTimeIntervalMillis;
            final long lastAuthTime = mBiometricManager.getLastAuthenticationTime(mCurrentUserId,
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            | BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return lastAuthTime > 0 && (now - lastAuthTime) < interval;
        } catch (Exception e) {
            Slog.e(TAG, "Unable to determine last auth time", e);
        }

        return false;
    }

    @Override
    public void createCrossDeviceAuthenticationRequest(
            DeviceId deviceId,
            String requestingPackageName,
            ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            // TODO: Implement real encryption using CompanionDeviceManager.
            // For now, return the raw payload as a dummy "encrypted" payload.
            final int userId = ActivityManager.getCurrentUser();
            final byte[] payload = mPayloadHelper.serializeDeviceState(
                    UserHandle.of(userId), requestingPackageName);

            callback.onSuccess(payload);
        } catch (CrossDeviceAuthenticationException e) {
            try {
                callback.onError(e.getErrorCode(), e.getMessage());
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to call callback", e);
        } catch (Throwable t) {
            Slog.e(TAG, "Unexpected error in createCrossDeviceAuthenticationRequest", t);
            try {
                callback.onError(CrossDeviceAuthenticationException.ERROR_UNKNOWN, "Unknown error");
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        }
    }

    @Override
    public void createTestCrossDeviceAuthenticationRequest(
            CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            DeviceId deviceId,
            String requestingPackageName,
            ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            final byte[] payload = mPayloadHelper.serializeSimulatedDeviceState(deviceProps);

            callback.onSuccess(payload);
        } catch (CrossDeviceAuthenticationException e) {
            try {
                callback.onError(e.getErrorCode(), e.getMessage());
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to call callback", e);
        } catch (Throwable t) {
            Slog.e(TAG, "Unexpected error in createTestCrossDeviceAuthenticationRequest", t);
            try {
                callback.onError(CrossDeviceAuthenticationException.ERROR_UNKNOWN, "Unknown error");
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        }
    }

    @Override
    public void deserializeTestCrossDeviceAuthenticationRequest(
            byte[] encryptedRequest,
            IDeserializeCrossDeviceAuthenticationCallback callback) {
        try {
            final CrossDeviceAuthenticationSourceDeviceInfo result =
                    mPayloadHelper.deserialize(encryptedRequest);

            callback.onSuccess(result);
        } catch (CrossDeviceAuthenticationException e) {
            Slog.e(TAG, "Failed to deserialize test request", e);
            try {
                callback.onError(e.getErrorCode(), e.getMessage());
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to call callback onSuccess", e);
        } catch (Throwable t) {
            Slog.e(TAG, "Unexpected error in deserializeTestCrossDeviceAuthenticationRequest", t);
            try {
                callback.onError(CrossDeviceAuthenticationException.ERROR_UNKNOWN, "Unknown error");
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        }
    }

    @Override
    public void parseCrossDeviceAuthenticationRequest(
            byte[] encryptedRequest,
            String originatingPackage,
            IParseCrossDeviceAuthenticationCallback callback) {
        try {
            final CrossDeviceAuthenticatedMessage message =
                    unpackCrossDeviceAuthenticationRequest(encryptedRequest, originatingPackage);

            callback.onSuccess(message);
        } catch (CrossDeviceAuthenticationException e) {
            try {
                callback.onError(e.getErrorCode(), e.getMessage());
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to call callback onSuccess", re);
        } catch (Throwable t) {
            Slog.e(TAG, "Unexpected error in parseCrossDeviceAuthenticationRequest", t);
            try {
                callback.onError(CrossDeviceAuthenticationException.ERROR_UNKNOWN, "Unknown error");
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
        }
    }

    @NonNull
    private CrossDeviceAuthenticatedMessage unpackCrossDeviceAuthenticationRequest(
            byte[] encryptedRequest, String originatingPackage)
            throws CrossDeviceAuthenticationException {
        // TODO: Implement real decryption using CompanionDeviceManager.
        // For now, assume the request is the raw payload (dummy "decrypted" payload).
        final byte[] decrypted = encryptedRequest;

        final CrossDeviceAuthenticationSourceDeviceInfo internalPayload =
                mPayloadHelper.deserialize(decrypted);

        // timestamp check
        final long now = Instant.now(mClock).toEpochMilli();
        final long messageTime = internalPayload.getTimestamp().toEpochMilli();
        if (Math.abs(now - messageTime) > MESSAGE_VALIDITY_INTERVAL_MILLIS) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_TIMESTAMP,
                    "Message timestamp is expired: " + messageTime);
        }

        // package checks
        // TODO: expand this check with manifest info & signatures
        if (!originatingPackage.equals(internalPayload.getPackageName())) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                    "Originating package does not match payload: " +
                    internalPayload.getPackageName() + " vs " + originatingPackage);
        }

        // foreground check
        if (!internalPayload.wasCallingPackageInForeground()) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_NOT_IN_FOREGROUND,
                    "Calling package was not in foreground at request time");
        }

        // device specific checks
        checkDeviceState(internalPayload);

        return mPayloadHelper.toMessage(internalPayload);
    }

    private void checkDeviceState(CrossDeviceAuthenticationSourceDeviceInfo message)
            throws CrossDeviceAuthenticationException {
        if (message.isDeviceWatch()) {
            final boolean authPassed = message.isDeviceSecure() && !message.isDeviceLocked();
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Watch must be secure and unlocked");
            }
        } else if (message.isDevicePc()) {
            final boolean authPassed = message.isDeviceSecure() && !message.isDeviceLocked();
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Desktop must be secure and unlocked");
            }
        } else if (message.isDeviceAutomotive()) {
            boolean autoUnlocked = message.isDeviceSecure() && !message.isDeviceLocked();
            // TODO: this isn't right - needs to check time of connection vs. at request and factor in auth's on phone since connection...
            // this should be replace by isAgentAuthorizedByDeviceId(...) where deviceId is returned from decrypt API.
            // (cannot be implemented until that API is implemented in CDM)
            boolean phoneUnlockedRecently = hasRecentStrongAuth(0);

            final boolean authPassed = autoUnlocked || phoneUnlockedRecently;
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Automotive must be secure and unlocked, or phone must be unlocked recently");
            }
        } else {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                    "Unsupported device type");
        }
    }

    /** System service lifecycle for {@link AgentAuthService}. */
    public static final class Lifecycle extends SystemService {
        private final AgentAuthService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);

            mService = new AgentAuthService(context,
                    new Handler(BackgroundThread.getHandler().getLooper()),
                    SystemClock.elapsedRealtimeClock(),
                    TimeUnit.MINUTES.toMillis(10));
        }

        @Override
        public void onStart() {
            LocalServices.addService(AgentAuthServiceInternal.class, mService);
            mService.start();
        }

        @Override
        public void onUserSwitching(TargetUser from, TargetUser to) {
            final int fromId = (from == null) ? -1 : from.getUserIdentifier();
            final int toId = to.getUserIdentifier();

            Slog.i(TAG, "user switch: " + fromId + " -> " + toId);
            mService.initInBackgroundForUser(toId);
        }
    }
}
