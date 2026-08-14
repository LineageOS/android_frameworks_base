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

import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.security.trusttoken.TrustTokenVerificationResult.FAILURE_CHALLENGE_INCORRECT;
import static android.security.trusttoken.TrustTokenVerificationResult.FAILURE_SIGNATURE_INVALID;
import static android.security.trusttoken.TrustTokenVerificationResult.SUCCESS;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.StatsManager;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.PermissionEnforcer;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.trusttoken.ITrustTokenManager;
import android.security.trusttoken.TrustConfiguration;
import android.security.trusttoken.TrustToken;
import android.security.trusttoken.TrustTokenManager;
import android.security.trusttoken.TrustTokenUnavailableException;
import android.security.trusttoken.TrustTokenVerificationResult;
import android.testing.TestableContext;
import android.util.Base64;
import android.util.Pair;
import android.util.StatsEvent;
import android.util.StatsEventTestUtils;
import android.util.StatsLog;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.R;
import com.android.internal.os.Clock;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.os.AtomsProto.Atom;
import com.android.os.framework.AcquireTrustTokenCalled;
import com.android.os.framework.TrustTokenExtensionAtomsProto;
import com.android.os.framework.TrustTokenState;
import com.android.os.framework.TrustTokenType;
import com.android.os.framework.VerifyTrustTokenCalled;

import com.google.protobuf.ExtensionLite;
import com.google.protobuf.ExtensionRegistryLite;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

