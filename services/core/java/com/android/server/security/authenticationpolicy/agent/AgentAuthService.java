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

import android.annotation.Hide;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.Flags;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.os.RemoteException;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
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
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;
import com.android.server.security.authenticationpolicy.agent.extensions.impl.ComputerControlExtension;

import java.time.Clock;
import java.time.Instant;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;

import com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsInternal;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;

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

    private final Context mContext;
    private final Handler mHandler;
    private final StrongAuthListener mStrongAuthListener;

    private LockSettingsInternal mLockSettings;
    private PackageManager mPackageManager;
    private BiometricManager mBiometricManager;
    private KeyguardManager mKeyguardManager;
    private CompanionDeviceManager mCompanionDeviceManager;
    private AuthenticationPolicySettingsInternal mSettings;

    private final Clock mClock;
    private final LongSupplier mMessageValidityIntervalMsProvider;
    private CDMAgentMonitor mAgentMonitor;
    private int mCurrentUserId = UserHandle.USER_NULL;

    // session list, writes must be done on the Handler
    private AgentSessionMap mAgentSessionList;
    private CrossDeviceAuthenticatedMessageParser mPayloadHelper;

    private List<ProtectedServiceExtensions> mExtensions =
            List.of(new ComputerControlExtension());

    AgentAuthService(@NonNull Context context, @NonNull Handler handler,
            @NonNull Clock clock) {
        mContext = context;
        mHandler = handler;
        mClock = clock;
        mMessageValidityIntervalMsProvider = () -> {
            int minutes = mSettings != null
                    ? mSettings.getCrossDeviceMessageValidityIntervalMinutes(
                            UserHandle.of(mCurrentUserId))
                    : DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;
            return TimeUnit.MINUTES.toMillis(minutes);
        };
        mAgentSessionList = new AgentSessionMap(
                mContext, mClock, mMessageValidityIntervalMsProvider, mCurrentUserId);
        mStrongAuthListener = new StrongAuthListener(mHandler, (@UserIdInt int userId) -> {
            if (mCurrentUserId == userId) {
                mAgentSessionList.updateSessionsForStrongAuth();
            }
        });
    }

    /** Start the service start monitoring for connected agents and init for current user. */
    void start() {
        mHandler.post(() -> {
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
                            AuthenticationPolicySettingsInternal.class),
                    ActivityManager.getCurrentUser());

        });
    }

    @VisibleForTesting
    void start(@NonNull LockSettingsInternal lockSettings,
            @NonNull PackageManager packageManager,
            @NonNull BiometricManager biometricManager,
            @NonNull KeyguardManager keyguardManager,
            @Nullable CompanionDeviceManager companionDeviceManager,
            @NonNull CrossDeviceAuthenticatedMessageParser payloadHelper,
            @Nullable AuthenticationPolicySettingsInternal settings, // can be non-null after flag
            @UserIdInt int initialUserId) {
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

        initInBackgroundForUser(initialUserId);
    }

    /** Refresh data for the given user (call when the foreground user changes). */
    void initInBackgroundForUser(@UserIdInt int userId) {
        postIfNeeded(() -> {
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
        mAgentSessionList = new AgentSessionMap(
                mContext, mClock, mMessageValidityIntervalMsProvider, mCurrentUserId);
        mHandler.removeCallbacksAndMessages(null);
        Slog.d(TAG, "Reset sessions / dropped all pending updates");

        // subscribe to events for this new user
        if (userId >= 0 && mCompanionDeviceManager != null) {
            Slog.d(TAG, "Start listening for associated agents with user: " + mCurrentUserId);

            mAgentMonitor = new CDMAgentMonitor(mHandler, userId,
                    mCompanionDeviceManager, new CDMAgentMonitor.Listener() {
                @Override
                public void onAgentConnectionStarted(int associationId) {
                    AgentAuthService.this.onAgentConnectionStarted(associationId);
                }

                @Override
                public void onAgentConnectionStopped(int associationId) {
                    AgentAuthService.this.onAgentConnectionStopped(associationId);
                }

                @Override
                public void onMessageReceived(int associationId, byte[] message) {
                    AgentAuthService.this.onMessageReceived(associationId, message);
                }
            });
            mAgentMonitor.start();
        } else {
            Slog.d(TAG, "Not starting agent monitor for user: " + userId
                    + " (CompanionDeviceManager is null or user id is invalid)");
        }
    }

    private boolean hasRecentStrongAuth(@IntRange(from = 0) int intervalMillis) {
        try {
            final long now = mClock.millis();
            final long maxInterval = TimeUnit.MINUTES.toMillis(mSettings != null
                    ? mSettings.getCrossDeviceLastStrongAuthenticationIntervalMinutes(
                            UserHandle.of(mCurrentUserId))
                    : DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES);
            final long interval = intervalMillis > 0 ? Math.min(intervalMillis,
                    maxInterval) : maxInterval;
            final long lastAuthTime = mBiometricManager.getLastAuthenticationTime(mCurrentUserId,
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            | BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return lastAuthTime > 0 && (now - lastAuthTime) < interval;
        } catch (Exception e) {
            Slog.e(TAG, "Unable to determine last auth time", e);
        }

        return false;
    }

    @VisibleForTesting
    void onAgentConnectionStarted(int associationId) {
        postIfNeeded(() -> {
            Slog.d(TAG, "Start remote session for associationId: " + associationId);
            mAgentSessionList.put(Key.ofRemote(associationId),
                    new AgentSession(mCurrentUserId, Instant.now(mClock), hasRecentStrongAuth(0)));
        });
    }

    @VisibleForTesting
    void onAgentConnectionStopped(int associationId) {
        postIfNeeded(() -> {
            Slog.d(TAG, "End remote session (if any) for associationId: " + associationId);
            mAgentSessionList.remove(Key.ofRemote(associationId));
        });
    }

    @VisibleForTesting
    void onMessageReceived(int associationId, byte[] message) {
        onMessageReceived(associationId, message, mClock.millis());
    }

    @VisibleForTesting
    void onMessageReceived(int associationId, byte[] message, long timestamp) {
        postIfNeeded(() -> {
            try {
                final Key key = Key.ofRemote(associationId);
                final CrossDeviceAuthenticationSourceDeviceInfo info =
                        mPayloadHelper.deserialize(message);

                mAgentSessionList.put(key, info, timestamp);
                Slog.d(TAG, "Cached payload for UUID: " + info.getUuid());
            } catch (Throwable t) {
                Slog.e(TAG, "Failed to parse received message", t);
            }
        });
    }

    @Override
    public void createCrossDeviceAuthenticationRequest(
            UUID associationToken,
            String requestingPackageName,
            ICreateCrossDeviceAuthenticationCallback callback) {
        mHandler.post(() -> {
            handleCreateCrossDeviceAuthenticationRequest(
                    associationToken, requestingPackageName, callback);
        });
    }

    private void handleCreateCrossDeviceAuthenticationRequest(
            UUID associationToken,
            String requestingPackageName,
            ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            if (mAgentMonitor == null) {
                throw new CrossDeviceAuthenticationException(
                        CrossDeviceAuthenticationException
                                .ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT,
                        "CompanionDeviceManager is not available");
            }

            final AssociationInfo associationInfo =
                    mAgentMonitor.getAssociationByAssociationTokenOrThrow(associationToken);
            final UUID uuid = UUID.randomUUID();
            final byte[] payload = mPayloadHelper.serializeDeviceState(
                    uuid, UserHandle.of(mCurrentUserId), requestingPackageName,
                    associationInfo, mExtensions);

            mAgentMonitor.sendInitiateAuthMessage(associationInfo, payload);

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
            CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            DeviceId deviceId,
            boolean shouldSendToRemote,
            ICreateCrossDeviceAuthenticationCallback callback) {
        mHandler.post(() -> {
            handleCreateTestCrossDeviceAuthenticationRequest(
                    deviceProps, deviceId, shouldSendToRemote, callback);
        });
    }

    private void handleCreateTestCrossDeviceAuthenticationRequest(
            CrossDeviceAuthenticationSourceDeviceInfo deviceProps,
            DeviceId deviceId,
            boolean shouldSendToRemote,
            ICreateCrossDeviceAuthenticationCallback callback) {
        try {
            enforceTestPermission();

            final int associationId = getAssociationIdForTestRequest(deviceId);
            final byte[] payload = mPayloadHelper.serializeSimulatedDeviceState(deviceProps);

            if (shouldSendToRemote) {
                if (mAgentMonitor == null) {
                    throw new CrossDeviceAuthenticationException(
                            CrossDeviceAuthenticationException
                                    .ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT,
                            "CompanionDeviceManager is not available");
                }

                try {
                    mAgentMonitor.sendInitiateAuthMessage(associationId, payload);
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to send test message to remote device: assocId=" + associationId, e);
                }
            } else {
                // Register simulated session connection to enable parsing of this test request
                mAgentSessionList.put(Key.ofRemote(associationId),
                        new AgentSession(mCurrentUserId, Instant.now(mClock), hasRecentStrongAuth(0)));

                onMessageReceived(associationId, payload, deviceProps.getTimestamp().toEpochMilli());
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
            byte[] encryptedRequest,
            String originatingPackage,
            CrossDeviceAuthenticationExtensions extensions,
            IParseCrossDeviceAuthenticationCallback callback) {
        mHandler.post(() -> {
            handleParseCrossDeviceAuthenticationRequest(
                    encryptedRequest, originatingPackage, extensions, callback);
        });
    }

    private void handleParseCrossDeviceAuthenticationRequest(
            byte[] encryptedRequest,
            String originatingPackage,
            CrossDeviceAuthenticationExtensions extensions,
            IParseCrossDeviceAuthenticationCallback callback) {
        try {
            final CrossDeviceAuthenticatedMessage message =
                    verifyRequestOrThrow(encryptedRequest, originatingPackage, extensions);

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
    private CrossDeviceAuthenticatedMessage verifyRequestOrThrow(
            byte[] encryptedRequest,
            String originatingPackage,
            CrossDeviceAuthenticationExtensions extensions)
            throws CrossDeviceAuthenticationException {
        if (mAgentMonitor == null) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT,
                    "CompanionDeviceManager is not available");
        }

        final UUID uuid;
        try {
            uuid = CrossDeviceAuthenticationSourceDeviceInfo.getUuidFromBytes(encryptedRequest);
        } catch (IllegalArgumentException e) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Invalid request token bytes", e);
        }

        final AgentSessionMap.Request request = mAgentSessionList.getRequest(uuid);
        if (request == null) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Authentication request has expired or does not exist in local cache");
        }
        final CrossDeviceAuthenticationSourceDeviceInfo payload = request.getPayload();

        // timestamp check
        final long now = Instant.now(mClock).toEpochMilli();
        final long messageTime = payload.getTimestamp().toEpochMilli();
        if (Math.abs(now - messageTime) > mMessageValidityIntervalMsProvider.getAsLong()) {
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
        verifyPackageAndSignaturesOrThrow(originatingPackage, payload);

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
        final DeviceId deviceId = mAgentMonitor.getDeviceIdForAssociation(key.getId());
        if (deviceId == null) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED,
                    "Failed to resolve device ID for association " + key.getId());
        }

        // remove request if no errors where thrown
        mAgentSessionList.removeRequest(request);

        // return public facing message on success
        return mPayloadHelper.toMessage(payload, deviceId);
    }

    private void verifyPackageAndSignaturesOrThrow(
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

            final PackageInfo localPackageInfo = mPackageManager.getPackageInfo(
                    originatingPackage,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));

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
            if (trustedCerts.length > 5) {
                Slog.w(TAG, "Too many trusted certificates specified for " + localPackageName
                        + ". Max allowed is 5. Only the first 5 will be checked.");
            }

            final int limit = Math.min(trustedCerts.length, 5);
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

    private void postIfNeeded(@NonNull Runnable runnable) {
        if (Looper.myLooper() == mHandler.getLooper()) {
            runnable.run();
        } else {
            mHandler.post(runnable);
        }
    }

    /** System service lifecycle for {@link AgentAuthService}. */
    public static final class Lifecycle extends SystemService {
        private final AgentAuthService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);

            mService = new AgentAuthService(context,
                    new Handler(BackgroundThread.getHandler().getLooper()),
                    SystemClock.elapsedRealtimeClock());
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
