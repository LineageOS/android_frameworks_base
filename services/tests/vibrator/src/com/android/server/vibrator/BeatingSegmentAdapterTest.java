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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.hardware.vibrator.IVibrator;
import android.os.VibratorInfo;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.VibrationEffectSegment;

import android.os.vibrator.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Tests for {@link BeatingSegmentAdapter}.
 *
 * <p>This test suite validates the conversion of {@link BeatingSegment} instances into their
 * corresponding hardware-supported structures. It relies on "golden" JSON data files—previously
 * generated from Python algorithmic prototypes—to assure that Native hardware configurations (e.g.
 * sequences of PWLE segments or fallback Step segments) map directly to our predefined models.
 *
 * <p>The test datasets correspond to variables derived from specific vibrator effect
 * configurations:
 *
 * <ul>
 *   <li><b>Advanced PWLE:</b> Translates BeatingSegments to piecewise linear envelopes with
 *       matching frequency profiles.
 *   <li><b>Waveform with Amplitude:</b> Translates BeatingSegments to amplitude-scaled StepSegments
 *       for legacy components supporting amplitude control.
 *   <li><b>Waveform OnOff:</b> Translates BeatingSegments into rudimentary on/off StepSegments for
 *       primitive vibrators.
 * </ul>
 *
 * <p>The expected golden JSON files are automatically pulled via the test's asset manager from
 * {@code vibrator/goldens/beating/...}.
 */
