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

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import android.app.ActivityManager;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.util.FrameworkStatsLog;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnitRunner;

/** Tests for {@link ExcessivePendingBroadcastLogger}. */
@SmallTest
@RunWith(MockitoJUnitRunner.class)
public class ExcessivePendingBroadcastLoggerTest extends BaseBroadcastQueueTest {
    private static final String TAG = "ExcessivePendingBroadcastLoggerTest";

    private static final int UID = 10001;
    private static final int PROC_STATE =
            ActivityManager.processStateAmToProto(
                    ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND);
    private static final int PID = 1234;
    private static final String PROC_NAME = "com.example.app";

    @Before
    public void setUp() throws Exception {
        super.setUp();
    }

    @Override
    public String getTag() {
        return TAG;
    }

    @Test
    public void testOnPendingBroadcastCountUpdated_logsAtThresholdAndMultiplesOfSampleInterval() {
        final int threshold = 11;

        // Count 10 (below threshold) - should NOT write to atom
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID, PROC_STATE, 10, PID, PROC_NAME, threshold, 1);
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                eq(FrameworkStatsLog.PENDING_BROADCAST_UPDATED),
                                anyInt(),
                                anyInt(),
                                anyLong(),
                                anyInt(),
                                anyString()),
                times(0));

        // Count 11 (exactly threshold) - should write to atom
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID, PROC_STATE, 11, PID, PROC_NAME, threshold, 1);
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                FrameworkStatsLog.PENDING_BROADCAST_UPDATED,
                                UID,
                                PROC_STATE,
                                11L,
                                PID,
                                PROC_NAME),
                times(1));

        // Count 15 (above threshold, not multiple of interval) - should NOT write to atom
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID, PROC_STATE, 15, PID,PROC_NAME, threshold, 1);
        // Total writes should still be 1
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                eq(FrameworkStatsLog.PENDING_BROADCAST_UPDATED),
                                anyInt(),
                                anyInt(),
                                anyLong(),
                                anyInt(),
                                anyString()),
                times(1));

        // Count 21 (threshold + SAMPLE_INTERVAL) - should write to atom again
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID,PROC_STATE, 21, PID,PROC_NAME, threshold, 1);
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                FrameworkStatsLog.PENDING_BROADCAST_UPDATED,
                                UID,
                                PROC_STATE,
                                21L,
                                PID,
                                PROC_NAME),
                times(1));

        // Total writes to atom should be 2 now
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                eq(FrameworkStatsLog.PENDING_BROADCAST_UPDATED),
                                anyInt(),
                                anyInt(),
                                anyLong(),
                                anyInt(),
                                anyString()),
                times(2));
    }

    @Test
    public void testOnPendingBroadcastCountUpdated_doesNotLogWhenCountIsZero() {

        // Count 0, threshold 0 - should NOT write to atom even though (0 - 0) % 10 == 0
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID, PROC_STATE, 0, PID, PROC_NAME, 0, 1);
        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                eq(FrameworkStatsLog.PENDING_BROADCAST_UPDATED),
                                anyInt(),
                                anyInt(),
                                anyLong(),
                                anyInt(),
                                anyString()),
                never());
    }

    @Test
    public void testOnPendingBroadcastCountUpdated_doesNotLogWhenDeltaIsZeroOrNegative() {
        final int threshold = 10;

        // Count 10 (at threshold), delta 0 - should NOT write to atom
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID,PROC_STATE, 10, PID, PROC_NAME, threshold, 0);

        // Count 10 (at threshold), delta -1 - should NOT write to atom
        ExcessivePendingBroadcastLogger.onPendingBroadcastCountUpdated(
                UID, PROC_STATE, 10, PID, PROC_NAME, threshold, -1);

        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                eq(FrameworkStatsLog.PENDING_BROADCAST_UPDATED),
                                anyInt(),
                                anyInt(),
                                anyLong(),
                                anyInt(),
                                anyString()),
                never());
    }
}
