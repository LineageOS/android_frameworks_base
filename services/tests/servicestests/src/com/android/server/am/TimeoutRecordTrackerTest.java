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

import static junit.framework.Assert.assertTrue;

import static org.junit.Assert.assertEquals;

import android.app.AnrTypes;

import com.android.internal.os.TimeoutRecord;
import com.android.internal.os.TimeoutRecordTracker;

import org.junit.Test;

import java.util.Iterator;

/**
 * Build/Install/Run:
 *  atest FrameworksServicesTests:TimeoutRecordTrackerTest
 */
public class TimeoutRecordTrackerTest {
    @Test
    public void testRecordsCappedAtMaxValue() {
        TimeoutRecordTracker timeoutRecordTracker = new TimeoutRecordTracker();
        for (int i = 1; i <= TimeoutRecordTracker.MAX_RECORDS + 10; i++) {
            timeoutRecordTracker.getOrCreateTimeoutRecord(i,
                    AnrTypes.ANR_TYPE_JOB_SERVICE_START, i + 100);
        }

        assertEquals(
                TimeoutRecordTracker.MAX_RECORDS, timeoutRecordTracker.mTimeoutRecordMap.size());
        // The first 10 records should have been removed.
        // The first remaining record should be the one with index 11 (uptime 111).
        assertEquals(111,
                timeoutRecordTracker.mTimeoutRecordMap.pollFirstEntry()
                        .getValue().getEndUptimeMillis());
    }

    @Test
    public void testRecordsOrderedFIFO() {
        TimeoutRecordTracker timeoutRecordTracker = new TimeoutRecordTracker();
        timeoutRecordTracker.getOrCreateTimeoutRecord(TimeoutRecord.NO_ORIGINATION_ID,
                AnrTypes.ANR_TYPE_JOB_SERVICE_START, 200);
        timeoutRecordTracker.getOrCreateTimeoutRecord(1,
                AnrTypes.ANR_TYPE_JOB_SERVICE_START, 100);
        timeoutRecordTracker.getOrCreateTimeoutRecord(2,
                AnrTypes.ANR_TYPE_JOB_SERVICE_START, 300);

        assertEquals(3, timeoutRecordTracker.mTimeoutRecordMap.size());
        Iterator<TimeoutRecord> it = timeoutRecordTracker.mTimeoutRecordMap.values().iterator();
        // Make sure the ID is generated if no origination id is provided.
        assertTrue(TimeoutRecord.NO_ORIGINATION_ID != it.next().getOriginationId());
        assertEquals(1, it.next().getOriginationId());
        assertEquals(2, it.next().getOriginationId());
    }

    @Test
    public void testRetrieveSameRecordWithSameOriginationId() {
        TimeoutRecordTracker timeoutRecordTracker = new TimeoutRecordTracker();
        TimeoutRecord record1 = timeoutRecordTracker.getOrCreateTimeoutRecord(10,
                AnrTypes.ANR_TYPE_APPLICATION_START, 200);
        timeoutRecordTracker.getOrCreateTimeoutRecord(5,
                AnrTypes.ANR_TYPE_APP_TRIGGERED, 100);
        timeoutRecordTracker.getOrCreateTimeoutRecord(20,
                AnrTypes.ANR_TYPE_INPUT_DISPATCH_NO_FOCUSED_WINDOW, 300);

        // Verify that an existing record is retrieved instead of a new one created.
        assertEquals(record1, timeoutRecordTracker.getOrCreateTimeoutRecord(10,
                AnrTypes.ANR_TYPE_JOB_SERVICE_START, 0));
        assertEquals(3, timeoutRecordTracker.mTimeoutRecordMap.size());
    }
}
