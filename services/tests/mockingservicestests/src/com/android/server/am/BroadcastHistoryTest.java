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

package com.android.server.am;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import android.app.ActivityManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.util.Pair;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.util.FrameworkStatsLog;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnitRunner;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;

/**
 * Tests for {@link BroadcastHistory}.
 */
@SmallTest
@RunWith(MockitoJUnitRunner.class)
public class BroadcastHistoryTest extends BaseBroadcastQueueTest {
    private static final String TAG = "BroadcastHistoryTest";

    private static final String TEST_ACTION = "com.example.action";
    private static final String TEST_ACTION1 = "com.example.action_1";
    private static final String TEST_ACTION2 = "com.example.action_2";

    private static final int EXCESSIVE_PENDING_BROADCASTS_PER_SENDER_PROCESS = 3;

    private BroadcastHistory mBroadcastHistory;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        mConstants.EXCESSIVE_PENDING_BROADCASTS_PER_SENDER_PROCESS =
                EXCESSIVE_PENDING_BROADCASTS_PER_SENDER_PROCESS;
        mBroadcastHistory = new BroadcastHistory(mConstants);
    }

    @Override
    public String getTag() {
        return TAG;
    }

    private BroadcastRecord createBroadcastRecord(String callerPackage,
            String action, long enqueueTime) {
        return createBroadcastRecord(callerPackage, callerPackage, action, enqueueTime);
    }

    private BroadcastRecord createBroadcastRecord(String callerPackage,
            String callerProcess, String action, long enqueueTime) {
        return createBroadcastRecord(callerPackage, callerProcess, action, enqueueTime,
                ActivityManager.PROCESS_STATE_UNKNOWN);
    }

    private BroadcastRecord createBroadcastRecord(String callerPackage,
            String callerProcess, String action, long enqueueTime, int callerAppProcState) {
        final ProcessRecord callerApp = makeProcessRecord(makeApplicationInfo(
                callerPackage, callerProcess, UserHandle.USER_SYSTEM));
        final BroadcastRecord br = new BroadcastRecordBuilder()
                .setIntentAction(action)
                .setCallerApp(callerApp)
                .setCallerPackage(callerPackage)
                .setCallingUid(callerApp.uid)
                .setCallerAppProcState(callerAppProcState)
                .build();
        br.enqueueTime = enqueueTime;
        return br;
    }

    @Test
    public void testGetPendingBroadcastCountForUid() {
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION1, 1000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION2, 2000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_RED, TEST_ACTION1, 3000));

        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(
                getUidForPackage(PACKAGE_GREEN))).isEqualTo(2);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(
                getUidForPackage(PACKAGE_RED))).isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(
                getUidForPackage(PACKAGE_BLUE))).isEqualTo(0);
    }

    @Test
    public void testGetPendingBroadcastCountForSenderProcess() {
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION1, 1000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION2, 2000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_RED, TEST_ACTION2, 3000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_RED, PROCESS_GREEN, TEST_ACTION1, 4000));

        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN)).isEqualTo(2);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_GREEN), PROCESS_RED)).isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_GREEN), PROCESS_BLUE)).isEqualTo(0);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_RED), PROCESS_GREEN)).isEqualTo(1);
    }

    @Test
    public void testGetPendingBroadcastCountSince() {
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION1, 1000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION2, 2000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION, 3000));
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_RED, TEST_ACTION, 3000));

        // Verify the pending broadcast count for green process.
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN, 500))
                .isEqualTo(3);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN, 1500))
                .isEqualTo(2);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN, 2500))
                .isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN, 3500))
                .isEqualTo(0);

        // Verify the pending broadcast count for red process.
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_RED, 500))
                .isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_RED, 1500))
                .isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_RED, 2500))
                .isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                getUidForPackage(PACKAGE_GREEN), PROCESS_RED, 3500))
                .isEqualTo(0);
    }

    @Test
    public void testAppendPendingBroadcastsSummaryForUid() {
        final int intentActionCounts = 10;
        final ArrayList<Pair<String, Integer>> broadcastCounts = new ArrayList();
        for (int i = 1; i <= intentActionCounts; i++) {
            broadcastCounts.add(Pair.create(TEST_ACTION + "_" + i, i));
        }

        for (int i = 0; i < broadcastCounts.size(); i++) {
            final String action = broadcastCounts.get(i).first;
            final int count = broadcastCounts.get(i).second;
            for (int j = 0; j < count; ++j) {
                mBroadcastHistory.onBroadcastEnqueuedLocked(createBroadcastRecord(
                        PACKAGE_GREEN, action, SystemClock.uptimeMillis()));
            }
        }

        final StringBuilder sb = new StringBuilder();
        mBroadcastHistory.appendPendingBroadcastsSummaryForUid(sb, getUidForPackage(PACKAGE_GREEN));
        final String summary = sb.toString();
        final int broadcastCountsSize = broadcastCounts.size();
        for (int i = 0; i < BroadcastHistory.TOP_N_INTENTS_TO_DUMP; i++) {
            // Since the actions with the highest count will be dumped, query the expected action
            // and the corresponding count from the end of the list.
            final String expectedAction = broadcastCounts.get(broadcastCountsSize - 1 - i).first;
            final int expectedCount = broadcastCounts.get(broadcastCountsSize - 1 - i).second;
            assertThat(summary).contains(expectedAction + ": " + expectedCount);
        }
    }

    @Test
    public void testNeverBroadcasted() {
        final int uid = getUidForPackage(PACKAGE_BLUE);

        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(uid))
                .isEqualTo(0);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(uid, PROCESS_GREEN))
                .isEqualTo(0);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcessSince(
                uid, PROCESS_GREEN, 0)).isEqualTo(0);
    }

    @Test
    public void testPendingCountGoesDownAfterFinished() {
        final BroadcastRecord record = createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN,
                TEST_ACTION, SystemClock.uptimeMillis());

        mBroadcastHistory.onBroadcastEnqueuedLocked(record);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(
                getUidForPackage(PACKAGE_GREEN)))
                .isEqualTo(1);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN))
                .isEqualTo(1);

        mBroadcastHistory.onBroadcastFinishedLocked(record);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderUid(
                getUidForPackage(PACKAGE_GREEN)))
                .isEqualTo(0);
        assertThat(mBroadcastHistory.getPendingBroadcastCountForSenderProcess(
                getUidForPackage(PACKAGE_GREEN), PROCESS_GREEN))
                .isEqualTo(0);
    }

    @Test
    public void testOnBroadcastEnqueued_callsLogger() {
        final int uid = getUidForPackage(PACKAGE_GREEN);
        final int procState = ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
        final int expectedProtoProcState = ActivityManager.processStateAmToProto(procState);

        // Enqueue broadcasts up to threshold (3)
        // 1st
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION, 1000, procState));
        // 2nd
        mBroadcastHistory.onBroadcastEnqueuedLocked(
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION, 2000, procState));

        // Verify atom is not logged yet (count is 2, threshold is 3)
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

        // 3rd - matches threshold, should log to atom
        final BroadcastRecord r3 =
                createBroadcastRecord(PACKAGE_GREEN, PROCESS_GREEN, TEST_ACTION, 3000, procState);
        mBroadcastHistory.onBroadcastEnqueuedLocked(r3);

        ExtendedMockito.verify(
                () ->
                        FrameworkStatsLog.write(
                                FrameworkStatsLog.PENDING_BROADCAST_UPDATED,
                                uid,
                                expectedProtoProcState,
                                3L,
                                r3.callingPid,
                                PROCESS_GREEN),
                times(1));
    }

    @Test
    public void testSelfBroadcastHistory_Wrapping() {
        mConstants.MAX_SELF_BROADCAST_HISTORY = 4;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 1000);
        final BroadcastRecord r2 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 2000);
        final BroadcastRecord r3 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 3000);
        final BroadcastRecord r4 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 4000);
        final BroadcastRecord r5 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 5000);

        history.addSelfBroadcastToHistoryLocked(r1);
        history.addSelfBroadcastToHistoryLocked(r2);
        history.addSelfBroadcastToHistoryLocked(r3);
        history.addSelfBroadcastToHistoryLocked(r4);

        assertThat(history.mSelfBroadcastHistory[0].enqueueTime).isEqualTo(1000);
        assertThat(history.mSelfBroadcastHistory[1].enqueueTime).isEqualTo(2000);
        assertThat(history.mSelfBroadcastHistory[2].enqueueTime).isEqualTo(3000);
        assertThat(history.mSelfBroadcastHistory[3].enqueueTime).isEqualTo(4000);

        history.addSelfBroadcastToHistoryLocked(r5);

        assertThat(history.mSelfBroadcastHistory[0].enqueueTime).isEqualTo(5000);
        assertThat(history.mSelfBroadcastHistory[1].enqueueTime).isEqualTo(2000);
        assertThat(history.mSelfBroadcastHistory[2].enqueueTime).isEqualTo(3000);
        assertThat(history.mSelfBroadcastHistory[3].enqueueTime).isEqualTo(4000);
    }

    @Test
    public void testBroadcastHistory_OverflowToSummaryHistory() {
        mConstants.MAX_HISTORY_COMPLETE_SIZE = 3;
        mConstants.MAX_HISTORY_SUMMARY_SIZE = 5;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_1", 1000);
        final BroadcastRecord r2 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_2", 2000);
        final BroadcastRecord r3 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_3", 3000);

        history.addBroadcastToHistoryLocked(r1);
        history.addBroadcastToHistoryLocked(r2);
        history.addBroadcastToHistoryLocked(r3);

        // Before overflow: complete history has 3, summary history has 0
        assertThat(history.mBroadcastSummaryHistory[0]).isNull();

        // 4th broadcast forces r1 to overflow into summary history
        final BroadcastRecord r4 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_4", 4000);
        history.addBroadcastToHistoryLocked(r4);

        assertThat(history.mBroadcastSummaryHistory[0]).isNotNull();
        assertThat(history.mBroadcastSummaryHistory[0].getAction()).isEqualTo(TEST_ACTION + "_1");
    }

    @Test
    public void testDumpLocked_summaryExceedsCompleteHistorySize() {
        mConstants.MAX_HISTORY_COMPLETE_SIZE = 3;
        mConstants.MAX_HISTORY_SUMMARY_SIZE = 10;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        // Add 8 broadcasts (3 stay in complete history, 5 overflow to summary history)
        for (int i = 0; i < 8; i++) {
            final BroadcastRecord r = createBroadcastRecord(
                    PACKAGE_GREEN, TEST_ACTION + "_" + i, i * 1000L);
            history.addBroadcastToHistoryLocked(r);
        }

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

        // Dump should not throw ArrayIndexOutOfBoundsException
        history.dumpLocked(pw, null, null, sdf, /* dumpAll= */ false);

        final String dump = sw.toString();
        assertThat(dump).contains("Historical broadcasts:");
        assertThat(dump).contains("Historical broadcasts summary:");
        // Complete history entries #0..#2
        assertThat(dump).contains("#0:");
        assertThat(dump).contains("#2:");
        // Summary history entries #3..#7
        assertThat(dump).contains("#3:");
        assertThat(dump).contains("#7:");
    }

    @Test
    public void testSelfBroadcastHistory_ZeroSize() {
        mConstants.MAX_SELF_BROADCAST_HISTORY = 0;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 1000);
        // Adding self broadcast to zero size history should not throw exception
        history.addSelfBroadcastToHistoryLocked(r1);

        // Dumping locked should also not throw or loop infinitely
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        history.dumpLocked(pw, null, null, sdf, true);
    }

    @Test
    public void testBroadcastHistory_ZeroSize() {
        mConstants.MAX_HISTORY_COMPLETE_SIZE = 0;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 1000);
        // Adding broadcast to zero size history should not throw exception
        history.addBroadcastToHistoryLocked(r1);

        // When complete history is 0, record should bypass complete history and
        // go directly to summary
        assertThat(history.mBroadcastSummaryHistory[0]).isNotNull();
        assertThat(history.mBroadcastSummaryHistory[0].getAction()).isEqualTo(TEST_ACTION);

        // Dumping locked should also not throw or loop infinitely
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        history.dumpLocked(pw, null, null, sdf, true);
    }

    @Test
    public void testSummaryHistory_ZeroSize() {
        mConstants.MAX_HISTORY_COMPLETE_SIZE = 1;
        mConstants.MAX_HISTORY_SUMMARY_SIZE = 0;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_1", 1000);
        final BroadcastRecord r2 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION + "_2", 2000);
        history.addBroadcastToHistoryLocked(r1);
        // Second broadcast triggers overflow into summary history which is size 0
        history.addBroadcastToHistoryLocked(r2);

        // Dumping locked should also not throw or loop infinitely
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        history.dumpLocked(pw, null, null, sdf, true);
    }

    @Test
    public void testBroadcastHistory_BothCompleteAndSummaryZeroSize() {
        mConstants.MAX_HISTORY_COMPLETE_SIZE = 0;
        mConstants.MAX_HISTORY_SUMMARY_SIZE = 0;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        final BroadcastRecord r1 = createBroadcastRecord(PACKAGE_GREEN, TEST_ACTION, 1000);
        // Adding broadcast when both complete and summary history are zero size
        // should not throw exception
        history.addBroadcastToHistoryLocked(r1);

        // Dumping locked should also not throw or loop infinitely
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);
        final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        history.dumpLocked(pw, null, null, sdf, true);
    }

    @Test
    public void testBroadcastHistory_NegativeSizeClampedToZero() {
        // Verify clamping when fields are modified directly on BroadcastConstants
        mConstants.MAX_HISTORY_COMPLETE_SIZE = -5;
        mConstants.MAX_HISTORY_SUMMARY_SIZE = -10;
        mConstants.MAX_SELF_BROADCAST_HISTORY = -1;
        final BroadcastHistory history = new BroadcastHistory(mConstants);

        assertThat(history.mBroadcastHistory.length).isEqualTo(0);
        assertThat(history.mBroadcastSummaryHistory.length).isEqualTo(0);
        assertThat(history.mSelfBroadcastHistory.length).isEqualTo(0);

        // Verify clamping when values are updated via DeviceConfig properties in BroadcastConstants
        final DeviceConfig.Properties properties = new DeviceConfig.Properties.Builder(
                DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT)
                .setInt(BroadcastConstants.KEY_MAX_HISTORY_COMPLETE_SIZE, -5)
                .setInt(BroadcastConstants.KEY_MAX_SELF_BROADCAST_HISTORY, -10)
                .setInt(BroadcastConstants.KEY_MAX_HISTORY_SUMMARY_SIZE, -1)
                .build();
        mConstants.updateDeviceConfigConstants(properties);

        assertThat(mConstants.MAX_HISTORY_COMPLETE_SIZE).isEqualTo(0);
        assertThat(mConstants.MAX_SELF_BROADCAST_HISTORY).isEqualTo(0);
        assertThat(mConstants.MAX_HISTORY_SUMMARY_SIZE).isEqualTo(0);
    }
}
