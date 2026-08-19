/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.security.trusttoken;

import static android.security.trusttoken.TrustTokenVerificationResult.FAILURE_CHALLENGE_INCORRECT;
import static android.security.trusttoken.TrustTokenVerificationResult.FAILURE_SIGNATURE_INVALID;
import static android.security.trusttoken.TrustTokenVerificationResult.FAILURE_UNKNOWN;
import static android.security.trusttoken.TrustTokenVerificationResult.SUCCESS;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.StatsManager;
import android.app.StatsManager.PullAtomMetadata;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.OutcomeReceiver;
import android.os.ParcelFileDescriptor;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.Trace;
import android.security.trusttoken.ITrustTokenManager;
import android.security.trusttoken.TrustConfiguration;
import android.security.trusttoken.TrustToken;
import android.security.trusttoken.TrustTokenIdentitySet;
import android.security.trusttoken.TrustTokenUnavailableException;
import android.security.trusttoken.TrustTokenVerificationResult;
import android.security.trusttoken.TrustTokenWithChallenge;
import android.util.Base64;
import android.util.IndentingPrintWriter;
import android.util.Pair;
import android.util.Slog;
import android.util.StatsEvent;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.Clock;
import com.android.internal.util.ConcurrentUtils;
import com.android.server.SystemService;

import com.google.android.security.trusttoken.TrustAnchor;
import com.google.android.security.trusttoken.TrustTokenInvalidSignatureException;
import com.google.android.security.trusttoken.TrustTokenPolicy;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/** A service that manages trust tokens. */
public class TrustTokenManagerService extends SystemService {
    private static final String TAG = "TrustTokenManagerService";
    private static final int MAX_TOKEN_NUM_PER_TYPE = 5000;
    private static final int LOW_INVENTORY_THRESHOLD = 10;
    private static final int MASTER_KEY_INCARNATION_BYTES = 8;
    private static final Duration SYSTEM_UP_TO_DATE_THRESHOLD = Duration.ofDays(183);

    private final Context mContext;
    private final Stub mBinder;
    // The initialization requires JobScheduler, therefore it can only happen after
    // PHASE_SYSTEM_SERVICES_READY.
    private final AtomicBoolean mCanInitialize = new AtomicBoolean(false);
    private final AtomicBoolean mInitialized = new AtomicBoolean(false);
    private final Object mInitializationLock = new Object();
    @Nullable Impl mImpl;

    /**
     * Creates a new instance of {@link TrustTokenManagerService}.
     *
     * @param context The {@link Context} of the service.
     */
    public TrustTokenManagerService(Context context) {
        super(context);
        mContext = context;
        mBinder = new Stub(context);
    }

    @VisibleForTesting
    TrustTokenManagerService(
            Context context,
            TrustTokenMasterKey masterKey,
            TrustTokenDatabase database,
            Clock clock) {
        super(context);
        mContext = context;
        mBinder = new Stub(context);
        mInitialized.set(true);
        mImpl = new Impl(context, masterKey, database, clock);
    }

    @Override
    public void onStart() {
        Slog.i(TAG, "Starting TrustTokenManagerService");
        publishBinderService(Context.TRUST_TOKEN_SERVICE, mBinder);
        publishLocalService(TrustTokenManagerInternal.class, mInternal);
    }

    @Override
    public void onBootPhase(@BootPhase int phase) {
        if (phase == PHASE_SYSTEM_SERVICES_READY) {
            var statsManager = mContext.getSystemService(StatsManager.class);
            statsManager.setPullAtomCallback(
                    MetricsLogger.TrustTokenState.ATOM_TAG,
                    new PullAtomMetadata.Builder().setCoolDownMillis(60000).build(),
                    ConcurrentUtils.DIRECT_EXECUTOR,
                    new PullTrustTokenState());
            mCanInitialize.set(true);
            if (android.security.Flags.talismanServiceEagerInit()) {
                var filter = new IntentFilter();
                filter.addAction(Intent.ACTION_BOOT_COMPLETED);
                filter.setPriority(IntentFilter.SYSTEM_LOW_PRIORITY);
                mContext.registerReceiver(
                        new BroadcastReceiver() {
                            @Override
                            public void onReceive(Context context, Intent intent) {
                                try {
                                    impl();
                                } catch (TrustTokenUnavailableException e) {
                                    Slog.e(TAG, "Failed to initialize eagerly: " + e);
                                }
                            }
                        },
                        filter,
                        Context.RECEIVER_NOT_EXPORTED);
            }
        }
    }

    @VisibleForTesting
    Binder getBinder() {
        return mBinder;
    }

    @VisibleForTesting
    TrustTokenManagerInternal getInternal() {
        return mInternal;
    }

