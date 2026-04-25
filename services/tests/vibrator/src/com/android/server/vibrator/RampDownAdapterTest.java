/*
 * Copyright (C) 2021 The Android Open Source Project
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class RampDownAdapterTest {
    @org.junit.Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int TEST_RAMP_DOWN_DURATION = 20;
    private static final VibratorInfo EMPTY_VIBRATOR_INFO = new VibratorInfo.Builder(0).build();

    private RampDownAdapter mAdapter;

    @Before
    public void setUp() throws Exception {
        mAdapter = new RampDownAdapter(TEST_RAMP_DOWN_DURATION);
    }

    @Test
    public void testPrebakedAndPrimitiveSegments_keepsListUnchanged() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PrebakedSegment(
                        VibrationEffect.EFFECT_CLICK, false, VibrationEffect.EFFECT_STRENGTH_LIGHT),
                new PrimitiveSegment(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 10)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0));
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1, 0));

        assertEquals(originalSegments, segments);
    }

    @Test
    public void testStepSegments_withNoOffSegment_keepsListUnchanged() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 100),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 20)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0));
        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 0));

        assertEquals(originalSegments, segments);
    }

    @Test
    public void testStepSegments_withNoRampDownDuration_keepsOriginalSteps() {
        mAdapter = new RampDownAdapter(/* rampDownDuration= */ 0);

        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 100)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0));
        assertEquals(2, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 2, 0));
        assertEquals(originalSegments, segments);
    }

    @Test
    public void testStepSegments_withShortZeroSegment_replaceWithStepsDown() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 5));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void
            testStepSegments_withLongZeroSegment_replaceWithStepsDownWithRemainingOffSegment() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 50),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.75f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.25f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 35),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testStepSegments_withZeroSegmentBeforeRepeat_fixesRepeat() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 50),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.75f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.25f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 35),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100));

        // Repeat index fixed after intermediate steps added
        assertEquals(5, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 2, 0));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testStepSegments_withZeroSegmentAfterRepeat_preservesRepeat() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 100));

        assertEquals(3, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 2, 0));
        assertEquals(expectedSegments, segments);
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withZeroSegmentAtRepeat_fixesRepeatAndAppendOriginalToListEnd() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 50),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 100)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.75f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.25f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 35),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 100),
                // Original zero segment appended to the end of new looping vibration,
                // then converted to ramp down as well.
                new StepSegment(/* amplitude= */ 0.75f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0.25f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 35));

        // Repeat index fixed after intermediate steps added
        assertEquals(5, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1, 0));
        assertEquals(expectedSegments, segments);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withZeroSegmentAtRepeat_fixesRepeatWithRampDownToLoop() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 50),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 100)));

        // 1. addRampDownToZeroAmplitudeSegments:
        //    Replaces OFF(50) at index 1 with [0.75, 0.5, 0.25, 0] (5ms each, last 35ms).
        //    Repeat index 1 becomes 1 + 3 = 4.
        //    Segments: [ON(1, 10), Step(0.75, 5), Step(0.5, 5), Step(0.25, 5), Step(0, 35),
        //               ON(1, 100)]
        //
        // 2. addRampDownToLoop(segments, 4, 0):
        //    lastAmplitude = 1. offSegment = Step(0, 35). rampDownDuration = 20. consume = 20.
        //    Splits Step(0, 35) into Step(0, 20) and Step(0, 15).
        //    Repeat index 4 becomes 5.
        //    Appends ramp down (20ms) from last amplitude (1) to end.

        assertEquals(5, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1, 0));

        assertEquals(11, segments.size());
        // Ramp down starts at index 1
        assertEquals(0.75f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        // Loop back point at index 5 (points to Step(0, 15))
        assertEquals(0f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        assertEquals(20, segments.get(4).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
        assertEquals(15, segments.get(5).getDuration());
        // Original ON(1, 100) now at index 6
        assertEquals(1f, ((StepSegment) segments.get(6)).getAmplitude(), 0.01f);
        // Ramp down at the end (indices 7-10)
        assertEquals(0.75f, ((StepSegment) segments.get(7)).getAmplitude(), 0.01f);
        assertEquals(0f, ((StepSegment) segments.get(10)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(10).getDuration());
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withRepeatToNonZeroSegment_keepsOriginalSteps() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0.8f, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 100)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 0));

        assertEquals(originalSegments, segments);
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withRepeatToShortZeroSegment_skipAndAppendRampDown() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 30)));
        List<VibrationEffectSegment> expectedSegments = Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 30),
                new StepSegment(/* amplitude= */ 0.5f, /* duration= */ 5),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 5));

        // Shift repeat index to the right to use append instead of zero segment.
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 0));

        assertEquals(expectedSegments, segments);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAdaptToVibrator_withRepeatingDuration_capsRampDown() {
        // Loop: [OFF(2), ON(10)]
        // repeatingDurationMillis = 15.
        // repeatingSegmentsDuration = 12. implicitGap = 3.
        // availableDuration = 2 (OFF) + 3 (gap) = 5.
        // rampDownDuration = min(20, 5) = 5.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 2, /* startTime= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 2)));

        mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 15);

        // Result: [OFF(2), ON(10), Step(0, 5)]
        // Repeat index: 1 (points to ON(10))
        assertEquals(3, segments.size());
        assertEquals(0f, ((StepSegment) segments.get(0)).getAmplitude(), 0.01f);
        assertEquals(2, segments.get(0).getDuration());
        assertEquals(1f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(2).getDuration());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withPreambleAndRepeatingDuration_capsRampDown() {
        // Preamble: ON(100) -> will be ramped down by addRampDownToZeroAmplitudeSegments.
        // Repeating: [OFF(2), ON(10)]
        // repeatingDurationMillis = 15.
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(
                                        /* amplitude= */ 1,
                                        /* duration= */ 100,
                                        /* startTimeMillis= */ 0),
                                new StepSegment(
                                        /* amplitude= */ 0,
                                        /* duration= */ 2,
                                        /* startTimeMillis= */ 100),
                                new StepSegment(
                                        /* amplitude= */ 1,
                                        /* duration= */ 10,
                                        /* startTimeMillis= */ 102)));

        // 1. addRampDownToZeroAmplitudeSegments:
        //    ON(100) -> OFF(2) transition.
        //    createStepsDown(1, 2) -> Step(0, 2).
        //    Segments: [ON(100, 0), Step(0, 2, 100), ON(10, 102)]
        //    repeatIndex was 1, becomes 1 + 0 = 1.

        // 2. addRampDownToLoop(segments, 1, 15):
        //    segments.get(1) is OFF(2).
        //    segments.get(2) is ON(10, 102).
        //    repeatingSegmentsDuration = (102 + 10) - segments.get(1).getStartTimeMillis() = 112 -
        // 100 = 12.
        //    implicitGap = 15 - 12 = 3.
        //    availableDuration = 2 + 3 = 5.
        //    rampDownDuration = 5.
        //    Segments: [ON(100, 0), Step(0, 2, 100), ON(10, 102), Step(0, 5, -1)]
        //    repeatIndex becomes 2.

        assertEquals(2, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1, 15));
        assertEquals(4, segments.size());
        assertEquals(0f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        assertEquals(2, segments.get(1).getDuration());
        assertEquals(1f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(10, segments.get(2).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(3).getDuration());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAdaptToVibrator_withRepeatingDuration_noGap_keepsLoopDuration() {
        // Loop: [OFF(20), ON(10)]
        // repeatingDurationMillis = 30. (Sum of segments = 30, no gap)
        // availableDuration = 20 (OFF) + 0 (gap) = 20.
        // rampDownDuration = 20.
        // consume = 20.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 20, /* startTime= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 20)));

        // repeatIndex should move past the consumed OFF(20) preamble
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 30));

        // Result: [OFF(20), ON(10), RampDownSteps(20)]
        // Loop (index 1): [ON(10), RampDownSteps(20)]. Sum = 30. Correct.
        assertEquals(6, segments.size()); // OFF(20) + ON(10) + 4 steps of 5ms
        assertEquals(20, segments.get(0).getDuration());
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(5, segments.get(2).getDuration());
        assertEquals(0.75f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(3).getDuration());
        assertEquals(0.5f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(4).getDuration());
        assertEquals(0.25f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(5).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAdaptToVibrator_withRepeatingDuration_smallGap_capsRampDown() {
        // Loop: [OFF(4), ON(10)]
        // repeatingDurationMillis = 15.
        // repeatingSegmentsDuration = 14. implicitGap = 1.
        // availableDuration = 4 (OFF) + 1 (gap) = 5.
        // rampDownDuration = min(20, 5) = 5.
        // consume = 5 - 1 = 4.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 4, /* startTime= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 4)));

        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 15));

        // Result: [OFF(4), ON(10), Step(0, 5)]
        // Loop (index 1): [ON(10), Step(0, 5)]. Sum = 15. Correct.
        assertEquals(3, segments.size());
        assertEquals(1f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(2).getDuration());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void
            testAdaptToVibrator_withTimelinedSegments_correctlyCalculatesDuration() {
        // [ON(10, 0), ON(10, -1), ON(10, 100), OFF(10, -1)]
        // Loop starts at index 3: [OFF(10, -1)]
        // Repeating duration of index 3 part:
        // absoluteStartTime(index 3) = absEndTime(index 2) = 100 + 10 = 110.
        // absoluteEndTime(index 3) = 110 + 10 = 120.
        // Repeating segments duration = 120 - 110 = 10.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ -1),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 100),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10, /* startTime= */ -1)));

        // 1. addRampDownToZeroAmplitudeSegments:
        //    Gap between index 1 (ends at 20) and index 2 (starts at 100).
        //    Inserts OFF(20, 20) at index 2. repeatIndex becomes 4.
        //    Replaces newly added OFF at index 2 with 4 steps. repeatIndex becomes 7.
        //    Replaces OFF(10) (originally at index 3, now at 7) with 2 steps.
        //    Repeat index 7 matches, so original OFF(10) is added at the end.
        //    Repeat index becomes 7 + 1 + 1 = 9.
        //    Segments: [ON(10, 0), ON(10, -1), R1, R2, R3, R4, ON(10, 100), Step(0.5, 5), Step(0,
        // 5), OFF(10)]

        assertEquals(9, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 3, 150));

        assertEquals(10, segments.size());
        assertEquals(10, segments.get(0).getDuration());
        assertEquals(1f, ((StepSegment) segments.get(0)).getAmplitude(), 0.01f);
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(1f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        // Ramp down steps for the gap between 20ms and 100ms
        assertEquals(5, segments.get(2).getDuration());
        assertEquals(0.75f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(3).getDuration());
        assertEquals(0.5f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(4).getDuration());
        assertEquals(0.25f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(5).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
        // Original anchored ON segment
        assertEquals(10, segments.get(6).getDuration());
        assertEquals(1f, ((StepSegment) segments.get(6)).getAmplitude(), 0.01f);
        assertEquals(100, segments.get(6).getStartTimeMillis());
        // Ramp down steps for the repeated OFF segment
        assertEquals(5, segments.get(7).getDuration());
        assertEquals(0.5f, ((StepSegment) segments.get(7)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(8).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(8)).getAmplitude(), 0.01f);
        // Original OFF segment moved to end
        assertEquals(10, segments.get(9).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(9)).getAmplitude(), 0.01f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAdaptToVibrator_withRepeatingDuration_entirelyInGap_doesNotShortenSegment() {
        // Loop: [OFF(2), ON(10)]
        // repeatingDurationMillis = 40.
        // repeatingSegmentsDuration = 12. implicitGap = 28.
        // availableDuration = 2 + 28 = 30.
        // rampDownDuration = min(20, 30) = 20.
        // consume = max(0, 20 - 28) = 0.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 2, /* startTime= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 2)));

        // repeatIndex should not move because some logic might depend on it
        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 40));

        // Result: [OFF(2), ON(10), RampDownSteps(20)]
        assertEquals(6, segments.size());
        assertEquals(2, segments.get(0).getDuration());
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(5, segments.get(2).getDuration());
        assertEquals(0.75f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(3).getDuration());
        assertEquals(0.5f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(4).getDuration());
        assertEquals(0.25f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        assertEquals(5, segments.get(5).getDuration());
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAdaptToVibrator_withAnchoredSegmentSplit_propagateStartTimeCorrectly() {
        // Loop: [OFF(20, 100), ON(10, 120)]
        // repeatingDurationMillis = 50.
        // repeatingSegmentsDuration = 130 - 100 = 30. implicitGap = 20.
        // We want consume = 15. So availableDuration = off(20) + gap(20) = 40.
        // rampDownDuration = 15.
        // To get rampDownDuration = 15, we need mRampDownDuration = 15.
        mAdapter = new RampDownAdapter(15);

        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 20, /* startTime= */ 100),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTime= */ 120)));

        // implicitGap = 50 - (130 - 100) = 20.
        // available = 20 + 20 = 40.
        // rampDown = min(15, 40) = 15.
        // consume = max(0, 15 - 20) = 0.
        // Wait, if gap is larger than rampDown, consume is 0.
        // I need gap to be SMALLER than rampDown.
        // Let's set repeatingDurationMillis = 35. gap = 35 - 30 = 5.
        // available = 20 + 5 = 25.
        // rampDown = min(15, 25) = 15.
        // consume = max(0, 15 - 5) = 10.
        // offDuration (20) > consume (10). Split happens!
        // First part: duration 10, startTime 100.
        // Second part: duration 10, startTime should be 110.

        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 35));

        assertEquals(6, segments.size());
        assertEquals(10, segments.get(0).getDuration());
        assertEquals(100, segments.get(0).getStartTimeMillis());
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(110, segments.get(1).getStartTimeMillis());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withZeroSegmentAndExtraOffDuration_splitsSegment() {
        // Ramp down duration = 20.
        // Effect: [OFF(0, 10, 0), ON(1, 10, 35)]
        // repeatIndex = 0.
        // repeatingDurationMillis = 50.
        // Gap after OFF(10) is 25ms.
        //
        // 1. addRampDownToZeroAmplitudeSegments:
        //    i=1. previousAmplitude = 0. Nothing.
        //
        // 2. addRampDownToLoop(segments, 0, 50):
        //    lastAmplitude = 1. offSegment = OFF(10, 0).
        //    repeatingStartOffDuration = 10 (segment) + 25 (gap) = 35.
        //    repeatingSegmentsDuration = 45 - 0 = 45.
        //    iterationGapMillis = max(0, 50 - 45) = 5.
        //    availableOffDuration = 35 + 5 = 40.
        //    actualRampDownDuration = min(20, 40) = 20.
        //    rampDownDurationFromFirstRepeating = 20 - 5 = 15.
        //    firstRepeatingSegmentDuration (10) <= 15. Entirely consumed!
        //    Repeat index 0 becomes 1 (points to ON(10, 35)).
        //    Appends 4 steps down (20ms).
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10, /* startTimeMillis= */ 0),
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10,
                        /* startTimeMillis= */ 35)));

        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0, 50));

        // Result: [OFF(10, 0), ON(10, 35), Step(0.75, 5), Step(0.5, 5),
        //          Step(0.25, 5), Step(0, 5)]
        assertEquals(6, segments.size());
        assertEquals(10, segments.get(0).getDuration());
        assertEquals(0, segments.get(0).getStartTimeMillis());
        assertEquals(10, segments.get(1).getDuration());
        assertEquals(35, segments.get(1).getStartTimeMillis());

        // Steps down at the end (indices 2-5)
        assertEquals(0.75f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(0.5f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(0.25f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_propagatesStartTime() {
        long startTime = 1234L;
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(/* amplitude= */ 1, /* duration= */ 10, /* startTimeMillis= */ 0),
                new StepSegment(/* amplitude= */ 0, /* duration= */ 10, startTime)));

        mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0);

        // Result: [ON(10, 0), R1, R2, R3, R4, OFF(10, 1234)]
        // where R1-R4 are ramp down steps filling the gap starting at t=10.
        assertEquals(6, segments.size());
        assertEquals(0, segments.get(0).getStartTimeMillis());
        assertEquals(1f, ((StepSegment) segments.get(0)).getAmplitude(), 0.01f);
        // Ramp down starts at t=10 (end of first segment)
        assertEquals(10, segments.get(1).getStartTimeMillis());
        assertEquals(0.75f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        assertEquals(0.5f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(0.25f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(0f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);
        // Original anchored OFF segment
        assertEquals(startTime, segments.get(5).getStartTimeMillis());
        assertEquals(0f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testStepSegments_withLargeGap_doesNotOverflow() {
        long largeGap = (long) Integer.MAX_VALUE + 100;
        long startTimeMillis = 100 + largeGap;

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new StepSegment(1.0f, 100, 0));
        segments.add(new StepSegment(0.5f, 100, startTimeMillis));

        mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1, 0);

        // We expect a ramp down to be inserted.
        // With TEST_RAMP_DOWN_DURATION = 20 and STEP_DURATION_IN_MILLIS = 5, it should be 4 steps.
        // The original second segment (0.5f) should now be at index 5.

        assertEquals(6, segments.size());
        assertTrue(segments.get(1) instanceof StepSegment);
        assertEquals(0.75f, ((StepSegment) segments.get(1)).getAmplitude(), 0.01f);
        assertEquals(0.50f, ((StepSegment) segments.get(2)).getAmplitude(), 0.01f);
        assertEquals(0.25f, ((StepSegment) segments.get(3)).getAmplitude(), 0.01f);
        assertEquals(0.00f, ((StepSegment) segments.get(4)).getAmplitude(), 0.01f);

        // The original segment remains at the end
        assertTrue(segments.get(5) instanceof StepSegment);
        assertEquals(0.5f, ((StepSegment) segments.get(5)).getAmplitude(), 0.01f);
        assertEquals(startTimeMillis, segments.get(5).getStartTimeMillis());
    }
}
