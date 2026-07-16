/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.server.power.stats;

import static android.os.BatteryStats.Uid.NUM_PROCESS_STATE;
import static android.os.BatteryStats.Uid.PROCESS_STATE_BACKGROUND;
import static android.os.BatteryStats.Uid.PROCESS_STATE_CACHED;
import static android.os.BatteryStats.Uid.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.os.BatteryStats.Uid.PROCESS_STATE_TOP;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.usage.NetworkStatsManager;
import android.bluetooth.BluetoothActivityEnergyInfo;
import android.bluetooth.UidTraffic;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.SensorManager;
import android.os.BatteryConsumer;
import android.os.BatteryManager;
import android.os.BatteryStats;
import android.os.BatteryUsageStats;
import android.os.BluetoothBatteryStats;
import android.os.ConditionVariable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.WakeLockStats;
import android.os.WorkSource;
import android.os.connectivity.WifiActivityEnergyInfo;
import android.os.connectivity.WifiBatteryStats;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.platform.test.ravenwood.RavenwoodRule;
import android.util.SparseArray;
import android.util.SparseLongArray;
import android.view.Display;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.CpuScalingPolicies;
import com.android.internal.os.KernelCpuUidTimeReader.KernelCpuUidFreqTimeReader;
import com.android.internal.os.KernelSingleUidTimeReader;
import com.android.internal.os.LongArrayMultiStateCounter;
import com.android.internal.os.MonotonicClock;
import com.android.internal.os.PowerProfile;
import com.android.server.power.optimization.Flags;
import com.android.server.power.stats.processor.MultiStatePowerAttributor;

import com.google.common.collect.ImmutableList;
import com.google.common.truth.LongSubject;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;

@RunWith(AndroidJUnit4.class)
@SuppressWarnings("GuardedBy")
public class BatteryStatsImplTest {
    @Rule
    public final RavenwoodRule mRavenwood = new RavenwoodRule.Builder().build();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private KernelCpuUidFreqTimeReader mKernelUidCpuFreqTimeReader;
    @Mock
    private KernelSingleUidTimeReader mKernelSingleUidTimeReader;
    @Mock
    private PowerProfile mPowerProfile;
    @Mock
    private KernelWakelockReader mKernelWakelockReader;
    @Mock
    private PackageManager mPackageManager;
    private KernelWakelockStats mKernelWakelockStats = new KernelWakelockStats();

    private static final int NUM_CPU_FREQS = 5;

    private final CpuScalingPolicies mCpuScalingPolicies = new CpuScalingPolicies(
            new SparseArray<>() {{
                put(0, new int[1]);
            }},
            new SparseArray<>() {{
                put(0, new int[NUM_CPU_FREQS]);
            }});

    private final MockClock mMockClock = new MockClock();
    private final MonotonicClock mMonotonicClock = new MonotonicClock(777666, mMockClock);
    private MockBatteryStatsImpl mBatteryStatsImpl;
    private Handler mHandler;
    private PowerStatsStore mPowerStatsStore;
    private BatteryUsageStatsProvider mBatteryUsageStatsProvider;
    private PowerStatsUidResolver mPowerStatsUidResolver = new PowerStatsUidResolver();

    @Before
    public void setUp() throws IOException {
        MockitoAnnotations.initMocks(this);

        when(mKernelUidCpuFreqTimeReader.isFastCpuTimesReader()).thenReturn(true);
        when(mKernelUidCpuFreqTimeReader.allUidTimesAvailable()).thenReturn(true);
        when(mKernelSingleUidTimeReader.singleUidCpuTimesAvailable()).thenReturn(true);
        when(mKernelWakelockReader.readKernelWakelockStats(
                any(KernelWakelockStats.class))).thenReturn(mKernelWakelockStats);
        HandlerThread bgThread = new HandlerThread("bg thread");
        bgThread.start();
        mHandler = new Handler(bgThread.getLooper());
        mPowerStatsUidResolver.setPackageManager(mPackageManager);
        mBatteryStatsImpl = new MockBatteryStatsImpl(MockBatteryStatsImpl.DEFAULT_CONFIG,
                mMockClock, new MonotonicClock(/*monotonicTime=*/ 0, mMockClock),
                /*historyDirectory=*/ null, mHandler, mPowerProfile,
                mPowerStatsUidResolver)
                .setCpuScalingPolicies(mCpuScalingPolicies)
                .setKernelCpuUidFreqTimeReader(mKernelUidCpuFreqTimeReader)
                .setKernelSingleUidTimeReader(mKernelSingleUidTimeReader)
                .setKernelWakelockReader(mKernelWakelockReader);

        File systemDir = Files.createTempDirectory("BatteryStatsHistoryTest").toFile();

        Context context;
        if (RavenwoodRule.isOnRavenwood()) {
            context = mock(Context.class);
            SensorManager sensorManager = mock(SensorManager.class);
            when(sensorManager.getSensorList(anyInt())).thenReturn(List.of());
            when(context.getSystemService(SensorManager.class)).thenReturn(sensorManager);
        } else {
            context = InstrumentationRegistry.getContext();
        }
        mPowerStatsStore = new PowerStatsStore(systemDir, mHandler);

        MultiStatePowerAttributor powerAttributor = new MultiStatePowerAttributor(context,
                mPowerStatsStore, mPowerProfile, mBatteryStatsImpl.getCpuScalingPolicies(),
                () -> 3500);
        powerAttributor.setPowerComponentSupported(BatteryConsumer.POWER_COMPONENT_FLASHLIGHT,
                true);

        mBatteryUsageStatsProvider = new BatteryUsageStatsProvider(powerAttributor,
                mPowerStatsStore, 0, mMockClock, mMonotonicClock);
    }

    @Test
    public void testUpdateProcStateCpuTimes() {
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_ON, 0, 0);

        final int[] testUids = {10032, 10048, 10145, 10139};
        final int[] activityManagerProcStates = {
                ActivityManager.PROCESS_STATE_RECEIVER,
                ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE,
                ActivityManager.PROCESS_STATE_TOP,
                ActivityManager.PROCESS_STATE_CACHED_EMPTY
        };
        final int[] testProcStates = {
                PROCESS_STATE_BACKGROUND,
                PROCESS_STATE_FOREGROUND_SERVICE,
                PROCESS_STATE_TOP,
                PROCESS_STATE_CACHED
        };

        // Initialize time-in-freq counters
        mMockClock.realtime = 1000;
        mMockClock.uptime = 1000;
        for (int i = 0; i < testUids.length; ++i) {
            mockKernelSingleUidTimeReader(testUids[i], new long[5]);
            mBatteryStatsImpl.noteUidProcessStateLocked(testUids[i], activityManagerProcStates[i]);
        }

        final long[] timeInFreqs = new long[NUM_CPU_FREQS];

