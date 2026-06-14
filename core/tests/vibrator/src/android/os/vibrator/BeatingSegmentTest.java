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

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertEquals;

import static org.testng.Assert.assertThrows;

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
public class BeatingSegmentTest {
    private static final float TEST_RESONANT_FREQUENCY = 150;
    private static final float[] TEST_FREQUENCIES = new float[]{50, 100, 150, 200};
    private static final float[] TEST_AMPLITUDES = new float[]{0.1f, 0.5f, 1f, 0.8f};
    private static final VibratorInfo.FrequencyProfile TEST_FREQUENCY_PROFILE =
            new VibratorInfo.FrequencyProfile(
                    TEST_RESONANT_FREQUENCY, TEST_FREQUENCIES, TEST_AMPLITUDES);

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testCreation() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f);
        assertThat(segment.getStartAmplitudeScale()).isEqualTo(0.1f);
        assertThat(segment.getEndAmplitudeScale()).isEqualTo(0.2f);
        assertThat(segment.getDuration()).isEqualTo(10);
        assertThat(segment.getBeatsPerSecond()).isEqualTo(5f);
        assertThat(segment.getSharpness()).isEqualTo(0.8f);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testValidate() {
        new BeatingSegment(0, 1, 10, 5f, 0.8f).validate();
        assertThrows(
                IllegalArgumentException.class,
                () -> new BeatingSegment(-0.1f, 1, 10, 5f, 0.8f).validate());
        assertThrows(
                IllegalArgumentException.class,
                () -> new BeatingSegment(0, 1.1f, 10, 5f, 0.8f).validate());
        assertThrows(
                IllegalArgumentException.class,
                () -> new BeatingSegment(0, 1, -1, 5f, 0.8f).validate());
        assertThrows(
                IllegalArgumentException.class,
                () -> new BeatingSegment(0, 1, 10, -5f, 0.8f).validate());
        assertThrows(
                IllegalArgumentException.class,
                () -> new BeatingSegment(0, 1, 10, 5f, 1.1f).validate());
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testGetDuration() {
        BeatingSegment segment = new BeatingSegment(0, 1, 10, 5f, 0.8f);
        assertThat(segment.getDuration()).isEqualTo(10);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testSerialization() {
        BeatingSegment original = new BeatingSegment(0.1f, 0.9f, 20, 10f, 0.5f);
        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        // Creator requires the parcel token to be read first.
        assertThat(parcel.readInt()).isEqualTo(VibrationEffectSegment.PARCEL_TOKEN_BEATING);
        parcel.setDataPosition(0);
        assertEquals(original, BeatingSegment.CREATOR.createFromParcel(parcel));
        parcel.setDataPosition(0);
        assertEquals(original, VibrationEffectSegment.CREATOR.createFromParcel(parcel));
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testAreVibrationFeaturesSupported() {
        VibratorInfo infoWithPwle =
                new VibratorInfo.Builder(0)
                        .setCapabilities(
                                IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2
                                        | IVibrator.CAP_FREQUENCY_CONTROL
                                        | IVibrator.CAP_GET_RESONANT_FREQUENCY)
                        .setFrequencyProfile(TEST_FREQUENCY_PROFILE)
                        .build();
        VibratorInfo infoWithoutPwle = new VibratorInfo.Builder(0).build();
        BeatingSegment segment = new BeatingSegment(0, 1, 10, 5f, 0.8f);
        assertThat(segment.areVibrationFeaturesSupported(infoWithPwle)).isTrue();
        assertThat(segment.areVibrationFeaturesSupported(infoWithoutPwle)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testScale() {
        BeatingSegment segment = new BeatingSegment(0.2f, 0.8f, 20, 5f, 0.8f);
        assertThat(segment.scale(0.5f)).isEqualTo(new BeatingSegment(0.1f, 0.4f, 20, 5f, 0.8f));
        assertThat(segment.applyAdaptiveScale(1f)).isSameInstanceAs(segment);
        assertThat(segment.applyAdaptiveScale(0.5f))
                .isEqualTo(new BeatingSegment(0.1f, 0.4f, 20, 5f, 0.8f));
        assertThat(segment.applyAdaptiveScale(1.5f)) // Should constrain to 1.0
                .isEqualTo(new BeatingSegment(0.3f, 1f, 20, 5f, 0.8f));
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testResolve() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f);
        assertThat(segment.resolve(100)).isSameInstanceAs(segment);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testApplyEffectStrength() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f);
        assertThat(segment.applyEffectStrength(VibrationEffect.EFFECT_STRENGTH_STRONG))
                .isSameInstanceAs(segment);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testToString() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f);
        String str = segment.toString();
        assertThat(str).contains("0.1");
        assertThat(str).contains("0.2");
        assertThat(str).contains("10");
        assertThat(str).contains("5.0");
        assertThat(str).contains("0.8");
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testEquals() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f, 200);
        assertThat(segment).isEqualTo(new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f, 200));
        assertThat(segment).isNotEqualTo(new BeatingSegment(0.2f, 0.2f, 10, 5f, 0.8f, 200));
        assertThat(segment).isNotEqualTo(new BeatingSegment(0.1f, 0.3f, 10, 5f, 0.8f, 200));
        assertThat(segment).isNotEqualTo(new BeatingSegment(0.1f, 0.2f, 20, 5f, 0.8f, 200));
        assertThat(segment).isNotEqualTo(new BeatingSegment(0.1f, 0.2f, 10, 6f, 0.8f, 200));
        assertThat(segment).isNotEqualTo(new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.9f, 200));
        assertThat(segment.applyStartTime(100)).isNotEqualTo(segment);
    }

    @Test
    @EnableFlags(Flags.FLAG_BEATING_EFFECT_API)
    public void testApplyStartTime() {
        BeatingSegment segment = new BeatingSegment(0.1f, 0.2f, 10, 5f, 0.8f);
        assertThat(segment.getStartTimeMillis()).isEqualTo(-1);
        BeatingSegment newSegment = segment.applyStartTime(100);
        assertThat(newSegment).isNotSameInstanceAs(segment);
        assertThat(newSegment.getStartTimeMillis()).isEqualTo(100);
        assertThat(newSegment.getDuration()).isEqualTo(10);
    }
}
