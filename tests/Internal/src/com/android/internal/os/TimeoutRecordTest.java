/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AnrTypes;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for {@link TimeoutRecord}. */
@SmallTest
@Presubmit
@RunWith(JUnit4.class)
public class TimeoutRecordTest {
    @Test
    public void settersAndGetters_workCorrectly() {
        TimeoutRecord record = TimeoutRecord.forAnrType("Reason",
                AnrTypes.ANR_TYPE_BROADCAST_OF_INTENT,
                500);
        record.setAnrProcess("com.test.process", 1234);
        record.setWarningMs(100);
        record.setExpectedTimeoutMs(200);
        record.setRealTimeoutMs(300);
        record.setIsUserPerceptible(true);
        record.setOriginationId(5);

        assertEquals("com.test.process", record.getProcessName());
        assertEquals(1234, record.getPid());
        assertEquals(100, record.getWarningMs());
        assertEquals(200, record.getExpectedTimeoutMs());
        assertEquals(300, record.getRealTimeoutMs());
        assertEquals(500, record.getEndUptimeMillis());
        assertEquals(5, record.getOriginationId());
        assertEquals("Reason", record.getReason());
        assertEquals(AnrTypes.ANR_TYPE_BROADCAST_OF_INTENT, record.getAnrType());
        assertTrue(record.getIsUserPerceptible());
    }

    @Test
    public void generateAndAddAnrInfo_populatesAnrInfo() {
        TimeoutRecord record = TimeoutRecord.forAnrType("Reason", AnrTypes.ANR_TYPE_INPUT_DISPATCH,
                10);
        record.setRealTimeoutMs(500);
        record.setIsUserPerceptible(true);
        record.generateAndAddAnrInfo();

        android.app.ApplicationExitInfo.AnrInfo info = record.getAnrInfo();
        assertNotNull(info);
        assertEquals(record.getAnrId(), info.getAnrId());
        assertEquals(record.getRealTimeoutMs(), info.getTimeoutMillis());
        assertEquals(record.getAnrType(), info.getAnrType());
        assertTrue(info.isUserPerceptible());
    }

    @Test
    public void testErrorAndAnrIdsGeneratedOnCreate() {
        TimeoutRecord record = TimeoutRecord.endingAt(
                TimeoutRecord.TimeoutKind.INPUT_DISPATCH_NO_FOCUSED_WINDOW, "Reason", 10);
        assertNotNull(record.getErrorId());
        assertNotEquals(0, record.getAnrId());
    }
}