@RunWith(AndroidJUnit4.class)
@EnableFlags({Flags.FLAG_BEATING_EFFECT_API, Flags.FLAG_COMPOSITION_API})
public class BeatingSegmentAdapterTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private VibrationSettings mSettings;

    private BeatingSegmentAdapter mAdapter;

    // Hardcoded frequency profile values based on the Python reference implementation
    private static final float F_MIN = 50f;
    private static final float F_RES = 137f;
    private static final float F_MAX = 174f;

    // The mPwleGoldens contains the golden datasets for advanced PWLE segments, for the cases that
    // the device supports advanced envelope effects.
    // The mFallbackGoldens contains the golden datasets for fallback amplitude waveform, and also
    // On/Off
    // segments. This is all for the cases that the device doesn't support advanced envelope
    // effects. If the device supports amplitude control, the output is amplitude waveform.
    // Otherwise, the output is On/Off segments.
    private JSONObject mPwleGoldens;
    private JSONObject mFallbackGoldens;

    public static class ControlPoint {
        public final float amplitude;
        public final int time;

        public ControlPoint(float amplitude, int time) {
            this.amplitude = amplitude;
            this.time = time;
        }
    }

    private static final ControlPoint[][] ENVELOPES =
            new ControlPoint[][] {
                new ControlPoint[] {
                    new ControlPoint(0f, 0),
                    new ControlPoint(1f, 20),
                    new ControlPoint(1f, 2000),
                    new ControlPoint(0f, 20)
                },
                new ControlPoint[] {
                    new ControlPoint(0f, 0), new ControlPoint(1f, 2000), new ControlPoint(0f, 20)
                },
                new ControlPoint[] {
                    new ControlPoint(0f, 0), new ControlPoint(1f, 50), new ControlPoint(0f, 20)
                },
                new ControlPoint[] {
                    new ControlPoint(0f, 0),
                    new ControlPoint(1f, 150),
                    new ControlPoint(0f, 150),
                    new ControlPoint(1f, 150),
                    new ControlPoint(0f, 150),
                    new ControlPoint(1f, 150),
                    new ControlPoint(0f, 150),
                    new ControlPoint(1f, 150),
                    new ControlPoint(0f, 150)
                },
                new ControlPoint[] {
                    new ControlPoint(0f, 0),
                    new ControlPoint(1f, 160),
                    new ControlPoint(0f, 20),
                    new ControlPoint(0f, 20),
                    new ControlPoint(0.6f, 20),
                    new ControlPoint(0f, 20),
                    new ControlPoint(0f, 160),
                    new ControlPoint(0.9f, 20),
                    new ControlPoint(0.5f, 9),
                    new ControlPoint(0.9f, 7),
                    new ControlPoint(0.5f, 5),
                    new ControlPoint(0.9f, 3),
                    new ControlPoint(0.5f, 16),
                    new ControlPoint(0.9f, 8),
                    new ControlPoint(0.2f, 25),
                    new ControlPoint(0.2f, 26),
                    new ControlPoint(0.7f, 6),
                    new ControlPoint(0f, 50),
                    new ControlPoint(1f, 80),
                    new ControlPoint(0f, 100)
                }
            };

    @Before
    public void setUp() throws Exception {
        mSettings = mock(VibrationSettings.class);
        mAdapter = new BeatingSegmentAdapter(mSettings);
        mPwleGoldens =
                new JSONObject(readAsset("vibrator/goldens/beating/beating_pwle_goldens.json"));
        mFallbackGoldens =
                new JSONObject(readAsset("vibrator/goldens/beating/beating_fallback_goldens.json"));
    }

    private String readAsset(String path) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (InputStream is = context.getAssets().open(path);
                BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            return reader.lines().collect(Collectors.joining("\n"));
        }
    }

    private List<VibrationEffectSegment> createBeatingSegments(
            int envIndex, float bps, float sharpness) {
        List<VibrationEffectSegment> segments = new ArrayList<>();
        float startAmp = 0f;
        ControlPoint[] envelope = ENVELOPES[envIndex];
        for (int i = 1; i < envelope.length; i++) {
            float endAmp = envelope[i].amplitude;
            int duration = envelope[i].time;
            if (duration > 0) {
                segments.add(
                        new BeatingSegment(
                                startAmp, endAmp, duration, bps, sharpness, i == 1 ? 0 : -1));
            }
            startAmp = endAmp;
        }
        return segments;
    }

    @Test
    public void testGoldenDatasets_AdvancedPwle() throws Exception {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setSupportedPrimitive(
                                android.os.VibrationEffect.Composition.PRIMITIVE_CLICK, 20)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        F_RES,
                                        createDummyFrequencies((int) (F_MAX - F_MIN) + 1, F_MIN),
                                        createDummyMaxAmplitudes((int) (F_MAX - F_MIN) + 1)))
                        .build();

        for (int envIndex = 0; envIndex < 5; envIndex++) {
            for (int bps = 1; bps <= 30; bps++) {
                String key =
                        String.format(
                                "pwle_advanced_envelope%d_sharpness0.7_bps%d", envIndex + 1, bps);
                JSONObject json = mPwleGoldens.getJSONObject(key);
                JSONArray elements =
                        json.getJSONObject("hapticObjectDTO").getJSONArray("elementArray");

                List<VibrationEffectSegment> segments = createBeatingSegments(envIndex, bps, 0.7f);
                mAdapter.adaptToVibrator(info, segments, -1, 0);

                assertEquals(
                        "Output size mismatch for env " + (envIndex + 1) + " bps " + bps,
                        elements.length(),
                        segments.size());

                for (int i = 0; i < segments.size(); i++) {
                    assertTrue(segments.get(i) instanceof PwleSegment);
                    PwleSegment seg = (PwleSegment) segments.get(i);
                    JSONObject obj = elements.getJSONObject(i);

                    float expAmp = (float) obj.getDouble("amplitudeFloat");
                    float expFreq = (float) obj.getDouble("frequencyHz");
                    int expDur = obj.getInt("durationMs");

                    assertEquals(expAmp, seg.getEndAmplitude(), 1e-3f);
                    assertEquals(expFreq, seg.getEndFrequencyHz(), 1e-3f);
                    assertEquals(expDur, seg.getDuration());
                }
            }
        }
    }

    @Test
    public void testGoldenDatasets_WaveformWithAmplitude() throws Exception {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        int[] envIndices = {0, 4}; // Only envelopes 1 and 5 were tested
        float[] sharpnesses = {0.3f, 0.7f, 0.9f};

        for (int envIndex : envIndices) {
            for (int bps = 1; bps <= 30; bps += 3) {
                for (float sharpness : sharpnesses) {
                    String key =
                            String.format(
                                    "waveform_with_amplitude_envelope%d_bps%d_sharpness%s",
                                    envIndex + 1, bps, String.valueOf(sharpness));
                    JSONArray elements = mFallbackGoldens.getJSONArray(key);

                    List<VibrationEffectSegment> segments =
                            createBeatingSegments(envIndex, bps, sharpness);
                    mAdapter.adaptToVibrator(info, segments, -1, 0);

                    assertWaveformsMatch(elements, segments);
                }
            }
        }
    }

    @Test
    public void testGoldenDatasets_WaveformOnOff() throws Exception {
        VibratorInfo info = new VibratorInfo.Builder(1).build();

        int[] envIndices = {0, 4}; // Only envelopes 1 and 5 were tested
        float[] sharpnesses = {0.3f, 0.7f, 0.9f};

        for (int envIndex : envIndices) {
            for (int bps = 1; bps <= 30; bps += 3) {
                for (float sharpness : sharpnesses) {
                    String key =
                            String.format(
                                    "waveform_without_amplitude_envelope%d_bps%d_sharpness%s",
                                    envIndex + 1, bps, String.valueOf(sharpness));
                    JSONArray elements = mFallbackGoldens.getJSONArray(key);

                    List<VibrationEffectSegment> segments =
                            createBeatingSegments(envIndex, bps, sharpness);
                    mAdapter.adaptToVibrator(info, segments, -1, 0);

                    assertWaveformsMatch(elements, segments);
                }
            }
        }
    }

    private void assertWaveformsMatch(JSONArray elements, List<VibrationEffectSegment> segments)
            throws Exception {
        assertEquals("Output size mismatch", elements.length(), segments.size());

        for (int i = 0; i < segments.size(); i++) {
            StepSegment seg = (StepSegment) segments.get(i);
            JSONObject obj = elements.getJSONObject(i);
            float expAmp = (float) obj.getDouble("amplitude");
            int expDur = obj.getInt("time");

            assertEquals(
                    "Amplitude mismatch at expected index " + i, expAmp, seg.getAmplitude(), 2e-3f);
            assertEquals("Duration mismatch.", expDur, seg.getDuration());
        }
    }

    private float[] createDummyMaxAmplitudes(int size) {
        float[] arr = new float[size];
        for (int i = 0; i < size; i++) arr[i] = 1f;
        return arr;
    }

    private float[] createDummyFrequencies(int size, float start) {
        float[] arr = new float[size];
        for (int i = 0; i < size; i++) arr[i] = start + i;
        return arr;
    }

    // --- Edge case tests for bug fixes ---

    /**
     * When beatsPerSec is zero, the adapter should return an empty list from adaptBeatingGroup, and
     * the segment should be removed.
     */
    @Test
    public void testZeroBeatsPerSec_removesSegment() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        // Create a beating segment with 0 beats/sec and non-zero duration.
        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 200, 0f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);

        // Should remove the segment.
        assertEquals(0, segments.size());
    }

    /**
     * When beatsPerSec is negative, the adapter should also return an empty list and the segment
     * should be removed.
     */
    @Test
    public void testNegativeBeatsPerSec_removesSegment() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 500, -10f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);

        // Should remove the segment.
        assertEquals(0, segments.size());
    }

    /**
     * Zero-duration beating segments should not cause division-by-zero or NaN propagation in
     * getTargetIntensity during RDP sampling.
     */
    @Test
    public void testZeroDurationSegment_doesNotCrash() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        F_RES,
                                        createDummyFrequencies((int) (F_MAX - F_MIN) + 1, F_MIN),
                                        createDummyMaxAmplitudes((int) (F_MAX - F_MIN) + 1)))
                        .build();

        // Include a zero-duration segment followed by a normal segment.
        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 0, 10f, 0.7f, 0));
        segments.add(new BeatingSegment(1f, 0f, 200, 10f, 0.7f, -1));

        // Should not throw or produce NaN values.
        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
    }

    /**
     * On/Off fallback path (device with no amplitude control) should work correctly and not invoke
     * RDP, even with edge-case parameters.
     */
    @Test
    public void testOnOffFallback_withLowBeatsPerSec() {
        // Device with no amplitude control - triggers On/Off fallback.
        VibratorInfo info = new VibratorInfo.Builder(1).build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 1000, 2f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);

        // On/Off fallback should produce some StepSegments.
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
            StepSegment step = (StepSegment) seg;
            // Amplitude should be either 0 or 1 (binary on/off).
            assertTrue(step.getAmplitude() == 0f || step.getAmplitude() == 1f);
        }
    }

    /**
     * Multiple beating groups with one invalid (zero bps) and one valid should process
     * independently: the invalid one falls back, the valid one adapts.
     */
    @Test
    public void testMixedValidAndInvalidBeatsPerSec() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        // First group: invalid (0 bps)
        segments.add(new BeatingSegment(0f, 1f, 300, 0f, 0.7f, 0));
        // Second group: valid (10 bps)
        segments.add(new BeatingSegment(0f, 1f, 200, 10f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);

        // The invalid group should have been removed,
        // and the valid group should have been adapted to StepSegments.
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
        }
    }

    /**
     * Extremely low beatsPerSec (0.00001) should not cause division-by-zero or infinite loops in
     * the RDP algorithm. The minPointDuration and safetyLimit should remain finite.
     */
    @Test
    public void testExtremelyLowBeatsPerSec_doesNotCrash() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        F_RES,
                                        createDummyFrequencies((int) (F_MAX - F_MIN) + 1, F_MIN),
                                        createDummyMaxAmplitudes((int) (F_MAX - F_MIN) + 1)))
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 1000, 0.00001f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
    }

    /**
     * BeatsPerSec at the MAX_BEATS_PER_SEC cap (500, equal to SAMPLE_RATE / 2) should work
     * correctly and produce valid output without aliasing artifacts.
     */
    @Test
    public void testMaxBeatsPerSec_producesValidOutput() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        F_RES,
                                        createDummyFrequencies((int) (F_MAX - F_MIN) + 1, F_MIN),
                                        createDummyMaxAmplitudes((int) (F_MAX - F_MIN) + 1)))
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 500, 500f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof PwleSegment);
        }
    }

    /**
     * BeatsPerSec above the MAX_BEATS_PER_SEC cap should be clamped to 500 and still produce valid
     * output without crashing.
     */
    @Test
    public void testBeatsPerSecAboveCap_isClamped() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        F_RES,
                                        createDummyFrequencies((int) (F_MAX - F_MIN) + 1, F_MIN),
                                        createDummyMaxAmplitudes((int) (F_MAX - F_MIN) + 1)))
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 500, 999f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
    }

    /**
     * Extremely low beatsPerSec with On/Off fallback should not cause division-by-zero in the phase
     * calculation.
     */
    @Test
    public void testExtremelyLowBeatsPerSec_onOffFallback() {
        VibratorInfo info = new VibratorInfo.Builder(1).build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 1000, 0.00001f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
        }
    }

    /**
     * Max beatsPerSec (500) with amplitude-controlled fallback should produce valid StepSegments
     * without crashing.
     */
    @Test
    public void testMaxBeatsPerSec_amplitudeFallback() {
        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 500, 500f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
        }
    }

    /**
     * Max beatsPerSec (500) with On/Off fallback should produce valid binary segments without
     * crashing.
     */
    @Test
    public void testMaxBeatsPerSec_onOffFallback() {
        VibratorInfo info = new VibratorInfo.Builder(1).build();

        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, 500, 500f, 0.7f, 0));

        mAdapter.adaptToVibrator(info, segments, -1, 0);
        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
            StepSegment step = (StepSegment) seg;
            assertTrue(step.getAmplitude() == 0f || step.getAmplitude() == 1f);
        }
    }

    @Test
    public void testResonantFrequencyEqualMinOrMax_usesDefaultSharpness() throws Exception {
        // Case 1: F_MIN == F_RES
        VibratorInfo info1 =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        150f, // F_RES
                                        createDummyFrequencies(
                                                51, 150f), // F_MIN = 150, F_MAX = 200
                                        createDummyMaxAmplitudes(51)))
                        .build();

        List<VibrationEffectSegment> segments1 = createBeatingSegments(0, 10, 0f);
        mAdapter.adaptToVibrator(info1, segments1, -1, 0);

        for (int i = 0; i < segments1.size(); i++) {
            assertTrue(segments1.get(i) instanceof PwleSegment);
            assertEquals(150f, ((PwleSegment) segments1.get(i)).getEndFrequencyHz(), 1e-3f);
        }

        // Case 2: F_MAX == F_RES
        VibratorInfo info2 =
                new VibratorInfo.Builder(2)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(
                                        150f, // F_RES
                                        createDummyFrequencies(
                                                51, 100f), // F_MIN = 100, F_MAX = 150
                                        createDummyMaxAmplitudes(51)))
                        .build();

        List<VibrationEffectSegment> segments2 = createBeatingSegments(0, 10, 1f);
        mAdapter.adaptToVibrator(info2, segments2, -1, 0);

        for (int i = 0; i < segments2.size(); i++) {
            assertTrue(segments2.get(i) instanceof PwleSegment);
            assertEquals(150f, ((PwleSegment) segments2.get(i)).getEndFrequencyHz(), 1e-3f);
        }
    }

    @Test
    public void testAmplitudeFallback_shouldFallbackToOnOffDirectlyTrue_returnsOnOffSegments()
            throws Exception {
        VibrationSettings mockSettings = mock(VibrationSettings.class);
        when(mockSettings.shouldFallbackToOnOffDirectly()).thenReturn(true);
        BeatingSegmentAdapter adapter = new BeatingSegmentAdapter(mockSettings);

        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        List<VibrationEffectSegment> segments = createBeatingSegments(0, 10, 0.7f);
        adapter.adaptToVibrator(info, segments, -1, 0);

        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof StepSegment);
            StepSegment step = (StepSegment) seg;
            assertTrue(step.getAmplitude() == 0f || step.getAmplitude() == 1f);
        }

        JSONArray elements =
                mFallbackGoldens.getJSONArray(
                        "waveform_without_amplitude_envelope1_bps10_sharpness0.7");
        assertWaveformsMatch(elements, segments);
    }

    @Test
    public void testAmplitudeFallback_shouldFallbackToOnOffDirectlyFalse_returnsAmplitudeWaveform()
            throws Exception {
        VibrationSettings mockSettings = mock(VibrationSettings.class);
        when(mockSettings.shouldFallbackToOnOffDirectly()).thenReturn(false);
        BeatingSegmentAdapter adapter = new BeatingSegmentAdapter(mockSettings);

        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        List<VibrationEffectSegment> segments = createBeatingSegments(0, 10, 0.7f);
        adapter.adaptToVibrator(info, segments, -1, 0);

        assertTrue(segments.size() > 0);
        JSONArray elements =
                mFallbackGoldens.getJSONArray(
                        "waveform_with_amplitude_envelope1_bps10_sharpness0.7");
        assertWaveformsMatch(elements, segments);
    }

    @Test
    public void testCalculatedFrequencyRange_usedByBeatingAdapter() throws Exception {
        // Frequencies from 30 to 300
        float[] frequencies = new float[] {30f, 60f, 90f, 120f, 150f, 180f, 210f, 240f, 270f, 300f};
        // Accelerations: 30Hz and 300Hz are below perception threshold (0.0001g), others are 1.0g
        float[] accelerations =
                new float[] {0.0001f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 0.0001f};

        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(
                                IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(
                                new VibratorInfo.FrequencyProfile(150f, frequencies, accelerations))
                        .build();

        // Sharpness 0.0 should map to calculated fMin (32.444Hz), not info.getMinFrequencyHz()
        // (30Hz)
        List<VibrationEffectSegment> segments = createBeatingSegments(0, 10, 0f);
        mAdapter.adaptToVibrator(info, segments, -1, 0);

        assertTrue(segments.size() > 0);
        for (VibrationEffectSegment seg : segments) {
            assertTrue(seg instanceof PwleSegment);
            PwleSegment pwle = (PwleSegment) seg;
            assertEquals(32.444f, pwle.getStartFrequencyHz(), 1e-3f);
            assertEquals(32.444f, pwle.getEndFrequencyHz(), 1e-3f);
        }
    }

    @Test
    public void testAmplitudeFallback_shouldFallbackToOnOffDirectlyTrue_usesMaxAmplitude()
            throws Exception {
        VibrationSettings mockSettingsFalse = mock(VibrationSettings.class);
        when(mockSettingsFalse.shouldFallbackToOnOffDirectly()).thenReturn(false);
        BeatingSegmentAdapter adapterFalse = new BeatingSegmentAdapter(mockSettingsFalse);

        VibratorInfo info =
                new VibratorInfo.Builder(1)
                        .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                        .build();

        // First obtain the amplitude waveform to find its maximum amplitude
        List<VibrationEffectSegment> ampSegments = createBeatingSegments(4, 10, 0.3f);
        adapterFalse.adaptToVibrator(info, ampSegments, -1, 0);
        float expectedMaxAmplitude = 0f;
        for (VibrationEffectSegment seg : ampSegments) {
            if (seg instanceof StepSegment step) {
                expectedMaxAmplitude = Math.max(expectedMaxAmplitude, step.getAmplitude());
            }
        }
        assertTrue(expectedMaxAmplitude > 0f && expectedMaxAmplitude <= 1f);

        // Now test with shouldFallbackToOnOffDirectly = true
        VibrationSettings mockSettingsTrue = mock(VibrationSettings.class);
        when(mockSettingsTrue.shouldFallbackToOnOffDirectly()).thenReturn(true);
        BeatingSegmentAdapter adapterTrue = new BeatingSegmentAdapter(mockSettingsTrue);

        List<VibrationEffectSegment> onOffSegments = createBeatingSegments(4, 10, 0.3f);
        adapterTrue.adaptToVibrator(info, onOffSegments, -1, 0);

        assertTrue(onOffSegments.size() > 0);
        for (VibrationEffectSegment seg : onOffSegments) {
            assertTrue(seg instanceof StepSegment);
            StepSegment step = (StepSegment) seg;
            assertTrue(step.getAmplitude() == 0f || step.getAmplitude() == expectedMaxAmplitude);
        }
    }
}