import java.io.IOException;
import java.security.KeyStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenManagerServiceTest {
    static final byte[] ROOT_KEY_1 = testdata("root_1_public");
    static final byte[] ROOT_KEY_2 = testdata("root_2_public");
    static final TrustConfiguration TRUST_CONFIGURATION_1 =
            new TrustConfiguration.Builder()
                    .addRootKey(ROOT_KEY_1)
                    .addIntermediateCertificate(testdata("root_1_intermediate_1"))
                    .setUpdatedAt(Instant.now())
                    .build();
    static final TrustConfiguration TRUST_CONFIGURATION_2 =
            new TrustConfiguration.Builder()
                    .addRootKey(ROOT_KEY_2)
                    .addIntermediateCertificate(testdata("root_2_intermediate_1"))
                    .setUpdatedAt(Instant.now())
                    .build();
    static final TrustTokenKey TRUST_TOKEN_KEY_1 =
            new TrustTokenKey(
                    testdata("root_1_intermediate_1_token_1_key_public"),
                    "someWrappingKey".getBytes(),
                    "not-needed".getBytes());
    static final byte[] TRUST_TOKEN_1 = testdata("root_1_intermediate_1_token_1");
    static final TrustTokenKey TRUST_TOKEN_KEY_2 =
            new TrustTokenKey(
                    testdata("root_1_intermediate_1_token_2_key_public"),
                    "someWrappingKey".getBytes(),
                    "not-needed".getBytes());
    static final byte[] TRUST_TOKEN_2 = testdata("root_1_intermediate_1_token_2");
    static final byte[] CHALLENGE = testdata("challenge_1");
    static final byte[] CHALLENGE_RESPONSE =
            testdata("root_1_intermediate_1_token_1_challenge_1_response");
    static final TrustTokenBatchAttestation FAKE_ATTESTATION =
            new TrustTokenBatchAttestation(
                    "batch-hash".getBytes(), "signature".getBytes(), List.of());
    private static final String DATABASE_NAME = "trust_token_test";
    private static final String MASTER_KEY_PREFIX = "trust_token_test_";

    @Rule
    public TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getContext(), null);

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this).mockStatic(StatsLog.class).build();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Captor ArgumentCaptor<StatsEvent> mStatsEventCaptor;

    @Captor
    ArgumentCaptor<OutcomeReceiver<Pair<TrustConfiguration, List<byte[]>>, Throwable>>
            mProviderOutcomeCaptor;

    @Captor ArgumentCaptor<Integer> mGeneratePerTokenKeysNumCaptor;

    ExtensionRegistryLite mLogRegistry = ExtensionRegistryLite.newInstance();

    JobScheduler mJobScheduler = mock(JobScheduler.class);

    TrustTokenManager mManager;
    TrustTokenSqliteDatabase mDatabase;
    TrustTokenMasterKey mMasterKey;
    TrustTokenManagerService mService;
    TrustTokenManagerInternal mInternal;

    TrustTokenProvider mProvider = mock(TrustTokenProvider.class);
    OutcomeReceiver<Void, Throwable> mCallback = mock(OutcomeReceiver.class);
    Clock mClock = spy(Clock.SYSTEM_CLOCK);

    static byte[] testdata(String path) {
        try {
            return Thread.currentThread()
                    .getContextClassLoader()
                    .getResourceAsStream(path)
                    .readAllBytes();
        } catch (IOException e) {
            return null;
        }
    }

    @Before
    public void setUp() {
        mLogRegistry.add(TrustTokenExtensionAtomsProto.acquireTrustTokenCalled);
        mLogRegistry.add(TrustTokenExtensionAtomsProto.verifyTrustTokenCalled);
        mLogRegistry.add(TrustTokenExtensionAtomsProto.trustTokenState);
        mDatabase =
                spy(
                        TrustTokenSqliteDatabase.create(
                                mContext, mContext.getDatabasePath(DATABASE_NAME), mClock));
        mMasterKey = spy(TrustTokenMasterKey.generateMasterKey(mContext, MASTER_KEY_PREFIX));
        doReturn(CHALLENGE_RESPONSE)
                .when(mMasterKey)
                .sign(any(TrustTokenKey.class), aryEq(CHALLENGE));
        var generatePerTokenKeysAnswer =
                new Answer<Pair<List<TrustTokenKey>, TrustTokenBatchAttestation>>() {
                    public Pair<List<TrustTokenKey>, TrustTokenBatchAttestation> answer(
                            InvocationOnMock invocation) {
                        int num = mGeneratePerTokenKeysNumCaptor.getValue();
                        var keys = new ArrayList<TrustTokenKey>(num);
                        for (int i = 0; i < num; i += 1) {
                            keys.add(i % 2 == 0 ? TRUST_TOKEN_KEY_1 : TRUST_TOKEN_KEY_2);
                        }
                        return new Pair(keys, FAKE_ATTESTATION);
                    }
                };
        doAnswer(generatePerTokenKeysAnswer)
                .when(mMasterKey)
                .generatePerTokenKeys(mGeneratePerTokenKeysNumCaptor.capture(), any());
        mContext.getOrCreateTestableResources()
                .addOverride(R.integer.vendor_required_trust_token_roots_timestamp, 1000);
        mContext.addMockSystemService(PermissionEnforcer.class, new PermissionEnforcer(mContext));
        mContext.addMockSystemService(JobScheduler.class, mJobScheduler);
        when(mJobScheduler.forNamespace(any())).thenReturn(mJobScheduler);
        when(mJobScheduler.getPendingJob(anyInt())).thenReturn(null);
        var permissions = mContext.getTestablePermissions();
        permissions.setPermission(
                android.Manifest.permission.ACQUIRE_VERIFIED_DEVICE_TOKEN, PERMISSION_GRANTED);
        permissions.setPermission(
                android.Manifest.permission.SIGN_WITH_TRUST_TOKEN, PERMISSION_GRANTED);
        mService = new TrustTokenManagerService(mContext, mMasterKey, mDatabase, mClock);
        mManager = new TrustTokenManager(ITrustTokenManager.Stub.asInterface(mService.getBinder()));
        mInternal = mService.getInternal();
    }

    @After
    public void tearDown() {
        mDatabase.close();
        mContext.deleteDatabase(DATABASE_NAME);
        TrustTokenMasterKey.removeFromKeyStore(mContext, MASTER_KEY_PREFIX);
    }

    <T> T getLogEvent(ExtensionLite<Atom, T> extension) throws Exception {
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), atLeast(1));
        for (StatsEvent event : mStatsEventCaptor.getAllValues()) {
            Atom atom =
                    StatsEventTestUtils.convertToAtom(mStatsEventCaptor.getValue(), mLogRegistry);
            assertThat(atom).isNotNull();
            if (atom.hasExtension(extension)) {
                return atom.getExtension(extension);
            }
        }
        throw new AssertionError(extension.toString() + " not found in the log events");
    }

    TrustTokenState pullState() throws Exception {
        var events = new ArrayList<StatsEvent>();
        assertThat(
                        mService.new PullTrustTokenState()
                                .onPullAtom(MetricsLogger.TrustTokenState.ATOM_TAG, events))
                .isEqualTo(StatsManager.PULL_SUCCESS);
        assertThat(events).hasSize(1);
        Atom atom = StatsEventTestUtils.convertToAtom(events.get(0), mLogRegistry);
        assertThat(atom).isNotNull();
        TrustTokenState state = atom.getExtension(TrustTokenExtensionAtomsProto.trustTokenState);
        assertThat(state).isNotNull();
        return state;
    }

    // Sets the mock TrustTokenProvider to succeed with the given result.
    void setProviderResult(TrustConfiguration configuration, List<byte[]> tokens) {
        var answer =
                new Answer<Void>() {
                    public Void answer(InvocationOnMock invocation) {
                        mProviderOutcomeCaptor.getValue().onResult(new Pair(configuration, tokens));
                        return null;
                    }
                };
        doAnswer(answer)
                .when(mProvider)
                .requestVerifiedDeviceTokens(any(), any(), mProviderOutcomeCaptor.capture());
    }

    // Sets the mock TrustTokenProvider to fail.
    void setProviderError(Throwable throwable) {
        var answer =
                new Answer<Void>() {
                    public Void answer(InvocationOnMock invocation) {
                        mProviderOutcomeCaptor.getValue().onError(throwable);
                        return null;
                    }
                };
        doAnswer(answer).when(mProvider).requestVerifiedDeviceTokens(any(), any(), any());
    }

    private void verifyJobScheduled(ComponentName componentName, int jobId) {
        verify(mJobScheduler)
                .schedule(
                        argThat(
                                (jobInfo) ->
                                        jobInfo.getId() == jobId
                                                && jobInfo.getService().equals(componentName)));
    }

    private void verifyJobNotScheduled(ComponentName componentName, int jobId) {
        verify(mJobScheduler, never())
                .schedule(
                        argThat(
                                (jobInfo) ->
                                        jobInfo.getId() == jobId
                                                && jobInfo.getService().equals(componentName)));
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void acquireVerifiedDeviceToken_success() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        var e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () -> mManager.acquireVerifiedDeviceToken(CHALLENGE));
        assertEquals(e.getErrorCode(), TrustTokenUnavailableException.ERROR_TOKEN_EXHAUSTED);
        AcquireTrustTokenCalled log =
                getLogEvent(TrustTokenExtensionAtomsProto.acquireTrustTokenCalled);
        assertThat(log.getTokenType()).isEqualTo(TrustTokenType.TRUST_TOKEN_TYPE_DEVICE);
        assertThat(log.getOutcome())
                .isEqualTo(AcquireTrustTokenCalled.Outcome.OUTCOME_TOKEN_EXHAUSTED);

        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        var token = mManager.acquireVerifiedDeviceToken(CHALLENGE);
        log = getLogEvent(TrustTokenExtensionAtomsProto.acquireTrustTokenCalled);
        assertThat(log.getTokenType()).isEqualTo(TrustTokenType.TRUST_TOKEN_TYPE_DEVICE);
        assertThat(log.getOutcome()).isEqualTo(AcquireTrustTokenCalled.Outcome.OUTCOME_SUCCESS);

        e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () -> mManager.acquireVerifiedDeviceToken(CHALLENGE));

        assertEquals(e.getErrorCode(), TrustTokenUnavailableException.ERROR_TOKEN_EXHAUSTED);
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void acquireVerifiedDeviceToken_invalidTokenKey() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        doThrow(new IllegalArgumentException()).when(mMasterKey).sign(any(), any());
        var e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () -> mManager.acquireVerifiedDeviceToken(CHALLENGE));
        assertEquals(e.getErrorCode(), TrustTokenUnavailableException.ERROR_INVALID_TOKENS);
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void verifyTrustTokenAndChallenge_success() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        var result =
                mManager.verifyTrustToken(
                        new TrustToken(TRUST_TOKEN_1), CHALLENGE_RESPONSE, CHALLENGE);
        assertThat(result.getResultCode()).isEqualTo(SUCCESS);
        assertThat(result.getAttestationLevel())
                .isEqualTo(TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG);
        assertThat(result.getCallingPackageName()).isEqualTo("System");
        assertTrue(result.isCallingPackageSystem());
        VerifyTrustTokenCalled log =
                getLogEvent(TrustTokenExtensionAtomsProto.verifyTrustTokenCalled);
        assertThat(log.getOutcome()).isEqualTo(VerifyTrustTokenCalled.Outcome.OUTCOME_SUCCESS);
        assertThat(log.getPolicy())
                .isEqualTo(VerifyTrustTokenCalled.Policy.POLICY_VERIFIED_DEVICE_STRONG);
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void verifyTrustTokenAndChallenge_errors() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        var result =
                mManager.verifyTrustToken(
                        new TrustToken(TRUST_TOKEN_1),
                        CHALLENGE_RESPONSE,
                        "some-other-challenge".getBytes());
        assertThat(result.getResultCode()).isEqualTo(FAILURE_CHALLENGE_INCORRECT);
        assertThat(result.getAttestationLevel())
                .isEqualTo(TrustTokenVerificationResult.ATTESTATION_LEVEL_NOT_SET);
        VerifyTrustTokenCalled log =
                getLogEvent(TrustTokenExtensionAtomsProto.verifyTrustTokenCalled);
        assertThat(log.getOutcome())
                .isEqualTo(VerifyTrustTokenCalled.Outcome.OUTCOME_CHALLENGE_INCORRECT);

        setProviderResult(TRUST_CONFIGURATION_2, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        var result2 =
                mManager.verifyTrustToken(
                        new TrustToken(TRUST_TOKEN_1), CHALLENGE_RESPONSE, CHALLENGE);
        assertThat(result2.getResultCode()).isEqualTo(FAILURE_SIGNATURE_INVALID);
        log = getLogEvent(TrustTokenExtensionAtomsProto.verifyTrustTokenCalled);
        assertThat(log.getOutcome())
                .isEqualTo(VerifyTrustTokenCalled.Outcome.OUTCOME_SIGNATURE_INVALID);
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void verifyTrustTokenAndChallenge_trustConfigurationUnavailable() throws Exception {
        var e =
                assertThrows(
                        TrustTokenUnavailableException.class,
                        () ->
                                mManager.verifyTrustToken(
                                        new TrustToken(TRUST_TOKEN_1),
                                        "".getBytes(),
                                        "".getBytes()));
        assertEquals(e.getErrorCode(), TrustTokenUnavailableException.ERROR_NO_VALID_ANCHOR);
        VerifyTrustTokenCalled log =
                getLogEvent(TrustTokenExtensionAtomsProto.verifyTrustTokenCalled);
        assertThat(log.getOutcome())
                .isEqualTo(VerifyTrustTokenCalled.Outcome.OUTCOME_ANCHOR_UNAVAILABLE);
    }

    @Test
    public void canVerifyTokens() {
        assertFalse(mManager.canVerifyTokens());
        setProviderResult(TRUST_CONFIGURATION_1, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        assertTrue(mManager.canVerifyTokens());
        doReturn(Long.MAX_VALUE).when(mClock).currentTimeMillis();
        assertFalse(mManager.canVerifyTokens());
    }

    @Test
    public void refillTokens_success() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
    }

    @Test
    @RequiresFlagsEnabled({android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE})
    @EnableFlags({android.security.Flags.FLAG_TALISMAN_REFILL_ON_LOW_INVENTORY})
    public void acquireVerifiedDeviceToken_triggersLowInventoryRefresh() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());

        mManager.acquireVerifiedDeviceToken(CHALLENGE);

        verifyJobScheduled(
                TrustTokenRefreshService.REFRESH_SERVICE_COMPONENT,
                TrustTokenRefreshService.LOW_INVENTORY_REFRESH_JOB_ID);
    }

    @Test
    @RequiresFlagsEnabled({android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE})
    @EnableFlags({android.security.Flags.FLAG_TALISMAN_REFILL_ON_LOW_INVENTORY})
    public void acquireVerifiedDeviceToken_NotTriggersLowInventoryRefresh() throws Exception {
        doReturn(1000).when(mDatabase).countTrustTokenSets(anyInt());
        mService = new TrustTokenManagerService(mContext, mMasterKey, mDatabase, mClock);
        mManager = new TrustTokenManager(ITrustTokenManager.Stub.asInterface(mService.getBinder()));
        mInternal = mService.getInternal();
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());

        mManager.acquireVerifiedDeviceToken(CHALLENGE);

        verifyJobNotScheduled(
                TrustTokenRefreshService.REFRESH_SERVICE_COMPONENT,
                TrustTokenRefreshService.LOW_INVENTORY_REFRESH_JOB_ID);
    }

    @Test
    public void refillTokens_invalidToken() {
        setProviderResult(TRUST_CONFIGURATION_2, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(IllegalArgumentException.class));
    }

    @Test
    public void refillTokens_useDeviceKeyWhenBothTimestampAreRecent() throws Exception {
        when(mClock.currentTimeMillis()).thenReturn(1783598542000L);
        mContext.getOrCreateTestableResources()
                .addOverride(R.integer.vendor_required_trust_token_roots_timestamp, 1778299342);
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.array.vendor_required_trust_token_roots,
                        new String[] {Base64.encodeToString(ROOT_KEY_1, Base64.DEFAULT)});
        setProviderResult(
                new TrustConfiguration.Builder()
                        .addRootKey(ROOT_KEY_1)
                        .addRootKey(ROOT_KEY_2)
                        .addIntermediateCertificate(testdata("root_1_intermediate_1"))
                        .setUpdatedAt(Instant.ofEpochMilli(1783483342000L))
                        .build(),
                List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        TrustTokenState state = pullState();
        assertFalse(state.getAuthorityFallback());
    }

    @Test
    public void refillTokens_useDeviceKeyWhenOnlyDeviceClockIsRecent() throws Exception {
        when(mClock.currentTimeMillis()).thenReturn(1783598542000L);
        mContext.getOrCreateTestableResources()
                .addOverride(R.integer.vendor_required_trust_token_roots_timestamp, 1778299342);
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.array.vendor_required_trust_token_roots,
                        new String[] {Base64.encodeToString(ROOT_KEY_1, Base64.DEFAULT)});
        setProviderResult(
                new TrustConfiguration.Builder()
                        .addRootKey(ROOT_KEY_1)
                        .addRootKey(ROOT_KEY_2)
                        .addIntermediateCertificate(testdata("root_1_intermediate_1"))
                        .setUpdatedAt(Instant.ofEpochMilli(9783483342000L))
                        .build(),
                List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        TrustTokenState state = pullState();
        assertFalse(state.getAuthorityFallback());
    }

    @Test
    public void refillTokens_useDeviceKeyWhenServerTimeIsRecent() throws Exception {
        // This needs to be no later than the configuration updatedAt plus
        // SYSTEM_UP_TO_DATE_THRESHOLD.
        when(mClock.currentTimeMillis()).thenReturn(1794110543000L);
        mContext.getOrCreateTestableResources()
                .addOverride(R.integer.vendor_required_trust_token_roots_timestamp, 1778299342);
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.array.vendor_required_trust_token_roots,
                        new String[] {Base64.encodeToString(ROOT_KEY_1, Base64.DEFAULT)});
        setProviderResult(
                new TrustConfiguration.Builder()
                        .addRootKey(ROOT_KEY_1)
                        .addRootKey(ROOT_KEY_2)
                        .addIntermediateCertificate(testdata("root_1_intermediate_1"))
                        .setUpdatedAt(Instant.ofEpochMilli(1783483342000L))
                        .build(),
                List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        TrustTokenState state = pullState();
        assertFalse(state.getAuthorityFallback());
    }

    @Test
    public void refillTokens_doNotUseDeviceKey() throws Exception {
        when(mClock.currentTimeMillis()).thenReturn(1783598542000L);
        mContext.getOrCreateTestableResources()
                .addOverride(R.integer.vendor_required_trust_token_roots_timestamp, 1762574542);
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.array.vendor_required_trust_token_roots,
                        new String[] {Base64.encodeToString(ROOT_KEY_2, Base64.DEFAULT)});
        setProviderResult(
                new TrustConfiguration.Builder()
                        .addRootKey(ROOT_KEY_1)
                        .addIntermediateCertificate(testdata("root_1_intermediate_1"))
                        .setUpdatedAt(Instant.ofEpochMilli(1783483342000L))
                        .build(),
                List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        TrustTokenState state = pullState();
        assertTrue(state.getAuthorityFallback());
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void refillTokens_keysAndTokensInOrder() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        var tokens =
                List.of(
                        mManager.acquireVerifiedDeviceToken(CHALLENGE).getToken(),
                        mManager.acquireVerifiedDeviceToken(CHALLENGE).getToken());
        assertThat(tokens)
                .containsExactly(new TrustToken(TRUST_TOKEN_1), new TrustToken(TRUST_TOKEN_2));
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_ENABLE_TALISMAN_SERVICE)
    public void refillTokens_keysAndTokensOutOfOrder() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_2, TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        var tokens =
                List.of(
                        mManager.acquireVerifiedDeviceToken(CHALLENGE).getToken(),
                        mManager.acquireVerifiedDeviceToken(CHALLENGE).getToken());
        assertThat(tokens)
                .containsExactly(new TrustToken(TRUST_TOKEN_1), new TrustToken(TRUST_TOKEN_2));
    }

    @Test
    public void refillTokens_missingToken() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(IllegalArgumentException.class));
    }

    @Test
    public void refillTokens_duplicateToken() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(IllegalArgumentException.class));
    }

    @Test
    public void refillTokens_duplicateKey() {
        doReturn(new Pair(List.of(TRUST_TOKEN_KEY_1, TRUST_TOKEN_KEY_1), FAKE_ATTESTATION))
                .when(mMasterKey)
                .generatePerTokenKeys(eq(2), any());
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(IllegalArgumentException.class));
    }

    @Test
    public void refillTokens_requestSeemsValid() {
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mProvider)
                .requestVerifiedDeviceTokens(
                        argThat((keys) -> keys.size() == 2), notNull(), notNull());
        mInternal.refillTokens(mProvider, 3, new CancellationSignal(), mCallback);
        verify(mProvider)
                .requestVerifiedDeviceTokens(
                        argThat((keys) -> keys.size() == 3), notNull(), notNull());
    }

    @Test
    public void refillTokens_keystoreError() {
        // This may happen when RPK is not available yet.
        doThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_ATTESTATION, ""))
                .when(mMasterKey)
                .generatePerTokenKeys(anyInt(), any());
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(TrustTokenUnavailableException.class));
    }

    @Test
    public void cleanUpDatabase_allValid() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        doReturn(CHALLENGE_RESPONSE).when(mMasterKey).sign(any(), any());
        mInternal.cleanUpDatabase();
        assertEquals(2, mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
    }

    @Test
    public void cleanUpDatabase_invalidToken() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        reset(mCallback);
        setProviderResult(TRUST_CONFIGURATION_2, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        mInternal.cleanUpDatabase();
        assertEquals(0, mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
    }

    @Test
    public void cleanUpDatabase_invalidKey() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        doThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_MASTER_KEY, ""))
                .when(mMasterKey)
                .sign(any(), any());
        mInternal.cleanUpDatabase();
        assertEquals(0, mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
    }

    @Test
    public void cleanUpDatabase_invalidMasterKey() {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        doThrow(new IllegalArgumentException()).when(mMasterKey).sign(any(), any());
        mInternal.cleanUpDatabase();
        assertEquals(0, mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE));
    }

    @Test
    public void statsPullCallback() throws Exception {
        TrustTokenState state = pullState();
        assertFalse(state.getHasTrustAnchor());

        setProviderResult(TRUST_CONFIGURATION_1, List.of());
        mInternal.refillTokens(mProvider, 0, new CancellationSignal(), mCallback);
        state = pullState();
        assertTrue(state.getHasTrustAnchor());
        assertThat(state.getRootKeyCount()).isEqualTo(1);

        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1, TRUST_TOKEN_2));
        mInternal.refillTokens(mProvider, 2, new CancellationSignal(), mCallback);
        state = pullState();
        assertThat(state.getDeviceTokenCount()).isEqualTo(2);
    }

    @Test
    public void repair_repair() throws Exception {
        // Initialize a TrustTokenManagerService and let it create its own master key, so that it
        // records the incarnation.
        var service =
                new TrustTokenManagerService(mContext, /* masterKey= */ null, mDatabase, mClock);
        service.impl();
        // Delete the master key.
        var keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        for (Enumeration<String> aliases = keyStore.aliases(); aliases.hasMoreElements(); ) {
            keyStore.deleteEntry(aliases.nextElement());
        }
        // Re-initialize.
        service = new TrustTokenManagerService(mContext, /* masterKey= */ null, mDatabase, mClock);
        var internal = service.getInternal();
        service.impl();
        verifyJobScheduled(
                TrustTokenRepairService.REPAIR_SERVICE_COMPONENT,
                TrustTokenRepairService.REPAIR_JOB_ID);
        internal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onError(any(TrustTokenUnavailableException.class));
        internal.repair();
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        internal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        // This service is not using our mocked keys, so the keys and the tokens
        // should mismatch.
        verify(mCallback).onError(any(IllegalArgumentException.class));
        clearInvocations(mJobScheduler);
        // Re-initialize.
        service = new TrustTokenManagerService(mContext, /* masterKey= */ null, mDatabase, mClock);
        service.impl();
        verify(mJobScheduler, never())
                .schedule(
                        argThat(
                                (jobInfo) ->
                                        jobInfo.getService()
                                                .equals(
                                                        TrustTokenRepairService
                                                                .REPAIR_SERVICE_COMPONENT)));
    }

    @Test
    public void repair_repairScheduledOnRefill() throws Exception {
        doThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_MASTER_KEY, ""))
                .when(mMasterKey)
                .generatePerTokenKeys(anyInt(), any());
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verifyJobScheduled(
                TrustTokenRepairService.REPAIR_SERVICE_COMPONENT,
                TrustTokenRepairService.REPAIR_JOB_ID);
    }

    @Test
    public void repair_repairScheduledOnAcquire() throws Exception {
        setProviderResult(TRUST_CONFIGURATION_1, List.of(TRUST_TOKEN_1));
        mInternal.refillTokens(mProvider, 1, new CancellationSignal(), mCallback);
        verify(mCallback).onResult(any());
        doThrow(
                        new TrustTokenUnavailableException(
                                TrustTokenUnavailableException.ERROR_MASTER_KEY, ""))
                .when(mMasterKey)
                .sign(any(), any());
        assertThrows(
                TrustTokenUnavailableException.class,
                () -> mManager.acquireVerifiedDeviceToken(CHALLENGE));
        verifyJobScheduled(
                TrustTokenRepairService.REPAIR_SERVICE_COMPONENT,
                TrustTokenRepairService.REPAIR_JOB_ID);
    }
}
