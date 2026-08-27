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

package com.android.server.dataleakprevention;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.dataleakprevention.DataLeakPreventionManagerInternal.EXTRA_CONTENT_URI_MODE_FLAGS;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.StatsManager;
import android.app.admin.SecurityLog;
import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
import android.app.admin.dataleakprevention.CheckContentUriAccessParams;
import android.app.admin.dataleakprevention.CheckContentUriOperationParams;
import android.app.admin.dataleakprevention.DataLeakPreventionManager;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DataLeakPreventionRules;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdict;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictBlock;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictRedact;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictTransport;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.PortableStorageMatcher;
import android.app.admin.dataleakprevention.SharedStorageMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.app.admin.dataleakprevention.StorageDestinationMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.app.admin.dataleakprevention.reporting.DataLeakPreventionEvent;
import android.app.admin.dataleakprevention.reporting.DataTransferPayload;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureImagePayload;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureItem;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureVideoPayload;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ModuleInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IpcDataCache;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.UserHandle;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.Presubmit;
import android.print.PrintJobInfo;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.stats.dataleakprevention.ActionType;
import android.stats.dataleakprevention.CacheStatus;
import android.util.StatsEvent;
import android.util.StatsEventTestUtils;
import android.util.StatsLog;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.util.FrameworkStatsLog;
import com.android.os.AtomsProto.Atom;
import com.android.os.dataleakprevention.DataleakpreventionExtensionAtoms;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.dataleakprevention.policymatcher.FastRule;
import com.android.server.pm.UserManagerInternal;
import com.android.server.wm.ActivityInterceptorCallback;
import com.android.server.wm.ActivityTaskManagerInternal;

import com.google.protobuf.ExtensionRegistryLite;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.File;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/** Tests for {@link DataLeakPreventionService}. */
@RunWith(AndroidJUnit4.class)
@Presubmit
public class DataLeakPreventionServiceTest {

    private static final int USER_ID_1 = 10;
    private static final int SOURCE_UID = 1010000;
    private static final int TARGET_UID = 1010001;
    private static final int USER_ID_UNTRUSTED = 11;
    private static final int SOURCE_UID_UNTRUSTED = 1110000;
    private static final Instant INSTANT_NOW = Instant.ofEpochMilli(1000000000000L);
    private static final String SOURCE_PACKAGE = "com.example.source";
    private static final String TARGET_PACKAGE = "com.example.target";
    private static final String RULE_ID = "data transfer rule";
    private static final int DEVICE_ID_1 = Context.DEVICE_ID_DEFAULT;
    private static final Uri TEST_URI = Uri.parse("content://authority/path");
    private static final StorageVolume TEST_PRIMARY_STORAGE_VOLUME = mock(StorageVolume.class);

    private FakePermissionEnforcer mPermissionEnforcer;
    private DataLeakPreventionService mService;
    private DataLeakPreventionManagerInternal mInternalService;
    private TrackingDirectExecutor mExecutor;

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private PackageManagerInternal mPackageManagerInternal;
    @Mock private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock private UserManagerInternal mUserManagerInternal;
    @Mock private ContentResolver mContentResolver;
    @Mock private StorageManager mStorageManager;
    @Mock private DataLeakPreventionUiHandler mUiHandler;
    @Mock private InstantSource mInstantSource;

    private MockitoSession mMockitoSession;

    private static class TrackingDirectExecutor implements Executor {
        int executeCount = 0;

        @Override
        public void execute(Runnable command) {
            executeCount++;
            command.run();
        }
    }

    @Before
    public void setUp() throws Exception {
        IpcDataCache.disableForTestMode();
        MockitoAnnotations.initMocks(this);

        mPermissionEnforcer = new FakePermissionEnforcer();
        mPermissionEnforcer.grant(Manifest.permission.CHECK_DATA_LEAK_PREVENTION);
        when(mContext.getSystemServiceName(eq(PermissionEnforcer.class)))
                .thenReturn(Context.PERMISSION_ENFORCER_SERVICE);
        when(mContext.getSystemService(eq(Context.PERMISSION_ENFORCER_SERVICE)))
                .thenReturn(mPermissionEnforcer);
        when(mContext.getSystemService(eq(PermissionEnforcer.class)))
                .thenReturn(mPermissionEnforcer);
        when(mContext.getSystemServiceName(eq(StorageManager.class)))
                .thenReturn(Context.STORAGE_SERVICE);
        when(mContext.getSystemService(eq(Context.STORAGE_SERVICE))).thenReturn(mStorageManager);
        when(mContext.getSystemService(eq(StorageManager.class))).thenReturn(mStorageManager);
        when(mStorageManager.getPrimaryStorageVolume()).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);
        when(mStorageManager.getStorageVolume(any(Uri.class)))
                .thenReturn(TEST_PRIMARY_STORAGE_VOLUME);
        when(mStorageManager.getStorageVolume(any(File.class)))
                .thenReturn(TEST_PRIMARY_STORAGE_VOLUME);
        when(TEST_PRIMARY_STORAGE_VOLUME.isPrimary()).thenReturn(true);

        mMockitoSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(SecurityLog.class)
                        .spyStatic(DataLeakPreventionEventReporter.class)
                        .mockStatic(StatsLog.class)
                        .mockStatic(MediaStore.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        ExtendedMockito.doReturn(true)
                .when(() -> DataLeakPreventionEventReporter.isReportingEnabled());
        ExtendedMockito.doAnswer(invocation -> 0)
                .when(() -> SecurityLog.writeDataLeakPreventionEvent(any()));

        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);

        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.createContextAsUser(any(), anyInt())).thenReturn(mContext);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);

        // Setup the default testing caller as trusted for Binder APIs
        when(mPackageManager.getPackagesForUid(Binder.getCallingUid()))
                .thenReturn(new String[] {DocumentsContract.PACKAGE_DOCUMENTS_UI});
        try {
            when(mPackageManager.getModuleInfo(
                            eq(DocumentsContract.PACKAGE_DOCUMENTS_UI), anyInt()))
                    .thenReturn(mock(ModuleInfo.class));
        } catch (PackageManager.NameNotFoundException e) {
            // ignore
        }

        when(mPackageManager.getPackagesForUid(SOURCE_UID))
                .thenReturn(new String[] {SOURCE_PACKAGE});
        when(mPackageManager.getPackagesForUid(TARGET_UID))
                .thenReturn(new String[] {TARGET_PACKAGE});

        when(mInstantSource.instant()).thenReturn(INSTANT_NOW);

        mExecutor = new TrackingDirectExecutor();
        mService = new DataLeakPreventionService(mContext, mExecutor, mUiHandler, mInstantSource);
        mInternalService = mService.mLocalService;
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testEvaluate_noPolicy_returnsNull() {
        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_1,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNull();
    }

    @Test
    public void testEvaluate_unmatchedUser_returnsNull() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));

        // Set policy for user 10
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Evaluate for user 11 (should not match user 10's policy)
        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_UNTRUSTED,
                        "pkg.source",
                        USER_ID_UNTRUSTED,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNull();
    }

    @Test
    public void testPolicyChanged_nullPolicy_clearsRules() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        FastRule matchBefore =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_1,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(matchBefore).isNotNull();

        // Clear policy by passing null
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, null);

        FastRule matchAfter =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_1,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);
        assertThat(matchAfter).isNull();
    }

    @Test
    public void testEvaluate_ruleMatchesExactSource_returnsRuleEnforcement() {
        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source", "pkg.other"),
                        null, // Wildcard dest
                        null, // Wildcard action
                        blockAction);

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_UNTRUSTED,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNotNull();
        assertThat(match.getOriginalRule().getRuleId()).isEqualTo("rule1");
        assertThat(match.getOriginalRule().getEnforcementAction()).isEqualTo(blockAction);
    }

    @Test
    public void testEvaluate_ruleMismatchesSource_returnsNull() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.different_source", // Mismatch
                        USER_ID_1,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNull();
    }

    @Test
    public void testEvaluate_matchesUserAffiliatedState_self() {
        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        null,
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                "pkg.dest"),
                        null,
                        blockAction);

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Action crossing inside same user (SELF profile check)
        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_1, // Same user means SELF
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNotNull();
        assertThat(match.getOriginalRule().getRuleId()).isEqualTo("rule1");
        assertThat(match.getOriginalRule().getEnforcementAction()).isEqualTo(blockAction);
    }

    @Test
    public void testEvaluate_sameUserSamePackage_returnsNull() {
        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule("rule1", null, null, null, blockAction);

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Same user, same package - should return null.
        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.dest",
                        USER_ID_1,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(match).isNull();
    }

    @Test
    public void testEvaluate_mismatchesUserAffiliatedState_other() {
        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        null,
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                "pkg.dest"),
                        null,
                        blockAction);

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Action crossing into different user
        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_UNTRUSTED, // Different user means OTHER
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        // Because rule requires SELF, this should fall through to allow
        assertThat(match).isNull();
    }

    @Test
    public void testEvaluate_firstMatchWinsPriority() {
        EnforcementAction redactAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ true);

        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

        // Rule 1: Wildcard source, exact dest "pkg.dest" -> REDACT
        DataLeakPreventionRule rule1 =
                new DataLeakPreventionRule.Builder("rule1", redactAction)
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        "pkg.dest"))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();

        // Rule 2: Exact source "pkg.source", wildcard dest -> BLOCK
        DataLeakPreventionRule rule2 =
                new DataLeakPreventionRule.Builder("rule2", blockAction)
                        .setSourceMatcher(createSourceMatcher("pkg.source"))
                        .build();

        DataLeakPreventionRules policy = new DataLeakPreventionRules(Arrays.asList(rule1, rule2));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        FastRule match =
                mService.evaluateDataLeakPrevention(
                        USER_ID_1,
                        "pkg.source",
                        USER_ID_UNTRUSTED,
                        "pkg.dest",
                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE);

        // Both rules technically match the event (pkg.source -> pkg.dest on UNTRUSTED).
        // Since rule1 is listed first, First-Match-Wins should return redactAction.
        assertThat(match).isNotNull();
        assertThat(match.getOriginalRule().getRuleId()).isEqualTo("rule1");
        assertThat(match.getOriginalRule().getEnforcementAction()).isEqualTo(redactAction);
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_defaultFalse() {
        assertThat(mInternalService.isScreenCaptureDataLeakPreventionEnabled(List.of(USER_ID_1)))
                .isFalse();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_nullUserIds_returnsFalse() {
        assertThat(mInternalService.isScreenCaptureDataLeakPreventionEnabled(null)).isFalse();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_emptyUserIds_returnsFalse() {
        assertThat(
                        mInternalService.isScreenCaptureDataLeakPreventionEnabled(
                                Collections.emptyList()))
                .isFalse();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_dlpManagedUser_returnsTrue() {
        setupDataTransferPolicy(true);
        assertThat(mInternalService.isScreenCaptureDataLeakPreventionEnabled(List.of(USER_ID_1)))
                .isTrue();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_dlpUnmanagedUser_returnsFalse() {
        setupDataTransferPolicy(true);
        assertThat(
                        mInternalService.isScreenCaptureDataLeakPreventionEnabled(
                                List.of(USER_ID_UNTRUSTED)))
                .isFalse();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_dlpPolicyAllUsers_returnsTrue() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        null,
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(UserHandle.USER_ALL, policy);

        assertThat(
                        mInternalService.isScreenCaptureDataLeakPreventionEnabled(
                                List.of(USER_ID_UNTRUSTED)))
                .isTrue();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_devicePolicy_disallowed_returnsTrue() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        assertThat(mInternalService.isScreenCaptureDataLeakPreventionEnabled(List.of(USER_ID_1)))
                .isTrue();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_devicePolicy_disallowed_diffUser_returnsFalse() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        assertThat(
                        mInternalService.isScreenCaptureDataLeakPreventionEnabled(
                                List.of(USER_ID_UNTRUSTED)))
                .isFalse();
    }

    @Test
    public void testIsScreenCaptureDlpEnabled_devicePolicy_allUsersDisallowed_returnsTrue() {
        mInternalService.setScreenCaptureDisallowedUser(UserHandle.USER_ALL, true);
        assertThat(mInternalService.isScreenCaptureDataLeakPreventionEnabled(List.of(USER_ID_1)))
                .isTrue();
    }

    @Test
    public void testIsScreenCaptureDisallowed_defaultFalse() {
        assertThat(mInternalService.isScreenCaptureDisallowed(SOURCE_UID)).isFalse();
    }

    @Test
    public void testIsScreenCaptureDisallowed_devicePolicy_disallowed_returnsTrue() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        assertThat(mInternalService.isScreenCaptureDisallowed(SOURCE_UID)).isTrue();
    }

    @Test
    public void testIsScreenCaptureDisallowed_devicePolicy_allowed_returnsFalse() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, false);
        assertThat(mInternalService.isScreenCaptureDisallowed(SOURCE_UID)).isFalse();
    }

    @Test
    public void testIsScreenCaptureDisallowed_dlpPolicy_returnsFalse() {
        // When DLP policy is enabled, it should not be disallowed because target is unknown.
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        assertThat(mInternalService.isScreenCaptureDisallowed(SOURCE_UID)).isFalse();
    }

    @Test
    public void testCheckScreenCaptureAction_defaultAllowed() {
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_nullOrEmptySourceUids_returnsAllow() {
        assertThat(mInternalService.checkScreenCaptureAction(null, TARGET_UID))
                .isInstanceOf(DataLeakPreventionVerdictAllow.class);
        assertThat(mInternalService.checkScreenCaptureAction(Collections.emptyList(), TARGET_UID))
                .isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_blocked_returnsBlock() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_redacted_returnsRedact() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_redact_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_allowed_returnsAllow() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_allow_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_nullTargetPackages_returnsBlock() {
        setupDataTransferPolicy(true);
        int unknownTargetUid = 9990000;
        when(mPackageManager.getPackagesForUid(unknownTargetUid)).thenReturn(null);
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ unknownTargetUid);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_emptyTargetPackages_returnsBlock() {
        setupDataTransferPolicy(true);
        int unknownTargetUid = 9990002;
        when(mPackageManager.getPackagesForUid(unknownTargetUid)).thenReturn(new String[0]);
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ unknownTargetUid);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_multipleTargetPackages_returnsBlock() {
        setupDataTransferPolicy(true);
        int sharedTargetUid = 9990001;
        when(mPackageManager.getPackagesForUid(sharedTargetUid))
                .thenReturn(new String[] {"pkg.one", "pkg.two"});
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ sharedTargetUid);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_multipleSources_oneBlocked_blocksEarly() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID_UNTRUSTED, SOURCE_UID),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_mixedRedactAndAllow_redacts() {
        DataLeakPreventionRule redactRule =
                new DataLeakPreventionRule.Builder(
                                "rule_redact",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_REDACTED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();
        DataLeakPreventionRule allowRule =
                new DataLeakPreventionRule.Builder(
                                "rule_allow",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher("pkg.other"))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(List.of(redactRule, allowRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        int otherSourceUid = 1030000;
        when(mPackageManager.getPackagesForUid(otherSourceUid))
                .thenReturn(new String[] {"pkg.other"});

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID, otherSourceUid),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_nullOrEmptySourcePackages_skipped() {
        int unknownSourceUid = 9990003;
        when(mPackageManager.getPackagesForUid(unknownSourceUid)).thenReturn(null);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(unknownSourceUid), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_emptySourcePkgs_skippedInRedact() {
        int unknownSourceUid = 9990003;
        when(mPackageManager.getPackagesForUid(unknownSourceUid)).thenReturn(null);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_redact_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID, unknownSourceUid),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_unmanagedSource_skipped() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID_UNTRUSTED),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_unmanagedSource_skippedInRedact() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_redact_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID, SOURCE_UID_UNTRUSTED),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_devicePolicy_disallowedUser_returnsRedact() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        // The existing AE policy only checks source, not target.
        // So the returned verdict is still redact even though target belongs to the
        // same user.
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_devicePolicy_mixed_returnsRedact() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        // The existing AE policy only checks source, not target.
        // So the returned verdict is still redact even though target belongs to the
        // same user.
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID, SOURCE_UID_UNTRUSTED),
                        /* targetUid= */ TARGET_UID);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_devicePolicy_userAllDisallowed_returnsRedact() {
        mInternalService.setScreenCaptureDisallowedUser(UserHandle.USER_ALL, true);
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID, SOURCE_UID_UNTRUSTED),
                        /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) verdict).getRedactAppUids())
                .containsExactly(SOURCE_UID, SOURCE_UID_UNTRUSTED);
    }

    @Test
    public void testCheckScreenCaptureAction_devicePolicy_disallowedDiffUser_returnsAllow() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID_UNTRUSTED),
                        /* targetUid= */ TARGET_UID);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpEnabled_noMatchingRule_devicePolicyIgnored() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_allow_rule",
                        createSourceMatcher("pkg.other"),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicyMatched_devicePolicyIgnored() {
        mInternalService.setScreenCaptureDisallowedUser(USER_ID_1, true);
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_allow_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenRecordingAction_defaultAllowed() {
        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenRecordingAction(
                        /* sourceUids= */ List.of(SOURCE_UID),
                        /* targetUid= */ TARGET_UID,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckScreenRecordingAction_dlpPolicy_blocked_returnsBlock() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenRecordingAction(
                        /* sourceUids= */ List.of(SOURCE_UID),
                        /* targetUid= */ TARGET_UID,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckScreenRecordingAction_dlpPolicy_blocked_sessionUpdate_returnsRedact() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenRecordingAction(
                        /* sourceUids= */ List.of(SOURCE_UID),
                        /* targetUid= */ TARGET_UID,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        DataLeakPreventionVerdictRedact redactVerdict = (DataLeakPreventionVerdictRedact) verdict;
        assertThat(redactVerdict.getRedactAppUids()).containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenRecordingAction_dlpPolicy_redact_returnsRedact() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_redact_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenRecordingAction(
                        /* sourceUids= */ List.of(SOURCE_UID),
                        /* targetUid= */ TARGET_UID,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        DataLeakPreventionVerdictRedact redactVerdict = (DataLeakPreventionVerdictRedact) verdict;
        assertThat(redactVerdict.getRedactAppUids()).containsExactly(SOURCE_UID);
    }

    @Test
    public void testCheckScreenCaptureAction_dlpPolicy_reportingEnabled_reportsEvent() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_report_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ true));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        mInternalService.checkScreenCaptureAction(
                /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void testCheckScreenRecordingAction_dlpPolicy_reportingEnabled_reportsEvent() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_report_rule",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ true));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        mInternalService.checkScreenRecordingAction(
                /* sourceUids= */ List.of(SOURCE_UID),
                /* targetUid= */ TARGET_UID,
                ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START);

        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void testCheckScreenCaptureAction_multipleSourcePackagesSharingUid_reportsAllPackages() {
        String package1 = "com.example.source1";
        String package2 = "com.example.source2";
        when(mPackageManager.getPackagesForUid(SOURCE_UID))
                .thenReturn(new String[] {package1, package2});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(package2),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionEvent[] capturedEvent = new DataLeakPreventionEvent[1];
        ExtendedMockito.doAnswer(
                        invocation -> {
                            capturedEvent[0] = invocation.getArgument(0);
                            return 0;
                        })
                .when(() -> SecurityLog.writeDataLeakPreventionEvent(any()));

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenCaptureAction(
                        /* sourceUids= */ List.of(SOURCE_UID), /* targetUid= */ TARGET_UID);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);

        DataLeakPreventionEvent event = capturedEvent[0];
        assertThat(event).isNotNull();
        ScreenCaptureImagePayload payload = (ScreenCaptureImagePayload) event.getPayload();
        List<String> reportedPackages =
                payload.getItems().stream().map(ScreenCaptureItem::getPackageName).toList();
        assertThat(reportedPackages).containsExactly(package1, package2);
    }

    @Test
    public void testCheckScreenRecordingAction_sharedUid_sessionUpdate_redactsAllPackages() {
        String package1 = "com.example.source1";
        String package2 = "com.example.source2";
        when(mPackageManager.getPackagesForUid(SOURCE_UID))
                .thenReturn(new String[] {package1, package2});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "screen_capture_block_rule",
                        createSourceMatcher(package1),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        DataLeakPreventionEvent[] capturedEvent = new DataLeakPreventionEvent[1];
        ExtendedMockito.doAnswer(
                        invocation -> {
                            capturedEvent[0] = invocation.getArgument(0);
                            return 0;
                        })
                .when(() -> SecurityLog.writeDataLeakPreventionEvent(any()));

        DataLeakPreventionVerdict verdict =
                mInternalService.checkScreenRecordingAction(
                        /* sourceUids= */ List.of(SOURCE_UID),
                        /* targetUid= */ TARGET_UID,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        DataLeakPreventionVerdictRedact redactVerdict = (DataLeakPreventionVerdictRedact) verdict;
        assertThat(redactVerdict.getRedactAppUids()).containsExactly(SOURCE_UID);

        DataLeakPreventionEvent event = capturedEvent[0];
        assertThat(event).isNotNull();
        ScreenCaptureVideoPayload payload = (ScreenCaptureVideoPayload) event.getPayload();
        List<String> reportedPackages =
                payload.getItems().stream().map(ScreenCaptureItem::getPackageName).toList();
        List<String> redactedPackages =
                payload.getItems().stream()
                        .filter(ScreenCaptureItem::isRedacted)
                        .map(ScreenCaptureItem::getPackageName)
                        .toList();
        assertThat(reportedPackages).containsExactly(package1, package2);
        assertThat(redactedPackages).containsExactly(package1, package2);
    }

    @Test
    public void checkDragAndDropAction_userNotManaged_returnsTrue() {
        setupDataTransferPolicy(true, true);

        boolean allowed =
                mInternalService.checkDragAndDropAction(
                        SOURCE_UID_UNTRUSTED, TARGET_UID, createClipData(201));

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void checkDragAndDropAction_clipDataNull_returnsTrue() {
        setupDataTransferPolicy(true, true);

        boolean allowed = mInternalService.checkDragAndDropAction(SOURCE_UID, TARGET_UID, null);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void checkDragAndDropAction_smallText_returnsTrue() {
        setupDataTransferPolicy(true, true);

        boolean allowed =
                mInternalService.checkDragAndDropAction(
                        SOURCE_UID, TARGET_UID, createClipData(100));

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void checkDragAndDropAction_largeTextAllowedRule_returnsTrue() {
        setupDataTransferPolicy(false, true);

        boolean allowed =
                mInternalService.checkDragAndDropAction(
                        SOURCE_UID, TARGET_UID, createClipData(201));

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void checkDragAndDropAction_largeTextBlockedRule_returnsFalse() {
        setupDataTransferPolicy(true, true);

        boolean allowed =
                mInternalService.checkDragAndDropAction(
                        SOURCE_UID, TARGET_UID, createClipData(201));

        assertThat(allowed).isFalse();
        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void checkDragAndDropAction_uriAlwaysChecksRule() {
        setupDataTransferPolicy(true, true);

        ClipData clipData =
                ClipData.newRawUri("label", Uri.parse("content://media/external/images/media/1"));
        boolean allowed = mInternalService.checkDragAndDropAction(SOURCE_UID, TARGET_UID, clipData);

        assertThat(allowed).isFalse();
        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void testEvaluateWithSourceAndActionType_noPolicy_returnsNull() {
        List<FastRule> matches =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, "pkg.source", TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(matches).isNull();
    }

    @Test
    public void testEvaluateWithSourceAndActionType_matchesSourceAndAction() {
        EnforcementAction blockAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        blockAction);

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        List<FastRule> matches =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, "pkg.source", TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).getOriginalRule().getRuleId()).isEqualTo("rule1");
    }

    @Test
    public void testEvaluateWithSourceAndActionType_mismatchesAction() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        List<FastRule> matches =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, "pkg.source", TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(matches).isEmpty();
    }

    @Test
    public void testEvaluateWithSourceAndActionType_lruCache_preservesResults() {
        setupDataTransferPolicy(true);

        // First call - should populate cache
        List<FastRule> matches1 =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, SOURCE_PACKAGE, TransferAction.ACTION_TYPE_DATA_TRANSFER);

        // Second call - should return same cached list (reference equality check)
        List<FastRule> matches2 =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, SOURCE_PACKAGE, TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(matches1).isSameInstanceAs(matches2);
    }

    @Test
    public void testEvaluateWithSourceAndActionType_policyChange_invalidatesCache() {
        setupDataTransferPolicy(true);

        List<FastRule> matches1 =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, SOURCE_PACKAGE, TransferAction.ACTION_TYPE_DATA_TRANSFER);

        // Change policy
        setupDataTransferPolicy(false);

        List<FastRule> matches2 =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, SOURCE_PACKAGE, TransferAction.ACTION_TYPE_DATA_TRANSFER);

        assertThat(matches1).isNotSameInstanceAs(matches2);
    }

    @Test
    public void testEvaluateWithSourceAndActionType_lruCache_evictsOldEntries() {
        setupDataTransferPolicy(true);

        // Cache size is 4. Let's add 5 entries.
        List<FastRule> m1 =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p1", 1);
        mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p2", 1);
        mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p3", 1);
        mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p4", 1);
        mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p5", 1); // Evict p1

        List<FastRule> m1_retry =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(USER_ID_1, "p1", 1);
        assertThat(m1).isNotSameInstanceAs(m1_retry);
    }

    @Test
    public void testEvaluateWithSourceAndActionType_exhaustiveMatchesMultipleRules() {
        DataLeakPreventionRule rule1 =
                new DataLeakPreventionRule.Builder(
                                "rule1",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher("pkg.source"))
                        .build();
        DataLeakPreventionRule rule2 =
                new DataLeakPreventionRule.Builder(
                                "rule2",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_REDACTED,
                                        /* reportingEnabled= */ true))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();

        DataLeakPreventionRule rule3 =
                new DataLeakPreventionRule.Builder(
                                "rule3",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher("pkg.other"))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(Arrays.asList(rule1, rule2, rule3));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        List<FastRule> matches =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, "pkg.source", TransferAction.ACTION_TYPE_SCREEN_CAPTURE);

        // rule1 matches (pkg.source), rule2 matches (wildcard), rule3 does not match (pkg.other)
        assertThat(matches).hasSize(2);
        assertThat(matches.get(0).getOriginalRule().getRuleId()).isEqualTo("rule1");
        assertThat(matches.get(1).getOriginalRule().getRuleId()).isEqualTo("rule2");
    }

    @Test
    public void testEvaluateWithSourceAndActionType_trimsTrailingIneffectiveRules() {
        DataLeakPreventionRule rule1 =
                new DataLeakPreventionRule.Builder(
                                "rule1",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .build();
        // Ineffective rule in the middle - should NOT be trimmed
        DataLeakPreventionRule rule2 =
                new DataLeakPreventionRule.Builder(
                                "rule2",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .build();
        DataLeakPreventionRule rule3 =
                new DataLeakPreventionRule.Builder(
                                "rule3",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_REDACTED,
                                        /* reportingEnabled= */ true))
                        .setTransferActionMatcher(
                                createTransferActionMatcher(
                                        TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                        .build();
        // Trailing ineffective rule - should be trimmed
        DataLeakPreventionRule rule4 =
                new DataLeakPreventionRule.Builder(
                                "rule4",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .build();

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(Arrays.asList(rule1, rule2, rule3, rule4));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        List<FastRule> matches =
                mService.evaluateDataLeakPreventionWithSourceAndActionType(
                        USER_ID_1, SOURCE_PACKAGE, TransferAction.ACTION_TYPE_SCREEN_CAPTURE);

        // rule1, rule2, rule3 should remain. rule4 should be trimmed.
        assertThat(matches).hasSize(3);
        assertThat(matches.get(0).getOriginalRule().getRuleId()).isEqualTo("rule1");
        assertThat(matches.get(1).getOriginalRule().getRuleId()).isEqualTo("rule2");
        assertThat(matches.get(2).getOriginalRule().getRuleId()).isEqualTo("rule3");
    }

    @Test
    public void testIsDataLeakPreventionEnabledForUser_noPolicy_returnsFalse() {
        assertThat(mService.isDataLeakPreventionEnabledForUser(USER_ID_1)).isFalse();
    }

    @Test
    public void testIsDataLeakPreventionEnabledForUser_managedUser_returnsTrue() {
        setupDataTransferPolicy(true);

        assertThat(mService.isDataLeakPreventionEnabledForUser(USER_ID_1)).isTrue();
    }

    @Test
    public void testIsDataLeakPreventionEnabledForUser_unmanagedUser_returnsFalse() {
        setupDataTransferPolicy(true);

        assertThat(mService.isDataLeakPreventionEnabledForUser(USER_ID_UNTRUSTED)).isFalse();
    }

    @Test
    public void testIsDataLeakPreventionEnabledForUser_clearedPolicy_returnsFalse() {
        setupDataTransferPolicy(true);
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                USER_ID_1, new DataLeakPreventionRules(Collections.emptyList()));

        assertThat(mService.isDataLeakPreventionEnabledForUser(USER_ID_1)).isFalse();
    }

    @Test
    public void testIsDataLeakPreventionEnabledForUser_withoutPermission_throwsSecurityException() {
        mPermissionEnforcer.revoke(Manifest.permission.CHECK_DATA_LEAK_PREVENTION);

        assertThrows(
                SecurityException.class,
                () -> mService.isDataLeakPreventionEnabledForUser(USER_ID_1));
    }

    @Test
    public void testIsDataTransferDataLeakPreventionEnabled_noPolicy_returnsFalse() {
        assertThat(mInternalService.isDataTransferDataLeakPreventionEnabled(USER_ID_1)).isFalse();
    }

    @Test
    public void testIsDataTransferDataLeakPreventionEnabled_managedUser_returnsTrue() {
        setupDataTransferPolicy(true);

        assertThat(mInternalService.isDataTransferDataLeakPreventionEnabled(USER_ID_1)).isTrue();
    }

    @Test
    public void testIsDataTransferDataLeakPreventionEnabled_unmanagedUser_returnsFalse() {
        setupDataTransferPolicy(true);

        assertThat(mInternalService.isDataTransferDataLeakPreventionEnabled(USER_ID_UNTRUSTED))
                .isFalse();
    }

    @Test
    public void testIsCheckOnClipboardReadRequired_exemptedDueToSmallTextLength_returnsFalse() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Exempted because it's small text
        boolean required =
                mInternalService.isCheckOnClipboardReadRequired(
                        USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(100));

        assertThat(required).isFalse();
    }

    @Test
    public void testIsCheckOnClipboardReadRequired_noMatch_returnsFalse() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.other"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        boolean required =
                mInternalService.isCheckOnClipboardReadRequired(
                        USER_ID_1, "pkg.source", DEVICE_ID_1, createClipData(201));

        assertThat(required).isFalse();
    }

    @Test
    public void testIsCheckOnClipboardReadRequired_match_returnsTrueAndStoresEvent() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        ClipData clipData = createClipData(201);
        boolean required =
                mInternalService.isCheckOnClipboardReadRequired(
                        USER_ID_1, "pkg.source", DEVICE_ID_1, clipData);

        assertThat(required).isTrue();
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1).mClipData)
                .isEqualTo(clipData);
    }

    @Test
    public void testIsCheckOnClipboardReadRequired_userMismatch_returnsFalse() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        // Call for a different user
        boolean required =
                mInternalService.isCheckOnClipboardReadRequired(
                        USER_ID_UNTRUSTED, "pkg.source", DEVICE_ID_1, createClipData(201));

        assertThat(required).isFalse();
    }

    @Test
    public void testCheckClipboardReadAction_samePackage_returnsTrue() {
        setupDataTransferPolicy(true, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        SOURCE_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void testCheckClipboardReadAction_matchesPrecachedBlockingRules_blocked() {
        setupDataTransferPolicy(true, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isFalse();
        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void testCheckClipboardReadAction_matchesPrecachedAllowingRules_allowed() {
        setupDataTransferPolicy(false, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(1);
    }

    @Test
    public void testCheckClipboardReadAction_noMatchingPrecachedRules_fallsBack_allowed() {
        setupDataTransferPolicy(false, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, "some.other.package", DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void testCheckClipboardReadAction_blocked_startsBlockDialogActivity() throws Exception {
        setupDataTransferPolicy(true, true);

        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        // Advance the clock by 250ms using mInstantSource instead of sleeping
        when(mInstantSource.instant()).thenReturn(INSTANT_NOW.plusMillis(250));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isFalse();

        verify(mUiHandler)
                .showClipboardBlockDialog(
                        eq(SOURCE_PACKAGE),
                        eq(USER_ID_1),
                        eq(TARGET_PACKAGE),
                        eq(USER_ID_1),
                        any(DataLeakPreventionRule.class));
    }

    public void testCheckClipboardReadAction_programmaticRead_blocked_doesNotStartBlockDialog()
            throws Exception {
        setupDataTransferPolicy(true, true);

        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ false);

        assertThat(allowed).isFalse();

        // Verify that UI handler is NEVER called for programmatic/synthetic reads (silent block)
        verify(mUiHandler, never())
                .showClipboardBlockDialog(anyString(), anyInt(), anyString(), anyInt(), any());
    }

    @Test
    public void
            testPrecheckClipboardReadAction_matchesPrecachedBlockingRules_userInitiated_alwaysAllowed() {
        setupDataTransferPolicy(true, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.precheckClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void
            testPrecheckClipboardReadAction_matchesPrecachedBlockingRules_programmatic_blocked() {
        setupDataTransferPolicy(true, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.precheckClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ false);

        // For programmatic precheck, evaluate rules right away and block (return false)
        assertThat(allowed).isFalse();
    }

    @Test
    public void testPrecheckClipboardReadAction_matchesPrecachedAllowingRules_allowed() {
        setupDataTransferPolicy(false, true);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        boolean allowed =
                mInternalService.precheckClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mExecutor.executeCount).isEqualTo(0);
    }

    @Test
    public void testCheckClipboardRead_calledTwice_firstComputesPayloadSecondSkips() {
        setupDataTransferPolicy(true, /* shouldReport= */ true);
        ClipData clipData = createClipData(201);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, clipData);

        // Initially, the cached write event's payload is null
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1)).isNotNull();
        assertThat(
                        mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1)
                                .getPayloadForReporting())
                .isNull();

        // First read computes payload
        boolean firstAllowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(firstAllowed).isFalse();
        assertThat(mExecutor.executeCount).isEqualTo(1);
        DataTransferPayload firstCachedPayload =
                mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1).getPayloadForReporting();
        assertThat(firstCachedPayload).isNotNull();

        // Second read skips computation and uses the same cached payload instance
        boolean secondAllowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(secondAllowed).isFalse();
        assertThat(mExecutor.executeCount).isEqualTo(2);
        assertThat(
                        mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1)
                                .getPayloadForReporting())
                .isSameInstanceAs(firstCachedPayload);
    }

    @Test
    public void testIsCheckOnClipboardReadRequired_multipleDevices_storesSeparateEvents() {
        setupDataTransferPolicy(true, true);
        ClipData clipData1 = createClipData(201);
        ClipData clipData2 = createClipData(202);
        int deviceId1 = 1;
        int deviceId2 = 2;

        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, deviceId1, clipData1);
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, deviceId2, clipData2);

        // Check device 1
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(deviceId1)).isNotNull();
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(deviceId1).mClipData)
                .isEqualTo(clipData1);

        // Check device 2
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(deviceId2)).isNotNull();
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(deviceId2).mClipData)
                .isEqualTo(clipData2);

        // First device read does not affect second device
        boolean firstAllowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        deviceId1,
                        /* isUserAuthorized= */ true);
        assertThat(firstAllowed).isFalse();

        // Second device read still works and retrieves its own event
        boolean secondAllowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        deviceId2,
                        /* isUserAuthorized= */ true);
        assertThat(secondAllowed).isFalse();
    }

    @Test
    public void testStaleItemEviction_evictsStaleAndNullPreservesFresh() throws Exception {
        java.lang.reflect.Field field =
                DataLeakPreventionService.class.getDeclaredField(
                        "mPreEvaluatedClipboardWriteEvents");
        field.setAccessible(true);
        Map<Integer, ClipboardWriteEvent> map =
                (Map<Integer, ClipboardWriteEvent>) field.get(mService);

        Instant staleTime = INSTANT_NOW.minus(2, ChronoUnit.HOURS);
        Instant freshTime = INSTANT_NOW.minus(30, ChronoUnit.MINUTES);

        ClipboardWriteEvent staleEvent =
                new ClipboardWriteEvent(
                        USER_ID_1,
                        staleTime,
                        SOURCE_PACKAGE,
                        Collections.emptyList(),
                        createClipData(201));

        ClipboardWriteEvent freshEvent =
                new ClipboardWriteEvent(
                        USER_ID_1,
                        freshTime,
                        SOURCE_PACKAGE,
                        Collections.emptyList(),
                        createClipData(201));

        synchronized (map) {
            map.put(DEVICE_ID_1, staleEvent);
            map.put(DEVICE_ID_1 + 1, freshEvent);
            map.put(DEVICE_ID_1 + 2, null); // Add a null entry
        }

        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                USER_ID_1,
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.other"),
                        null,
                        null,
                        new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, false)));

        // Adding a new entry triggers evictStaleClipboardWriteEvents()
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, "pkg.other", DEVICE_ID_1 + 3, createClipData(201));

        assertThat(mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1))
                .isNull(); // stale is evicted
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1 + 2))
                .isNull(); // null is evicted

        ClipboardWriteEvent retrievedFresh =
                mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1 + 1);
        assertThat(retrievedFresh).isNotNull(); // fresh is preserved
        assertThat(retrievedFresh.mEventTime).isEqualTo(freshTime);
    }

    @Test
    public void testStaleItemEviction_expiredEventAllowsClipboardRead_uponSubsequentAddition()
            throws Exception {
        java.lang.reflect.Field field =
                DataLeakPreventionService.class.getDeclaredField(
                        "mPreEvaluatedClipboardWriteEvents");
        field.setAccessible(true);
        Map<Integer, ClipboardWriteEvent> map =
                (Map<Integer, ClipboardWriteEvent>) field.get(mService);

        setupDataTransferPolicy(/* shouldBlock= */ true);

        Instant staleTime = INSTANT_NOW.minus(75, ChronoUnit.MINUTES);
        ClipboardWriteEvent staleEvent =
                new ClipboardWriteEvent(
                        USER_ID_1,
                        staleTime,
                        SOURCE_PACKAGE,
                        mService.evaluateDataLeakPreventionWithSourceAndActionType(
                                USER_ID_1,
                                SOURCE_PACKAGE,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        createClipData(201));

        synchronized (map) {
            map.put(DEVICE_ID_1, staleEvent);
        }

        // Add a new entry to trigger eviction of DEVICE_ID_1's stale event
        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1 + 1, createClipData(201));

        boolean allowed =
                mInternalService.checkClipboardReadAction(
                        SOURCE_PACKAGE,
                        USER_ID_1,
                        TARGET_PACKAGE,
                        DEVICE_ID_1,
                        /* isUserAuthorized= */ true);

        assertThat(allowed).isTrue();
        assertThat(mService.getPreEvaluatedClipboardWriteEvent(DEVICE_ID_1)).isNull();
    }

    @Test
    public void testLifecycleOnBootPhase_activityManagerReady_registersInterceptor() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);
        try {
            DataLeakPreventionService.Lifecycle lifecycle =
                    new DataLeakPreventionService.Lifecycle(mContext);
            lifecycle.onBootPhase(SystemService.PHASE_ACTIVITY_MANAGER_READY);

            verify(mActivityTaskManagerInternal)
                    .registerActivityStartInterceptor(
                            eq(ActivityInterceptorCallback.DATA_LEAK_PREVENTION_ORDERED_ID),
                            any(DataLeakPreventionActivityInterceptorCallback.class));
        } finally {
            LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        }
    }

    @Test
    public void testLifecycleOnBootPhase_otherPhase_doesNotRegisterInterceptor() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);
        try {
            DataLeakPreventionService.Lifecycle lifecycle =
                    new DataLeakPreventionService.Lifecycle(mContext);
            lifecycle.onBootPhase(SystemService.PHASE_THIRD_PARTY_APPS_CAN_START);
            lifecycle.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);

            verify(mActivityTaskManagerInternal, never())
                    .registerActivityStartInterceptor(anyInt(), any());
        } finally {
            LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        }
    }

    @Test
    public void testCheckIntentSharingAction_skeleton_returnsAllow() {
        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "pkg.source", USER_ID_1, "pkg.target", new Intent());
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testOnDataLeakPreventionRulesPolicyChanged_userNotRunning_throwsException() {
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher("pkg.source"),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));

        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        try {
            when(mUserManagerInternal.isUserRunning(USER_ID_1)).thenReturn(false);

            assertThrows(
                    UnsupportedOperationException.class,
                    () ->
                            mInternalService.onDataLeakPreventionRulesPolicyChanged(
                                    USER_ID_1, policy));
        } finally {
            LocalServices.removeServiceForTest(UserManagerInternal.class);
        }
    }

    @Test
    public void testPolicyChanged_userManagerInternalNull_doesNotThrow() {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        try {
            DataLeakPreventionRules policy =
                    createPolicyWithOneRule(
                            "rule1",
                            createSourceMatcher("pkg.source"),
                            null,
                            null,
                            new EnforcementAction(
                                    EnforcementAction.VERDICT_BLOCKED,
                                    /* reportingEnabled= */ true));

            // When UserManagerInternal is null (not registered), should not throw.
            mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

            // Verify rules policy indeed got set / cached policy is updated by checking matching
            FastRule match =
                    mService.evaluateDataLeakPrevention(
                            USER_ID_1,
                            "pkg.source",
                            USER_ID_UNTRUSTED,
                            "pkg.dest",
                            TransferAction.ACTION_TYPE_DATA_TRANSFER);

            assertThat(match).isNotNull();
            assertThat(match.getOriginalRule().getRuleId()).isEqualTo("rule1");
        } finally {
            LocalServices.removeServiceForTest(UserManagerInternal.class);
        }
    }

    @Test
    public void testDataLeakPreventionEvaluationLatencyReportedLogged() throws Exception {
        setupDataTransferPolicy(true);

        List<StatsEvent> capturedEvents = new ArrayList<>();
        ExtendedMockito.doAnswer(
                        invocation -> {
                            capturedEvents.add(invocation.getArgument(0));
                            return null;
                        })
                .when(() -> StatsLog.write(any(StatsEvent.class)));

        mInternalService.isCheckOnClipboardReadRequired(
                USER_ID_1, SOURCE_PACKAGE, DEVICE_ID_1, createClipData(201));

        assertThat(capturedEvents).isNotEmpty();
        StatsEvent capturedEvent = capturedEvents.get(0);
        ExtensionRegistryLite registry = ExtensionRegistryLite.newInstance();
        registry.add(DataleakpreventionExtensionAtoms.dataLeakPreventionEvaluationLatencyReported);
        Atom atom = StatsEventTestUtils.convertToAtom(capturedEvent, registry);

        assertThat(atom).isNotNull();
        assertThat(
                        atom.hasExtension(
                                DataleakpreventionExtensionAtoms
                                        .dataLeakPreventionEvaluationLatencyReported))
                .isTrue();

        var latReported =
                atom.getExtension(
                        DataleakpreventionExtensionAtoms
                                .dataLeakPreventionEvaluationLatencyReported);
        assertThat((latReported.getActionType())).isEqualTo(ActionType.ACTION_TYPE_DATA_TRANSFER);
        assertThat((latReported.getCacheStatus())).isEqualTo(CacheStatus.CACHE_STATUS_MISS_CACHE);
    }

    @Test
    public void testDataLeakPreventionStatePullCallback() throws Exception {
        StatsManager statsManager = mock(StatsManager.class);
        when(mContext.getSystemService(StatsManager.class)).thenReturn(statsManager);

        mService.initLogging();

        ArgumentCaptor<StatsManager.StatsPullAtomCallback> callbackCaptor =
                ArgumentCaptor.forClass(StatsManager.StatsPullAtomCallback.class);
        verify(statsManager)
                .setPullAtomCallback(
                        eq(FrameworkStatsLog.DATA_LEAK_PREVENTION_STATE),
                        isNull(),
                        any(),
                        callbackCaptor.capture());

        StatsManager.StatsPullAtomCallback callback = callbackCaptor.getValue();
        assertThat(callback).isNotNull();

        setupDataTransferPolicy(true);

        List<StatsEvent> events = new ArrayList<>();
        int result = callback.onPullAtom(FrameworkStatsLog.DATA_LEAK_PREVENTION_STATE, events);

        assertThat(result).isEqualTo(StatsManager.PULL_SUCCESS);
        assertThat(events).hasSize(1);

        ExtensionRegistryLite registry = ExtensionRegistryLite.newInstance();
        registry.add(DataleakpreventionExtensionAtoms.dataLeakPreventionState);
        Atom atom = StatsEventTestUtils.convertToAtom(events.get(0), registry);

        assertThat(atom).isNotNull();
        assertThat(atom.hasExtension(DataleakpreventionExtensionAtoms.dataLeakPreventionState))
                .isTrue();
        var pulledState =
                atom.getExtension(DataleakpreventionExtensionAtoms.dataLeakPreventionState);
        assertThat(pulledState.getManagedAndroidUserId()).isEqualTo(USER_ID_1);
        assertThat(pulledState.getRuleCount()).isEqualTo(1);
        assertThat(pulledState.getPolicySizeBytes()).isGreaterThan(0);
    }

    @Test
    public void testCheckPrintingAction_defaultAllow() {
        PrintJobInfo info = new PrintJobInfo();
        DataLeakPreventionVerdict verdict = mInternalService.checkPrintingAction(USER_ID_1, info);
        assertThat(verdict).isNotNull();
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckPrintingAction_service_defaultAllow() {
        PrintJobInfo info = new PrintJobInfo();
        DataLeakPreventionVerdictTransport transport =
                mService.checkPrintingAction(USER_ID_1, info);
        assertThat(transport).isNotNull();
        assertThat(transport.getVerdict()).isNotNull();
        assertThat(transport.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckPrintingAction_withoutPermission_throwsSecurityException() {
        mPermissionEnforcer.revoke(Manifest.permission.CHECK_DATA_LEAK_PREVENTION);

        assertThrows(
                SecurityException.class,
                () -> mService.checkPrintingAction(USER_ID_1, new PrintJobInfo()));
    }

    @Test
    public void testCheckContentUriAccess_withoutPermission_throwsSecurityException() {
        mPermissionEnforcer.revoke(Manifest.permission.CHECK_DATA_LEAK_PREVENTION);

        assertThrows(
                SecurityException.class,
                () ->
                        mService.checkContentUriAccess(
                                createReadParams(),
                                DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED));
    }

    @Test
    public void testCheckContentUriAccess_nullUri_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        CheckContentUriAccessParams.builder(
                                null, TARGET_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    @Test
    public void testCheckContentUriAccess_invalidUid_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mService.checkContentUriAccess(
                                createReadParams(-1),
                                DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED));
    }

    @Test
    public void testCheckContentUriAccess_nullParams_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        mService.checkContentUriAccess(
                                null, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED));
    }

    @Test
    public void testCheckContentUriAccess_invalidUiHandlingMode_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () -> mService.checkContentUriAccess(createReadParams(), -1));
    }

    @Test
    public void testCheckContentUriAccess_unresolvedAccessorUid_returnsAllow() {
        when(mPackageManager.getPackagesForUid(TARGET_UID)).thenReturn(null);

        Uri uri = Uri.parse("content://authority/path");
        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_sameUserAndPackage_returnsAllow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_differentUserSamePackage_evaluatesPolicy() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(anyString(), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(TARGET_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_UNTRUSTED, policy);

        Uri uri = Uri.parse("content://" + USER_ID_UNTRUSTED + "@authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_readOnlyPermission_evaluatesReadFlow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_read",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_writeOnlyPermission_evaluatesWriteFlow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_write",
                        createSourceMatcher(TARGET_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                SOURCE_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_bothBlocked_prefersReportingRule() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRule readRule =
                new DataLeakPreventionRule.Builder(
                                "rule_read_no_report",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build();
        DataLeakPreventionRule writeRule =
                new DataLeakPreventionRule.Builder(
                                "rule_write_report",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ true))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();

        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(readRule, writeRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_readBlockedWriteAllowed_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRule readRule =
                new DataLeakPreventionRule.Builder(
                                "rule_read_block",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build();
        DataLeakPreventionRule writeRule =
                new DataLeakPreventionRule.Builder(
                                "rule_write_allow",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();

        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(readRule, writeRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_matchesAllowedPolicy_returnsAllow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_allow",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_noPolicyMatch_returnsAllow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_matchesPolicy_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                },
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_systemUid_readMode_wildcardRule_returnsAllow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(Process.SYSTEM_UID))
                .thenReturn(new String[] {"com.android.system"});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF}),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(Process.SYSTEM_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri, Process.SYSTEM_UID),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_systemUid_explicitDestinationRule_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(Process.SYSTEM_UID))
                .thenReturn(new String[] {"com.android.system"});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                "com.android.system"),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(Process.SYSTEM_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri, Process.SYSTEM_UID),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_systemUid_writeMode_wildcardRule_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(anyString(), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(Process.SYSTEM_UID))
                .thenReturn(new String[] {"com.android.system"});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher("com.android.system"),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF}),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(Process.SYSTEM_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createWriteParams(uri, Process.SYSTEM_UID),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_multiplePackages_secondPackageMatches_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(TARGET_UID))
                .thenReturn(new String[] {"com.example.other", TARGET_PACKAGE});

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_multiplePackages_firstAllowedSecondBlocked_blocks() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(TARGET_UID))
                .thenReturn(new String[] {"com.example.allow", "com.example.block"});

        DataLeakPreventionRule allowRule =
                new DataLeakPreventionRule.Builder(
                                "rule_allow",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        "com.example.allow"))
                        .build();
        DataLeakPreventionRule blockRule =
                new DataLeakPreventionRule.Builder(
                                "rule_block",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        "com.example.block"))
                        .build();
        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(allowRule, blockRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_multiPkgs_write_firstAllowedSecondBlocked_blocks() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);
        when(mPackageManager.getPackagesForUid(TARGET_UID))
                .thenReturn(new String[] {"com.example.allow", "com.example.block"});

        DataLeakPreventionRule allowRule =
                new DataLeakPreventionRule.Builder(
                                "rule_allow",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher("com.example.allow"))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();
        DataLeakPreventionRule blockRule =
                new DataLeakPreventionRule.Builder(
                                "rule_block",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher("com.example.block"))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();
        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(allowRule, blockRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_readAllowedWriteBlocked_returnsBlock() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRule readRule =
                new DataLeakPreventionRule.Builder(
                                "rule_read_allow",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build();
        DataLeakPreventionRule writeRule =
                new DataLeakPreventionRule.Builder(
                                "rule_write_block",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();

        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(readRule, writeRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_bothAllowed_prefersReportingRule() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRule readRule =
                new DataLeakPreventionRule.Builder(
                                "rule_read_no_report",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build();
        DataLeakPreventionRule writeRule =
                new DataLeakPreventionRule.Builder(
                                "rule_write_report",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ true))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build();

        DataLeakPreventionRules policy = new DataLeakPreventionRules(List.of(readRule, writeRule));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadWriteParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_systemApp_wildcardDestinationRule_returnsAllow()
            throws Exception {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        when(mPackageManager.getApplicationInfo(eq(TARGET_PACKAGE), anyInt())).thenReturn(appInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        null,
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_systemApp_explicitDestinationRule_returnsBlock()
            throws Exception {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        when(mPackageManager.getApplicationInfo(eq(TARGET_PACKAGE), anyInt())).thenReturn(appInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_isolatedUid_resolvesToOwnerUid() {
        int isolatedUid = Process.FIRST_ISOLATED_UID + 1;
        when(mPackageManagerInternal.getIsolatedUidOwner(isolatedUid)).thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri, isolatedUid),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_sdkSandboxUid_resolvesToAppUid() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        int sdkSandboxUid = Process.toSdkSandboxUid(TARGET_UID);
        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri, sdkSandboxUid),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriAccess_emptyAccessorPackageNames_returnsAllow() {
        when(mPackageManager.getPackagesForUid(TARGET_UID)).thenReturn(new String[0]);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriAccess_ruleWithVerdictRedacted_returnsAllow() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_redact",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdictTransport result =
                mService.checkContentUriAccess(
                        createReadParams(uri),
                        DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(result.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_nullArguments_returnsAllow() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        assertThat(
                        mInternalService.checkIntentSharingAction(
                                USER_ID_1, null, USER_ID_1, TARGET_PACKAGE, new Intent()))
                .isInstanceOf(DataLeakPreventionVerdictAllow.class);

        assertThat(
                        mInternalService.checkIntentSharingAction(
                                USER_ID_1, SOURCE_PACKAGE, USER_ID_1, null, new Intent()))
                .isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_sameUserAndPackage_returnsAllow() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://com.example/test"));

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, SOURCE_PACKAGE, intent);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_smallTextNoUri_returnsAllow() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        Intent intent = new Intent();
        intent.setClipData(createClipData(100)); // 100 bytes < 200 threshold

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_largeTextWithBlockPolicy_returnsBlock() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        Intent intent = new Intent();
        // createClipData("label" (5 bytes) + 200 bytes) = 205 bytes > 200 threshold
        intent.setClipData(createClipData(200));

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_withContentUriAndBlockPolicy_returnsBlock() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://com.example/test"));

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_withNonContentUri_returnsAllow() {
        setupDataTransferPolicy(/* shouldBlock= */ true);

        Intent intent = new Intent();
        intent.setData(Uri.parse("https://www.example.com")); // Not scheme "content"

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);
        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_contentUriAccessBlocked_returnsBlock() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.other.source", USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_crossProfile_contentUriAccessBlocked_returnsBlock() {
        int targetUserId = 0;
        int targetUid = 10001;
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, targetUserId))
                .thenReturn(targetUid);
        when(mPackageManager.getPackagesForUid(targetUid))
                .thenReturn(new String[] {TARGET_PACKAGE});

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.other.source", targetUserId, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_contentUriAccessAllowed_returnsAllow() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_allow",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_multipleContentUris_oneBlocked_returnsBlock() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo1 = new ProviderInfo();
        providerInfo1.packageName = "com.allowed.source";
        when(mPackageManager.resolveContentProvider(eq("authority_allowed"), anyInt()))
                .thenReturn(providerInfo1);

        ProviderInfo providerInfo2 = new ProviderInfo();
        providerInfo2.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority_blocked"), anyInt()))
                .thenReturn(providerInfo2);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority_allowed/path"));
        intent.setClipData(
                ClipData.newRawUri("blocked_uri", Uri.parse("content://authority_blocked/path")));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.allowed.source", USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_multipleContentUris_allAllowed_returnsAllow() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo1 = new ProviderInfo();
        providerInfo1.packageName = "com.allowed.source1";
        when(mPackageManager.resolveContentProvider(eq("authority1"), anyInt()))
                .thenReturn(providerInfo1);

        ProviderInfo providerInfo2 = new ProviderInfo();
        providerInfo2.packageName = "com.allowed.source2";
        when(mPackageManager.resolveContentProvider(eq("authority2"), anyInt()))
                .thenReturn(providerInfo2);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_allow",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority1/path"));
        intent.setClipData(ClipData.newRawUri("uri2", Uri.parse("content://authority2/path")));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void
            testCheckIntentSharingAction_readAndWritePermissionGrant_writeBlocked_returnsBlock() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        List<DataLeakPreventionRule> rules = new ArrayList<>();
        rules.add(
                new DataLeakPreventionRule.Builder(
                                "rule_allow_read",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build());
        rules.add(
                new DataLeakPreventionRule.Builder(
                                "rule_block_write",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build());
        DataLeakPreventionRules policy = new DataLeakPreventionRules(rules);
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckIntentSharingAction_readAndWritePermissionGrant_readBlocked_returnsBlock() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        List<DataLeakPreventionRule> rules = new ArrayList<>();
        rules.add(
                new DataLeakPreventionRule.Builder(
                                "rule_block_read",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        TARGET_PACKAGE))
                        .build());
        rules.add(
                new DataLeakPreventionRule.Builder(
                                "rule_allow_write",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setSourceMatcher(createSourceMatcher(TARGET_PACKAGE))
                        .setDestinationMatcher(
                                createDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        SOURCE_PACKAGE))
                        .build());
        DataLeakPreventionRules policy = new DataLeakPreventionRules(rules);
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.other.source", USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckIntentSharingAction_sameAppWithThirdPartyUriAndBlockPolicy_returnsAllow() {
        when(mPackageManagerInternal.getPackageUid(SOURCE_PACKAGE, 0, USER_ID_1))
                .thenReturn(SOURCE_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.third.party";
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_third_party",
                        createSourceMatcher("com.third.party"),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                SOURCE_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, SOURCE_PACKAGE, USER_ID_1, SOURCE_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_noUriPermissionFlags_returnsAllow() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1))
                .thenReturn(TARGET_UID);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        // Neither Intent.FLAG_GRANT_READ_URI_PERMISSION nor
        // Intent.FLAG_GRANT_WRITE_URI_PERMISSION is set.

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.other.source", USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckIntentSharingAction_targetPackageNotFound_returnsAllow() {
        when(mPackageManagerInternal.getPackageUid(TARGET_PACKAGE, 0, USER_ID_1)).thenReturn(-1);

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt()))
                .thenReturn(providerInfo);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Intent intent = new Intent();
        intent.setData(Uri.parse("content://authority/path"));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        DataLeakPreventionVerdict verdict =
                mInternalService.checkIntentSharingAction(
                        USER_ID_1, "com.other.source", USER_ID_1, TARGET_PACKAGE, intent);

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriPermissionGrant_nullUri_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        mInternalService.checkContentUriPermissionGrant(
                                null, TARGET_UID, createReadOptions()));
    }

    @Test
    public void testCheckContentUriPermissionGrant_invalidUid_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mInternalService.checkContentUriPermissionGrant(
                                Uri.parse("content://authority/path"), -1, createReadOptions()));
    }

    @Test
    public void testCheckContentUriPermissionGrant_readOnlyPermission_allowedWhenNoPolicy() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionGrant(
                        uri, TARGET_UID, createReadOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriPermissionGrant_readOnlyPermission_evaluatesReadFlow_blocked() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_read",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionGrant(
                        uri, TARGET_UID, createReadOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriPermissionGrant_writeOnlyPermission_evaluatesWriteFlow_blocked() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_write",
                        createSourceMatcher(TARGET_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                SOURCE_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionGrant(
                        uri, TARGET_UID, createWriteOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriPermissionCheck_nullUri_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        mInternalService.checkContentUriPermissionCheck(
                                null, TARGET_UID, createReadOptions()));
    }

    @Test
    public void testCheckContentUriPermissionCheck_invalidUid_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mInternalService.checkContentUriPermissionCheck(
                                Uri.parse("content://authority/path"), -1, createReadOptions()));
    }

    @Test
    public void testCheckContentUriPermissionCheck_readOnlyPermission_allowedWhenNoPolicy() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionCheck(
                        uri, TARGET_UID, createReadOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriPermissionCheck_readOnlyPermission_evaluatesReadFlow_blocked() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_read",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionCheck(
                        uri, TARGET_UID, createReadOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriPermissionCheck_writeOnlyPermission_evaluatesWriteFlow_blocked() {
        ProviderInfo pi = new ProviderInfo();
        pi.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq("authority"), anyInt())).thenReturn(pi);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule_block_write",
                        createSourceMatcher(TARGET_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                SOURCE_PACKAGE),
                        null,
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));
        mInternalService.onDataLeakPreventionRulesPolicyChanged(
                UserHandle.getUserId(TARGET_UID), policy);

        Uri uri = Uri.parse("content://authority/path");

        DataLeakPreventionVerdict verdict =
                mInternalService.checkContentUriPermissionCheck(
                        uri, TARGET_UID, createWriteOptions());

        assertThat(verdict).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriPermissionGrant_nonContentUri_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mInternalService.checkContentUriPermissionGrant(
                                Uri.parse("https://example.com/path"),
                                TARGET_UID,
                                createReadOptions()));
    }

    @Test
    public void testCheckContentUriPermissionCheck_nonContentUri_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mInternalService.checkContentUriPermissionCheck(
                                Uri.parse("https://example.com/path"),
                                TARGET_UID,
                                createReadOptions()));
    }

    @Test
    public void testCheckContentUriOperation_withoutPermission_throwsSecurityException() {
        mPermissionEnforcer.revoke(Manifest.permission.CHECK_DATA_LEAK_PREVENTION);

        Uri sourceUri = Uri.parse("content://" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();
        assertThrows(
                SecurityException.class,
                () ->
                        mService.checkContentUriOperation(
                                params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED));
    }

    @Test
    public void testCheckContentUriOperation_nullSource_throwsNullPointerException() {
        Uri destUri = Uri.parse("content://" + TARGET_PACKAGE + "/dest.txt");
        assertThrows(
                NullPointerException.class,
                () ->
                        CheckContentUriOperationParams.builder(null, destUri)
                                .setFileOperationType(
                                        CheckContentUriOperationParams
                                                .FILE_OPERATION_TYPE_COPY_AND_PASTE)
                                .build());
    }

    @Test
    public void testCheckContentUriOperation_nullDestination_throwsNullPointerException() {
        Uri sourceUri = Uri.parse("content://" + SOURCE_PACKAGE + "/test.txt");
        assertThrows(
                NullPointerException.class,
                () ->
                        CheckContentUriOperationParams.builder(sourceUri, null)
                                .setFileOperationType(
                                        CheckContentUriOperationParams
                                                .FILE_OPERATION_TYPE_COPY_AND_PASTE)
                                .build());
    }

    @Test
    public void testCheckContentUriOperation_nullParams_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        mService.checkContentUriOperation(
                                null, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED));
    }

    @Test
    public void
            testCheckContentUriOperation_invalidUiHandlingMode_throwsIllegalArgumentException() {
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(
                                Uri.parse("content://authority/src"),
                                Uri.parse("content://authority/dest"))
                        .build();
        assertThrows(
                IllegalArgumentException.class,
                () -> mService.checkContentUriOperation(params, -1));
    }

    @Test
    public void testCheckContentUriOperation_noPolicy_returnsAllow() {
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, null);

        Uri sourceUri = Uri.parse("content://" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_allow_nullProvider() {
        Uri sourceUri = Uri.parse("content://" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_allow_crossApp() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_sameAppSameUser_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                SOURCE_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_block_crossApp() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriOperation_screenCaptureRedactRule_returnsAllowForDataTransfer() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_SCREEN_CAPTURE),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_REDACTED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_sharedStorage_ruleBlocks_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createSharedStorageDestinationMatcher(
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/document/primary:test.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriOperation_sharedStorage_ruleAllows_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createSharedStorageDestinationMatcher(
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/document/primary:test.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_portableStorage_ruleBlocks_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createPortableStorageDestinationMatcher(),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriOperation_portableStorage_ruleAllows_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createPortableStorageDestinationMatcher(),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_nonContentUri_returnsAllow() {
        Uri sourceUri = Uri.parse("file:///sdcard/source.txt");
        Uri destUri = Uri.parse("file:///sdcard/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstAppAllow_secondSharedStorageBlock_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo mediaDocProvider = new ProviderInfo();
        mediaDocProvider.packageName = "com.android.providers.media";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.media.documents"), anyInt()))
                .thenReturn(mediaDocProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.providers.media"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createSharedStorageDestinationMatcher(
                                                        DestinationMatcher
                                                                .USER_AFFILIATED_STATE_SELF))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.providers.media.documents/document/image:123");
        Uri mediaUri = Uri.parse("content://media/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.providers.media");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstSharedStorageBlock_secondAppAllow_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo mediaDocProvider = new ProviderInfo();
        mediaDocProvider.packageName = "com.android.providers.media";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.media.documents"), anyInt()))
                .thenReturn(mediaDocProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createSharedStorageDestinationMatcher(
                                                        DestinationMatcher
                                                                .USER_AFFILIATED_STATE_SELF))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.providers.media"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.providers.media.documents/document/image:123");
        Uri mediaUri = Uri.parse("content://media/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.providers.media");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstAppBlock_secondSharedStorageAllow_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo mediaDocProvider = new ProviderInfo();
        mediaDocProvider.packageName = "com.android.providers.media";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.media.documents"), anyInt()))
                .thenReturn(mediaDocProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.providers.media"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createSharedStorageDestinationMatcher(
                                                        DestinationMatcher
                                                                .USER_AFFILIATED_STATE_SELF))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.providers.media.documents/document/image:123");
        Uri mediaUri = Uri.parse("content://media/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.providers.media");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstSharedStorageAllow_secondAppBlock_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo mediaDocProvider = new ProviderInfo();
        mediaDocProvider.packageName = "com.android.providers.media";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.media.documents"), anyInt()))
                .thenReturn(mediaDocProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createSharedStorageDestinationMatcher(
                                                        DestinationMatcher
                                                                .USER_AFFILIATED_STATE_SELF))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.providers.media"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.providers.media.documents/document/image:123");
        Uri mediaUri = Uri.parse("content://media/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.providers.media");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstAppAllow_secondPortableStorageBlock_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo extStorageProvider = new ProviderInfo();
        extStorageProvider.packageName = "com.android.externalstorage";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.externalstorage.documents"), anyInt()))
                .thenReturn(extStorageProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.externalstorage"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createPortableStorageDestinationMatcher())
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        Uri mediaUri = Uri.parse("content://media/external/files/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.externalstorage");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstPortableStorageBlock_secondAppAllow_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo extStorageProvider = new ProviderInfo();
        extStorageProvider.packageName = "com.android.externalstorage";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.externalstorage.documents"), anyInt()))
                .thenReturn(extStorageProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createPortableStorageDestinationMatcher())
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.externalstorage"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        Uri mediaUri = Uri.parse("content://media/external/files/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.externalstorage");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstAppBlock_secondPortableStorageAllow_returnsBlock() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo extStorageProvider = new ProviderInfo();
        extStorageProvider.packageName = "com.android.externalstorage";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.externalstorage.documents"), anyInt()))
                .thenReturn(extStorageProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.externalstorage"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createPortableStorageDestinationMatcher())
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        Uri mediaUri = Uri.parse("content://media/external/files/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.externalstorage");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void
            testCheckContentUriOperation_priorityOrdering_firstPortableStorageAllow_secondAppBlock_returnsAllow() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo extStorageProvider = new ProviderInfo();
        extStorageProvider.packageName = "com.android.externalstorage";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.externalstorage.documents"), anyInt()))
                .thenReturn(extStorageProvider);

        DataLeakPreventionRules policy =
                new DataLeakPreventionRules(
                        List.of(
                                new DataLeakPreventionRule.Builder(
                                                "ruleStorageAllow",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_ALLOWED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createPortableStorageDestinationMatcher())
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build(),
                                new DataLeakPreventionRule.Builder(
                                                "ruleAppBlock",
                                                new EnforcementAction(
                                                        EnforcementAction.VERDICT_BLOCKED,
                                                        /* reportingEnabled= */ false))
                                        .setSourceMatcher(createSourceMatcher(SOURCE_PACKAGE))
                                        .setDestinationMatcher(
                                                createDestinationMatcher(
                                                        new int[] {
                                                            DestinationMatcher
                                                                    .USER_AFFILIATED_STATE_SELF
                                                        },
                                                        "com.android.externalstorage"))
                                        .setTransferActionMatcher(
                                                createTransferActionMatcher(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))
                                        .build()));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse(
                        "content://"
                                + USER_ID_1
                                + "@com.android.externalstorage.documents/tree/ABCD-1234:files");
        Uri mediaUri = Uri.parse("content://media/external/files/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(destUri)));
        Cursor cursor = mock(Cursor.class);
        when(cursor.moveToFirst()).thenReturn(true);
        when(cursor.getString(0)).thenReturn("com.android.externalstorage");
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(cursor);

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);
    }

    @Test
    public void testCheckContentUriOperation_crossUser_evaluatesAffiliation() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri =
                Uri.parse("content://" + USER_ID_UNTRUSTED + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriOperation_uiHandlingMode_systemOwned() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    @Test
    public void testCheckContentUriOperation_uiHandlingMode_callerOwned() {
        ProviderInfo sourceProvider = new ProviderInfo();
        sourceProvider.packageName = SOURCE_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(SOURCE_PACKAGE), anyInt()))
                .thenReturn(sourceProvider);

        ProviderInfo targetProvider = new ProviderInfo();
        targetProvider.packageName = TARGET_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TARGET_PACKAGE), anyInt()))
                .thenReturn(targetProvider);

        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        "rule1",
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {
                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                    DestinationMatcher.USER_AFFILIATED_STATE_SELF
                                },
                                TARGET_PACKAGE),
                        createTransferActionMatcher(TransferAction.ACTION_TYPE_DATA_TRANSFER),
                        new EnforcementAction(
                                EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false));

        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);

        Uri sourceUri = Uri.parse("content://" + USER_ID_1 + "@" + SOURCE_PACKAGE + "/test.txt");
        Uri destUri = Uri.parse("content://" + USER_ID_1 + "@" + TARGET_PACKAGE + "/dest.txt");
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(sourceUri, destUri)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE)
                        .build();

        DataLeakPreventionVerdictTransport verdict =
                mService.checkContentUriOperation(
                        params, DataLeakPreventionManager.UI_HANDLING_MODE_CALLER_OWNED);

        assertThat(verdict).isNotNull();
        assertThat(verdict.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);
    }

    private void setupDataTransferPolicy(boolean shouldBlock) {
        setupDataTransferPolicy(shouldBlock, false);
    }

    private void setupDataTransferPolicy(boolean shouldBlock, boolean shouldReport) {
        EnforcementAction enforcementAction =
                new EnforcementAction(
                        shouldBlock
                                ? EnforcementAction.VERDICT_BLOCKED
                                : EnforcementAction.VERDICT_ALLOWED,
                        /* reportingEnabled= */ shouldReport);
        DataLeakPreventionRules policy =
                createPolicyWithOneRule(
                        RULE_ID,
                        createSourceMatcher(SOURCE_PACKAGE),
                        createDestinationMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                TARGET_PACKAGE),
                        null,
                        enforcementAction);
        mInternalService.onDataLeakPreventionRulesPolicyChanged(USER_ID_1, policy);
    }

    private static ClipData createClipData(int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append("a");
        }
        return ClipData.newPlainText("label", sb.toString());
    }

    private static DataLeakPreventionRules createPolicyWithOneRule(
            String id,
            SourceMatcher sm,
            DestinationMatcher dm,
            TransferActionMatcher tam,
            EnforcementAction ea) {
        return new DataLeakPreventionRules(
                Collections.singletonList(
                        new DataLeakPreventionRule.Builder(id, ea)
                                .setSourceMatcher(sm)
                                .setDestinationMatcher(dm)
                                .setTransferActionMatcher(tam)
                                .build()));
    }

    private static SourceMatcher createSourceMatcher(String... pkgs) {
        return new AppSourceMatcher(new AppMatcher(Arrays.asList(pkgs)));
    }

    private static DestinationMatcher createDestinationMatcher(
            int[] userAffiliatedStates, String... pkgs) {
        return new AppDestinationMatcher(userAffiliatedStates, new AppMatcher(Arrays.asList(pkgs)));
    }

    private static DestinationMatcher createSharedStorageDestinationMatcher(
            int... userAffiliatedStates) {
        return new StorageDestinationMatcher(new SharedStorageMatcher(userAffiliatedStates));
    }

    private static DestinationMatcher createPortableStorageDestinationMatcher() {
        return new StorageDestinationMatcher(new PortableStorageMatcher());
    }

    private static TransferActionMatcher createTransferActionMatcher(int... actionTypes) {
        TransferAction[] actions = new TransferAction[actionTypes.length];
        for (int i = 0; i < actionTypes.length; i++) {
            actions[i] = new TransferAction(actionTypes[i]);
        }
        return new TransferActionMatcher(Arrays.asList(actions));
    }

    // TODO: b/539327882 - Remove create*Options() methods once UGMS API signature is updated.
    private static Bundle createReadOptions() {
        Bundle options = new Bundle();
        options.putInt(EXTRA_CONTENT_URI_MODE_FLAGS, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return options;
    }

    private static Bundle createWriteOptions() {
        Bundle options = new Bundle();
        options.putInt(EXTRA_CONTENT_URI_MODE_FLAGS, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        return options;
    }

    private static Bundle createReadWriteOptions() {
        Bundle options = new Bundle();
        options.putInt(
                EXTRA_CONTENT_URI_MODE_FLAGS,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        return options;
    }

    private static CheckContentUriAccessParams createReadParams() {
        return createReadParams(TEST_URI, TARGET_UID);
    }

    private static CheckContentUriAccessParams createReadParams(Uri uri) {
        return createReadParams(uri, TARGET_UID);
    }

    private static CheckContentUriAccessParams createReadParams(int uid) {
        return createReadParams(TEST_URI, uid);
    }

    private static CheckContentUriAccessParams createReadParams(Uri uri, int uid) {
        return CheckContentUriAccessParams.builder(uri, uid, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .build();
    }

    private static CheckContentUriAccessParams createWriteParams() {
        return createWriteParams(TEST_URI);
    }

    private static CheckContentUriAccessParams createWriteParams(Uri uri) {
        return createWriteParams(uri, TARGET_UID);
    }

    private static CheckContentUriAccessParams createWriteParams(Uri uri, int uid) {
        return CheckContentUriAccessParams.builder(uri, uid, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .build();
    }

    private static CheckContentUriAccessParams createReadWriteParams() {
        return createReadWriteParams(TEST_URI);
    }

    private static CheckContentUriAccessParams createReadWriteParams(Uri uri) {
        return createReadWriteParams(uri, TARGET_UID);
    }

    private static CheckContentUriAccessParams createReadWriteParams(Uri uri, int uid) {
        return CheckContentUriAccessParams.builder(
                        uri,
                        uid,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .build();
    }
}
