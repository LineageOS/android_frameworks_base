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

package com.android.server.power.stats.format;

import static com.google.common.truth.Truth.assertThat;

import android.os.BatteryConsumer;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.PowerStats;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public final class CpuCyclePowerStatsLayoutTest {

    private CpuCyclePowerStatsLayout mLayout;

    @Before
    public void setup() {
        mLayout = new CpuCyclePowerStatsLayout();
    }

    @Test
    public void createDescriptor_shouldReturnCorrectValues() {
        PowerStats.Descriptor descriptor = mLayout.createDescriptor();

        assertThat(descriptor.powerComponentId).isEqualTo(BatteryConsumer.POWER_COMPONENT_CPU);
        assertThat(descriptor.statsArrayLength).isEqualTo(mLayout.getDeviceStatsArrayLength());
        assertThat(descriptor.uidStatsArrayLength).isEqualTo(mLayout.getUidStatsArrayLength());
        assertThat(descriptor.stateStatsArrayLength).isEqualTo(0);
        assertThat(descriptor.stateLabels.size()).isEqualTo(0);
    }

    @Test
    public void roundTrip_shouldPreserveInternalOffsets() {
        PowerStats.Descriptor descriptor = mLayout.createDescriptor();

        // Recreate layout from descriptor to test parsing
        CpuCyclePowerStatsLayout layoutFromDescriptor = new CpuCyclePowerStatsLayout(descriptor);
        assertThat(layoutFromDescriptor.getDeviceStatsArrayLength())
                .isEqualTo(mLayout.getDeviceStatsArrayLength());
        assertThat(layoutFromDescriptor.getUidStatsArrayLength())
                .isEqualTo(mLayout.getUidStatsArrayLength());

        // Verify that the restored layout correctly parses positions and handles energy and
        // duration access
        long[] deviceStats = new long[layoutFromDescriptor.getDeviceStatsArrayLength()];
        layoutFromDescriptor.setDeviceCpuEnergy(deviceStats, 123456L);
        assertThat(layoutFromDescriptor.getDeviceCpuEnergy(deviceStats)).isEqualTo(123456L);
        layoutFromDescriptor.setUsageDuration(deviceStats, 5000L);
        assertThat(layoutFromDescriptor.getUsageDuration(deviceStats)).isEqualTo(5000L);

        long[] uidStats = new long[layoutFromDescriptor.getUidStatsArrayLength()];
        layoutFromDescriptor.setUidCpuEnergy(uidStats, 987654L);
        assertThat(layoutFromDescriptor.getUidCpuEnergy(uidStats)).isEqualTo(987654L);
    }

    @Test
    public void setAndGetDeviceCpuEnergy_shouldReturnSameValue() {
        long[] stats = new long[mLayout.getDeviceStatsArrayLength()];

        mLayout.setDeviceCpuEnergy(stats, 123456L);
        assertThat(mLayout.getDeviceCpuEnergy(stats)).isEqualTo(123456L);
    }

    @Test
    public void setAndGetUsageDuration_shouldReturnSameValue() {
        long[] stats = new long[mLayout.getDeviceStatsArrayLength()];

        mLayout.setUsageDuration(stats, 5000L);
        assertThat(mLayout.getUsageDuration(stats)).isEqualTo(5000L);
    }

    @Test
    public void deviceSections_shouldCoexistWithoutOverlapping() {
        long[] stats = new long[mLayout.getDeviceStatsArrayLength()];

        mLayout.setUsageDuration(stats, 5000L);
        mLayout.setDeviceCpuEnergy(stats, 123456L);
        mLayout.setDevicePowerEstimate(stats, 0.123);

        assertThat(mLayout.getUsageDuration(stats)).isEqualTo(5000L);
        assertThat(mLayout.getDeviceCpuEnergy(stats)).isEqualTo(123456L);
        assertThat(mLayout.getDevicePowerEstimate(stats)).isWithin(0.0001).of(0.123);
    }

    @Test
    public void setAndGetUidCpuEnergy_shouldReturnSameValue() {
        long[] uidStats = new long[mLayout.getUidStatsArrayLength()];

        mLayout.setUidCpuEnergy(uidStats, 987654L);
        assertThat(mLayout.getUidCpuEnergy(uidStats)).isEqualTo(987654L);
    }
}
