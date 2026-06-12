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

package com.android.server.am.compaction;

import android.app.ActivityManagerInternal;

import com.android.internal.util.FrameworkStatsLog;
import com.android.server.am.CachedAppOptimizer;
import com.android.server.am.Flags;
import com.android.server.am.psc.OomAdjuster;

import dalvik.annotation.optimization.NeverCompile;

import java.io.PrintWriter;
import java.util.Random;

public final class SingleCompactionStats {
    private static final float STATSD_SAMPLE_RATE = 0.1f;
    private static final Random mRandom = new Random();
    private final long[] mRssAfterCompaction;
    public @CachedAppOptimizer.CompactSource int mSourceType;
    public String mProcessName;
    /**
     * The process name used for stats logging.
     * To save space:
     * - Empty string if the process name is null or matches the package name.
     * - The suffix (e.g. ":isolated") if it starts with the package name.
     * - The full process name otherwise.
     */
    public final String mProcessNameForStats;
    public final int mUid;
    public final int mPid;
    public long mDeltaAnonRssKBs;
    public long mZramConsumedKBs;
    public long mAnonMemFreedKBs;
    public float mCpuTimeMillis;
    public long mOrigAnonRss;
    public int mProcState;
    public int mOomAdj;
    public @ActivityManagerInternal.OomAdjReason int mOomAdjReason;

    SingleCompactionStats(long[] rss, @CachedAppOptimizer.CompactSource int source,
            String processName, String packageName,
            long deltaAnonRss, long zramConsumed, long anonMemFreed, long origAnonRss,
            long cpuTimeMillis, int procState, int oomAdj,
            @ActivityManagerInternal.OomAdjReason int oomAdjReason, int uid, int pid) {
        mRssAfterCompaction = rss;
        mSourceType = source;
        mProcessName = processName;
        if (processName == null || processName.equals(packageName)) {
            mProcessNameForStats = "";
        } else if (packageName != null && processName.startsWith(packageName + ":")) {
            mProcessNameForStats = processName.substring(packageName.length());
        } else {
            mProcessNameForStats = processName;
        }
        mUid = uid;
        mPid = pid;
        mDeltaAnonRssKBs = deltaAnonRss;
        mZramConsumedKBs = zramConsumed;
        mAnonMemFreedKBs = anonMemFreed;
        mCpuTimeMillis = cpuTimeMillis;
        mOrigAnonRss = origAnonRss;
        mProcState = procState;
        mOomAdj = oomAdj;
        mOomAdjReason = oomAdjReason;
    }

    double getCompactEfficiency() { return mAnonMemFreedKBs / (double) mOrigAnonRss; }

    double getSwapEfficiency() { return mDeltaAnonRssKBs / (double) mOrigAnonRss; }

    double getCompactCost() {
        // mCpuTimeMillis / (anonMemFreedKBs/1024) and metric is in (ms/MB)
        return mCpuTimeMillis / (double) mAnonMemFreedKBs * 1024;
    }

    public long[] getRssAfterCompaction() {
        return mRssAfterCompaction;
    }

    @NeverCompile
    void dump(PrintWriter pw) {
        pw.println("    (" + mProcessName + ","
                + CachedAppOptimizer.compactSourceToString(mSourceType) + ","
                + mDeltaAnonRssKBs
                + "," + mZramConsumedKBs + "," + mAnonMemFreedKBs + ","
                + getSwapEfficiency() + "," + getCompactEfficiency()
                + "," + getCompactCost() + "," + mProcState + "," + mOomAdj + ","
                + OomAdjuster.oomAdjReasonToString(mOomAdjReason) + ")");
    }

    void sendStat() {
        if (mRandom.nextFloat() < STATSD_SAMPLE_RATE || Flags.unsampledCompactAtomLogging()) {
            FrameworkStatsLog.write(FrameworkStatsLog.APP_COMPACTED_V2, mUid, mProcState,
                    mOomAdj, mDeltaAnonRssKBs, mZramConsumedKBs, mCpuTimeMillis, mOrigAnonRss,
                    mOomAdjReason, mPid, mProcessNameForStats);
        }
    }
}