/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.am;

import android.annotation.NonNull;
import android.annotation.UptimeMillisLong;
import android.app.ActivityManagerInternal.FrozenProcessListener;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.util.IndentingPrintWriter;
import android.util.Pair;
import android.util.TimeUtils;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import dalvik.annotation.optimization.NeverCompile;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * The state info of app when it's cached, used by the optimizer.
 */
public final class ProcessCachedOptimizerRecord {
    private final ProcessRecord mApp;

    private final ActivityManagerGlobalLock mProcLock;

    @VisibleForTesting
    static final String IS_FROZEN = "isFrozen";

    /**
     * The last time that this process was compacted.
     */
    @GuardedBy("mProcLock")
    private long mLastCompactTime;

    /**
     * The most recent compaction profile requested for this app.
     */
    @GuardedBy("mProcLock") private @CachedAppOptimizer.CompactProfile int mReqCompactProfile =
            CachedAppOptimizer.COMPACT_PROFILE_NONE;

    /**
     * Source that requested the latest compaction for this app.
     */
    @GuardedBy("mProcLock") private @CachedAppOptimizer.CompactSource int mReqCompactSource;

    /**
     * Last oom adjust change reason for this app.
     */
    @GuardedBy("mProcLock") private @OomAdjReason int mLastOomAdjChangeReason;

    /**
     * The most recent compaction action performed for this app.
     */
    @GuardedBy("mProcLock") private @CachedAppOptimizer.CompactProfile int mLastCompactProfile =
            CachedAppOptimizer.COMPACT_PROFILE_INVALID;

    /**
     * This process has been scheduled for a memory compaction.
     */
    @GuardedBy("mProcLock")
    private boolean mPendingCompact;

    @GuardedBy("mProcLock") private boolean mForceCompact;

    public static final int FREEZE_STATE_UNFROZEN = 0;
    public static final int FREEZE_STATE_FREEZING = 1;
    public static final int FREEZE_STATE_FROZEN = 2;
    public static final int FREEZE_STATE_UNFREEZING = 3;

    /**
     * The current freeze state of the process.
     */
    @GuardedBy("mProcLock")
    private int mFreezeState = FREEZE_STATE_UNFROZEN;

    /**
     * True if an unfreeze request arrived while the process was freezing.
     */
    @GuardedBy("mProcLock")
    private boolean mPendingUnfreeze;

    /**
     * The reason for the pending unfreeze request.
     */
    @GuardedBy("mProcLock")
    private int mPendingUnfreezeReason = CachedAppOptimizer.UNFREEZE_REASON_NONE;

    /**
     * If set to true it will make the (un)freeze decision sticky which means that the freezer
     * decision will remain the same unless a freeze is forced via {@link #mForceFreezeOps}.
     * This property is usually set to true when external user wants to maintain a (un)frozen state
     * after being applied.
     */
    @GuardedBy("mProcLock")
    private boolean mFreezeSticky;

    /**
     * Set to false after the process has been frozen.
     * Set to true after we have collected PSS for the frozen process.
     */
    private boolean mHasCollectedFrozenPSS;

    /**
     * An override on the freeze state is in progress.
     */
    @GuardedBy("mProcLock")
    boolean mFreezerOverride;

    /**
     * Last time the app was (un)frozen, 0 for never.
     */
    @GuardedBy("mProcLock")
    private long mFreezeUnfreezeTime;

    /**
     * Reason why the app was most recently unfrozen.
     */
    @GuardedBy("mProcLock")
    private @CachedAppOptimizer.UnfreezeReason int mUnfreezeReason =
            CachedAppOptimizer.UNFREEZE_REASON_NONE;

    /**
     * This process has been scheduled for freezing
     */
    @GuardedBy("mProcLock")
    private boolean mPendingFreeze;

    /**
     * Token representing a pending zram writeback operation.
     */
    @GuardedBy("mProcLock")
    private Object mPendingWritebackToken;

    /**
     * This is the soonest the process can be allowed to freeze, in uptime millis
     */
    @GuardedBy("mProcLock")
    private @UptimeMillisLong long mEarliestFreezableTimeMillis;

    /**
     * This is the most recently used timeout for freezing the app in millis
     */
    @GuardedBy("mProcLock")
    private long mLastUsedTimeout;

