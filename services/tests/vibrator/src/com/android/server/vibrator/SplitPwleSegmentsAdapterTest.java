/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.hardware.vibrator.IVibrator;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

public class SplitPwleSegmentsAdapterTest {
    private static final float TEST_RESONANT_FREQUENCY = 150;
    private static final float[] TEST_FREQUENCIES =
            new float[]{90f, 120f, 150f, 60f, 30f, 210f, 270f, 300f, 240f, 180f};
    private static final float[] TEST_OUTPUT_ACCELERATIONS =
            new float[]{1.2f, 1.8f, 2.4f, 0.6f, 0.1f, 2.2f, 1.0f, 0.5f, 1.9f, 3.0f};

    private static final VibratorInfo.FrequencyProfile TEST_FREQUENCY_PROFILE =
            new VibratorInfo.FrequencyProfile(TEST_RESONANT_FREQUENCY, TEST_FREQUENCIES,
                    TEST_OUTPUT_ACCELERATIONS);

    private SplitPwleSegmentsAdapter mAdapter;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() throws Exception {
        mAdapter = new SplitPwleSegmentsAdapter();
    }

    @Test
    @DisableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testSplitPwleSegmentsAdapter_withFeatureFlagDisabled_returnsOriginalSegments() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                //  startAmplitude, endAmplitude, startFrequencyHz, endFrequencyHz, duration
                new PwleSegment(0.0f, 1.0f, 300.0f, 300.0f, 5000)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 10,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ -1))
                .isEqualTo(-1);
        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ 1))
                .isEqualTo(1);

        assertThat(segments).isEqualTo(originalSegments);
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testSplitPwleSegmentsAdapter_noPwleCapability_returnsOriginalSegments() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                //  startAmplitude, endAmplitude, startFrequencyHz, endFrequencyHz, duration
                new PwleSegment(0.0f, 1.0f, 300.0f, 300.0f, 5000)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 10,
                TEST_FREQUENCY_PROFILE);

        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ -1))
                .isEqualTo(-1);
        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ 1))
                .isEqualTo(1);

        assertThat(segments).isEqualTo(originalSegments);
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testSplitPwleSegmentsAdapter_noMaxEnvelopeEffectSize_returnsOriginalSegments() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                //  startAmplitude, endAmplitude, startFrequencyHz, endFrequencyHz, duration
                new PwleSegment(0.0f, 1.0f, 300.0f, 300.0f, 5000)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);
        VibratorInfo vibratorInfo = createVibratorInfo(/*maxEnvelopeControlPointDuration=*/ 0,
                /*maxEnvelopeEffectSize=*/ 10, TEST_FREQUENCY_PROFILE,
                IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ -1))
                .isEqualTo(-1);
        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ 1))
                .isEqualTo(1);

        assertThat(segments).isEqualTo(originalSegments);
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testSplitPwleSegmentsAdapter_withPwleCapability_adaptSegmentsCorrectly() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                //  startAmplitude, endAmplitude, startFrequencyHz, endFrequencyHz, duration
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 1000),
                new PwleSegment(0.0f, 1.0f, 300.0f, 300.0f, 5000)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                //  startAmplitude, endAmplitude, startFrequencyHz, endFrequencyHz, duration
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 1000),
                new PwleSegment(0.0f, 0.2f, 300.0f, 300.0f, 1000),
                new PwleSegment(0.2f, 0.4f, 300.0f, 300.0f, 1000),
                new PwleSegment(0.4f, 0.6f, 300.0f, 300.0f, 1000),
                new PwleSegment(0.6f, 0.8f, 300.0f, 300.0f, 1000),
                new PwleSegment(0.8f, 1.0f, 300.0f, 300.0f, 1000));
        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 10,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, /*repeatIndex= */ 0))
                .isEqualTo(0);
        assertThat(segments).isEqualTo(expectedSegments);
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testSplitPwleSegmentsAdapter_propagatesStartTime() {
        long startTime = 1234L;
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PwleSegment(0.0f, 1.0f, 300.0f, 300.0f, 5000, startTime)));
        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 10,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        mAdapter.adaptToVibrator(vibratorInfo, segments, -1);

        assertThat(segments.size()).isEqualTo(5);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(startTime);
        assertThat(segments.get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(2).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(3).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(4).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testSplitPwleSegmentsAdapter_withCompositionApi_splitsBySize() {
        // limit = 3 points (2 segments)
        // [S0, S1, S2, S3, S4] -> Points: [Start(0), End(0), End(1), End(2), End(3), End(4)]
        // Should break after S1 (3 points)
        // Then [S2, S3, S4] -> Should break after S3 (3 points)
        // Result: [S0, S1, S2(anchored), S3, S4(anchored)]
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 0.5f, 200.0f, 200.0f, 100),
                new PwleSegment(0.5f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 0.5f, 200.0f, 200.0f, 100),
                new PwleSegment(0.5f, 1.0f, 200.0f, 200.0f, 100)));

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 3,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        mAdapter.adaptToVibrator(vibratorInfo, segments, -1);

        assertThat(segments.size()).isEqualTo(5);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(segments.get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(2).getStartTimeMillis()).isEqualTo(200); // 100 + 100
        assertThat(segments.get(3).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(4).getStartTimeMillis()).isEqualTo(400); // 200 + 100 + 100
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testSplitPwleSegmentsAdapter_withCompositionApi_respectsBestBreakPosition() {
        // limit = 4 points (3 segments)
        // [S0(1.0), S1(0.0), S2(1.0), S3(1.0)]
        // S1 has end amplitude 0.0, which is a better break position.
        // Even though we could fit S2, we should prefer breaking at S1.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 0.0f, 200.0f, 200.0f, 100),
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 1.0f, 200.0f, 200.0f, 100)));

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 4,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        mAdapter.adaptToVibrator(vibratorInfo, segments, -1);

        assertThat(segments.size()).isEqualTo(4);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(segments.get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(2).getStartTimeMillis()).isEqualTo(200); // Broken at S1.end
        assertThat(segments.get(3).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testSplitPwleSegmentsAdapter_withCompositionApi_splitsAfterNonPwle() {
        // [Step(100), Pwle(100), Pwle(100), Pwle(100)]
        // limit = 3 points (2 segments)
        // Sequence starting at i=1: [S1, S2, S3]
        // Should break after S2.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new android.os.vibrator.StepSegment(0.5f, 0, 100),
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 1.0f, 200.0f, 200.0f, 100),
                new PwleSegment(1.0f, 1.0f, 200.0f, 200.0f, 100)));

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 3,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        mAdapter.adaptToVibrator(vibratorInfo, segments, -1);

        assertThat(segments.size()).isEqualTo(4);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(segments.get(1).getStartTimeMillis()).isEqualTo(-1); // Starts after step
        assertThat(segments.get(2).getStartTimeMillis()).isEqualTo(-1);
        assertThat(segments.get(3).getStartTimeMillis()).isEqualTo(300); // Broken after S2
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void
            testSplitPwleSegmentsAdapter_withCompositionApi_limitOfOne_returnsOriginalSegments() {
        // A PwleSegment has 2 points. If limit is 1, it's invalid for PWLE.
        // splitBySize should return early to avoid infinite loops.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PwleSegment(0.0f, 1.0f, 200.0f, 200.0f, 100)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        VibratorInfo vibratorInfo = createVibratorInfo(
                /*maxEnvelopeControlPointDuration=*/1000, /*maxEnvelopeEffectSize=*/ 1,
                TEST_FREQUENCY_PROFILE, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);

        assertThat(mAdapter.adaptToVibrator(vibratorInfo, segments, -1)).isEqualTo(-1);
        assertThat(segments).isEqualTo(originalSegments);
    }

    private static VibratorInfo createVibratorInfo(int maxEnvelopeControlPointDuration,
            int maxEnvelopeEffectSize,
            VibratorInfo.FrequencyProfile frequencyProfile, int... capabilities) {
        return new VibratorInfo.Builder(0)
                .setCapabilities(IntStream.of(capabilities).reduce((a, b) -> a | b).orElse(0))
                .setFrequencyProfile(frequencyProfile)
                .setMaxEnvelopeEffectSize(maxEnvelopeEffectSize)
                .setMaxEnvelopeEffectControlPointDurationMillis(maxEnvelopeControlPointDuration)
                .build();
    }
}
