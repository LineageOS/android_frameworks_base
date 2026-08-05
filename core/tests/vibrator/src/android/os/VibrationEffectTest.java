/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.os;

import static android.os.VibrationEffect.DEFAULT_AMPLITUDE;

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertThrows;

import android.content.ContentInterface;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.hardware.vibrator.IVibrator;
import android.net.Uri;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.internal.R;

import org.jetbrains.annotations.NotNull;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnitRunner;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(MockitoJUnitRunner.class)
public class VibrationEffectTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final float TOLERANCE = 1e-2f;
    private static final String RINGTONE_URI_1 = "content://test/system/ringtone_1";
    private static final String RINGTONE_URI_2 = "content://test/system/ringtone_2";
    private static final String RINGTONE_URI_3 = "content://test/system/ringtone_3";
    private static final String UNKNOWN_URI = "content://test/system/other_audio";

    private static final long TEST_TIMING = 100;
    private static final int TEST_AMPLITUDE = 100;
    private static final long[] TEST_TIMINGS = new long[] { 100, 100, 200 };
    private static final int[] TEST_AMPLITUDES =
            new int[] { 255, 0, DEFAULT_AMPLITUDE };

    private static final VibrationEffect TEST_ONE_SHOT =
            VibrationEffect.createOneShot(TEST_TIMING, TEST_AMPLITUDE);
    private static final VibrationEffect DEFAULT_ONE_SHOT =
            VibrationEffect.createOneShot(TEST_TIMING, DEFAULT_AMPLITUDE);
    private static final VibrationEffect TEST_WAVEFORM =
            VibrationEffect.createWaveform(TEST_TIMINGS, TEST_AMPLITUDES, -1);

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testCreateWaveform_SegmentStartTimes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[] {10, 20, 30}, new int[] {100, 0, 200}, -1);
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(-1);

        composed = (VibrationEffect.Composed) new VibrationEffect.Builder(effect).build();
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testCreatePredefined_SegmentStartTime() {
        VibrationEffect effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(1);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(-1);

        composed = (VibrationEffect.Composed) new VibrationEffect.Builder(effect).build();
        assertThat(composed.getSegments()).hasSize(1);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(0);
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testWaveformEnvelopeBuilder_SegmentStartTimes() {
        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(1.0f, 150f, 100)
                .addControlPoint(0.5f, 120f, 50)
                .build();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(2);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);

        composed = (VibrationEffect.Composed) new VibrationEffect.Builder(effect).build();
        assertThat(composed.getSegments()).hasSize(2);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testBasicEnvelopeBuilder_SegmentStartTimes() {
        VibrationEffect effect = new VibrationEffect.BasicEnvelopeBuilder()
                .addControlPoint(1.0f, 1.0f, 100)
                .addControlPoint(0.5f, 0.8f, 50)
                .addControlPoint(0.0f, 0.5f, 100)
                .build();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(-1);
        composed = (VibrationEffect.Composed) new VibrationEffect.Builder(effect).build();
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(-1);

    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_SegmentStartTimes() {
        VibrationEffect effect1 = VibrationEffect.createWaveform(
                new long[] {10, 20}, new int[] {100, 0}, -1);
        VibrationEffect effect2 = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);

        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addEvents(100, effect1.getEvents())
                .addEvents(200, effect2.getEvents())
                .build();
        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(3);
        // First seg of first event
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100);
        // Second seg of first event
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
        // First seg of second event
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(200);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_withPause() {
        VibrationEffect effectWithPause = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f, 50)
                .compose();

        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addEvents(100, effectWithPause.getEvents())
                .build();
        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(2);
        // First primitive starts at 100ms
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100);
        // Second primitive starts at 162ms = 100ms (initial offset) + 12ms + 50ms (pause delay).
        // The 12ms is the estimated duration of PRIMITIVE_CLICK defined in
        // VibrationEffect.getEstimatedPrimitiveDuration(PRIMITIVE_CLICK).
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(162);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_withRelativeDelay() {
        VibrationEffect effectWithRelativeDelay = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f, 150,
                        VibrationEffect.Composition.DELAY_TYPE_RELATIVE_START_OFFSET)
                .compose();

        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addEvents(100, effectWithRelativeDelay.getEvents())
                .build();
        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(2);
        // First primitive starts at 100ms
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100);
        // Second primitive starts at 100ms + 150ms relative offset = 250ms
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(250);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_getEvents_isImmutable() {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .build();
        List<VibrationEffect.Event> events = effect.getEvents();

        assertThrows(UnsupportedOperationException.class,
                () -> events.add(events.get(0)));
        assertThrows(UnsupportedOperationException.class, events::clear);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addPreset_SegmentStartTime() {
        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .addPreset(200, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_TICK))
                .build();
        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(2);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(200);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEnvelope_SegmentStartTimes() {
        VibrationEffect.Envelope envelope = VibrationEffect.Envelope.create(
                new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(1.0f, 150f, 100)
                        .addControlPoint(0.5f, 120f, 50));

        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addEnvelope(100, envelope).build();
        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(2);
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addPreset_Overlap_ThrowsException() {
        VibrationEffect.Builder builder = new VibrationEffect.Builder()
                .addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK));

        // Preset has effective duration of 1ms. So adding at 100 should fail, but 101 should pass.
        assertThrows(IllegalArgumentException.class,
                () -> builder.addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_TICK)));
        builder.addPreset(101, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_TICK));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEnvelope_Overlap_ThrowsException() {
        VibrationEffect.Envelope envelope = VibrationEffect.Envelope.create(
                new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(1.0f, 150f, 100)  // duration 100
                        .addControlPoint(0.5f, 120f, 50)); // duration 50, total 150

        VibrationEffect.Builder builder = new VibrationEffect.Builder()
                .addEnvelope(100, envelope); // ends at 250

        assertThrows(IllegalArgumentException.class,
                () -> builder.addEnvelope(249, envelope));
        builder.addEnvelope(250, envelope);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_Overlap_ThrowsException() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[] { 100 }, new int[] { 100 }, -1); // duration 100

        VibrationEffect.Builder builder = new VibrationEffect.Builder()
                .addEvents(100, effect.getEvents()); // starts at 100, ends at 200

        assertThrows(IllegalArgumentException.class,
                () -> builder.addEvents(199, effect.getEvents()));
        builder.addEvents(200, effect.getEvents());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addMultiSegmentEvents_Overlap_ThrowsException() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[] { 100, 50 }, new int[] { 100, 0 }, -1); // duration 150

        VibrationEffect.Builder builder = new VibrationEffect.Builder()
                .addEvents(100, effect.getEvents()); // starts at 100, ends at 250

        assertThrows(IllegalArgumentException.class,
                () -> builder.addEvents(249, effect.getEvents()));
        builder.addEvents(250, effect.getEvents());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_setRepeatingEffect() {
        VibrationEffect repeatingEffect = VibrationEffect.createWaveform(
                new long[]{10, 20}, new int[]{100, 200}, -1);
        VibrationEffect builtEffect = new VibrationEffect.Builder()
                .addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .setRepeatingEffect(200, repeatingEffect, 1000)
                .build();

        assertThat(builtEffect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) builtEffect;
        assertThat(composed.getSegments()).hasSize(3); // 1 preset + 2 from repeatingEffect
        assertThat(composed.getRepeatIndex()).isEqualTo(1);
        assertThat(composed.getRepeatingDurationMillis()).isEqualTo(1000);
        assertThat(composed.getDuration()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_setRepeatingEffect_Validation_ThrowsException() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{10}, new int[]{100}, -1);
        VibrationEffect.Builder builder = new VibrationEffect.Builder()
                .setRepeatingEffect(100, effect, 1000);

        // Cannot add more elements after setRepeatingEffect
        assertThrows(IllegalStateException.class,
                () -> builder.addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK)));
        assertThrows(IllegalStateException.class,
                () -> builder.addEnvelope(200, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .addControlPoint(1f, 100f, 100))));
        assertThrows(IllegalStateException.class,
                () -> builder.addEvents(200, effect.getEvents()));
        assertThrows(IllegalStateException.class,
                () -> builder.setRepeatingEffect(200, effect, 1000));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testIsTimelineAnchored() {
        VibrationEffect timelineAnchored = new VibrationEffect.Builder(
                VibrationEffect.createWaveform(
                        new long[]{0, 100}, new int[]{100, 0}, -1)).build();
        VibrationEffect notTimelineAnchored = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();

        assertTrue(timelineAnchored.isTimelineAnchored());
        assertFalse(notTimelineAnchored.isTimelineAnchored());

        VibrationEffect vendorEffect = VibrationEffect.createVendorEffect(createNonEmptyBundle());
        assertFalse(vendorEffect.isTimelineAnchored());
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testCreateRepeatingEffect_withMixedTimelineAnchoredEffects_enabled() {
        // Timeline-anchored effect (non-legacy)
        VibrationEffect anchored = new VibrationEffect.Builder(
                VibrationEffect.createWaveform(
                        new long[]{100}, new int[]{100}, -1))
                .build();
        // Not timeline-anchored effect (legacy)
        VibrationEffect legacy = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();

        assertTrue(anchored.isTimelineAnchored());
        assertFalse(legacy.isTimelineAnchored());

        // Preamble non-legacy, repeating legacy
        VibrationEffect mixed1 = VibrationEffect.createRepeatingEffect(anchored, legacy);
        // Preamble legacy, repeating non-legacy
        VibrationEffect mixed2 = VibrationEffect.createRepeatingEffect(legacy, anchored);

        assertTrue(mixed1.isTimelineAnchored());
        assertTrue(mixed2.isTimelineAnchored());

        // Check that the legacy segments are now anchored (startTime >= 0)
        // mixed1: [anchored(0), legacy(converted)]
        assertThat(((VibrationEffect.Composed) mixed1).getSegments().get(1).getStartTimeMillis())
                .isEqualTo(100L);
        assertThat(((VibrationEffect.Composed) mixed1).getRepeatingDurationMillis())
                .isEqualTo(12L); // estimated duration of CLICK primitive
        // mixed2: [legacy(converted), anchored(100)]
        assertThat(((VibrationEffect.Composed) mixed2).getSegments().get(1).getStartTimeMillis())
                .isEqualTo(12L);
        assertThat(((VibrationEffect.Composed) mixed2).getRepeatingDurationMillis())
                .isEqualTo(100L); // duration of waveform
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testCreateRepeatingEffect_withMixedTimelineAnchoredEffects_disabled() {
        mSetFlagsRule.disableFlags(Flags.FLAG_COMPOSITION_API);

        // Manually create a timeline-anchored effect since createWaveform won't do it with flag off
        VibrationEffect anchored = new VibrationEffect.Composed(
                Arrays.asList(new StepSegment(0.5f, 0, 10).applyStartTime(0)), -1);
        VibrationEffect legacy = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();

        assertTrue(anchored.isTimelineAnchored());
        assertFalse(legacy.isTimelineAnchored());

        VibrationEffect mixed = VibrationEffect.createRepeatingEffect(anchored, legacy);

        // Resulting effect should have the anchored preamble's segment first
        assertTrue(mixed.isTimelineAnchored());

        // But the legacy part should NOT have been converted (startTime should remain -1)
        assertThat(((VibrationEffect.Composed) mixed).getSegments().get(1).getStartTimeMillis())
                .isEqualTo(-1L);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_setRepeatingEffect_withStartDelayAndPreamble_noOverlap() {
        VibrationEffect preamble = VibrationEffect.createOneShot(100, 100);
        VibrationEffect repeating = new VibrationEffect.Builder()
                .addPreset(50, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .build();

        // Should not throw IllegalArgumentException
        VibrationEffect effect = new VibrationEffect.Builder(preamble)
                .setRepeatingEffect(100, repeating, 1000)
                .build();

        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        // Preamble (100ms) + Padding (50ms) + Click (12ms)
        // Note: segments are [OneShot, Padding, Click]
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getDuration()).isEqualTo(100L);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(100L);
        assertThat(composed.getSegments().get(1).getDuration()).isEqualTo(50L);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(150L);
        assertThat(composed.getRepeatIndex()).isEqualTo(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_setRepeatingEffect_durationTooShort_throwsException() {
        VibrationEffect repeating = VibrationEffect.createOneShot(100, 100);
        VibrationEffect.Builder builder = new VibrationEffect.Builder();
        // durationMillis (50) < estimatedDuration (100)
        assertThrows(IllegalArgumentException.class,
                () -> builder.setRepeatingEffect(0, repeating, 50));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_overlapWithPreamble_throwsException() {
        VibrationEffect preamble = VibrationEffect.createOneShot(100, 100);
        VibrationEffect next = VibrationEffect.createOneShot(100, 100);
        VibrationEffect.Builder builder = new VibrationEffect.Builder(preamble);
        // Preamble ends at 100ms. Shifting next by 50ms makes it start at 50ms -> overlap.
        assertThrows(IllegalArgumentException.class,
                () -> builder.addEvents(50, next.getEvents()));
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void testCreateRepeatingEffect_withAnchoredRepeatingEffectAndPadding() {
        VibrationEffect preamble = VibrationEffect.createOneShot(100, 100);
        // Create an anchored effect with 50ms delay
        VibrationEffect repeating = new VibrationEffect.Builder()
                .addPreset(50, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .build();

        // createRepeatingEffect(preamble, repeating)
        // Preamble ends at 100ms.
        // Repeating part should start at 100ms.
        // It should have padding from 100ms to 150ms.
        VibrationEffect mixed = VibrationEffect.createRepeatingEffect(preamble, repeating);

        assertThat(mixed).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) mixed;
        // Preamble(0-100), Padding(100-150), Click(150-...)
        assertThat(composed.getSegments()).hasSize(3);
        assertThat(composed.getSegments().get(0).getDuration()).isEqualTo(100L);
        assertThat(composed.getSegments().get(1).getStartTimeMillis()).isEqualTo(100L);
        assertThat(composed.getSegments().get(1).getDuration()).isEqualTo(50L);
        assertThat(composed.getSegments().get(2).getStartTimeMillis()).isEqualTo(150L);
        assertThat(composed.getRepeatIndex()).isEqualTo(1);
        assertThat(composed.getRepeatingDurationMillis())
                .isEqualTo(62L); // 50ms padding + 12ms click
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_addEvents_withLegacyEffect_convertsToAnchored() {
        VibrationEffect legacy = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();
        VibrationEffect built = new VibrationEffect.Builder()
                .addEvents(100, legacy.getEvents())
                .build();

        assertThat(built.isTimelineAnchored()).isTrue();
        VibrationEffect.Composed composed = (VibrationEffect.Composed) built;
        assertThat(composed.getSegments().get(0).getStartTimeMillis()).isEqualTo(100L);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testComposed_getEvents_withPresetSegment() {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK))
                .build();
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(100L);
        assertThat(events.get(0).getEffect()).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed eventEffect = (VibrationEffect.Composed) events.get(0).getEffect();
        assertThat(eventEffect.getSegments().get(0)).isInstanceOf(PresetSegment.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testBuilder_validationFails() {
        VibrationEffect.Builder builder = new VibrationEffect.Builder();
        VibrationEffect effect = VibrationEffect.createOneShot(100, 100);

        // Builder(effect) null check
        assertThrows(NullPointerException.class, () -> new VibrationEffect.Builder(null));

        // addEvents validation
        assertThrows(NullPointerException.class, () -> builder.addEvents(0, null));
        assertThrows(
                IllegalArgumentException.class, () -> builder.addEvents(-1, effect.getEvents()));

        // addPreset validation
        assertThrows(NullPointerException.class, () -> builder.addPreset(0, null));

        // addEnvelope validation
        assertThrows(NullPointerException.class, () -> builder.addEnvelope(0, null));

        // setRepeatingEffect validation
        assertThrows(NullPointerException.class,
                () -> builder.setRepeatingEffect(0, null, 1000));
        assertThrows(IllegalArgumentException.class,
                () -> builder.setRepeatingEffect(-1, effect, 1000));
        assertThrows(IllegalArgumentException.class,
                () -> builder.setRepeatingEffect(0, effect, 0));
        assertThrows(IllegalArgumentException.class,
                () -> builder.setRepeatingEffect(0, effect, -1));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testPreset_create_validationFails() {
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, -0.1f));
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1.1f));
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_zeroAmplitudesOnEvenIndices() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4, 5},
                /* amplitudes= */ new int[] {0, DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {1, 2, 3, 4, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_zeroAmplitudesOnOddIndices() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4, 5},
                /* amplitudes= */ new int[] {
                        DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 1, 2, 3, 4, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_zeroAmplitudesAtTheStart() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3},
                /* amplitudes= */ new int[] {0, 0, DEFAULT_AMPLITUDE},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {3, 3};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_zeroAmplitudesAtTheEnd() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3},
                /* amplitudes= */ new int[] {DEFAULT_AMPLITUDE, 0, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 1, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_allDefaultAmplitudes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3},
                /* amplitudes= */ new int[] {
                        DEFAULT_AMPLITUDE, DEFAULT_AMPLITUDE, DEFAULT_AMPLITUDE},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 6};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_allZeroAmplitudes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3},
                /* amplitudes= */ new int[] {0, 0, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {6};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_sparsedZeroAmplitudes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4, 5, 6, 7},
                /* amplitudes= */ new int[] {
                        0, 0, DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE, DEFAULT_AMPLITUDE, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {3, 3, 4, 11, 7};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_oneTimingWithDefaultAmplitude() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1},
                /* amplitudes= */ new int[] {DEFAULT_AMPLITUDE},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 1};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_oneTimingWithZeroAmplitude() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1},
                /* amplitudes= */ new int[] {0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {1};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_repeating() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4, 5},
                /* amplitudes= */ new int[] {0, DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE, 0},
                /* repeatIndex= */ 0);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());

        effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4, 5},
                /* amplitudes= */ new int[] {0, DEFAULT_AMPLITUDE, 0, DEFAULT_AMPLITUDE, 0},
                /* repeatIndex= */ 3);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());

        effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2},
                /* amplitudes= */ new int[] {DEFAULT_AMPLITUDE, DEFAULT_AMPLITUDE},
                /* repeatIndex= */ 1);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsAndAmplitudes_badAmplitude() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1},
                /* amplitudes= */ new int[] {200},
                /* repeatIndex= */ -1);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_nonZeroTimings() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {1, 2, 3};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_oneValue() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {5},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_zeroesAtTheEnd() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 0, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {1, 2, 3, 0, 0};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_zeroesAtTheStart() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {0, 0, 1, 2, 3},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 0, 1, 2, 3};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_zeroesAtTheMiddle() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 0, 0, 3, 4, 5},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {1, 2, 0, 0, 3, 4, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_sparsedZeroes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {0, 1, 2, 0, 0, 3, 4, 5, 0},
                /* repeatIndex= */ -1);
        long[] expectedPattern = new long[] {0, 1, 2, 0, 0, 3, 4, 5, 0};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_timingsOnly_repeating() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {0, 1, 2, 0, 0, 3, 4, 5, 0},
                /* repeatIndex= */ 0);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());

        effect = VibrationEffect.createWaveform(
                /* timings= */ new long[] {1, 2, 3, 4},
                /* repeatIndex= */ 2);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_notPatternBased() {
        assertNull(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                .computeCreateWaveformOffOnTimingsOrNull());
        assertNull(VibrationEffect.createVendorEffect(createNonEmptyBundle())
                .computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_oneShot_defaultAmplitude() {
        VibrationEffect effect = VibrationEffect.createOneShot(
                /* milliseconds= */ 5, /* ampliutde= */ DEFAULT_AMPLITUDE);
        long[] expectedPattern = new long[] {0, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_oneShot_badAmplitude() {
        VibrationEffect effect = VibrationEffect.createOneShot(
                /* milliseconds= */ 5, /* ampliutde= */ 50);

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_composition_withWaveforms() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addEffect(
                        VibrationEffect.createWaveform(
                                /* timings= */ new long[] {5},
                                /* repeatIndex= */ -1))
                .addEffect(
                        VibrationEffect.createWaveform(
                                /* timings= */ new long[] {2, 3},
                                /* repeatIndex= */ -1))
                .addEffect(
                        VibrationEffect.createWaveform(
                                /* timings= */ new long[] {10, 20},
                                /* amplitudes= */ new int[] {DEFAULT_AMPLITUDE, DEFAULT_AMPLITUDE},
                                /* repeatIndex= */ -1))
                .addEffect(
                        VibrationEffect.createWaveform(
                                /* timings= */ new long[] {4, 5},
                                /* amplitudes= */ new int[] {0, DEFAULT_AMPLITUDE},
                                /* repeatIndex= */ -1))
                .compose();
        long[] expectedPattern = new long[] {7, 33, 4, 5};

        assertArrayEq(expectedPattern, effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_composition_withPrimitives() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .addEffect(
                        VibrationEffect.createWaveform(
                                /* timings= */ new long[] {5},
                                /* repeatIndex= */ -1))
                .compose();

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void computeLegacyPattern_composition_repeating() {
        VibrationEffect effect = VibrationEffect.createRepeatingEffect(
                VibrationEffect.createWaveform(new long[] {5}, /* repeatIndex= */ -1),
                VibrationEffect.createWaveform(new long[] {2, 3}, /* repeatIndex= */ -1));

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void computeLegacyPattern_repeatingEffect() {
        VibrationEffect repeatingEffect = VibrationEffect.createRepeatingEffect(TEST_ONE_SHOT,
                TEST_WAVEFORM);
        assertNull(repeatingEffect.computeCreateWaveformOffOnTimingsOrNull());

        repeatingEffect = VibrationEffect.createRepeatingEffect(TEST_WAVEFORM);
        assertNull(repeatingEffect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void computeLegacyPattern_effectsViaWaveformEnvelopeBuilder() {
        // Effects created via waveformEnvelopeBuilder are not expected to be converted to long[]
        // patterns, as they are not configured to always play with the default amplitude.
        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 50)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 80)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 40)
                .build();

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());

        effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .setInitialFrequencyHz(/*initialFrequencyHz=*/ 60)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 50)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 80)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 40)
                .build();

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testBeatingEnvelopeBuilder() {
        VibrationEffect.Envelope envelope =
                new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.5f, 200)
                        .addControlPoint(0.0f, 50)
                        .build();

        VibrationEffect effect = new VibrationEffect.Builder().addEnvelope(0, envelope).build();

        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(3);

        // Assert some basic properties of the created BeatingSegment
        assertThat(composed.getSegments().get(0))
                .isInstanceOf(BeatingSegment.class);
        BeatingSegment segment1 = (BeatingSegment) composed.getSegments().get(0);
        assertThat(segment1.getStartAmplitudeScale()).isEqualTo(0.0f);
        assertThat(segment1.getEndAmplitudeScale()).isEqualTo(1.0f);
        assertThat(segment1.getSharpness()).isEqualTo(0.5f);
        assertThat(segment1.getBeatsPerSecond()).isEqualTo(5.0f);
        assertThat(segment1.getDuration()).isEqualTo(100);

        BeatingSegment segment2 = (BeatingSegment) composed.getSegments().get(1);
        assertThat(segment2.getStartAmplitudeScale()).isEqualTo(1.0f);
        assertThat(segment2.getEndAmplitudeScale()).isEqualTo(0.5f);
        assertThat(segment2.getDuration()).isEqualTo(200);

        BeatingSegment segment3 = (BeatingSegment) composed.getSegments().get(2);
        assertThat(segment3.getStartAmplitudeScale()).isEqualTo(0.5f);
        assertThat(segment3.getEndAmplitudeScale()).isEqualTo(0.0f);
        assertThat(segment3.getDuration()).isEqualTo(50);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testBeatingEnvelopeBuilder_missingParamsThrows() {
        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .build());
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testValidateBeatingEnvelopeBuilder() {
        new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                .addControlPoint(1.0f, 100)
                .addControlPoint(0.0f, 50)
                .build();

        // test invalid scale
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(-0.1f, 100));
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(1.1f, 100));

        // test invalid duration
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(1.0f, -100));

        // test invalid sharpness
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(-0.1f, 5.0f));
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(1.1f, 5.0f));

        // test invalid beatsPerSecond
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 0.0f));
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, -5.0f));

        // test empty builder
        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .build());

        // test non-zero end amplitude scale
        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(1.0f, 100)
                        .build());

        // test valid values with build
        assertNotNull(new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                .addControlPoint(0.5f, 100)
                .addControlPoint(0.0f, 50)
                .build());
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void computeLegacyPattern_effectsViaBeatingEnvelopeBuilder() {
        VibrationEffect.Envelope envelope =
                new VibrationEffect.Envelope.BeatingEnvelopeBuilder(0.5f, 5.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.0f, 50)
                        .build();
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(0, envelope)
                .build();
        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void computeLegacyPattern_effectsViaBasicEnvelopeBuilder() {
        // Effects created via BasicEnvelopeBuilder are not expected to be converted to long[]
        // patterns, as they are not configured to always play with the default amplitude.
        VibrationEffect effect = new VibrationEffect.BasicEnvelopeBuilder()
                .addControlPoint(/*intensity=*/ 0.1f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 20)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 50)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 80)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 40)
                .build();

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());

        effect = new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.1f)
                .addControlPoint(/*intensity=*/ 0.2f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 20)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 50)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 80)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 40)
                .build();

        assertNull(effect.computeCreateWaveformOffOnTimingsOrNull());
    }

    @Test
    public void cropToLength_waveform_underLength() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 1, 2},
                /* repeatIndex= */ -1);
        VibrationEffect result = effect.cropToLengthOrNull(5);

        assertThat(result).isEqualTo(effect); // unchanged
    }

    @Test
    public void cropToLength_waveform_overLength() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 1, 2, 3, 4, 5, 6},
                /* repeatIndex= */ -1);
        VibrationEffect result = effect.cropToLengthOrNull(4);

        assertThat(result).isEqualTo(VibrationEffect.createWaveform(
                new long[]{0, 1, 2, 3},
                -1));
    }

    @Test
    public void cropToLength_waveform_repeating() {
        // repeating waveforms cannot be truncated
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 1, 2, 3, 4, 5, 6},
                /* repeatIndex= */ 2);
        VibrationEffect result = effect.cropToLengthOrNull(3);

        assertThat(result).isNull();
    }

    @Test
    public void cropToLength_waveform_withAmplitudes() {
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 1, 2, 3, 4, 5, 6},
                /* amplitudes= */ new int[]{10, 20, 40, 10, 20, 40, 10},
                /* repeatIndex= */ -1);
        VibrationEffect result = effect.cropToLengthOrNull(3);

        assertThat(result).isEqualTo(VibrationEffect.createWaveform(
                new long[]{0, 1, 2},
                new int[]{10, 20, 40},
                -1));
    }

    @Test
    public void cropToLength_composed() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .compose();
        VibrationEffect result = effect.cropToLengthOrNull(1);

        assertThat(result).isNotNull();
        assertThat(result).isEqualTo(VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .compose());
    }

    @Test
    public void cropToLength_composed_repeating() {
        VibrationEffect effect = VibrationEffect.createRepeatingEffect(
                VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .compose(),
                TEST_ONE_SHOT);
        assertThat(effect.cropToLengthOrNull(1)).isNull();
    }

    @Test
    public void cropToLength_vendorEffect() {
        PersistableBundle vendorData = new PersistableBundle();
        vendorData.putInt("key", 1);
        VibrationEffect effect = VibrationEffect.createVendorEffect(vendorData);

        assertThat(effect.cropToLengthOrNull(2)).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void cropToLength_repeatingEffect() {
        VibrationEffect repeatingEffect = VibrationEffect.createRepeatingEffect(TEST_ONE_SHOT,
                TEST_WAVEFORM);
        assertThat(repeatingEffect.cropToLengthOrNull(1)).isNull();

        repeatingEffect = VibrationEffect.createRepeatingEffect(TEST_WAVEFORM);
        assertThat(repeatingEffect.cropToLengthOrNull(1)).isNull();
    }

    @Test
    public void getRingtones_noPrebakedRingtones() {
        Resources r = mockRingtoneResources(new String[0]);
        Context context = mockContext(r);
        VibrationEffect effect = VibrationEffect.get(Uri.parse(RINGTONE_URI_1), context);
        assertNull(effect);
    }

    @Test
    public void getRingtones_noPrebakedRingtoneForUri() {
        Resources r = mockRingtoneResources();
        Context context = mockContext(r);
        VibrationEffect effect = VibrationEffect.get(Uri.parse(UNKNOWN_URI), context);
        assertNull(effect);
    }

    @Test
    public void getRingtones_getPrebakedRingtone() {
        Resources r = mockRingtoneResources();
        Context context = mockContext(r);
        VibrationEffect effect = VibrationEffect.get(Uri.parse(RINGTONE_URI_2), context);
        VibrationEffect expectedEffect = VibrationEffect.get(VibrationEffect.RINGTONES[1]);
        assertNotNull(expectedEffect);
        assertEquals(expectedEffect, effect);
    }

    @Test
    public void testValidateOneShot() {
        VibrationEffect.createOneShot(1, 255).validate();
        VibrationEffect.createOneShot(1, DEFAULT_AMPLITUDE).validate();

        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createOneShot(-1, 255).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createOneShot(0, 255).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createOneShot(1, -2).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createOneShot(1, 0).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createOneShot(-1, 255).validate());
    }

    @Test
    public void testValidatePrebaked() {
        VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK).validate();
        VibrationEffect.createPredefined(VibrationEffect.RINGTONES[1]).validate();

        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createPredefined(-1).validate());
    }

    @Test
    public void testValidateVendorEffect() {
        PersistableBundle vendorData = new PersistableBundle();
        vendorData.putInt("key", 1);
        VibrationEffect.createVendorEffect(vendorData).validate();

        PersistableBundle emptyData = new PersistableBundle();
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createVendorEffect(emptyData).validate());
    }

    @Test
    public void testValidateWaveform() {
        VibrationEffect.createWaveform(TEST_TIMINGS, TEST_AMPLITUDES, -1).validate();
        VibrationEffect.createWaveform(new long[]{10, 10}, new int[] {0, 0}, -1).validate();
        VibrationEffect.createWaveform(TEST_TIMINGS, TEST_AMPLITUDES, 0).validate();

        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createWaveform(new long[0], new int[0], -1).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createWaveform(TEST_TIMINGS, new int[0], -1).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createWaveform(
                        new long[]{0, 0, 0}, TEST_AMPLITUDES, -1).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createWaveform(
                        TEST_TIMINGS, new int[]{-1, -1, -2}, -1).validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.createWaveform(
                        TEST_TIMINGS, TEST_AMPLITUDES, TEST_TIMINGS.length).validate());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testValidateWaveformEnvelopeBuilder() {
        new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 50)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 80)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 40)
                .build()
                .validate();

        new VibrationEffect.WaveformEnvelopeBuilder()
                .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 50)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 80)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 40)
                .build()
                .validate();

        VibrationEffect.createRepeatingEffect(
                /*preamble=*/ new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f,
                                /*durationMillis=*/ 50)
                        .build(),
                /*repeatingEffect=*/ new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .addControlPoint(/*amplitude=*/ 0.5f, /*frequencyHz=*/ 150f,
                                /*durationMillis=*/ 100)
                        .build()
        ).validate();

        VibrationEffect.createRepeatingEffect(
                /*effect=*/ new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .addControlPoint(/*amplitude=*/ 0.5f, /*frequencyHz=*/ 150f,
                                /*durationMillis=*/ 100)
                        .build()
        ).validate();

        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder().build().validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ -1.0f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 1.1f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 0f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f,
                                /*durationMillis=*/ 0)
                        .build()
                        .validate());

        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                        .build().validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                        .addControlPoint(/*amplitude=*/ -1.0f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                        .addControlPoint(/*amplitude=*/ 1.1f, /*frequencyHz=*/ 60f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                        .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 0f,
                                /*durationMillis=*/ 20)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                        .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f,
                                /*durationMillis=*/ 0)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.WaveformEnvelopeBuilder()
                        .setInitialFrequencyHz(/*initialFrequencyHz=*/ 0)
                        .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f,
                                /*durationMillis=*/ 20)
                        .build().validate());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testValidateBasicEnvelopeBuilder() {
        new VibrationEffect.BasicEnvelopeBuilder()
                .addControlPoint(/*intensity=*/ 0.1f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 20)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 50)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 80)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 40)
                .build()
                .validate();

        new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.1f)
                .addControlPoint(/*intensity=*/ 0.2f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 20)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 50)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 80)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 40)
                .build()
                .validate();

        VibrationEffect.createRepeatingEffect(
                /*preamble=*/ new VibrationEffect.BasicEnvelopeBuilder()
                        // intensity, sharpness, durationMillis
                        .addControlPoint(0.3f, 0.5f, 60)
                        .addControlPoint(0.0f, 0.5f, 100)
                        .build(),
                /*repeatingEffect=*/ new VibrationEffect.BasicEnvelopeBuilder()
                        // intensity, sharpness, durationMillis
                        .addControlPoint(0.5f, 0.8f, 60)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
        ).validate();

        VibrationEffect.createRepeatingEffect(
                new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        // intensity, sharpness, durationMillis
                        .addControlPoint(0.5f, 0.8f, 60)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
        ).validate();

        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder().build().validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(-1.0f, 0.5f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(1.1f, 0.5f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(0.8f, -0.1f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(0.8f, 0.5f, 0)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        // Waveform effects created using the basic builder must end with a zero intensity
        // control point.
        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                        .addControlPoint(0.8f, 0.5f, 100)
                        .build()
                        .validate());

        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/0.2f).build().validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        .addControlPoint(-1.0f, 0.5f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        .addControlPoint(1.1f, 0.5f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        .addControlPoint(0.8f, -0.1f, 20)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        .addControlPoint(0.8f, 0.5f, 0)
                        .addControlPoint(0.0f, 0.3f, 100)
                        .build()
                        .validate());
        // Waveform effects created using the basic builder must end with a zero intensity
        // control point.
        assertThrows(IllegalStateException.class,
                () -> new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                        .addControlPoint(0.8f, 0.5f, 100)
                        .build()
                        .validate());
    }

    @Test
    public void testValidateComposed() {
        // Cover builder methods
        VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addEffect(TEST_ONE_SHOT)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.5f, 10)
                .addEffect(VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addEffect(VibrationEffect.createWaveform(new long[]{10, 20}, /* repeat= */ 0))
                .compose()
                .validate();
        VibrationEffect.startComposition()
                .addEffect(TEST_ONE_SHOT)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                .addEffect(VibrationEffect.createRepeatingEffect(
                        /*preamble=*/ VibrationEffect.createPredefined(
                                VibrationEffect.EFFECT_DOUBLE_CLICK),
                        /*repeatingEffect=*/ TEST_WAVEFORM))
                .compose()
                .validate();
        VibrationEffect.startComposition()
                .addEffect(TEST_ONE_SHOT)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                .addEffect(VibrationEffect.createRepeatingEffect(TEST_WAVEFORM))
                .compose()
                .validate();

        // Make sure class summary javadoc examples compile and are valid.
        // NOTE: IF THIS IS UPDATED, PLEASE ALSO UPDATE Composition javadocs.
        VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 0.5f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.5f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1.0f, 100)
                .compose()
                .validate();
        VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                .addEffect(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
                .addEffect(VibrationEffect.createWaveform(new long[]{10, 20}, /* repeat= */ 0))
                .compose()
                .validate();

        assertThrows(IllegalStateException.class,
                () -> VibrationEffect.startComposition().compose().validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.startComposition().addPrimitive(-1).compose().validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, -1, 10)
                        .compose()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1, -10)
                        .compose()
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, -1)
                        .compose()
                        .validate());

        assertThrows(IllegalStateException.class,
                () -> VibrationEffect.startComposition()
                        .addEffect(VibrationEffect.createRepeatingEffect(
                                /*preamble=*/ VibrationEffect.createPredefined(
                                        VibrationEffect.EFFECT_DOUBLE_CLICK),
                                /*repeatingEffect=*/ TEST_WAVEFORM))
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .compose()
                        .validate());
        assertThrows(IllegalStateException.class,
                () -> VibrationEffect.startComposition()
                        .addEffect(VibrationEffect.createRepeatingEffect(
                                        /*preamble=*/ VibrationEffect.createPredefined(
                                                VibrationEffect.EFFECT_DOUBLE_CLICK),
                                        /*repeatingEffect=*/ TEST_WAVEFORM))
                        .addEffect(TEST_ONE_SHOT)
                        .compose()
                        .validate());
        assertThrows(IllegalStateException.class,
                () -> VibrationEffect.startComposition()
                        .addEffect(VibrationEffect.createRepeatingEffect(TEST_WAVEFORM))
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .compose()
                        .validate());
    }

    @Test
    public void testResolveOneShot() {
        VibrationEffect resolved = DEFAULT_ONE_SHOT.resolve(51);
        assertEquals(0.2f, getStepSegment(resolved, 0).getAmplitude());

        assertThrows(IllegalArgumentException.class, () -> DEFAULT_ONE_SHOT.resolve(1000));
    }

    @Test
    public void testResolveWaveform() {
        VibrationEffect resolved = TEST_WAVEFORM.resolve(102);
        assertEquals(0.4f, getStepSegment(resolved, 2).getAmplitude());

        assertThrows(IllegalArgumentException.class, () -> TEST_WAVEFORM.resolve(1000));
    }

    @Test
    public void testResolvePrebaked() {
        VibrationEffect effect = VibrationEffect.get(VibrationEffect.EFFECT_CLICK);
        assertEquals(effect, effect.resolve(51));
    }

    @Test
    public void testResolveVendorEffect() {
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());
        assertEquals(effect, effect.resolve(51));
    }

    @Test
    public void testResolveComposed() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 1)
                .compose();
        assertEquals(effect, effect.resolve(51));

        VibrationEffect resolved = VibrationEffect.startComposition()
                .addEffect(DEFAULT_ONE_SHOT)
                .compose()
                .resolve(51);
        assertEquals(0.2f, getStepSegment(resolved, 0).getAmplitude());
    }

    @Test
    public void testScaleOneShot() {
        VibrationEffect scaledUp = TEST_ONE_SHOT.scale(1.5f);
        assertTrue(100 / 255f < getStepSegment(scaledUp, 0).getAmplitude());

        VibrationEffect scaledDown = TEST_ONE_SHOT.scale(0.5f);
        assertTrue(100 / 255f > getStepSegment(scaledDown, 0).getAmplitude());
    }

    @Test
    public void testScaleWaveform() {
        VibrationEffect scaledUp = TEST_WAVEFORM.scale(1.5f);
        assertEquals(1f, getStepSegment(scaledUp, 0).getAmplitude(), TOLERANCE);

        VibrationEffect scaledDown = TEST_WAVEFORM.scale(0.5f);
        assertTrue(1f > getStepSegment(scaledDown, 0).getAmplitude());
    }

    @Test
    public void testScalePrebaked() {
        VibrationEffect effect = VibrationEffect.get(VibrationEffect.EFFECT_CLICK);

        VibrationEffect scaledUp = effect.scale(1.5f);
        assertEquals(effect, scaledUp);

        VibrationEffect scaledDown = effect.scale(0.5f);
        assertEquals(effect, scaledDown);
    }

    @Test
    public void testScaleVendorEffect() {
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());

        VibrationEffect.VendorEffect scaledUp = (VibrationEffect.VendorEffect) effect.scale(1.5f);
        assertEquals(1.5f, scaledUp.getScale());

        VibrationEffect.VendorEffect scaledDown = (VibrationEffect.VendorEffect) effect.scale(0.5f);
        assertEquals(0.5f, scaledDown.getScale());
    }

    @Test
    public void testScaleComposed() {
        VibrationEffect effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.5f, 1)
                    .addEffect(TEST_ONE_SHOT)
                    .compose();

        VibrationEffect scaledUp = effect.scale(1.5f);
        assertTrue(0.5f < getPrimitiveSegment(scaledUp, 0).getScale());
        assertTrue(100 / 255f < getStepSegment(scaledUp, 1).getAmplitude());

        VibrationEffect scaledDown = effect.scale(0.5f);
        assertTrue(0.5f > getPrimitiveSegment(scaledDown, 0).getScale());
        assertTrue(100 / 255f > getStepSegment(scaledDown, 1).getAmplitude());
    }

    @Test
    public void testApplyAdaptiveScaleOneShot() {
        VibrationEffect oneShot = VibrationEffect.createOneShot(TEST_TIMING, /* amplitude= */ 100);

        VibrationEffect scaledUp = oneShot.applyAdaptiveScale(1.5f);
        assertThat(getStepSegment(scaledUp, 0).getAmplitude()).isWithin(TOLERANCE).of(150 / 255f);

        VibrationEffect scaledDown = oneShot.applyAdaptiveScale(0.5f);
        assertThat(getStepSegment(scaledDown, 0).getAmplitude()).isWithin(TOLERANCE).of(50 / 255f);
    }

    @Test
    public void testApplyAdaptiveScaleWaveform() {
        VibrationEffect waveform = VibrationEffect.createWaveform(
                new long[] { 100, 100 }, new int[] { 10, 0 }, -1);

        VibrationEffect scaledUp = waveform.applyAdaptiveScale(1.5f);
        assertThat(getStepSegment(scaledUp, 0).getAmplitude()).isWithin(TOLERANCE).of(15 / 255f);

        VibrationEffect scaledDown = waveform.applyAdaptiveScale(0.5f);
        assertThat(getStepSegment(scaledDown, 0).getAmplitude()).isWithin(TOLERANCE).of(5 / 255f);
    }

    @Test
    public void testApplyAdaptiveScalePrebaked() {
        VibrationEffect effect = VibrationEffect.get(VibrationEffect.EFFECT_CLICK);

        VibrationEffect scaledUp = effect.applyAdaptiveScale(1.5f);
        assertEquals(effect, scaledUp);

        VibrationEffect scaledDown = effect.applyAdaptiveScale(0.5f);
        assertEquals(effect, scaledDown);
    }

    @Test
    public void testApplyAdaptiveScaleVendorEffect() {
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());

        VibrationEffect.VendorEffect scaledUp =
                (VibrationEffect.VendorEffect) effect.applyAdaptiveScale(1.5f);
        assertEquals(1.5f, scaledUp.getAdaptiveScale());

        VibrationEffect.VendorEffect scaledDown =
                (VibrationEffect.VendorEffect) effect.applyAdaptiveScale(0.5f);
        assertEquals(0.5f, scaledDown.getAdaptiveScale());
    }

    @Test
    public void testApplyAdaptiveScaleComposed() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.5f, 1)
                .addEffect(VibrationEffect.createOneShot(TEST_TIMING, /* amplitude= */ 100))
                .compose();

        VibrationEffect scaledUp = effect.applyAdaptiveScale(1.5f);
        assertThat(getPrimitiveSegment(scaledUp, 0).getScale()).isWithin(TOLERANCE).of(0.75f);
        assertThat(getStepSegment(scaledUp, 1).getAmplitude()).isWithin(TOLERANCE).of(150 / 255f);

        VibrationEffect scaledDown = effect.applyAdaptiveScale(0.5f);
        assertThat(getPrimitiveSegment(scaledDown, 0).getScale()).isWithin(TOLERANCE).of(0.25f);
        assertThat(getStepSegment(scaledDown, 1).getAmplitude()).isWithin(TOLERANCE).of(50 / 255f);
    }

    @Test
    public void testApplyEffectStrengthToOneShotWaveformAndPrimitives() {
        VibrationEffect oneShot = VibrationEffect.createOneShot(100, 100);
        VibrationEffect waveform = VibrationEffect.createWaveform(new long[] { 10, 20 }, 0);
        VibrationEffect composition = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();

        assertEquals(oneShot, oneShot.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG));
        assertEquals(waveform,
                waveform.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG));
        assertEquals(composition,
                composition.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG));
    }

    @Test
    public void testApplyEffectStrengthToPredefinedEffect() {
        VibrationEffect effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);

        VibrationEffect scaledUp =
                effect.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG);
        assertNotEquals(effect, scaledUp);
        assertEquals(VibrationEffect.EFFECT_STRENGTH_STRONG,
                getPrebakedSegment(scaledUp, 0).getEffectStrength());

        VibrationEffect scaledDown =
                effect.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_LIGHT);
        assertNotEquals(effect, scaledDown);
        assertEquals(VibrationEffect.EFFECT_STRENGTH_LIGHT,
                getPrebakedSegment(scaledDown, 0).getEffectStrength());
    }

    @Test
    public void testApplyEffectStrengthToVendorEffect() {
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());

        VibrationEffect scaledUp =
                effect.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG);
        assertNotEquals(effect, scaledUp);

        VibrationEffect scaledDown =
                effect.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_LIGHT);
        assertNotEquals(effect, scaledDown);
    }

    private void doTestApplyRepeatingWithNonRepeatingOriginal(@NotNull VibrationEffect original) {
        doTestApplyRepeatingWithNonRepeatingOriginal(original, 0);
    }

    private void doTestApplyRepeatingWithNonRepeatingOriginal(@NotNull VibrationEffect original,
            long estimatedDuration) {
        assertTrue(original instanceof VibrationEffect.Composed);
        assertTrue(original.getDuration() != Long.MAX_VALUE);
        int loopDelayMs = 123;
        assertEquals(original, original.applyRepeatingIndefinitely(false, loopDelayMs));

        // Looping with no delay gets the raw repeated effect.
        VibrationEffect loopingOriginal = VibrationEffect.createRepeatingEffect(original);
        assertEquals(Long.MAX_VALUE, loopingOriginal.getDuration());
        assertEquals(loopingOriginal, original.applyRepeatingIndefinitely(true, 0));
        List<VibrationEffectSegment> repeatingSegments = new ArrayList<>(
                ((VibrationEffect.Composed) original).getSegments());
        repeatingSegments.add(new StepSegment(0, loopDelayMs));

        if (!Flags.compositionApi()
                || !original.isTimelineAnchored()) {
            VibrationEffect loopingWithDelay = new VibrationEffect.Composed(repeatingSegments, 0);
            loopingWithDelay.validate();
            assertEquals(Long.MAX_VALUE, loopingWithDelay.getDuration());
            assertEquals(loopingWithDelay, original.applyRepeatingIndefinitely(true, loopDelayMs));
        } else {
            VibrationEffect loopingWithDelay = new VibrationEffect.Composed(repeatingSegments, 0,
                    estimatedDuration + loopDelayMs);
            loopingWithDelay.validate();
            assertEquals(Long.MAX_VALUE, loopingWithDelay.getDuration());
            assertEquals(loopingWithDelay, original.applyRepeatingIndefinitely(true, loopDelayMs));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testApplyRepeatingIndefinitely_nonRepeatingOriginal_compositionApi() {
        VibrationEffect oneshot = VibrationEffect.createOneShot(100, DEFAULT_AMPLITUDE);
        doTestApplyRepeatingWithNonRepeatingOriginal(oneshot, 100);

        VibrationEffect predefined = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
        doTestApplyRepeatingWithNonRepeatingOriginal(predefined, 12);

        VibrationEffect primitives = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                .compose();
        doTestApplyRepeatingWithNonRepeatingOriginal(primitives, 12 + 5);

        VibrationEffect legacyWaveform = VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1);
        doTestApplyRepeatingWithNonRepeatingOriginal(legacyWaveform, 1 + 2 + 3);

        // Test a mix of segments ending in a delay, for completeness.
        doTestApplyRepeatingWithNonRepeatingOriginal(VibrationEffect.startComposition()
                .addEffect(oneshot)
                .addEffect(predefined)
                .addEffect(primitives)
                .addEffect(legacyWaveform)
                .compose(), 100 + 12 + 5 + 6);
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPOSITION_API)
    public void testApplyRepeatingIndefinitely_nonRepeatingOriginal() {
        VibrationEffect oneshot = VibrationEffect.createOneShot(100, DEFAULT_AMPLITUDE);
        doTestApplyRepeatingWithNonRepeatingOriginal(oneshot);

        VibrationEffect predefined = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
        doTestApplyRepeatingWithNonRepeatingOriginal(predefined);

        VibrationEffect primitives = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                .compose();
        doTestApplyRepeatingWithNonRepeatingOriginal(primitives);

        VibrationEffect legacyWaveform = VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1);
        doTestApplyRepeatingWithNonRepeatingOriginal(legacyWaveform);

        // Test a mix of segments ending in a delay, for completeness.
        doTestApplyRepeatingWithNonRepeatingOriginal(VibrationEffect.startComposition()
                .addEffect(oneshot)
                .addEffect(predefined)
                .addEffect(primitives)
                .addEffect(legacyWaveform)
                .compose());
    }

    @Test
    public void testApplyRepeatingIndefinitely_repeatingOriginalWaveform() {
        // The delay parameter has no effect when the effect is already repeating.
        int delayMs = 999;
        VibrationEffect waveformNoRepeat = VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1);
        VibrationEffect waveformFullRepeat = VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, 0);
        assertEquals(waveformFullRepeat,
                waveformFullRepeat.applyRepeatingIndefinitely(true, delayMs));
        assertEquals(waveformNoRepeat,
                waveformFullRepeat.applyRepeatingIndefinitely(false, delayMs));

        VibrationEffect waveformOffsetRepeat = VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, 1);
        assertEquals(waveformOffsetRepeat,
                waveformOffsetRepeat.applyRepeatingIndefinitely(true, delayMs));
        assertEquals(waveformNoRepeat,
                waveformOffsetRepeat.applyRepeatingIndefinitely(false, delayMs));
    }

    @Test
    public void testApplyRepeatingIndefinitely_repeatingOriginalComposition() {
        // The delay parameter has no effect when the effect is already repeating.
        int delayMs = 999;
        VibrationEffect innerEffect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .compose();

        VibrationEffect repeating = VibrationEffect.createRepeatingEffect(innerEffect);
        assertEquals(repeating, repeating.applyRepeatingIndefinitely(true, delayMs));
        assertEquals(innerEffect, repeating.applyRepeatingIndefinitely(false, delayMs));

        VibrationEffect offsetOriginal = VibrationEffect.createRepeatingEffect(
                VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD)
                        .compose(),
                innerEffect);
        assertEquals(offsetOriginal, offsetOriginal.applyRepeatingIndefinitely(true, delayMs));
        assertEquals(VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .compose(),
                offsetOriginal.applyRepeatingIndefinitely(false, delayMs));
    }

    @Test
    public void testApplyRepeatingIndefinitely_vendorEffect() {
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());

        assertEquals(effect, effect.applyRepeatingIndefinitely(true, 10));
        assertEquals(effect, effect.applyRepeatingIndefinitely(false, 10));
    }

    @Test
    public void testDuration() {
        assertEquals(1, VibrationEffect.createOneShot(1, 1).getDuration());
        assertEquals(-1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK).getDuration());
        assertEquals(-1,
                VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose()
                        .getDuration());
        assertEquals(6, VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1).getDuration());
        assertEquals(Long.MAX_VALUE, VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, 0).getDuration());
        assertEquals(-1,
                VibrationEffect.createVendorEffect(createNonEmptyBundle()).getDuration());
    }

    @Test
    public void testDuration_withVibratorSupportingPrimitives() {
        VibratorInfo info = new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 10)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 5)
                .build();

        VibrationEffect composition = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                .compose();

        assertEquals(1, VibrationEffect.createOneShot(1, 1).getDuration());
        assertEquals(10, VibrationEffect.get(VibrationEffect.EFFECT_CLICK).getDuration(info));
        assertEquals(115, composition.getDuration(info));
        assertEquals(Long.MAX_VALUE,
                VibrationEffect.createRepeatingEffect(composition).getDuration(info));
        assertEquals(-1,
                VibrationEffect.createVendorEffect(createNonEmptyBundle()).getDuration(info));
    }

    @Test
    public void testDuration_withVibratorNotSupportingPrimitives() {
        VibratorInfo info = new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                .build();

        VibrationEffect composition = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();

        assertEquals(-1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK).getDuration(info));
        assertEquals(-1, composition.getDuration(info));
        assertEquals(Long.MAX_VALUE,
                VibrationEffect.createRepeatingEffect(composition).getDuration(info));
    }

    @Test
    public void testAreVibrationFeaturesSupported_allSegmentsSupported() {
        VibratorInfo info = new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                .build();

        assertTrue(VibrationEffect.createWaveform(
                        /* timings= */ new long[] {1, 2, 3}, /* repeatIndex= */ -1)
                .areVibrationFeaturesSupported(info));
        assertTrue(VibrationEffect.createWaveform(
                        /* timings= */ new long[] {1, 2, 3},
                        /* amplitudes= */ new int[] {10, 20, 40},
                        /* repeatIndex= */ 2)
                .areVibrationFeaturesSupported(info));
        assertTrue(
                VibrationEffect.createRepeatingEffect(
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK),
                        TEST_ONE_SHOT)
                .areVibrationFeaturesSupported(info));
    }

    @Test
    public void testAreVibrationFeaturesSupported_withUnsupportedSegments() {
        VibratorInfo info = new VibratorInfo.Builder(/* id= */ 1).build();

        assertFalse(
                VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addEffect(VibrationEffect.createWaveform(
                                /* timings= */ new long[] {1, 2, 3},
                                /* amplitudes= */ new int[] {10, 20, 40},
                                /* repeatIndex= */ -1))
                        .compose()
                .areVibrationFeaturesSupported(info));
    }

    @Test
    public void testAreVibrationFeaturesSupported_vendorEffects() {
        VibratorInfo supportedVibratorInfo = new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS)
                .build();

        assertTrue(VibrationEffect.createVendorEffect(createNonEmptyBundle())
                .areVibrationFeaturesSupported(supportedVibratorInfo));
        assertFalse(VibrationEffect.createVendorEffect(createNonEmptyBundle())
                .areVibrationFeaturesSupported(new VibratorInfo.Builder(/* id= */ 1).build()));
    }

    @Test
    public void testIsHapticFeedbackCandidate_repeatingEffects_notCandidates() {
        assertFalse(VibrationEffect.createWaveform(
                new long[]{1, 2, 3}, new int[]{1, 2, 3}, 0).isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_longEffects_notCandidates() {
        assertFalse(VibrationEffect.createOneShot(1500, 255).isHapticFeedbackCandidate());
        assertFalse(VibrationEffect.createWaveform(
                new long[]{200, 200, 700}, new int[]{1, 2, 3}, -1).isHapticFeedbackCandidate());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testIsHapticFeedbackCandidate_longEnvelopeEffects_notCandidates() {
        assertFalse(new VibrationEffect.WaveformEnvelopeBuilder()
                //amplitude, frequencyHz, durationMillis
                .addControlPoint(0.0f, 60f, 200)
                .addControlPoint(0.3f, 100f, 500)
                .addControlPoint(0.4f, 120f, 800)
                .addControlPoint(0.0f, 120f, 400)
                .build()
                .isHapticFeedbackCandidate());
        assertFalse(new VibrationEffect.WaveformEnvelopeBuilder()
                .setInitialFrequencyHz(/*initialFrequencyHz=*/ 40)
                //amplitude, frequencyHz, durationMillis
                .addControlPoint(0.0f, 60f, 200)
                .addControlPoint(0.3f, 100f, 500)
                .addControlPoint(0.4f, 120f, 800)
                .addControlPoint(0.0f, 120f, 400)
                .build()
                .isHapticFeedbackCandidate());

        assertFalse(new VibrationEffect.BasicEnvelopeBuilder()
                .addControlPoint(/*intensity=*/ 0.1f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 200)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 500)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 800)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 400)
                .build()
                .isHapticFeedbackCandidate());
        assertFalse(new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                .addControlPoint(/*intensity=*/ 0.1f, /*sharpness=*/ 0.2f, /*durationMillis=*/ 200)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 500)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 800)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 400)
                .build()
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_shortEffects_areCandidates() {
        assertTrue(VibrationEffect.createOneShot(500, 255).isHapticFeedbackCandidate());
        assertTrue(VibrationEffect.createWaveform(
                new long[]{100, 200, 300}, new int[]{1, 2, 3}, -1).isHapticFeedbackCandidate());
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void testIsHapticFeedbackCandidate_shortEnvelopeEffects_areCandidates() {
        assertTrue(new VibrationEffect.WaveformEnvelopeBuilder()
                //amplitude, frequencyHz, durationMillis
                .addControlPoint(0.3f, 100f, 500)
                .addControlPoint(0.4f, 120f, 400)
                .addControlPoint(0.0f, 120f, 100)
                .build()
                .isHapticFeedbackCandidate());
        assertTrue(new VibrationEffect.WaveformEnvelopeBuilder()
                .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                .addControlPoint(0.3f, 100f, 500)
                .addControlPoint(0.4f, 120f, 400)
                .addControlPoint(0.0f, 120f, 100)
                .build()
                .isHapticFeedbackCandidate());

        assertTrue(new VibrationEffect.BasicEnvelopeBuilder()
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 500)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 400)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 100)
                .build()
                .isHapticFeedbackCandidate());
        assertTrue(new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 0.2f)
                .addControlPoint(/*intensity=*/ 0.3f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 500)
                .addControlPoint(/*intensity=*/ 0.4f, /*sharpness=*/ 0.5f, /*durationMillis=*/ 400)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 0.3f, /*durationMillis=*/ 100)
                .build()
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_longCompositions_notCandidates() {
        assertFalse(VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SPIN)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)
                .compose()
                .isHapticFeedbackCandidate());

        assertFalse(VibrationEffect.startComposition()
                .addEffect(VibrationEffect.createOneShot(1500, 255))
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .compose()
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_shortCompositions_areCandidates() {
        assertTrue(VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose()
                .isHapticFeedbackCandidate());

        assertTrue(VibrationEffect.startComposition()
                .addEffect(VibrationEffect.createOneShot(100, 255))
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK)
                .compose()
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_prebakedRingtones_notCandidates() {
        assertFalse(VibrationEffect.get(
                VibrationEffect.RINGTONES[1]).isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_prebakedNotRingtoneConstants_areCandidates() {
        assertTrue(VibrationEffect.get(VibrationEffect.EFFECT_CLICK).isHapticFeedbackCandidate());
        assertTrue(VibrationEffect.get(VibrationEffect.EFFECT_THUD).isHapticFeedbackCandidate());
        assertTrue(VibrationEffect.get(VibrationEffect.EFFECT_TICK).isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidate_vendorEffects_notCandidates() {
        assertFalse(VibrationEffect.createVendorEffect(createNonEmptyBundle())
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testParcelingComposed() {
        Parcel p = Parcel.obtain();
        VibrationEffect effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK);
        effect.writeToParcel(p, 0);
        p.setDataPosition(0);
        VibrationEffect parceledEffect = VibrationEffect.Composed.CREATOR.createFromParcel(p);
        assertThat(parceledEffect).isEqualTo(effect);
    }

    @Test
    public void testParcelingVendorEffect() {
        Parcel p = Parcel.obtain();
        VibrationEffect effect = VibrationEffect.createVendorEffect(createNonEmptyBundle());
        effect.writeToParcel(p, 0);
        p.setDataPosition(0);
        VibrationEffect parceledEffect = VibrationEffect.VendorEffect.CREATOR.createFromParcel(p);
        assertThat(parceledEffect).isEqualTo(effect);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_empty() {
        VibrationEffect.Composed effect = new VibrationEffect.Composed(new ArrayList<>(), -1);
        assertThat(effect.getEvents()).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_singleEvent() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new StepSegment(0.5f, 0, 10).applyStartTime(100),
                new StepSegment(0.8f, 0, 20).applyStartTime(-1)
        );
        VibrationEffect.Composed effect = new VibrationEffect.Composed(segments, -1);
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect()).getSegments()).hasSize(2);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect())
                .getSegments().get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect())
                .getSegments().get(1).getStartTimeMillis()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_multipleEvents() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new StepSegment(0.5f, 0, 10).applyStartTime(100),
                new StepSegment(0.8f, 0, 20).applyStartTime(200),
                new StepSegment(0.2f, 0, 30).applyStartTime(300)
        );
        VibrationEffect.Composed effect = new VibrationEffect.Composed(segments, -1);
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(3);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect()).getSegments()).hasSize(1);
        assertThat(events.get(1).getStartTimeMillis()).isEqualTo(200);
        assertThat(((VibrationEffect.Composed) events.get(1).getEffect()).getSegments()).hasSize(1);
        assertThat(events.get(2).getStartTimeMillis()).isEqualTo(300);
        assertThat(((VibrationEffect.Composed) events.get(2).getEffect()).getSegments()).hasSize(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_multipleSegmentsInEvent() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new StepSegment(0.5f, 0, 10).applyStartTime(100),
                new StepSegment(0.8f, 0, 20).applyStartTime(-1),
                new StepSegment(0.2f, 0, 30).applyStartTime(-1),
                new StepSegment(0.5f, 0, 10).applyStartTime(200),
                new StepSegment(0.8f, 0, 20).applyStartTime(-1)
        );
        VibrationEffect.Composed effect = new VibrationEffect.Composed(segments, -1);
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect()).getSegments()).hasSize(3);
        assertThat(events.get(1).getStartTimeMillis()).isEqualTo(200);
        assertThat(((VibrationEffect.Composed) events.get(1).getEffect()).getSegments()).hasSize(2);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_mixedTimeBases() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new StepSegment(0.5f, 0, 10).applyStartTime(100), // Event 1
                new StepSegment(0.8f, 0, 20).applyStartTime(-1),
                new StepSegment(0.2f, 0, 30).applyStartTime(200), // Event 2
                new StepSegment(0.5f, 0, 10).applyStartTime(-1),
                new StepSegment(0.8f, 0, 20).applyStartTime(300)  // Event 3
        );
        VibrationEffect.Composed effect = new VibrationEffect.Composed(segments, -1);
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(3);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(100);
        assertThat(((VibrationEffect.Composed) events.get(0).getEffect()).getSegments()).hasSize(2);
        assertThat(events.get(1).getStartTimeMillis()).isEqualTo(200);
        assertThat(((VibrationEffect.Composed) events.get(1).getEffect()).getSegments()).hasSize(2);
        assertThat(events.get(2).getStartTimeMillis()).isEqualTo(300);
        assertThat(((VibrationEffect.Composed) events.get(2).getEffect()).getSegments()).hasSize(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_repeating_throwsException() {
        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{10}, new int[]{100}, 0);
        assertThrows(IllegalStateException.class, effect::getEvents);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_heterogeneousSegmentsInEvent_throwsException() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new StepSegment(0.5f, 0, 10).applyStartTime(0),
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false, 1)
        );
        VibrationEffect.Composed effect = new VibrationEffect.Composed(segments, -1);
        assertThrows(IllegalStateException.class, effect::getEvents);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEvents_legacyPrimitiveComposition() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK) // 12ms estimate
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f, 10)
                // 0 + 12 (CLICK) + 10 (delay) = 22ms start
                .compose();
        List<VibrationEffect.Event> events = effect.getEvents();
        assertThat(events).hasSize(2);
        assertThat(events.get(0).getStartTimeMillis()).isEqualTo(0);
        assertThat(events.get(1).getStartTimeMillis()).isEqualTo(22);
    }

    @Test
    public void testDuration_repeating_returnsMaxValue() {
        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{10}, new int[]{100}, 0);
        assertThat(effect.getDuration()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    public void testDuration_legacyPrimitiveComposition_returnsUnknown() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .compose();
        assertThat(effect.getDuration()).isEqualTo(-1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testDuration_composed_calculatesFromEvents() {
        VibrationEffect.Builder builder = new VibrationEffect.Builder();
        builder.addPreset(100, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK));
        VibrationEffect effect = builder.build();

        // Preset durations are hardware-dependent, but in the new logic it should use
        // getEvents() and then sum the segments' durations of the last event.
        // For PresetSegment, getDuration() returns -1 if no VibratorInfo is provided.
        assertThat(effect.getDuration()).isEqualTo(-1);

        VibratorInfo info = new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 20)
                .build();
        assertThat(effect.getDuration(info)).isEqualTo(120);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testGetEstimatedDuration() {
        // OneShot
        assertEquals(10, getEstimatedDuration(VibrationEffect.createOneShot(10, 100)));

        // Predefined
        assertEquals(12, getEstimatedDuration(VibrationEffect.get(VibrationEffect.EFFECT_CLICK)));
        assertEquals(24,
                getEstimatedDuration(VibrationEffect.get(VibrationEffect.EFFECT_DOUBLE_CLICK)));
        assertEquals(12,
                getEstimatedDuration(VibrationEffect.get(VibrationEffect.EFFECT_HEAVY_CLICK)));
        assertEquals(1,
                getEstimatedDuration(VibrationEffect.get(VibrationEffect.EFFECT_POP))); // Unknown

        // Waveform
        assertEquals(60, getEstimatedDuration(VibrationEffect.createWaveform(
                new long[]{10, 20, 30}, new int[]{1, 2, 3}, -1)));

        // Legacy Primitive Composition
        // CLICK (12ms), pause 100ms, TICK (5ms)
        assertEquals(117, getEstimatedDuration(VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f, 100)
                .compose()));

        // Legacy with RELATIVE_START_OFFSET
        // CLICK (12ms), offset 10ms from CLICK start -> TICK starts at 10ms.
        // Total duration = 10ms (offset) + 5ms (TICK) = 15ms.
        assertEquals(15, getEstimatedDuration(VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1f, 10,
                        VibrationEffect.Composition.DELAY_TYPE_RELATIVE_START_OFFSET)
                .compose()));

        // Timeline Anchored
        // Segment 1: start 0, duration 100
        // Segment 2: start 200, duration 50
        // Total duration = 200 + 50 = 250
        VibrationEffect anchored = new VibrationEffect.Builder()
                .addEvents(0L, VibrationEffect.createOneShot(100, 100).getEvents())
                .addEvents(200L, VibrationEffect.createOneShot(50, 100).getEvents())
                .build();
        assertTrue(anchored.isTimelineAnchored());
        assertEquals(250, getEstimatedDuration(anchored));
    }

    @Test
    @EnableFlags(Flags.FLAG_VIBRATION_XML_APIS_V2)
    public void testParseFromXml() throws Exception {
        String xml = "<hapticPattern version=\"2.0\">"
                + "<hapticEffect>"
                + "<event startTimeMillis=\"0\">"
                + "<preset presetEnum=\"click\" scale=\"0.8\" />"
                + "</event>"
                + "</hapticEffect>"
                + "</hapticPattern>";
        ByteArrayInputStream inputStream = new ByteArrayInputStream(
                xml.getBytes(StandardCharsets.UTF_8));

        VibrationEffect effect = VibrationEffect.parseFromXml(inputStream);

        VibrationEffect expectedEffect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .build();

        assertThat(effect).isEqualTo(expectedEffect);
    }

    @Test
    @EnableFlags(Flags.FLAG_VIBRATION_XML_APIS_V2)
    public void testParseFromXml_invalidXml_throwsVibrationParseException() {
        String xml = "<hapticPattern version=\"2.0\"><invalidTag/></hapticPattern>";
        ByteArrayInputStream inputStream = new ByteArrayInputStream(
                xml.getBytes(StandardCharsets.UTF_8));
        assertThrows(VibrationEffect.VibrationParseException.class,
                () -> VibrationEffect.parseFromXml(inputStream));
    }


    private void assertArrayEq(long[] expected, long[] actual) {
        assertTrue(
                String.format("Expected pattern %s, but was %s",
                        Arrays.toString(expected), Arrays.toString(actual)),
                Arrays.equals(expected, actual));
    }

    private Resources mockRingtoneResources() {
        return mockRingtoneResources(new String[]{
                RINGTONE_URI_1,
                RINGTONE_URI_2,
                RINGTONE_URI_3
        });
    }

    private Resources mockRingtoneResources(String[] ringtoneUris) {
        Resources mockResources = mock(Resources.class);
        when(mockResources.getStringArray(R.array.config_ringtoneEffectUris))
                .thenReturn(ringtoneUris);
        return mockResources;
    }

    private Context mockContext(Resources resources) {
        Context context = mock(Context.class);
        ContentInterface contentInterface = mock(ContentInterface.class);
        ContentResolver contentResolver = ContentResolver.wrap(contentInterface);

        try {
            // ContentResolver#uncanonicalize is final, so we need to mock the ContentInterface it
            // delegates the call to for the tests that require matching with the mocked URIs.
            when(contentInterface.uncanonicalize(any())).then(
                    invocation -> invocation.getArgument(0));
            when(context.getContentResolver()).thenReturn(contentResolver);
            when(context.getResources()).thenReturn(resources);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }

        return context;
    }

    private StepSegment getStepSegment(VibrationEffect effect, int index) {
        VibrationEffectSegment segment = getEffectSegment(effect, index);
        assertThat(segment).isInstanceOf(StepSegment.class);
        return (StepSegment) segment;
    }

    private PrimitiveSegment getPrimitiveSegment(VibrationEffect effect, int index) {
        VibrationEffectSegment segment = getEffectSegment(effect, index);
        assertThat(segment).isInstanceOf(PrimitiveSegment.class);
        return (PrimitiveSegment) segment;
    }

    private PrebakedSegment getPrebakedSegment(VibrationEffect effect, int index) {
        VibrationEffectSegment segment = getEffectSegment(effect, index);
        assertThat(segment).isInstanceOf(PrebakedSegment.class);
        return (PrebakedSegment) segment;
    }

    private long getEstimatedDuration(VibrationEffect effect) {
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        return ((VibrationEffect.Composed) effect).getEstimatedDuration();
    }

    private VibrationEffectSegment getEffectSegment(VibrationEffect effect, int index) {
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(index).isLessThan(composed.getSegments().size());
        return composed.getSegments().get(index);
    }

    private PersistableBundle createNonEmptyBundle() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt("key", 1);
        return bundle;
    }
}