    /**
     * The list of callbacks for this process whenever it is frozen or unfrozen.
     */
    final CopyOnWriteArrayList<Pair<Executor, FrozenProcessListener>> mFrozenProcessListeners =
            new CopyOnWriteArrayList<>();

    @GuardedBy("mProcLock")
    long getLastCompactTime() {
        return mLastCompactTime;
    }

    @GuardedBy("mProcLock")
    void setLastCompactTime(long lastCompactTime) {
        mLastCompactTime = lastCompactTime;
    }

    @GuardedBy("mProcLock")
    @CachedAppOptimizer.CompactProfile int getReqCompactProfile() {
        return mReqCompactProfile;
    }

    @GuardedBy("mProcLock")
    void setReqCompactProfile(@CachedAppOptimizer.CompactProfile int reqCompactProfile) {
        mReqCompactProfile = reqCompactProfile;
    }

    @GuardedBy("mProcLock")
    @CachedAppOptimizer.CompactSource int getReqCompactSource() {
        return mReqCompactSource;
    }

    @GuardedBy("mProcLock")
    void setReqCompactSource(@CachedAppOptimizer.CompactSource int stat) {
        mReqCompactSource = stat;
    }

    @GuardedBy("mProcLock")
    void setLastOomAdjChangeReason(@OomAdjReason int reason) {
        mLastOomAdjChangeReason = reason;
    }

    @GuardedBy("mProcLock")
    @OomAdjReason
    int getLastOomAdjChangeReason() {
        return mLastOomAdjChangeReason;
    }

    @GuardedBy("mProcLock")
    @CachedAppOptimizer.CompactProfile int getLastCompactProfile() {
        if (mLastCompactProfile == CachedAppOptimizer.COMPACT_PROFILE_INVALID) {
            // The first compaction won't have a previous one, so assign one to avoid crashing.
            mLastCompactProfile = CachedAppOptimizer.COMPACT_PROFILE_SOME;
        }

        return mLastCompactProfile;
    }

    @GuardedBy("mProcLock")
    void setLastCompactProfile(@CachedAppOptimizer.CompactProfile int lastCompactProfile) {
        mLastCompactProfile = lastCompactProfile;
    }

    @GuardedBy("mProcLock")
    boolean hasPendingCompact() {
        return mPendingCompact;
    }

    @GuardedBy("mProcLock")
    void setHasPendingCompact(boolean pendingCompact) {
        mPendingCompact = pendingCompact;
    }

    @GuardedBy("mProcLock")
    boolean isForceCompact() {
        return mForceCompact;
    }

    @GuardedBy("mProcLock")
    void setForceCompact(boolean forceCompact) {
        mForceCompact = forceCompact;
    }

    @GuardedBy("mProcLock")
    boolean isFrozen() {
        return mFreezeState == FREEZE_STATE_FROZEN;
    }

    @GuardedBy("mProcLock")
    void setFrozen(boolean frozen) {
        mFreezeState = frozen ? FREEZE_STATE_FROZEN : FREEZE_STATE_UNFROZEN;
    }

    @GuardedBy("mProcLock")
    int getFreezeState() {
        return mFreezeState;
    }

    @GuardedBy("mProcLock")
    void setFreezeState(int state) {
        mFreezeState = state;
    }

    @GuardedBy("mProcLock")
    boolean isPendingUnfreeze() {
        return mPendingUnfreeze;
    }

    @GuardedBy("mProcLock")
    void setPendingUnfreeze(boolean pendingUnfreeze) {
        mPendingUnfreeze = pendingUnfreeze;
    }

    @GuardedBy("mProcLock")
    int getPendingUnfreezeReason() {
        return mPendingUnfreezeReason;
    }

    @GuardedBy("mProcLock")
    void setPendingUnfreezeReason(int reason) {
        mPendingUnfreezeReason = reason;
    }
    @GuardedBy("mProcLock")
    void setFreezeSticky(boolean sticky) {
        mFreezeSticky = sticky;
    }

    @GuardedBy("mProcLock")
    boolean isFreezeSticky() {
        return mFreezeSticky;
    }

    boolean skipPSSCollectionBecauseFrozen() {
        boolean collected = mHasCollectedFrozenPSS;

        // This check is racy but it isn't critical to PSS collection that we have the most up to
        // date idea of whether a task is frozen.
        if (mFreezeState != FREEZE_STATE_FROZEN) {
            // not frozen == always ask to collect PSS
            return false;
        }

        // We don't want to count PSS for a frozen process more than once.
        mHasCollectedFrozenPSS = true;
        return collected;
    }