    @VisibleForTesting
    @NonNull
    Impl impl() {
        if (mInitialized.get()) {
            return mImpl;
        }
        if (!mCanInitialize.get()) {
            throw new TrustTokenUnavailableException(
                    TrustTokenUnavailableException.ERROR_BOOT_NOT_COMPLETE,
                    "TrustTokenManager is not available until the boot is complete");
        }
        // Short-circuit if there's no provider.
        var provider = TrustTokenProvider.getServiceProvider(mContext);
        if (provider == null) {
            Slog.e(TAG, "No provider found. Not initializing.");
            throw new TrustTokenUnavailableException(
                    TrustTokenUnavailableException.ERROR_NO_PROVIDER, "no provider found");
        }
        Slog.i(TAG, "Initializing...");
        synchronized (mInitializationLock) {
            if (mInitialized.get()) {
                return mImpl;
            }
            mImpl = new Impl(mContext);
            mInitialized.set(true);
            Slog.i(TAG, "Initialized.");
            return mImpl;
        }
    }

    private class Impl {
        private static final String DATABASE_NAME = "trust_token";
        private static final String MASTER_KEY_PREFIX = "trust_token_";

        private final Context mContext;
        private final TrustTokenDatabase mDatabase;
        private final Clock mClock;
        private final TrustTokenRefreshService.Scheduler mRefreshScheduler;
        private final TrustTokenCleanUpService.Scheduler mCleanUpScheduler;
        private TrustTokenMasterKey mMasterKey;
        private final ReadWriteLock mMasterKeyLock = new ReentrantReadWriteLock();
        private final Lock mMasterKeyReadLock = mMasterKeyLock.readLock();
        private TrustAnchor mTrustAnchor;
        private Instant mTrustAnchorUpdatedAt = Instant.EPOCH;
        private final ReadWriteLock mTrustAnchorLock = new ReentrantReadWriteLock();
        private final Lock mTrustAnchorReadLock = mTrustAnchorLock.readLock();
        private boolean mAuthorityFallback = false;
        private int mNumRootKey = 0;
        private boolean mRefillOnLowInventory =
                android.security.Flags.talismanRefillOnLowInventory();
        // The estimated number of available tokens. This is only used to facilitate the scheduling
        // of the refills. It's lightweight but inaccurate. Do not use it for other purposes.
        private final AtomicInteger mEstimatedTokenInventory = new AtomicInteger(0);
        private boolean mEnableAdaptiveRefill = android.security.Flags.talismanAdaptiveRefill();
        private final TrustTokenAdaptiveRefill mAdaptiveRefill;

        Impl(Context context) {
            this(
                    context,
                    /* masterKey= */ null,
                    TrustTokenSqliteDatabase.create(
                            context, context.getDatabasePath(DATABASE_NAME), Clock.SYSTEM_CLOCK),
                    Clock.SYSTEM_CLOCK);
        }

