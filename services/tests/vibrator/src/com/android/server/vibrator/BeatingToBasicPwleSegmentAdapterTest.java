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

package com.android.server.vibrator;

import static com.google.common.truth.Truth.assertThat;

import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@EnableFlags({Flags.FLAG_BEATING_EFFECT_API, Flags.FLAG_COMPOSITION_API})
public class BeatingToBasicPwleSegmentAdapterTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private BeatingToBasicPwleSegmentAdapter mAdapter;
    private VibratorInfo mEmptyInfo;

    @Before
    public void setUp() throws Exception {
        mAdapter = new BeatingToBasicPwleSegmentAdapter();
        // The adapter does not use VibratorInfo capabilities, so an empty one is fine.
        mEmptyInfo = VibratorInfo.EMPTY_VIBRATOR_INFO;
    }

    @Test
    public void testAdapt_singleBeatingSegment_convertedToBasicPwle() {
        // Beats per second = 2 -> bp = 500ms
        // Duration = 1000ms -> 2 full beats
        BeatingSegment beatingSegment = new BeatingSegment(
                /* startAmplitudeScale= */ 0.5f,
                /* endAmplitudeScale= */ 1.0f,
                /* duration= */ 1000,
                /* beatsPerSecond= */ 2f,
                /* sharpness= */ 0.8f,
                /* startTimeMillis= */ 123L);

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(beatingSegment);

        mAdapter.adaptToVibrator(mEmptyInfo, segments, -1);

        // Expected times:
        // bp = 500. halfBp = 250.
        // Beat 0: start=0, peak=250, end=500
        // Beat 1: start=500, peak=750, end=1000
        // Total intervals: 4.
        assertThat(segments).hasSize(4);
        assertThat(segments.get(0)).isInstanceOf(BasicPwleSegment.class);

        BasicPwleSegment first = (BasicPwleSegment) segments.get(0);
        assertThat(first.getStartTimeMillis()).isEqualTo(123L);
        assertThat(first.getDuration()).isEqualTo(250);
        assertThat(first.getStartIntensity()).isEqualTo(0f);
        // At 250ms, the amplitude scale should be 0.5 + (1.0 - 0.5) * (250 / 1000) = 0.625f
        assertThat(first.getEndIntensity()).isEqualTo(0.625f);
        assertThat(first.getStartSharpness()).isEqualTo(0f);
        assertThat(first.getEndSharpness()).isEqualTo(0.8f);

        BasicPwleSegment second = (BasicPwleSegment) segments.get(1);
        assertThat(second.getStartTimeMillis()).isEqualTo(-1L);
        assertThat(second.getDuration()).isEqualTo(250);
        assertThat(second.getStartIntensity()).isEqualTo(0.625f);
        assertThat(second.getEndIntensity()).isEqualTo(0f);
        assertThat(second.getStartSharpness()).isEqualTo(0.8f);
        assertThat(second.getEndSharpness()).isEqualTo(0.8f);

        BasicPwleSegment third = (BasicPwleSegment) segments.get(2);
        assertThat(third.getStartTimeMillis()).isEqualTo(-1L);
        assertThat(third.getDuration()).isEqualTo(250);
        assertThat(third.getStartIntensity()).isEqualTo(0f);
        assertThat(third.getEndIntensity()).isEqualTo(0.875f);
        assertThat(third.getStartSharpness()).isEqualTo(0.8f);
        assertThat(third.getEndSharpness()).isEqualTo(0.8f);

        BasicPwleSegment last = (BasicPwleSegment) segments.get(3);
        assertThat(last.getStartTimeMillis()).isEqualTo(-1L);
        assertThat(last.getDuration()).isEqualTo(250);
        assertThat(last.getStartIntensity()).isEqualTo(0.875f);
        assertThat(last.getEndIntensity()).isEqualTo(0f);
        assertThat(last.getStartSharpness()).isEqualTo(0.8f);
        assertThat(last.getEndSharpness()).isEqualTo(0f);
    }

    @Test
    public void testAdapt_durationEqualsHalfBeatPeriod() {
        // bp = 1000ms. halfBp = 500ms.
        // Duration = 500ms (exactly half beat period)
        BeatingSegment beatingSegment = new BeatingSegment(
                /* startAmplitudeScale= */ 0.5f,
                /* endAmplitudeScale= */ 1.0f,
                /* duration= */ 500,
                /* beatsPerSecond= */ 1f,
                /* sharpness= */ 0.8f,
                /* startTimeMillis= */ 123L);

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(beatingSegment);

        mAdapter.adaptToVibrator(mEmptyInfo, segments, -1);

        // Expected: 1 segment from 0 to 500 with flat amplitude scale and sharpness
        // (since peak is at the end).
        assertThat(segments).hasSize(1);

        BasicPwleSegment first = (BasicPwleSegment) segments.get(0);
        assertThat(first.getStartTimeMillis()).isEqualTo(123L);
        assertThat(first.getDuration()).isEqualTo(500);
        assertThat(first.getStartIntensity()).isEqualTo(0f);
        assertThat(first.getEndIntensity()).isEqualTo(0f);
        assertThat(first.getStartSharpness()).isEqualTo(0f);
        assertThat(first.getEndSharpness()).isEqualTo(0f);
    }

    @Test
    public void testAdapt_multipleBeatingSegments_groupedAndConverted() {
        BeatingSegment beatingSegment1 = new BeatingSegment(
                /* startAmplitudeScale= */ 0.5f,
                /* endAmplitudeScale= */ 1.0f,
                /* duration= */ 500,
                /* beatsPerSecond= */ 2f,
                /* sharpness= */ 0.8f,
                /* startTimeMillis= */ 123L);
        BeatingSegment beatingSegment2 = new BeatingSegment(
                /* startAmplitudeScale= */ 1.0f,
                /* endAmplitudeScale= */ 0.2f,
                /* duration= */ 500,
                /* beatsPerSecond= */ 2f, // matching
                /* sharpness= */ 0.8f, // matching
                /* startTimeMillis= */ -1L);

        List<VibrationEffectSegment> segments = new ArrayList<>(
                Arrays.asList(beatingSegment1, beatingSegment2));

        mAdapter.adaptToVibrator(mEmptyInfo, segments, -1);

        // Combined duration is 1000ms.
        // bp = 500ms. halfBp = 250ms.
        // Beat 0: start=0, peak=250, end=500
        // Beat 1: start=500, peak=750, end=1000
        // Expected segments: 4.
        assertThat(segments).hasSize(4);

        BasicPwleSegment first = (BasicPwleSegment) segments.get(0); // 0 -> 250
        assertThat(first.getStartIntensity()).isEqualTo(0f);
        // At 250, amplitude scale should be interpolated from seg1:
        // 0.5 + (1.0 - 0.5)*(250/500) = 0.75
        assertThat(first.getEndIntensity()).isEqualTo(0.75f);

        BasicPwleSegment third = (BasicPwleSegment) segments.get(2); // 500 -> 750
        assertThat(third.getStartIntensity()).isEqualTo(0f);
        // At 750, it is 250ms into seg2. amplitude scale = 1.0 + (0.2 - 1.0)*(250/500) = 0.6
        assertThat(third.getEndIntensity()).isEqualTo(0.6f);

        BasicPwleSegment last = (BasicPwleSegment) segments.get(3); // 750 -> 1000
        assertThat(last.getEndIntensity()).isEqualTo(0f);
        assertThat(last.getEndSharpness()).isEqualTo(0f);
    }

    @Test
    public void testAdapt_smallBeatingPeriod() {
        // Beats per second = 20 -> bp = 50ms, halfBp = 25ms.
        // For a duration of 50ms (1 beat):
        BeatingSegment beatingSegment = new BeatingSegment(
                0.8f, 0.8f, 50, 20f, 0.5f, 0L);

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(beatingSegment);

        mAdapter.adaptToVibrator(mEmptyInfo, segments, -1);

        assertThat(segments).hasSize(2); // 0->25, 25->50

        BasicPwleSegment first = (BasicPwleSegment) segments.get(0);
        assertThat(first.getStartTimeMillis()).isEqualTo(0L);
        assertThat(first.getDuration()).isEqualTo(25);
        assertThat(first.getStartIntensity()).isEqualTo(0f);
        assertThat(first.getEndIntensity()).isEqualTo(0.8f);
        assertThat(first.getStartSharpness()).isEqualTo(0f);
        assertThat(first.getEndSharpness()).isEqualTo(0.5f);

        BasicPwleSegment second = (BasicPwleSegment) segments.get(1);
        assertThat(second.getStartTimeMillis()).isEqualTo(-1L);
        assertThat(second.getDuration()).isEqualTo(25);
        assertThat(second.getStartIntensity()).isEqualTo(0.8f);
        assertThat(second.getEndIntensity()).isEqualTo(0f);
        assertThat(second.getStartSharpness()).isEqualTo(0.5f);
        assertThat(second.getEndSharpness()).isEqualTo(0f);
    }

    @Test
    public void testAdapt_updatesRepeatIndex() {
        BeatingSegment beatingSegment1 = new BeatingSegment(0.8f, 0.8f, 50, 20f, 0.5f, 123L);
        BeatingSegment beatingSegment2 = new BeatingSegment(0.8f, 0.8f, 50, 20f, 0.5f, -1L);
        BasicPwleSegment otherSegment = new BasicPwleSegment(1f, 1f, 1f, 1f, 10);
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                otherSegment, beatingSegment1, beatingSegment2, otherSegment));

        // repeatIndex = 1 (points to first beatingSegment)
        int newRepeatIndex = mAdapter.adaptToVibrator(mEmptyInfo, segments, 1);
        // Beating segments replaced by 4 segments.
        // The repeating segment was at index 1.
        assertThat(newRepeatIndex).isEqualTo(1);
        assertThat(segments).hasSize(6); // other, beat1, beat2, beat3, beat4, other

        // repeatIndex = 2 (points to second beatingSegment)
        segments = new ArrayList<>(Arrays.asList(
                otherSegment, beatingSegment1, beatingSegment2, otherSegment));
        newRepeatIndex = mAdapter.adaptToVibrator(mEmptyInfo, segments, 2);
        // The second beating segment is an intermediate segment of the effect.
        // Adapter should return -1.
        assertThat(newRepeatIndex).isEqualTo(-1);

        // repeatIndex = 3 (points to the last otherSegment)
        segments = new ArrayList<>(Arrays.asList(
                otherSegment, beatingSegment1, beatingSegment2, otherSegment));
        newRepeatIndex = mAdapter.adaptToVibrator(mEmptyInfo, segments, 3);
        // 2 Beating segments replaced by 4, pushed the last segment by 2
        // original index 3 -> new index 5
        assertThat(newRepeatIndex).isEqualTo(5);
    }
}
