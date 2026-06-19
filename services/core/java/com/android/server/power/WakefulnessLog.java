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

package com.android.server.power;

import static android.os.PowerManagerInternal.WAKEFULNESS_ASLEEP;
import static android.os.PowerManagerInternal.WAKEFULNESS_AWAKE;
import static android.os.PowerManagerInternal.WAKEFULNESS_DOZING;
import static android.os.PowerManagerInternal.WAKEFULNESS_DREAMING;

import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TimeUtils;

import com.android.internal.util.RingBuffer;

import java.io.PrintWriter;
import java.util.Date;

/**
 * Simple Log for device wakefulness change events.
 *
 * <p>The change events and reason are saved in-memory in a pre-allocated {@link RingBuffer}.
 */
final class WakefulnessLog {
    private static final String TAG = "PowerManagerService.WakefulnessLog";

    /** Max number of records to keep in memory. */
    private static final int BUFFER_SIZE = 100;

    private final RingBuffer<DumpRecord> mRecords = new RingBuffer<>(
            () -> new DumpRecord(System.currentTimeMillis(), WAKEFULNESS_AWAKE,
                    SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_UNKNOWN),
            DumpRecord[]::new, BUFFER_SIZE);

    void recordChange(int wakefulness, long eventUptime, int reason) {
        long timestamp = System.currentTimeMillis();
        mRecords.append(new DumpRecord(timestamp, wakefulness, eventUptime, reason));
    }

    void dump(PrintWriter pw) {
        DumpRecord[] records = mRecords.toArray();
        for (DumpRecord record : records) {
            pw.println(record.toString());
        }
    }

    /** Record of the device wakefulness state change with timestamp. */
    private record DumpRecord(long timestamp, int wakefulness, long eventUptime, int reason) {

        private String label() {
            return switch (wakefulness) {
                case WAKEFULNESS_ASLEEP -> "SLEEP";
                case WAKEFULNESS_AWAKE -> "WAKE";
                case WAKEFULNESS_DOZING -> "DOZE";
                case WAKEFULNESS_DREAMING -> "DREAM";
                default -> "UNKNOWN(" + wakefulness + ")";
            };
        }

        private String reasonToString() {
            return switch (wakefulness) {
                case WAKEFULNESS_AWAKE -> PowerManager.wakeReasonToString(reason);
                case WAKEFULNESS_ASLEEP, WAKEFULNESS_DOZING ->
                        PowerManager.sleepReasonToString(reason);
                default -> "";
            };
        }

        @Override
        public String toString() {
            return TextUtils.formatSimple("  %s %6s eventTime=%s reason=%s",
                    TimeUtils.sDumpDateFormat.format(new Date(timestamp)), label(),
                    TimeUtils.formatUptime(eventUptime), reasonToString());
        }
    }
}
