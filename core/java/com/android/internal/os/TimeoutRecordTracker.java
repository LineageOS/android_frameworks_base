/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.internal.os;

import android.annotation.NonNull;
import android.app.AnrTypes;

import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * This class tracks ANRs which may be produced from independent systems. It maintains a fixed set
 * of {@link TimeoutRecord} which are kept for tracking and diagnostics purposes.
 *
 * @hide
 */
public final class TimeoutRecordTracker {
    public static final int MAX_RECORDS = 30;

    private final Object mLock = new Object();

    @VisibleForTesting
    public final LinkedHashMap<Integer, TimeoutRecord> mTimeoutRecordMap =
            new LinkedHashMap<Integer, TimeoutRecord>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Integer, TimeoutRecord> eldest) {
                    // Trim out records before adding more. The goal is to create an upper
                    // bound of records
                    return size() > MAX_RECORDS;
                }
            };

    /**
     * Retrieve an existing TimeoutRecord or create a new one is none is found and track it.
     *
     * @param originationId ID used to retrieve the record, if no record is found or if
     *                      {@link TimeoutRecord#NO_ORIGINATION_ID} is used, a new random ID
     *                      will be computed and assigned to the returned TimeoutRecord and
     *                      this this will be used to retrieve the record after its creation.
     *                      Note: It is encouraged that any new caller avoids defining their own
     *                      ids and instead generates a new ID to avoid the risk of collision with
     *                      existing records.
     * @param anrType Only if record is not found, it will set this ANR type for the created record.
     * @param endingAtUptimeMs Only if record is not found, it will set the time when the timeout
     *                         is expected to occur.
     * @return Retrieved or created timeout record.
     */
    public TimeoutRecord getOrCreateTimeoutRecord(int originationId,
            @AnrTypes.AnrType int anrType, long endingAtUptimeMs) {
        TimeoutRecord timeoutRecord;
        synchronized (mLock) {
            if (originationId == TimeoutRecord.NO_ORIGINATION_ID) {
                // Make sure that we generate a different id from NO_ORIGINATION_ID.
                while (originationId == TimeoutRecord.NO_ORIGINATION_ID
                        || mTimeoutRecordMap.containsKey(originationId)) {
                    originationId = ThreadLocalRandom.current()
                                        .nextInt(Integer.MIN_VALUE, Integer.MAX_VALUE);
                }
            } else if (mTimeoutRecordMap.containsKey(originationId)) {
                return mTimeoutRecordMap.get(originationId);
            }

            // If the timeout record was not created during warning, create it now.
            timeoutRecord = TimeoutRecord.forAnrType("", anrType, endingAtUptimeMs);
            timeoutRecord.setOriginationId(originationId);
            mTimeoutRecordMap.put(originationId, timeoutRecord);
        }
        return timeoutRecord;
    }

    /**
     * Dump the records.
     */
    public void dump(@NonNull PrintWriter pw) {
        synchronized (mLock) {
            for (TimeoutRecord record : mTimeoutRecordMap.values()) {
                record.dump(pw);
            }
        }
    }
}
