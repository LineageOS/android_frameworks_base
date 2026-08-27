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

import static android.Manifest.permission.CHECK_DATA_LEAK_PREVENTION;

import static com.android.internal.util.ConcurrentUtils.DIRECT_EXECUTOR;
import static com.android.server.dataleakprevention.DataLeakPreventionManagerInternal.EXTRA_CONTENT_URI_MODE_FLAGS;
import static com.android.server.dataleakprevention.DataLeakPreventionUtils.isContentUri;
import static com.android.server.dataleakprevention.IntentSharingUtils.calculateIntentTextSize;
import static com.android.server.dataleakprevention.IntentSharingUtils.collectContentUris;

import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.StatsManager;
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
import android.app.admin.dataleakprevention.IDataLeakPreventionManager;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.dataleakprevention.flags.Flags;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.UserHandle;
import android.print.PrintJobInfo;
import android.util.ArraySet;
import android.util.Log;
import android.util.LruCache;
import android.util.Slog;
import android.util.StatsEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.CollectionUtils;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.function.QuintPredicate;
import com.android.server.LocalServices;
import com.android.server.LockGuard;
import com.android.server.SystemService;
import com.android.server.dataleakprevention.DataLeakPreventionEventReporter.MatchedRuleInfoForScreenCaptureReporting;
import com.android.server.dataleakprevention.policymatcher.FastRule;
import com.android.server.dataleakprevention.policymatcher.PreEvaluationKey;
import com.android.server.pm.UserManagerInternal;
import com.android.server.wm.ActivityInterceptorCallback;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

/**
 * Central service for handling policy changes, evaluation, reporting for Data Leak Prevention
 * (DLP).
 */
public final class DataLeakPreventionService extends IDataLeakPreventionManager.Stub {

    private static final String TAG = "DataLeakPreventionService";
    private static final boolean DEBUG = Build.IS_USERDEBUG || Log.isLoggable(TAG, Log.DEBUG);

    /**
     * The minimum size in bytes for a plain text data transfer to be subject to Data Leak
     * Prevention policies.
     */
    private static final int DATA_TRANSFER_THRESHOLD_BYTES = 200;

    /**
     * The maximum time window in milliseconds for a clipboard read to be considered as a synthetic
     * read.
     */
    private static final long SYNTHETIC_READ_THRESHOLD_MS = 200;

    /**
     * The threshold in milliseconds after which pre-evaluated clipboard write events are evicted.
     */
    private static final long CLIPBOARD_WRITE_EVENT_CACHING_THRESHOLD_MS = 60 * 60 * 1000;

    private final Context mContext;
    private final PackageManager mPackageManager;
    private final PackageManagerInternal mPackageManagerInternal;
    private final InstantSource mInstantSource;

    @SystemServerLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
    private final Object mLock =
            Flags.enableDataLeakPrevention()
                    ? LockGuard.installNewLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
                    : new Object();

    @GuardedBy("getLockObject()")
    private final LruCache<PreEvaluationKey, List<FastRule>> mPreEvaluationCache =
            new LruCache<>(4);

    @GuardedBy("getLockObject()")
    private final Set<Integer> mScreenCaptureDisallowedUsers = new HashSet<>();

    private final DataLeakPreventionEventReporter mEventReporter;
    private final DataLeakPreventionUiHandler mUiHandler;

    @VisibleForTesting
    final DataLeakPreventionManagerInternal mLocalService =
            new DataLeakPreventionManagerInternalImpl();

    private static final int NON_DLP_MANAGED_USER = -1000;

    private final ActivityInterceptorCallback mActivityInterceptorCallback =
            new DataLeakPreventionActivityInterceptorCallback(mLocalService);

    /** The clipboard write events keyed by device ID that have been pre-evaluated. */
    @GuardedBy("getLockObject()")
    private final Map<Integer, ClipboardWriteEvent> mPreEvaluatedClipboardWriteEvents =
            new HashMap<>();

    // No user is managed by default. This represents the currently active managed user that has
    // DataLeakPrevention rules enabled. At the moment, there should only be one active user
    // (including profile) at the foreground.
    @GuardedBy("getLockObject()")
    private int mCurrentUserId = NON_DLP_MANAGED_USER;

    @GuardedBy("getLockObject()")
    private List<FastRule> mCachedPolicy = Collections.emptyList();

    @GuardedBy("getLockObject()")
    private int mPolicySizeBytes;

    public DataLeakPreventionService(@NonNull Context context) {
        this(
                context,
                BackgroundThread.getExecutor(),
                new DataLeakPreventionUiHandlerImpl(context),
                InstantSource.system());
    }

    @VisibleForTesting
    DataLeakPreventionService(
            @NonNull Context context,
            @NonNull Executor backgroundExecutor,
            @NonNull DataLeakPreventionUiHandler uiHandler,
            @NonNull InstantSource instantSource) {
        super(PermissionEnforcer.fromContext(context));
        mContext = context;
        mPackageManager = context.getPackageManager();
        mPackageManagerInternal = LocalServices.getService(PackageManagerInternal.class);
        mEventReporter = new DataLeakPreventionEventReporter(backgroundExecutor);
        mUiHandler = uiHandler;
        mInstantSource = instantSource;
    }

    @EnforcePermission(CHECK_DATA_LEAK_PREVENTION)
    @Override
    public boolean isDataLeakPreventionEnabledForUser(@UserIdInt int userId) {
        super.isDataLeakPreventionEnabledForUser_enforcePermission();
        synchronized (getLockObject()) {
            return userId == mCurrentUserId && !mCachedPolicy.isEmpty();
        }
    }

    @EnforcePermission(CHECK_DATA_LEAK_PREVENTION)
    @Override
    public DataLeakPreventionVerdictTransport checkContentUriOperation(
            CheckContentUriOperationParams params, int uiHandlingMode) {
        super.checkContentUriOperation_enforcePermission();
        Objects.requireNonNull(params);
        DataLeakPreventionManager.validateUiHandlingMode(uiHandlingMode);

        Uri source = params.getSource();
        Uri destination = params.getDestination();

        if (!isContentUri(source) || !isContentUri(destination)) {
            // Unsupported URI types, instead of throwing an exception to the client app, return an
            // allow verdict.
            return new DataLeakPreventionVerdictTransport(new DataLeakPreventionVerdictAllow());
        }

        DataLeakPreventionVerdict verdict =
                checkContentUriOperationInternal(params, uiHandlingMode);
        return new DataLeakPreventionVerdictTransport(verdict);
    }

    @EnforcePermission(CHECK_DATA_LEAK_PREVENTION)
    @Override
    public DataLeakPreventionVerdictTransport checkContentUriAccess(
            CheckContentUriAccessParams params, int uiHandlingMode) {
        super.checkContentUriAccess_enforcePermission();
        Objects.requireNonNull(params);
        int uid = params.getUid();
        if (uid < 0) {
            throw new IllegalArgumentException("uid must be non-negative");
        }
        DataLeakPreventionManager.validateUiHandlingMode(uiHandlingMode);
        CheckContentUriAccessParams.validateModeFlags(params.getModeFlags());
        // TODO: b/539344384 - run validateClientCapabilities and validateModeFlags

        Uri uri = params.getUri();
        if (!isContentUri(uri)) {
            // Instead of throwing an exception to the client app, return an allow verdict if the
            // URI is not a content URI.
            return new DataLeakPreventionVerdictTransport(new DataLeakPreventionVerdictAllow());
        }

        DataLeakPreventionVerdict verdict = checkContentUriAccessInternal(params, uiHandlingMode);
        return new DataLeakPreventionVerdictTransport(verdict);
    }

