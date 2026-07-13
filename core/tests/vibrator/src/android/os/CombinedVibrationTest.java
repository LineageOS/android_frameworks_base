/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;

import static org.testng.Assert.assertThrows;

import android.hardware.vibrator.IVibrator;
import android.os.PersistableBundle;
import android.os.vibrator.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;

@RunWith(JUnit4.class)
public class CombinedVibrationTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final VibrationEffect VALID_EFFECT = VibrationEffect.createOneShot(10, 255);
    private static final VibrationEffect INVALID_EFFECT = new VibrationEffect.Composed(
            new ArrayList<>(), 0);


    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void testCombineAnchoredEffects() {
        VibrationEffect anchoredEffect = new VibrationEffect.Builder()
                .addPreset(
                        0, VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();
        VibrationEffect nonAnchoredEffect = VibrationEffect.createOneShot(10, 255);

        // Success: both non-anchored
        CombinedVibration.startParallel()
                .addVibrator(0, nonAnchoredEffect)
                .addVibrator(1, nonAnchoredEffect)
                .combine();

        // Success: both anchored
        CombinedVibration.startParallel()
                .addVibrator(0, anchoredEffect)
                .addVibrator(1, anchoredEffect)
                .combine();

        // Failure: mix of anchored and non-anchored
        assertThrows(IllegalStateException.class,
                () -> CombinedVibration.startParallel()
                        .addVibrator(0, anchoredEffect)
                        .addVibrator(1, nonAnchoredEffect)
                        .combine());
    }

    @Test
    public void testValidateMono() {
        CombinedVibration.createParallel(VALID_EFFECT);

        assertThrows(IllegalArgumentException.class,
                () -> CombinedVibration.createParallel(INVALID_EFFECT));
    }

    @Test
    public void testValidateStereo() {
        CombinedVibration.startParallel()
                .addVibrator(0, VALID_EFFECT)
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_TICK))
                .combine();
        CombinedVibration.startParallel()
                .addVibrator(0, INVALID_EFFECT)
                .addVibrator(0, VALID_EFFECT)
                .combine();

        assertThrows(IllegalArgumentException.class,
                () -> CombinedVibration.startParallel()
                        .addVibrator(0, INVALID_EFFECT)
                        .combine());
    }

    @Test
    public void testCombineEmptyFails() {
        assertThrows(IllegalStateException.class,
                () -> CombinedVibration.startParallel().combine());
    }

    @Test
    public void testDurationMono() {
        assertEquals(1, CombinedVibration.createParallel(
                VibrationEffect.createOneShot(1, 1)).getDuration());
        assertEquals(-1, CombinedVibration.createParallel(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK)).getDuration());
        assertEquals(-1, CombinedVibration.createParallel(
                        VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                                .compose())
                .getDuration());
        assertEquals(Long.MAX_VALUE, CombinedVibration.createParallel(
                VibrationEffect.createWaveform(
                        new long[]{1, 2, 3}, new int[]{1, 2, 3}, 0)).getDuration());
    }

    @Test
    public void testDurationMono_withVibratorSupportingPrimitives() {
        SparseArray<VibratorInfo> infos = new SparseArray<>(2);
        infos.put(1, new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 5)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 5)
                .build());
        infos.put(2, new VibratorInfo.Builder(/* id= */ 2)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 10)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1)
                .build());

        // Use max duration from all vibrators.
        assertEquals(10, CombinedVibration.createParallel(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK)).getDuration(infos));
        assertEquals(111, CombinedVibration.createParallel(
                        VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                                .compose())
                .getDuration(infos));
    }

    @Test
    public void testDurationMono_withVibratorNotSupportingPrimitives() {
        SparseArray<VibratorInfo> infos = new SparseArray<>(2);
        infos.put(1, new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                .build());
        infos.put(2, new VibratorInfo.Builder(/* id= */ 2)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 10)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1)
                .build());

        // Use max duration from all vibrators.
        assertEquals(-1, CombinedVibration.createParallel(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK)).getDuration(infos));
        assertEquals(-1, CombinedVibration.createParallel(
                        VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                                .compose())
                .getDuration(infos));
    }

    @Test
    public void testDurationStereo() {
        assertEquals(6, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createOneShot(1, 1))
                .addVibrator(2,
                        VibrationEffect.createWaveform(new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1))
                .combine()
                .getDuration());
        assertEquals(-1, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addVibrator(2,
                        VibrationEffect.createWaveform(new long[]{1, 2, 3}, new int[]{1, 2, 3}, -1))
                .combine()
                .getDuration());
        assertEquals(Long.MAX_VALUE, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addVibrator(2,
                        VibrationEffect.createWaveform(new long[]{1, 2, 3}, new int[]{1, 2, 3}, 0))
                .combine()
                .getDuration());
    }

    @Test
    public void testDurationStereo_withVibratorSupportingPrimitives() {
        SparseArray<VibratorInfo> infos = new SparseArray<>(2);
        infos.put(1, new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 5)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 5)
                .build());
        infos.put(2, new VibratorInfo.Builder(/* id= */ 2)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 10)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1)
                .build());

        // Use specific vibrator durations, then max effect duration
        assertEquals(111, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .addVibrator(2, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .combine()
                .getDuration(infos));
        assertEquals(110, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .combine()
                .getDuration(infos));
    }

    @Test
    public void testDurationStereo_withVibratorNotSupportingPrimitives() {
        SparseArray<VibratorInfo> infos = new SparseArray<>(2);
        infos.put(1, new VibratorInfo.Builder(/* id= */ 1)
                .setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL)
                .build());
        infos.put(2, new VibratorInfo.Builder(/* id= */ 2)
                .setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 10)
                .setSupportedPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1)
                .build());

        // One vibrator does not support primitives
        assertEquals(-1, CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .addVibrator(2, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .combine()
                .getDuration(infos));
        // Invalid vibrator ID
        assertEquals(-1, CombinedVibration.startParallel()
                .addVibrator(3, VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                        .compose())
                .combine()
                .getDuration(infos));
    }

    @Test
    public void testIsHapticFeedbackCandidateMono() {
        assertTrue(CombinedVibration.createParallel(
                VibrationEffect.createOneShot(1, 1)).isHapticFeedbackCandidate());
        assertTrue(CombinedVibration.createParallel(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK)).isHapticFeedbackCandidate());
        assertTrue(CombinedVibration.createParallel(
                        VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                                .compose())
                .isHapticFeedbackCandidate());
        // Too long to be classified as a haptic feedback.
        assertFalse(CombinedVibration.createParallel(
                VibrationEffect.createOneShot(10_000, 1)).isHapticFeedbackCandidate());
        // Repeating vibrations should not be classified as a haptic feedback.
        assertFalse(CombinedVibration.createParallel(
                VibrationEffect.createWaveform(new long[]{1}, new int[]{1}, 0))
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testIsHapticFeedbackCandidateStereo() {
        assertTrue(CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createOneShot(1, 1))
                .addVibrator(2, VibrationEffect.createWaveform(new long[]{6}, new int[]{1}, -1))
                .combine()
                .isHapticFeedbackCandidate());
        assertTrue(CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addVibrator(2,
                        VibrationEffect.startComposition()
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1, 100)
                                .compose())
                .combine()
                .isHapticFeedbackCandidate());
        // Repeating vibrations should not be classified as a haptic feedback.
        assertFalse(CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addVibrator(2, VibrationEffect.createWaveform(new long[]{1}, new int[]{1}, 0))
                .combine()
                .isHapticFeedbackCandidate());
    }

    @Test
    public void testHasVibratorMono_returnsTrueForAnyVibrator() {
        CombinedVibration effect = CombinedVibration.createParallel(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK));
        assertTrue(effect.hasVibrator(0));
        assertTrue(effect.hasVibrator(1));
    }

    @Test
    public void testHasVibratorStereo_returnsOnlyTheIdsSet() {
        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .combine();
        assertFalse(effect.hasVibrator(0));
        assertTrue(effect.hasVibrator(1));
        assertFalse(effect.hasVibrator(2));
    }

    @Test
    public void testSerializationMono() {
        CombinedVibration original = CombinedVibration.createParallel(VALID_EFFECT);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        CombinedVibration restored = CombinedVibration.CREATOR.createFromParcel(parcel);
        assertEquals(original, restored);
    }

    @Test
    public void testSerializationDefaultMono() {
        CombinedVibration original = CombinedVibration.createDefault(VALID_EFFECT);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        CombinedVibration restored = CombinedVibration.CREATOR.createFromParcel(parcel);
        assertEquals(original, restored);
    }

    @Test
    public void testSerializationStereo_duplicateVibratorId_throwsBadParcelableException() {
        Parcel parcel = Parcel.obtain();
        parcel.writeInt(2); // PARCEL_TOKEN_STEREO
        parcel.writeInt(2); // size
        parcel.writeInt(0); // vibratorId 0
        VALID_EFFECT.writeToParcel(parcel, 0);
        parcel.writeInt(0); // duplicate vibratorId 0
        VALID_EFFECT.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        assertThrows(BadParcelableException.class,
                () -> CombinedVibration.CREATOR.createFromParcel(parcel));
    }

    @Test
    public void testSerializationLegacyMonoWithoutBoolean() {
        Parcel parcel = Parcel.obtain();
        parcel.writeInt(1); // PARCEL_TOKEN_MONO
        VALID_EFFECT.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        CombinedVibration restored = CombinedVibration.CREATOR.createFromParcel(parcel);
        assertTrue(restored instanceof CombinedVibration.Mono);
        CombinedVibration.Mono mono = (CombinedVibration.Mono) restored;
        assertFalse(mono.isDefaultVibratorTarget());
        assertEquals(VALID_EFFECT, mono.getEffect());
    }

    @Test
    public void testSerializationStereo() {
        CombinedVibration original = CombinedVibration.startParallel()
                .addVibrator(0, VibrationEffect.get(VibrationEffect.EFFECT_CLICK))
                .addVibrator(1, VibrationEffect.createOneShot(10, 255))
                .combine();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        CombinedVibration restored = CombinedVibration.CREATOR.createFromParcel(parcel);
        assertEquals(original, restored);
    }

  @Test
    public void testHasVendorEffects() {
        assertFalse(CombinedVibration.createDefault(
                VibrationEffect.get(VibrationEffect.EFFECT_CLICK)).hasVendorEffects());

        PersistableBundle vendorData = new PersistableBundle();
        vendorData.putString("String", "test");
        assertTrue(CombinedVibration.startParallel()
                .addVibrator(1, new VibrationEffect.VendorEffect(
                        /* vendorData = */ vendorData,
                        /* effectStrength= */ 1,
                        /* scale = */ 1,
                        /* adaptiveScale = */ 1))
                .combine()
                .hasVendorEffects());
    }
}
