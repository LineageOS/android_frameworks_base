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

package com.android.server.vibrator;

import static org.junit.Assert.assertEquals;

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ZeroDurationSegmentsAdapterTest {
    private static final VibratorInfo EMPTY_VIBRATOR_INFO = new VibratorInfo.Builder(0).build();

    private ZeroDurationSegmentsAdapter mAdapter;

    @Before
    public void setUp() throws Exception {
        mAdapter = new ZeroDurationSegmentsAdapter();
    }

    @Test
    public void testAllPositiveDurations_keepsListUnchanged() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 10),
                new StepSegment(1.0f, 20),
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false,
                        VibrationEffect.EFFECT_STRENGTH_LIGHT)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));

        assertEquals(originalSegments, segments);
    }

    @Test
    public void testStepSegmentsWithZeroDuration_removesThem() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new StepSegment(1.0f, 20),
                new StepSegment(0.0f, 0),
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false,
                        VibrationEffect.EFFECT_STRENGTH_LIGHT),
                new StepSegment(0.8f, 0)));

        List<VibrationEffectSegment> expectedSegments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false,
                        VibrationEffect.EFFECT_STRENGTH_LIGHT)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testConsecutiveZeroDurationSegments_removesAll() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new StepSegment(0.6f, 0),
                new StepSegment(1.0f, 20),
                new StepSegment(0.7f, 0),
                new StepSegment(0.8f, 0)));

        List<VibrationEffectSegment> expectedSegments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testNonStepSegmentsWithZeroDuration_keepsThem() {
        // PrimitiveSegment with 0 delay. Note: PrimitiveSegment duration is usually fixed by HAL,
        // but it has a delay property.
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new PrimitiveSegment(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 0),
                new StepSegment(0.5f, 10)));
        List<VibrationEffectSegment> originalSegments = new ArrayList<>(segments);

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));
        assertEquals(originalSegments, segments);
    }

    @Test
    public void testRepeatIndexAdjustment_decrementsIfBeforeRemoved() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new StepSegment(1.0f, 20),
                new StepSegment(0.6f, 0),
                new StepSegment(0.8f, 30)));

        // Initial repeatIndex = 3 (pointing to StepSegment(0.8f, 30))
        // After removing index 0 and index 2:
        // [StepSegment(1.0f, 20), StepSegment(0.8f, 30)]
        // Final repeatIndex should be 1.
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 3));

        List<VibrationEffectSegment> expectedSegments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new StepSegment(0.8f, 30)));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testRepeatIndexAdjustment_remainsSameIfAfterRemoved() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new StepSegment(0.5f, 0)));

        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0));
        assertEquals(1, segments.size());
    }

    @Test
    public void testRepeatIndexAdjustment_repeatingSegmentRemoved() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new StepSegment(0.5f, 0), // repeatIndex points here
                new StepSegment(0.8f, 30)));

        // repeatIndex points to index 1 which is removed.
        // It should now point to index 1 again, which is StepSegment(0.8f, 30).
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));

        List<VibrationEffectSegment> expectedSegments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new StepSegment(0.8f, 30)));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testRepeatIndexAdjustment_lastRepeatingSegmentRemoved() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(1.0f, 20),
                new StepSegment(0.5f, 0))); // repeatIndex points here

        // repeatIndex points to index 1 which is removed.
        // Since it was the last element, repeatIndex becomes -1.
        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));
        assertEquals(1, segments.size());
    }

    @Test
    public void testOnlyZeroDurationSegments_returnsEmptyListAndInvalidRepeat() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new StepSegment(0.6f, 0)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0));
        assertEquals(0, segments.size());
    }

    @Test
    public void testRepeatIndexAdjustment_pointsToFirstRemoved() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0), // repeatIndex points here
                new StepSegment(1.0f, 20)));

        // repeatIndex points to index 0 which is removed.
        // It should now point to index 0 again, which is StepSegment(1.0f, 20).
        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 0));
        assertEquals(1, segments.size());
        assertEquals(new StepSegment(1.0f, 20), segments.get(0));
    }

    @Test
    public void testMixedSegments_onlyRemovesZeroDurationSteps() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false,
                        VibrationEffect.EFFECT_STRENGTH_MEDIUM),
                new StepSegment(0.6f, 0),
                new PrimitiveSegment(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 0),
                new StepSegment(0.7f, 10)));

        List<VibrationEffectSegment> expectedSegments = new ArrayList<>(Arrays.asList(
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false,
                        VibrationEffect.EFFECT_STRENGTH_MEDIUM),
                new PrimitiveSegment(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 0),
                new StepSegment(0.7f, 10)));

        // repeat points to Prebaked
        assertEquals(0, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));
        assertEquals(expectedSegments, segments);
    }

    @Test
    public void testRepeatIndexAdjustment_allSegmentsRemoved_returnsInvalidRepeat() {
        List<VibrationEffectSegment> segments = new ArrayList<>(Arrays.asList(
                new StepSegment(0.5f, 0),
                new StepSegment(0.6f, 0)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));
        assertEquals(0, segments.size());
    }
}
