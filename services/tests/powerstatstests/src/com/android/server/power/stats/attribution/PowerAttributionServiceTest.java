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

package com.android.server.power.stats.attribution;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.ActivityManagerInternal;
import android.content.Context;
import android.os.Binder;
import android.util.LongSparseArray;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;
import com.android.server.power.stats.attribution.PowerAttributionService.CpuEnergyAttributionStats;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Map;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class PowerAttributionServiceTest {
    @Rule public final TemporaryFolder mTempFolder = new TemporaryFolder();

    private Context mContext;
    private TestPowerAttributionService mService;

    private static class TestPowerAttributionService extends PowerAttributionService {
        boolean mInitResult = true;
        LongSparseArray<CpuEnergyAttributionStats> mMockDeltas = new LongSparseArray<>();
        Map<Integer, String> mMockProcessNames = new HashMap<>();

        TestPowerAttributionService(Context context) {
            super(context);
        }

        @Override
        boolean nativeInit() {
            return mInitResult;
        }

        @Override
        long[] nativePollEnergy() {
            long[] result = new long[mMockDeltas.size() * 3];
            for (int i = 0; i < mMockDeltas.size(); i++) {
                result[i * 3] = mMockDeltas.keyAt(i);
                result[i * 3 + 1] = mMockDeltas.valueAt(i).energy;
                result[i * 3 + 2] = mMockDeltas.valueAt(i).duration;
            }
            return result;
        }

        @Override
        boolean checkDumpPermission(PrintWriter pw) {
            return true;
        }

        @Override
        String getProcessName(int pid) {
            if (mMockProcessNames.containsKey(pid)) {
                return mMockProcessNames.get(pid);
            }
            return super.getProcessName(pid);
        }
    }

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getContext();
        mService = new TestPowerAttributionService(mContext);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
    }
    private void createPolicy(File cpufreqDir, String policyName, String relatedCpus)
            throws IOException {
        File policyDir = new File(cpufreqDir, policyName);
        policyDir.mkdirs();
        File relatedCpusFile = new File(policyDir, "related_cpus");
        try (FileWriter writer = new FileWriter(relatedCpusFile)) {
            writer.write(relatedCpus);
        }
    }

    private void putProcessStatsForTest(
            PowerAttributionService service, long key, CpuEnergyAttributionStats stats) {
        synchronized (service.mProcessStats) {
            service.mProcessStats.put(key, stats);
        }
    }

    @Test
    public void testPollEnergyDataInternal_handlesExceptions() {
        TestPowerAttributionService throwingService = new TestPowerAttributionService(mContext) {
            @Override
            long[] nativePollEnergy() {
                throw new RuntimeException("BPF JNI read error");
            }
        };
        throwingService.pollEnergyDataInternal();
        assertThat(throwingService.getProcessStatsForTest().size()).isEqualTo(0);
    }

    @Test
    public void testParseRelatedCpus_standardSpaceSeparated() {
        int[] cpuToClusterMap = new int[PowerAttributionService.MAX_CPUS];
        java.util.Arrays.fill(cpuToClusterMap, -1);

        mService.parseRelatedCpus(0, "0 1 2 3", cpuToClusterMap);

        assertThat(cpuToClusterMap)
                .isEqualTo(new int[] {0, 0, 0, 0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1});
    }

    @Test
    public void testParseRelatedCpus_multipleSpacesAndPaddings() {
        int[] cpuToClusterMap = new int[PowerAttributionService.MAX_CPUS];
        java.util.Arrays.fill(cpuToClusterMap, -1);

        mService.parseRelatedCpus(4, "  4 5   6  ", cpuToClusterMap);

        assertThat(cpuToClusterMap)
                .isEqualTo(new int[] {-1, -1, -1, -1, 4, 4, 4, -1, -1, -1, -1, -1, -1, -1, -1, -1});
    }

    @Test
    public void testParseRelatedCpus_noncontiguous() {
        int[] cpuToClusterMap = new int[PowerAttributionService.MAX_CPUS];
        java.util.Arrays.fill(cpuToClusterMap, -1);

        mService.parseRelatedCpus(0, "0 2 5", cpuToClusterMap);

        assertThat(cpuToClusterMap)
                .isEqualTo(new int[] {0, -1, 0, -1, -1, 0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1});
    }

    @Test
    public void testParseRelatedCpus_nullOrEmptyLine() {
        int[] cpuToClusterMap = new int[PowerAttributionService.MAX_CPUS];
        java.util.Arrays.fill(cpuToClusterMap, -1);

        mService.parseRelatedCpus(1, null, cpuToClusterMap);
        mService.parseRelatedCpus(1, "", cpuToClusterMap);

        assertThat(cpuToClusterMap)
                .isEqualTo(
                        new int[] {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1});
    }

    @Test
    public void testDiscoverTopology_triClusterCpu() throws Exception {
        File cpufreqDir = mTempFolder.newFolder("cpufreq");

        createPolicy(cpufreqDir, "policy0", "0 1 2 3\n");
        createPolicy(cpufreqDir, "policy4", "4 5 6\n");
        createPolicy(cpufreqDir, "policy7", "7\n");

        int[] topology = mService.discoverTopology(cpufreqDir.getAbsolutePath());

        int[] expected = new int[] {0, 0, 0, 0, 4, 4, 4, 7, -1, -1, -1, -1, -1, -1, -1, -1};
        assertThat(topology).isEqualTo(expected);
    }

    @Test
    public void testDiscoverTopology_missingCpufreqDir() {
        int[] topology = mService.discoverTopology("/nonexistent/path/to/cpufreq");

        int[] expected = new int[] {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
        assertThat(topology).isEqualTo(expected);
    }

    @Test
    public void testDump_printsFormattedStatistics() {
        final int pid = 1001;
        final String name = "com.android.phone";

        mService.mEnabled = true;
        mService.mMockProcessNames.put(pid, name);

        CpuEnergyAttributionStats delta = new CpuEnergyAttributionStats();
        delta.energy = 5_000_000_000L;
        delta.duration = 2_000_000_000L;
        long key = (Integer.toUnsignedLong(pid) << 32) | 500L;
        mService.mMockDeltas.put(key, delta);

        mService.pollEnergyDataInternal();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(baos);
        mService.dump(null, pw, null);
        pw.flush();

        String output = baos.toString();
        boolean hasLineWithPidAndName =
                java.util.Arrays.stream(output.split("\n"))
                        .anyMatch(
                                line -> line.contains(String.valueOf(pid)) && line.contains(name));
        assertThat(hasLineWithPidAndName).isTrue();
    }

    @Test
    public void testPollEnergyDataInternal_accumulatesEnergy() {
        final int pid = 1001;
        final String name = "com.android.phone";
        final long energy = 1_000_000_000L;
        final int iterations = 5;

        mService.mInitResult = true;
        mService.mMockProcessNames.put(pid, name);

        CpuEnergyAttributionStats delta = new CpuEnergyAttributionStats();
        delta.energy = energy;
        delta.duration = 1_000_000_000L;
        long key = (Integer.toUnsignedLong(pid) << 32) | 500L;

        for (int i = 1; i <= iterations; i++) {
            mService.mMockDeltas.clear();
            mService.mMockDeltas.put(key, delta);
            mService.pollEnergyDataInternal();

            Map<Long, CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
            assertThat(stats.get(key).energy).isEqualTo(energy * i);
        }
    }

    @Test
    public void testPollEnergyDataInternal_handlesPidReuse() {
        final int pid = 1001;
        final String name1 = "com.android.phone";
        final String name2 = "com.android.settings";
        final long energy1 = 1_000_000_000L;
        final long energy2 = 2_000_000_000L;

        mService.mInitResult = true;

        // First instance of PID
        mService.mMockProcessNames.put(pid, name1);
        CpuEnergyAttributionStats delta1 = new CpuEnergyAttributionStats();
        delta1.energy = energy1;
        delta1.duration = 1_000_000_000L;
        long key1 = (Integer.toUnsignedLong(pid) << 32) | 500L;

        // Second instance of PID (reused by different process)
        CpuEnergyAttributionStats delta2 = new CpuEnergyAttributionStats();
        delta2.energy = energy2;
        delta2.duration = 1_000_000_000L;
        long key2 = (Integer.toUnsignedLong(pid) << 32) | 1000L;

        mService.mMockDeltas.put(key1, delta1);
        mService.pollEnergyDataInternal();
        mService.mMockProcessNames.put(pid, name2);     // Simulate PID reuse by different process
        mService.mMockDeltas.clear();
        mService.mMockDeltas.put(key2, delta2);
        mService.pollEnergyDataInternal();

        Map<Long, CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
        assertThat(stats.get(key1)).isNotNull();
        assertThat(stats.get(key2)).isNotNull();
        assertThat(stats.get(key1).name).isEqualTo(name1);
        assertThat(stats.get(key2).name).isEqualTo(name2);
        assertThat(stats.get(key1).energy).isEqualTo(energy1);
        assertThat(stats.get(key2).energy).isEqualTo(energy2);
        assertThat(stats.size()).isEqualTo(2);
    }

    @Test
    public void testPollEnergyDataInternal_prunesOldestEntriesWhenExceedingCapacity() {
        mService.setMaxStatsSize(3);
        mService.mInitResult = true;

        long key1 = (1001L << 32) | 100L;
        CpuEnergyAttributionStats stats1 = new CpuEnergyAttributionStats();
        putProcessStatsForTest(mService, key1, stats1);

        long key2 = (1002L << 32) | 100L;
        CpuEnergyAttributionStats stats2 = new CpuEnergyAttributionStats();
        putProcessStatsForTest(mService, key2, stats2);

        long key3 = (1003L << 32) | 100L;
        CpuEnergyAttributionStats stats3 = new CpuEnergyAttributionStats();
        putProcessStatsForTest(mService, key3, stats3);

        long key4 = (1004L << 32) | 100L;
        CpuEnergyAttributionStats stats4 = new CpuEnergyAttributionStats();
        putProcessStatsForTest(mService, key4, stats4);

        long key5 = (1005L << 32) | 100L;
        CpuEnergyAttributionStats stats5 = new CpuEnergyAttributionStats();
        putProcessStatsForTest(mService, key5, stats5);

        Map<Long, CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
        assertThat(stats.size()).isEqualTo(3);
        assertThat(stats.get(key1)).isNull();
        assertThat(stats.get(key2)).isNull();
        assertThat(stats.get(key3)).isNotNull();
        assertThat(stats.get(key4)).isNotNull();
        assertThat(stats.get(key5)).isNotNull();
    }

    @Test
    public void testShellCommand_dumpAndReset() {
        mService.mEnabled = true;
        PowerAttributionService.PowerAttributionShellCommand cmd =
                mService.new PowerAttributionShellCommand();

        long key = (1001L << 32) | 500L;
        CpuEnergyAttributionStats delta = new CpuEnergyAttributionStats();
        delta.energy = 5000L;
        delta.duration = 2000L;
        mService.mMockDeltas.put(key, delta);

        int res = cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump"});
        assertThat(res).isEqualTo(0);
        assertThat(mService.getProcessStatsForTest().size()).isEqualTo(1);

        res = cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"reset"});
        assertThat(res).isEqualTo(0);
        assertThat(mService.getProcessStatsForTest().size()).isEqualTo(0);
    }

    @Test
    public void testDump_sortedByEnergyByDefault() {
        final int pid1 = 1001;
        final int pid2 = 1002;
        mService.mEnabled = true;
        mService.mMockProcessNames.put(pid1, "proc.low.energy");
        mService.mMockProcessNames.put(pid2, "proc.high.energy");

        // PID 1: Low energy
        CpuEnergyAttributionStats delta1 = new CpuEnergyAttributionStats();
        delta1.energy = 1_000_000_000L;
        delta1.duration = 2_000_000_000L;
        long key1 = (Integer.toUnsignedLong(pid1) << 32) | 100L;
        mService.mMockDeltas.put(key1, delta1);

        // PID 2: High energy
        CpuEnergyAttributionStats delta2 = new CpuEnergyAttributionStats();
        delta2.energy = 5_000_000_000L;
        delta2.duration = 2_000_000_000L;
        long key2 = (Integer.toUnsignedLong(pid2) << 32) | 200L;
        mService.mMockDeltas.put(key2, delta2);

        mService.pollEnergyDataInternal();

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(baos);
        mService.dump(null, pw, null);
        pw.flush();

        String output = baos.toString();
        int idxHigh = output.indexOf("proc.high.energy");
        int idxLow = output.indexOf("proc.low.energy");
        assertThat(idxHigh).isGreaterThan(-1);
        assertThat(idxLow).isGreaterThan(-1);
        assertThat(idxHigh).isLessThan(idxLow);
    }

    @Test
    public void testDump_sortingOptions() {
        final int pid1 = 1001;
        final int pid2 = 1002;
        final int pid3 = 1003;
        mService.mEnabled = true;
        mService.mMockProcessNames.put(pid1, "proc.p1");
        mService.mMockProcessNames.put(pid2, "proc.p2");
        mService.mMockProcessNames.put(pid3, "proc.p3");

        // p1: 10J, 2s -> 5.0 W
        CpuEnergyAttributionStats delta1 = new CpuEnergyAttributionStats();
        delta1.energy = 10_000_000_000L;
        delta1.duration = 2_000_000_000L;
        long key1 = (Integer.toUnsignedLong(pid1) << 32) | 100L;
        mService.mMockDeltas.put(key1, delta1);

        // p2: 2J, 10s -> 0.2 W
        CpuEnergyAttributionStats delta2 = new CpuEnergyAttributionStats();
        delta2.energy = 2_000_000_000L;
        delta2.duration = 10_000_000_000L;
        long key2 = (Integer.toUnsignedLong(pid2) << 32) | 200L;
        mService.mMockDeltas.put(key2, delta2);

        // p3: 6J, 1s -> 6.0 W
        CpuEnergyAttributionStats delta3 = new CpuEnergyAttributionStats();
        delta3.energy = 6_000_000_000L;
        delta3.duration = 1_000_000_000L;
        long key3 = (Integer.toUnsignedLong(pid3) << 32) | 300L;
        mService.mMockDeltas.put(key3, delta3);

        mService.pollEnergyDataInternal();

        // Sort by Power: p3 (6.0 W) > p1 (5.0 W) > p2 (0.2 W)
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(baos);
        mService.dumpInternal(pw, PowerAttributionService.SortBy.POWER);
        pw.flush();
        String output = baos.toString();
        int idx1 = output.indexOf("proc.p1");
        int idx2 = output.indexOf("proc.p2");
        int idx3 = output.indexOf("proc.p3");
        assertThat(idx3).isLessThan(idx1);
        assertThat(idx1).isLessThan(idx2);

        // Sort by Duration: p2 (10s) > p1 (2s) > p3 (1s)
        baos.reset();
        pw = new PrintWriter(baos);
        mService.dumpInternal(pw, PowerAttributionService.SortBy.DURATION);
        pw.flush();
        output = baos.toString();
        idx1 = output.indexOf("proc.p1");
        idx2 = output.indexOf("proc.p2");
        idx3 = output.indexOf("proc.p3");
        assertThat(idx2).isLessThan(idx1);
        assertThat(idx1).isLessThan(idx3);

        // Sort by PID: p1 (1001) < p2 (1002) < p3 (1003)
        baos.reset();
        pw = new PrintWriter(baos);
        mService.dumpInternal(pw, PowerAttributionService.SortBy.PID);
        pw.flush();
        output = baos.toString();
        idx1 = output.indexOf("proc.p1");
        idx2 = output.indexOf("proc.p2");
        idx3 = output.indexOf("proc.p3");
        assertThat(idx1).isLessThan(idx2);
        assertThat(idx2).isLessThan(idx3);
    }

    @Test
    public void testShellCommand_dumpSortOptions() {
        mService.mEnabled = true;
        PowerAttributionService.PowerAttributionShellCommand cmd =
                mService.new PowerAttributionShellCommand();

        long key = (1001L << 32) | 500L;
        CpuEnergyAttributionStats delta = new CpuEnergyAttributionStats();
        delta.energy = 5000L;
        delta.duration = 2000L;
        mService.mMockDeltas.put(key, delta);

        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "--sort", "power"})).isEqualTo(0);
        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "-s", "duration"})).isEqualTo(0);
        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "-s", "pid"})).isEqualTo(0);
        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "--sort", "energy"})).isEqualTo(0);
        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "--sort", "invalid"})).isEqualTo(-1);
        assertThat(cmd.exec(new Binder(), FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[] {"dump", "--unknown"})).isEqualTo(-1);
    }

    /**
     * Verifies that getProcessName prioritizes the canonical package name obtained
     * from ActivityManagerInternal if available.
     */
    @Test
    public void testGetProcessName_returnsPackageNameFromActivityManagerInternal() {
        final int testPid = 5678;
        final String expectedPackageName = "com.google.android.youtube";

        ActivityManagerInternal mockAmi = mock(ActivityManagerInternal.class);
        when(mockAmi.getPackageNameByPid(testPid)).thenReturn(expectedPackageName);
        LocalServices.addService(ActivityManagerInternal.class, mockAmi);

        // Calling super.getProcessName(testPid) via mService when testPid is not in
        // mMockProcessNames
        String processName = mService.getProcessName(testPid);

        assertThat(processName).isEqualTo(expectedPackageName);
    }

    /**
     * Verifies that getProcessName falls back to procfs options if ActivityManagerInternal
     * returns null or empty string.
     */
    @Test
    public void testGetProcessName_fallbackWhenActivityManagerReturnsNullOrEmpty() {
        final int testPid = 99999; // Non-existent PID to test fallback reaching 'unknown'

        ActivityManagerInternal mockAmi = mock(ActivityManagerInternal.class);
        when(mockAmi.getPackageNameByPid(testPid)).thenReturn("");
        LocalServices.addService(ActivityManagerInternal.class, mockAmi);

        String processName = mService.getProcessName(testPid);

        // Since testPid proc files don't exist and AMI returned empty string,
        // it should fall back to "unknown"
        assertThat(processName).isEqualTo("unknown");
    }
}
