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

package com.android.server.stats.binder;

import static com.android.server.stats.binder.BinderStatsConsumerService.AGGREGATION_WINDOW_MS;

import android.annotation.NonNull;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.stats.binder.BinderStatsConsumerService.AidlTargetStats;
import com.android.server.stats.binder.BinderStatsConsumerService.BinderStatsKey;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * 5-minute sliding window buffer tracking the Top 8 Binder Spam calls.
 * Uses a fixed-size array ({@code SpamRecord[8]}) with primitive circular buffers
 * ({@code int[5]} for calls, {@code byte[5]} for seconds125/250) for zero heap allocation.
 *
 * <pre>
 *   Row  | AIDL Method Key      | Circular Minute Slots [0..4] |  5-Minute Totals
 *        |                      | slot0  slot1  slot2  slot3   | calls  mSec125  mSec250
 *   ----------------------------------------------------------------------------------
 *    0   | IFoo#methodA         | [ 10 |  15  | *25* |   5   ] |   55       8       3
 *                                          ^ mCurrentWindowSlot (advances every 60s)
 * </pre>
 */
class BinderSpamRecordsBuffer {
    private static final int SPAM_WINDOW_MINUTES = 5;
    private static final int TOP_SPAM_SIZE = 8;

    private final Object mLock = new Object();
    @GuardedBy("mLock") private final SpamRecord[] mRecords = new SpamRecord[TOP_SPAM_SIZE];
    @GuardedBy("mLock") private long mLastMinuteEpochMillis = 0;
    @GuardedBy("mLock") private int mCurrentWindowSlot = 0;

    BinderSpamRecordsBuffer() {
        for (int i = 0; i < TOP_SPAM_SIZE; i++) {
            mRecords[i] = new SpamRecord();
        }
    }

    void recordSpamEntry(
            @NonNull BinderStatsKey key, @NonNull AidlTargetStats stats, long nowMillis) {
        synchronized (mLock) {
            advanceEpochLocked(nowMillis);
            SpamRecord target = null;
            SpamRecord lowest = mRecords[0];
            for (SpamRecord r : mRecords) {
                if (key.equals(r.mKey)) {
                    r.add(mCurrentWindowSlot, stats);
                    return;
                }
                if (r.mKey == null && target == null) {
                    target = r;
                }
                if (r.isLowerThan(lowest.mTotalSec125, lowest.mTotalSec250)) {
                    lowest = r;
                }
            }
            if (target == null
                    && lowest.isLowerThan(
                            stats.mSecondsWithAtLeast125Calls, stats.mSecondsWithAtLeast250Calls)) {
                target = lowest;
            }
            if (target != null) {
                target.reset(key, mCurrentWindowSlot, stats);
            }
        }
    }

    void dump(@NonNull PrintWriter pw) {
        pw.println("========================================================");
        pw.println("== Top 8 Binder Spam (Last 5 Minutes Matrix)");
        pw.println("========================================================");
        ArrayList<SpamRecord> list = new ArrayList<>();
        synchronized (mLock) {
            for (SpamRecord r : mRecords) {
                if (r.mKey != null) {
                    list.add(r);
                }
            }
        }
        list.sort((a, b) -> b.isLowerThan(a.mTotalSec125, a.mTotalSec250) ? -1 : 1);
        pw.println("  Client UID, Calling UID, Method, Sec>=125, Sec>=250");
        for (SpamRecord r : list) {
            pw.println("  " + r.mKey.clientUid() + ", " + r.mKey.callingUid() + ", "
                    + r.mKey.interfaceDescriptor() + "#" + r.mKey.aidlMethod() + ", "
                    + r.mTotalSec125 + ", " + r.mTotalSec250);
        }
        pw.println();
    }

    void reset() {
        synchronized (mLock) {
            for (SpamRecord r : mRecords) {
                if (r != null) {
                    r.mKey = null;
                }
            }
            mLastMinuteEpochMillis = 0;
            mCurrentWindowSlot = 0;
        }
    }

    @GuardedBy("mLock")
    private void advanceEpochLocked(long nowMillis) {
        if (mLastMinuteEpochMillis == 0) {
            mLastMinuteEpochMillis = nowMillis;
            return;
        }
        int steps = Math.min((int) ((nowMillis - mLastMinuteEpochMillis) / AGGREGATION_WINDOW_MS),
                SPAM_WINDOW_MINUTES);
        if (steps <= 0) {
            return;
        }
        mLastMinuteEpochMillis += ((long) steps) * AGGREGATION_WINDOW_MS;
        while (steps-- > 0) {
            mCurrentWindowSlot = (mCurrentWindowSlot + 1) % SPAM_WINDOW_MINUTES;
            for (SpamRecord r : mRecords) {
                if (r.mKey != null) {
                    r.clearSlot(mCurrentWindowSlot);
                }
            }
        }
    }

    @VisibleForTesting
    static final class SpamRecord {
        BinderStatsKey mKey;
        final byte[] mSec125 = new byte[SPAM_WINDOW_MINUTES];
        final byte[] mSec250 = new byte[SPAM_WINDOW_MINUTES];
        int mTotalSec125, mTotalSec250;

        private static byte saturateToByte(int value) {
            if (value < 0) {
                return 0;
            }
            if (value > Byte.MAX_VALUE) {
                return Byte.MAX_VALUE;
            }
            return (byte) value;
        }

        void add(int slot, @NonNull AidlTargetStats s) {
            int newSec125 = mSec125[slot] + s.mSecondsWithAtLeast125Calls;
            byte clampedSec125 = saturateToByte(newSec125);
            mTotalSec125 += (clampedSec125 - mSec125[slot]);
            mSec125[slot] = clampedSec125;

            int newSec250 = mSec250[slot] + s.mSecondsWithAtLeast250Calls;
            byte clampedSec250 = saturateToByte(newSec250);
            mTotalSec250 += (clampedSec250 - mSec250[slot]);
            mSec250[slot] = clampedSec250;
        }

        void clearSlot(int slot) {
            mTotalSec125 -= mSec125[slot];
            mSec125[slot] = 0;
            mTotalSec250 -= mSec250[slot];
            mSec250[slot] = 0;
            if (mTotalSec125 <= 0 && mTotalSec250 <= 0) {
                mKey = null;
            }
        }

        void reset(@NonNull BinderStatsKey k, int slot, @NonNull AidlTargetStats s) {
            mKey = k;
            Arrays.fill(mSec125, (byte) 0);
            Arrays.fill(mSec250, (byte) 0);
            byte clampedSec125 = saturateToByte(s.mSecondsWithAtLeast125Calls);
            mSec125[slot] = clampedSec125;
            mTotalSec125 = clampedSec125;
            byte clampedSec250 = saturateToByte(s.mSecondsWithAtLeast250Calls);
            mSec250[slot] = clampedSec250;
            mTotalSec250 = clampedSec250;
        }

        boolean isLowerThan(int s125, int s250) {
            if (mKey == null) {
                return true;
            }
            if (mTotalSec250 != s250) {
                return mTotalSec250 < s250;
            }
            return mTotalSec125 < s125;
        }
    }
}