        Impl(
                Context context,
                TrustTokenMasterKey masterKey,
                TrustTokenDatabase database,
                Clock clock) {
            mDatabase = database;
            if (masterKey == null) {
                byte[] incarnation = mDatabase.getMasterKeyIncarnation();
                if (incarnation == null) {
                    incarnation = newIncarnation();
                    // Update the incarnation in the database before generating the key to avoid
                    // leaked keys.
                    database.updateMasterKeyIncarnation(incarnation);
                    masterKey =
                            TrustTokenMasterKey.generateMasterKey(
                                    context, masterKeyPrefix(incarnation));
                } else {
                    masterKey =
                            TrustTokenMasterKey.fromKeyStore(context, masterKeyPrefix(incarnation));
                    if (masterKey == null) {
                        scheduleRepair(context);
                    }
                }
            }
            mMasterKey = masterKey;
            mClock = clock;
            mContext = context;
            mRefreshScheduler = new TrustTokenRefreshService.Scheduler(context, clock);
            mRefreshScheduler.scheduleRegularRefresh();
            mCleanUpScheduler = new TrustTokenCleanUpService.Scheduler(context);
            mCleanUpScheduler.scheduleRegularCleanUp();
            if (mEnableAdaptiveRefill) {
                mAdaptiveRefill = new TrustTokenAdaptiveRefill(clock, mDatabase, mRefreshScheduler);
            } else {
                mAdaptiveRefill = null;
            }

            TrustConfiguration configuration = mDatabase.getTrustConfiguration();
            if (configuration != null) {
                try {
                    updateTrustAnchor(configuration);
                } catch (IllegalArgumentException e) {
                    Slog.e(TAG, "invalid trust configuration: " + e);
                }
            } else {
                Slog.w(TAG, "Trust anchor not available upon initialization");
            }

            if (mRefillOnLowInventory) {
                mEstimatedTokenInventory.set(
                        mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
            }
        }

        @TrustTokenVerificationResult.AttestationLevel
        private int policyToAttestationLevel(TrustTokenPolicy policy) {
            return switch (policy) {
                case TrustTokenPolicy.VERIFIED_DEVICE_STRONG ->
                        TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG;
                case TrustTokenPolicy.VERIFIED_DEVICE ->
                        TrustTokenVerificationResult.ATTESTATION_LEVEL_WEAK;
                default -> TrustTokenVerificationResult.ATTESTATION_LEVEL_NOT_SET;
            };
        }

        TrustTokenWithChallenge acquireVerifiedDeviceToken(byte[] challenge) {
            Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "acquireVerifiedDeviceToken");
            try {
                var logger =
                        new MetricsLogger.AcquireTokenCalled()
                                .setTokenType(MetricsLogger.AcquireTokenCalled.TYPE_DEVICE);
                TrustTokenSetWithKey setWithKey;
                try {
                    setWithKey = mDatabase.getTrustTokenSet(TrustTokenSet.TYPE_VERIFIED_DEVICE);
                } catch (TrustTokenUnavailableException e) {
                    logger.setOutcome(MetricsLogger.AcquireTokenCalled.OUTCOME_TOKEN_EXHAUSTED)
                            .log();
                    mRefreshScheduler.scheduleUrgentRefresh();
                    throw e;
                }
                mTrustAnchorReadLock.lock();
                try {
                    try (var token =
                            new com.google.android.security.trusttoken.TrustToken(
                                    getTrustAnchor(), setWithKey.getTokenSet().getEncoded())) {
                        // No exception means the token is valid.
                    } catch (IllegalArgumentException e) {
                        Slog.e(TAG, "Fetched an invalid token: " + e.toString());
                        // Since the tokens are fetched in a batch, we are likely to have a large
                        // amount of invalid tokens. We return immediately to avoid keeping the
                        // client waiting.
                        //
                        // Note that the database doesn't return expired tokens, so this only
                        // happens when something goes wrong.
                        throw new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_INVALID_TOKENS,
                                "Cannot acquire valid tokens. Consider the service unavailable.",
                                e);
                    }
                } catch (TrustTokenUnavailableException e) {
                    if (e.getErrorCode() == TrustTokenUnavailableException.ERROR_NO_VALID_ANCHOR) {
                        logger.setOutcome(
                                        MetricsLogger.AcquireTokenCalled.OUTCOME_ANCHOR_UNAVAILABLE)
                                .log();
                    } else if (e.getErrorCode()
                            == TrustTokenUnavailableException.ERROR_INVALID_TOKENS) {
                        logger.setOutcome(MetricsLogger.AcquireTokenCalled.OUTCOME_TOKEN_INVALID)
                                .log();
                    }
                    throw e;
                } finally {
                    mTrustAnchorReadLock.unlock();
                }
                byte[] challengeResponse;
                mMasterKeyReadLock.lock();
                try {
                    challengeResponse = getMasterKey().sign(setWithKey.getKey(), challenge);
                } catch (TrustTokenUnavailableException e) {
                    if (e.getErrorCode() == TrustTokenUnavailableException.ERROR_MASTER_KEY) {
                        scheduleRepair(mContext);
                    }
                    throw e;
                } catch (IllegalArgumentException e) {
                    Slog.e(TAG, "Invalid token key: " + e.toString());
                    throw new TrustTokenUnavailableException(
                            TrustTokenUnavailableException.ERROR_INVALID_TOKENS,
                            "Cannot acquire valid tokens. Consider the service unavailable.",
                            e);
                } finally {
                    mMasterKeyReadLock.unlock();
                }
                logger.setOutcome(MetricsLogger.AcquireTokenCalled.OUTCOME_SUCCESS).log();
                if (mEnableAdaptiveRefill) {
                    mAdaptiveRefill.onTokenUsed();
                }
                if (mRefillOnLowInventory) {
                    if (mEstimatedTokenInventory.decrementAndGet() < LOW_INVENTORY_THRESHOLD) {
                        mRefreshScheduler.scheduleLowInventoryRefresh();
                    }
                }
                return new TrustTokenWithChallenge(
                        setWithKey.getTokenSet().asVerifiedDeviceToken(), challengeResponse);
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
            }
        }

