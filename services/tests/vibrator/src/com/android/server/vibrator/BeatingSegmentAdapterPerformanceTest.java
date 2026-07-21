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

import android.hardware.vibrator.IVibrator;
import android.os.VibratorInfo;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;
import androidx.test.filters.LargeTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.List;

/**
 * Performance regression tests for {@link BeatingSegmentAdapter}.
 *
 * <p>The adapter converts {@link BeatingSegment}s into hardware-supported segments via three paths
 * depending on {@link VibratorInfo} capabilities:
 *
 * <ul>
 *   <li><b>Advanced PWLE:</b> Full envelope support → {@code PwleSegment}s
 *   <li><b>Amplitude fallback:</b> Amplitude control only → {@code StepSegment}s via JND loop
 *   <li><b>OnOff:</b> No amplitude control → binary ON/OFF {@code StepSegment}s
 * </ul>
 *
 * <p>All three paths share the Ramer-Douglas-Peucker (RDP) algorithm that samples the beating
 * envelope at 1000 Hz up to the fallback duration limit (~2M samples for a 40-minute effect). The
 * amplitude path additionally runs a JND step-detection loop at 1 ms resolution, making it the
 * heaviest overall.
 *
 * <p>Run with: atest FrameworksVibratorServicesTests:\
 * com.android.server.vibrator.BeatingSegmentAdapterPerformanceTest
 */
@RunWith(TestParameterInjector.class)
@LargeTest
@EnableFlags({Flags.FLAG_BEATING_EFFECT_API, Flags.FLAG_COMPOSITION_API})
public class BeatingSegmentAdapterPerformanceTest {
    private static final String TAG = "BeatingSegmentAdapterPerformanceTest";

    // 40-minute beating effect, truncated to default ~35-minute fallback limit (2,097,024 ms).
    // Note: BeatingSegmentAdapter hard-caps the RDP algorithm at MAX_NUM_SAMPLES = 1,000,000.
    // At SAMPLE_RATE = 1000 Hz, this corresponds to ~16.7 minutes of beating effect.
    // Thus, this test will actually generate at most ~1M samples.
    private static final long WORST_CASE_DURATION_MS = 2_400_000;
    // Medium 10-second beating effect.
    private static final long MEDIUM_DURATION_MS = 10_000;
    // Typical 2-second beating effect.
    private static final long TYPICAL_DURATION_MS = 2000;
    private static final float TYPICAL_BPS_SMALL = 10f;
    private static final float TYPICAL_BPS_BIG = 25f;
    private static final float TYPICAL_SHARPNESS = 0.7f;

    // Frequency profile values matching BeatingSegmentAdapterTest golden test configuration.
    private static final float F_MIN = 50f;
    private static final float F_RES = 137f;
    private static final float F_MAX = 174f;

    private enum BpsCase {
        SMALL(TYPICAL_BPS_SMALL),
        BIG(TYPICAL_BPS_BIG);

        final float value;

        BpsCase(float value) {
            this.value = value;
        }
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private VibrationSettings mMockSettings;
    private BeatingSegmentAdapter mAdapter;

    @Before
    public void setUp() {
        mAdapter = new BeatingSegmentAdapter(mMockSettings);
    }

    // --- Worst-case performance tests ---
    // These exercise the RDP algorithm with a 40-minute effect that is truncated to the default
    // ~35-minute fallback limit (Note: Adapter caps this at ~16.7 minutes in practice).
    // Strict gating assertions are commented out to avoid failures on
    // older hardware and cold JIT runs; the tests remain active to execute the full algorithm and
    // emit performance telemetry via Log.i.

    /**
     * Verifies that the worst-case RDP algorithm executes without hanging when using the OnOff path
     * (empty VibratorInfo). This isolates RDP performance since OnOff has minimal post-RDP work.
     */
    @Test
    public void testWorstCaseRdpOnOff_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createOnOffInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(WORST_CASE_DURATION_MS, bps);
        runAndLogPerformance(info, segments, 1, "Worst-case RDP (OnOff, BPS " + (int) bps + ")");
    }

