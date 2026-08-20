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

package com.android.server.stats.binder;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.times;

import android.os.Build;
import android.os.Process;
import android.os.binder.BinderCallsStats;
import android.os.binder.BinderSpamStats;
import android.os.binder.DroppedBinderStats;
import android.os.binder.SingleSecondBinderStats;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.StatsEvent;
import android.util.StatsEventTestUtils;
import android.util.StatsLog;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.os.AtomsProto;
import com.android.server.LocalServices;
import com.android.server.signalcollector.SignalCollectorManagerInternal;

import com.google.protobuf.InvalidProtocolBufferException;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Tests for {@link com.android.server.stats.binder.BinderStatsConsumerService}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public class BinderStatsConsumerServiceTest {
    private BinderStatsConsumerService mService;
    private static final int SPAM_STATS_ATOM_ID = 1064;
    private static final int CALL_STATS_ATOM_ID = 1090;
    private static final int STATS_METADATA_ATOM_ID = 1378;
    private static final long TEST_START_TIME = 100_000L;
    private static final long TEST_FLUSH_TIME = TEST_START_TIME + 60_001L;
    private static final int SHARDING_FACTOR = Build.IS_DEBUGGABLE ? 20 : 2000;

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this).mockStatic(StatsLog.class).build();

    @Captor ArgumentCaptor<StatsEvent> mStatsEventCaptor;
    @Mock SignalCollectorManagerInternal mSignalCollectorManagerInternal;

    @Before
    public void setUp() {
        mService = new BinderStatsConsumerService();
        mStatsEventCaptor = ArgumentCaptor.forClass(StatsEvent.class);
        LocalServices.addService(SignalCollectorManagerInternal.class,
                mSignalCollectorManagerInternal);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(SignalCollectorManagerInternal.class);
    }

    private void flushStats() throws Exception {
        mService.maybeFlushOldValues(TEST_FLUSH_TIME);
    }

    private StatsEvent buildBinderCallsStats(BinderCallsStats stat) {
        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(CALL_STATS_ATOM_ID);
        builder.writeLong(stat.clientUid);
        builder.writeLong(Process.myUid());
        builder.writeString(stat.interfaceDescriptor);
        builder.writeString(stat.aidlMethod);
        builder.writeLong(stat.callCount);
        builder.writeLong(stat.durationSumMicros);
        builder.writeLong(stat.secondsWithAtLeast10Calls);
        builder.writeLong(stat.secondsWithAtLeast50Calls);
        builder.writeLong(stat.callDurationSumSquaredMicros);
        builder.writeLong(stat.cpuTimeCount);
        builder.writeLong(stat.cpuTimeSumMicros);
        builder.writeLong(stat.cpuTimeSumSquaredMicros);
        builder.writeLong(/* secondsWithAtLeast125Calls= */ 0);
        builder.writeLong(/* secondsWithAtLeast250Calls= */ 0);
        builder.writeIntArray(new int[0]);
        builder.writeBoolean(/* isBlockingMainThread= */ false);
        builder.writeInt(/* clientProcessState= */ 0);
        builder.writeLong(/* parcelSizeSum = */ 0);
        builder.writeInt(/* parcelsWithAtLeast100KibData = */ 0);
        builder.writeInt(/* parcelSizeCount = */ 0);
        return builder.usePooledBuffer().build();
    }

    private StatsEvent buildBinderSpamStats(BinderSpamStats stat) {
        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(SPAM_STATS_ATOM_ID);
        builder.writeLong(stat.clientUid);
        builder.writeLong(Process.myUid());
        builder.writeString(stat.interfaceDescriptor);
        builder.writeString(stat.aidlMethod);
        builder.writeLong(stat.secondsWithAtLeast125Calls);
        builder.writeLong(stat.secondsWithAtLeast250Calls);
        return builder.usePooledBuffer().build();
    }

    private StatsEvent buildSingleSecondBinderCallsStats(
            SingleSecondBinderStats stat, int aggregationCount, int[] expectedHistogram) {
        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(CALL_STATS_ATOM_ID);
        builder.writeLong(stat.clientUid);
        builder.writeLong(Process.myUid());
        builder.writeString(stat.interfaceDescriptor);
        builder.writeString(stat.aidlMethod);
        builder.writeLong(stat.callCount * ((long) aggregationCount));
        builder.writeLong(stat.durationMicrosSum * ((long) aggregationCount));
        builder.writeLong(stat.durationCount >= 10 ? aggregationCount : 0);
        builder.writeLong(stat.durationCount >= 50 ? aggregationCount : 0);
        builder.writeLong(stat.durationMicrosSquaredSum * ((long) aggregationCount));
        builder.writeLong(stat.cpuTimeCount * ((long) aggregationCount));
        builder.writeLong(stat.cpuTimeMicrosSum * ((long) aggregationCount));
        builder.writeLong(stat.cpuTimeMicrosSquaredSum * ((long) aggregationCount));
        builder.writeLong(stat.callCount >= 125 ? aggregationCount : 0);
        builder.writeLong(stat.callCount >= 250 ? aggregationCount : 0);
        builder.writeIntArray(expectedHistogram);
        builder.writeBoolean(stat.isBlockingMainThread);
        builder.writeInt(stat.clientProcessState);
        builder.writeLong(stat.parcelSizeSum * ((long) aggregationCount));
        builder.writeInt(stat.parcelsWithOver100KibData * aggregationCount);
        builder.writeInt((int) (stat.parcelSizeCount * aggregationCount));
        return builder.usePooledBuffer().build();
    }

    private StatsEvent buildSingleSecondBinderSpamStats(
            SingleSecondBinderStats stat, int aggregationCount) {
        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(SPAM_STATS_ATOM_ID);
        builder.writeLong(stat.clientUid);
        builder.writeLong(Process.myUid());
        builder.writeString(stat.interfaceDescriptor);
        builder.writeString(stat.aidlMethod);
        builder.writeLong(stat.callCount >= 125 ? aggregationCount : 0);
        builder.writeLong(stat.callCount >= 250 ? aggregationCount : 0);
        return builder.usePooledBuffer().build();
    }

    private StatsEvent buildStatsMetadataEvent(int totalSeen, int totalReported, int queueFull,
            int bufferFull, int delayed, int overflow, int noSvc, int badData, int minBFull,
            int jvmErr, int reportFail, float scaledTimeMonitoredHrs) {
        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(STATS_METADATA_ATOM_ID);
        builder.writeInt(totalSeen);
        builder.writeInt(totalReported);
        builder.writeInt(queueFull);
        builder.writeInt(bufferFull);
        builder.writeInt(delayed);
        builder.writeInt(overflow);
        builder.writeInt(noSvc);
        builder.writeInt(badData);
        builder.writeInt(minBFull);
        builder.writeInt(jvmErr);
        builder.writeInt(reportFail);
        builder.writeFloat(scaledTimeMonitoredHrs);
        return builder.build();
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testReportSingleSecondGranularityStats_noHistogram() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[1];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationCount = 5;
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].durationBinIndices = new byte[0];

        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 10;

        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(STATS_METADATA_ATOM_ID);
        builder.writeInt(10); // totalSeen
        builder.writeInt(0); // totalReported
        builder.writeInt(0); // queueFull
        builder.writeInt(0); // bufferFull
        builder.writeInt(0); // delayed
        builder.writeInt(0); // overflow
        builder.writeInt(0); // noSvc
        builder.writeInt(10); // badData
        builder.writeInt(0); // minBFull
        builder.writeInt(0); // jvmErr
        builder.writeInt(0); // reportFail
        builder.writeFloat((float) TEST_FLUSH_TIME
                / (3_600_000L * SHARDING_FACTOR)); // scaled_time_monitored_hrs
        StatsEvent expectedEvent = builder.usePooledBuffer().build();
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, 0);
        flushStats();

        // 3. Verify results
        // Expect that there is no regular stat reported because durationBinIndices
        // doesn't have durationCount number of entries. Instead, it reports a dropped stat atom.
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(1));
        AtomsProto.Atom actualAtom =
                StatsEventTestUtils.convertToAtom(mStatsEventCaptor.getValue());
        assertEquals(expectedAtom, actualAtom);
    }

    @Test
    @RequiresFlagsDisabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testReportSingleSecondGranularityStats_noHistogram_flagDisabled() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[1];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationCount = 5;
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].durationBinIndices = new byte[0];
        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 10;

        StatsEvent expectedEvent = buildSingleSecondBinderCallsStats(stats[0], 1, new int[0]);
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(3));
        List<StatsEvent> actualEvents = mStatsEventCaptor.getAllValues();
        assertTrue(convertToAtoms(actualEvents).contains(expectedAtom));
    }

    @Test
    public void testReportSingleSecondGranularityStats_parcelAggregation() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[1];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].parcelSizeSum = 1024;
        stats[0].parcelSizeCount = 1;
        stats[0].parcelsWithOver100KibData = 0;
        stats[0].durationCount = 3;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats[0].durationBinIndices = new byte[] {1, 5, 10};
        }
        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 10;

        int[] expectedHistogram;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram = new int[100];
            expectedHistogram[1] = 2;
            expectedHistogram[5] = 2;
            expectedHistogram[10] = 2;
        } else {
            expectedHistogram = new int[0];
        }
        StatsEvent expectedEvent =
                buildSingleSecondBinderCallsStats(stats[0], 2, expectedHistogram);
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(3));
        assertTrue(convertToAtoms(mStatsEventCaptor.getAllValues()).contains(expectedAtom));
    }

    @Test
    public void testReportSingleSecondGranularityStats_aggregation() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[1];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].isBlockingMainThread = true;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].durationCount = 3;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats[0].durationBinIndices = new byte[] {1, 5, 10};
        }
        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 10;

        int[] expectedHistogram;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram = new int[100];
            expectedHistogram[1] = 3;
            expectedHistogram[5] = 3;
            expectedHistogram[10] = 3;
        } else {
            expectedHistogram = new int[0];
        }
        StatsEvent expectedEvent =
                buildSingleSecondBinderCallsStats(stats[0], 3, expectedHistogram);
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(3));
        assertTrue(convertToAtoms(mStatsEventCaptor.getAllValues()).contains(expectedAtom));
    }

    @Test
    public void testReportSingleSecondGranularityStats_multipleDifferentStats() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[2];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].isBlockingMainThread = true;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].durationCount = 3;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats[0].durationBinIndices = new byte[] {1, 2, 3};
        }
        stats[1] = new SingleSecondBinderStats();
        stats[1].clientUid = 1001;
        stats[1].isBlockingMainThread = false;
        stats[1].interfaceDescriptor = "com.example.IBar";
        stats[1].aidlMethod = "foo";
        stats[1].callCount = 20;
        stats[1].durationCount = 20;
        stats[1].durationMicrosSum = 200;
        stats[1].durationMicrosSquaredSum = 145;
        stats[1].cpuTimeCount = 8;
        stats[1].cpuTimeMicrosSum = 74;
        stats[1].cpuTimeMicrosSquaredSum = 932;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats[1].durationBinIndices = new byte[] {4, 5, 6, 7};
            stats[1].durationCount = stats[1].durationBinIndices.length;
        } else {
            stats[1].durationCount = 4;
        }

        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 30;

        int[] expectedHistogram1;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram1 = new int[100];
            expectedHistogram1[1] = 1;
            expectedHistogram1[2] = 1;
            expectedHistogram1[3] = 1;
        } else {
            expectedHistogram1 = new int[0];
        }
        int[] expectedHistogram2;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram2 = new int[100];
            expectedHistogram2[4] = 1;
            expectedHistogram2[5] = 1;
            expectedHistogram2[6] = 1;
            expectedHistogram2[7] = 1;
        } else {
            expectedHistogram2 = new int[0];
        }

        StatsEvent expectedEvent1 =
                buildSingleSecondBinderCallsStats(stats[0], 1, expectedHistogram1);
        StatsEvent expectedEvent2 =
                buildSingleSecondBinderCallsStats(stats[1], 1, expectedHistogram2);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(4));
        assertTrue("Missing expected atoms",
                convertToAtoms(mStatsEventCaptor.getAllValues())
                        .containsAll(convertToAtoms(expectedEvent1, expectedEvent2)));
    }

    @Test
    public void testReportSingleSecondGranularityStats_spam() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[1];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].isBlockingMainThread = true;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 150; // Should trigger >= 125 spam counter
        stats[0].durationMicrosSum = 100;
        stats[0].durationMicrosSquaredSum = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeMicrosSum = 50;
        stats[0].cpuTimeMicrosSquaredSum = 250;
        stats[0].durationCount = 3;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats[0].durationBinIndices = new byte[] {10, 20, 30};
        }

        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 150;

        int[] expectedHistogram;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram = new int[100];
            expectedHistogram[10] = 1;
            expectedHistogram[20] = 1;
            expectedHistogram[30] = 1;
        } else {
            expectedHistogram = new int[0];
        }
        StatsEvent expectedCallStatsEvent =
                buildSingleSecondBinderCallsStats(stats[0], 1, expectedHistogram);
        AtomsProto.Atom expectedCallStatsAtom =
                StatsEventTestUtils.convertToAtom(expectedCallStatsEvent);

        StatsEvent expectedSpamEvent = buildSingleSecondBinderSpamStats(stats[0], 1);
        AtomsProto.Atom expectedSpamAtom = StatsEventTestUtils.convertToAtom(expectedSpamEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        // Expecting 4 atoms: call stats, spam stats, and 2 metadata atoms
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(4));
        List<AtomsProto.Atom> actualAtoms = convertToAtoms(mStatsEventCaptor.getAllValues());
        assertTrue(actualAtoms.contains(expectedCallStatsAtom));
        assertTrue(actualAtoms.contains(expectedSpamAtom));
    }

    @Test
    public void testReportSingleSecondGranularityStats_timeBasedFlush() throws Exception {
        // 1. Setup inputs and expected values
        long startTime = 100_000L;
        SingleSecondBinderStats[] stats1 = new SingleSecondBinderStats[1];
        stats1[0] = new SingleSecondBinderStats();
        stats1[0].clientUid = 1000;
        stats1[0].isBlockingMainThread = true;
        stats1[0].interfaceDescriptor = "com.example.IFoo";
        stats1[0].aidlMethod = "bar";
        stats1[0].callCount = 10;
        stats1[0].durationCount = 10;
        stats1[0].durationMicrosSum = 100;
        stats1[0].durationMicrosSquaredSum = 112;
        stats1[0].cpuTimeCount = 5;
        stats1[0].cpuTimeMicrosSum = 50;
        stats1[0].cpuTimeMicrosSquaredSum = 250;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            stats1[0].durationBinIndices = new byte[] {40, 50};
            stats1[0].durationCount = stats1[0].durationBinIndices.length;
        } else {
            stats1[0].durationCount = 2;
        }
        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 10;

        SingleSecondBinderStats[] stats2 = new SingleSecondBinderStats[1];
        stats2[0] = new SingleSecondBinderStats();
        stats2[0].clientUid = 1001;
        stats2[0].isBlockingMainThread = false;
        stats2[0].interfaceDescriptor = "com.example.IBar";
        stats2[0].aidlMethod = "foo";
        stats2[0].callCount = 5;
        stats2[0].durationBinIndices = new byte[0];

        int[] expectedHistogram1;
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram1 = new int[100];
            expectedHistogram1[40] = 1;
            expectedHistogram1[50] = 1;
        } else {
            expectedHistogram1 = new int[0];
        }

        AtomsProto.Atom expectedEvent1Atom =
                StatsEventTestUtils.convertToAtom(
                        buildSingleSecondBinderCallsStats(stats1[0], 1, expectedHistogram1));
        AtomsProto.Atom expectedMetadataAtom =
                StatsEventTestUtils.convertToAtom(
                        buildStatsMetadataEvent(10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                                (float) startTime / (3_600_000L * SHARDING_FACTOR)));
        AtomsProto.Atom expectedMetadataEvent2Atom =
                StatsEventTestUtils.convertToAtom(
                        buildStatsMetadataEvent(5, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                                61_000.0f / (3_600_000L * SHARDING_FACTOR)));

        // 2. Execute CUJ
        // First report: creates the bucket at startTime
        mService.reportSecondGranularityStats(stats1, droppedStats, startTime);

        // Verify only metadata reporting.
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(1));

        // Second report (different client) at startTime + 61s: should trigger flush of the
        // first bucket
        droppedStats.totalSeenCount = 5;
        mService.reportSecondGranularityStats(stats2, droppedStats, startTime + 61_000);

        // 3. Verify results
        // Verify that the everything was reported (plus metadata)
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(3));
        List<StatsEvent> allCaptured = mStatsEventCaptor.getAllValues();
        AtomsProto.Atom actualMetadataAtom = StatsEventTestUtils.convertToAtom(allCaptured.get(0));
        List<AtomsProto.Atom> remainingActualAtoms = List.of(
                StatsEventTestUtils.convertToAtom(allCaptured.get(2)),
                StatsEventTestUtils.convertToAtom(allCaptured.get(3)));

        assertEquals(expectedMetadataAtom, actualMetadataAtom);
        assertTrue("Missing expected atoms",
                remainingActualAtoms.containsAll(
                        List.of(expectedEvent1Atom, expectedMetadataEvent2Atom)));
    }

    @Test
    public void testReportSingleSecondGranularityStats_differentProcessState() throws Exception {
        // 1. Setup inputs and expected values
        SingleSecondBinderStats[] stats = new SingleSecondBinderStats[2];
        stats[0] = new SingleSecondBinderStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].clientProcessState = 3; // ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE
        stats[0].callCount = 10;
        stats[0].durationCount = 1;
        stats[0].durationMicrosSum = 1;
        stats[0].durationMicrosSquaredSum = 1;
        stats[0].cpuTimeCount = 1;
        stats[0].cpuTimeMicrosSum = 1;
        stats[0].cpuTimeMicrosSquaredSum = 1;
        stats[0].durationBinIndices = new byte[1];
        stats[0].durationBinIndices[0] = 0;

        stats[1] = new SingleSecondBinderStats();
        stats[1].clientUid = 1000;
        stats[1].interfaceDescriptor = "com.example.IFoo";
        stats[1].aidlMethod = "bar";
        stats[1].clientProcessState = 4; // ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE
        stats[1].callCount = 1;
        stats[1].durationCount = 1;
        stats[1].durationMicrosSum = 1;
        stats[1].durationMicrosSquaredSum = 1;
        stats[1].cpuTimeCount = 1;
        stats[1].cpuTimeMicrosSum = 1;
        stats[1].cpuTimeMicrosSquaredSum = 932;
        stats[1].durationBinIndices = new byte[1];
        stats[1].durationBinIndices[0] = 0;

        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 11;

        int[] expectedHistogram = new int[0];
        if (android.os.binder.flags.Flags.binderStatsV3()) {
            expectedHistogram = new int[100];
            expectedHistogram[0] = 1;
        }

        StatsEvent expectedEvent1 =
                buildSingleSecondBinderCallsStats(stats[0], 1, expectedHistogram);
        StatsEvent expectedEvent2 =
                buildSingleSecondBinderCallsStats(stats[1], 1, expectedHistogram);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(stats, droppedStats, TEST_START_TIME);
        flushStats();

        // 3. Verify results
        // Expecting 2 atoms because process states are different, plus 2 metadata atoms.
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(4));
        assertTrue("Missing expected atoms",
                convertToAtoms(mStatsEventCaptor.getAllValues())
                        .containsAll(convertToAtoms(expectedEvent1, expectedEvent2)));
    }

    @Test
    public void testReportCallStats() throws InvalidProtocolBufferException {
        // 1. Setup inputs and expected values
        BinderCallsStats[] stats = new BinderCallsStats[1];
        stats[0] = new BinderCallsStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationSumMicros = 100;
        stats[0].secondsWithAtLeast10Calls = 1;
        stats[0].secondsWithAtLeast50Calls = 0;
        stats[0].callDurationSumSquaredMicros = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeSumMicros = 50;
        stats[0].cpuTimeSumSquaredMicros = 250;
        StatsEvent expectedEvent = buildBinderCallsStats(stats[0]);
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportCallStats(stats);

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()));
        AtomsProto.Atom actualAtom =
                StatsEventTestUtils.convertToAtom(mStatsEventCaptor.getValue());
        assertEquals(expectedAtom, actualAtom);
        verify(mSignalCollectorManagerInternal).reportBinderStats(stats);
    }

    @Test
    public void testReportSpamStats() throws Exception, InvalidProtocolBufferException {
        // 1. Setup inputs and expected values
        BinderSpamStats[] stats = new BinderSpamStats[1];
        stats[0] = new BinderSpamStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].secondsWithAtLeast125Calls = 5;
        stats[0].secondsWithAtLeast250Calls = 2;
        StatsEvent expectedEvent = buildBinderSpamStats(stats[0]);
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSpamStats(stats);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()));
        AtomsProto.Atom actualAtom =
                StatsEventTestUtils.convertToAtom(mStatsEventCaptor.getValue());
        assertEquals(expectedAtom, actualAtom);
    }

    @Test
    public void testReportMultipleCallStatsAtoms() throws InvalidProtocolBufferException {
        // 1. Setup inputs and expected values
        BinderCallsStats[] stats = new BinderCallsStats[2];
        stats[0] = new BinderCallsStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].callCount = 10;
        stats[0].durationSumMicros = 100;
        stats[0].secondsWithAtLeast10Calls = 1;
        stats[0].secondsWithAtLeast50Calls = 0;
        stats[0].callDurationSumSquaredMicros = 112;
        stats[0].cpuTimeCount = 5;
        stats[0].cpuTimeSumMicros = 50;
        stats[0].cpuTimeSumSquaredMicros = 250;

        stats[1] = new BinderCallsStats();
        stats[1].clientUid = 1001;
        stats[1].interfaceDescriptor = "com.example.IBar";
        stats[1].aidlMethod = "foo";
        stats[1].callCount = 20;
        stats[1].durationSumMicros = 200;
        stats[1].secondsWithAtLeast10Calls = 2;
        stats[1].secondsWithAtLeast50Calls = 1;
        stats[1].callDurationSumSquaredMicros = 145;
        stats[1].cpuTimeCount = 8;
        stats[1].cpuTimeSumMicros = 74;
        stats[1].cpuTimeSumSquaredMicros = 932;

        StatsEvent expectedEvent1 = buildBinderCallsStats(stats[0]);
        StatsEvent expectedEvent2 = buildBinderCallsStats(stats[1]);

        // 2. Execute CUJ
        mService.reportCallStats(stats);

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(2));
        assertEquals(convertToAtoms(expectedEvent1, expectedEvent2),
                convertToAtoms(mStatsEventCaptor.getAllValues()));
        verify(mSignalCollectorManagerInternal).reportBinderStats(stats);
    }

    @Test
    public void testReportMultipleSpamStatsAtoms() throws InvalidProtocolBufferException {
        // 1. Setup inputs and expected values
        BinderSpamStats[] stats = new BinderSpamStats[2];
        stats[0] = new BinderSpamStats();
        stats[0].clientUid = 1000;
        stats[0].interfaceDescriptor = "com.example.IFoo";
        stats[0].aidlMethod = "bar";
        stats[0].secondsWithAtLeast125Calls = 5;

        stats[1] = new BinderSpamStats();
        stats[1].clientUid = 1001;
        stats[1].interfaceDescriptor = "com.example.IBar";
        stats[1].aidlMethod = "foo";
        stats[1].secondsWithAtLeast125Calls = 10;
        stats[1].secondsWithAtLeast250Calls = 1;

        StatsEvent expectedEvent1 = buildBinderSpamStats(stats[0]);
        StatsEvent expectedEvent2 = buildBinderSpamStats(stats[1]);

        // 2. Execute CUJ
        mService.reportSpamStats(stats);

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(2));
        assertEquals(convertToAtoms(expectedEvent1, expectedEvent2),
                convertToAtoms(mStatsEventCaptor.getAllValues()));
    }

    private static final int HISTOGRAM_SIZE = 100;

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testAddSamplesToHistogram_emptyHistogram() {
        // 1. Setup inputs and expected values
        byte[] input = new byte[0];
        int[] expected = new int[HISTOGRAM_SIZE];
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationCount = 0;
        binderStats.durationBinIndices = input;

        // 2. Execute CUJ
        stats.add(binderStats);

        // 3. Verify results
        assertArrayEquals(expected, stats.getLatencyHistogram());
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testAddSamplesToHistogram_manyBins() {
        // 1. Setup inputs and expected values
        // Since MAX_SAMPLES is 16, adding HISTOGRAM_SIZE (100) will definitely trigger conversion
        // to full.
        byte[] input = new byte[HISTOGRAM_SIZE];
        int[] expected = new int[HISTOGRAM_SIZE];
        for (int i = 0; i < HISTOGRAM_SIZE; i++) {
            input[i] = (byte) i;
            expected[i] = 1;
        }
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationCount = HISTOGRAM_SIZE;
        binderStats.durationBinIndices = input;

        // 2. Execute CUJ
        stats.add(binderStats);

        // 3. Verify results
        assertArrayEquals(expected, stats.getLatencyHistogram());
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testAddSamplesToHistogram_repeatedIndices() {
        // 1. Setup inputs and expected values
        byte[] input = new byte[] {5, 5, 5, 10, 10, 20};
        int[] expected = new int[HISTOGRAM_SIZE];
        expected[5] = 3;
        expected[10] = 2;
        expected[20] = 1;
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationCount = input.length;
        binderStats.durationBinIndices = input;

        // 2. Execute CUJ
        stats.add(binderStats);

        // 3. Verify results
        assertArrayEquals(expected, stats.getLatencyHistogram());
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testAddSamplesToHistogram_nullInput() {
        // 1. Setup inputs and expected values
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationBinIndices = null;

        // 2. Execute CUJ & 3. Verify results
        assertThrows(NullPointerException.class, () -> stats.add(binderStats));
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testOptimizedHistogram_conversionToFull() {
        // 1. Setup inputs and expected values
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        // Add 16 samples
        byte[] input16 = new byte[16];
        for (int i = 0; i < 16; i++) input16[i] = (byte) i;
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationCount = 16;
        binderStats.durationBinIndices = input16;

        int[] expectedFull = new int[HISTOGRAM_SIZE];
        for (int i = 0; i < 16; i++) expectedFull[i] = 1;

        // Add 17th sample
        SingleSecondBinderStats binderStats2 = new SingleSecondBinderStats();
        binderStats2.durationCount = 1;
        binderStats2.durationBinIndices = new byte[] {50};

        // Add more samples after conversion to verify data preservation (no wiping)
        SingleSecondBinderStats binderStats3 = new SingleSecondBinderStats();
        binderStats3.durationCount = 2;
        binderStats3.durationBinIndices = new byte[] {60, 60};

        // 2. Execute CUJ
        stats.add(binderStats);
        // Should still be compact internally, verifying step 1
        assertArrayEquals(expectedFull, stats.getLatencyHistogram());

        stats.add(binderStats2);
        expectedFull[50] = 1;
        // Verifying step 2 after conversion
        assertArrayEquals(expectedFull, stats.getLatencyHistogram());

        stats.add(binderStats3);
        expectedFull[60] = 2;

        // 3. Verify results
        assertArrayEquals(expectedFull, stats.getLatencyHistogram());
    }

    @Test
    @RequiresFlagsEnabled(android.os.binder.flags.Flags.FLAG_BINDER_STATS_V3)
    public void testAddSamplesToHistogram_largeSingleAppend() {
        // 1. Setup inputs and expected values
        // Adding 20 samples in one go should trigger immediate conversion to full.
        byte[] input = new byte[20];
        int[] expected = new int[HISTOGRAM_SIZE];
        for (int i = 0; i < 20; i++) {
            input[i] = (byte) i;
            expected[i] = 1;
        }
        BinderStatsConsumerService.AidlTargetStats stats =
                new BinderStatsConsumerService.AidlTargetStats(0);
        SingleSecondBinderStats binderStats = new SingleSecondBinderStats();
        binderStats.durationCount = 20;
        binderStats.durationBinIndices = input;

        // 2. Execute CUJ
        stats.add(binderStats);

        // 3. Verify results
        assertArrayEquals(expected, stats.getLatencyHistogram());
    }

    @Test
    public void testReportDroppedStats() throws Exception {
        // 1. Setup inputs and expected values
        DroppedBinderStats stats = new DroppedBinderStats();
        stats.totalSeenCount = 28;
        stats.queueFullCount = 1;
        stats.bufferFullCount = 2;
        stats.delayedStatCount = 3;
        stats.integerOverflowCount = 4;
        stats.serviceNotFoundCount = 5;
        stats.jvmErrorCount = 6;
        stats.reportingFailedCount = 7;

        StatsEvent.Builder builder = StatsEvent.newBuilder().setAtomId(STATS_METADATA_ATOM_ID);
        builder.writeInt(28); // totalSeen
        builder.writeInt(0); // totalReported
        builder.writeInt(1); // queueFull
        builder.writeInt(2); // bufferFull
        builder.writeInt(3); // delayed
        builder.writeInt(4); // overflow
        builder.writeInt(5); // noSvc
        builder.writeInt(0); // badData
        builder.writeInt(0); // minBFull
        builder.writeInt(6); // jvmErr
        builder.writeInt(7); // reportFail
        builder.writeFloat((float) TEST_FLUSH_TIME
                / (3_600_000L * SHARDING_FACTOR)); // scaled_time_monitored_hrs
        StatsEvent expectedEvent = builder.usePooledBuffer().build();
        AtomsProto.Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(new SingleSecondBinderStats[0], stats, 0);
        flushStats();

        // 3. Verify results
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()));
        AtomsProto.Atom actualAtom =
                StatsEventTestUtils.convertToAtom(mStatsEventCaptor.getValue());
        assertEquals(expectedAtom, actualAtom);
    }

    @Test
    public void testReportDroppedStats_rateLimited() throws Exception {
        // 1. Setup inputs and expected values
        DroppedBinderStats stats = new DroppedBinderStats();
        stats.totalSeenCount = 1;
        stats.queueFullCount = 1;
        long baseTime = android.os.SystemClock.elapsedRealtime();

        // 2. Execute CUJ
        mService.reportSecondGranularityStats(new SingleSecondBinderStats[0], stats);
        // Reports because baseTime + 60_001s > 60s from 0 (or from the time inside
        // reportSecondGranularityStats)
        mService.maybeFlushOldValues(baseTime + 60_001L);

        mService.reportSecondGranularityStats(new SingleSecondBinderStats[0], stats);
        // diff is 30s < 60s. Should NOT report.
        mService.maybeFlushOldValues(baseTime + 90_001L);

        // 3. Verify results
        // Total writes should be 1!
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(1));

        // Now advance time beyond interval
        mService.maybeFlushOldValues(baseTime + 120_002L);

        // Total writes should be 2!
        verify(() -> StatsLog.write(mStatsEventCaptor.capture()), times(2));
    }

    @Test
    public void testReportMetadata_scaledTimeMonitoredHrs() throws Exception {
        // 1. Setup inputs and expected values
        long startTime = 100_000L;
        long flushTime = startTime + 120_000L; // 2 minutes later (> 60s report interval)
        float expectedMonitoredMillis = 120_000.0f;
        float expectedScaledTimeHrs = expectedMonitoredMillis / (3_600_000L * SHARDING_FACTOR);

        DroppedBinderStats droppedStats = new DroppedBinderStats();
        droppedStats.totalSeenCount = 5;
        droppedStats.queueFullCount = 1;

        StatsEvent expectedMetadataEvent =
                buildStatsMetadataEvent(5, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, expectedScaledTimeHrs);
        AtomsProto.Atom expectedMetadataAtom =
                StatsEventTestUtils.convertToAtom(expectedMetadataEvent);

        // 2. Execute CUJ
        mService.maybeFlushOldValues(startTime);
        mService.reportSecondGranularityStats(
                new SingleSecondBinderStats[0], droppedStats, startTime);
        mService.maybeFlushOldValues(flushTime);

        // 3. Verify results
        verify(()
                        -> StatsLog.write(mStatsEventCaptor.capture()),
                org.mockito.Mockito.atLeastOnce());
        List<AtomsProto.Atom> actualAtoms = convertToAtoms(mStatsEventCaptor.getAllValues());
        assertTrue("Missing expected metadata atom with scaled_time_monitored_hrs",
                actualAtoms.contains(expectedMetadataAtom));
    }

    @Test
    public void testTop16SpamMatrix_last5MinutesSlidingWindow() {
        long baseTime = android.os.SystemClock.elapsedRealtime();
        DroppedBinderStats metadata = new DroppedBinderStats();

        // Send 20 spam entries where methods 13..20 have callCount >= 250 (sec250 = 1)
        // and methods 1..12 have 125 <= callCount < 250 (sec250 = 0)
        for (int i = 1; i <= 20; i++) {
            SingleSecondBinderStats stats = new SingleSecondBinderStats();
            stats.clientUid = 1000 + i;
            stats.interfaceDescriptor = "IPriorityQueueSpamTest";
            stats.aidlMethod = "testMethod" + i;
            stats.callCount = (i >= 13) ? 260 : 150;
            stats.durationCount = 0;
            stats.durationMicrosSum = 100;
            stats.durationBinIndices = new byte[0];
            mService.reportSecondGranularityStats(new SingleSecondBinderStats[] {stats}, metadata);
        }

        // Advance beyond interval and flush twice to process all entries across rate-limit windows
        mService.maybeFlushOldValues(baseTime + 120_000L);
        mService.maybeFlushOldValues(baseTime + 120_200L);
        mService.maybeFlushOldValues(baseTime + 120_400L);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mService.dumpInternal(pw, new String[0]);
        pw.flush();
        String output = sw.toString();

        assertTrue(output.contains("Top 8 Binder Spam (Last 5 Minutes Matrix)"));
        assertTrue(output.contains("IPriorityQueueSpamTest#testMethod20, "));
        assertTrue(output.contains("IPriorityQueueSpamTest#testMethod13, "));
        assertTrue(!output.contains("IPriorityQueueSpamTest#testMethod12, "));
        assertTrue(!output.contains("IPriorityQueueSpamTest#testMethod1, "));

        // Advance time by 6 minutes (> 5 minutes window) and push 1 new spam entry so the epoch
        // advances
        SingleSecondBinderStats trigger = new SingleSecondBinderStats();
        trigger.clientUid = 9999;
        trigger.interfaceDescriptor = "IPriorityQueueSpamTest";
        trigger.aidlMethod = "testMethodExpireTrigger";
        trigger.callCount = 200;
        trigger.durationCount = 0;
        trigger.durationMicrosSum = 100;
        trigger.durationBinIndices = new byte[0];
        mService.reportSecondGranularityStats(new SingleSecondBinderStats[] {trigger}, metadata);

        mService.maybeFlushOldValues(baseTime + 120_000L + 6 * 60_000L);

        sw = new StringWriter();
        pw = new PrintWriter(sw);
        mService.dumpInternal(pw, new String[0]);
        pw.flush();
        String expiredOutput = sw.toString();

        assertTrue(expiredOutput.contains("Top 8 Binder Spam (Last 5 Minutes Matrix)"));
        assertTrue(!expiredOutput.contains("IPriorityQueueSpamTest#testMethod20, "));
    }

    private static List<AtomsProto.Atom> convertToAtoms(List<StatsEvent> statsEvents)
            throws InvalidProtocolBufferException {
        List<AtomsProto.Atom> atoms = new ArrayList<>(statsEvents.size());
        for (StatsEvent statsEvent : statsEvents) {
            atoms.add(StatsEventTestUtils.convertToAtom(statsEvent));
        }
        return atoms;
    }

    private static List<AtomsProto.Atom> convertToAtoms(StatsEvent... statsEvents)
            throws InvalidProtocolBufferException {
        return convertToAtoms(Arrays.asList(statsEvents));
    }
}