        TrustTokenVerificationResult verifyTrustTokenAndChallenge(
                TrustToken token, byte[] remoteResponse, byte[] expectedChallenge) {
            // TODO(b/418280383): Replace with correct permissions.
            Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "verifyTrustTokenAndChallenge");
            try {
                var logger = new MetricsLogger.VerifyTokenCalled();
                mTrustAnchorReadLock.lock();
                try {
                    try (var parsedToken =
                            new com.google.android.security.trusttoken.TrustToken(
                                    getTrustAnchor(), token.encoded())) {
                        var policy = parsedToken.getPolicy();
                        logger.setPolicy(policy);
                        if (policy != TrustTokenPolicy.VERIFIED_DEVICE
                                && policy != TrustTokenPolicy.VERIFIED_DEVICE_STRONG) {
                            // The method only takes a verified device token. Identity tokens should
                            // be verified with |verifyIdentityTokens| after the device is
                            // authenticated.
                            logger.setOutcome(
                                            MetricsLogger.VerifyTokenCalled.OUTCOME_INVALID_POLICY)
                                    .log();
                            throw new IllegalArgumentException("not a verified device token");
                        }
                        if (parsedToken.verifyChallenge(expectedChallenge, remoteResponse)) {
                            logger.setOutcome(MetricsLogger.VerifyTokenCalled.OUTCOME_SUCCESS)
                                    .log();
                            return new TrustTokenVerificationResult.Builder()
                                    .setResultCode(SUCCESS)
                                    .setAttestationLevel(policyToAttestationLevel(policy))
                                    .setCallingPackageName(parsedToken.getCallingPackageName())
                                    .setIsCallingPackageSystem(parsedToken.isCallingPackageSystem())
                                    .build();
                        } else {
                            logger.setOutcome(
                                            MetricsLogger.VerifyTokenCalled
                                                    .OUTCOME_CHALLENGE_INCORRECT)
                                    .log();
                            return new TrustTokenVerificationResult.Builder()
                                    .setResultCode(FAILURE_CHALLENGE_INCORRECT)
                                    .build();
                        }
                    } catch (TrustTokenInvalidSignatureException e) {
                        logger.setOutcome(MetricsLogger.VerifyTokenCalled.OUTCOME_SIGNATURE_INVALID)
                                .log();
                        Slog.e(TAG, "Trust token signature error: " + e.toString());
                        return new TrustTokenVerificationResult.Builder()
                                .setResultCode(FAILURE_SIGNATURE_INVALID)
                                .build();
                    } catch (IllegalArgumentException e) {
                        logger.setOutcome(MetricsLogger.VerifyTokenCalled.OUTCOME_FAILURE_UNKNOWN)
                                .log();
                        Slog.e(TAG, "Failed to verify the trust token: " + e.toString());
                        return new TrustTokenVerificationResult.Builder()
                                .setResultCode(FAILURE_UNKNOWN)
                                .build();
                    } catch (TrustTokenUnavailableException e) {
                        if (e.getErrorCode()
                                == TrustTokenUnavailableException.ERROR_NO_VALID_ANCHOR) {
                            logger.setOutcome(
                                            MetricsLogger.VerifyTokenCalled
                                                    .OUTCOME_ANCHOR_UNAVAILABLE)
                                    .log();
                            mRefreshScheduler.scheduleUrgentRefresh();
                        }
                        throw e;
                    }
                } finally {
                    mTrustAnchorReadLock.unlock();
                }
            } finally {
                Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
            }
        }

        boolean canVerifyTokens() {
            mTrustAnchorReadLock.lock();
            try {
                getTrustAnchor();
                // No exception is good.
                return true;
            } catch (TrustTokenUnavailableException unused) {
                return false;
            } finally {
                mTrustAnchorReadLock.unlock();
            }
        }

        void adaptiveRefillTokens(
                TrustTokenProvider provider,
                CancellationSignal cancellation,
                OutcomeReceiver<Void, Throwable> callback) {
            if (!mEnableAdaptiveRefill) {
                throw new UnsupportedOperationException("adaptive refill not enabled");
            }
            mAdaptiveRefill.refill(
                    (num, adaptiveCallback) -> {
                        refillTokens(provider, num, cancellation, adaptiveCallback);
                    },
                    callback);
        }

        void refillTokens(
                TrustTokenProvider provider,
                int num,
                CancellationSignal cancellation,
                OutcomeReceiver<Void, Throwable> callback) {
            final int traceCookie = System.identityHashCode(cancellation);
            Trace.asyncTraceForTrackBegin(
                    Trace.TRACE_TAG_SYSTEM_SERVER, "TrustToken", "refillTokens", traceCookie);
            OutcomeReceiver<Void, Throwable> wrappedCallback =
                    new OutcomeReceiver<Void, Throwable>() {
                        @Override
                        public void onResult(Void result) {
                            Trace.asyncTraceForTrackEnd(
                                    Trace.TRACE_TAG_SYSTEM_SERVER, "TrustToken", traceCookie);
                            callback.onResult(result);
                        }

                        @Override
                        public void onError(Throwable error) {
                            Trace.asyncTraceForTrackEnd(
                                    Trace.TRACE_TAG_SYSTEM_SERVER, "TrustToken", traceCookie);
                            callback.onError(error);
                        }
                    };
            List<TrustTokenKey> keys;
            TrustTokenBatchAttestation attestation;
            try {
                long startMs = mClock.elapsedRealtime();
                Trace.asyncTraceForTrackBegin(
                        Trace.TRACE_TAG_SYSTEM_SERVER,
                        "TrustToken",
                        "generatePerTokenKeys",
                        traceCookie);
                Pair<List<TrustTokenKey>, TrustTokenBatchAttestation> keysAndAttestation;
                mMasterKeyReadLock.lock();
                try {
                    keysAndAttestation = getMasterKey().generatePerTokenKeys(num, cancellation);
                } finally {
                    mMasterKeyReadLock.unlock();
                    Trace.asyncTraceForTrackEnd(
                            Trace.TRACE_TAG_SYSTEM_SERVER, "TrustToken", traceCookie);
                }
                keys = keysAndAttestation.first;
                attestation = keysAndAttestation.second;
                Slog.i(
                        TAG,
                        "Generated "
                                + num
                                + " keys in "
                                + (mClock.elapsedRealtime() - startMs)
                                + "ms");
                cancellation.throwIfCanceled();
            } catch (OperationCanceledException e) {
                Slog.i(TAG, "Refill cancelled");
                wrappedCallback.onError(e);
                return;
            } catch (TrustTokenUnavailableException e) {
                Slog.i(TAG, "Unavailable: " + e);
                if (e.getErrorCode() == TrustTokenUnavailableException.ERROR_MASTER_KEY) {
                    scheduleRepair(mContext);
                }
                wrappedCallback.onError(e);
                return;
            }
            CancellationSignal remoteCancellation =
                    provider.requestVerifiedDeviceTokens(
                            keys,
                            attestation,
                            new OutcomeReceiver<
                                    Pair<TrustConfiguration, List<byte[]>>, Throwable>() {
                                @Override
                                public void onResult(
                                        Pair<TrustConfiguration, List<byte[]>> result) {
                                    try {
                                        // Try updating the trust anchor before persisting
                                        // the new configuration to ensure it's valid.
                                        TrustConfiguration configuration = result.first;
                                        updateTrustAnchor(configuration);
                                        mDatabase.updateTrustConfiguration(configuration);
                                        addTrustTokens(keys, result.second);
                                        if (mRefillOnLowInventory) {
                                            mEstimatedTokenInventory.getAndUpdate((v) -> v + num);
                                        }
                                        wrappedCallback.onResult(null);
                                    } catch (Exception e) {
                                        wrappedCallback.onError(e);
                                    }
                                }

                                @Override
                                public void onError(Throwable throwable) {
                                    wrappedCallback.onError(throwable);
                                }
                            });
            cancellation.setOnCancelListener(() -> remoteCancellation.cancel());
        }

        void cleanUpDatabase() {
            mMasterKeyReadLock.lock();
            mTrustAnchorReadLock.lock();
            try {
                TrustAnchor anchor = getTrustAnchor();
                TrustTokenMasterKey masterKey = getMasterKey();
                mDatabase.cleanUpTrustTokenSets(
                        TrustTokenSet.TYPE_VERIFIED_DEVICE,
                        MAX_TOKEN_NUM_PER_TYPE,
                        (tokenSetWithKey) -> {
                            // Verify the token.
                            try (var token =
                                    new com.google.android.security.trusttoken.TrustToken(
                                            anchor, tokenSetWithKey.getTokenSet().getEncoded())) {
                                // No exception is good.
                            } catch (IllegalArgumentException e) {
                                return false;
                            }
                            // Verify the key. In the rare case when the master key is invalidated
                            // and the repair job is interrupted, the master key may mismatch the
                            // one that was used to wrap the per token key.
                            try {
                                masterKey.sign(
                                        tokenSetWithKey.getKey(), "dummy-challenge".getBytes());
                            } catch (IllegalArgumentException e) {
                                return false;
                            } catch (TrustTokenUnavailableException e) {
                                if (e.getErrorCode()
                                        == TrustTokenUnavailableException.ERROR_MASTER_KEY) {
                                    return false;
                                } else {
                                    throw e;
                                }
                            }
                            return true;
                        });
            } finally {
                mTrustAnchorReadLock.unlock();
                mMasterKeyReadLock.unlock();
            }
            if (mRefillOnLowInventory) {
                mEstimatedTokenInventory.set(
                        mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
            }
        }

        void repair() {
            mMasterKeyLock.writeLock().lock();
            try {
                byte[] incarnation = mDatabase.getMasterKeyIncarnation();
                if (incarnation != null) {
                    TrustTokenMasterKey.removeFromKeyStore(mContext, masterKeyPrefix(incarnation));
                }
                // Creates a new master key.
                incarnation = newIncarnation();
                mDatabase.updateMasterKeyIncarnation(incarnation);
                mMasterKey =
                        TrustTokenMasterKey.generateMasterKey(
                                mContext, masterKeyPrefix(incarnation));
            } finally {
                mMasterKeyLock.writeLock().unlock();
            }
            // Deletes all tokens.
            mDatabase.cleanUpTrustTokenSets(
                    TrustTokenSet.TYPE_VERIFIED_DEVICE, 0, (token) -> false);
        }

        MetricsLogger.TrustTokenState pullState() {
            return new MetricsLogger.TrustTokenState()
                    .setInitialized(true)
                    .setHasProvider(true)
                    .setHasTrustAnchor(mImpl.mTrustAnchor != null)
                    .setAuthorityFallback(mImpl.mAuthorityFallback)
                    .setNumRootKey(mImpl.mNumRootKey)
                    .setDeviceTokenCounts(
                            mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
        }

        void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter fout, @Nullable String[] args) {
            fout.println(
                    "incarnation: "
                            + HexFormat.of().formatHex(mDatabase.getMasterKeyIncarnation()));
            fout.println("hasTrustAnchor: " + (mTrustAnchor != null));
            fout.println("systemTime: " + Instant.ofEpochMilli(mClock.currentTimeMillis()));
            fout.println("trustAnchorUpdatedAt: " + mTrustAnchorUpdatedAt);
            fout.println("canVerifyTokens: " + canVerifyTokens());
            fout.println("authorityFallback: " + mAuthorityFallback);
            fout.println(
                    "numDeviceRootKey: "
                            + mContext.getResources()
                                    .getStringArray(R.array.vendor_required_trust_token_roots)
                                    .length);
            var deviceRootKeyTime =
                    Instant.ofEpochSecond(
                            mContext.getResources()
                                    .getInteger(
                                            R.integer.vendor_required_trust_token_roots_timestamp));
            fout.println("deviceRootKeyTime: " + deviceRootKeyTime);
            TrustConfiguration configuration = mDatabase.getTrustConfiguration();
            if (configuration != null) {
                fout.println("serviceRootKeyTime: " + configuration.getUpdatedAt());
            }
            fout.println("numActiveRootKey: " + mNumRootKey);
            fout.println("estimatedInventory: " + mEstimatedTokenInventory.get());
            fout.println(
                    "deviceTokenCounts: "
                            + mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
            if (mEnableAdaptiveRefill) {
                fout.println("AdaptiveRefill:");
                mAdaptiveRefill.dump(new IndentingPrintWriter(fout).increaseIndent());
            }
        }

        private void updateTrustAnchor(@NonNull TrustConfiguration configuration) {
            // Convert to ByteBuffer so that they are compared by the content.
            List<ByteBuffer> rootKeys = new ArrayList<>(configuration.getRootKeys().size());
            for (byte[] key : configuration.getRootKeys()) {
                rootKeys.add(ByteBuffer.wrap(key));
            }
            if (isOnDeviceKeyUpToDate(configuration)) {
                // Use the root keys that are both in the configuration and in the firmware, if the
                // firmware is up-to-date.
                String[] deviceRootKeys =
                        mContext.getResources()
                                .getStringArray(R.array.vendor_required_trust_token_roots);
                if (deviceRootKeys.length > 0) {
                    var deviceRootKeySet = new HashSet<>(deviceRootKeys.length);
                    for (String key : deviceRootKeys) {
                        deviceRootKeySet.add(ByteBuffer.wrap(Base64.decode(key, Base64.DEFAULT)));
                    }
                    rootKeys.retainAll(deviceRootKeySet);
                }
                mAuthorityFallback = false;
                Slog.i(TAG, "The number of root keys: " + rootKeys.size());
                if (rootKeys.isEmpty()) {
                    Slog.e(
                            TAG,
                            "No common root keys between the device and the configuration."
                                    + " TrustTokenService won't function!");
                    return;
                }
            } else {
                mAuthorityFallback = true;
            }

            mNumRootKey = rootKeys.size();
            TrustAnchor newAnchor =
                    new TrustAnchor(
                            rootKeys.stream().map(key -> key.array()).collect(Collectors.toList()));
            mTrustAnchorLock.writeLock().lock();
            TrustAnchor oldAnchor = mTrustAnchor;
            mTrustAnchor = newAnchor;
            mTrustAnchorUpdatedAt = configuration.getUpdatedAt();
            mTrustAnchorLock.writeLock().unlock();
            if (oldAnchor != null) {
                oldAnchor.close();
            }
        }

        @NonNull
        @GuardedBy("mTrustAnchorReadLock")
        private TrustAnchor getTrustAnchor() throws TrustTokenUnavailableException {
            if (mTrustAnchor == null
                    || mTrustAnchorUpdatedAt
                            .plus(SYSTEM_UP_TO_DATE_THRESHOLD)
                            .isBefore(Instant.ofEpochMilli(mClock.currentTimeMillis()))) {
                throw new TrustTokenUnavailableException(
                        TrustTokenUnavailableException.ERROR_NO_VALID_ANCHOR,
                        "missing trust anchor");
            }
            return mTrustAnchor;
        }

        @NonNull
        @GuardedBy("mMasterKeyReadLock")
        private TrustTokenMasterKey getMasterKey() throws TrustTokenUnavailableException {
            if (mMasterKey == null) {
                throw new TrustTokenUnavailableException(
                        TrustTokenUnavailableException.ERROR_MASTER_KEY, "missing master key");
            }
            return mMasterKey;
        }

        private boolean isOnDeviceKeyUpToDate(TrustConfiguration configuration) {
            Instant deviceKeysTimestamp =
                    Instant.ofEpochSecond(
                            mContext.getResources()
                                    .getInteger(
                                            R.integer.vendor_required_trust_token_roots_timestamp));
            Instant deviceKeysUpToDateUntil = deviceKeysTimestamp.plus(SYSTEM_UP_TO_DATE_THRESHOLD);
            // Use both the configuration update time and the system clock, in case the system
            // clock is inaccurate.
            return deviceKeysUpToDateUntil.isAfter(configuration.getUpdatedAt())
                    || deviceKeysUpToDateUntil.isAfter(
                            Instant.ofEpochMilli(mClock.currentTimeMillis()));
        }

        private void addTrustTokens(@NonNull List<TrustTokenKey> keys, @NonNull List<byte[]> tokens)
                throws TrustTokenUnavailableException {
            // We only supported trusted device tokens at the moment, so there should be
            // 1-to-1 mapping between the keys and the tokens
            if (keys.size() != tokens.size()) {
                throw new IllegalArgumentException(
                        "the number of keys and the number of tokens mismatch");
            }
            var tokenByKey = new HashMap<ByteBuffer, TrustTokenSet>();
            mTrustAnchorReadLock.lock();
            try {
                TrustAnchor anchor = getTrustAnchor();
                for (byte[] encoded : tokens) {
                    try (var token =
                            new com.google.android.security.trusttoken.TrustToken(
                                    anchor, encoded)) {
                        if (token.getPolicy() != TrustTokenPolicy.VERIFIED_DEVICE
                                && token.getPolicy() != TrustTokenPolicy.VERIFIED_DEVICE_STRONG) {
                            throw new IllegalArgumentException("not a verified device token");
                        }
                        var tokenSet =
                                new TrustTokenSet.Builder()
                                        .setType(TrustTokenSet.TYPE_VERIFIED_DEVICE)
                                        .setEncoded(encoded)
                                        .setExpireAt(token.getExpirationTime())
                                        .setCreatedAt(token.getIssuedAt())
                                        .setPublicKey(token.getPublicKey())
                                        .build();
                        if (tokenByKey.putIfAbsent(
                                        ByteBuffer.wrap(tokenSet.getPublicKey()), tokenSet)
                                != null) {
                            throw new IllegalArgumentException(
                                    "more than one trust device token per key");
                        }
                    }
                }
            } finally {
                mTrustAnchorReadLock.unlock();
            }
            var validTokens = new ArrayList<TrustTokenSetWithKey>(tokens.size());
            for (TrustTokenKey key : keys) {
                TrustTokenSet token = tokenByKey.remove(ByteBuffer.wrap(key.getPublicKey()));
                if (token == null) {
                    throw new IllegalArgumentException("missing token for at least one key");
                }
                validTokens.add(new TrustTokenSetWithKey(key, token));
            }
            mDatabase.addTrustTokenSets(validTokens);
        }

        private static void scheduleRepair(Context context) {
            new TrustTokenRepairService.Scheduler(context).scheduleRepair();
        }

        private static byte[] newIncarnation() {
            var incarnation = new byte[MASTER_KEY_INCARNATION_BYTES];
            ThreadLocalRandom.current().nextBytes(incarnation);
            return incarnation;
        }

        private static String masterKeyPrefix(byte[] incarnation) {
            return MASTER_KEY_PREFIX + HexFormat.of().formatHex(incarnation);
        }
    }

    private final class Stub extends ITrustTokenManager.Stub {
        Stub(Context ctx) {
            super(PermissionEnforcer.fromContext(ctx));
        }

        @Override
        @EnforcePermission(
                allOf = {
                    android.Manifest.permission.ACQUIRE_VERIFIED_DEVICE_TOKEN,
                    android.Manifest.permission.SIGN_WITH_TRUST_TOKEN
                })
        public TrustTokenWithChallenge acquireVerifiedDeviceToken(byte[] challenge) {
            acquireVerifiedDeviceToken_enforcePermission();
            return Binder.withCleanCallingIdentity(
                    () -> impl().acquireVerifiedDeviceToken(challenge));
        }

        @RequiresNoPermission
        @Override
        public TrustTokenIdentitySet acquirePreparedIdentitySet(byte[] challenge) {
            // TODO(b/472383812): Implement this method.
            // TODO(b/472383812): Protect with permissions
            Slog.w(TAG, "acquirePreparedIdentitySet is not yet implemented.");
            return null;
        }

        @Override
        @EnforcePermission(android.Manifest.permission.ACQUIRE_VERIFIED_DEVICE_TOKEN)
        public TrustTokenVerificationResult verifyTrustTokenAndChallenge(
                TrustToken token, byte[] remoteResponse, byte[] expectedChallenge) {
            // TODO(b/418280383): Replace with correct permissions.
            verifyTrustTokenAndChallenge_enforcePermission();
            return Binder.withCleanCallingIdentity(
                    () ->
                            impl().verifyTrustTokenAndChallenge(
                                            token, remoteResponse, expectedChallenge));
        }

        @RequiresNoPermission
        @Override
        public TrustTokenVerificationResult[] verifyIdentityTokens(
                TrustToken verifiedDeviceToken, TrustToken[] identityTokens) {
            // TODO(b/472383812): Implement this method.
            // TODO(b/472383812): Protect with permissions
            Slog.w(TAG, "verifyIdentityTokens is not yet implemented.");
            TrustTokenVerificationResult[] results =
                    new TrustTokenVerificationResult[identityTokens.length];
            Arrays.fill(
                    results,
                    new TrustTokenVerificationResult.Builder()
                            .setResultCode(FAILURE_UNKNOWN)
                            .build());
            return results;
        }

        @RequiresNoPermission
        @Override
        public void updatePreparedIdentities(List<String> identities) {
            // TODO(b/472383812): Implement this method.
            // TODO(b/472383812): Protect with permissions
            Slog.w(TAG, "updatePreparedIdentities is not yet implemented.");
        }

        @RequiresNoPermission
        @Override
        public boolean canVerifyTokens() {
            return Binder.withCleanCallingIdentity(
                    () -> {
                        try {
                            return impl().canVerifyTokens();
                        } catch (TrustTokenUnavailableException e) {
                            return false;
                        }
                    });
        }

        @RequiresNoPermission
        @Override
        protected void dump(
                @NonNull FileDescriptor fd, @NonNull PrintWriter fout, @Nullable String[] args) {
            Binder.withCleanCallingIdentity(
                    () -> {
                        fout.println("initialized: " + mInitialized.get());
                        ComponentName provider = TrustTokenProvider.getServiceProvider(mContext);
                        if (provider == null) {
                            fout.println("provider: null");
                        } else {
                            fout.println(
                                    "provider: "
                                            + provider.getPackageName()
                                            + "/"
                                            + provider.getClassName());
                        }
                        if (mInitialized.get()) {
                            impl().dump(fd, fout, args);
                        }
                    });
        }

        @PermissionManuallyEnforced
        @Override
        public int handleShellCommand(
                @NonNull ParcelFileDescriptor in,
                @NonNull ParcelFileDescriptor out,
                @NonNull ParcelFileDescriptor err,
                @NonNull String[] args) {
            if (Binder.getCallingUid() != Process.ROOT_UID) {
                throw new SecurityException("root required");
            }
            return Binder.withCleanCallingIdentity(
                    () ->
                            new TrustTokenShellCommand(mContext, mInternal)
                                    .exec(
                                            this,
                                            in.getFileDescriptor(),
                                            out.getFileDescriptor(),
                                            err.getFileDescriptor(),
                                            args));
        }
    }

    private final TrustTokenManagerInternal mInternal =
            new TrustTokenManagerInternal() {
                @Override
                public void adaptiveRefillTokens(
                        TrustTokenProvider provider,
                        CancellationSignal cancellation,
                        OutcomeReceiver<Void, Throwable> callback) {
                    impl().adaptiveRefillTokens(provider, cancellation, callback);
                }

                @Override
                public void refillTokens(
                        TrustTokenProvider provider,
                        int num,
                        CancellationSignal cancellation,
                        OutcomeReceiver<Void, Throwable> callback) {
                    impl().refillTokens(provider, num, cancellation, callback);
                }

                @Override
                public void cleanUpDatabase() {
                    impl().cleanUpDatabase();
                }

                @Override
                public void repair() {
                    impl().repair();
                }
            };

    @VisibleForTesting
    class PullTrustTokenState implements StatsManager.StatsPullAtomCallback {
        @Override
        public int onPullAtom(int atomTag, List<StatsEvent> data) {
            if (atomTag != MetricsLogger.TrustTokenState.ATOM_TAG) {
                return StatsManager.PULL_SKIP;
            }
            MetricsLogger.TrustTokenState state;
            // Do not initialize the implementation due to metrics pull.
            if (mInitialized.get()) {
                state = impl().pullState();
            } else {
                state = new MetricsLogger.TrustTokenState().setInitialized(false);
            }
            data.add(state.build());
            return StatsManager.PULL_SUCCESS;
        }
    }
}
