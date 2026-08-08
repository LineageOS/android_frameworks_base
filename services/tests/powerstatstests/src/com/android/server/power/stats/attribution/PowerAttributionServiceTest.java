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

import android.content.Context;
import android.os.Binder;
import android.util.LongSparseArray;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.power.stats.attribution.PowerAttributionService.CpuEnergyAttributionStats;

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
        try {
            java.lang.reflect.Field field =
                PowerAttributionService.class.getDeclaredField("mProcessStats");
            field.setAccessible(true);
            LongSparseArray<CpuEnergyAttributionStats> mProcessStats =
                    (LongSparseArray<CpuEnergyAttributionStats>) field.get(service);
            synchronized (mProcessStats) {
                mProcessStats.put(key, stats);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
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

            LongSparseArray<CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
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

        LongSparseArray<CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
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
        mService.mMaxStatsSize = 3;
        mService.mInitResult = true;

        long key1 = (1001L << 32) | 100L;
        CpuEnergyAttributionStats stats1 = new CpuEnergyAttributionStats();
        stats1.lastUpdateMs = 1000;
        putProcessStatsForTest(mService, key1, stats1);

        long key2 = (1002L << 32) | 100L;
        CpuEnergyAttributionStats stats2 = new CpuEnergyAttributionStats();
        stats2.lastUpdateMs = 2000;
        putProcessStatsForTest(mService, key2, stats2);

        long key3 = (1003L << 32) | 100L;
        CpuEnergyAttributionStats stats3 = new CpuEnergyAttributionStats();
        stats3.lastUpdateMs = 3000;
        putProcessStatsForTest(mService, key3, stats3);

        long key4 = (1004L << 32) | 100L;
        CpuEnergyAttributionStats stats4 = new CpuEnergyAttributionStats();
        stats4.lastUpdateMs = 4000;
        putProcessStatsForTest(mService, key4, stats4);

        long key5 = (1005L << 32) | 100L;
        CpuEnergyAttributionStats stats5 = new CpuEnergyAttributionStats();
        stats5.lastUpdateMs = 5000;
        putProcessStatsForTest(mService, key5, stats5);

        mService.mMockDeltas.clear();
        mService.pollEnergyDataInternal();

        LongSparseArray<CpuEnergyAttributionStats> stats = mService.getProcessStatsForTest();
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
}
