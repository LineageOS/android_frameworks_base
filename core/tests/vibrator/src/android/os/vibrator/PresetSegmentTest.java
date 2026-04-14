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

package android.os.vibrator;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertSame;
import static junit.framework.Assert.assertTrue;

import static org.testng.Assert.assertThrows;
import static com.google.common.truth.Truth.assertThat;

import android.hardware.vibrator.IVibrator;
import android.os.Parcel;
import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class PresetSegmentTest {
    private static final float TOLERANCE = 1e-2f;
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testCreation() {
        PresetSegment preset = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);

        assertEquals(-1, preset.getDuration());
        assertEquals(VibrationEffect.Preset.PRESET_CLICK, preset.getPresetId());
        assertEquals(1f, preset.getScale(), TOLERANCE);
        assertEquals(10, preset.getStartTimeMillis());

        PresetSegment relativePreset = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, -1);
        assertEquals(-1, relativePreset.getStartTimeMillis());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testSerialization() {
        PresetSegment original = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 0.5f, 10);
        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        assertEquals(original, PresetSegment.CREATOR.createFromParcel(parcel));
        parcel.setDataPosition(0);
        assertEquals(original, VibrationEffectSegment.CREATOR.createFromParcel(parcel));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testValidate() {
        new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, 1, 0).validate();
        new PresetSegment(VibrationEffect.Preset.PRESET_NOOP, 0, -1).validate();

        assertThrows(IllegalArgumentException.class,
                () -> new PresetSegment(-1, 1, 10).validate());
        assertThrows(IllegalArgumentException.class,
                () -> new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, -1, 0)
                        .validate());
        assertThrows(IllegalArgumentException.class,
                () -> new PresetSegment(VibrationEffect.Preset.PRESET_CLICK, 1.1f, 0)
                        .validate());
    }

    @Test
    public void testResolve_ignoresAndReturnsSameEffect() {
        PresetSegment preset = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 0);
        assertSame(preset, preset.resolve(1000));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testApplyEffectStrength_ignoresAndReturnsSameEffect() {
        PresetSegment preset = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 0);
        assertSame(preset,
                preset.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testScale() {
        PresetSegment initial = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);

        assertEquals(1f, initial.scale(1).getScale(), TOLERANCE);
        assertEquals(0.5f, initial.scale(0.5f).getScale(), TOLERANCE);
        // The original value was not scaled up, so this only scales it down.
        assertEquals(1f, initial.scale(1.5f).getScale(), TOLERANCE);
        assertEquals(2 / 3f, initial.scale(1.5f).scale(2 / 3f).getScale(), TOLERANCE);
        // Does not restore to the exact original value because scale up is a bit offset.
        assertEquals(0.8f, initial.scale(0.8f).getScale(), TOLERANCE);
        assertEquals(0.86f, initial.scale(0.8f).scale(1.25f).getScale(), TOLERANCE);

        // Verify startTimeMillis is preserved
        assertEquals(10, initial.scale(0.5f).getStartTimeMillis());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testApplyAdaptiveScale() {
        PresetSegment initial = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);

        assertEquals(1f, initial.applyAdaptiveScale(1).getScale(), TOLERANCE);
        assertEquals(0.5f, initial.applyAdaptiveScale(0.5f).getScale(), TOLERANCE);
        assertEquals(1f, initial.applyAdaptiveScale(1.5f).getScale(), TOLERANCE);
        assertEquals(0.8f, initial.applyAdaptiveScale(0.8f).getScale(), TOLERANCE);
        // Restores back to the exact original value.
        assertEquals(1f, initial.applyAdaptiveScale(0.8f).applyAdaptiveScale(1.25f).getScale(),
                TOLERANCE);

        // Verify startTimeMillis is preserved
        assertEquals(10, initial.applyAdaptiveScale(0.5f).getStartTimeMillis());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testDuration() {
        assertEquals(-1, new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10).getDuration());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testDuration_withVibratorSupportingPrimitives_returnsVibratorDuration() {
        VibratorInfo vibratorInfo = createVibratorInfoWithSupportedPrimitive(
                VibrationEffect.Preset.PRESET_CLICK, /* durationMs= */ 10);
        assertEquals(10, new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 5).getDuration(vibratorInfo));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testDuration_withVibratorNotSupportingPrimitive_returnsUnknown() {
        VibratorInfo vibratorInfo = createVibratorInfoWithSupportedPrimitive(
                VibrationEffect.Preset.PRESET_CLICK);
        assertEquals(-1, new PresetSegment(
                VibrationEffect.Preset.PRESET_NOOP, 1, 5).getDuration(vibratorInfo));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testDuration_withInvalidPrimitiveId_returnsUnknown() {
        VibratorInfo vibratorInfo = createVibratorInfoWithSupportedPrimitive(
                VibrationEffect.Preset.PRESET_CLICK);
        // ID out of range for getDuration check
        assertEquals(-1, new PresetSegment(
                100, 1, 5).getDuration(vibratorInfo));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testVibrationFeaturesSupport_primitiveSupportedByVibrator() {
        assertTrue(createSegment(VibrationEffect.Preset.PRESET_CLICK)
                .areVibrationFeaturesSupported(
                        createVibratorInfoWithSupportedPrimitive(
                                VibrationEffect.Preset.PRESET_CLICK)));
        assertTrue(createSegment(VibrationEffect.Preset.PRESET_THUD)
                .areVibrationFeaturesSupported(
                        createVibratorInfoWithSupportedPrimitive(
                                VibrationEffect.Preset.PRESET_THUD)));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testVibrationFeaturesSupport_primitiveNotSupportedByVibrator() {
        assertFalse(createSegment(VibrationEffect.Preset.PRESET_CLICK)
                .areVibrationFeaturesSupported(
                        createVibratorInfoWithSupportedPrimitive(
                                VibrationEffect.Preset.PRESET_THUD)));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testVibrationFeaturesSupport_invalidPrimitiveId_returnsFalse() {
        assertFalse(createSegment(100)
                .areVibrationFeaturesSupported(
                        createVibratorInfoWithSupportedPrimitive(
                                VibrationEffect.Preset.PRESET_CLICK)));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testIsHapticFeedbackCandidate_returnsTrue() {
        assertTrue(new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10).isHapticFeedbackCandidate());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testToString() {
        PresetSegment segment = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);
        String str = segment.toString();
        assertThat(str).contains("CLICK");
        assertThat(str).contains("1.0");
        assertThat(str).contains("startTimeMillis=10");
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testEquals() {
        PresetSegment segment = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);
        assertThat(segment).isEqualTo(new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10));
        assertThat(segment).isNotEqualTo(new PresetSegment(
                VibrationEffect.Preset.PRESET_THUD, 1, 10));
        assertThat(segment).isNotEqualTo(new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 0.5f, 10));
        assertThat(segment).isNotEqualTo(new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 20));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testApplyStartTime() {
        PresetSegment segment = new PresetSegment(
                VibrationEffect.Preset.PRESET_CLICK, 1, 10);
        assertThat(segment.getStartTimeMillis()).isEqualTo(10);

        PresetSegment withNewStartTime = segment.applyStartTime(100);
        assertThat(withNewStartTime.getStartTimeMillis()).isEqualTo(100);
        assertThat(withNewStartTime.getPresetId()).isEqualTo(segment.getPresetId());
        assertThat(withNewStartTime.getScale()).isEqualTo(segment.getScale());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testAreVibrationFeaturesSupported_handlesAllPresets() throws Exception {
        // This test ensures that every preset defined in VibrationEffect.Preset is correctly
        // handled by PresetSegment. This serves as a reminder to update PresetSegment
        // (or its dependencies like VibrationEffect.Preset.isPrimitive) when new presets are added.
        for (int presetId : getAllPresetIds()) {
            VibratorInfo supported = createVibratorInfoWithSupportedPrimitive(presetId);
            VibratorInfo unsupported = new VibratorInfo.Builder(1).build();

            PresetSegment segment = new PresetSegment(presetId, 1f, -1);
            assertTrue("Preset " + VibrationEffect.Preset.presetToString(presetId)
                    + " should be supported when vibrator supports it. If this is a new preset "
                    + "that is not a primitive, please update this test and PresetSegment "
                    + "accordingly.",
                    segment.areVibrationFeaturesSupported(supported));
            assertFalse("Preset " + VibrationEffect.Preset.presetToString(presetId)
                    + " should not be supported when vibrator does not support it",
                    segment.areVibrationFeaturesSupported(unsupported));
        }
    }

    private static java.util.List<Integer> getAllPresetIds() throws Exception {
        java.util.List<Integer> ids = new java.util.ArrayList<>();
        for (java.lang.reflect.Field field : VibrationEffect.Preset.class.getDeclaredFields()) {
            if (field.getName().startsWith("PRESET_") && field.getType() == int.class) {
                ids.add(field.getInt(null));
            }
        }
        return ids;
    }

    private static PresetSegment createSegment(int presetId) {
        return new PresetSegment(presetId, 0.2f, 10);
    }

    private static VibratorInfo createVibratorInfoWithSupportedPrimitive(int primitiveId) {
        return createVibratorInfoWithSupportedPrimitive(primitiveId, /* durationMs= */ 10);
    }

    private static VibratorInfo createVibratorInfoWithSupportedPrimitive(int primitiveId,
            int durationMs) {
        return new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(primitiveId, durationMs)
                .build();
    }
}