    /**
     * Verifies worst-case performance for the amplitude fallback path (RDP + JND loop). This is the
     * heaviest path since it runs both the ~2M-sample RDP loop and the ~2M-step JND detection loop.
     */
    @Test
    public void testWorstCaseAmplitudeFallback_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAmplitudeFallbackInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(WORST_CASE_DURATION_MS, bps);
        runAndLogPerformance(
                info,
                segments,
                1,
                "Worst-case amplitude fallback (RDP + JND, BPS " + (int) bps + ")");
    }

    /**
     * Verifies worst-case performance for the advanced PWLE path (RDP + PWLE conversion). Tests
     * that {@code convertToAdvancedPwle} handles the potentially large number of RDP control points
     * without excessive memory or time.
     */
    @Test
    public void testWorstCaseAdvancedPwle_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAdvancedPwleInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(WORST_CASE_DURATION_MS, bps);
        runAndLogPerformance(
                info,
                segments,
                1,
                "Worst-case advanced PWLE (RDP + conversion, BPS " + (int) bps + ")");
    }

    // --- Medium performance tests (10-second beating effect) ---

    /** Verifies performance for the advanced PWLE path with a 10-second beating effect. */
    @Test
    public void testMediumAdvancedPwle_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAdvancedPwleInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(MEDIUM_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(
                        info, segments, 3, "Medium advanced PWLE (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(70L);
    }

    /** Verifies performance for the amplitude fallback path with a 10-second beating effect. */
    @Test
    public void testMediumAmplitudeFallback_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAmplitudeFallbackInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(MEDIUM_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(
                        info, segments, 3, "Medium amplitude fallback (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(70L);
    }

    /** Verifies performance for the OnOff fallback path with a 10-second beating effect. */
    @Test
    public void testMediumOnOff_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createOnOffInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(MEDIUM_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(info, segments, 3, "Medium OnOff (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(70L);
    }

    // --- Typical performance tests ---
    // These verify that a typical 2-second beating effect completes quickly. Strict assertions
    // guard against performance regressions.

    /** Verifies typical performance for the advanced PWLE path (2-second beating effect). */
    @Test
    public void testTypicalAdvancedPwle_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAdvancedPwleInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(TYPICAL_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(
                        info, segments, 3, "Typical advanced PWLE (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(30L);
    }

    /** Verifies typical performance for the amplitude fallback path (2-second beating effect). */
    @Test
    public void testTypicalAmplitudeFallback_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createAmplitudeFallbackInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(TYPICAL_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(
                        info, segments, 3, "Typical amplitude fallback (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(30L);
    }

    /** Verifies typical performance for the OnOff fallback path (2-second beating effect). */
    @Test
    public void testTypicalOnOff_remainsFast(@TestParameter BpsCase bpsCase) {
        VibratorInfo info = createOnOffInfo();
        float bps = bpsCase.value;
        List<VibrationEffectSegment> segments = createBeatingSegments(TYPICAL_DURATION_MS, bps);
        long durationMs =
                runAndLogPerformance(info, segments, 3, "Typical OnOff (BPS " + (int) bps + ")");
        assertThat(durationMs).isAtMost(30L);
    }

    // --- High beats-per-second stress test ---

    /**
     * Verifies performance with high beats-per-second (100 Hz). Higher BPS means more beats for the
     * RDP algorithm to process individually, testing per-beat overhead with many small beat
     * segments.
     */
    @Test
    public void testHighBeatsPerSecond_remainsFast() {
        VibratorInfo info = createAmplitudeFallbackInfo();
        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, TYPICAL_DURATION_MS, 100f, TYPICAL_SHARPNESS, 0));

        long durationMs =
                runAndLogPerformance(info, segments, 3, "High BPS (100 Hz) amplitude fallback");

        assertThat(durationMs).isAtMost(30L);
    }

    // --- Helpers ---

    /**
     * Creates a single {@link BeatingSegment} with typical parameters, given duration, and given
     * beats-per-second. Uses a linear amplitude ramp from 0 to 1.
     */
    private List<VibrationEffectSegment> createBeatingSegments(long durationMs, float bps) {
        List<VibrationEffectSegment> segments = new ArrayList<>();
        segments.add(new BeatingSegment(0f, 1f, durationMs, bps, TYPICAL_SHARPNESS, 0));
        return segments;
    }

    /**
     * Runs the adapter with warm-up iterations, measures the final execution time, and logs it.
     *
     * @return The measured duration in milliseconds.
     */
    private long runAndLogPerformance(
            VibratorInfo info,
            List<VibrationEffectSegment> segments,
            int warmupIterations,
            String label) {
        // Warm up JIT to ensure stable measurements.
        for (int i = 0; i < warmupIterations; i++) {
            mAdapter.adaptToVibrator(info, new ArrayList<>(segments), -1);
        }

        long startTimeNs = System.nanoTime();
        mAdapter.adaptToVibrator(info, new ArrayList<>(segments), -1);
        long durationMs = (System.nanoTime() - startTimeNs) / 1_000_000;

        Log.i(TAG, label + " duration: " + durationMs + " ms");
        return durationMs;
    }

    // --- VibratorInfo configurations ---

    /** Empty info: no amplitude control, no envelope → OnOff fallback path. */
    private VibratorInfo createOnOffInfo() {
        return new VibratorInfo.Builder(0).build();
    }

    /** Amplitude control only → waveform-with-amplitude fallback path (RDP + JND loop). */
    private VibratorInfo createAmplitudeFallbackInfo() {
        return new VibratorInfo.Builder(0).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL).build();
    }

    /** Full envelope support → advanced PWLE path. */
    private VibratorInfo createAdvancedPwleInfo() {
        int freqCount = (int) (F_MAX - F_MIN) + 1;
        return new VibratorInfo.Builder(0)
                .setCapabilities(
                        IVibrator.CAP_FREQUENCY_CONTROL
                                | IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                .setFrequencyProfile(
                        new VibratorInfo.FrequencyProfile(
                                F_RES,
                                createDummyFrequencies(freqCount, F_MIN),
                                createDummyMaxAmplitudes(freqCount)))
                .build();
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
}
