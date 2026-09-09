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

import static android.Manifest.permission.TEST_BIOMETRIC;
import static android.hardware.biometrics.Flags.agentAuthXdeviceTokenNoCcChecks;

import android.annotation.Hide;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.hardware.biometrics.BiometricManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.ICreateCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.IParseCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.locksettings.LockSettingsInternal;
import com.android.server.pm.UserManagerInternal;
import com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsInternal;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;
import com.android.server.security.authenticationpolicy.StrongAuthListener;
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;
import com.android.server.security.authenticationpolicy.agent.extensions.impl.ComputerControlExtension;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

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

    @VisibleForTesting static final long MAX_PARSE_CROSS_DEVICE_AUTH_RETRY_MS = 10000L;
    @VisibleForTesting static final long PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS = 500L;

    private final long mMaxParseCrossDeviceAuthRetryMs;
    private final long mParseCrossDeviceAuthRetryIntervalMs;

    private final Context mContext;
    private final Clock mClock;
    private final Handler mBackgroundHandler;
    private final boolean mIsHeadlessSystemUserMode;
    @Nullable private final Function<Integer, Handler> mHandlerProvider;
    private final StrongAuthListener mStrongAuthListener;

    private final Map<Integer, AgentAuthUserState> mUserStates = new ConcurrentHashMap<>();

    private LockSettingsInternal mLockSettings;
    private PackageManager mPackageManager;
    private BiometricManager mBiometricManager;
    private KeyguardManager mKeyguardManager;
    private CompanionDeviceManager mCompanionDeviceManager;
    private AuthenticationPolicySettingsInternal mSettings;
    private CrossDeviceAuthenticatedMessageParser mPayloadHelper;

    private final List<ProtectedServiceExtensions> mExtensions =
            agentAuthXdeviceTokenNoCcChecks()
                    ? List.of()
                    : List.of(new ComputerControlExtension());

    AgentAuthService(@NonNull Context context, @NonNull Clock clock) {
        this(context, /* backgroundHandler= */ null, /* handlerProvider= */ null,
                clock, UserManager.isHeadlessSystemUserMode(),
                MAX_PARSE_CROSS_DEVICE_AUTH_RETRY_MS,
                PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
    }

    @VisibleForTesting
    AgentAuthService(
            @NonNull Context context,
            @Nullable Handler backgroundHandler,
            @Nullable Function<Integer, Handler> handlerProvider,
            @NonNull Clock clock) {
        this(context, backgroundHandler, handlerProvider, clock,
                /* isHeadlessSystemUserMode= */ false,
                /* maxParseCrossDeviceAuthRetryMs= */ 0L,
                /* parseCrossDeviceAuthRetryIntervalMs= */ 0L);
    }

    @VisibleForTesting
    AgentAuthService(
            @NonNull Context context,
            @Nullable Handler backgroundHandler,
            @Nullable Function<Integer, Handler> handlerProvider,
            @NonNull Clock clock,
            boolean isHeadlessSystemUserMode,
            long maxParseCrossDeviceAuthRetryMs,
            long parseCrossDeviceAuthRetryIntervalMs) {
        mContext = context;
        mHandlerProvider = handlerProvider;
        mIsHeadlessSystemUserMode = isHeadlessSystemUserMode;
        mClock = clock;
        mMaxParseCrossDeviceAuthRetryMs = maxParseCrossDeviceAuthRetryMs;
        mParseCrossDeviceAuthRetryIntervalMs = parseCrossDeviceAuthRetryIntervalMs;
        mBackgroundHandler = backgroundHandler != null
                ? backgroundHandler
                : new Handler(BackgroundThread.getHandler().getLooper());
        mStrongAuthListener = new StrongAuthListener(
                mBackgroundHandler, (@UserIdInt int userId) -> {
                    final AgentAuthUserState state = getAgentAuthUserState(userId);
                    if (state != null) {
                        state.postIfNeeded(
                                s -> s.getAgentSessionList().updateSessionsForStrongAuth());
                    }
                });
    }

    @Nullable
    @VisibleForTesting
    AgentAuthUserState getAgentAuthUserState(@UserIdInt int userId) {
        return mUserStates.get(userId);
    }

    /** Start the service and start monitoring for connected agents for all running users. */
    void start() {
        final KeyguardManager keyguardManager =
                Objects.requireNonNull(mContext.getSystemService(KeyguardManager.class));
        final PackageManager packageManager = mContext.getPackageManager();
        start(Objects.requireNonNull(LocalServices.getService(LockSettingsInternal.class)),
                packageManager,
                Objects.requireNonNull(mContext.getSystemService(BiometricManager.class)),
                keyguardManager,
                packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
                        ? mContext.getSystemService(CompanionDeviceManager.class)
                        : null,
                new CrossDeviceAuthenticatedMessageParser(
                        packageManager, keyguardManager,
                        (role, user) -> {
                            final RoleManager roleManager =
                                    mContext.getSystemService(RoleManager.class);
                            if (roleManager != null && roleManager.isRoleAvailable(role)) {
                                return roleManager.getRoleHoldersAsUser(role, user);
                            }
                            return null;
                        },
                        mClock),
                LocalServices.getService(
                        AuthenticationPolicySettingsInternal.class));
    }

    @VisibleForTesting
    void start(@NonNull LockSettingsInternal lockSettings,
            @NonNull PackageManager packageManager,
            @NonNull BiometricManager biometricManager,
            @NonNull KeyguardManager keyguardManager,
            @Nullable CompanionDeviceManager companionDeviceManager,
            @NonNull CrossDeviceAuthenticatedMessageParser payloadHelper,
            @Nullable AuthenticationPolicySettingsInternal settings,
            @UserIdInt int... initialUserIds) {
        mLockSettings = lockSettings;
        mPackageManager = packageManager;
        mBiometricManager = biometricManager;
        mKeyguardManager = keyguardManager;
        mCompanionDeviceManager = companionDeviceManager;
        mPayloadHelper = payloadHelper;
        mSettings = settings;

        mLockSettings.registerLockSettingsStateListener(
                mStrongAuthListener.asLockSettingsStateListener());
        mBiometricManager.registerAuthenticationStateListener(
                mStrongAuthListener.asAuthenticationStateListener());

        for (ProtectedServiceExtensions extension : mExtensions) {
            extension.onInit(mContext);
        }

        if (initialUserIds != null && initialUserIds.length > 0) {
            for (int userId : initialUserIds) {
                if (userId >= 0) {
                    mBackgroundHandler.post(() -> initInBackgroundForUser(userId));
                }
            }
        } else {
            final UserManagerInternal userManager =
                    LocalServices.getService(UserManagerInternal.class);
            if (userManager != null) {
                for (int userId : userManager.getUserIds()) {
                    if (userManager.isUserRunning(userId)) {
                        mBackgroundHandler.post(() -> initInBackgroundForUser(userId));
                    }
                }
            }
        }
    }

    /** Called when a user is starting to initialize dedicated thread and monitoring state. */
    void onUserStarting(@UserIdInt int userId) {
        mBackgroundHandler.post(() -> initInBackgroundForUser(userId));
    }

    /** Called when a user is stopped to clean up all per-user state and threads. */
    void onUserStopped(@UserIdInt int userId) {
        mBackgroundHandler.post(() -> {
            Slog.i(TAG, "Stopping AgentAuthUserState for user: " + userId);

            final AgentAuthUserState state = mUserStates.remove(userId);
            if (state != null) {
                state.stop();
            }
        });
    }

    /** Initialize data and worker thread for the given user. */
    void initInBackgroundForUser(@UserIdInt int userId) {
        if (userId < 0 || mCompanionDeviceManager == null) {
            return;
        }

        if (userId == UserHandle.USER_SYSTEM && mIsHeadlessSystemUserMode) {
            return;
        }

        mUserStates.computeIfAbsent(userId, id -> {
            Slog.i(TAG, "Initializing AgentAuthUserState for user: " + id);

            final LongSupplier intervalProvider = () -> {
                int minutes = mSettings != null
                        ? mSettings.getCrossDeviceMessageValidityIntervalMinutes(UserHandle.of(id))
                        : DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;
                return TimeUnit.MINUTES.toMillis(minutes);
            };

            final AgentAuthUserState state = new AgentAuthUserState(
                    id,
                    mHandlerProvider,
                    mContext,
                    mClock,
                    mCompanionDeviceManager,
                    new CDMAgentMonitor.Listener() {
                        @Override
                        public void onAgentConnectionStarted(int associationId) {
                            AgentAuthService.this.onAgentConnectionStarted(id, associationId);
                        }

                        @Override
                        public void onAgentConnectionStopped(int associationId) {
                            AgentAuthService.this.onAgentConnectionStopped(id, associationId);
                        }

                        @Override
                        public void onMessageReceived(int associationId, byte[] message) {
                            AgentAuthService.this.onMessageReceived(id, associationId, message);
                        }
                    },
                    intervalProvider);
            state.start();
            return state;
        });
    }

    private boolean hasRecentStrongAuth(
            @UserIdInt int userId, @IntRange(from = 0) int intervalMillis) {
        try {
            final long now = mClock.millis();
            final long maxInterval = TimeUnit.MINUTES.toMillis(mSettings != null
                    ? mSettings.getCrossDeviceLastStrongAuthenticationIntervalMinutes(
                            UserHandle.of(userId))
                    : DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES);
            final long interval = intervalMillis > 0 ? Math.min(intervalMillis,
                    maxInterval) : maxInterval;
            final long lastAuthTime = mBiometricManager.getLastAuthenticationTime(userId,
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            | BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return lastAuthTime > 0 && (now - lastAuthTime) < interval;
        } catch (Exception e) {
            Slog.e(TAG, "Unable to determine last auth time for user: " + userId, e);
        }

        return false;
    }

    @VisibleForTesting
    void onAgentConnectionStarted(@UserIdInt int userId, int associationId) {
        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            Slog.w(TAG, "onAgentConnectionStarted: No AgentAuthUserState for user: " + userId);
            return;
        }

        state.postIfNeeded(s -> {
            Slog.d(TAG, "Start session for userId: " + userId
                    + " associationId: " + associationId);
            s.getAgentSessionList().put(Key.ofRemote(associationId),
                    new AgentSession(userId, Instant.now(mClock), hasRecentStrongAuth(userId, 0)));
        });
    }

    @VisibleForTesting
    void onAgentConnectionStopped(@UserIdInt int userId, int associationId) {
        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            Slog.w(TAG, "onAgentConnectionStopped: No AgentAuthUserState for user: " + userId);
            return;
        }

        state.postIfNeeded(s -> {
            Slog.d(TAG, "End session for userId: " + userId
                    + " associationId: " + associationId);
            s.getAgentSessionList().remove(Key.ofRemote(associationId));
        });
    }

    @VisibleForTesting
    void onMessageReceived(@UserIdInt int userId, int associationId, byte[] message) {
        onMessageReceived(userId, associationId, message, mClock.millis());
    }

    @VisibleForTesting
    void onMessageReceived(
            @UserIdInt int userId, int associationId, byte[] message, long timestamp) {
        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            Slog.w(TAG, "onMessageReceived: No AgentAuthUserState for user: " + userId);
            return;
        }

        state.postIfNeeded(s -> {
            try {
                final Key key = Key.ofRemote(associationId);
                final CrossDeviceAuthenticationSourceDeviceInfo info =
                        mPayloadHelper.deserialize(message);

                s.getAgentSessionList().put(key, info, timestamp);
                Slog.d(TAG, "Cached payload for userId: " + userId + " UUID: " + info.getUuid());
            } catch (Throwable t) {
                Slog.e(TAG, "Failed to parse received message for userId: " + userId, t);
            }
        });
    }

    @Override
    public void createCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull UUID associationToken,
            @NonNull String requestingPackageName,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback) {
        if (mCompanionDeviceManager == null) {
            sendNoCompanionErrorCallback(callback);
            return;
        }

        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            sendUserNotRunningErrorCallback(callback, userId);
            return;
        }

        state.postIfNeeded(s -> {
            handleCreateCrossDeviceAuthenticationRequest(
                    s, associationToken, requestingPackageName, callback);
        });
    }

    private void handleCreateCrossDeviceAuthenticationRequest(
            @NonNull AgentAuthUserState state,
            @NonNull UUID associationToken,
            @NonNull String requestingPackageName,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            final AssociationInfo associationInfo = state.getAgentMonitor()
                    .getAssociationByAssociationTokenOrThrow(associationToken);
            final UUID uuid = UUID.randomUUID();
            final byte[] payload = mPayloadHelper.serializeDeviceState(
                    uuid, UserHandle.of(state.getUserId()), requestingPackageName,
                    associationInfo, mExtensions);

            state.getAgentMonitor().sendInitiateAuthMessage(associationInfo, payload);

            callback.onSuccess(CrossDeviceAuthenticationSourceDeviceInfo.getBytesFromUuid(uuid));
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

    /**
     * Creates a simulated test cross-device authentication request.
     *
     * <p>This method bypasses real hardware requirements and is only for testing purposes.
     * If no real companion association exists in CompanionDeviceManager for the given deviceId,
     * the method will attempt to parse the customId of the deviceId as an integer representing
     * the fake associationId. If parsing fails, it will fall back to a default ID (0).
     */
    @Override
    public void createTestCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            @NonNull DeviceId deviceId,
            boolean shouldSendToRemote,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback) {
        if (mCompanionDeviceManager == null) {
            sendNoCompanionErrorCallback(callback);
            return;
        }

        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            sendUserNotRunningErrorCallback(callback, userId);
            return;
        }

        state.postIfNeeded(s -> {
            handleCreateTestCrossDeviceAuthenticationRequest(
                    s, deviceProps, deviceId, shouldSendToRemote, callback);
        });
    }

    private void handleCreateTestCrossDeviceAuthenticationRequest(
            @NonNull AgentAuthUserState state,
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            @NonNull DeviceId deviceId,
            boolean shouldSendToRemote,
            @NonNull ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            enforceTestPermission();

            final int associationId = getAssociationIdForTestRequest(deviceId);
            final byte[] payload = mPayloadHelper.serializeSimulatedDeviceState(deviceProps);

            if (shouldSendToRemote) {
                try {
                    state.getAgentMonitor().sendInitiateAuthMessage(associationId, payload);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to send test message to remote device: assocId="
                            + associationId, e);
                }
            } else {
                // Register simulated session connection to enable parsing of this test request
                state.getAgentSessionList().put(Key.ofRemote(associationId),
                        new AgentSession(state.getUserId(), Instant.now(mClock),
                                hasRecentStrongAuth(state.getUserId(), 0)));

                onMessageReceived(state.getUserId(), associationId, payload,
                        deviceProps.getTimestamp().toEpochMilli());
            }

            callback.onSuccess(deviceProps.getUuidBytes());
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

    private void enforceTestPermission() {
        mContext.enforceCallingOrSelfPermission(TEST_BIOMETRIC,
                "Must have TEST_BIOMETRIC permission");
    }

    private int getAssociationIdForTestRequest(@Nullable DeviceId deviceId) {
        if (deviceId == null || deviceId.getCustomId() == null) {
            throw new IllegalArgumentException(
                    "deviceId must be non-null and set an integer customId to be used as a"
                            + " mock association ID.");
        }

        try {
            return Integer.parseInt(deviceId.getCustomId());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Custom ID must be an integer representing the mock association ID.", e);
        }
    }

    @Override
    public void parseCrossDeviceAuthenticationRequest(
            @UserIdInt int userId,
            @NonNull byte[] encryptedRequest,
            @NonNull String originatingPackage,
            @NonNull CrossDeviceAuthenticationExtensions extensions,
            @NonNull IParseCrossDeviceAuthenticationCallback callback) {
        if (mCompanionDeviceManager == null) {
            sendNoCompanionErrorCallback(callback);
            return;
        }

        final AgentAuthUserState state = getAgentAuthUserState(userId);
        if (state == null) {
            sendUserNotRunningErrorCallback(callback, userId);
            return;
        }

        final long startTimeMs = mClock.millis();
        state.postIfNeeded(s -> {
            handleParseCrossDeviceAuthenticationRequest(
                    s, encryptedRequest, originatingPackage, extensions, callback, startTimeMs);
        });
    }

    private void handleParseCrossDeviceAuthenticationRequest(
            @NonNull AgentAuthUserState state,
            @NonNull byte[] encryptedRequest,
            @NonNull String originatingPackage,
            @NonNull CrossDeviceAuthenticationExtensions extensions,
            @NonNull IParseCrossDeviceAuthenticationCallback callback,
            long startTimeMs) {
        try {
            final CrossDeviceAuthenticatedMessage message =
                    verifyRequestOrThrow(state, encryptedRequest, originatingPackage, extensions);

            callback.onSuccess(message);
        } catch (RequestNotFoundException e) {
            if (mClock.millis() - startTimeMs < mMaxParseCrossDeviceAuthRetryMs) {
                state.postDelayed(s -> handleParseCrossDeviceAuthenticationRequest(
                        s, encryptedRequest, originatingPackage, extensions, callback,
                        startTimeMs), mParseCrossDeviceAuthRetryIntervalMs);
                return;
            }
            try {
                callback.onError(
                        CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                        e.getMessage());
            } catch (RemoteException re) {
                Slog.e(TAG, "Failed to call callback onError", re);
            }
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
    private CrossDeviceAuthenticatedMessage verifyRequestOrThrow(
            @NonNull AgentAuthUserState state,
            @NonNull byte[] encryptedRequest,
            @NonNull String originatingPackage,
            @NonNull CrossDeviceAuthenticationExtensions extensions)
            throws CrossDeviceAuthenticationException, RequestNotFoundException {
        final UUID uuid;
        try {
            uuid = CrossDeviceAuthenticationSourceDeviceInfo.getUuidFromBytes(encryptedRequest);
        } catch (IllegalArgumentException e) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Invalid request token bytes", e);
        }

        final AgentSessionMap.Request request = state.getAgentSessionList().getRequest(uuid);
        if (request == null) {
            throw new RequestNotFoundException(
                    "Authentication request has expired or does not exist in local cache");
        }
        final CrossDeviceAuthenticationSourceDeviceInfo payload = request.getPayload();

        // timestamp check
        final long now = Instant.now(mClock).toEpochMilli();
        final long messageTime = payload.getTimestamp().toEpochMilli();
        final long validityInterval =
                state.getMessageValidityIntervalMsProvider().getAsLong();
        if (Math.abs(now - messageTime) > validityInterval) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_TIMESTAMP,
                    "Message timestamp is expired: " + messageTime);
        }

        // foreground check
        if (!payload.isCallingPackageInForeground()) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_NOT_IN_FOREGROUND,
                    "Calling package was not in foreground at request time");
        }

        // package & signature checks
        verifyPackageAndSignaturesOrThrow(state.getUserId(), originatingPackage, payload);

        // device specific checks
        verifyDeviceStateOrThrow(request);

        // service specific checks
        verifyExtensionsOrThrow(payload, extensions);

        // resolve DeviceId for the association
        final Key key = request.getKey();
        if (!key.isRemote()) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                    "Unsupported session source type");
        }
        final DeviceId deviceId = state.getAgentMonitor().getDeviceIdForAssociation(key.getId());
        if (deviceId == null) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                    "Failed to resolve device ID for association " + key.getId());
        }

        // remove request if no errors where thrown
        state.getAgentSessionList().removeRequest(request);

        // return public facing message on success
        return mPayloadHelper.toMessage(payload, deviceId);
    }

    private void verifyPackageAndSignaturesOrThrow(
            @UserIdInt int userId,
            String originatingPackage,
            CrossDeviceAuthenticationSourceDeviceInfo payload)
            throws CrossDeviceAuthenticationException {
        try {
            final String originatingCanonical = mPackageManager.currentToCanonicalPackageNames(
                    new String[]{ originatingPackage })[0];
            final String payloadCanonical = mPackageManager.currentToCanonicalPackageNames(
                    new String[]{ payload.getPackageName() })[0];

            if (!originatingCanonical.equals(payloadCanonical)) {
                boolean aliasMatch = false;
                if (payload.getCallingPackageAliases() != null) {
                    for (String alias : payload.getCallingPackageAliases()) {
                        String aliasCanonical = mPackageManager.currentToCanonicalPackageNames(
                                new String[]{ alias })[0];
                        if (originatingCanonical.equals(aliasCanonical)) {
                            aliasMatch = true;
                            break;
                        }
                    }
                }
                if (!aliasMatch) {
                    throw new CrossDeviceAuthenticationException(
                            CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                            "Originating package does not match payload or aliases: "
                                    + payload.getPackageName()
                                    + " (canonical: " + payloadCanonical + ") vs "
                                    + originatingPackage
                                    + " (canonical: " + originatingCanonical + ")");
                }
            }

            final PackageInfo localPackageInfo = mPackageManager.getPackageInfoAsUser(
                    originatingPackage,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES),
                    userId);

            if (localPackageInfo == null || localPackageInfo.signingInfo == null) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                        "Failed to retrieve local package signing info for " + originatingPackage);
            }

            final List<Signature> remoteCurrentSignatures = payload.getCurrentSignatures();
            final List<Signature> remotePastSignatures = payload.getPastSignatures();

            if (remoteCurrentSignatures == null || remoteCurrentSignatures.isEmpty()) {
                 throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                        "No current signatures found in payload for " + originatingPackage);
            }

            // check standard signatures first
            final String standardVerificationError = verifySignatures(
                    localPackageInfo, remoteCurrentSignatures, remotePastSignatures,
                    payload.getSignatureSchemeVersion());
            if (standardVerificationError == null) {
                return;
            }

            // check trusted signer aliases if standard verification fails
            Slog.d(TAG, "Standard signature verification failed: " + standardVerificationError);
            final String trustedSignerError = verifyTrustedCertificate(
                    originatingPackage, remoteCurrentSignatures);
            if (trustedSignerError == null) {
                return;
            }

            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                    "Signature verification failed. \nStandard error: " + standardVerificationError
                            + ". \nTrusted signer error: " + trustedSignerError);
        } catch (PackageManager.NameNotFoundException e) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                    "Package " + originatingPackage + " is not installed on this device", e);
        } catch (Throwable e) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE,
                    "Failed to verify package and signatures", e);
        }
    }

    @Nullable
    private String verifySignatures(
            @NonNull PackageInfo localPackageInfo,
            @NonNull List<Signature> remoteCurrentSignatures,
            @NonNull List<Signature> remotePastSignatures,
            int signatureSchemeVersion) {
        final SigningDetails localDetails = localPackageInfo.signingInfo.getSigningDetails();
        if (remoteCurrentSignatures.size() > 1) {
            // Multiple signers
            if (!localPackageInfo.signingInfo.hasMultipleSigners()) {
                return "Signature mismatch: remote has multiple signers, local does not";
            }
            if (localDetails == null
                    || !Signature.areExactMatch(
                            localDetails,
                            remoteCurrentSignatures.toArray(new Signature[0]))) {
                return "Signature mismatch: multiple signers do not match";
            }
        } else {
            // Single signer case (potentially rotated)
            if (localPackageInfo.signingInfo.hasMultipleSigners()) {
                return "Signature mismatch: remote has single signer, local has multiple";
            }
            try {
                final SigningDetails remoteDetails = new SigningDetails(
                        remoteCurrentSignatures.toArray(new Signature[0]),
                        signatureSchemeVersion,
                        remotePastSignatures.toArray(new Signature[0])
                );
                if (localDetails == null || !localDetails.hasCommonAncestor(remoteDetails)) {
                    return "Signature mismatch: apps do not share a common ancestor";
                }
            } catch (CertificateException e) {
                return "Failed to reconstruct remote signing details: " + e.getMessage();
            }
        }

        return null;
    }

    @Nullable
    private String verifyTrustedCertificate(
            @NonNull String localPackageName,
            @NonNull List<Signature> remoteSignatures) {
        try {
            final PackageManager.Property property = mPackageManager.getProperty(
                    AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES,
                    localPackageName);
            if (property == null || !property.isString()) {
                return "Trusted certificates property is missing or invalid";
            }

            final String value = property.getString();
            if (value == null || value.isEmpty()) {
                return "Trusted certificates property is empty";
            }
            final String[] trustedCerts = value.split(",");
            if (trustedCerts.length > AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES) {
                Slog.w(TAG, "Too many trusted certificates specified for " + localPackageName
                        + ". Max allowed is "
                        + AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES
                        + ". Only the first "
                        + AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES
                        + " will be checked.");
            }

            final int limit = Math.min(
                    trustedCerts.length,
                    AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES);
            for (int i = 0; i < limit; i++) {
                String trustedCert = trustedCerts[i];
                String cleanTrusted = trustedCert.trim().replace(":", "").toUpperCase();
                for (Signature remoteSig : remoteSignatures) {
                    String remoteHash = getSha256Fingerprint(remoteSig);
                    if (cleanTrusted.equals(remoteHash)) {
                        Slog.d(TAG, "Trusted certificate matched remote signature");
                        return null;
                    }
                }
            }

            return "None of the trusted certificates matched the remote signature";
        } catch (PackageManager.NameNotFoundException e) {
            return "Trusted certificates property not found in manifest";
        } catch (Throwable e) {
            return "Failed to parse trusted certificates: " + e.getMessage();
        }
    }

    private void verifyDeviceStateOrThrow(AgentSessionMap.Request request)
            throws CrossDeviceAuthenticationException {
        final CrossDeviceAuthenticationSourceDeviceInfo payload = request.getPayload();
        final AgentSession agentSession = request.getSession();

        if (payload.isDeviceWatch()) {
            final boolean authPassed = payload.isDeviceSecure() && !payload.isDeviceLocked();
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Watch must be secure and unlocked");
            }
        } else if (payload.isDevicePc()) {
            final boolean authPassed = payload.isDeviceSecure() && !payload.isDeviceLocked();
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Desktop must be secure and unlocked");
            }
        } else if (payload.isDeviceAutomotive()) {
            boolean autoUnlocked = payload.isDeviceSecure() && !payload.isDeviceLocked();
            boolean phoneUnlockedRecently = agentSession.hasStrongAuthSinceConnection();

            final boolean authPassed = autoUnlocked || phoneUnlockedRecently;
            if (!authPassed) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                        "Automotive must be secure and unlocked, or phone must be unlocked"
                            + " recently");
            }
        } else {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                    "Unsupported device type");
        }
    }

    private void verifyExtensionsOrThrow(
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo payload,
            @Nullable CrossDeviceAuthenticationExtensions extensions)
            throws CrossDeviceAuthenticationException {
        if (extensions == null) {
            return;
        }

        for (ProtectedServiceExtensions extension : mExtensions) {
            if (extension.isRequired(extensions)) {
                extension.verify(payload);
            }
        }
    }

    private static String getSha256Fingerprint(@NonNull Signature signature) {
        try {
            final MessageDigest md = MessageDigest.getInstance("SHA-256");
            final byte[] digest = md.digest(signature.toByteArray());
            final StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            Slog.e(TAG, "SHA-256 not available", e);
            return "";
        }
    }

    private static void sendNoCompanionErrorCallback(
            @NonNull ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            callback.onError(
                    CrossDeviceAuthenticationException
                            .ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT,
                    "CompanionDeviceManager is not available");
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to call callback onError", re);
        }
    }

    private static void sendNoCompanionErrorCallback(
            @NonNull IParseCrossDeviceAuthenticationCallback callback) {
        try {
            callback.onError(
                    CrossDeviceAuthenticationException
                            .ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT,
                    "CompanionDeviceManager is not available");
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to call callback onError", re);
        }
    }

    private static void sendUserNotRunningErrorCallback(
            @NonNull ICreateCrossDeviceAuthenticationCallback callback, @UserIdInt int userId) {
        try {
            callback.onError(
                    CrossDeviceAuthenticationException.ERROR_UNKNOWN,
                    "User " + userId + " is not running or initialized");
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to call callback onError", re);
        }
    }

    private static void sendUserNotRunningErrorCallback(
            @NonNull IParseCrossDeviceAuthenticationCallback callback, @UserIdInt int userId) {
        try {
            callback.onError(
                    CrossDeviceAuthenticationException.ERROR_UNKNOWN,
                    "User " + userId + " is not running or initialized");
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to call callback onError", re);
        }
    }

    /**
     * Internal exception thrown when an authentication request is not found in the local cache.
     * This is retryable until the max retry duration is exceeded, at which point
     * {@link CrossDeviceAuthenticationException#ERROR_SERIALIZATION_FAILED} is returned to callers.
     *
     * This can be deleted once CDM supports confirmation of the payload delivery.
     */
    @VisibleForTesting
    static class RequestNotFoundException extends Exception {
        RequestNotFoundException(@NonNull String message) {
            super(message);
        }
    }

    /** System service lifecycle for {@link AgentAuthService}. */
    public static final class Lifecycle extends SystemService {
        private final AgentAuthService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);

            mService = new AgentAuthService(context, SystemClock.elapsedRealtimeClock());
        }

        @Override
        public void onStart() {
            LocalServices.addService(AgentAuthServiceInternal.class, mService);
            mService.start();
        }

        @Override
        public void onUserStarting(@NonNull TargetUser user) {
            final int userId = user.getUserIdentifier();
            Slog.i(TAG, "onUserStarting: " + userId);
            mService.onUserStarting(userId);
        }

        @Override
        public void onUserStopped(@NonNull TargetUser user) {
            final int userId = user.getUserIdentifier();
            Slog.i(TAG, "onUserStopped: " + userId);
            mService.onUserStopped(userId);
        }
    }
}
