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

import static android.os.VibrationEffect.Composition.PRIMITIVE_CLICK;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.Arrays;
import java.util.List;

@RunWith(MockitoJUnitRunner.class)
public class PresetSegmentsValidatorTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private VibratorInfo mVibratorInfoMock;

    private PresetSegmentsValidator mValidator;

    @Before
    public void setUp() {
        mValidator = new PresetSegmentsValidator();
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_flagDisabled_returnsTrue() {
        when(mVibratorInfoMock.isPrimitiveSupported(anyInt())).thenReturn(false);

        List<VibrationEffectSegment> segments = Arrays.asList(
                new PresetSegment(PRIMITIVE_CLICK, 1.0f, 0));

        assertTrue(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_emptySegments_returnsTrue() {
        List<VibrationEffectSegment> segments = Arrays.asList();

        assertTrue(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_nonPresetSegments_returnsTrue() {
        List<VibrationEffectSegment> segments = Arrays.asList(
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false, 0));

        assertTrue(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_supportedPrimitive_returnsTrue() {
        when(mVibratorInfoMock.isPrimitiveSupported(PRIMITIVE_CLICK)).thenReturn(true);

        List<VibrationEffectSegment> segments = Arrays.asList(
                new PresetSegment(PRIMITIVE_CLICK, 1.0f, 0));

        assertTrue(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_unsupportedPrimitive_returnsFalse() {
        when(mVibratorInfoMock.isPrimitiveSupported(PRIMITIVE_CLICK)).thenReturn(false);

        List<VibrationEffectSegment> segments = Arrays.asList(
                new PresetSegment(PRIMITIVE_CLICK, 1.0f, 0));

        assertFalse(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_nonPrimitivePreset_returnsFalse() {
        // Preset id that is not a primitive
        int nonPrimitivePresetId = -1;
        List<VibrationEffectSegment> segments = Arrays.asList(
                new PresetSegment(nonPrimitivePresetId, 1.0f, 0));

        assertFalse(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_mixedSegmentsWithUnsupportedPreset_returnsFalse() {
        when(mVibratorInfoMock.isPrimitiveSupported(PRIMITIVE_CLICK)).thenReturn(false);

        List<VibrationEffectSegment> segments = Arrays.asList(
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false, 0),
                new PresetSegment(PRIMITIVE_CLICK, 1.0f, 0));

        assertFalse(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void hasValidSegments_mixedSegmentsWithSupportedPreset_returnsTrue() {
        when(mVibratorInfoMock.isPrimitiveSupported(PRIMITIVE_CLICK)).thenReturn(true);

        List<VibrationEffectSegment> segments = Arrays.asList(
                new PrebakedSegment(VibrationEffect.EFFECT_CLICK, false, 0),
                new PresetSegment(PRIMITIVE_CLICK, 1.0f, 0));

        assertTrue(mValidator.hasValidSegments(mVibratorInfoMock, segments));
    }
}