    @EnforcePermission(CHECK_DATA_LEAK_PREVENTION)
    @Override
    public DataLeakPreventionVerdictTransport checkPrintingAction(
            @UserIdInt int userId, @NonNull PrintJobInfo info) {
        super.checkPrintingAction_enforcePermission();
        DataLeakPreventionVerdict verdict = mLocalService.checkPrintingAction(userId, info);
        return new DataLeakPreventionVerdictTransport(verdict);
    }

    private final class DataLeakPreventionManagerInternalImpl
            extends DataLeakPreventionManagerInternal {
        @Override
        public void onDataLeakPreventionRulesPolicyChanged(
                @UserIdInt int userId, @Nullable DataLeakPreventionRules policy) {
            UserManagerInternal userManagerInternal =
                    LocalServices.getService(UserManagerInternal.class);
            if (userManagerInternal != null && !userManagerInternal.isUserRunning(userId)) {
                Slog.e(
                        TAG,
                        userId
                                + " is not the currently running user, cannot set Data Leak"
                                + " Prevention policies."
                                + policy);
                throw new UnsupportedOperationException(
                        "Policy cannot be set for a non-active user.");
            }

            if (policy == null) {
                synchronized (getLockObject()) {
                    // NOTE: Omit passing a user ID here because this function should only be called
                    // by current active managed user.
                    clearDataLeakPreventionPolicies();
                }
                return;
            }

            List<DataLeakPreventionRule> originalRules = policy.getRules();
            List<FastRule> newRules = new ArrayList<>(originalRules.size());

            for (int i = 0; i < originalRules.size(); i++) {
                DataLeakPreventionRule originalRule = originalRules.get(i);
                newRules.add(new FastRule(/* indexInPoliciesList= */ i, originalRule));
            }

            int policySizeBytes = calculatePolicySizeBytes(policy);

            synchronized (getLockObject()) {
                mCurrentUserId = userId;
                mCachedPolicy = Collections.unmodifiableList(newRules);
                mPolicySizeBytes = policySizeBytes;
                mPreEvaluationCache.evictAll();
                DataLeakPreventionManager.invalidateBinderCaches();
            }
        }

        @Override
        public boolean checkDragAndDropAction(
                int sourceUid, int targetUid, @Nullable ClipData clipData) {
            // 1. Skips DLP check if there is no clip data.
            if (clipData == null) {
                return true;
            }

            // 2. Skips DLP check if the source user is unmanaged.
            Instant eventTime = mInstantSource.instant();
            int sourceUserId = UserHandle.getUserId(sourceUid);
            synchronized (getLockObject()) {
                if (sourceUserId != mCurrentUserId) {
                    return true;
                }
            }

            // 3. Skips DLP check if the clip data is small plain text.
            if (isClipDataExemptedFromDataLeakPrevention(clipData)) {
                return true;
            }

            String[] sourcePackages = mPackageManager.getPackagesForUid(sourceUid);
            String[] targetPackages = mPackageManager.getPackagesForUid(targetUid);
            if (sourcePackages == null || targetPackages == null) {
                // This should not happen for drag and drop action. In case it does happen, we
                // allow the action to proceed.
                return true;
            }

            FastRule rule = null;
            String sourcePackage = null;
            String targetPackage = null;
            int targetUserId = UserHandle.getUserId(targetUid);
            for (String sPkg : sourcePackages) {
                for (String tPkg : targetPackages) {
                    rule =
                            evaluateDataLeakPrevention(
                                    sourceUserId,
                                    sPkg,
                                    targetUserId,
                                    tPkg,
                                    TransferAction.ACTION_TYPE_DATA_TRANSFER);
                    if (rule != null) {
                        // First match wins.
                        sourcePackage = sPkg;
                        targetPackage = tPkg;
                        break;
                    }
                }
                if (rule != null) {
                    break;
                }
            }
            if (rule == null) {
                return true;
            }

            handleClipboardEvent(
                    sourceUserId,
                    targetUserId,
                    eventTime,
                    rule.getOriginalRule(),
                    sourcePackage,
                    targetPackage,
                    clipData,
                    /* writeEvent= */ null);

            return rule.getOriginalRule().getEnforcementAction().getVerdict()
                    != EnforcementAction.VERDICT_BLOCKED;
        }

        @Override
        public boolean isScreenCaptureDataLeakPreventionEnabled(@NonNull List<Integer> userIds) {
            if (userIds == null || userIds.isEmpty()) {
                if (DEBUG) {
                    Slog.d(TAG, "isScreenCaptureEnabled: userIds is empty or null, return false");
                }
                return false;
            }
            if (isScreenCaptureDlpEnabledInternal(userIds)) {
                if (DEBUG) {
                    Slog.d(TAG, "isScreenCaptureEnabled: true");
                }
                return true;
            }

            // Fallback to AE policy.
            if (DEBUG) {
                Slog.d(TAG, "isScreenCaptureEnabled: fallback to AE policy");
            }
            synchronized (getLockObject()) {
                if (mScreenCaptureDisallowedUsers.contains(UserHandle.USER_ALL)) {
                    return true;
                }
                for (int userId : userIds) {
                    if (mScreenCaptureDisallowedUsers.contains(userId)) {
                        return true;
                    }
                }
            }
            if (DEBUG) {
                Slog.d(TAG, "isScreenCaptureEnabled: false");
            }
            return false;
        }

        @Override
        public boolean isScreenCaptureDisallowed(int sourceAppUid) {
            int userId = UserHandle.getUserId(sourceAppUid);
            if (!isScreenCaptureDlpEnabledInternal(userId)) {
                // Fallback to AE policy.
                synchronized (getLockObject()) {
                    return mScreenCaptureDisallowedUsers.contains(userId)
                            || mScreenCaptureDisallowedUsers.contains(UserHandle.USER_ALL);
                }
            }

            // TODO: b/535447983 - disallow screen capture regardless of target app when adb
            // debugging is enabled.
            return false;
        }

        @Override
        public DataLeakPreventionVerdict checkScreenCaptureAction(
                @NonNull List<Integer> sourceUids, int targetUid) {
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "checkScreenCaptureAction: sourcePackages="
                                + PackageUtils.getPackagesForUids(mPackageManager, sourceUids)
                                + ", targetPackages="
                                + PackageUtils.getPackagesForUids(
                                        mPackageManager, List.of(targetUid)));
            }
            if (sourceUids == null || sourceUids.isEmpty()) {
                return new DataLeakPreventionVerdictAllow();
            }

