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

/**
 * 5-minute sliding window buffer tracking the Top 8 Binder Spam calls.
 * Uses a fixed-size array ({@code SpamRecord[8]}) with packed 64-bit primitive {@code long}
 * circular buffers (8 bits per minute slot) for zero heap allocations and 320B static space.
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
        pw.println("  Client UID, Calling UID, interfaceDescriptor#Method, Sec>=125, Sec>=250");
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
        long mPackedSec125;
        long mPackedSec250;
        int mTotalSec125, mTotalSec250;

        private static int getByte(long packed, int slot) {
            return (int) ((packed >> (slot * 8)) & 0xFFL);
        }

        private static long setByte(long packed, int slot, int value) {
            long mask = ~(0xFFL << (slot * 8));
            return (packed & mask) | (((long) (value & 0xFF)) << (slot * 8));
        }

        void add(int slot, @NonNull AidlTargetStats s) {
            int s125 = getByte(mPackedSec125, slot) + s.mSecondsWithAtLeast125Calls;
            mPackedSec125 = setByte(mPackedSec125, slot, s125);
            mTotalSec125 += s.mSecondsWithAtLeast125Calls;
            int s250 = getByte(mPackedSec250, slot) + s.mSecondsWithAtLeast250Calls;
            mPackedSec250 = setByte(mPackedSec250, slot, s250);
            mTotalSec250 += s.mSecondsWithAtLeast250Calls;
        }

        void clearSlot(int slot) {
            mTotalSec125 -= getByte(mPackedSec125, slot);
            mPackedSec125 = setByte(mPackedSec125, slot, 0);
            mTotalSec250 -= getByte(mPackedSec250, slot);
            mPackedSec250 = setByte(mPackedSec250, slot, 0);
            if (mTotalSec125 <= 0 && mTotalSec250 <= 0) {
                mKey = null;
            }
        }

        void reset(@NonNull BinderStatsKey k, int slot, @NonNull AidlTargetStats s) {
            mKey = k;
            mPackedSec125 = setByte(0L, slot, s.mSecondsWithAtLeast125Calls);
            mTotalSec125 = s.mSecondsWithAtLeast125Calls;
            mPackedSec250 = setByte(0L, slot, s.mSecondsWithAtLeast250Calls);
            mTotalSec250 = s.mSecondsWithAtLeast250Calls;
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
