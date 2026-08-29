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

package com.android.server.am;

import static com.android.server.am.ActivityManagerService.CLEANUP_EXITED_PROCESS_STATE_MSG;

import android.annotation.AnyThread;
import android.app.ActivityManager;
import android.os.Handler;
import android.os.SystemClock;
import android.util.TimeUtils;

import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Data structure that maintains active process states and caches recently exited
 * process states.
 *
 * <p><b>Thread-Safety & Concurrency Design:</b>
 * <ul>
 * <li><b>Container-level thread-safety:</b> Uses {@link ConcurrentHashMap} and
 * {@link AtomicInteger} for lock-free map access, atomic entry replacement, and cache tracking.</li>
 * <li><b>Instance-level synchronization:</b> Individual {@link ProcessStateInfo} instances use
 * internal monitor locks ({@code synchronized(this)} / {@code synchronized(info)}) for state
 * mutations and snapshot clones, guaranteeing consistent multi-field visibility without coarse
 * locking on the whole map.</li>
 * <li><b>Out-parameter snapshot reads:</b> The {@link #get(int, ProcessStateInfo)} method populates
 * a caller-provided holder via {@link ProcessStateInfo#clone(ProcessStateInfo)} under lock,
 * eliminating multi-getter read tearing and avoiding object allocations in high-frequency
 * iteration loops.</li>
 * <li><b>Lock-free cache expiration:</b> {@link #removeExpiredEntries()} and
 * {@link #trimOldestExitedEntryIfNeeded()} iterate lock-free over {@code volatile} lifecycle
 * fields and perform atomic CAS removals ({@code mMap.remove(pid, info)}) using reference
 * identity, ensuring concurrent PID reuse is never accidentally evicted.</li>
 * </ul>
 */
final class ProcessStateInfoMap {
    @VisibleForTesting
    static final long EXPIRED_CACHE_MILLIS = 5 * 60 * 1000L; // 5 minutes
    @VisibleForTesting
    static final int MAX_EXITED_ENTRIES = 1000;

    @VisibleForTesting
    protected long mExpiredCacheMillis = EXPIRED_CACHE_MILLIS;
    @VisibleForTesting
    protected int mMaxExitedEntries = MAX_EXITED_ENTRIES;

    private final ConcurrentHashMap<Integer, ProcessStateInfo> mMap =
            new ConcurrentHashMap<>();
    private final AtomicInteger mExitedCount = new AtomicInteger(0);
    private Handler mHandler;

    /**
     * Populates the provided {@code outInfo} with a consistent snapshot of the active
     * process state for the given process ID.
     *
     * @param pid The process ID.
     * @param outInfo The output object to populate.
     * @return {@code true} if an active process was found and populated, {@code false} otherwise.
     */
    @AnyThread
    public boolean get(int pid, ProcessStateInfo outInfo) {
        if (outInfo == null) {
            return false;
        }
        ProcessStateInfo info = mMap.get(pid);
        if (info == null) {
            return false;
        }
        return info.clone(outInfo);
    }

    /**
     * Puts the active process state info for the given process ID.
     *
     * <p>Overwrites any previous active or cached exited state for this PID.
     */
    @AnyThread
    public void put(int pid, ProcessStateInfo info) {
        ProcessStateInfo prev = mMap.put(pid, info);
        if (prev == null) {
            return;
        }
        synchronized (prev) {
            if (prev.mIsExited) {
                mExitedCount.decrementAndGet();
            }
        }
    }

    /**
     * Updates the process state and OOM adjustment for the given process ID if active.
     */
    @AnyThread
    public void updateProcState(int pid, int oomAdj, int procState,
            long lastProcStateChangeTime) {
        ProcessStateInfo info = mMap.get(pid);
        if (info == null) {
            return;
        }
        info.updateProcState(oomAdj, procState, lastProcStateChangeTime);
    }

    /**
     * Updates the foreground services state for the given process ID if active.
     */
    @AnyThread
    public void updateForegroundService(int pid, boolean hasForegroundServices) {
        ProcessStateInfo info = mMap.get(pid);
        if (info == null) {
            return;
        }
        info.updateForegroundService(hasForegroundServices);
    }

    /**
     * Removes the process state info for the given process ID.
     *
     * <p>Moves the state into the recently exited process states cache.
     */
    @AnyThread
    public void remove(int pid) {
        ProcessStateInfo info = mMap.get(pid);
        if (info == null) {
            return;
        }
        long expiry = SystemClock.elapsedRealtime() + mExpiredCacheMillis;
        if (!info.markExited(expiry)) {
            return;
        }
        mExitedCount.incrementAndGet();
        scheduleCleanupIfNeeded(mExpiredCacheMillis);
        trimOldestExitedEntryIfNeeded();
    }

    /**
     * Removes all expired entries from the process states map in a single pass,
     * and reschedules cleanup for the earliest remaining unexpired entry if needed.
     */
    @AnyThread
    public void removeExpiredEntries() {
        if (mExitedCount.get() == 0) {
            return;
        }

        long now = SystemClock.elapsedRealtime();
        long earliestRemainingExpiry = Long.MAX_VALUE;
        boolean hasRemainingExited = false;

        for (Map.Entry<Integer, ProcessStateInfo> entry : mMap.entrySet()) {
            ProcessStateInfo info = entry.getValue();
            if (info.mIsExited) {
                if (now >= info.mExpiryElapsedRealtime) {
                    if (mMap.remove(entry.getKey(), info)) {
                        mExitedCount.decrementAndGet();
                    }
                } else {
                    hasRemainingExited = true;
                    if (info.mExpiryElapsedRealtime < earliestRemainingExpiry) {
                        earliestRemainingExpiry = info.mExpiryElapsedRealtime;
                    }
                }
            }
        }

        if (hasRemainingExited && earliestRemainingExpiry != Long.MAX_VALUE) {
            long delay = Math.max(0L, earliestRemainingExpiry - now);
            scheduleCleanupIfNeeded(delay);
        } else if (mExitedCount.get() > 0) {
            // Guarantee cleanup is scheduled for any concurrent exits missed during iteration
            scheduleCleanupIfNeeded(mExpiredCacheMillis);
        }
    }

    /**
     * Returns the process state for either an active process or a recently exited process.
     *
     * <p>First checks if the process is currently active or cached as recently exited matching
     * the given PID and UID that has not expired (within 5 minutes of exit).
     *
     * @param pid The process ID.
     * @param uid The expected user ID (UID) of the process.
     * @return The process state, or {@link ActivityManager#PROCESS_STATE_NONEXISTENT}
     *         if no active or valid cached exited process state is found for the PID and UID.
     */
    @AnyThread
    public int getProcessStateForActiveOrRecentlyExitedProcess(int pid, int uid) {
        ProcessStateInfo info = mMap.get(pid);
        if (info == null || info.mUid != uid) {
            return ActivityManager.PROCESS_STATE_NONEXISTENT;
        }
        synchronized (info) {
            if (info.mIsExited) {
                if (SystemClock.elapsedRealtime() >= info.mExpiryElapsedRealtime) {
                    if (mMap.remove(pid, info)) {
                        mExitedCount.decrementAndGet();
                    }
                    return ActivityManager.PROCESS_STATE_NONEXISTENT;
                }
            }
            return info.mProcState;
        }
    }

    /**
     * Dumps active and recently exited process states.
     */
    @AnyThread
    public void dump(PrintWriter pw, String prefix) {
        pw.print(prefix);
        pw.println("ProcessStateInfoMap:");
        String innerPrefix = prefix + "  ";
        long now = SystemClock.elapsedRealtime();
        int activeCount = 0;
        int exitedCount = 0;
        for (Map.Entry<Integer, ProcessStateInfo> entry : mMap.entrySet()) {
            int pid = entry.getKey();
            ProcessStateInfo info = entry.getValue();
            int uid;
            int adj;
            int procState;
            boolean hasFgs;
            boolean isExited;
            long expiry;
            synchronized (info) {
                uid = info.mUid;
                adj = info.mOomAdj;
                procState = info.mProcState;
                hasFgs = info.mHasForegroundServices;
                isExited = info.mIsExited;
                expiry = info.mExpiryElapsedRealtime;
            }
            pw.print(innerPrefix);
            pw.print("PID #");
            pw.print(pid);
            pw.print(": uid=");
            pw.print(uid);
            pw.print(" adj=");
            pw.print(adj);
            pw.print(" procState=");
            pw.print(ActivityManager.procStateToString(procState));
            pw.print(" hasFgs=");
            pw.print(hasFgs);
            if (isExited) {
                exitedCount++;
                long remainingMs = Math.max(0L, expiry - now);
                pw.print(" [EXITED, expires in ");
                TimeUtils.formatDuration(remainingMs, pw);
                pw.println("]");
            } else {
                activeCount++;
                pw.println(" [ACTIVE]");
            }
        }
        pw.print(innerPrefix);
        pw.print("Total: ");
        pw.print(activeCount);
        pw.print(" active, ");
        pw.print(exitedCount);
        pw.println(" recently exited");
    }

    void setHandler(Handler handler) {
        mHandler = handler;
    }

    @VisibleForTesting
    void setExpiredCacheMillisForTest(long expiredCacheMillis) {
        mExpiredCacheMillis = expiredCacheMillis;
    }

    @VisibleForTesting
    void setMaxExitedEntriesForTest(int maxExitedEntries) {
        mMaxExitedEntries = maxExitedEntries;
    }

    @VisibleForTesting
    boolean containsKeyForTest(int pid) {
        return mMap.containsKey(pid);
    }

    @VisibleForTesting
    int getExitedCountForTest() {
        return mExitedCount.get();
    }

    @VisibleForTesting
    ProcessStateInfo getForTest(int pid) {
        return mMap.get(pid);
    }

    private void scheduleCleanupIfNeeded(long delayMillis) {
        if (mHandler != null && !mHandler.hasMessages(CLEANUP_EXITED_PROCESS_STATE_MSG)) {
            mHandler.sendEmptyMessageDelayed(CLEANUP_EXITED_PROCESS_STATE_MSG, delayMillis);
        }
    }

    private void trimOldestExitedEntryIfNeeded() {
        while (mExitedCount.get() > mMaxExitedEntries) {
            int oldestPid = -1;
            ProcessStateInfo oldestInfo = null;
            long oldestExpiry = Long.MAX_VALUE;

            for (Map.Entry<Integer, ProcessStateInfo> entry : mMap.entrySet()) {
                ProcessStateInfo info = entry.getValue();
                if (info.mIsExited && info.mExpiryElapsedRealtime < oldestExpiry) {
                    oldestExpiry = info.mExpiryElapsedRealtime;
                    oldestPid = entry.getKey();
                    oldestInfo = info;
                }
            }

            if (oldestInfo == null || !mMap.remove(oldestPid, oldestInfo)) {
                break;
            }
            mExitedCount.decrementAndGet();
        }
    }

    /**
     * Data structure holding cached process state info for active and recently exited processes.
     *
     * <p><b>Concurrency & Design Choice:</b>
     * Uses an in-place mutable design to eliminate object allocation overhead during frequent
     * OOM-adj, process state recalculations, and process exit events in AMS:
     * <ul>
     * <li><b>Active Processes:</b> State fields ({@code mOomAdj}, {@code mProcState},
     * {@code mHasForegroundServices}, {@code mLastProcStateChangeTime}) are mutated in-place on
     * the active instance without allocating new objects. Mutations and reads synchronize directly
     * on the {@link ProcessStateInfo} instance ({@code synchronized(this)}), guaranteeing mutual
     * exclusion and preventing cross-field read tearing.</li>
     * <li><b>Exited Processes:</b> When a process exits ({@link #remove(int)}), {@link #markExited}
     * updates the existing instance in-place under its monitor lock with {@code mIsExited = true}
     * and a fixed expiration timestamp without allocating a new object.</li>
     * </ul>
     */
    static final class ProcessStateInfo {
        private int mUid;
        private int mOomAdj;
        private int mProcState;
        private boolean mHasForegroundServices;
        private long mLastProcStateChangeTime;
        private volatile boolean mIsExited;
        private volatile long mExpiryElapsedRealtime;

        ProcessStateInfo() {
            this(0, 0, 0, false, 0L);
        }

        ProcessStateInfo(int uid, int oomAdj, int procState, boolean hasForegroundServices,
                long lastProcStateChangeTime) {
            this(uid, oomAdj, procState, hasForegroundServices, lastProcStateChangeTime,
                    false /* isExited */, 0L /* expiryElapsedRealtime */);
        }

        @VisibleForTesting
        ProcessStateInfo(int uid, int oomAdj, int procState, boolean hasForegroundServices,
                long lastProcStateChangeTime, boolean isExited, long expiryElapsedRealtime) {
            mUid = uid;
            mOomAdj = oomAdj;
            mProcState = procState;
            mHasForegroundServices = hasForegroundServices;
            mLastProcStateChangeTime = lastProcStateChangeTime;
            mIsExited = isExited;
            mExpiryElapsedRealtime = expiryElapsedRealtime;
        }

        @AnyThread
        public int getUid() {
            return mUid;
        }

        @AnyThread
        public synchronized int getOomAdj() {
            return mOomAdj;
        }

        @AnyThread
        public synchronized int getProcState() {
            return mProcState;
        }

        @AnyThread
        public synchronized boolean hasForegroundServices() {
            return mHasForegroundServices;
        }

        @AnyThread
        public synchronized long getLastProcStateChangeTime() {
            return mLastProcStateChangeTime;
        }

        @AnyThread
        public boolean isExited() {
            return mIsExited;
        }

        @AnyThread
        public long getExpiryElapsedRealtime() {
            return mExpiryElapsedRealtime;
        }

        /**
         * Clones this active process state info into the provided {@code outInfo} under lock.
         *
         * @param outInfo The output object to receive the cloned state snapshot.
         * @return {@code true} if this info is active and successfully cloned,
         *         or {@code false} if {@code outInfo} is null or this info is marked exited.
         */
        boolean clone(ProcessStateInfo outInfo) {
            if (outInfo == null) {
                return false;
            }
            synchronized (this) {
                if (mIsExited) {
                    return false;
                }
                outInfo.mUid = mUid;
                outInfo.mOomAdj = mOomAdj;
                outInfo.mProcState = mProcState;
                outInfo.mHasForegroundServices = mHasForegroundServices;
                outInfo.mLastProcStateChangeTime = mLastProcStateChangeTime;
                outInfo.mIsExited = mIsExited;
                outInfo.mExpiryElapsedRealtime = mExpiryElapsedRealtime;
                return true;
            }
        }

        void updateProcState(int oomAdj, int procState, long lastProcStateChangeTime) {
            synchronized (this) {
                if (mIsExited) {
                    return;
                }
                mOomAdj = oomAdj;
                mProcState = procState;
                mLastProcStateChangeTime = lastProcStateChangeTime;
            }
        }

        void updateForegroundService(boolean hasForegroundServices) {
            synchronized (this) {
                if (mIsExited) {
                    return;
                }
                mHasForegroundServices = hasForegroundServices;
            }
        }

        /**
         * Marks this info as exited in-place with the given expiration time.
         *
         * @return {@code true} if successfully transitioned from active to exited,
         *         or {@code false} if the process was already marked exited.
         */
        boolean markExited(long expiryElapsedRealtime) {
            synchronized (this) {
                if (mIsExited) {
                    return false;
                }
                mExpiryElapsedRealtime = expiryElapsedRealtime;
                mIsExited = true;
                return true;
            }
        }
    }
}