    void setHasCollectedFrozenPSS(boolean collected) {
        mHasCollectedFrozenPSS = collected;
    }

    @GuardedBy("mProcLock")
    boolean hasFreezerOverride() {
        return mFreezerOverride;
    }

    @GuardedBy("mProcLock")
    void setFreezerOverride(boolean freezerOverride) {
        mFreezerOverride = freezerOverride;
    }

    @GuardedBy("mProcLock")
    long getFreezeUnfreezeTime() {
        return mFreezeUnfreezeTime;
    }

    @GuardedBy("mProcLock")
    void setFreezeUnfreezeTime(long freezeUnfreezeTime) {
        mFreezeUnfreezeTime = freezeUnfreezeTime;
    }

    @GuardedBy("mProcLock")
    @CachedAppOptimizer.UnfreezeReason
    int getUnfreezeReason() {
        return mUnfreezeReason;
    }

    @GuardedBy("mProcLock")
    void setUnfreezeReason(@CachedAppOptimizer.UnfreezeReason int reason) {
        mUnfreezeReason = reason;
    }

    @GuardedBy("mProcLock")
    @UptimeMillisLong long getEarliestFreezableTime() {
        return mEarliestFreezableTimeMillis;
    }

    @GuardedBy("mProcLock")
    void setEarliestFreezableTime(@UptimeMillisLong long earliestFreezableTimeMillis) {
        mEarliestFreezableTimeMillis = earliestFreezableTimeMillis;
    }

    @GuardedBy("mProcLock")
    long getLastUsedTimeout() {
        return mLastUsedTimeout;
    }

    @GuardedBy("mProcLock")
    void setLastUsedTimeout(long lastUsedTimeout) {
        mLastUsedTimeout = lastUsedTimeout;
    }

    @GuardedBy("mProcLock")
    void setPendingFreeze(boolean freeze) {
        mPendingFreeze = freeze;
    }

    @GuardedBy("mProcLock")
    boolean isPendingFreeze() {
        return mPendingFreeze;
    }

    @GuardedBy("mProcLock")
    Object getPendingWritebackToken() {
        return mPendingWritebackToken;
    }

    @GuardedBy("mProcLock")
    void setPendingWritebackToken(Object token) {
        mPendingWritebackToken = token;
    }

    void addFrozenProcessListener(Executor executor, FrozenProcessListener listener) {
        mFrozenProcessListeners.add(new Pair<Executor, FrozenProcessListener>(executor, listener));
    }

    void dispatchFrozenEvent() {
        mFrozenProcessListeners.forEach((pair) -> {
            pair.first.execute(() -> pair.second.onProcessFrozen(mApp.mPid));
        });
    }

    void dispatchUnfrozenEvent() {
        mFrozenProcessListeners.forEach((pair) -> {
            pair.first.execute(() -> pair.second.onProcessUnfrozen(mApp.mPid));
        });
    }

    ProcessCachedOptimizerRecord(ProcessRecord app) {
        mApp = app;
        mProcLock = app.mService.mProcLock;
    }

    void init(long nowUptime) {
        mFreezeUnfreezeTime = nowUptime;
    }

    @GuardedBy("mProcLock")
    @NeverCompile
    void dump(@NonNull IndentingPrintWriter pw, long nowUptime) {
        pw.print("lastCompactTime", mLastCompactTime);
        pw.print("lastCompactProfile",
                CachedAppOptimizer.compactProfileToString(mLastCompactProfile)).println();
        pw.print("hasPendingCompaction", mPendingCompact).println();
        pw.print("isPendingFreeze", mPendingFreeze);
        pw.print(IS_FROZEN, isFrozen());
        pw.print("freezeState", mFreezeState);
        pw.print("pendingUnfreeze", mPendingUnfreeze).println();
        pw.print("earliestFreezableTimeMs=");
        TimeUtils.formatDuration(mEarliestFreezableTimeMillis, nowUptime, pw);
        if (!mFrozenProcessListeners.isEmpty()) {
            pw.print(" mFrozenProcessListeners=");
            mFrozenProcessListeners.forEach((pair) -> pw.print(pair.second + ", "));
        }
        pw.println();
    }
}