            List<Integer> sourceUserIds = new ArrayList<>();
            for (int sourceUid : sourceUids) {
                sourceUserIds.add(UserHandle.getUserId(sourceUid));
            }
            if (isScreenCaptureDlpEnabledInternal(sourceUserIds)) {
                DataLeakPreventionVerdict verdict =
                        checkScreenCaptureDlpActionInternal(
                                sourceUids,
                                targetUid,
                                /* isRecording= */ false,
                                /* sessionState= */ null);
                if (DEBUG) {
                    Slog.d(TAG, "checkScreenCaptureAction: verdict=" + verdict);
                }
                return verdict;
            }

            // Fallback to AE policy. Currently AE policy causes WMS to redact the
            // window, so return redact verdict.
            if (DEBUG) {
                Slog.d(TAG, "checkScreenCaptureAction: fallback to AE policy");
            }
            Set<Integer> devicePolicyDisallowedUsers = new HashSet<>();
            synchronized (getLockObject()) {
                devicePolicyDisallowedUsers.addAll(mScreenCaptureDisallowedUsers);
            }
            if (CollectionUtils.isEmpty(devicePolicyDisallowedUsers)) {
                return new DataLeakPreventionVerdictAllow();
            }

            if (devicePolicyDisallowedUsers.contains(UserHandle.USER_ALL)) {
                return new DataLeakPreventionVerdictRedact(sourceUids);
            } else {
                Set<Integer> redactedUids = new ArraySet<>();
                for (int uid : sourceUids) {
                    int userId = UserHandle.getUserId(uid);
                    if (devicePolicyDisallowedUsers.contains(userId)) {
                        redactedUids.add(uid);
                    }
                }
                if (!redactedUids.isEmpty()) {
                    return new DataLeakPreventionVerdictRedact(redactedUids);
                }
            }
            return new DataLeakPreventionVerdictAllow();
        }

        @Override
        public void setScreenCaptureDisallowedUser(@UserIdInt int userId, boolean disallowed) {
            synchronized (getLockObject()) {
                if (disallowed) {
                    mScreenCaptureDisallowedUsers.add(userId);
                } else {
                    mScreenCaptureDisallowedUsers.remove(userId);
                }
            }
        }

        @Override
        public DataLeakPreventionVerdict checkScreenRecordingAction(
                @NonNull List<Integer> sourceUids,
                int targetUid,
                @ScreenRecordingSessionState int sessionState) {
            if (DEBUG) {
                Slog.d(
                        TAG,
                        "checkScreenRecordingAction: sourcePackages="
                                + PackageUtils.getPackagesForUids(mPackageManager, sourceUids)
                                + ", targetPackages="
                                + PackageUtils.getPackagesForUids(
                                        mPackageManager, List.of(targetUid))
                                + ", sessionState="
                                + sessionState);
            }
            DataLeakPreventionVerdict verdict =
                    checkScreenCaptureDlpActionInternal(
                            sourceUids, targetUid, /* isRecording= */ true, sessionState);
            if (DEBUG) {
                Slog.d(TAG, "checkScreenRecordingAction: verdict=" + verdict);
            }
            return verdict;
        }

        // TODO: b/519368323 - Rename to match the public API name.
        @Override
        public boolean isDataTransferDataLeakPreventionEnabled(@UserIdInt int userId) {
            return isDataLeakPreventionEnabledForUser(userId);
        }

        @Override
        public boolean isCheckOnClipboardReadRequired(
                @UserIdInt int userId,
                @NonNull String sourcePackage,
                int deviceId,
                @NonNull ClipData clipData) {
            Instant eventTime = mInstantSource.instant();
            if (isClipDataExemptedFromDataLeakPrevention(clipData)) {
                return false;
            }

            List<FastRule> rules =
                    evaluateDataLeakPreventionWithSourceAndActionType(
                            userId, sourcePackage, TransferAction.ACTION_TYPE_DATA_TRANSFER);
            synchronized (getLockObject()) {
                if (userId == mCurrentUserId) {
                    mPreEvaluatedClipboardWriteEvents.put(
                            deviceId,
                            rules != null
                                    ? new ClipboardWriteEvent(
                                            userId, eventTime, sourcePackage, rules, clipData)
                                    : null);
                    Instant threshold =
                            eventTime.minusMillis(CLIPBOARD_WRITE_EVENT_CACHING_THRESHOLD_MS);
                    mPreEvaluatedClipboardWriteEvents
                            .values()
                            .removeIf(
                                    event -> event == null || event.mEventTime.isBefore(threshold));
                } else {
                    rules = null;
                }
            }
            return rules != null && !rules.isEmpty();
        }

        @Override
        public boolean precheckClipboardReadAction(
                @NonNull String sourcePackage,
                @UserIdInt int targetUserId,
                @NonNull String targetPackage,
                int deviceId,
                boolean isUserAuthorized) {
            if (isUserAuthorized) {
                // Always allow precheck to avoid silent blocking.
                return true;
            }
            return checkClipboardReadInternal(
                    sourcePackage,
                    targetUserId,
                    targetPackage,
                    deviceId,
                    /* isUserAuthorized= */ false);
        }

        @Override
        public boolean checkClipboardReadAction(
                @NonNull String sourcePackage,
                @UserIdInt int targetUserId,
                @NonNull String targetPackage,
                int deviceId,
                boolean isUserAuthorized) {
            return checkClipboardReadInternal(
                    sourcePackage, targetUserId, targetPackage, deviceId, isUserAuthorized);
        }

        @Override
        public DataLeakPreventionVerdict checkContentUriPermissionGrant(
                @NonNull Uri uri, int targetUid, Bundle extras) {
            validateUriAndUidForUgms(uri, targetUid);
            return checkContentUriAccessInternal(
                    // TODO: b/539327882 - Change UGMS API signature to match and skip the extras
                    // conversion.
                    CheckContentUriAccessParams.builder(
                                    uri, targetUid, extras.getInt(EXTRA_CONTENT_URI_MODE_FLAGS))
                            .build(),
                    DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);
        }

        @Override
        public DataLeakPreventionVerdict checkContentUriPermissionCheck(
                @NonNull Uri uri, int targetUid, Bundle extras) {
            validateUriAndUidForUgms(uri, targetUid);
            Objects.requireNonNull(extras);
            int modeFlags = extras.getInt(EXTRA_CONTENT_URI_MODE_FLAGS);
            if (modeFlags == 0) {
                throw new IllegalArgumentException("mode flags must be non-zero");
            }
            // TODO: b/539327882 - Change UGMS API signature to match and skip the extras
            // conversion.
            return checkContentUriAccessInternal(
                    // TODO: b/539327882 - Change UGMS API signature to match and skip
                    // the extras conversion.
                    CheckContentUriAccessParams.builder(uri, targetUid, modeFlags).build(),
                    DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);
        }

        @Override
        public DataLeakPreventionVerdict checkIntentSharingAction(
                @UserIdInt int sourceUserId,
                @Nullable String sourcePackage,
                @UserIdInt int targetUserId,
                @Nullable String targetPackage,
                @NonNull Intent intent) {
            // TODO: b/519363785 - Double confirm if null means activity launch from the system.
            if (sourcePackage == null || targetPackage == null) {
                return new DataLeakPreventionVerdictAllow();
            }

            // Skip deeper policy checks (e.g. content URIs) when sharing within the same app.
            if (sourceUserId == targetUserId && Objects.equals(sourcePackage, targetPackage)) {
                return new DataLeakPreventionVerdictAllow();
            }

            if (!isDataTransferDataLeakPreventionEnabled(sourceUserId)) {
                return new DataLeakPreventionVerdictAllow();
            }

            if (isIntentExemptedFromDataLeakPrevention(intent)) {
                return new DataLeakPreventionVerdictAllow();
            }

            // Evaluate DLP rules for data transfer.
            FastRule rule =
                    evaluateDataLeakPrevention(
                            sourceUserId,
                            sourcePackage,
                            targetUserId,
                            targetPackage,
                            TransferAction.ACTION_TYPE_DATA_TRANSFER);

            if (rule != null
                    && rule.getOriginalRule().getEnforcementAction().getVerdict()
                            == EnforcementAction.VERDICT_BLOCKED) {
                return new DataLeakPreventionVerdictBlock();
            }

            int modeFlags =
                    intent.getFlags()
                            & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (modeFlags == 0) {
                return new DataLeakPreventionVerdictAllow();
            }

            int targetUid = mPackageManagerInternal.getPackageUid(targetPackage, 0, targetUserId);
            if (targetUid < 0) {
                return new DataLeakPreventionVerdictAllow();
            }

            Set<Uri> uris = collectContentUris(intent);
            for (Uri uri : uris) {
                Uri userAwareUri = ContentProvider.maybeAddUserId(uri, sourceUserId);
                CheckContentUriAccessParams params =
                        CheckContentUriAccessParams.builder(userAwareUri, targetUid, modeFlags)
                                .build();
                DataLeakPreventionVerdict verdict =
                        checkContentUriAccessInternal(
                                params, DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);
                if (verdict instanceof DataLeakPreventionVerdictBlock) {
                    return verdict;
                }
            }

            // TODO: b/519363785 - Report DLP event when rule's reporting is enabled.

            return new DataLeakPreventionVerdictAllow();
        }

        private static void validateUriAndUidForUgms(Uri uri, int targetUid) {
            Objects.requireNonNull(uri);
            if (!isContentUri(uri)) {
                throw new IllegalArgumentException("uri must be a content uri: " + uri);
            }
            if (targetUid < 0) {
                throw new IllegalArgumentException("targetUid must be non-negative");
            }
        }

        @Override
        public DataLeakPreventionVerdict checkPrintingAction(
                @UserIdInt int userId, @NonNull PrintJobInfo info) {
            // TODO: b/519365922 - implement printing action evaluation
            return new DataLeakPreventionVerdictAllow();
        }
    }

    private DataLeakPreventionVerdict checkContentUriOperationInternal(
            @NonNull CheckContentUriOperationParams params, int uiHandlingMode) {
        Uri source = params.getSource();
        Uri destination = params.getDestination();
        int callerUserId = UserHandle.getUserId(Binder.getCallingUid());
        int sourceUserId = ContentProvider.getUserIdFromUri(source, callerUserId);
        if (!isDataLeakPreventionEnabledForUser(sourceUserId)) {
            // If DLP is not enabled for the source user, allow the access to proceed.
            return new DataLeakPreventionVerdictAllow();
        }
        Context sourceUserContext = mContext.createContextAsUser(UserHandle.of(sourceUserId), 0);

        int destinationUserId = ContentProvider.getUserIdFromUri(destination, callerUserId);
        Context destinationUserContext =
                mContext.createContextAsUser(UserHandle.of(destinationUserId), 0);

        String sourcePackage = ContentUriUtils.resolveOwnerPackageName(sourceUserContext, source);
        String destinationPackage =
                ContentUriUtils.resolveOwnerPackageName(destinationUserContext, destination);
        int destinationType =
                ContentUriUtils.resolveDestinationType(destinationUserContext, destination);

        FastRule rule =
                evaluateDataLeakPrevention(
                        sourceUserId,
                        sourcePackage,
                        destinationUserId,
                        destinationPackage,
                        TransferAction.ACTION_TYPE_DATA_TRANSFER);

        // If destination type is portable storage or shared storage, evaluate the DLP rule based on
        // the destination type further.
        if (destinationType == ContentUriUtils.DESTINATION_SHARED_STORAGE) {
            rule =
                    FastRule.resolveHigherPriority(
                            rule,
                            evaluateDataLeakPreventionForSharedStorage(
                                    sourceUserId,
                                    sourcePackage,
                                    destinationUserId,
                                    TransferAction.ACTION_TYPE_DATA_TRANSFER));
        } else if (destinationType == ContentUriUtils.DESTINATION_PORTABLE_STORAGE) {
            rule =
                    FastRule.resolveHigherPriority(
                            rule,
                            evaluateDataLeakPreventionForPortableStorage(
                                    sourceUserId,
                                    sourcePackage,
                                    TransferAction.ACTION_TYPE_DATA_TRANSFER));
        }

        if (rule == null) {
            return new DataLeakPreventionVerdictAllow();
        }

        EnforcementAction enforcementAction = rule.getOriginalRule().getEnforcementAction();
        if (enforcementAction.isReportingEnabled()) {
            // TODO: b/539344384 - schedule async reporting based on the context and rule.
        }

        return switch (enforcementAction.getVerdict()) {
            case EnforcementAction.VERDICT_ALLOWED -> new DataLeakPreventionVerdictAllow();
            case EnforcementAction.VERDICT_BLOCKED -> {
                if (uiHandlingMode == DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED) {
                    // TODO: b/539344384 - schedule to show the block UI on behalf of the client.
                }
                yield new DataLeakPreventionVerdictBlock();
            }
            case EnforcementAction.VERDICT_REDACTED -> {
                Slog.w(TAG, "Redact verdict is not supported for content URI operations.");
                yield new DataLeakPreventionVerdictAllow();
            }
            default ->
                    throw new UnsupportedOperationException(
                            "Unsupported verdict: " + enforcementAction.getVerdict());
        };
    }

    private DataLeakPreventionVerdict checkContentUriAccessInternal(
            CheckContentUriAccessParams params, int uiHandlingMode) {
        int uid = resolveOwnerUidForIsolatedOrSandboxUid(params.getUid());
        Uri uri = params.getUri();
        int modeFlags = params.getModeFlags();
        // The user id of the app that is accessing the URI.
        int requestingUserId = UserHandle.getUserId(uid);
        Context requestingUserContext =
                mContext.createContextAsUser(UserHandle.of(requestingUserId), 0);

        // The user id of the user the URI belongs to.
        int ownerUserId = ContentProvider.getUserIdFromUri(uri, UserHandle.USER_NULL);
        Context ownerUserContext;
        if (ownerUserId == UserHandle.USER_NULL) {
            // There is no user id encoded in the URI. Use the requesting user id as the
            // URI user id.
            ownerUserId = requestingUserId;
            ownerUserContext = requestingUserContext;
        } else {
            // User id is encoded in the URI.
            ownerUserContext = mContext.createContextAsUser(UserHandle.of(ownerUserId), 0);
        }

        PackageManager requestingUserPackageManager = requestingUserContext.getPackageManager();
        String[] requestingAppPackageNames = requestingUserPackageManager.getPackagesForUid(uid);

        if (ArrayUtils.isEmpty(requestingAppPackageNames)) {
            // There should be at least one package for the uid. If not, then this is probably a
            // native daemon or process, instead of risking crashing the system, allow the access to
            // proceed.
            Slog.w(TAG, "No packages found for uid: " + uid + ", allowing access.");
            return new DataLeakPreventionVerdictAllow();
        }

        String uriOwnerPackageName = ContentUriUtils.resolveOwnerPackageName(ownerUserContext, uri);

        if (ownerUserId == requestingUserId
                && ArrayUtils.contains(requestingAppPackageNames, uriOwnerPackageName)) {
            // The source package is the same as the destination package (not necessarily the same
            // application, but system cannot tell due to shared uid), return early to avoid
            // unnecessary policy evaluation.
            return new DataLeakPreventionVerdictAllow();
        }

        boolean isRequestingAppSystemComponent =
                PackageUtils.isSystemUidOrSystemApp(
                        requestingUserPackageManager, uid, requestingAppPackageNames);

        FastRule rule = null;
        // TODO: b/539344384 - Add support for storage matchers, i.e., if requesting app is writing
        // or reading a file in specific storage, relevant policies should be evaluated. e.g., app X
        // is trying to read a file in shared storage.
        // The app is opening the URI for read, data direction: uri (file) -> uid (app)
        boolean isReadMode = (modeFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
        boolean isWriteMode = (modeFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0;
        for (String requestingAppPackageName : requestingAppPackageNames) {
            if (isReadMode) {
                // If the requesting app (as data flow destination, read mode) is a system
                // component, only policies with explicit destination match are evaluated.
                FastRule evaluatedRule =
                        isRequestingAppSystemComponent
                                ? evaluateDataLeakPreventionWithExplicitDestination(
                                        ownerUserId,
                                        uriOwnerPackageName,
                                        requestingUserId,
                                        requestingAppPackageName,
                                        TransferAction.ACTION_TYPE_DATA_TRANSFER)
                                : evaluateDataLeakPrevention(
                                        ownerUserId,
                                        uriOwnerPackageName,
                                        requestingUserId,
                                        requestingAppPackageName,
                                        TransferAction.ACTION_TYPE_DATA_TRANSFER);
                rule = FastRule.resolveMostRestrictive(rule, evaluatedRule);
            }
            if (isWriteMode) {
                // The app is opening the URI for write, data direction: uid (app) -> uri (file)
                // Note: for write flow, even system components are subject to wildcard destination
                // matching.
                FastRule evaluatedRule =
                        evaluateDataLeakPrevention(
                                requestingUserId,
                                requestingAppPackageName,
                                ownerUserId,
                                uriOwnerPackageName,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER);
                rule = FastRule.resolveMostRestrictive(rule, evaluatedRule);
            }
        }

        if (rule == null) {
            // There is no rule matched after checking, return allow verdict.
            return new DataLeakPreventionVerdictAllow();
        }

        EnforcementAction enforcementAction = rule.getOriginalRule().getEnforcementAction();
        if (enforcementAction.isReportingEnabled()) {
            // TODO: b/539344384 - schedule async reporting based on the context and rule.
        }

        return switch (enforcementAction.getVerdict()) {
            case EnforcementAction.VERDICT_ALLOWED -> new DataLeakPreventionVerdictAllow();
            case EnforcementAction.VERDICT_BLOCKED -> {
                if (uiHandlingMode == DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED) {
                    // TODO: b/539344384 - schedule to show the block UI on behalf of the client.
                }
                yield new DataLeakPreventionVerdictBlock();
            }
            case EnforcementAction.VERDICT_REDACTED -> {
                Slog.w(TAG, "Redact verdict is not supported for content URI access.");
                yield new DataLeakPreventionVerdictAllow();
            }
            default -> {
                throw new UnsupportedOperationException(
                        "Unsupported verdict: " + enforcementAction.getVerdict());
            }
        };
    }

    private boolean checkClipboardReadInternal(
            @NonNull String sourcePackage,
            @UserIdInt int targetUserId,
            @NonNull String targetPackage,
            int deviceId,
            boolean isUserAuthorized) {
        Instant eventTime = mInstantSource.instant();
        ClipboardWriteEvent writeEvent;
        int currentUserId;
        synchronized (getLockObject()) {
            writeEvent = mPreEvaluatedClipboardWriteEvents.get(deviceId);
            currentUserId = mCurrentUserId;
        }
        if (writeEvent == null) {
            return true;
        }
        if (writeEvent.mUserId != currentUserId
                || !writeEvent.mSourcePackage.equals(sourcePackage)) {
            return true;
        }
        if (currentUserId == targetUserId && sourcePackage.equals(targetPackage)) {
            return true;
        }

        DataLeakPreventionRule rule =
                evaluateDataLeakPreventionAgainstPreEvaluatedRules(
                        currentUserId, targetUserId, targetPackage, writeEvent.mRules);
        if (rule == null) {
            return true;
        }

        if (isUserAuthorized) {
            handleClipboardEvent(
                    currentUserId,
                    targetUserId,
                    eventTime,
                    rule,
                    sourcePackage,
                    targetPackage,
                    writeEvent.mClipData,
                    writeEvent);
        }

        return rule.getEnforcementAction().getVerdict() != EnforcementAction.VERDICT_BLOCKED;
    }

    /**
     * Returns if DLP is enabled for screen capture.
     *
     * @param userIds List of user IDs.
     * @return True if DLP is enabled for any of the users, false otherwise.
     */
    private boolean isScreenCaptureDlpEnabledInternal(@NonNull List<Integer> userIds) {
        synchronized (getLockObject()) {
            if (mCurrentUserId == UserHandle.USER_ALL || userIds.contains(mCurrentUserId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns if DLP is enabled for screen capture.
     *
     * @param userId User ID.
     * @return True if DLP is enabled, false otherwise.
     */
    private boolean isScreenCaptureDlpEnabledInternal(@UserIdInt int userId) {
        synchronized (getLockObject()) {
            if (mCurrentUserId == UserHandle.USER_ALL || userId == mCurrentUserId) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks DLP policy for screen capture.
     *
     * @param sourceUids List of source UIDs.
     * @param targetUid Target UID.
     * @param isRecording Whether the screen capture is a recording.
     * @param sessionState State of the screen recording session, if applicable.
     * @return DLP verdict.
     */
    private DataLeakPreventionVerdict checkScreenCaptureDlpActionInternal(
            @NonNull List<Integer> sourceUids,
            int targetUid,
            boolean isRecording,
            @Nullable @ScreenRecordingSessionState Integer sessionState) {
        Instant eventTime = mInstantSource.instant();
        int targetUserId = UserHandle.getUserId(targetUid);
        String[] targetPackages = mPackageManager.getPackagesForUid(targetUid);
        if (targetPackages == null || targetPackages.length != 1) {
            // It should never happen that target package cannot get resolved, since the target
            // app is active and capturing the screen.
            // In few cases, multiple packages can be resolved from the target uid, but none of
            // the known case provides screen capture functionality.
            // In both cases, block the action for the issue to be more visible.
            Slog.w(
                    TAG,
                    "Target UID must resolve to a single package, found: "
                            + (targetPackages == null ? 0 : targetPackages.length)
                            + ". Blocked.");
            return new DataLeakPreventionVerdictBlock();
        }
        String targetPackage = targetPackages[0];

        Map<String, MatchedRuleInfoForScreenCaptureReporting> matchedRulesToReport =
                new LinkedHashMap<>();
        Set<Integer> redactedUids = new ArraySet<>();
        boolean isBlocked = false;

        for (int sourceUid : sourceUids) {
            int sourceUserId = UserHandle.getUserId(sourceUid);
            if (!isScreenCaptureDlpEnabledInternal(sourceUserId)) {
                // Skip evaluation for unmanaged source app.
                continue;
            }
            String[] sourcePackages = mPackageManager.getPackagesForUid(sourceUid);

            if (ArrayUtils.isEmpty(sourcePackages)) {
                // Skips unknown source app, likely happen when the app is uninstalled in the
                // middle of evaluation.
                continue;
            }

            FastRule matchedRule =
                    evaluateDataLeakPreventionForSourcePackages(
                            sourceUserId, sourcePackages, targetUserId, targetPackage);

            if (matchedRule == null) {
                continue;
            }

            DataLeakPreventionRule originalRule = matchedRule.getOriginalRule();
            boolean reportingEnabled = originalRule.getEnforcementAction().isReportingEnabled();
            MatchedRuleInfoForScreenCaptureReporting matchedRuleToReport = null;
            if (reportingEnabled) {
                matchedRuleToReport =
                        matchedRulesToReport.computeIfAbsent(
                                originalRule.getRuleId(),
                                id -> new MatchedRuleInfoForScreenCaptureReporting(originalRule));
                Collections.addAll(matchedRuleToReport.sourcePackages(), sourcePackages);
            }

            int verdict = originalRule.getEnforcementAction().getVerdict();
            if (DEBUG) {
                Slog.d(TAG, "checkScreenCaptureAction matchedRule: " + originalRule.getRuleId());
            }
            if (verdict == EnforcementAction.VERDICT_BLOCKED) {
                // During an ongoing screen recording session update, redact the source UID
                // rather than blocking the overall recording session.
                if (isRecording
                        && sessionState != null
                        && sessionState
                                == ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE) {
                    redactedUids.add(sourceUid);
                    if (matchedRuleToReport != null) {
                        Collections.addAll(matchedRuleToReport.redactedPackages(), sourcePackages);
                    }
                } else {
                    isBlocked = true;
                }
            } else if (verdict == EnforcementAction.VERDICT_REDACTED) {
                redactedUids.add(sourceUid);
                if (matchedRuleToReport != null) {
                    Collections.addAll(matchedRuleToReport.redactedPackages(), sourcePackages);
                }
            }

            // Stop evaluating remaining source UIDs once a BLOCK verdict is encountered
            // (outside of an ongoing recording session update), as the overall action is blocked.
            if (isBlocked) {
                break;
            }
        } // end of sourceUids evaluation

        final int currentUserId;
        synchronized (getLockObject()) {
            currentUserId = mCurrentUserId;
        }

        for (MatchedRuleInfoForScreenCaptureReporting entry : matchedRulesToReport.values()) {
            reportScreenCaptureEvent(
                    currentUserId,
                    targetUserId,
                    eventTime,
                    entry,
                    targetPackage,
                    isRecording,
                    sessionState);
        }

        if (isBlocked) {
            return new DataLeakPreventionVerdictBlock();
        }
        if (!redactedUids.isEmpty()) {
            return new DataLeakPreventionVerdictRedact(redactedUids);
        }
        return new DataLeakPreventionVerdictAllow();
    }

    @Nullable
    private FastRule evaluateDataLeakPreventionForSourcePackages(
            int sourceUserId,
            @NonNull String[] sourcePackages,
            int targetUserId,
            @NonNull String targetPackage) {
        for (String sourcePackage : sourcePackages) {
            FastRule matchedRule =
                    evaluateDataLeakPrevention(
                            sourceUserId,
                            sourcePackage,
                            targetUserId,
                            targetPackage,
                            TransferAction.ACTION_TYPE_SCREEN_CAPTURE);
            if (matchedRule != null) {
                return matchedRule;
            }
        }
        return null;
    }

    private void reportScreenCaptureEvent(
            int userId,
            int destUserId,
            Instant eventTime,
            @NonNull MatchedRuleInfoForScreenCaptureReporting matchedRuleInfo,
            @NonNull String targetPackage,
            boolean isRecording,
            @Nullable @ScreenRecordingSessionState Integer sessionState) {
        mEventReporter.buildAndReportEvent(
                DataLeakPreventionEventReporter.createScreenCaptureEventBuilder(
                        userId,
                        destUserId,
                        eventTime,
                        matchedRuleInfo,
                        targetPackage,
                        isRecording,
                        sessionState));
    }

    /**
     * Evaluates the given event against the cached policy.
     *
     * <p>First match wins. The caller should implement their own fallback logic if no rule is
     * matched.
     *
     * @param userId the ID of the user requesting the evaluation
     * @param sourcePackage the source package name
     * @param destUserId the destination user ID
     * @param destPackage the destination package name
     * @param actionType the transfer action type
     * @return the matching rule, or null if no match found
     */
    @VisibleForTesting
    @Nullable
    FastRule evaluateDataLeakPrevention(
            int userId,
            @Nullable String sourcePackage,
            int destUserId,
            @Nullable String destPackage,
            @TransferAction.ActionType int actionType) {
        return evaluateDataLeakPreventionForAppDestination(
                userId, sourcePackage, destUserId, destPackage, actionType, FastRule::matches);
    }

    @Nullable
    private FastRule evaluateDataLeakPreventionForSharedStorage(
            int userId,
            @Nullable String sourcePackage,
            int destinationUserId,
            @TransferAction.ActionType int actionType) {
        int userAffiliatedState = getUserAffiliatedState(userId, destinationUserId);
        return evaluateDataLeakPreventionInternal(
                userId,
                (rule) ->
                        rule.matchesWithSharedStorageDestination(
                                sourcePackage, userAffiliatedState, actionType),
                actionType);
    }

    @Nullable
    private FastRule evaluateDataLeakPreventionForPortableStorage(
            int userId, @Nullable String sourcePackage, @TransferAction.ActionType int actionType) {
        return evaluateDataLeakPreventionInternal(
                userId,
                (rule) -> rule.matchesWithPortableStorageDestination(sourcePackage, actionType),
                actionType);
    }

    /**
     * Evaluates the given event against the cached policy, requiring an explicit destination match.
     *
     * <p>First match wins. The caller should implement their own fallback logic if no rule is
     * matched.
     *
     * @param userId the ID of the user requesting the evaluation
     * @param sourcePackage the source package name
     * @param destUserId the destination user ID
     * @param destPackage the destination package name
     * @param actionType the transfer action type
     * @return the matching rule, or null if no match found
     */
    @Nullable
    private FastRule evaluateDataLeakPreventionWithExplicitDestination(
            int userId,
            @Nullable String sourcePackage,
            int destUserId,
            @Nullable String destPackage,
            @TransferAction.ActionType int actionType) {
        return evaluateDataLeakPreventionForAppDestination(
                userId,
                sourcePackage,
                destUserId,
                destPackage,
                actionType,
                FastRule::matchesWithExplicitDestination);
    }

    @Nullable
    private FastRule evaluateDataLeakPreventionForAppDestination(
            int userId,
            @Nullable String sourcePackage,
            int destUserId,
            @Nullable String destPackage,
            @TransferAction.ActionType int actionType,
            @NonNull QuintPredicate<FastRule, String, String, Integer, Integer> ruleMatcher) {
        if (userId == destUserId && Objects.equals(sourcePackage, destPackage)) {
            return null;
        }
        int userAffiliatedState = getUserAffiliatedState(userId, destUserId);

        return evaluateDataLeakPreventionInternal(
                userId,
                (rule) ->
                        ruleMatcher.test(
                                rule, sourcePackage, destPackage, userAffiliatedState, actionType),
                actionType);
    }

    @Nullable
    private FastRule evaluateDataLeakPreventionInternal(
            int userId,
            @NonNull Predicate<FastRule> ruleMatcher,
            @TransferAction.ActionType int actionType) {
        Instant startTime = mInstantSource.instant();
        List<FastRule> activeRules;
        long lockWaitTime;
        synchronized (getLockObject()) {
            lockWaitTime = Duration.between(startTime, mInstantSource.instant()).toMillis();
            if (userId != mCurrentUserId) {
                return null;
            }
            activeRules = mCachedPolicy;
        }

        int rulesEvaluatedCount = 0;
        FastRule matchedRule = null;
        if (activeRules != null) {
            for (int i = 0; i < activeRules.size(); i++) {
                rulesEvaluatedCount++;
                FastRule rule = activeRules.get(i);

                if (ruleMatcher.test(rule)) {
                    matchedRule = rule;
                    break;
                }
            }
        }

        logEvaluationLatency(
                actionType,
                startTime,
                lockWaitTime,
                rulesEvaluatedCount,
                matchedRule != null ? matchedRule.getOriginalRule() : null,
                FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__CACHE_STATUS__CACHE_STATUS_MISS_CACHE);

        return matchedRule;
    }

    /** Similar to the previous method, but evaluates against the given pre-evaluated rules. */
    @Nullable
    private DataLeakPreventionRule evaluateDataLeakPreventionAgainstPreEvaluatedRules(
            int userId, int destUserId, @NonNull String destPackage, List<FastRule> rules) {
        int userAffiliatedState = getUserAffiliatedState(userId, destUserId);

        for (FastRule rule : rules) {
            if (rule.matchesAppDestination(destPackage, userAffiliatedState)) {
                return rule.getOriginalRule();
            }
        }
        // No matching rules found
        return null;
    }

    /**
     * Evaluates the given partial event against the cached policy.
     *
     * <p>This is an exhaustive evaluation. All matches are returned.
     *
     * @param userId the ID of the user requesting the evaluation
     * @param sourcePackage the source package name
     * @param actionType the transfer action type
     * @return the list of ordered matching rules, or null if there is no policy for the given user
     */
    @VisibleForTesting
    @Nullable
    List<FastRule> evaluateDataLeakPreventionWithSourceAndActionType(
            int userId, @NonNull String sourcePackage, @TransferAction.ActionType int actionType) {
        Instant startTime = mInstantSource.instant();
        PreEvaluationKey key = new PreEvaluationKey(sourcePackage, actionType);
        List<FastRule> activeRules;
        List<FastRule> cached = null;
        long lockWaitTime;
        synchronized (getLockObject()) {
            lockWaitTime = Duration.between(startTime, mInstantSource.instant()).toMillis();
            if (userId != mCurrentUserId) {
                return null;
            }
            cached = mPreEvaluationCache.get(key);
            activeRules = mCachedPolicy;
        }

        if (cached != null) {
            logEvaluationLatency(
                    actionType,
                    startTime,
                    lockWaitTime,
                    0,
                    null,
                    FrameworkStatsLog
                            .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__CACHE_STATUS__CACHE_STATUS_HIT_CACHE);
            return cached;
        }

        if (activeRules == null) {
            return null;
        }

        List<FastRule> matches = new ArrayList<>();
        int rulesEvaluatedCount = activeRules.size();
        for (int i = 0; i < activeRules.size(); i++) {
            FastRule rule = activeRules.get(i);
            if (rule.matchesSourceAndActionType(sourcePackage, actionType)) {
                matches.add(rule);
            }
        }

        // Remove ineffective rules from the end of the list. Since first match wins, trailing
        // ineffective rules will not change the evaluation result.
        for (int i = matches.size() - 1; i >= 0; i--) {
            if (matches.get(i).isIneffective) {
                matches.remove(i);
            } else {
                break;
            }
        }

        Instant lockWaitStart = mInstantSource.instant();
        synchronized (getLockObject()) {
            lockWaitTime += Duration.between(lockWaitStart, mInstantSource.instant()).toMillis();
            if (activeRules == mCachedPolicy) {
                mPreEvaluationCache.put(key, matches);
            }
        }

        logEvaluationLatency(
                actionType,
                startTime,
                lockWaitTime,
                rulesEvaluatedCount,
                null,
                FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__CACHE_STATUS__CACHE_STATUS_MISS_CACHE);

        return matches;
    }

    private void handleClipboardEvent(
            @UserIdInt int userId,
            @UserIdInt int destUserId,
            Instant eventTime,
            @NonNull DataLeakPreventionRule rule,
            @NonNull String sourcePackage,
            @NonNull String targetPackage,
            @NonNull ClipData clipData,
            @Nullable ClipboardWriteEvent writeEvent) {
        if (rule.getEnforcementAction().isReportingEnabled()) {
            mEventReporter.buildAndReportEvent(
                    DataLeakPreventionEventReporter.createClipboardEventBuilder(
                            userId,
                            destUserId,
                            eventTime,
                            rule,
                            sourcePackage,
                            targetPackage,
                            clipData,
                            writeEvent));
        }

        boolean isSyntheticRead =
                writeEvent != null
                        && eventTime.isBefore(
                                writeEvent.mEventTime.plusMillis(SYNTHETIC_READ_THRESHOLD_MS));
        if (!isSyntheticRead
                && rule.getEnforcementAction().getVerdict() == EnforcementAction.VERDICT_BLOCKED) {
            mUiHandler.showClipboardBlockDialog(
                    sourcePackage, userId, targetPackage, destUserId, rule);
        }
    }

    /** Lifecycle class for the {@link DataLeakPreventionService}. */
    public static class Lifecycle extends SystemService {
        private final DataLeakPreventionService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);
            mService = new DataLeakPreventionService(context);
        }

        @Override
        public void onStart() {
            publishLocalService(DataLeakPreventionManagerInternal.class, mService.mLocalService);
            if (Flags.enableDataLeakPrevention()) {
                publishBinderService(Context.DATA_LEAK_PREVENTION_SERVICE, mService);
            }
        }

        @Override
        public void onBootPhase(int phase) {
            if (phase == PHASE_ACTIVITY_MANAGER_READY) {
                ActivityTaskManagerInternal atm =
                        LocalServices.getService(ActivityTaskManagerInternal.class);
                if (atm != null) {
                    atm.registerActivityStartInterceptor(
                            ActivityInterceptorCallback.DATA_LEAK_PREVENTION_ORDERED_ID,
                            mService.mActivityInterceptorCallback);
                }
            }
        }
    }

    @SystemServerLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
    private Object getLockObject() {
        if (Flags.enableDataLeakPrevention()) {
            LockGuard.guard(LockGuard.INDEX_DATA_LEAK_PREVENTION);
        }
        return mLock;
    }

    @VisibleForTesting
    @Nullable
    ClipboardWriteEvent getPreEvaluatedClipboardWriteEvent(int deviceId) {
        synchronized (getLockObject()) {
            return mPreEvaluatedClipboardWriteEvents.get(deviceId);
        }
    }

    private int getUserAffiliatedState(int userId, int destUserId) {
        if (userId == destUserId) {
            return DestinationMatcher.USER_AFFILIATED_STATE_SELF;
        }
        return DestinationMatcher.USER_AFFILIATED_STATE_OTHER;
    }

    @VisibleForTesting
    void initLogging() {
        StatsManager statsManager = mContext.getSystemService(StatsManager.class);
        if (statsManager != null) {
            statsManager.setPullAtomCallback(
                    FrameworkStatsLog.DATA_LEAK_PREVENTION_STATE,
                    null,
                    DIRECT_EXECUTOR,
                    this::onPullAtom);
        }
    }

    private int onPullAtom(int atomTag, List<StatsEvent> data) {
        if (atomTag == FrameworkStatsLog.DATA_LEAK_PREVENTION_STATE) {
            synchronized (getLockObject()) {
                data.add(
                        FrameworkStatsLog.buildStatsEvent(
                                FrameworkStatsLog.DATA_LEAK_PREVENTION_STATE,
                                mCurrentUserId,
                                mCachedPolicy.size(),
                                mPolicySizeBytes));
            }
            return StatsManager.PULL_SUCCESS;
        }
        return StatsManager.PULL_SKIP;
    }

    private int calculatePolicySizeBytes(DataLeakPreventionRules policy) {
        if (policy == null) return 0;
        Parcel p = Parcel.obtain();
        try {
            policy.writeToParcel(p, 0);
            return p.dataSize();
        } finally {
            p.recycle();
        }
    }

    private void logEvaluationLatency(
            int actionType,
            Instant startTimeMs,
            long lockWaitTimeMs,
            int rulesEvaluatedCount,
            @Nullable DataLeakPreventionRule matchedRule,
            int cacheStatus) {
        if (actionType
                != FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__ACTION_TYPE__ACTION_TYPE_DATA_TRANSFER) {
            // currently only data transfer type is added in logging.
            return;
        }
        long dlpEvaluationTimeMs =
                Duration.between(startTimeMs, mInstantSource.instant()).toMillis();
        int enforcementProto =
                toProtoEnforcementAction(
                        matchedRule != null ? matchedRule.getEnforcementAction() : null);
        int matchedRuleId = -1;
        if (matchedRule != null) {
            try {
                matchedRuleId = Integer.parseInt(matchedRule.getRuleId());
            } catch (NumberFormatException e) {
                // Keep -1
            }
        }
        FrameworkStatsLog.write(
                FrameworkStatsLog.DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED,
                actionType,
                (int) dlpEvaluationTimeMs,
                cacheStatus,
                (int) lockWaitTimeMs,
                rulesEvaluatedCount,
                enforcementProto,
                matchedRuleId);
    }

    @GuardedBy("getLockObject()")
    private void clearDataLeakPreventionPolicies() {
        mCurrentUserId = NON_DLP_MANAGED_USER;
        mCachedPolicy = Collections.emptyList();
        mPolicySizeBytes = 0;
        mPreEvaluationCache.evictAll();
        DataLeakPreventionManager.invalidateBinderCaches();
    }

    /**
     * Resolves the owner UID of the given UID or the given UID.
     *
     * <p>If the uid is an isolated uid or sdk sandbox uid, get the owner uid for checking.
     *
     * @param uid the UID to resolve the owner UID for
     * @return the owner UID, or the given UID if the uid is not an isolated uid.
     */
    private int resolveOwnerUidForIsolatedOrSandboxUid(int uid) {
        // If the uid is an isolated uid or sdk sandbox uid, get the owner uid for checking.
        if (Process.isIsolated(uid) || UserHandle.isIsolated(uid)) {
            int ownerUid = mPackageManagerInternal.getIsolatedUidOwner(uid);
            if (ownerUid != Process.INVALID_UID) {
                return ownerUid;
            }
        } else if (Process.isSdkSandboxUid(uid)) {
            return Process.getAppUidForSdkSandboxUid(uid);
        }
        return uid;
    }

    private static int toProtoEnforcementAction(@Nullable EnforcementAction enforcementAction) {
        if (enforcementAction == null) {
            return FrameworkStatsLog
                    .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__ENFORCEMENT_ACTION__ENFORCEMENT_ACTION_ALLOW;
        }
        switch (enforcementAction.getVerdict()) {
            case EnforcementAction.VERDICT_ALLOWED:
            case EnforcementAction.VERDICT_REDACTED:
                return FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__ENFORCEMENT_ACTION__ENFORCEMENT_ACTION_ALLOW;
            case EnforcementAction.VERDICT_BLOCKED:
                return FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__ENFORCEMENT_ACTION__ENFORCEMENT_ACTION_BLOCK;
            default:
                return FrameworkStatsLog
                        .DATA_LEAK_PREVENTION_EVALUATION_LATENCY_REPORTED__ENFORCEMENT_ACTION__ENFORCEMENT_ACTION_UNKNOWN;
        }
    }

    /**
     * Returns true if the clip data is exempted from data leak prevention.
     *
     * <p>Clip data consisting of only plain text data under the size threshold is exempted from
     * data leak prevention.
     */
    private static boolean isClipDataExemptedFromDataLeakPrevention(@NonNull ClipData clipData) {
        long totalTextSize = 0;
        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (isContentUri(item.getUri())
                    || (item.getIntent() != null && isContentUri(item.getIntent().getData()))) {
                return false;
            }
            if (item.getText() != null) {
                totalTextSize += item.getText().length();
            }
        }
        return totalTextSize <= DATA_TRANSFER_THRESHOLD_BYTES;
    }

    private static boolean isIntentExemptedFromDataLeakPrevention(@NonNull Intent intent) {
        return collectContentUris(intent).isEmpty()
                && calculateIntentTextSize(intent) <= DATA_TRANSFER_THRESHOLD_BYTES;
    }
}