        // Verify there are no cpu times initially.
        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStatsLocked(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
            }
        }

        // Obtain initial CPU time-in-freq counts
        final long[][] cpuTimes = {
                {349734983, 394982394832L, 909834, 348934, 9838},
                {7498, 1239890, 988, 13298, 98980},
                {989834, 384098, 98483, 23809, 4984},
                {4859048, 348903, 4578967, 5973894, 298549}
        };

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        for (int i = 0; i < testUids.length; ++i) {
            mockKernelSingleUidTimeReader(testUids[i], cpuTimes[i]);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.realtime, mMockClock.uptime);
        }

        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                final boolean hasTimeInFreq = u.getCpuFreqTimes(timeInFreqs, procState);
                if (procState == testProcStates[i]) {
                    assertArrayEquals("Uid=" + testUids[i], cpuTimes[i], timeInFreqs);
                } else {
                    assertFalse(hasTimeInFreq);
                }
                assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
            }
        }

        // Accumulate CPU time-in-freq deltas
        final long[][] delta1 = {
                {9589, 148934, 309894, 3098493, 98754},
                {21983, 94983, 4983, 9878493, 84854},
                {945894, 9089432, 19478, 3834, 7845},
                {843895, 43948, 949582, 99, 384}
        };

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        for (int i = 0; i < testUids.length; ++i) {
            long[] newCpuTimes = new long[cpuTimes[i].length];
            for (int j = 0; j < cpuTimes[i].length; j++) {
                newCpuTimes[j] = cpuTimes[i][j] + delta1[i][j];
            }
            mockKernelSingleUidTimeReader(testUids[i], newCpuTimes);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.realtime, mMockClock.uptime);
        }

        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                if (procState == testProcStates[i]) {
                    long[] expectedCpuTimes = cpuTimes[i].clone();
                    for (int j = 0; j < expectedCpuTimes.length; ++j) {
                        expectedCpuTimes[j] += delta1[i][j];
                    }
                    assertTrue(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], expectedCpuTimes, timeInFreqs);
                } else {
                    assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                }
                assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
            }
        }

        // Validate the on-battery-screen-off counter
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, mMockClock.uptime * 1000,
                mMockClock.realtime * 1000);

        final long[][] delta2 = {
                {95932, 2943, 49834, 89034, 139},
                {349, 89605, 5896, 845, 98444},
                {678, 7498, 9843, 889, 4894},
                {488, 998, 8498, 394, 574}
        };

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        for (int i = 0; i < testUids.length; ++i) {
            long[] newCpuTimes = new long[cpuTimes[i].length];
            for (int j = 0; j < cpuTimes[i].length; j++) {
                newCpuTimes[j] = cpuTimes[i][j] + delta1[i][j] + delta2[i][j];
            }
            mockKernelSingleUidTimeReader(testUids[i], newCpuTimes);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.realtime, mMockClock.uptime);
        }

        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                if (procState == testProcStates[i]) {
                    long[] expectedCpuTimes = cpuTimes[i].clone();
                    for (int j = 0; j < expectedCpuTimes.length; ++j) {
                        expectedCpuTimes[j] += delta1[i][j] + delta2[i][j];
                    }
                    assertTrue(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], expectedCpuTimes, timeInFreqs);
                    assertTrue(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], delta2[i], timeInFreqs);
                } else {
                    assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
                }
            }
        }

        // Verify handling of isolated UIDs - their time-in-freq must be directly
        // added to that of the parent UID's.  The proc state of the isolated UID is
        // assumed to be the same as that of the parent UID, so there is no per-state
        // data for isolated UIDs.
        final long[][] delta3 = {
                {98545, 95768795, 76586, 548945, 57846},
                {788876, 586, 578459, 8776984, 9578923},
                {3049509483598L, 4597834, 377654, 94589035, 7854},
                {9493, 784, 99895, 8974893, 9879843}
        };

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        final int parentUid = testUids[1];
        final int childUid = 99099;
        addIsolatedUid(parentUid, childUid);
        final long[] isolatedUidCpuTimes = {495784, 398473, 4895, 4905, 30984093};
        mockKernelSingleUidTimeReader(childUid, isolatedUidCpuTimes, isolatedUidCpuTimes);

        for (int i = 0; i < testUids.length; ++i) {
            long[] newCpuTimes = new long[cpuTimes[i].length];
            for (int j = 0; j < cpuTimes[i].length; j++) {
                newCpuTimes[j] = cpuTimes[i][j] + delta1[i][j] + delta2[i][j] + delta3[i][j];
            }
            mockKernelSingleUidTimeReader(testUids[i], newCpuTimes);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.realtime, mMockClock.uptime);
        }

        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                if (procState == testProcStates[i]) {
                    long[] expectedCpuTimes = cpuTimes[i].clone();
                    for (int j = 0; j < expectedCpuTimes.length; ++j) {
                        expectedCpuTimes[j] += delta1[i][j] + delta2[i][j] + delta3[i][j]
                                + (testUids[i] == parentUid ? isolatedUidCpuTimes[j] : 0);
                    }
                    assertTrue(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], expectedCpuTimes, timeInFreqs);
                    long[] expectedScreenOffTimes = delta2[i].clone();
                    for (int j = 0; j < expectedScreenOffTimes.length; ++j) {
                        expectedScreenOffTimes[j] += delta3[i][j]
                                + (testUids[i] == parentUid ? isolatedUidCpuTimes[j] : 0);
                    }
                    assertTrue(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], expectedScreenOffTimes, timeInFreqs);
                } else {
                    assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
                }
            }
        }
    }

    @Test
    public void testUpdateCpuTimesForAllUids() {
        mBatteryStatsImpl.setOnBatteryInternal(false);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_ON, 0, 0);

        mMockClock.realtime = 1000;
        mMockClock.uptime = 1000;

        final int[] testUids = {10032, 10048, 10145, 10139};
        final int[] testProcStates = {
                PROCESS_STATE_BACKGROUND,
                PROCESS_STATE_FOREGROUND_SERVICE,
                PROCESS_STATE_TOP,
                PROCESS_STATE_CACHED
        };

        for (int i = 0; i < testUids.length; ++i) {
            BatteryStatsImpl.Uid uid = mBatteryStatsImpl.getUidStatsLocked(testUids[i]);
            uid.setProcessStateForTest(testProcStates[i], mMockClock.elapsedRealtime());
            mockKernelSingleUidTimeReader(testUids[i], new long[NUM_CPU_FREQS]);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.elapsedRealtime(), mMockClock.uptime);
        }

        final SparseArray<long[]> allUidCpuTimes = new SparseArray<>();
        long[][] allCpuTimes = {
                {938483, 4985984, 439893},
                {499, 94904, 27694},
                {302949085, 39789473, 34792839},
                {9809485, 9083475, 347889834},
        };
        for (int i = 0; i < testUids.length; ++i) {
            allUidCpuTimes.put(testUids[i], allCpuTimes[i]);
        }
        when(mKernelUidCpuFreqTimeReader.getAllUidCpuFreqTimeMs()).thenReturn(allUidCpuTimes);
        long[][] expectedCpuTimes = {
                {843598745, 397843, 32749, 99854, 23454},
                {9834, 5885, 487589, 394, 93933},
                {203984, 439, 9859, 30948, 49494},
                {9389, 858, 239, 349, 50505}
        };
        for (int i = 0; i < testUids.length; ++i) {
            mockKernelSingleUidTimeReader(testUids[i], expectedCpuTimes[i]);
        }

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        mBatteryStatsImpl.updateCpuTimesForAllUids();

        final long[] timeInFreqs = new long[NUM_CPU_FREQS];

        for (int i = 0; i < testUids.length; ++i) {
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(testUids[i]);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                if (procState == testProcStates[i]) {
                    assertTrue(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + testUids[i], expectedCpuTimes[i], timeInFreqs);
                } else {
                    assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                }
                assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
            }
        }
    }

    @Test
    public void testUpdateCpuTimesForAllUids_pccUidCpuTimes_attributedToParent() {
        mBatteryStatsImpl.setOnBatteryInternal(false);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_ON, 0, 0);

        mMockClock.realtime = 1000;
        mMockClock.uptime = 1000;

        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30032))).thenReturn(10032);

        final int[] testUids = {10032, /* pccUid=*/ 30032};
        final int[] parentUids = {10032, 10032};
        final int[] testProcStates = {
                PROCESS_STATE_BACKGROUND,
                PROCESS_STATE_BACKGROUND // Assumed to be same as parent Uid proc state
        };

        for (int i = 0; i < testUids.length; ++i) {
            if (mBatteryStatsImpl.mPowerStatsUidResolver.getOwnerUid(testUids[i]) != testUids[i]) {
                continue;
            }
            BatteryStatsImpl.Uid uid = mBatteryStatsImpl.getUidStatsLocked(testUids[i]);
            uid.setProcessStateForTest(testProcStates[i], mMockClock.elapsedRealtime());
            mockKernelSingleUidTimeReader(testUids[i], new long[NUM_CPU_FREQS]);
            mBatteryStatsImpl.updateProcStateCpuTimesLocked(testUids[i],
                    mMockClock.elapsedRealtime(), mMockClock.uptime);
        }

        final SparseArray<long[]> allUidCpuTimes = new SparseArray<>();
        long[][] allCpuTimes = {
                {938483, 4985984, 439893},
                {497, 10987, 87346},
        };
        for (int i = 0; i < testUids.length; ++i) {
            allUidCpuTimes.put(testUids[i], allCpuTimes[i]);
        }
        when(mKernelUidCpuFreqTimeReader.getAllUidCpuFreqTimeMs()).thenReturn(allUidCpuTimes);
        long[][] mockCpuTimes = {
                {843598745, 397843, 32749, 99854, 23454},
                {29874567, 1987489887, 87647, 98765, 17465},
        };
        for (int i = 0; i < testUids.length; ++i) {
            mockKernelSingleUidTimeReader(mBatteryStatsImpl
                            .mPowerStatsUidResolver.getOwnerUid(testUids[i]),
                    mockCpuTimes[i]);
        }

        long[][] expectedCpuTimes = {
                // Values for [0] differ from mockCpuTime because pccUids stats roll into this UID
                {29874567, 1987489887, 87647, 98765, 17465},
                {29874567, 1987489887, 87647, 98765, 17465},
        };

        mMockClock.realtime += 1000;
        mMockClock.uptime += 1000;

        mBatteryStatsImpl.updateCpuTimesForAllUids();

        final long[] timeInFreqs = new long[NUM_CPU_FREQS];

        for (int i = 0; i < testUids.length; ++i) {
            final int parentUid = mBatteryStatsImpl.mPowerStatsUidResolver.getOwnerUid(testUids[i]);
            assertEquals(parentUids[i], parentUid);
            final BatteryStats.Uid u = mBatteryStatsImpl.getUidStats().get(parentUid);
            for (int procState = 0; procState < NUM_PROCESS_STATE; ++procState) {
                if (procState == testProcStates[i]) {
                    assertTrue(u.getCpuFreqTimes(timeInFreqs, procState));
                    assertArrayEquals("Uid=" + parentUid, expectedCpuTimes[i], timeInFreqs);
                } else {
                    assertFalse(u.getCpuFreqTimes(timeInFreqs, procState));
                }
                assertFalse(u.getScreenOffCpuFreqTimes(timeInFreqs, procState));
            }
        }
    }

    private void mockKernelSingleUidTimeReader(int testUid, long[] cpuTimes) {
        doAnswer(invocation -> {
            LongArrayMultiStateCounter counter = invocation.getArgument(1);
            long timestampMs = invocation.getArgument(2);
            counter.updateValues(cpuTimes, timestampMs);
            return null;
        }).when(mKernelSingleUidTimeReader).addDelta(eq(testUid),
                any(LongArrayMultiStateCounter.class), anyLong());
    }

    private void mockKernelSingleUidTimeReader(int testUid, long[] cpuTimes, long[] delta) {
        doAnswer(invocation -> {
            LongArrayMultiStateCounter counter = invocation.getArgument(1);
            long timestampMs = invocation.getArgument(2);
            long[] deltaOut = invocation.getArgument(3);
            counter.updateValues(cpuTimes, timestampMs);
            System.arraycopy(delta, 0, deltaOut, 0, delta.length);
            return null;
        }).when(mKernelSingleUidTimeReader).addDelta(eq(testUid),
                any(LongArrayMultiStateCounter.class), anyLong(),
                any(long[].class));
    }

    @Test
    public void testMulticastWakelockAcqRel() {
        final int testUid = 10032;
        final int acquireTimeMs = 1000;
        final int releaseTimeMs = 1005;
        final int currentTimeMs = 1011;

        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        // Create a Uid Object
        final BatteryStats.Uid u = mBatteryStatsImpl.getUidStatsLocked(testUid);
        assertNotNull(u);

        // Acquire and release the lock
        u.noteWifiMulticastEnabledLocked(acquireTimeMs);
        u.noteWifiMulticastDisabledLocked(releaseTimeMs);

        // Get the total acquisition time
        long totalTime = u.getWifiMulticastTime(currentTimeMs * 1000,
                BatteryStats.STATS_SINCE_CHARGED);
        assertEquals("Miscalculations of Multicast wakelock acquisition time",
                (releaseTimeMs - acquireTimeMs) * 1000, totalTime);
    }

    @Test
    public void testMulticastWakelockAcqNoRel() {
        final int testUid = 10032;
        final int acquireTimeMs = 1000;
        final int currentTimeMs = 1011;

        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        // Create a Uid Object
        final BatteryStats.Uid u = mBatteryStatsImpl.getUidStatsLocked(testUid);
        assertNotNull(u);

        // Acquire the lock
        u.noteWifiMulticastEnabledLocked(acquireTimeMs);

        // Get the total acquisition time
        long totalTime = u.getWifiMulticastTime(currentTimeMs * 1000,
                BatteryStats.STATS_SINCE_CHARGED);
        assertEquals("Miscalculations of Multicast wakelock acquisition time",
                (currentTimeMs - acquireTimeMs) * 1000, totalTime);
    }

    @Test
    public void testMulticastWakelockAcqAcqRelRel() {
        final int testUid = 10032;
        final int acquireTimeMs_1 = 1000;
        final int acquireTimeMs_2 = 1002;

        final int releaseTimeMs_1 = 1005;
        final int releaseTimeMs_2 = 1009;
        final int currentTimeMs = 1011;

        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        // Create a Uid Object
        final BatteryStats.Uid u = mBatteryStatsImpl.getUidStatsLocked(testUid);
        assertNotNull(u);

        // Acquire and release the lock (twice in nested way)
        u.noteWifiMulticastEnabledLocked(acquireTimeMs_1);
        u.noteWifiMulticastEnabledLocked(acquireTimeMs_2);

        u.noteWifiMulticastDisabledLocked(releaseTimeMs_1);
        u.noteWifiMulticastDisabledLocked(releaseTimeMs_2);

        // Get the total acquisition time
        long totalTime = u.getWifiMulticastTime(currentTimeMs * 1000,
                BatteryStats.STATS_SINCE_CHARGED);
        assertEquals("Miscalculations of Multicast wakelock acquisition time",
                (releaseTimeMs_2 - acquireTimeMs_1) * 1000, totalTime);
    }

    @Test
    public void testMulticastWakelockAcqRelAcqRel() {
        final int testUid = 10032;
        final int acquireTimeMs_1 = 1000;
        final int acquireTimeMs_2 = 1005;

        final int releaseTimeMs_1 = 1002;
        final int releaseTimeMs_2 = 1009;
        final int currentTimeMs = 1011;

        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        // Create a Uid Object
        final BatteryStats.Uid u = mBatteryStatsImpl.getUidStatsLocked(testUid);
        assertNotNull(u);

        // Acquire and release the lock (twice)
        u.noteWifiMulticastEnabledLocked(acquireTimeMs_1);
        u.noteWifiMulticastDisabledLocked(releaseTimeMs_1);

        u.noteWifiMulticastEnabledLocked(acquireTimeMs_2);
        u.noteWifiMulticastDisabledLocked(releaseTimeMs_2);

        // Get the total acquisition time
        long totalTime = u.getWifiMulticastTime(currentTimeMs * 1000,
                BatteryStats.STATS_SINCE_CHARGED);
        assertEquals("Miscalculations of Multicast wakelock acquisition time",
                ((releaseTimeMs_1 - acquireTimeMs_1) + (releaseTimeMs_2 - acquireTimeMs_2))
                        * 1000, totalTime);
    }

    private void addIsolatedUid(int parentUid, int childUid) {
        final BatteryStatsImpl.Uid u = mBatteryStatsImpl.getUidStatsLocked(parentUid);
        u.addIsolatedUid(childUid);
    }

    @Test
    public void testGetWakeLockStats() {
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        // First wakelock, acquired once, not currently held
        mMockClock.realtime = 1000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10100, 100, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 3000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10100, 100, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL);

        // Second wakelock, acquired twice, still held
        mMockClock.realtime = 4000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 5000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 6000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        // Third and fourth wakelocks, overlapped with each other.
        mMockClock.realtime = 7000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10300, 102, null, "wakeLock3", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 8000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10400, 103, null, "wakeLock4", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 9000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10400, 103, null, "wakeLock4", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 10000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10400, 104, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 11000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10400, 104, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 12000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10300, 102, null, "wakeLock3", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 13000;

        // Verify un-aggregated wakelocks.
        WakeLockStats wakeLockStats = mBatteryStatsImpl.getWakeLockStats();
        List<WakeLockStats.WakeLock> wakeLockList = wakeLockStats.getWakeLocks();
        assertThat(wakeLockList).hasSize(4);

        WakeLockStats.WakeLock wakeLock1 = getWakeLockFromList(wakeLockList, 10100, "wakeLock1");
        assertThat(wakeLock1.isAggregated).isFalse();
        assertThat(wakeLock1.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock1.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        assertThat(wakeLock1.totalWakeLockData.totalTimeHeldMs).isEqualTo(2000); // 3000-1000

        WakeLockStats.WakeLock wakeLock3 = getWakeLockFromList(wakeLockList, 10300, "wakeLock3");
        assertThat(wakeLock3.isAggregated).isFalse();
        assertThat(wakeLock3.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock3.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        // (8000-7000)/2 + (9000-8000)/3 + (10000-9000)/2 + (11000-10000)/3 + (12000-11000)/2
        assertThat(wakeLock3.totalWakeLockData.totalTimeHeldMs).isEqualTo(2166);

        WakeLockStats.WakeLock wakeLock4 = getWakeLockFromList(wakeLockList, 10400, "wakeLock4");
        assertThat(wakeLock4.isAggregated).isFalse();
        assertThat(wakeLock4.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock4.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        assertThat(wakeLock4.totalWakeLockData.totalTimeHeldMs).isEqualTo(333); // (9000-8000)/3

        WakeLockStats.WakeLock wakeLock5 = getWakeLockFromList(wakeLockList, 10400, "wakeLock5");
        assertThat(wakeLock5.isAggregated).isFalse();
        assertThat(wakeLock5.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock5.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        assertThat(wakeLock5.totalWakeLockData.totalTimeHeldMs).isEqualTo(333); // (11000-10000)/3

        // Verify aggregated wakelocks.
        List<WakeLockStats.WakeLock> aggregatedWakeLockList =
                wakeLockStats.getAggregatedWakeLocks();
        assertThat(aggregatedWakeLockList).hasSize(4);

        WakeLockStats.WakeLock aggregatedWakeLock1 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10100);
        assertThat(aggregatedWakeLock1.isAggregated).isTrue();
        assertThat(aggregatedWakeLock1.totalWakeLockData.timesAcquired).isEqualTo(1);
        // Not currently held
        assertThat(aggregatedWakeLock1.totalWakeLockData.timeHeldMs).isEqualTo(0);
        // 3000-1000
        assertThat(aggregatedWakeLock1.totalWakeLockData.totalTimeHeldMs).isEqualTo(2000);

        WakeLockStats.WakeLock aggregatedWakeLock2 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10200);
        assertThat(aggregatedWakeLock2.isAggregated).isTrue();
        assertThat(aggregatedWakeLock2.totalWakeLockData.timesAcquired).isEqualTo(2);
        assertThat(aggregatedWakeLock2.totalWakeLockData.timeHeldMs).isEqualTo(7000); // 13000-6000
        // (5000-4000) + (13000-6000)
        assertThat(aggregatedWakeLock2.totalWakeLockData.totalTimeHeldMs)
                .isEqualTo(8000);

        WakeLockStats.WakeLock aggregatedWakeLock3 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10300);
        assertThat(aggregatedWakeLock3.isAggregated).isTrue();
        assertThat(aggregatedWakeLock3.totalWakeLockData.timesAcquired).isEqualTo(1);
        // Not currently held
        assertThat(aggregatedWakeLock3.totalWakeLockData.timeHeldMs).isEqualTo(0);
        // 12000-7000
        assertThat(aggregatedWakeLock3.totalWakeLockData.totalTimeHeldMs).isEqualTo(5000);

        WakeLockStats.WakeLock aggregatedWakeLock4 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10400);
        assertThat(aggregatedWakeLock4.isAggregated).isTrue();
        assertThat(aggregatedWakeLock4.totalWakeLockData.timesAcquired).isEqualTo(2);
        // Not currently held
        assertThat(aggregatedWakeLock4.totalWakeLockData.timeHeldMs).isEqualTo(0);
        assertThat(aggregatedWakeLock4.totalWakeLockData.totalTimeHeldMs)
                .isEqualTo(2000); // (9000-8000) + (11000-10000)
    }

    @Test
    public void testGetWakeLockStats_pccUidAcquiresWakeLock_statsAttributedToParentApp() {
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30100))).thenReturn(10100);

        // First wakelock, acquired once, not currently held
        mMockClock.realtime = 1000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10100, 100, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 3000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10100, 100, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL);

        // First wakelock, acquired once by PCC UID, not currently held
        // PCC UID Stats roll up in parent UID - 10100
        mMockClock.realtime = 3200;
        mBatteryStatsImpl.noteStartWakeLocked(
                30100, 300, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 3400;
        mBatteryStatsImpl.noteStopWakeLocked(
                30100, 300, null, "wakeLock1", null, BatteryStats.WAKE_TYPE_PARTIAL);

        // Second wakelock, acquired twice, still held
        mMockClock.realtime = 4000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 5000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 6000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10200, 101, null, "wakeLock2", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        // Third and fourth wakelocks, overlapped with each other.
        mMockClock.realtime = 7000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10300, 102, null, "wakeLock3", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 8000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10400, 103, null, "wakeLock4", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 9000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10400, 103, null, "wakeLock4", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 10000;
        mBatteryStatsImpl.noteStartWakeLocked(
                10400, 104, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 11000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10400, 104, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL);

        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30400))).thenReturn(10400);
        // PCC UID Stats roll up in parent UID - 10400
        mMockClock.realtime = 11200;
        mBatteryStatsImpl.noteStartWakeLocked(
                30400, 304, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL, false);

        mMockClock.realtime = 11400;
        mBatteryStatsImpl.noteStopWakeLocked(
                30400, 304, null, "wakeLock5", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 12000;
        mBatteryStatsImpl.noteStopWakeLocked(
                10300, 102, null, "wakeLock3", null, BatteryStats.WAKE_TYPE_PARTIAL);

        mMockClock.realtime = 13000;

        // Verify un-aggregated wakelocks.
        WakeLockStats wakeLockStats = mBatteryStatsImpl.getWakeLockStats();
        List<WakeLockStats.WakeLock> wakeLockList = wakeLockStats.getWakeLocks();
        assertThat(wakeLockList).hasSize(4);

        WakeLockStats.WakeLock wakeLock1 = getWakeLockFromList(wakeLockList, 10100, "wakeLock1");
        assertThat(wakeLock1.isAggregated).isFalse();
        assertThat(wakeLock1.totalWakeLockData.timesAcquired).isEqualTo(2);
        assertThat(wakeLock1.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        // 3000-1000 + 3400 - 3200
        assertThat(wakeLock1.totalWakeLockData.totalTimeHeldMs).isEqualTo(2200);

        WakeLockStats.WakeLock wakeLock3 = getWakeLockFromList(wakeLockList, 10300, "wakeLock3");
        assertThat(wakeLock3.isAggregated).isFalse();
        assertThat(wakeLock3.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock3.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        // (8000-7000)/2 + (9000-8000)/3 + (10000-9000)/2 + (11000-10000)/3 + (11200-11000)/2 +
        // (11400-11200)/3 + (12000-11400)/2
        assertThat(wakeLock3.totalWakeLockData.totalTimeHeldMs).isEqualTo(2133);

        WakeLockStats.WakeLock wakeLock4 = getWakeLockFromList(wakeLockList, 10400, "wakeLock4");
        assertThat(wakeLock4.isAggregated).isFalse();
        assertThat(wakeLock4.totalWakeLockData.timesAcquired).isEqualTo(1);
        assertThat(wakeLock4.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        assertThat(wakeLock4.totalWakeLockData.totalTimeHeldMs).isEqualTo(333); // (9000-8000)/3

        WakeLockStats.WakeLock wakeLock5 = getWakeLockFromList(wakeLockList, 10400, "wakeLock5");
        assertThat(wakeLock5.isAggregated).isFalse();
        assertThat(wakeLock5.totalWakeLockData.timesAcquired).isEqualTo(2);
        assertThat(wakeLock5.totalWakeLockData.timeHeldMs).isEqualTo(0); // Not currently held
        assertThat(wakeLock5.totalWakeLockData.totalTimeHeldMs).isEqualTo(
                399); // (11000-10000)/3 + (11400-12000)/3

        // Verify aggregated wakelocks.
        List<WakeLockStats.WakeLock> aggregatedWakeLockList =
                wakeLockStats.getAggregatedWakeLocks();
        assertThat(aggregatedWakeLockList).hasSize(4);

        WakeLockStats.WakeLock aggregatedWakeLock1 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10100);
        assertThat(aggregatedWakeLock1.isAggregated).isTrue();
        assertThat(aggregatedWakeLock1.totalWakeLockData.timesAcquired).isEqualTo(2);
        // Not currently held
        assertThat(aggregatedWakeLock1.totalWakeLockData.timeHeldMs).isEqualTo(0);
        // 3000-1000 + (3400-3200)
        assertThat(aggregatedWakeLock1.totalWakeLockData.totalTimeHeldMs).isEqualTo(2200);

        WakeLockStats.WakeLock aggregatedWakeLock2 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10200);
        assertThat(aggregatedWakeLock2.isAggregated).isTrue();
        assertThat(aggregatedWakeLock2.totalWakeLockData.timesAcquired).isEqualTo(2);
        assertThat(aggregatedWakeLock2.totalWakeLockData.timeHeldMs).isEqualTo(7000); // 13000-6000
        // (5000-4000) + (13000-6000)
        assertThat(aggregatedWakeLock2.totalWakeLockData.totalTimeHeldMs)
                .isEqualTo(8000);

        WakeLockStats.WakeLock aggregatedWakeLock3 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10300);
        assertThat(aggregatedWakeLock3.isAggregated).isTrue();
        assertThat(aggregatedWakeLock3.totalWakeLockData.timesAcquired).isEqualTo(1);
        // Not currently held
        assertThat(aggregatedWakeLock3.totalWakeLockData.timeHeldMs).isEqualTo(0);
        // 12000-7000
        assertThat(aggregatedWakeLock3.totalWakeLockData.totalTimeHeldMs).isEqualTo(5000);

        WakeLockStats.WakeLock aggregatedWakeLock4 =
                getAggregatedWakeLockFromList(aggregatedWakeLockList, 10400);
        assertThat(aggregatedWakeLock4.isAggregated).isTrue();
        assertThat(aggregatedWakeLock4.totalWakeLockData.timesAcquired).isEqualTo(3);
        // Not currently held
        assertThat(aggregatedWakeLock4.totalWakeLockData.timeHeldMs).isEqualTo(0);
        assertThat(aggregatedWakeLock4.totalWakeLockData.totalTimeHeldMs)
                .isEqualTo(2200); // (9000-8000) + (11000-10000) + (11400-11200)
    }

    private WakeLockStats.WakeLock getAggregatedWakeLockFromList(
            List<WakeLockStats.WakeLock> wakeLockList, final int uid) {
        return getWakeLockFromList(wakeLockList, uid, WakeLockStats.WakeLock.NAME_AGGREGATED);
    }

    private WakeLockStats.WakeLock getWakeLockFromList(
            List<WakeLockStats.WakeLock> wakeLockList, final int uid, final String name) {
        return wakeLockList.stream()
                .filter(wl -> wl.uid == uid && wl.name.equals(name))
                .findFirst()
                .get();
    }

    @Test
    public void kernelWakelocks() {
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        mKernelWakelockStats.put("lock1", new KernelWakelockStats.Entry(42, 1000, 314, 0));
        mKernelWakelockStats.put("lock2", new KernelWakelockStats.Entry(6, 2000, 0, 0));

        mMockClock.realtime = 5000;

        // The fist call makes a snapshot of the initial state of the wakelocks
        mBatteryStatsImpl.updateKernelWakelocksLocked(mMockClock.realtime * 1000);

        assertThat(mBatteryStatsImpl.getKernelWakelockStats()).hasSize(2);

        mMockClock.realtime += 2000;

        assertThatKernelWakelockTotalTime("lock1").isEqualTo(314);  // active
        assertThatKernelWakelockTotalTime("lock2").isEqualTo(0);        // inactive

        mKernelWakelockStats.put("lock1", new KernelWakelockStats.Entry(43, 1100, 414, 0));
        mKernelWakelockStats.put("lock2", new KernelWakelockStats.Entry(6, 2222, 0, 0));

        mMockClock.realtime += 3000;

        // Compute delta from the initial snapshot
        mBatteryStatsImpl.updateKernelWakelocksLocked(mMockClock.realtime * 1000);

        mMockClock.realtime += 4000;

        assertThatKernelWakelockTotalTime("lock1").isEqualTo(414);

        // Wake lock not active. Expect relative total time as reported by Kernel:
        // 2_222 - 2_000 = 222
        assertThatKernelWakelockTotalTime("lock2").isEqualTo(222);
    }

    private LongSubject assertThatKernelWakelockTotalTime(String name) {
        return assertWithMessage("Kernel wakelock " + name + " at " + mMockClock.realtime)
                .that(mBatteryStatsImpl.getKernelWakelockStats().get(name)
                        .getTotalTimeLocked(mMockClock.realtime * 1000, 0));
    }

    @Test
    public void testGetBluetoothBatteryStats() {
        when(mPowerProfile.getAveragePower(
                PowerProfile.POWER_BLUETOOTH_CONTROLLER_OPERATING_VOLTAGE)).thenReturn(3.0);
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        final WorkSource ws = new WorkSource(10042);
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, false, 1000, 1000);
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, false, 5000, 5000);
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, true, 6000, 6000);
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, true, 9000, 9000);
        mBatteryStatsImpl.noteBluetoothScanResultsFromSourceLocked(ws, 42, 9000, 9000);

        BluetoothActivityEnergyInfo info = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 1000,
                /* controllerTxTimeMs= */ 9000,
                /* controllerRxTimeMs= */ 8000,
                /* controllerIdleTimeMs= */ 12000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10042, /* rxBytes= */ 3000, /* txBytes= */ 4000),
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 5000, /* txBytes= */ 8000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info, 1000, 1000);

        BluetoothBatteryStats stats =
                mBatteryStatsImpl.getBluetoothBatteryStats();
        assertThat(stats.getUidStats()).hasSize(2);

        final BluetoothBatteryStats.UidStats uidStats =
                stats.getUidStats().stream().filter(u -> u.uid == 10042).findFirst().get();
        assertThat(uidStats.scanTimeMs).isEqualTo(7000);  // 4000+3000
        assertThat(uidStats.unoptimizedScanTimeMs).isEqualTo(3000);
        assertThat(uidStats.scanResultCount).isEqualTo(42);
        assertThat(uidStats.rxTimeMs).isEqualTo(7375);  // Some scan time is treated as RX
        assertThat(uidStats.txTimeMs).isEqualTo(7666);  // Some scan time is treated as TX
    }

    @Test
    @EnableFlags(Flags.FLAG_BATTERY_STATS_BLUETOOTH_SCAN_TIMER_FIX)
    public void testRetrieveBluetoothScanTimes() {
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        final WorkSource ws = new WorkSource(10042);
        final WorkSource ws2 = new WorkSource(10043);

        // UID 10042 starts scanning
        mMockClock.uptime = 1000;
        mMockClock.realtime = 1000;
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, false,
                mMockClock.realtime, mMockClock.uptime);

        // UID 10043 starts scanning
        mMockClock.uptime = 2000;
        mMockClock.realtime = 2000;
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws2, false,
                mMockClock.realtime, mMockClock.uptime);

        // UID 10042 stops scanning (duration 4000)
        mMockClock.uptime = 5000;
        mMockClock.realtime = 5000;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, false,
                mMockClock.realtime, mMockClock.uptime);

        // UID 10043 stops scanning (duration 6000)
        mMockClock.uptime = 8000;
        mMockClock.realtime = 8000;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws2, false,
                mMockClock.realtime, mMockClock.uptime);

        final SparseLongArray uidScanTimes = new SparseLongArray();
        mBatteryStatsImpl.retrieveBluetoothScanTimesLocked(
                new BluetoothPowerStatsCollector.BluetoothStatsRetriever.Callback() {
                    @Override
                    public void onBluetoothScanTime(int uid, long scanTimeMs) {
                        uidScanTimes.put(uid, scanTimeMs);
                    }
                });

        // When multiple apps scan for Bluetooth at the exact same time, the TimerPool divides the
        // elapsed time equally among all active scanners. This prevents the system from counting
        // the same second of hardware radio time multiple times, which would over-attribute energy
        // usage.

        // UID 10042 scanned: 1000 ms alone (1000-2000) + 1500 ms shared (2000-5000)
        assertThat(uidScanTimes.get(10042)).isEqualTo(2500);

        // UID 10043 scanned: 1500 ms shared (2000-5000) + 3000 ms alone (5000-8000)
        assertThat(uidScanTimes.get(10043)).isEqualTo(4500);
    }

    @Test
    public void testGetBluetoothBatteryStats_pccUidBluetoothStats_statsAttributedToParentApp() {
        when(mPowerProfile.getAveragePower(
                PowerProfile.POWER_BLUETOOTH_CONTROLLER_OPERATING_VOLTAGE)).thenReturn(3.0);
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30042))).thenReturn(10042);

        final WorkSource ws = new WorkSource(10042);

        // UID 10042 starts scanning
        mMockClock.realtime = 1000;
        mMockClock.uptime = 1000;
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, false,
                mMockClock.uptime, mMockClock.realtime);

        // UID 10042 stops scanning (duration 4000)
        mMockClock.realtime = 5000;
        mMockClock.uptime = 5000;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, false,
                mMockClock.uptime, mMockClock.realtime);

        // UID 10042 starts scanning (unoptimized = true)
        mMockClock.realtime = 6000;
        mMockClock.uptime = 6000;
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, true,
                mMockClock.uptime, mMockClock.realtime);

        // UID 10042 stops scanning (duration 3000)
        mMockClock.realtime = 9000;
        mMockClock.uptime = 9000;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, true,
                mMockClock.uptime, mMockClock.realtime);

        // UID 10042 reports 42 scan results
        mBatteryStatsImpl.noteBluetoothScanResultsFromSourceLocked(ws, 42,
                mMockClock.uptime, mMockClock.realtime);

        final WorkSource pccUidWs = new WorkSource(30042);

        // UID 30042 stops scanning (redundant stop, unoptimized = false)
        mMockClock.realtime = 9200;
        mMockClock.uptime = 9200;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(pccUidWs, false,
                mMockClock.uptime, mMockClock.realtime);

        // UID 30042 starts scanning (unoptimized = true)
        mMockClock.realtime = 9400;
        mMockClock.uptime = 9400;
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(pccUidWs, true,
                mMockClock.uptime, mMockClock.realtime);

        // UID 30042 stops scanning (duration 200)
        mMockClock.realtime = 9600;
        mMockClock.uptime = 9600;
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(pccUidWs, true,
                mMockClock.uptime, mMockClock.realtime);

        // UID 30042 reports 1 scan result
        mMockClock.realtime = 10000;
        mMockClock.uptime = 10000;
        mBatteryStatsImpl.noteBluetoothScanResultsFromSourceLocked(pccUidWs, 1,
                mMockClock.uptime, mMockClock.realtime);

        BluetoothActivityEnergyInfo info = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 10000,
                /* controllerTxTimeMs= */ 9000,
                /* controllerRxTimeMs= */ 8000,
                /* controllerIdleTimeMs= */ 12000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10042, /* rxBytes= */ 3000, /* txBytes= */ 4000),
                createUidTraffic(/* appUid= */ 30042, /* rxBytes= */ 5000, /* txBytes= */ 8000),
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 5000, /* txBytes= */ 8000)
        );

        mBatteryStatsImpl.updateBluetoothStateLocked(info, mMockClock.uptime, mMockClock.realtime);

        BluetoothBatteryStats stats =
                mBatteryStatsImpl.getBluetoothBatteryStats();
        assertThat(stats.getUidStats()).hasSize(1);

        final BluetoothBatteryStats.UidStats uidStats = stats.getUidStats().get(0);
        assertThat(uidStats.uid).isEqualTo(10042);
        assertThat(uidStats.scanTimeMs).isEqualTo(7200);
        assertThat(uidStats.unoptimizedScanTimeMs).isEqualTo(3200);
        assertThat(uidStats.scanResultCount).isEqualTo(43);
        assertThat(uidStats.rxTimeMs).isEqualTo(0);
        assertThat(uidStats.txTimeMs).isEqualTo(0);
    }

    private void startBluetoothScan(WorkSource ws, long timeMs) {
        mMockClock.realtime = timeMs;
        mMockClock.uptime = timeMs;
        // isUnoptimized is hardcoded to false because this test suite focuses on global duration
        // tracking rather than unoptimized scan differences.
        mBatteryStatsImpl.noteBluetoothScanStartedFromSourceLocked(ws, /* isUnoptimized= */ false,
                /* elapsedRealtimeMs= */ timeMs, /* uptimeMs= */ timeMs);
    }

    private void stopBluetoothScan(WorkSource ws, long timeMs) {
        mMockClock.realtime = timeMs;
        mMockClock.uptime = timeMs;
        // isUnoptimized is hardcoded to false because this test suite focuses on global duration
        // tracking rather than unoptimized scan differences.
        mBatteryStatsImpl.noteBluetoothScanStoppedFromSourceLocked(ws, /* isUnoptimized= */ false,
                /* elapsedRealtimeMs= */ timeMs, /* uptimeMs= */ timeMs);
    }

    @Test
    public void testGetBluetoothScanTime() {
        final int uid1 = 10042;
        final int uid2 = 10043;

        mBatteryStatsImpl.setOnBatteryInternal(/* onBatteryInternal= */ true);
        mBatteryStatsImpl.updateTimeBasesLocked(/* batteryConnectionChanged= */ true,
                Display.STATE_OFF, /* uptimeUs= */ 0, /* realtimeUs= */ 0);

        final WorkSource ws1 = new WorkSource(uid1);
        final WorkSource ws2 = new WorkSource(uid2);

        startBluetoothScan(ws1, /* timeMs= */ 1_000);
        startBluetoothScan(ws2, /* timeMs= */ 2_000);
        stopBluetoothScan(ws1, /* timeMs= */ 3_000);
        stopBluetoothScan(ws2, /* timeMs= */ 4_000);

        // Global scan time should be 3000ms (from 1000 to 4000)
        long scanTimeUs = mBatteryStatsImpl.getBluetoothScanTime(
                /* realtimeUs= */ mMockClock.realtime * 1_000, BatteryStats.STATS_SINCE_CHARGED);
        assertThat(scanTimeUs).isEqualTo(3_000 * 1_000);
    }

    @Test
    public void testNoteResetBluetoothScanLocked() {
        final int uid = 10042;

        mBatteryStatsImpl.setOnBatteryInternal(/* onBatteryInternal= */ true);
        mBatteryStatsImpl.updateTimeBasesLocked(/* batteryConnectionChanged= */ true,
                Display.STATE_OFF, /* uptimeUs= */ 0, /* realtimeUs= */ 0);

        final WorkSource ws = new WorkSource(uid);

        startBluetoothScan(ws, /* timeMs= */ 1_000);

        mMockClock.realtime = 3_000;
        mMockClock.uptime = 3_000;
        mBatteryStatsImpl.noteResetBluetoothScanLocked(
                /* elapsedRealtimeMs= */ mMockClock.realtime,
                /* uptimeMs= */ mMockClock.uptime);

        // Global scan time should be 2000ms (from 1000 to 3000)
        long scanTimeUs = mBatteryStatsImpl.getBluetoothScanTime(
                /* realtimeUs= */ mMockClock.realtime * 1_000, BatteryStats.STATS_SINCE_CHARGED);
        assertThat(scanTimeUs).isEqualTo(2_000 * 1_000);

        // Further time should not be counted since the scan was reset
        mMockClock.realtime = 5_000;
        mMockClock.uptime = 5_000;
        scanTimeUs = mBatteryStatsImpl.getBluetoothScanTime(
                /* realtimeUs= */ mMockClock.realtime * 1_000, BatteryStats.STATS_SINCE_CHARGED);
        assertThat(scanTimeUs).isEqualTo(2_000 * 1_000);
    }

    /** A regression test for b/266128651 */
    @Test
    public void testGetNetworkActivityBytes_multipleUpdates() {
        when(mPowerProfile.getAveragePower(
                PowerProfile.POWER_BLUETOOTH_CONTROLLER_OPERATING_VOLTAGE)).thenReturn(3.0);
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        BluetoothActivityEnergyInfo info1 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 10_000,
                /* controllerTxTimeMs= */ 9_000,
                /* controllerRxTimeMs= */ 8_000,
                /* controllerIdleTimeMs= */ 2_000,
                /* uidTraffic...= */
                createUidTraffic(
                        /* appUid= */ 10_042, /* rxBytes= */ 3_000, /* txBytes= */ 4_000),
                createUidTraffic(
                        /* appUid= */ 10_043, /* rxBytes= */ 5_000, /* txBytes= */ 8_000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info1, 1_000, 1_000);

        long totalRx1 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx1 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        assertThat(totalRx1).isEqualTo(8000);  // 3000 + 5000
        assertThat(totalTx1).isEqualTo(12000);  // 4000 + 8000

        BluetoothActivityEnergyInfo info2 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 20000,
                /* controllerTxTimeMs= */ 19000,
                /* controllerRxTimeMs= */ 18000,
                /* controllerIdleTimeMs= */ 3000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 6000, /* txBytes= */ 9500),
                createUidTraffic(/* appUid= */ 10044, /* rxBytes= */ 7000, /* txBytes= */ 9000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info2, 2000, 2000);

        long totalRx2 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx2 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        assertThat(totalRx2).isEqualTo(16000);  // 3000 + 6000 (updated) + 7000 (new)
        assertThat(totalTx2).isEqualTo(22500);  // 4000 + 9500 (updated) + 9000 (new)

        BluetoothActivityEnergyInfo info3 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 30000,
                /* controllerTxTimeMs= */ 20000,
                /* controllerRxTimeMs= */ 20000,
                /* controllerIdleTimeMs= */ 4000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 7000, /* txBytes= */ 9900),
                createUidTraffic(/* appUid= */ 10044, /* rxBytes= */ 8000, /* txBytes= */ 10000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info3, 2000, 2000);

        long totalRx3 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx3 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        assertThat(totalRx3).isEqualTo(18000);  // 3000 + 7000 (updated) + 8000 (updated)
        assertThat(totalTx3).isEqualTo(23900);  // 4000 + 9900 (updated) + 10000 (updated)
    }

    @Test
    public void testGetNetworkActivityBytes_multipleUpdatesWithPccUid() {
        when(mPowerProfile.getAveragePower(
                PowerProfile.POWER_BLUETOOTH_CONTROLLER_OPERATING_VOLTAGE)).thenReturn(3.0);

        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30042))).thenReturn(10042);
        when(mPackageManager.getAppUidForPrivateComputeCoreUid(eq(30043))).thenReturn(10043);

        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        BluetoothActivityEnergyInfo info1 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 10000,
                /* controllerTxTimeMs= */ 9000,
                /* controllerRxTimeMs= */ 8000,
                /* controllerIdleTimeMs= */ 2000,
                /* uidTraffic= */
                createUidTraffic(/* appUid= */ 10042, /* rxBytes= */ 1000, /* txBytes= */ 4000),
                createUidTraffic(/* appUid= */ 30042, /* rxBytes= */ 2000, /* txBytes= */ 4000),
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 5000, /* txBytes= */ 8000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info1, 1000, 1000);

        long totalRx1 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx1 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        assertThat(totalRx1).isEqualTo(8000);  // 1000 + 2000 + 5000
        assertThat(totalTx1).isEqualTo(16000);  // 4000 + 4000 + 8000

        BluetoothActivityEnergyInfo info2 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 20000,
                /* controllerTxTimeMs= */ 19000,
                /* controllerRxTimeMs= */ 18000,
                /* controllerIdleTimeMs= */ 3000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 5000, /* txBytes= */ 4000),
                createUidTraffic(/* appUid= */ 30043, /* rxBytes= */ 1000, /* txBytes= */ 5500),
                createUidTraffic(/* appUid= */ 10044, /* rxBytes= */ 7000, /* txBytes= */ 9000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info2, 2000, 2000);

        long totalRx2 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx2 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        assertThat(totalRx2).isEqualTo(16000);  // 3000 + 6000 (updated) + 7000 (new)
        assertThat(totalTx2).isEqualTo(26500);  // 8000 + 9500 (updated) + 9000 (new)

        BluetoothActivityEnergyInfo info3 = createBluetoothActivityEnergyInfo(
                /* timestamp= */ 30000,
                /* controllerTxTimeMs= */ 20000,
                /* controllerRxTimeMs= */ 20000,
                /* controllerIdleTimeMs= */ 4000,
                /* controllerEnergyUsed= */
                createUidTraffic(/* appUid= */ 10043, /* rxBytes= */ 7000, /* txBytes= */ 9900),
                createUidTraffic(/* appUid= */ 10044, /* rxBytes= */ 8000, /* txBytes= */ 10000));

        mBatteryStatsImpl.updateBluetoothStateLocked(info3, 2000, 2000);

        long totalRx3 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_RX_DATA, BatteryStats.STATS_SINCE_CHARGED);
        long totalTx3 = mBatteryStatsImpl.getNetworkActivityBytes(
                BatteryStats.NETWORK_BT_TX_DATA, BatteryStats.STATS_SINCE_CHARGED);

        // 3000 + 1000 (for uid 30043) + 7000 (updated) + 8000 (updated)
        assertThat(totalRx3).isEqualTo(19000);
        // 8000 + 5500 (for uid 10043) + 9900 (updated) + 10000 (updated)
        assertThat(totalTx3).isEqualTo(33400);
    }

    private UidTraffic createUidTraffic(int appUid, long rxBytes, long txBytes) {
        if (RavenwoodRule.isOnRavenwood()) {
            UidTraffic uidTraffic = mock(UidTraffic.class);
            when(uidTraffic.getUid()).thenReturn(appUid);
            when(uidTraffic.getRxBytes()).thenReturn(rxBytes);
            when(uidTraffic.getTxBytes()).thenReturn(txBytes);
            return uidTraffic;
        } else {
            final Parcel parcel = Parcel.obtain();
            parcel.writeInt(appUid); // mAppUid
            parcel.writeLong(rxBytes); // mRxBytes
            parcel.writeLong(txBytes); // mTxBytes
            parcel.setDataPosition(0);
            UidTraffic uidTraffic = UidTraffic.CREATOR.createFromParcel(parcel);
            parcel.recycle();
            return uidTraffic;
        }
    }

    private BluetoothActivityEnergyInfo createBluetoothActivityEnergyInfo(
            long timestamp,
            long controllerTxTimeMs,
            long controllerRxTimeMs,
            long controllerIdleTimeMs,
            UidTraffic... uidTraffic) {
        if (RavenwoodRule.isOnRavenwood()) {
            BluetoothActivityEnergyInfo info = mock(BluetoothActivityEnergyInfo.class);
            when(info.getTimestampMillis()).thenReturn(timestamp);
            when(info.getControllerTxTimeMillis()).thenReturn(controllerTxTimeMs);
            when(info.getControllerRxTimeMillis()).thenReturn(controllerRxTimeMs);
            when(info.getControllerIdleTimeMillis()).thenReturn(controllerIdleTimeMs);
            when(info.getControllerEnergyUsed()).thenReturn(0L);
            when(info.getUidTraffic()).thenReturn(ImmutableList.copyOf(uidTraffic));
            return info;
        } else {
            Parcel parcel = Parcel.obtain();
            parcel.writeLong(timestamp); // mTimestamp
            parcel.writeInt(BluetoothActivityEnergyInfo.BT_STACK_STATE_STATE_ACTIVE);
            parcel.writeLong(controllerTxTimeMs); // mControllerTxTimeMs;
            parcel.writeLong(controllerRxTimeMs); // mControllerRxTimeMs;
            parcel.writeLong(controllerIdleTimeMs); // mControllerIdleTimeMs;
            parcel.writeLong(0); // mControllerEnergyUsed;
            parcel.writeTypedList(ImmutableList.copyOf(uidTraffic)); // mUidTraffic
            parcel.setDataPosition(0);

            BluetoothActivityEnergyInfo info =
                    BluetoothActivityEnergyInfo.CREATOR.createFromParcel(parcel);
            parcel.recycle();
            return info;
        }
    }

    @Test
    public void storeBatteryUsageStatsOnReset() {
        mBatteryStatsImpl.forceRecordAllHistory();

        mMockClock.currentTime = Instant.parse("2023-01-02T03:04:05.00Z").toEpochMilli();
        mMockClock.realtime = 7654321;

        synchronized (mBatteryStatsImpl) {
            mBatteryStatsImpl.setOnBatteryLocked(mMockClock.realtime, mMockClock.uptime, true,
                    BatteryManager.BATTERY_STATUS_DISCHARGING, 50, 0);
        }
        // Will not save to PowerStatsStore because "saveBatteryUsageStatsOnReset" has not
        // been called yet.
        mBatteryStatsImpl.startNewSession(BatteryStatsImpl.RESET_REASON_ADB_COMMAND);
        awaitCompletion();

        assertThat(mPowerStatsStore.getTableOfContents()).isEmpty();

        mBatteryStatsImpl.saveBatteryUsageStatsOnNewSession(mBatteryUsageStatsProvider,
                mPowerStatsStore, /* accumulateBatteryUsageStats */ false);

        synchronized (mBatteryStatsImpl) {
            mBatteryStatsImpl.noteFlashlightOnLocked(42, mMockClock.realtime, mMockClock.uptime);
        }

        mMockClock.realtime += 60000;
        mMockClock.currentTime += 60000;

        synchronized (mBatteryStatsImpl) {
            mBatteryStatsImpl.noteFlashlightOffLocked(42, mMockClock.realtime, mMockClock.uptime);
        }

        mMockClock.realtime += 60000;
        mMockClock.currentTime += 60000;

        // Battery stats reset should have the side-effect of saving accumulated battery usage stats
        mBatteryStatsImpl.startNewSession(BatteryStatsImpl.RESET_REASON_ADB_COMMAND);
        awaitCompletion();

        List<PowerStatsSpan.Metadata> contents = mPowerStatsStore.getTableOfContents();
        assertThat(contents).hasSize(1);

        PowerStatsSpan.Metadata metadata = contents.get(0);

        PowerStatsSpan span = mPowerStatsStore.loadPowerStatsSpan(metadata.getId(),
                BatteryUsageStatsSection.TYPE);
        assertThat(span).isNotNull();

        List<PowerStatsSpan.TimeFrame> timeFrames = span.getMetadata().getTimeFrames();
        assertThat(timeFrames).hasSize(1);
        assertThat(timeFrames.get(0).startMonotonicTime).isEqualTo(7654321);
        assertThat(timeFrames.get(0).duration).isEqualTo(120000);

        List<PowerStatsSpan.Section> sections = span.getSections();
        assertThat(sections).hasSize(1);

        PowerStatsSpan.Section section = sections.get(0);
        assertThat(section.getType()).isEqualTo(BatteryUsageStatsSection.TYPE);
        BatteryUsageStats bus = ((BatteryUsageStatsSection) section).getBatteryUsageStats();
        assertThat(bus.getAggregateBatteryConsumer(
                        BatteryUsageStats.AGGREGATE_BATTERY_CONSUMER_SCOPE_DEVICE)
                .getUsageDurationMillis(BatteryConsumer.POWER_COMPONENT_FLASHLIGHT))
                .isEqualTo(60000);

        span.close();
    }

    @Test
    public void testGetFileAndStoreSizes() throws Exception {
        File systemDir = Files.createTempDirectory("BatteryStatsFileSizeTest").toFile();
        MockBatteryStatsImpl bsi = new MockBatteryStatsImpl(MockBatteryStatsImpl.DEFAULT_CONFIG,
                mMockClock, new MonotonicClock(/*monotonicTime=*/ 0, mMockClock),
                systemDir, mHandler, mPowerProfile,
                mPowerStatsUidResolver);

        // Files shouldn't exist initially, so sizes should be 0
        assertThat(bsi.getBatteryStatsFileSize()).isEqualTo(0);
        assertThat(bsi.getBatteryStatsCheckinFileSize()).isEqualTo(0);
        assertThat(bsi.getBatteryStatsDailyFileSize()).isEqualTo(0);
        assertThat(bsi.getPowerStatsStoreSize()).isEqualTo(0);

        // Create some files with content
        File statsFile = new File(systemDir, "batterystats.bin");
        Files.write(statsFile.toPath(), new byte[100]);
        assertThat(bsi.getBatteryStatsFileSize()).isEqualTo(100);

        File checkinFile = new File(systemDir, "batterystats-checkin.bin");
        Files.write(checkinFile.toPath(), new byte[200]);
        assertThat(bsi.getBatteryStatsCheckinFileSize()).isEqualTo(200);

        File dailyFile = new File(systemDir, "batterystats-daily.xml");
        Files.write(dailyFile.toPath(), new byte[300]);
        assertThat(bsi.getBatteryStatsDailyFileSize()).isEqualTo(300);

        PowerStatsStore powerStatsStore = new PowerStatsStore(systemDir, mHandler);
        bsi.saveBatteryUsageStatsOnNewSession(mBatteryUsageStatsProvider, powerStatsStore, false);

        // Add something to power stats store
        PowerStatsSpan span = new PowerStatsSpan(1000);
        powerStatsStore.storePowerStatsSpan(span);

        long storeSize = powerStatsStore.getStorageSize();
        assertThat(storeSize).isGreaterThan(0L);
        assertThat(bsi.getPowerStatsStoreSize()).isEqualTo(storeSize);
    }

    @Test
    public void testUpdateWifiState_negativeDurationsAreClamped() {
        mBatteryStatsImpl.setOnBatteryInternal(true);
        mBatteryStatsImpl.updateTimeBasesLocked(true, Display.STATE_OFF, 0, 0);

        WifiActivityEnergyInfo info = new WifiActivityEnergyInfo(
                /* timestamp= */ mMockClock.realtime,
                /* stackState= */ WifiActivityEnergyInfo.STACK_STATE_STATE_ACTIVE,
                /* controllerTxTimeMs= */ -100L,
                /* controllerRxTimeMs= */ -200L,
                /* controllerScanTimeMs= */ -300L,
                /* controllerIdleTimeMs= */ -400L,
                /* controllerEnergyUsed= */ -500L);

        NetworkStatsManager networkStatsManager = mock(NetworkStatsManager.class);
        when(networkStatsManager.getWifiUidStats()).thenReturn(null);

        mBatteryStatsImpl.updateWifiState(
                info, mMockClock.realtime, mMockClock.uptime, networkStatsManager);

        WifiBatteryStats stats = mBatteryStatsImpl.getWifiBatteryStats();
        // Since durations are clamped to 0, txTime, rxTime, idleTime, scanTime should all be 0.
        assertThat(stats.getTxTimeMillis()).isEqualTo(0);
        assertThat(stats.getRxTimeMillis()).isEqualTo(0);
        assertThat(stats.getIdleTimeMillis()).isEqualTo(0);
        assertThat(stats.getScanTimeMillis()).isEqualTo(0);
        // controller energy should also be 0 as clamped.
        assertThat(stats.getEnergyConsumedMaMillis()).isEqualTo(0);
    }

    private void awaitCompletion() {
        // Await completion
        ConditionVariable done = new ConditionVariable();
        mHandler.post(done::open);
        done.block();
    }
}
