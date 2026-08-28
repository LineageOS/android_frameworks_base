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

package com.android.server.privatecompute;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobParameters;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.EgressRequest;
import android.app.privatecompute.EgressResponse;
import android.app.privatecompute.PccSandboxManager;
import android.app.privatecompute.flags.Flags;
import android.content.Context;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ChatMessageData;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ConversationEvent.ConversationEnterEvent;
import android.service.personalcontext.hint.ConversationHint;
import android.service.personalcontext.hint.MessagesHint;
import android.service.personalcontext.hint.NotificationDetails;
import android.service.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent;
import android.service.personalcontext.hint.NotificationHint;
import android.sysprop.PccProperties;
import android.util.ArrayMap;
import android.util.ArraySet;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.privatecompute.AssistantQueryEgressValidationProcessor.SessionInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class EgressValidationHelperTest {

    private Context mContext;
    private PccEgressDatabaseHelper mDbHelper;
    private EgressValidationDatabase mDb;
    private EgressValidationHelper mHelper;
    private EgressValidationHelperInternal mLocalService;
    private TestInjector mInjector;
    private PccSandboxManagerInternal mMockPccManager;
    private Executor mMockBackgroundExecutor;
    private static final int TEST_USER_ID = 10;
    private static final int TEST_USER_ID_2 = 11;
    private static final int TEST_CALLING_UID = 12345;
    private static final int TEST_TARGET_UID = 67890;
    private static final String TEST_PACKAGE_NAME = "com.example.app";
    private static final String TEST_SANDBOX_PACKAGE_NAME = "com.example.sandbox";
    private static final String TEST_REQUEST_CONTENT = "Sample Request";
    private static final String TEST_RESPONSE_CONTENT = "Sample Response";

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mDbHelper = new PccEgressDatabaseHelper(mContext);
        mDb = new EgressValidationDatabase(mDbHelper);
        mMockPccManager = mock(PccSandboxManagerInternal.class);
        mMockBackgroundExecutor = mock(Executor.class);

        // Make the mock executor run tasks immediately
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return null;
        }).when(mMockBackgroundExecutor).execute(any(Runnable.class));

        mInjector = new TestInjector(mMockPccManager);
        mHelper = new EgressValidationHelper(
                mContext, mDb, mInjector, mMockBackgroundExecutor);

        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);

        // Trigger startup to publish local service
        mHelper.start();

        // Reset the mock executor so that startup tasks do not pollute our test assertions!
        Mockito.reset(mMockBackgroundExecutor);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return null;
        }).when(mMockBackgroundExecutor).execute(any(Runnable.class));

        mLocalService = LocalServices.getService(EgressValidationHelperInternal.class);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
        mDbHelper.close();
    }

    private static String getSessionIdWithUid(int userId, String sessionId) {
        return EgressValidationUtils.getSessionIdWithUid(userId, sessionId);
    }

    private AssistantQueryRequest createMockRequest(String sessionId) {
        AssistantQueryRequest mockRequest = mock(AssistantQueryRequest.class);
        AssistantQueryRequest.Query mockQuery = mock(AssistantQueryRequest.Query.class);
        when(mockQuery.getSessionId()).thenReturn(sessionId);
        when(mockQuery.getQueryString()).thenReturn(TEST_REQUEST_CONTENT);
        when(mockRequest.getQuery()).thenReturn(mockQuery);
        when(mockRequest.toString()).thenReturn(TEST_REQUEST_CONTENT);
        return mockRequest;
    }

    private ContextHint createSampleHint(String key, String value) {
        Bundle bundle = new Bundle();
        bundle.putString(key, value);
        return new BundleHint.Builder().setDataBundle(bundle).build();
    }

    private ContextHint createHintWithPublisher(String key, String value, String publisher) {
        ContextHint hint = createSampleHint(key, value);
        return hint.attachPublisherInfo(
                publisher,
                Collections.emptySet(),
                Collections.emptySet());
    }

    private List<ContextHint> createSampleHints(int count) {
        List<ContextHint> hints = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            hints.add(createSampleHint("key_" + i, "val_" + i));
        }
        return hints;
    }

    @Test
    public void testSessionLifecycle_startStreamValidateEnd() throws Exception {
        String sessionId = mLocalService.startSession();
        assertThat(sessionId).isNotNull();

        List<ContextHint> hints = createSampleHints(2);
        boolean streamSuccess = mLocalService.streamHints(TEST_USER_ID, sessionId, hints);
        assertThat(streamSuccess).isTrue();

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).containsKey(scopedKey);
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(2);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(2);

        boolean validateSuccess1 = mLocalService.validateSession(TEST_USER_ID, sessionId);
        assertThat(validateSuccess1).isTrue();
        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(2);

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID, TEST_PACKAGE_NAME, mockRequest);
        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(1);

        assertThat(mLocalService.validateSession(TEST_USER_ID, sessionId)).isTrue();

        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID, TEST_PACKAGE_NAME, mockRequest);
        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).containsKey(scopedKey);
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(0);

        boolean validateSuccess3 = mLocalService.validateSession(TEST_USER_ID, sessionId);
        assertThat(validateSuccess3).isFalse();

        mLocalService.endSession(TEST_USER_ID, sessionId);
        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).doesNotContainKey(scopedKey);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(0);
    }

    @Test
    public void testValidation_exhausted_auditDisabled_removesFromCache() {
        String sessionId = "exhausted_audit_disabled";

        mInjector.setAuditModeStatus(PccSandboxManager.STATUS_OFF);

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(1));

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).containsKey(scopedKey);

        mLocalService.onEgressSuccess(
                TEST_USER_ID,
                TEST_CALLING_UID,
                TEST_TARGET_UID,
                TEST_PACKAGE_NAME,
                createMockRequest(sessionId));

        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).doesNotContainKey(scopedKey);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(0);
    }

    @Test
    public void testValidation_exhausted_auditEnabled_retainedInCache() {
        String sessionId = "exhausted_audit_enabled";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(1));

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).containsKey(scopedKey);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(1);

        mLocalService.onEgressSuccess(
                TEST_USER_ID,
                TEST_CALLING_UID,
                TEST_TARGET_UID,
                TEST_PACKAGE_NAME,
                createMockRequest(sessionId));

        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).containsKey(scopedKey);
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(0);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(1);

        mLocalService.endSession(TEST_USER_ID, sessionId);
        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).doesNotContainKey(scopedKey);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(0);
    }

    @Test
    public void testStreamHints_underLimit_storedInMemory() {
        String sessionId = "session_under_limit";
        List<ContextHint> hints = createSampleHints(500);

        boolean success = mLocalService.streamHints(TEST_USER_ID, sessionId, hints);
        assertThat(success).isTrue();

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        SessionInfo sessionInfo = activeSessions.get(scopedKey);

        assertThat(sessionInfo).isNotNull();
        assertThat(sessionInfo.getHintCount()).isEqualTo(500);
        assertThat(sessionInfo.getHints()).hasSize(500);
        assertThat(sessionInfo.isFlushedToDb()).isFalse();
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(500);

        EgressValidationDatabase db = mDb;
        assertThat(db.getHintsForSession(scopedKey)).isEmpty();
    }

    @Test
    public void testStreamHints_overLimit_flushedToDb() {
        String sessionId = "session_over_limit";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(500));
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(500);

        boolean success = mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(1));
        assertThat(success).isTrue();

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        SessionInfo sessionInfo = activeSessions.get(scopedKey);

        assertThat(sessionInfo).isNotNull();
        assertThat(sessionInfo.getHintCount()).isEqualTo(501);
        assertThat(sessionInfo.getHints()).isNull();
        assertThat(sessionInfo.isFlushedToDb()).isTrue();

        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(0);

        EgressValidationDatabase db = mDb;
        assertThat(db.getHintsForSession(scopedKey)).isNotEmpty();
        assertThat(db.getHintsForSession(scopedKey)).hasSize(501);
    }

    @Test
    public void testStreamHints_globalLimit_flushesTriggeringSession() {
        String sessionIdA = "session_a";
        String sessionIdB = "session_b";

        mLocalService.streamHints(TEST_USER_ID, sessionIdA, createSampleHints(300));
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(300);

        boolean success = mLocalService.streamHints(
                TEST_USER_ID_2, sessionIdB, createSampleHints(201));
        assertThat(success).isTrue();

        String scopedKeyA = getSessionIdWithUid(TEST_USER_ID, sessionIdA);
        String scopedKeyB = getSessionIdWithUid(TEST_USER_ID_2, sessionIdB);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();

        assertThat(activeSessions.get(scopedKeyA).isFlushedToDb()).isFalse();
        assertThat(activeSessions.get(scopedKeyA).getHints()).hasSize(300);

        assertThat(activeSessions.get(scopedKeyB).isFlushedToDb()).isTrue();
        assertThat(activeSessions.get(scopedKeyB).getHints()).isNull();

        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(300);

        EgressValidationDatabase db = mDb;
        assertThat(db.getHintsForSession(scopedKeyB)).isNotEmpty();
        assertThat(db.getHintsForSession(scopedKeyA)).isEmpty();
    }

    @Test
    public void testEndSession_reclaimsInMemoryBudget() {
        String sessionId = "end_reclaims_budget";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(300));
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(300);

        mLocalService.endSession(TEST_USER_ID, sessionId);
        assertThat(mHelper.getTotalInMemoryHintsForTesting()).isEqualTo(0);
    }

    @Test
    public void testValidation_flushed_worksInMemoryWithoutDbWrite() {
        String sessionId = "validate_db_session";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        EgressValidationDatabase db = mDb;
        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);

        assertThat(db.getHintsForSession(scopedKey)).isNotEmpty();

        Mockito.reset(mMockBackgroundExecutor);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return null;
        }).when(mMockBackgroundExecutor).execute(any(Runnable.class));

        mLocalService.onEgressSuccess(
                TEST_USER_ID,
                TEST_CALLING_UID,
                TEST_TARGET_UID,
                TEST_PACKAGE_NAME,
                createMockRequest(sessionId));

        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions.get(scopedKey).getHintCount()).isEqualTo(500);

        assertThat(db.getHintsForSession(scopedKey)).hasSize(501);
    }

    @Test
    public void testAuditing_underLimit_auditsFromMemory() throws Exception {
        String sessionId = "audit_memory_session";

        List<ContextHint> hints = createSampleHints(5);
        mLocalService.streamHints(TEST_USER_ID, sessionId, hints);

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID,
                TEST_CALLING_UID,
                TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME,
                mockRequest);

        ArgumentCaptor<PersistableBundle> bundleCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mMockPccManager).writeToAuditLog(
                bundleCaptor.capture(), eq(TEST_SANDBOX_PACKAGE_NAME), eq(TEST_USER_ID));

        PersistableBundle bundle = bundleCaptor.getValue();
        assertThat(bundle.getInt(AuditLogBundleKeys.FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        assertThat(bundle.getString(AuditLogBundleKeys.QUERY))
                .isEqualTo(TEST_REQUEST_CONTENT);
        assertThat(bundle.getInt(AuditLogBundleKeys.CALLING_UID)).isEqualTo(TEST_CALLING_UID);
        assertThat(bundle.getInt(AuditLogBundleKeys.DESTINATION_UID)).isEqualTo(TEST_TARGET_UID);

        String[] serializedHints = bundle.getStringArray(AuditLogBundleKeys.HINTS);
        assertThat(serializedHints).hasLength(5);

        for (int i = 0; i < 5; i++) {
            assertThat(serializedHints[i]).startsWith("BundleHint{");
            assertThat(serializedHints[i]).contains("mDataBundle.key_" + i + "=\"val_" + i + "\"");
        }
    }

    @Test
    public void testAuditing_withHints_populatesTrigger() throws Exception {
        String sessionId = "audit_trigger_session";

        List<ContextHint> hints = new ArrayList<>();
        hints.add(createHintWithPublisher("k1", "v1", "pkg1"));
        hints.add(createHintWithPublisher("k2", "v2", "pkg2"));
        hints.add(createHintWithPublisher("k3", "v3", "pkg1"));

        mLocalService.streamHints(TEST_USER_ID, sessionId, hints);

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        ArgumentCaptor<PersistableBundle> bundleCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mMockPccManager).writeToAuditLog(
                bundleCaptor.capture(), eq(TEST_SANDBOX_PACKAGE_NAME), eq(TEST_USER_ID));

        PersistableBundle bundle = bundleCaptor.getValue();
        assertThat(bundle.getString(AuditLogBundleKeys.TRIGGER)).isEqualTo("pkg1");
        assertThat(bundle.containsKey(AuditLogBundleKeys.HINTS)).isTrue();
    }

    @Test
    public void testAuditing_overLimit_auditsFromDb() throws Exception {
        String sessionId = "audit_db_session";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID,
                TEST_CALLING_UID,
                TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME,
                mockRequest);

        ArgumentCaptor<PersistableBundle> bundleCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mMockPccManager).writeToAuditLog(
                bundleCaptor.capture(), eq(TEST_SANDBOX_PACKAGE_NAME), eq(TEST_USER_ID));

        PersistableBundle bundle = bundleCaptor.getValue();
        assertThat(bundle.getInt(AuditLogBundleKeys.FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        assertThat(bundle.getInt(AuditLogBundleKeys.CALLING_UID)).isEqualTo(TEST_CALLING_UID);
        assertThat(bundle.getInt(AuditLogBundleKeys.DESTINATION_UID)).isEqualTo(TEST_TARGET_UID);
        String[] serializedHints = bundle.getStringArray(AuditLogBundleKeys.HINTS);
        assertThat(serializedHints).hasLength(501);
    }

    @Test
    public void testEndSession_flushed_deletesFromDb() {
        String sessionId = "end_session_db";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        EgressValidationDatabase db = mDb;
        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        assertThat(db.getHintsForSession(scopedKey)).isNotEmpty();

        mLocalService.endSession(TEST_USER_ID, sessionId);

        assertThat(db.getHintsForSession(scopedKey)).isEmpty();
    }

    @Test
    public void testCacheEviction_flushed_deletesFromDb() throws Exception {
        String sessionId = "evict_session_db";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        activeSessions.get(scopedKey).setCreationTimestamp(
                SystemClock.elapsedRealtime() - TimeUnit.HOURS.toMillis(25));

        mHelper.pruneStaleData();

        EgressValidationDatabase db = mDb;
        assertThat(db.getHintsForSession(scopedKey)).isEmpty();
    }

    @Test
    public void testAuditing_userIdMismatch_doesNotRetrieveHintsFromDb() throws Exception {
        String sessionId = "user_mismatch_session";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        EgressValidationDatabase db = mDb;

        String scopedSessionId1 = getSessionIdWithUid(TEST_USER_ID, sessionId);
        String scopedSessionId2 = getSessionIdWithUid(TEST_USER_ID_2, sessionId);
        assertThat(db.getHintsForSession(scopedSessionId1)).isNotEmpty();
        assertThat(db.getHintsForSession(scopedSessionId2)).isEmpty();

        Mockito.reset(mMockBackgroundExecutor);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return null;
        }).when(mMockBackgroundExecutor).execute(any(Runnable.class));

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID_2, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        verify(mMockPccManager, never()).writeToAuditLog(any(), any(), anyInt());
    }

    @Test
    public void testAuditing_auditModeLimited_auditsWithoutHints() throws Exception {
        mInjector.setAuditModeStatus(PccSandboxManager.STATUS_LIMITED);

        String sessionId = "audit_limited_session";

        List<ContextHint> hints = createSampleHints(5);
        mLocalService.streamHints(TEST_USER_ID, sessionId, hints);

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        ArgumentCaptor<PersistableBundle> bundleCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mMockPccManager).writeToAuditLog(
                bundleCaptor.capture(), eq(TEST_SANDBOX_PACKAGE_NAME), eq(TEST_USER_ID));

        PersistableBundle bundle = bundleCaptor.getValue();
        assertThat(bundle.getInt(AuditLogBundleKeys.FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        assertThat(bundle.getString(AuditLogBundleKeys.SESSION_ID)).isEqualTo(sessionId);
        assertThat(bundle.getInt(AuditLogBundleKeys.USER_ID)).isEqualTo(TEST_USER_ID);
        assertThat(bundle.getInt(AuditLogBundleKeys.CALLING_UID)).isEqualTo(TEST_CALLING_UID);
        assertThat(bundle.getInt(AuditLogBundleKeys.DESTINATION_UID)).isEqualTo(TEST_TARGET_UID);
        assertThat(bundle.getString(AuditLogBundleKeys.QUERY))
                .isEqualTo(TEST_REQUEST_CONTENT);

        assertThat(bundle.containsKey(AuditLogBundleKeys.HINTS)).isFalse();
    }

    @Test
    public void testAuditing_auditModeOff_doesNotAudit() throws Exception {
        mInjector.setAuditModeStatus(PccSandboxManager.STATUS_OFF);

        String sessionId = "audit_off_session";

        List<ContextHint> hints = createSampleHints(5);
        mLocalService.streamHints(TEST_USER_ID, sessionId, hints);

        reset(mMockBackgroundExecutor);

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        verify(mMockBackgroundExecutor, never()).execute(any());
        verify(mMockPccManager, never()).writeToAuditLog(any(), any(), anyInt());
    }

    @Test
    public void testAuditing_nullQuery_doesNotAudit() throws Exception {
        reset(mMockBackgroundExecutor);

        AssistantQueryRequest mockRequest = mock(AssistantQueryRequest.class);
        when(mockRequest.getQuery()).thenReturn(null);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        verify(mMockBackgroundExecutor, never()).execute(any());
    }

    @Test
    public void testAuditing_response_auditsSuccessfully() throws Exception {
        String sessionId = "audit_response_session";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(5));

        AssistantQueryRequest mockRequest = createMockRequest(sessionId);
        AssistantQueryResponse mockResponse = mock(AssistantQueryResponse.class);
        when(mockResponse.getQueryId()).thenReturn(sessionId);
        when(mockResponse.getQueryResponse()).thenReturn(TEST_RESPONSE_CONTENT);
        when(mockResponse.toString()).thenReturn(TEST_RESPONSE_CONTENT);

        mLocalService.onQueryResponseReceived(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest, mockResponse);

        ArgumentCaptor<PersistableBundle> bundleCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mMockPccManager).writeToAuditLog(
                bundleCaptor.capture(), eq(TEST_SANDBOX_PACKAGE_NAME), eq(TEST_USER_ID));

        PersistableBundle bundle = bundleCaptor.getValue();
        assertThat(bundle.getInt(AuditLogBundleKeys.FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        assertThat(bundle.getString(AuditLogBundleKeys.RESPONSE))
                .isEqualTo(TEST_RESPONSE_CONTENT);
        assertThat(bundle.getInt(AuditLogBundleKeys.CALLING_UID)).isEqualTo(TEST_CALLING_UID);
        assertThat(bundle.getInt(AuditLogBundleKeys.DESTINATION_UID)).isEqualTo(TEST_TARGET_UID);
    }

    @Test
    public void testAuditing_unsupportedRequestType_doesNotAudit() throws Exception {
        reset(mMockBackgroundExecutor);

        EgressRequest<?> mockRequest = mock(EgressRequest.class);
        mLocalService.onEgressSuccess(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest);

        verify(mMockBackgroundExecutor, never()).execute(any());
    }

    @Test
    public void testAuditing_unsupportedResponseType_doesNotAudit() throws Exception {
        reset(mMockBackgroundExecutor);

        AssistantQueryRequest mockRequest = createMockRequest("some_session");
        EgressResponse mockResponse = mock(EgressResponse.class);
        mLocalService.onQueryResponseReceived(
                TEST_USER_ID, TEST_CALLING_UID, TEST_TARGET_UID,
                TEST_SANDBOX_PACKAGE_NAME, mockRequest, mockResponse);

        verify(mMockBackgroundExecutor, never()).execute(any());
    }

    @Test
    public void testStreamHints_overActiveSessionLimit_rejectsNewSession() {
        int limit = AssistantQueryEgressValidationProcessor.ACTIVE_SESSION_LIMIT;
        for (int i = 0; i < limit; i++) {
            String sessionId = "session_" + i;
            boolean success = mLocalService.streamHints(
                    TEST_USER_ID, sessionId, createSampleHints(1));
            assertThat(success).isTrue();
        }

        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).hasSize(limit);

        String extraSessionId = "session_" + limit;
        boolean success = mLocalService.streamHints(
                TEST_USER_ID, extraSessionId, createSampleHints(1));
        assertThat(success).isFalse();

        activeSessions = mHelper.getActiveSessionsForTesting();
        assertThat(activeSessions).hasSize(limit);
        String extraScopedKey = getSessionIdWithUid(TEST_USER_ID, extraSessionId);
        assertThat(activeSessions).doesNotContainKey(extraScopedKey);

        for (int i = 0; i < limit; i++) {
            String scopedKey = getSessionIdWithUid(TEST_USER_ID, "session_" + i);
            assertThat(activeSessions).containsKey(scopedKey);
        }
    }

    @Test
    public void testCleanupJobService_execution_prunesData() throws Exception {
        String sessionId = "job_cleanup_session";

        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));

        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        EgressValidationDatabase db = mDb;
        assertThat(db.getHintsForSession(scopedKey)).isNotEmpty();

        Map<String, SessionInfo> activeSessions = mHelper.getActiveSessionsForTesting();
        activeSessions.get(scopedKey).setCreationTimestamp(
                SystemClock.elapsedRealtime() - TimeUnit.HOURS.toMillis(25));

        doAnswer(invocation -> {
            mHelper.pruneStaleData();
            return null;
        }).when(mMockPccManager).onPeriodicCleanupJob();
        LocalServices.addService(PccSandboxManagerInternal.class, mMockPccManager);
        try {
            PccEgressPeriodicService jobService =
                    new PccEgressPeriodicService();
            attachContextToService(jobService);
            jobService.onBind(null);

            JobParameters mockParams = mock(JobParameters.class);

            boolean workOngoing = jobService.onStartJob(mockParams);
            assertThat(workOngoing).isTrue();

            // Synchronize with BackgroundThread to wait for the pruning to complete
            final CountDownLatch latch = new CountDownLatch(1);
            BackgroundThread.getExecutor().execute(latch::countDown);
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();

            assertThat(db.getHintsForSession(scopedKey)).isEmpty();
        } finally {
            LocalServices.removeServiceForTest(PccSandboxManagerInternal.class);
        }
    }

    private void attachContextToService(android.app.Service service) {
        try {
            java.lang.reflect.Method method =
                    android.content.ContextWrapper.class.getDeclaredMethod(
                            "attachBaseContext", Context.class);
            method.setAccessible(true);
            method.invoke(service, mContext);
        } catch (Exception e) {
            throw new RuntimeException("Failed to attach context to service", e);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testInjector_auditModeEnabled_flagEnabled() {
        EgressValidationHelper.Injector injector =
                new EgressValidationHelper.Injector();

        try {
            PccProperties.audit_mode_status(PccProperties.audit_mode_status_values.OFF);
            assertEquals(PccSandboxManager.STATUS_OFF, injector.getAuditModeStatus());

            PccProperties.audit_mode_status(PccProperties.audit_mode_status_values.LIMITED);
            assertEquals(PccSandboxManager.STATUS_LIMITED, injector.getAuditModeStatus());

            PccProperties.audit_mode_status(PccProperties.audit_mode_status_values.ALL);
            assertEquals(PccSandboxManager.STATUS_ALL, injector.getAuditModeStatus());
        } catch (AssertionError e) {
            throw e;
        } catch (RuntimeException e) {
            // Sysprop set non-permitted in non-root test environment
        }
    }

    @Test
    public void testOnUserUnlocking_systemUser_clearsDatabase() {
        String sessionId = "unlock_system_session";
        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));
        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        assertThat(mDb.getHintsForSession(scopedKey)).isNotEmpty();

        mHelper.onUserUnlocking(android.os.UserHandle.USER_SYSTEM);

        assertThat(mDb.getHintsForSession(scopedKey)).isEmpty();
    }

    @Test
    public void testOnUserUnlocking_nonSystemUser_doesNotClearDatabase() {
        String sessionId = "unlock_non_system_session";
        mLocalService.streamHints(TEST_USER_ID, sessionId, createSampleHints(501));
        String scopedKey = getSessionIdWithUid(TEST_USER_ID, sessionId);
        assertThat(mDb.getHintsForSession(scopedKey)).isNotEmpty();

        mHelper.onUserUnlocking(TEST_USER_ID);

        assertThat(mDb.getHintsForSession(scopedKey)).isNotEmpty();
    }

    @Test
    public void testSerializeConversationHint_flattensNestedConversationEvents() {
        final Instant timestamp = Instant.ofEpochMilli(1700000000000L);
        final ConversationEnterEvent enterEvent =
                new ConversationEnterEvent(
                        "test_conv_session_123", timestamp, timestamp);
        final ConversationHint hint = new ConversationHint.Builder(enterEvent).build();

        String[] serialized = EgressValidationUtils.serializeHintsToStrings(List.of(hint));
        assertThat(serialized).hasLength(1);
        assertThat(serialized[0]).startsWith("ConversationHint{");
        assertThat(serialized[0])
                .contains("mConversationEvent.mConversationSessionId=\"test_conv_session_123\"");
    }

    @Test
    public void testSerializeNotificationHint_flattensNotificationEventAndExtras() {
        final Notification notification = new Notification();
        final StatusBarNotification sbn =
                new StatusBarNotification(
                        "com.example.notifier",
                        "com.example.notifier",
                        101,
                        "tag_1",
                        1000,
                        0,
                        notification,
                        UserHandle.CURRENT,
                        null,
                        1700000000000L);
        final NotificationDetails details = new NotificationDetails(sbn);
        final NotificationChannel channel =
                new NotificationChannel(
                        "test_channel", "Test Channel", NotificationManager.IMPORTANCE_DEFAULT);
        final NotificationListenerService.RankingMap rankingMap =
                new NotificationListenerService.RankingMap(
                        new NotificationListenerService.Ranking[0]);
        final NotificationEnqueuedEvent enqueuedEvent =
                new NotificationEnqueuedEvent(details, channel, rankingMap);
        final NotificationHint hint = new NotificationHint.Builder(enqueuedEvent).build();

        String[] serialized = EgressValidationUtils.serializeHintsToStrings(List.of(hint));
        assertThat(serialized).hasLength(1);
        assertThat(serialized[0]).startsWith("NotificationHint{");
        assertThat(serialized[0])
                .contains("mNotificationEvent.mNotificationChannel.mId=\"test_channel\"");
        assertThat(serialized[0])
                .contains("mNotificationEvent.mNotificationChannel.mName=\"Test Channel\"");
        assertThat(serialized[0])
                .contains(
                        "mNotificationEvent.mNotificationDetails.mKey="
                                + "\"-2|com.example.notifier|101|tag_1|1000\"");
        assertThat(serialized[0])
                .contains(
                        "mNotificationEvent.mNotificationDetails.mPackageName="
                                + "\"com.example.notifier\"");
        assertThat(serialized[0])
                .contains(
                        "mNotificationEvent.mNotificationDetails.mPostTimeMillis="
                                + "\"1700000000000\"");
        assertThat(serialized[0])
                .contains("mNotificationEvent.mNotificationDetails.mUser.mHandle=\"-2\"");
    }

    @Test
    public void testSerializeMessagesHint_flattensChatMessageDataList() {
        final ChatMessageData chatMessage =
                new ChatMessageData.Builder()
                        .setText("Hello from Alice")
                        .setAuthor("Alice")
                        .setReferenceTime(Instant.ofEpochMilli(1700000000000L))
                        .setOutgoingMessage(false)
                        .build();
        final MessagesHint hint =
                new MessagesHint.Builder("com.example.chat")
                        .setChatMessages(List.of(chatMessage))
                        .build();

        String[] serialized = EgressValidationUtils.serializeHintsToStrings(List.of(hint));
        assertThat(serialized).hasLength(1);
        assertThat(serialized[0]).startsWith("MessagesHint{");
        assertThat(serialized[0]).contains("mPackageName=\"com.example.chat\"");
        assertThat(serialized[0]).contains("mChatMessages[0].mText=\"Hello from Alice\"");
        assertThat(serialized[0]).contains("mChatMessages[0].mAuthor=\"Alice\"");
        assertThat(serialized[0])
                .contains("mChatMessages[0].mReferenceTime=\"2023-11-14T22:13:20Z\"");
        assertThat(serialized[0]).contains("mChatMessages[0].mIsOutgoingMessage=\"false\"");
    }

    @Test
    public void testSerializeBundleHint_flattensBundleDataAndArrays() {
        final Bundle bundle = new Bundle();
        bundle.putString("string_key", "sample_value");
        bundle.putInt("int_key", 42);
        bundle.putStringArray("array_key", new String[] {"item1", "item2"});

        final Bundle innerBundle = new Bundle();
        innerBundle.putBoolean("nested_bool", true);
        bundle.putBundle("inner_bundle", innerBundle);

        final BundleHint hint = new BundleHint.Builder().setDataBundle(bundle).build();

        String[] serialized = EgressValidationUtils.serializeHintsToStrings(List.of(hint));
        assertThat(serialized).hasLength(1);
        assertThat(serialized[0]).startsWith("BundleHint{");
        assertThat(serialized[0]).contains("mDataBundle.string_key=\"sample_value\"");
        assertThat(serialized[0]).contains("mDataBundle.int_key=\"42\"");
        assertThat(serialized[0]).contains("mDataBundle.array_key[0]=\"item1\"");
        assertThat(serialized[0]).contains("mDataBundle.array_key[1]=\"item2\"");
        assertThat(serialized[0]).contains("mDataBundle.inner_bundle.nested_bool=\"true\"");
    }

    @Test
    public void testExtractFlattenedFields_handlesAllCollectionAndMapTypes() {
        class ComplexContainer {
            final List<String> mList = List.of("list_item_0", "list_item_1");
            final ArraySet<String> mSet = new ArraySet<>(Set.of("set_item"));
            final ArrayMap<String, String> mArrayMap = new ArrayMap<>();
            final String[] mNativeArray = new String[] {"arr_0", "arr_1"};

            ComplexContainer() {
                mArrayMap.put("map_k1", "map_v1");
            }
        }

        ComplexContainer container = new ComplexContainer();
        Map<String, String> fields = EgressValidationUtils.extractFlattenedFields(container);

        assertThat(fields).containsEntry("mList[0]", "list_item_0");
        assertThat(fields).containsEntry("mList[1]", "list_item_1");
        assertThat(fields).containsEntry("mSet[0]", "set_item");
        assertThat(fields).containsEntry("mArrayMap.map_k1", "map_v1");
        assertThat(fields).containsEntry("mNativeArray[0]", "arr_0");
        assertThat(fields).containsEntry("mNativeArray[1]", "arr_1");
    }

    @Test
    public void testExtractFlattenedFields_capsAtMaxFieldsLimit() {
        Bundle largeBundle = new Bundle();
        for (int i = 0; i < 1500; i++) {
            largeBundle.putString("key_" + i, "val_" + i);
        }

        Map<String, String> fields = EgressValidationUtils.extractFlattenedFields(largeBundle);
        assertThat(fields.size()).isEqualTo(1000);
    }

    @Test
    public void testExtractFlattenedFields_handlesExceptionGracefully() {
        // Passing null returns empty map
        Map<String, String> nullFields = EgressValidationUtils.extractFlattenedFields(null);
        assertThat(nullFields).isEmpty();

        // Object whose field access or method might throw in unexpected ways
        Object throwingObj = new Object() {
            @Override
            public String toString() {
                throw new RuntimeException("Simulated exception during evaluation");
            }
        };

        Map<String, String> fields = EgressValidationUtils.extractFlattenedFields(throwingObj);
        assertThat(fields).isNotNull();
    }

    private static class TestInjector extends EgressValidationHelper.Injector {
        private final PccSandboxManagerInternal mPccManager;
        private boolean mAuditModeEnabled = true;

        TestInjector(PccSandboxManagerInternal pccManager) {
            mPccManager = pccManager;
        }

        private int mAuditModeStatus = PccSandboxManager.STATUS_ALL;

        void setAuditModeStatus(int status) {
            mAuditModeStatus = status;
            mAuditModeEnabled = (status == PccSandboxManager.STATUS_ALL);
        }

        @Override
        boolean auditModeEnabled() {
            return mAuditModeEnabled;
        }

        @Override
        int getAuditModeStatus() {
            return mAuditModeStatus;
        }

        @Override
        PccSandboxManagerInternal getPccSandboxManagerInternal() {
            return mPccManager;
        }
    }
}
