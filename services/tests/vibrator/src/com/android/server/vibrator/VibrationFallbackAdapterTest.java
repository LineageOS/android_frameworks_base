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

import static android.os.VibrationEffect.Composition.DELAY_TYPE_PAUSE;
import static android.os.VibrationEffect.Composition.PRIMITIVE_CLICK;
import static android.os.VibrationEffect.EFFECT_CLICK;
import static android.os.VibrationEffect.EFFECT_THUD;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.hardware.vibrator.IVibrator;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorInfo;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationConfig;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class VibrationFallbackAdapterTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public MockitoRule mMockitoRule = MockitoJUnit.rule();

    private static final float TEST_RESONANT_FREQUENCY = 150f;
    private static final float TEST_Q_FACTOR = 20f;
    private static final float[] TEST_FREQUENCIES = {50f, 150f, 250f};
    private static final float[] TEST_OUTPUT_ACCELERATIONS = {0.1f, 1f, 0.1f};

    private static final VibratorInfo.FrequencyProfile TEST_FREQUENCY_PROFILE =
            new VibratorInfo.FrequencyProfile(
                    TEST_RESONANT_FREQUENCY, TEST_FREQUENCIES, TEST_OUTPUT_ACCELERATIONS);

    private static final VibratorInfo EMPTY_VIBRATOR_INFO =
            new VibratorInfo.Builder(0)
                    .setQFactor(TEST_Q_FACTOR)
                    .setFrequencyProfile(TEST_FREQUENCY_PROFILE)
                    .build();
    private static final VibratorInfo PWLE_VIBRATOR_INFO =
            new VibratorInfo.Builder(0)
                    .setCapabilities(
                            IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                    | IVibrator.CAP_AMPLITUDE_CONTROL
                                    | IVibrator.CAP_FREQUENCY_CONTROL
                                    | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                    .setQFactor(TEST_Q_FACTOR)
                    .setFrequencyProfile(TEST_FREQUENCY_PROFILE)
                    .build();
    private static final VibratorInfo AMP_CTRL_VIBRATOR_INFO =
            new VibratorInfo.Builder(0)
                    .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                    .setQFactor(TEST_Q_FACTOR)
                    .setFrequencyProfile(TEST_FREQUENCY_PROFILE)
                    .build();

    private final SparseArray<VibrationEffect> mFallbackEffects = new SparseArray<>();
    private final SparseArray<VibrationEffect> mPrimitiveWaveformFallbackEffects =
            new SparseArray<>();
    private final SparseArray<VibrationEffect> mPrimitivePwleFallbackEffects = new SparseArray<>();

    @Mock private VibrationSettings mSettings;

    private VibrationFallbackAdapter mAdapter;

    @Before
    public void setUp() {
        when(mSettings.getFallbackEffects()).thenReturn(mFallbackEffects);
        when(mSettings.getPrimitiveWaveformFallbackEffects())
                .thenReturn(mPrimitiveWaveformFallbackEffects);
        when(mSettings.getPrimitivePwleFallbackEffects()).thenReturn(mPrimitivePwleFallbackEffects);
        when(mSettings.getDefaultVibrationAmplitude()).thenReturn(255);
        mAdapter = new VibrationFallbackAdapter(mSettings);
    }


    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrebakedFallback_withTimeShifting() {
        mFallbackEffects.put(
                EFFECT_THUD,
                VibrationEffect.createWaveform(new long[] {10, 20}, new int[] {100, 200}, -1));

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrebakedSegment(
                                        EFFECT_THUD,
                                        true,
                                        VibrationEffect.EFFECT_STRENGTH_LIGHT,
                                        50))); // startTimeMillis = 50

        // Use vibrator info with amplitude control to avoid flattening to DEFAULT_AMPLITUDE
        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(2);
        // The first segment of the fallback should inherit the 50ms start time.
        assertThat(segments.get(0)).isEqualTo(new StepSegment(100f / 255, 10, 50));
        assertThat(segments.get(1)).isEqualTo(new StepSegment(200f / 255, 20, -1));
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrebakedFallback_forClick_whenUnsupported() {
        mFallbackEffects.put(
                EFFECT_CLICK,
                VibrationEffect.createWaveform(new long[] {10, 20}, new int[] {100, 200}, -1));

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrebakedSegment(
                                        EFFECT_CLICK,
                                        true,
                                        VibrationEffect.EFFECT_STRENGTH_LIGHT,
                                        50)));

        // AMP_CTRL_VIBRATOR_INFO does not support EFFECT_CLICK in hardware.
        // It should fallback to the custom waveform.
        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(new StepSegment(100f / 255, 10, 50));
        assertThat(segments.get(1)).isEqualTo(new StepSegment(200f / 255, 20, -1));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_HAPTICS_FALLBACK_SUPPORT,
        Flags.FLAG_FIX_CLICK_FALLBACK_AMPLITUDE_ISSUE
    })
    public void testPrebakedFallback_resolvesDefaultAmplitudeWhenFlagEnabled() {
        mFallbackEffects.put(
                EFFECT_THUD, VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE));
        when(mSettings.getDefaultVibrationAmplitude()).thenReturn(153);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrebakedSegment(
                                        EFFECT_THUD,
                                        true,
                                        VibrationEffect.EFFECT_STRENGTH_MEDIUM,
                                        50)));

        mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1);

        assertThat(segments).hasSize(1);
        // When mVibrationConfig is null, default scale factor 1.0f is used: 153/255 = 0.6
        assertThat(((StepSegment) segments.get(0)).getAmplitude()).isWithin(1e-5f).of(153f / 255f);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(50);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_HAPTICS_FALLBACK_SUPPORT,
        Flags.FLAG_FIX_CLICK_FALLBACK_AMPLITUDE_ISSUE
    })
    public void testPrebakedFallback_resolvesDefaultAmplitudeWithVibrationConfig() {
        mFallbackEffects.put(
                EFFECT_THUD, VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE));
        VibrationConfig config = mock(VibrationConfig.class);
        when(mSettings.getDefaultVibrationAmplitude()).thenReturn(153);
        when(mSettings.getVibrationConfig()).thenReturn(config);
        when(config.getVibrationScaleFactor(Vibrator.VIBRATION_INTENSITY_LOW, 1.0f))
                .thenReturn(0.5f);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrebakedSegment(
                                        EFFECT_THUD,
                                        true,
                                        VibrationEffect.EFFECT_STRENGTH_LIGHT,
                                        50)));

        mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1);

        assertThat(segments).hasSize(1);
        // (153/255) * 0.5 = 0.3
        assertThat(((StepSegment) segments.get(0)).getAmplitude())
                .isWithin(1e-5f)
                .of((153f / 255f) * 0.5f);
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(50);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrimitiveFallback_withDelayPreservation() {
        mPrimitiveWaveformFallbackEffects.put(
                PRIMITIVE_CLICK,
                VibrationEffect.createWaveform(new long[] {20}, new int[] {255}, -1));

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0f, 0, 0), // Anchored segment
                                new PrimitiveSegment(
                                        PRIMITIVE_CLICK,
                                        1f,
                                        30,
                                        DELAY_TYPE_PAUSE))); // delay = 30ms

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(3);
        // The anchor
        assertThat(segments.get(0)).isEqualTo(new StepSegment(0f, 0, 0));
        // 30ms 0-amplitude step prepended for the delay
        assertThat(segments.get(1)).isEqualTo(new StepSegment(0f, 30, -1));
        assertThat(segments.get(2)).isEqualTo(new StepSegment(1f, 20, -1));
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPresetFallback_withScalingAndStartTime() {
        mPrimitiveWaveformFallbackEffects.put(
                PRIMITIVE_CLICK,
                VibrationEffect.createWaveform(new long[] {20}, new int[] {255}, -1));

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PresetSegment(
                                        VibrationEffect.Preset.PRESET_CLICK,
                                        0.5f,
                                        100))); // startTimeMillis = 100, scale = 0.5

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(1);
        // Scaled to 0.5f and started at 100ms
        assertThat(segments.get(0)).isEqualTo(new StepSegment(0.5f, 20, 100));
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrimitiveFallback_toBasicPwle() {
        BasicPwleSegment pwleSegment = new BasicPwleSegment(0f, 1f, 0.5f, 1.0f, 50);
        VibrationEffect fallbackEffect =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(pwleSegment)), -1);

        mPrimitivePwleFallbackEffects.put(PRIMITIVE_CLICK, fallbackEffect);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrimitiveSegment(PRIMITIVE_CLICK, 1f, 0, DELAY_TYPE_PAUSE)));

        assertEquals(-1, mAdapter.adaptToVibrator(PWLE_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(1);
        assertThat(segments.get(0)).isEqualTo(pwleSegment);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPresetFallback_toBasicPwle() {
        BasicPwleSegment pwleSegment = new BasicPwleSegment(0f, 1f, 0.5f, 1.0f, 50);
        VibrationEffect fallbackEffect =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(pwleSegment)), -1);

        mPrimitiveWaveformFallbackEffects.put(VibrationEffect.Preset.PRESET_CLICK, fallbackEffect);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, 1.0f, 0)));

        assertEquals(-1, mAdapter.adaptToVibrator(PWLE_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(1);
        BasicPwleSegment actual = (BasicPwleSegment) segments.get(0);
        assertEquals(pwleSegment.getStartIntensity(), actual.getStartIntensity(), 0.0f);
        assertEquals(pwleSegment.getEndIntensity(), actual.getEndIntensity(), 0.0f);
        assertEquals(pwleSegment.getStartSharpness(), actual.getStartSharpness(), 0.0f);
        assertEquals(pwleSegment.getEndSharpness(), actual.getEndSharpness(), 0.0f);
        assertEquals(pwleSegment.getDuration(), actual.getDuration());
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrimitiveFallback_prefersWaveformWhenPwleUnsupported() {
        BasicPwleSegment pwleSegment = new BasicPwleSegment(0f, 1f, 0.5f, 1.0f, 50);
        VibrationEffect pwleFallback =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(pwleSegment)), -1);

        StepSegment stepSegment = new StepSegment(0.5f, 20, -1);
        VibrationEffect waveformFallback =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(stepSegment)), -1);

        mPrimitivePwleFallbackEffects.put(PRIMITIVE_CLICK, pwleFallback);
        mPrimitiveWaveformFallbackEffects.put(PRIMITIVE_CLICK, waveformFallback);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrimitiveSegment(PRIMITIVE_CLICK, 1f, 0, DELAY_TYPE_PAUSE)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(1);
        assertThat(segments.get(0)).isEqualTo(stepSegment);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrimitiveFallback_withoutAmpControl_mapsToOnOff() {
        StepSegment stepSegment = new StepSegment(0.5f, 20, -1);
        VibrationEffect fallbackEffect =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(stepSegment)), -1);

        mPrimitiveWaveformFallbackEffects.put(PRIMITIVE_CLICK, fallbackEffect);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrimitiveSegment(PRIMITIVE_CLICK, 1f, 0, DELAY_TYPE_PAUSE)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // It should fall back to waveform, and then be mapped to On/Off!
        assertThat(segments.size()).isEqualTo(1);

        StepSegment step0 = (StepSegment) segments.get(0);
        assertThat(step0.getAmplitude()).isEqualTo(VibrationEffect.DEFAULT_AMPLITUDE);
        assertThat(step0.getDuration()).isEqualTo(20);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_disjointPwleSequences_processedSeparately() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(0f, 1f, 0f, 1f, 50, 0), // Sequence 1
                                new BasicPwleSegment(0f, 1f, 0f, 1f, 50, -1), // Sequence 1 cont.
                                new BasicPwleSegment(
                                        1f, 0f, 1f, 0f, 50, 200) // Sequence 2 (starts later)
                                ));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // Ensure we end up with StepSegments that properly jump back to start time 200
        boolean foundSecondSequence = false;
        for (int i = 1; i < segments.size(); i++) { // Skip the very first segment which is at 0
            if (segments.get(i).getStartTimeMillis() == 200) {
                foundSecondSequence = true;
                break;
            }
        }
        assertThat(foundSecondSequence).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_fallbackStaircase_withoutAmpControl() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 50, 200)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // It should expand into a staircase of StepSegments
        assertThat(segments.size()).isGreaterThan(1);
        assertThat(segments.get(0)).isInstanceOf(StepSegment.class);
        // First segment must keep the start time
        assertThat(segments.get(0).getStartTimeMillis()).isEqualTo(200);

        for (int i = 0; i < segments.size(); i++) {
            StepSegment step = (StepSegment) segments.get(i);
            if (i > 0) {
                assertThat(step.getStartTimeMillis()).isEqualTo(-1);
            }
            float amp = step.getAmplitude();
            assertTrue(
                    "Expected amplitude to be 0 or DEFAULT_AMPLITUDE (-1.0f) but got " + amp,
                    Float.compare(amp, 0f) == 0
                            || Float.compare(amp, VibrationEffect.DEFAULT_AMPLITUDE) == 0);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withAmpControl_smallAmplitudeFix() {
        // A PWLE segment that goes to 0 amplitude
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(1f, 0f, 1f, 0f, 10, 0),
                                new BasicPwleSegment(0f, 1f, 0f, 1f, 10, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments.size()).isGreaterThan(1);
        boolean hasSmallAmplitude = false;
        for (int i = 1; i < segments.size() - 1; i++) {
            StepSegment step = (StepSegment) segments.get(i);
            // It should be 1/255 instead of 0
            if (Float.compare(step.getAmplitude(), 1f / 255f) == 0) {
                hasSmallAmplitude = true;
                break;
            }
        }
        assertThat(hasSmallAmplitude).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testStepSegment_withoutAmpControl_mapsToOnOff() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0.5f, 100, 200), new StepSegment(0f, 100, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        assertThat(segments.size()).isEqualTo(2);

        StepSegment step0 = (StepSegment) segments.get(0);
        assertThat(step0.getAmplitude()).isEqualTo(VibrationEffect.DEFAULT_AMPLITUDE);
        assertThat(step0.getDuration()).isEqualTo(100);
        assertThat(step0.getStartTimeMillis()).isEqualTo(200);

        StepSegment step1 = (StepSegment) segments.get(1);
        assertThat(step1.getAmplitude()).isEqualTo(0f);
        assertThat(step1.getDuration()).isEqualTo(100);
        assertThat(step1.getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testStepSegment_withoutAmpControl_mapsToOnOff_mergesAdjacent() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0.5f, 100, 200),
                                new StepSegment(0.8f, 50, -1),
                                new StepSegment(0f, 30, -1),
                                new StepSegment(0f, 20, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        assertThat(segments.size()).isEqualTo(2);

        // Merged On
        StepSegment step0 = (StepSegment) segments.get(0);
        assertThat(step0.getAmplitude()).isEqualTo(VibrationEffect.DEFAULT_AMPLITUDE);
        assertThat(step0.getDuration()).isEqualTo(150);
        assertThat(step0.getStartTimeMillis()).isEqualTo(200);

        // Merged Off
        StepSegment step1 = (StepSegment) segments.get(1);
        assertThat(step1.getAmplitude()).isEqualTo(0f);
        assertThat(step1.getDuration()).isEqualTo(50);
        assertThat(step1.getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testStepSegment_withoutAmpControl_mapsToOnOff_updatesRepeatIndex() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0f, 30, 200),
                                new StepSegment(0f, 20, -1),
                                new StepSegment(0.5f, 100, -1)));

        // Repeat points to 2nd segment (index 1).
        // Even though segment 0 and segment 1 have the same mapped amplitude (0f),
        // they should not be merged because segment 1 is the repeat point.
        // Merging them would make the repeat loop start at the beginning of segment 0,
        // adding 30ms of unintended pause to the repeat loop.
        assertEquals(1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, 1));

        // The first two segments should NOT be merged because the second one is the repeat point.
        assertThat(segments.size()).isEqualTo(3);

        StepSegment step0 = (StepSegment) segments.get(0);
        assertThat(step0.getAmplitude()).isEqualTo(0f);
        assertThat(step0.getDuration()).isEqualTo(30);
        assertThat(step0.getStartTimeMillis()).isEqualTo(200);

        StepSegment step1 = (StepSegment) segments.get(1);
        assertThat(step1.getAmplitude()).isEqualTo(0f);
        assertThat(step1.getDuration()).isEqualTo(20);
        assertThat(step1.getStartTimeMillis()).isEqualTo(-1);

        StepSegment step2 = (StepSegment) segments.get(2);
        assertThat(step2.getAmplitude()).isEqualTo(VibrationEffect.DEFAULT_AMPLITUDE);
        assertThat(step2.getDuration()).isEqualTo(100);
        assertThat(step2.getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testMixedPwleSegments_withoutAmpControl_onlyBasicPwleFallbacked() {
        android.os.vibrator.PwleSegment mockPwle =
                org.mockito.Mockito.mock(android.os.vibrator.PwleSegment.class);
        when(mockPwle.getStartTimeMillis()).thenReturn(50L);
        when(mockPwle.getDuration()).thenReturn(100L);
        when(mockPwle.areVibrationFeaturesSupported(org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 50, 0), mockPwle));

        // Device supports neither PWLE nor Amplitude Control
        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // BasicPwleSegment should be expanded to StepSegments and then mapped to On/Off.
        // mockPwle should be kept as-is.

        assertThat(segments.size()).isGreaterThan(1);

        // The last segment should be our mockPwle
        assertThat(segments.get(segments.size() - 1)).isSameInstanceAs(mockPwle);

        // The segments before it should be StepSegments (from BasicPwle fallback)
        for (int i = 0; i < segments.size() - 1; i++) {
            assertThat(segments.get(i)).isInstanceOf(StepSegment.class);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testStepSegment_withAmpControl_preservesAmplitude() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(Arrays.asList(new StepSegment(0.5f, 100, 200)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments.size()).isEqualTo(1);
        StepSegment step = (StepSegment) segments.get(0);
        assertThat(step.getAmplitude()).isEqualTo(0.5f);
        assertThat(step.getDuration()).isEqualTo(100);
        assertThat(step.getStartTimeMillis()).isEqualTo(200);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testAdvancedPwle_skipsFallback() {
        // PWLE (Advanced) should NOT fallback if we removed support for it
        List<VibrationEffectSegment> segments =
                new ArrayList<>(Arrays.asList(new PwleSegment(0f, 1f, 150f, 150f, 50, 0)));

        mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1);
        assertThat(segments.size()).isEqualTo(1);
        assertThat(segments.get(0)).isInstanceOf(PwleSegment.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testRecursiveCascading() {
        // Primitive -> PWLE -> Waveform

        // Config: CLICK falls back to a BasicPwleSegment
        VibrationEffect.Composed fallbackEffect =
                new VibrationEffect.Composed(
                        Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 50, -1)), -1);
        mPrimitiveWaveformFallbackEffects.put(PRIMITIVE_CLICK, fallbackEffect);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0f, 0, 0), // Anchored segment
                                new PrimitiveSegment(PRIMITIVE_CLICK, 1f, 0, DELAY_TYPE_PAUSE)));

        // Adapt to device WITHOUT PWLE support
        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // Output should be a waveform (staircase), NOT a BasicPwleSegment
        assertThat(segments.size()).isEqualTo(2); // anchor + merged staircase segment
        assertThat(segments.get(0)).isInstanceOf(StepSegment.class);
        for (int i = 1; i < segments.size(); i++) {
            assertThat(segments.get(i)).isInstanceOf(StepSegment.class);
        }
    }

    private void verifyStaircaseDurationsAndAmplitudes(
            List<VibrationEffectSegment> segments, int[] expectedAmps255, int[] expectedDurations) {

        int expectedSize = expectedDurations.length;
        int actualSize = segments.size();

        if (actualSize == expectedSize - 1 && expectedDurations[expectedSize - 1] <= 3) {
            // The last step was dropped in actual durations due to rounding, which is fine.
        } else {
            assertThat(actualSize).isEqualTo(expectedSize);
        }

        for (int i = 0; i < actualSize; i++) {
            StepSegment step = (StepSegment) segments.get(i);
            assertThat(step.getAmplitude()).isWithin(0.01f).of(expectedAmps255[i] / 255f);
            int tolerance = 0;
            assertThat((int) step.getDuration()).isAtLeast(expectedDurations[i] - tolerance);
            assertThat((int) step.getDuration()).isAtMost(expectedDurations[i] + tolerance);
        }
    }

    private List<VibrationEffectSegment> createPwleSegments(float[] As, float[] Fs, int[] Ds) {
        List<VibrationEffectSegment> segments = new ArrayList<>();

        float p0_intensity = 0f;
        float p0_sharpness = Fs[0];

        float last_intensity = p0_intensity;
        float last_sharpness = p0_sharpness;

        if (As[0] != 0f) {
            float p_intensity = As[0];
            float p_sharpness = Fs[0];
            int duration = 20;
            segments.add(
                    new BasicPwleSegment(
                            last_intensity, p_intensity, last_sharpness, p_sharpness, duration));
            last_intensity = p_intensity;
            last_sharpness = p_sharpness;
        }

        float p1_intensity = As[1];
        float p1_sharpness = Fs[1];
        int duration1 = Ds[0];
        segments.add(
                new BasicPwleSegment(
                        last_intensity, p1_intensity, last_sharpness, p1_sharpness, duration1));
        last_intensity = p1_intensity;
        last_sharpness = p1_sharpness;

        float p2_intensity = As[2];
        float p2_sharpness = Fs[2];
        int duration2 = Ds[1];
        segments.add(
                new BasicPwleSegment(
                        last_intensity, p2_intensity, last_sharpness, p2_sharpness, duration2));
        last_intensity = p2_intensity;
        last_sharpness = p2_sharpness;

        if (As[2] != 0f) {
            float p_intensity = 0f;
            float p_sharpness = Fs[2];
            int duration = 20;
            segments.add(
                    new BasicPwleSegment(
                            last_intensity, p_intensity, last_sharpness, p_sharpness, duration));
        }

        return segments;
    }

    private void runGoldenDataTest(
            VibrationFallbackAdapterGoldenData.GoldenEntry[] entries, String groupName) {
        List<String> failures = new ArrayList<>();

        for (int i = 0; i < entries.length; i++) {
            VibrationFallbackAdapterGoldenData.GoldenEntry entry = entries[i];
            List<VibrationEffectSegment> segments =
                    createPwleSegments(entry.As, entry.Fs, entry.Ds);
            mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1, 0L);

            try {
                verifyStaircaseDurationsAndAmplitudes(
                        segments, entry.expectedAmps, entry.expectedDurations);
            } catch (AssertionError e) {
                StringBuilder sb = new StringBuilder();
                sb.append("Combination ").append(i).append(" failed!\n");
                sb.append("  Inputs: As=")
                        .append(Arrays.toString(entry.As))
                        .append(", Fs=")
                        .append(Arrays.toString(entry.Fs))
                        .append(", Ds=")
                        .append(Arrays.toString(entry.Ds))
                        .append("\n");
                sb.append("  Expected Amps: ")
                        .append(Arrays.toString(entry.expectedAmps))
                        .append("\n");

                int[] actualAmps = new int[segments.size()];
                int[] actualDurs = new int[segments.size()];
                for (int k = 0; k < segments.size(); k++) {
                    StepSegment step = (StepSegment) segments.get(k);
                    actualAmps[k] = Math.round(step.getAmplitude() * 255);
                    actualDurs[k] = (int) step.getDuration();
                }
                sb.append("  Actual Amps: ").append(Arrays.toString(actualAmps)).append("\n");
                sb.append("  Expected Durs: ")
                        .append(Arrays.toString(entry.expectedDurations))
                        .append("\n");
                sb.append("  Actual Durs: ").append(Arrays.toString(actualDurs)).append("\n");
                sb.append("  Error: ").append(e.getMessage()).append("\n");
                failures.add(sb.toString());
            }
        }

        if (!failures.isEmpty()) {
            StringBuilder sb =
                    new StringBuilder("Golden data ")
                            .append(groupName)
                            .append(" verification failed for some combinations:\n");
            for (String f : failures) {
                sb.append("  ").append(f).append("\n");
            }
            throw new AssertionError(sb.toString());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testLongBasicPwleEffectsFallbackToWaveform_goldenData() {
        runGoldenDataTest(VibrationFallbackAdapterGoldenData.ENTRIES, "group 1");
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testLongBasicPwleEffectsFallbackToWaveform_goldenData_group2() {
        runGoldenDataTest(VibrationFallbackAdapterGoldenData.ENTRIES_2, "group 2");
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withManySegmentsWithinDurationLimit_doesNotTruncate() {
        // Create a list of BasicPwleSegments that is larger than the default max
        // envelope size (128).
        // Since EMPTY_VIBRATOR_INFO does not configure the max envelope size, it defaults to 128.
        // Let's create a list of 150 segments.
        // Under the new logic, we don't truncate by size in fallback, only by overall duration.
        // 150 segments of 10ms = 1500ms, which is well within the default overall
        // duration limit (~35 minutes).
        List<VibrationEffectSegment> segments = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            segments.add(new BasicPwleSegment(0f, 1f, 0f, 1f, 10, i == 0 ? 0 : -1));
        }

        // Run the adapter
        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // The number of resulting segments should NOT be truncated.
        // All 150 segments should be preserved, resulting in a total duration of 150 * 10 = 1500ms.
        long totalDuration = 0;
        for (VibrationEffectSegment s : segments) {
            assertTrue(s instanceof StepSegment);
            totalDuration += ((StepSegment) s).getDuration();
        }
        assertEquals(1500, totalDuration);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withTooLongSegment_preservesDuration() {
        // Create a single BasicPwleSegment with a very long duration (20,000ms).
        // Since EMPTY_VIBRATOR_INFO does not configure the max control point duration,
        // it defaults to 16383ms.
        // Under the new overall limit (128 * 16383ms = ~35 minutes), 20,000ms is well
        // within the limit and should be preserved.
        List<VibrationEffectSegment> segments = new ArrayList<>(
                Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 20000, 0)));

        // Run the adapter
        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        // The resulting staircase should preserve the full duration (20000ms) since
        // it is within the overall fallback duration limit.
        long totalDuration = 0;
        for (VibrationEffectSegment s : segments) {
            assertTrue(s instanceof StepSegment);
            totalDuration += ((StepSegment) s).getDuration();
        }
        assertEquals(20000, totalDuration);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withDurationExceedingOverallLimit_truncates() {
        // Configure VibratorInfo with small limits: size 2, duration 1000ms.
        // Overall limit = 2 * 1000 = 2000ms.
        VibratorInfo info = new VibratorInfo.Builder(0)
                .setMaxEnvelopeEffectSize(2)
                .setMaxEnvelopeEffectControlPointDurationMillis(1000)
                .build();

        // Create a single segment of 3000ms (exceeds overall limit of 2000ms)
        List<VibrationEffectSegment> segments = new ArrayList<>(
                Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 3000, 0)));

        // Run the adapter
        assertEquals(-1, mAdapter.adaptToVibrator(info, segments, -1));

        // The total duration of the resulting staircase should be fully preserved (3000ms),
        // even though it was truncated by the limit.
        long totalDuration = 0;
        for (VibrationEffectSegment s : segments) {
            assertTrue(s instanceof StepSegment);
            totalDuration += ((StepSegment) s).getDuration();
        }
        assertEquals(3000, totalDuration);

        // The last segment should be a silent StepSegment representing the truncated part
        // (1000ms @ 0 amplitude) to preserve the original timeline.
        StepSegment lastSegment = (StepSegment) segments.get(segments.size() - 1);
        assertEquals(0f, lastSegment.getAmplitude(), 1e-5f);
        assertEquals(1000, lastSegment.getDuration());

        // The JND active part before the silent tail should have a duration of exactly 2000ms
        long jndDuration = 0;
        for (int i = 0; i < segments.size() - 1; i++) {
            jndDuration += ((StepSegment) segments.get(i)).getDuration();
        }
        assertEquals(2000, jndDuration);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_fallbackToOnOff_preservesRepeatIndexAfter() {
        when(mSettings.shouldFallbackToOnOffDirectly()).thenReturn(true);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(0.5f, 1f, 0f, 1f, 50, -1),
                                new StepSegment(0.5f, 100)));

        int newRepeatIndex = mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, 1);

        assertTrue(newRepeatIndex > 0);
        assertEquals(segments.size() - 1, newRepeatIndex);
        assertEquals(new StepSegment(0.5f, 100), segments.get(newRepeatIndex));
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_fallbackToOnOff_preservesRepeatIndexAtPwle() {
        when(mSettings.shouldFallbackToOnOffDirectly()).thenReturn(true);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(0.5f, 1f, 0f, 1f, 50, -1),
                                new StepSegment(0.5f, 100)));

        int newRepeatIndex = mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, 0);

        assertEquals(0, newRepeatIndex);
        assertTrue(segments.get(0) instanceof StepSegment);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_envelopeSupportedButEmptyFrequencyProfile_convertsToSteps() {
        VibratorInfo info =
                new VibratorInfo.Builder(0)
                        .setCapabilities(
                                IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_AMPLITUDE_CONTROL
                                        | IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setQFactor(TEST_Q_FACTOR)
                        .build();

        List<VibrationEffectSegment> segments =
                new ArrayList<>(Arrays.asList(new BasicPwleSegment(0.5f, 1f, 0f, 1f, 100, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(info, segments, -1));

        for (VibrationEffectSegment s : segments) {
            assertTrue(s instanceof StepSegment);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPrimitiveFallback_envelopeSupportedButEmptyFrequencyProfile_prefersWaveform() {
        VibratorInfo info =
                new VibratorInfo.Builder(0)
                        .setCapabilities(
                                IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_AMPLITUDE_CONTROL
                                        | IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setQFactor(TEST_Q_FACTOR)
                        .build();

        BasicPwleSegment pwleSegment = new BasicPwleSegment(0f, 1f, 0.5f, 1.0f, 50);
        VibrationEffect pwleFallback =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(pwleSegment)), -1);

        StepSegment stepSegment = new StepSegment(0.5f, 20, -1);
        VibrationEffect waveformFallback =
                new VibrationEffect.Composed(new ArrayList<>(Arrays.asList(stepSegment)), -1);

        mPrimitivePwleFallbackEffects.put(PRIMITIVE_CLICK, pwleFallback);
        mPrimitiveWaveformFallbackEffects.put(PRIMITIVE_CLICK, waveformFallback);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PrimitiveSegment(PRIMITIVE_CLICK, 1f, 0, DELAY_TYPE_PAUSE)));

        assertEquals(-1, mAdapter.adaptToVibrator(info, segments, -1));

        assertThat(segments).hasSize(1);
        assertThat(segments.get(0)).isEqualTo(stepSegment);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withAmpControl_fallbackToOnOffConfigTrue_sophisticated() {
        when(mSettings.shouldFallbackToOnOffDirectly()).thenReturn(true);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(0.5f, 0.8f, 0.7f, 0.7f, 100, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        // It should merge into a single StepSegment
        assertThat(segments).hasSize(1);
        assertTrue(segments.get(0) instanceof StepSegment);
        StepSegment step = (StepSegment) segments.get(0);
        // At resonant frequency (sharpness 0.7), intensity maps 1:1 to amplitude (max 0.8).
        assertThat(step.getAmplitude()).isWithin(0.01f).of(0.8f);
        assertThat(step.getDuration()).isEqualTo(100);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testPwleToWaveform_withAmpControl_fallbackToOnOffConfigFalse_usesAmpControl() {
        when(mSettings.shouldFallbackToOnOffDirectly()).thenReturn(false);

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new BasicPwleSegment(0.5f, 0.8f, 0.7f, 0.7f, 100, -1)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        // If config is false, it should NOT merge into a single On/Off segment.
        // It should keep the staircase with multiple segments of varying amplitudes.
        assertThat(segments.size()).isGreaterThan(1);
        boolean hasIntermediateAmplitude = false;
        for (VibrationEffectSegment s : segments) {
            assertTrue(s instanceof StepSegment);
            StepSegment step = (StepSegment) s;
            if (step.getAmplitude() > 0f
                    && step.getAmplitude() < 1f) {
                hasIntermediateAmplitude = true;
            }
        }
        assertTrue(hasIntermediateAmplitude);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testComposition_primitiveSupportFallback_preservesOffsets() {
        mPrimitiveWaveformFallbackEffects.put(
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.createWaveform(new long[] {20}, new int[] {255}, -1));
        VibratorInfo info = new VibratorInfo.Builder(0)
                .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                .setSupportedPrimitive(PRIMITIVE_CLICK, 10)
                .setQFactor(TEST_Q_FACTOR)
                .setFrequencyProfile(TEST_FREQUENCY_PROFILE)
                .build();

        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PresetSegment(
                                        VibrationEffect.Preset.PRESET_CLICK, 1f, 0),
                                new PresetSegment(
                                        VibrationEffect.Preset.PRESET_THUD, 1f, 200)));

        assertEquals(-1, mAdapter.adaptToVibrator(info, segments, -1));

        assertThat(segments).hasSize(2);
        // Supported preset/primitive remains native at 0ms
        assertThat(segments.get(0)).isEqualTo(
                new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, 1f, 0));
        // Unsupported preset/primitive falls back to waveform at 200ms
        assertThat(segments.get(1)).isEqualTo(new StepSegment(1f, 20, 200));
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testComposition_pwleSupportFallback_preservesOffsets() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new PresetSegment(
                                        VibrationEffect.Preset.PRESET_CLICK, 1f, 0),
                                new BasicPwleSegment(0.5f, 0.8f, 0.7f, 0.7f, 100, 200)));

        assertEquals(-1, mAdapter.adaptToVibrator(AMP_CTRL_VIBRATOR_INFO, segments, -1));

        assertThat(segments.size()).isGreaterThan(1);
        // Preset remains native at 0ms
        assertThat(segments.get(0)).isEqualTo(
                new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, 1f, 0));
        // Unsupported envelope falls back to StepSegment at 200ms
        assertThat(segments.get(1)).isInstanceOf(StepSegment.class);
        assertThat(segments.get(1).getStartTimeMillis()).isEqualTo(200);
    }

    @Test
    @EnableFlags(Flags.FLAG_HAPTICS_FALLBACK_SUPPORT)
    public void testComposition_amplitudeControlFallback_preservesOffsets() {
        List<VibrationEffectSegment> segments =
                new ArrayList<>(
                        Arrays.asList(
                                new StepSegment(0.5f, 100, 0),
                                new StepSegment(0.8f, 100, 200)));

        assertEquals(-1, mAdapter.adaptToVibrator(EMPTY_VIBRATOR_INFO, segments, -1));

        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100, 0));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100, 200));
    }
}
