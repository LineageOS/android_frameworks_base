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
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.dataleakprevention.flags.Flags;
import android.content.ClipData;
import android.content.Context;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LockGuard;
import com.android.server.SystemService;
import com.android.server.dataleakprevention.policymatcher.FastRule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Central service for handling policy changes, evaluation, reporting for Data Leak Prevention
 * (DLP).
 */
public final class DataLeakPreventionService {
    @SuppressWarnings("UnusedVariable")
    private final Context mContext;

    @SystemServerLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
    private final Object mLock =
            Flags.enableDataLeakPrevention()
                    ? LockGuard.installNewLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
                    : new Object();

    @GuardedBy("getLockObject()")
    private int mCurrentUserId = -1;

    @GuardedBy("getLockObject()")
    private List<FastRule> mCachedPolicy = Collections.emptyList();

    @VisibleForTesting
    final DataLeakPreventionManagerInternal mLocalService =
            new DataLeakPreventionManagerInternalImpl();

    public DataLeakPreventionService(@NonNull Context context) {
        mContext = context;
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
            }
        }

        @Override
        public boolean isDragAndDropAllowed(
                int sourceUid, int targetUid, @Nullable ClipData clipData) {
            // TODO: Implement drag/drop handling.
            return true;
        }

        @Override
        public boolean isScreenCaptureDataLeakPreventionEnabled(List<Integer> userIds) {
            // TODO: b/522112506 - implement
            return false;
        }

        @Override
        public boolean isScreenCaptureAllowed(@UserIdInt int userId) {
            // TODO: b/522112506 - implement
            return true;
        }

        @Override
        public DataLeakPreventionVerdict isScreenCaptureAllowed(
                List<Integer> sourceUids, int targetUid) {
            // TODO: b/522112506 - implement
            return DataLeakPreventionVerdict.allow(new DataLeakPreventionVerdictAllow());
        }

        @Override
        public void setScreenCaptureDisallowedUser(@UserIdInt int userId, boolean disallowed) {
            // TODO: b/522112506 - implement
        }
    }

    /**
     * Evaluates the given event against the cached policy.
     *
     * <p>First match wins. The caller should implement their own fallback logic if no rule is
     * matched.
     *
     * @param userId the ID of the user requesting the evaluation
     * @param sourcePkg the I package name, or null
     * @param destUserId the destination user ID
     * @param destPkg the destination package name, or null
     * @param actionType the transfer action type
     * @return the matching rule, or null if no match found
     */
    @VisibleForTesting
    @Nullable
    DataLeakPreventionRule evaluateDataLeakPrevention(
            int userId,
            @NonNull String sourcePkg,
            int destUserId,
            @NonNull String destPkg,
            @TransferAction.ActionType int actionType) {
        if (userId == destUserId && sourcePkg.equals(destPkg)) {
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

            if (rule.matches(sourcePkg, destPkg, destTrustedLevel, actionType)) {
                return rule.getOriginalRule();
            }
        }
        // No matching rules found
        return null;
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
    }

    @SystemServerLock(LockGuard.INDEX_DATA_LEAK_PREVENTION)
    private Object getLockObject() {
      if (Flags.enableDataLeakPrevention()) {
            LockGuard.guard(LockGuard.INDEX_DATA_LEAK_PREVENTION);
        }
        return mLock;
    }
}
