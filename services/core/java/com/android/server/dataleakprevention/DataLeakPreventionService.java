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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.DataLeakPrevention;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdict;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictRedact;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.dataleakprevention.flags.Flags;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.LruCache;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.LockGuard;
import com.android.server.SystemService;
import com.android.server.dataleakprevention.policymatcher.FastRule;
import com.android.server.dataleakprevention.policymatcher.PreEvaluationKey;
import com.android.server.wm.ActivityInterceptorCallback;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Central service for handling policy changes, evaluation, reporting for Data Leak Prevention
 * (DLP).
 */
public final class DataLeakPreventionService {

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

    private final Context mContext;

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

    @VisibleForTesting
    final DataLeakPreventionManagerInternal mLocalService =
            new DataLeakPreventionManagerInternalImpl();

    private final ActivityInterceptorCallback mActivityInterceptorCallback =
            new DataLeakPreventionActivityInterceptorCallback(mLocalService);

    // No user is managed by default.
    @GuardedBy("getLockObject()")
    private int mCurrentUserId = -1000;

    @GuardedBy("getLockObject()")
    private List<FastRule> mCachedPolicy = Collections.emptyList();

    /** The clipboard write event that has been pre-evaluated. */
    @GuardedBy("getLockObject()")
    @VisibleForTesting
    ClipboardWriteEvent mPreEvaluatedClipboardWriteEvent;

    public DataLeakPreventionService(@NonNull Context context) {
        this(context, BackgroundThread.getExecutor());
    }

    @VisibleForTesting
    DataLeakPreventionService(@NonNull Context context, @NonNull Executor backgroundExecutor) {
        mContext = context;
        mEventReporter = new DataLeakPreventionEventReporter(backgroundExecutor);
    }

