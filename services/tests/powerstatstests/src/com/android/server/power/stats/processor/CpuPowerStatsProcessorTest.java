/*
 * Copyright (C) 2023 The Android Open Source Project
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
package com.android.server.power.stats.processor;

import static android.os.BatteryConsumer.PROCESS_STATE_BACKGROUND;
import static android.os.BatteryConsumer.PROCESS_STATE_CACHED;
import static android.os.BatteryConsumer.PROCESS_STATE_FOREGROUND;

import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.POWER_STATE_BATTERY;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.POWER_STATE_OTHER;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.SCREEN_STATE_ON;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.SCREEN_STATE_OTHER;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.STATE_POWER;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.STATE_PROCESS_STATE;
import static com.android.server.power.stats.processor.AggregatedPowerStatsConfig.STATE_SCREEN;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import android.os.BatteryConsumer;
import android.os.PersistableBundle;
import android.text.format.DateUtils;
import android.util.IntArray;
import android.util.LongArray;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.PowerProfile;
import com.android.internal.os.PowerStats;
import com.android.server.power.stats.BatteryUsageStatsRule;
import com.android.server.power.stats.format.CpuCyclePowerStatsLayout;
import com.android.server.power.stats.format.CpuPowerStatsLayout;
import com.android.server.power.stats.format.WakelockPowerStatsLayout;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class CpuPowerStatsProcessorTest {
    private static final int TIMESTAMP_MSEC = 10_000;
    private static final double CPU_ACTIVE_POWER = 720.0;

    @Rule(order = 0)
    public final BatteryUsageStatsRule mStatsRule = new BatteryUsageStatsRule()
            .setAveragePower(PowerProfile.POWER_CPU_ACTIVE, CPU_ACTIVE_POWER)
            .setCpuScalingPolicy(0, new int[]{0, 1}, new int[]{100, 200})
            .setCpuScalingPolicy(2, new int[]{2, 3}, new int[]{300})
            .setAveragePowerForCpuScalingPolicy(0, 360)
            .setAveragePowerForCpuScalingPolicy(2, 480)
            .setAveragePowerForCpuScalingStep(0, 0, 300)
            .setAveragePowerForCpuScalingStep(0, 1, 400)
            .setAveragePowerForCpuScalingStep(2, 0, 500)
            .setCpuPowerBracketCount(3)
            .setCpuPowerBracket(0, 0, 0)
            .setCpuPowerBracket(0, 1, 1)
            .setCpuPowerBracket(2, 0, 2);

    private AggregatedPowerStatsConfig mConfig;
    private AggregatedPowerStatsConfig.PowerComponent mCpuPowerComponentConfig;
    private AggregatedPowerStats mAggregatedPowerStats;
    private MockPowerComponentAggregatedPowerStats mStats;
    private WakelockPowerStatsLayout mWakelockStatsLayout;
    private PowerStats.Descriptor mWakelockDescriptor;

    @Before
    public void setup() {
        mConfig = new AggregatedPowerStatsConfig();
        mConfig.trackPowerComponent(BatteryConsumer.POWER_COMPONENT_WAKELOCK)
                .trackDeviceStates(STATE_POWER, STATE_SCREEN)
                .trackUidStates(STATE_POWER, STATE_SCREEN, STATE_PROCESS_STATE);
        mCpuPowerComponentConfig = mConfig.trackPowerComponent(BatteryConsumer.POWER_COMPONENT_CPU,
                        BatteryConsumer.POWER_COMPONENT_WAKELOCK)
                .setProcessorSupplier(() -> new CpuPowerStatsProcessor(mStatsRule.getPowerProfile(),
                        mStatsRule.getCpuScalingPolicies()));
        mAggregatedPowerStats = new AggregatedPowerStats(mConfig);

        mWakelockStatsLayout = new WakelockPowerStatsLayout();
        PersistableBundle extras = new PersistableBundle();
        mWakelockStatsLayout.toExtras(extras);
        mWakelockDescriptor = new PowerStats.Descriptor(BatteryConsumer.POWER_COMPONENT_WAKELOCK,
                mWakelockStatsLayout.getDeviceStatsArrayLength(), null, 0,
                mWakelockStatsLayout.getUidStatsArrayLength(), extras);
    }

    @Test
    public void powerProfileModel() {
        mStats = new MockPowerComponentAggregatedPowerStats(mAggregatedPowerStats,
                mCpuPowerComponentConfig, /* useEnergyConsumers= */false, /* useFastPath= */false);
        mStats.start(0);

        mStats.setDeviceStats(
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                concat(
                        values(3500, 4500, 3000),   // scaling steps
                        values(2000, 1000),         // clusters
                        values(5000)),              // uptime
                3.113732);
        mStats.setDeviceStats(
                states(POWER_STATE_OTHER, SCREEN_STATE_ON),
                concat(
                        values(6000, 6500, 4000),
                        values(5000, 3000),
                        values(7000)),
                4.607245);
        mStats.setDeviceStats(
                states(POWER_STATE_OTHER, SCREEN_STATE_OTHER),
                concat(
                        values(9000, 10000, 7000),
                        values(8000, 6000),
                        values(20000)),
                7.331799);
        mStats.setUidStats(24,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_FOREGROUND),
                values(400, 1500, 2000),  1.206947);
        mStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_FOREGROUND),
                values(900, 1000, 1500), 1.016182);
        mStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_BACKGROUND),
                values(600, 500, 300), 0.385042);
        mStats.setUidStats(42,
                states(POWER_STATE_OTHER, SCREEN_STATE_ON, PROCESS_STATE_CACHED),
                values(1500, 2000, 1000), 1.252578);

        mStats.finish(10_000);

        mStats.verifyPowerEstimates();
    }

    @Test
    public void energyConsumerModel() {
        PowerComponentAggregatedPowerStats wakelockStats =
                mAggregatedPowerStats.getPowerComponentStats(
                        BatteryConsumer.POWER_COMPONENT_WAKELOCK);

        wakelockStats.setPowerStatsDescriptor(mWakelockDescriptor);
        long[] wakelockDeviceStats = new long[mWakelockDescriptor.statsArrayLength];
        mWakelockStatsLayout.setDevicePowerEstimate(wakelockDeviceStats, 1.000);
        wakelockStats.setDeviceStats(states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                wakelockDeviceStats);
        long[] wakelockUidStats = new long[mWakelockDescriptor.uidStatsArrayLength];
        mWakelockStatsLayout.setUidPowerEstimate(wakelockUidStats, 0.100);
        wakelockStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_BACKGROUND),
                wakelockUidStats);

        mStats = new MockPowerComponentAggregatedPowerStats(mAggregatedPowerStats,
                mCpuPowerComponentConfig, /* useEnergyConsumers= */true, /* useFastPath= */false);
        mStats.start(0);

        mStats.setDeviceStats(
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                concat(
                        values(3500, 4500, 3000),           // scaling steps
                        values(2000, 1000),                 // clusters
                        values(5000),                       // uptime
                        values(5_000_000L, 6_000_000L)),    // energy, uC
                2.055555);          // 3.055555 - 1.000 (wakelock power)
        mStats.setDeviceStats(
                states(POWER_STATE_OTHER, SCREEN_STATE_ON),
                concat(
                        values(6000, 6500, 4000),
                        values(5000, 3000),
                        values(7000),
                        values(5_000_000L, 6_000_000L)),    // same as above
                3.055555);                                  // same as above - WAI
        mStats.setDeviceStats(
                states(POWER_STATE_OTHER, SCREEN_STATE_OTHER),
                concat(
                        values(9000, 10000, 7000),
                        values(8000, 6000),
                        values(20000),
                        values(8_000_000L, 18_000_000L)),
                7.222222);
        mStats.setUidStats(24,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_FOREGROUND),
                values(400, 1500, 2000),  1.449078);
        mStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_FOREGROUND),
                values(900, 1000, 1500), 1.161902);
        mStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_BACKGROUND),
                values(600, 500, 300),
                0.255406);      // 0.355406 - 0.100 (wakelock power)
        mStats.setUidStats(42,
                states(POWER_STATE_OTHER, SCREEN_STATE_ON, PROCESS_STATE_CACHED),
                values(1500, 2000, 1000), 0.80773);

        mStats.finish(10_000);

        mStats.verifyPowerEstimates();
    }

    @Test
    public void mismatchedDescriptor_skipsPowerAttribution() {
        mStats = new MockPowerComponentAggregatedPowerStats(mAggregatedPowerStats,
                mCpuPowerComponentConfig, /*useEnergyConsumers=*/ true, /*useFastPath=*/false);

        // Create a mismatched descriptor:-
        // 10 clusters instead of 2, and 1 scaling step instead of 3.
        CpuPowerStatsLayout mismatchedLayout = new CpuPowerStatsLayout(
                /*energyConsumerCount=*/ 2,
                /*cpuScalingPolicyCount=*/ 10,
                /*scalingStepToPowerBracketMap=*/ new int[]{0});
        PersistableBundle extras = new PersistableBundle();
        mismatchedLayout.toExtras(extras);
        PowerStats.Descriptor mismatchedDescriptor = new PowerStats.Descriptor(
                BatteryConsumer.POWER_COMPONENT_CPU,
                mismatchedLayout.getDeviceStatsArrayLength(),
                /*stateLabels=*/ null,
                /*stateStatsArrayLength=*/ 0,
                mismatchedLayout.getUidStatsArrayLength(),
                extras);

        mStats.setPowerStatsDescriptor(mismatchedDescriptor);

        // Provide data that would normally result in a power estimate
        mStats.start(/*timestampMs=*/ 0);
        long[] dummyStats = new long[mismatchedDescriptor.statsArrayLength];
        // Fill with non-zero values to ensure we aren't just getting 0 from 0 inputs
        Arrays.fill(dummyStats, 1000);

        // Set expected power to 0.0
        mStats.setDeviceStats(states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                dummyStats,
                /*expectedPowerEstimate=*/ 0.0);

        mStats.finish(TIMESTAMP_MSEC);

        mStats.verifyPowerEstimates();
    }

    @Test
    public void cycleBasedModel_providesDirectEnergy() {
        mStats = new MockPowerComponentAggregatedPowerStats(mAggregatedPowerStats,
                mCpuPowerComponentConfig, /*useEnergyConsumers=*/ true,
                /*useCycleBasedModel=*/ true);

        mStats.start(0);

        // Device stats with only energy consumer data
        final long deviceEnergy = 4_500_000L;
        final long deviceDuration = 3_500L;
        double devicePower = PowerStatsProcessor.uCtoMah(deviceEnergy);
        devicePower += (CPU_ACTIVE_POWER / DateUtils.HOUR_IN_MILLIS) * deviceDuration;
        mStats.setDeviceStats(
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                values(deviceDuration, deviceEnergy),
                devicePower);

        // UID stats with only energy consumer data
        final long uidEnergy = 1_800_000L;
        double uidPower = PowerStatsProcessor.uCtoMah(uidEnergy);
        uidPower += ((CPU_ACTIVE_POWER / DateUtils.HOUR_IN_MILLIS) * deviceDuration)
                * uidEnergy / deviceEnergy;
        mStats.setUidStats(/*uid=*/ 24,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_FOREGROUND),
                values(4_000L /* dummy value */, 1_500L /* dummy value */, uidEnergy),
                uidPower);

        mStats.finish(TIMESTAMP_MSEC);

        mStats.verifyPowerEstimates();
    }

    @Test
    public void energyConsumerModel_noScalingSteps() {
        // Provide wakelock stats to verify they are ignored by the processor's cycle-based model
        // since cpu.idle power is not defined for this architecture.
        PowerComponentAggregatedPowerStats wakelockStats =
                mAggregatedPowerStats.getPowerComponentStats(
                        BatteryConsumer.POWER_COMPONENT_WAKELOCK);

        wakelockStats.setPowerStatsDescriptor(mWakelockDescriptor);
        long[] wakelockDeviceStats = new long[mWakelockDescriptor.statsArrayLength];
        mWakelockStatsLayout.setDevicePowerEstimate(wakelockDeviceStats, 1.000);
        wakelockStats.setDeviceStats(states(POWER_STATE_BATTERY, SCREEN_STATE_ON),
                wakelockDeviceStats);
        long[] wakelockUidStats = new long[mWakelockDescriptor.uidStatsArrayLength];
        mWakelockStatsLayout.setUidPowerEstimate(wakelockUidStats, 0.100);
        wakelockStats.setUidStats(42,
                states(POWER_STATE_BATTERY, SCREEN_STATE_ON, PROCESS_STATE_BACKGROUND),
                wakelockUidStats);

        CpuCyclePowerStatsLayout layout = new CpuCyclePowerStatsLayout();
        PersistableBundle extras = new PersistableBundle();
        layout.toExtras(extras);
        PowerStats.Descriptor descriptor = new PowerStats.Descriptor(
                BatteryConsumer.POWER_COMPONENT_CPU,
                layout.getDeviceStatsArrayLength(), null, 0,
                layout.getUidStatsArrayLength(), extras);

        PowerComponentAggregatedPowerStats stats =
                new PowerComponentAggregatedPowerStats(mAggregatedPowerStats,
                        mCpuPowerComponentConfig);
        stats.setPowerStatsDescriptor(descriptor);
        stats.start(0);

        final long deviceEnergyUc = 5_000_000L;
        final long deviceDurationMs = 5_000L;
        long[] deviceStats = new long[descriptor.statsArrayLength];
        layout.setDeviceCpuEnergy(deviceStats, deviceEnergyUc);
        layout.setUsageDuration(deviceStats, deviceDurationMs);
        stats.setDeviceStats(states(POWER_STATE_BATTERY, SCREEN_STATE_ON), deviceStats);

        final long uidEnergyUc = 1_000_000L;
        long[] uidStats = new long[descriptor.uidStatsArrayLength];
        layout.setUidCpuEnergy(uidStats, uidEnergyUc);
        stats.setUidStats(42, states(POWER_STATE_BATTERY, SCREEN_STATE_ON,
                PROCESS_STATE_BACKGROUND), uidStats);

        stats.finish(10_000);

        CpuPowerStatsProcessor processor = new CpuPowerStatsProcessor(
                mStatsRule.getPowerProfile(), mStatsRule.getCpuScalingPolicies());
        processor.finish(stats, 10_000);

        stats.getDeviceStats(deviceStats, states(POWER_STATE_BATTERY, SCREEN_STATE_ON));
        double devicePower = layout.getDevicePowerEstimate(deviceStats);
        // Expected power: Energy (5,000,000 uC) + Baseline (720 mA * 5000 ms)
        // No wakelock subtraction in this path.
        double expectedDevicePower = PowerStatsProcessor.uCtoMah(deviceEnergyUc)
                + (CPU_ACTIVE_POWER / DateUtils.HOUR_IN_MILLIS) * deviceDurationMs;
        assertThat(devicePower).isWithin(0.005).of(expectedDevicePower);

        stats.getUidStats(uidStats, 42, states(POWER_STATE_BATTERY, SCREEN_STATE_ON,
                PROCESS_STATE_BACKGROUND));
        double uidPower = layout.getUidPowerEstimate(uidStats);
        // Expected power: UID Energy (1,000,000 uC) + Proportional Baseline
        double expectedUidPower = PowerStatsProcessor.uCtoMah(uidEnergyUc)
                + ((CPU_ACTIVE_POWER / DateUtils.HOUR_IN_MILLIS) * deviceDurationMs)
                * uidEnergyUc / deviceEnergyUc;
        assertThat(uidPower).isWithin(0.005).of(expectedUidPower);
    }

    private int[] states(int... states) {
        return states;
    }

    private long[] values(long... values) {
        return values;
    }

    private long[] concat(long[]... arrays) {
        LongArray all = new LongArray();
        for (long[] array : arrays) {
            for (long value : array) {
                all.add(value);
            }
        }
        return all.toArray();
    }

    private static class CycleBasedCpuPowerStatsLayout extends CpuPowerStatsLayout {
        CycleBasedCpuPowerStatsLayout() {
            super(1, 0, new int[0]);
            addUidSectionEnergyConsumers(1);
        }
    }

    private static class MockPowerComponentAggregatedPowerStats extends
            PowerComponentAggregatedPowerStats {
        private final CpuPowerStatsLayout mStatsLayout;
        private final PowerStats.Descriptor mDescriptor;
        private PowerStats.Descriptor mCustomDescriptor;
        private final HashMap<String, long[]> mDeviceStats = new HashMap<>();
        private final HashMap<String, long[]> mUidStats = new HashMap<>();
        private final HashSet<Integer> mUids = new HashSet<>();
        private final HashMap<String, Double> mExpectedDevicePower = new HashMap<>();
        private final HashMap<String, Double> mExpectedUidPower = new HashMap<>();

        MockPowerComponentAggregatedPowerStats(AggregatedPowerStats aggregatedPowerStats,
                AggregatedPowerStatsConfig.PowerComponent powerComponent,
                boolean useEnergyConsumers, boolean useCycleBasedModel) {
            super(aggregatedPowerStats, powerComponent);
            mStatsLayout = useCycleBasedModel
                    ? new CycleBasedCpuPowerStatsLayout()
                    : new CpuPowerStatsLayout(
                            useEnergyConsumers ? 2 : 0, 2, new int[]{0, 1, 2});
            PersistableBundle extras = new PersistableBundle();
            mStatsLayout.toExtras(extras);
            mDescriptor = new PowerStats.Descriptor(BatteryConsumer.POWER_COMPONENT_CPU,
                    mStatsLayout.getDeviceStatsArrayLength(), null, 0,
                    mStatsLayout.getUidStatsArrayLength(), extras);
        }

        @Override
        public void setPowerStatsDescriptor(PowerStats.Descriptor descriptor) {
            mCustomDescriptor = descriptor;
        }

        @Override
        public PowerStats.Descriptor getPowerStatsDescriptor() {
            return mCustomDescriptor != null ? mCustomDescriptor : mDescriptor;
        }

        @Override
        boolean getDeviceStats(long[] outValues, int[] deviceStates) {
            long[] values = getDeviceStats(deviceStates);
            System.arraycopy(values, 0, outValues, 0, values.length);
            return true;
        }

        private long[] getDeviceStats(int[] deviceStates) {
            String key = statesToString(getConfig().getDeviceStateConfig(), deviceStates);
            long[] values = mDeviceStats.get(key);
            return values == null ? new long[mDescriptor.statsArrayLength] : values;
        }

        void setDeviceStats(int[] states, long[] values, double expectedPowerEstimate) {
            setDeviceStats(states, values);
            mExpectedDevicePower.put(statesToString(getConfig().getDeviceStateConfig(), states),
                    expectedPowerEstimate);
        }

        @Override
        void setDeviceStats(int[] states, long[] values) {
            String key = statesToString(getConfig().getDeviceStateConfig(), states);
            mDeviceStats.put(key, Arrays.copyOf(values, mDescriptor.statsArrayLength));
        }

        @Override
        boolean getUidStats(long[] outValues, int uid, int[] uidStates) {
            long[] values = getUidStats(uid, uidStates);
            assertThat(values).isNotNull();
            System.arraycopy(values, 0, outValues, 0, values.length);
            return true;
        }

        private long[] getUidStats(int uid, int[] uidStates) {
            String key = uid + " " + statesToString(getConfig().getUidStateConfig(), uidStates);
            long[] values = mUidStats.get(key);
            return values == null ? new long[mDescriptor.uidStatsArrayLength] : values;
        }

        void setUidStats(int uid, int[] states, long[] values, double expectedPowerEstimate) {
            setUidStats(uid, states, values);
            mExpectedUidPower.put(
                    uid + " " + statesToString(getConfig().getUidStateConfig(), states),
                    expectedPowerEstimate);
        }

        @Override
        void setUidStats(int uid, int[] states, long[] values) {
            mUids.add(uid);
            String key = uid + " " + statesToString(getConfig().getUidStateConfig(), states);
            mUidStats.put(key, Arrays.copyOf(values, mDescriptor.uidStatsArrayLength));
        }

        @Override
        IntArray getActiveUids() {
            IntArray uids = new IntArray();
            for (Integer uid : mUids) {
                uids.add(uid);
            }
            return uids;
        }

        void verifyPowerEstimates() {
            StringBuilder mismatches = new StringBuilder();
            for (Map.Entry<String, Double> entry : mExpectedDevicePower.entrySet()) {
                String key = entry.getKey();
                double expected = mExpectedDevicePower.get(key);
                double actual = mStatsLayout.getDevicePowerEstimate(mDeviceStats.get(key));
                if (Math.abs(expected - actual) > 0.005) {
                    mismatches.append(key + " expected: " + expected + " actual: " + actual + "\n");
                }
            }
            for (Map.Entry<String, Double> entry : mExpectedUidPower.entrySet()) {
                String key = entry.getKey();
                double expected = mExpectedUidPower.get(key);
                double actual = mStatsLayout.getUidPowerEstimate(mUidStats.get(key));
                if (Math.abs(expected - actual) > 0.005) {
                    mismatches.append(key + " expected: " + expected + " actual: " + actual + "\n");
                }
            }
            if (!mismatches.isEmpty()) {
                fail("Unexpected power estimations:\n" + mismatches);
            }
        }

        private String statesToString(MultiStateStats.States[] config, int[] states) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < states.length; i++) {
                sb.append(config[i].getName()).append("=").append(states[i]).append(" ");
            }
            return sb.toString();
        }
    }
}