    private final class DataLeakPreventionManagerInternalImpl
            extends DataLeakPreventionManagerInternal {
        @Override
        public void onDataLeakPreventionPolicyChanged(
                @UserIdInt int userId, @NonNull DataLeakPrevention policy) {
            List<DataLeakPreventionRule> originalRules = policy.getRules();
            List<FastRule> newRules = new ArrayList<>(originalRules.size());

            for (DataLeakPreventionRule r : originalRules) {
                newRules.add(new FastRule(r));
            }

            synchronized (getLockObject()) {
                mCurrentUserId = userId;
                mCachedPolicy = Collections.unmodifiableList(newRules);
                mPreEvaluationCache.evictAll();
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
            Instant eventTime = Instant.now();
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

            String[] sourcePackages = mContext.getPackageManager().getPackagesForUid(sourceUid);
            String[] targetPackages = mContext.getPackageManager().getPackagesForUid(targetUid);
            if (sourcePackages == null || targetPackages == null) {
                // This should not happen for drag and drop action. In case it does happen, we
                // allow the action to proceed.
                return true;
            }

            DataLeakPreventionRule rule = null;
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
                    rule,
                    sourcePackage,
                    targetPackage,
                    clipData,
                    /* isSyntheticRead= */ false);

            return rule.getEnforcementAction().getAccessControl()
                    != EnforcementAction.ACCESS_CONTROL_BLOCKED;
        }

        @Override
        public boolean isScreenCaptureDataLeakPreventionEnabled(@NonNull List<Integer> userIds) {
            if (userIds == null || userIds.isEmpty()) {
                return false;
            }

            synchronized (getLockObject()) {
                // DLP is enabled if ANY of the source app window owners is DLP managed user.
                if (mCurrentUserId == UserHandle.USER_ALL || userIds.contains(mCurrentUserId)) {
                    return true;
                }

                // Fallback to AE policy.
                if (mScreenCaptureDisallowedUsers.contains(UserHandle.USER_ALL)) {
                    return true;
                }
                for (int userId : userIds) {
                    if (mScreenCaptureDisallowedUsers.contains(userId)) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean checkScreenCaptureAction(@UserIdInt int userId) {
            // TODO: b/522112506 - Evaluate DLP policy.
            // Fallback to AE policy.
            synchronized (getLockObject()) {
                return !mScreenCaptureDisallowedUsers.contains(userId)
                        && !mScreenCaptureDisallowedUsers.contains(UserHandle.USER_ALL);
            }
        }

        @Override
        public DataLeakPreventionVerdict checkScreenCaptureAction(
                @NonNull List<Integer> sourceUids, int targetUid) {
            // TODO: b/522112506 - Evaluate DLP policy.
            // Fallback to AE policy. Currently AE policy causes WMS to redact the
            // window, so return redact verdict.
            if (sourceUids == null || sourceUids.isEmpty()) {
                return new DataLeakPreventionVerdictAllow();
            }
            Set<Integer> redactedUids = new ArraySet<>();
            synchronized (getLockObject()) {
                if (mScreenCaptureDisallowedUsers.contains(UserHandle.USER_ALL)) {
                    redactedUids.addAll(sourceUids);
                } else {
                    for (int uid : sourceUids) {
                        int userId = UserHandle.getUserId(uid);
                        if (mScreenCaptureDisallowedUsers.contains(userId)) {
                            redactedUids.add(uid);
                        }
                    }
                }
            }
            if (!redactedUids.isEmpty()) {
                return new DataLeakPreventionVerdictRedact(redactedUids);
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
            // TODO: b/522112506 - implement
            return new DataLeakPreventionVerdictAllow();
        }

        @Override
        public boolean isDataTransferDataLeakPreventionEnabled(@UserIdInt int userId) {
            synchronized (getLockObject()) {
                return userId == mCurrentUserId;
            }
        }

        @Override
        public boolean isCheckOnClipboardReadRequired(
                @UserIdInt int userId, @NonNull String sourcePackage, @NonNull ClipData clipData) {
            Instant eventTime = Instant.now();
            if (isClipDataExemptedFromDataLeakPrevention(clipData)) {
                return false;
            }

            List<FastRule> rules =
                    evaluateDataLeakPreventionWithSourceAndActionType(
                            userId, sourcePackage, TransferAction.ACTION_TYPE_DATA_TRANSFER);
            synchronized (getLockObject()) {
                if (userId == mCurrentUserId) {
                    mPreEvaluatedClipboardWriteEvent =
                            rules != null
                                    ? new ClipboardWriteEvent(
                                            userId, eventTime, sourcePackage, rules, clipData)
                                    : null;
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
                @NonNull String targetPackage) {
            return checkClipboardReadInternal(
                    sourcePackage, targetUserId, targetPackage, /* isPreCheck= */ true);
        }

        @Override
        public boolean checkClipboardReadAction(
                @NonNull String sourcePackage,
                @UserIdInt int targetUserId,
                @NonNull String targetPackage) {
            return checkClipboardReadInternal(
                    sourcePackage, targetUserId, targetPackage, /* isPreCheck= */ false);
        }

        @Override
        public DataLeakPreventionVerdict checkContentUriPermissionGrant(
                @NonNull Uri uri, int targetUid, @Nullable Bundle extras) {
            // TODO: b/519368323 - Implement check content uri permission grant.
            return new DataLeakPreventionVerdictAllow();
        }

        @Override
        public DataLeakPreventionVerdict checkContentUriPermissionCheck(
                @NonNull Uri uri, int targetUid, @Nullable Bundle extras) {
            // TODO: b/519368323 - Implement check content uri permission check.
            return new DataLeakPreventionVerdictAllow();
        }

        @Override
        public DataLeakPreventionVerdict checkIntentSharingAction(
                @UserIdInt int sourceUserId,
                @Nullable String sourcePackage,
                @UserIdInt int targetUserId,
                @Nullable String targetPackage,
                @Nullable Intent intent) {
            // TODO: b/519363785 - Implement check intent sharing action against DLP policies.
            return new DataLeakPreventionVerdictAllow();
        }
    }

    private boolean checkClipboardReadInternal(
            @NonNull String sourcePackage,
            @UserIdInt int targetUserId,
            @NonNull String targetPackage,
            boolean isPreCheck) {
        Instant eventTime = Instant.now();
        ClipboardWriteEvent writeEvent;
        int currentUserId;
        synchronized (getLockObject()) {
            writeEvent = mPreEvaluatedClipboardWriteEvent;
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

        if (!isPreCheck) {
            boolean isSyntheticRead =
                    eventTime.isBefore(
                            writeEvent.mEventTime.plusMillis(SYNTHETIC_READ_THRESHOLD_MS));
            handleClipboardEvent(
                    currentUserId,
                    targetUserId,
                    eventTime,
                    rule,
                    sourcePackage,
                    targetPackage,
                    writeEvent.mClipData,
                    isSyntheticRead);
        }

        return rule.getEnforcementAction().getAccessControl()
                != EnforcementAction.ACCESS_CONTROL_BLOCKED;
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
    DataLeakPreventionRule evaluateDataLeakPrevention(
            int userId,
            @NonNull String sourcePackage,
            int destUserId,
            @NonNull String destPackage,
            @TransferAction.ActionType int actionType) {
        if (userId == destUserId && sourcePackage.equals(destPackage)) {
            return null;
        }

        List<FastRule> activeRules;
        synchronized (getLockObject()) {
            if (userId != mCurrentUserId) {
                return null;
            }
            activeRules = mCachedPolicy;
        }

        int destTrustedLevel =
                (userId == destUserId)
                        ? DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF
                        : DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED;

        if (activeRules == null) {
            return null;
        }
        for (int i = 0; i < activeRules.size(); i++) {
            FastRule rule = activeRules.get(i);

            if (rule.matches(sourcePackage, destPackage, destTrustedLevel, actionType)) {
                return rule.getOriginalRule();
            }
        }
        // No matching rules found
        return null;
    }

    /** Similar to the previous method, but evaluates against the given pre-evaluated rules. */
    @Nullable
    private DataLeakPreventionRule evaluateDataLeakPreventionAgainstPreEvaluatedRules(
            int userId, int destUserId, @NonNull String destPackage, List<FastRule> rules) {
        int destTrustedLevel =
                (userId == destUserId)
                        ? DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF
                        : DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED;

        for (FastRule rule : rules) {
            if (rule.matchesDestination(destPackage, destTrustedLevel)) {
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
        PreEvaluationKey key = new PreEvaluationKey(sourcePackage, actionType);
        List<FastRule> activeRules;
        synchronized (getLockObject()) {
            if (userId != mCurrentUserId) {
                return null;
            }
            List<FastRule> cached = mPreEvaluationCache.get(key);
            if (cached != null) {
                return cached;
            }
            activeRules = mCachedPolicy;
        }

        if (activeRules == null) {
            return null;
        }

        List<FastRule> matches = new ArrayList<>();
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

        synchronized (getLockObject()) {
            if (activeRules == mCachedPolicy) {
                mPreEvaluationCache.put(key, matches);
            }
        }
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
            boolean isSyntheticRead) {
        if (rule.getEnforcementAction().getReporting() == EnforcementAction.REPORTING_ENABLED) {
            mEventReporter.buildAndReportEvent(
                    DataLeakPreventionEventReporter.createClipboardEventBuilder(
                            userId,
                            destUserId,
                            eventTime,
                            rule,
                            sourcePackage,
                            targetPackage,
                            clipData));
        }

        if (!isSyntheticRead
                && rule.getEnforcementAction().getAccessControl()
                        == EnforcementAction.ACCESS_CONTROL_BLOCKED) {
            // TODO: implement intent to show UX dialog.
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
        }

        @Override
        public void onBootPhase(int phase) {
            if (phase == SystemService.PHASE_ACTIVITY_MANAGER_READY) {
                ActivityTaskManagerInternal activityTaskManagerInternal =
                        LocalServices.getService(ActivityTaskManagerInternal.class);
                activityTaskManagerInternal.registerActivityStartInterceptor(
                        ActivityInterceptorCallback.DATA_LEAK_PREVENTION_ORDERED_ID,
                        mService.mActivityInterceptorCallback);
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

    /** Represents a clipboard write event and its pre-evaluation result. */
    static record ClipboardWriteEvent(
            @UserIdInt int mUserId,
            Instant mEventTime,
            @NonNull String mSourcePackage,
            @NonNull List<FastRule> mRules,
            @NonNull ClipData mClipData) {}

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

    private static boolean isContentUri(Uri uri) {
        return uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme());
    }
}
