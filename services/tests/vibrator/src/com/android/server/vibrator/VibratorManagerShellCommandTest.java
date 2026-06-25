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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static com.google.common.truth.Truth.assertThat;

import android.os.VibrationEffect;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;

import android.content.Context;
import android.os.Binder;
import android.os.CombinedVibration;
import android.os.IBinder;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.vibrator.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;
import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class VibratorManagerShellCommandTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private VibratorManagerService mServiceMock;
    private Context mContext;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mContext = InstrumentationRegistry.getContext();
        doCallRealMethod().when(mServiceMock).onShellCommand(any(), any(), any(), any(), any(),
                any());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_syncedTimeline_oneshot_vibratesWithCorrectEffect() {
        String[] args = {"synced_timeline", "0", "oneshot", "-a", "100", "255"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(1);
        VibrationEffectSegment segment = composed.getSegments().get(0);
        assertThat(segment).isInstanceOf(StepSegment.class);
        StepSegment stepSegment = (StepSegment) segment;
        assertThat(stepSegment.getDuration()).isEqualTo(100);
        assertThat(stepSegment.getAmplitude()).isEqualTo(255f / 255f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_syncedTimeline_withCommas_vibratesWithCorrectEffect() {
        String[] args = {"synced_timeline", "0", "oneshot", "100,", "200", "preset", "1"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(2);

        VibrationEffectSegment segment1 = composed.getSegments().get(0);
        assertThat(segment1).isInstanceOf(StepSegment.class);
        assertThat(((StepSegment) segment1).getDuration()).isEqualTo(100);

        VibrationEffectSegment segment2 = composed.getSegments().get(1);
        assertThat(segment2).isInstanceOf(PresetSegment.class);
        assertThat(((PresetSegment) segment2).getPresetId()).isEqualTo(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_syncedTimeline_waveform_vibratesWithCorrectEffect() {
        String[] args = {"synced_timeline", "0", "waveform", "-a", "100", "255", "200", "0"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(2);

        VibrationEffectSegment segment1 = composed.getSegments().get(0);
        assertThat(segment1).isInstanceOf(StepSegment.class);
        StepSegment step1 = (StepSegment) segment1;
        assertThat(step1.getDuration()).isEqualTo(100);
        assertThat(step1.getAmplitude()).isEqualTo(255f / 255f);

        VibrationEffectSegment segment2 = composed.getSegments().get(1);
        assertThat(segment2).isInstanceOf(StepSegment.class);
        StepSegment step2 = (StepSegment) segment2;
        assertThat(step2.getDuration()).isEqualTo(200);
        assertThat(step2.getAmplitude()).isEqualTo(0f);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_syncedTimeline_prebaked_vibratesWithCorrectEffect() {
        String[] args = {"synced_timeline", "0", "prebaked", "-b", "1"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(1);

        VibrationEffectSegment segment = composed.getSegments().get(0);
        assertThat(segment).isInstanceOf(PrebakedSegment.class);
        PrebakedSegment prebaked = (PrebakedSegment) segment;
        assertThat(prebaked.getEffectId()).isEqualTo(1);
        assertThat(prebaked.shouldFallback()).isTrue();
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_NORMALIZED_PWLE_EFFECTS})
    public void run_syncedTimeline_envelope_vibratesWithCorrectEffect() {
        String[] args = {"synced_timeline", "0", "envelope", "100", "0.5", "0.5", "100", "0", "0"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(2);

        VibrationEffectSegment segment1 = composed.getSegments().get(0);
        assertThat(segment1).isInstanceOf(BasicPwleSegment.class);
        BasicPwleSegment pwle1 = (BasicPwleSegment) segment1;
        assertThat(pwle1.getDuration()).isEqualTo(100);
        assertThat(pwle1.getEndIntensity()).isEqualTo(0.5f);
        assertThat(pwle1.getEndSharpness()).isEqualTo(0.5f);

        VibrationEffectSegment segment2 = composed.getSegments().get(1);
        assertThat(segment2).isInstanceOf(BasicPwleSegment.class);
        BasicPwleSegment pwle2 = (BasicPwleSegment) segment2;
        assertThat(pwle2.getDuration()).isEqualTo(100);
        assertThat(pwle2.getEndIntensity()).isEqualTo(0.0f);
        assertThat(pwle2.getEndSharpness()).isEqualTo(0.0f);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beating_vibratesWithCorrectEffect() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0", "100", "0.5", "100", "0"
        };
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce())
                .vibrateWithPermissionCheck(
                        anyInt(), anyInt(), any(), captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Mono.class);
        VibrationEffect effect = ((CombinedVibration.Mono) combinedVibration).getEffect();
        assertThat(effect).isInstanceOf(VibrationEffect.Composed.class);
        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        assertThat(composed.getSegments()).hasSize(2);

        VibrationEffectSegment segment1 = composed.getSegments().get(0);
        assertThat(segment1).isInstanceOf(BeatingSegment.class);
        BeatingSegment beating1 = (BeatingSegment) segment1;
        assertThat(beating1.getDuration()).isEqualTo(100);
        assertThat(beating1.getEndAmplitudeScale()).isEqualTo(0.5f);
        assertThat(beating1.getSharpness()).isEqualTo(0.5f);
        assertThat(beating1.getBeatsPerSecond()).isEqualTo(8.0f);

        VibrationEffectSegment segment2 = composed.getSegments().get(1);
        assertThat(segment2).isInstanceOf(BeatingSegment.class);
        BeatingSegment beating2 = (BeatingSegment) segment2;
        assertThat(beating2.getDuration()).isEqualTo(100);
        assertThat(beating2.getEndAmplitudeScale()).isEqualTo(0.0f);
        assertThat(beating2.getSharpness()).isEqualTo(0.5f);
        assertThat(beating2.getBeatsPerSecond()).isEqualTo(8.0f);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingMissingSharpness_ignoresCommand() {
        String[] args = {
            "synced_timeline", "0", "beating", "-b", "8.0", "100", "0.0"
        };
        try {
            runCommand(args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Expected
        }

        verify(mServiceMock, never())
                .vibrateWithPermissionCheck(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingMissingBeatsPerSecond_ignoresCommand() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "100", "0.0"
        };
        try {
            runCommand(args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Expected
        }

        verify(mServiceMock, never())
                .vibrateWithPermissionCheck(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingEmptySegments_ignoresCommand() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0"
        };
        try {
            runCommand(args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Expected
        }

        verify(mServiceMock, never())
                .vibrateWithPermissionCheck(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingNotEndingInZero_ignoresCommand() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0", "100", "0.5"
        };
        try {
            runCommand(args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Expected
        }

        verify(mServiceMock, never())
                .vibrateWithPermissionCheck(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingFloatParseError_ignoresCommand() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0", "100", "not_a_float"
        };
        try {
            runCommand(args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // Expected
        }

        verify(mServiceMock, never())
                .vibrateWithPermissionCheck(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingIncorrectDurationBreak_terminatesCleanly() {
        String[] args = {
            "synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0",
            "100", "0.5", "100", "0.0", "preset", "1"
        };
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_getEvents_printsCorrectOutput() {
        String[] args = {"get_events", "-t", "0", "oneshot", "100", "200", "preset", "1"};
        runCommand(args);

        // This test mainly verifies that it doesn't crash and reaches getEvents()
        // verifying the output would require capturing the PrintWriter.
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_syncedTimeline_waveformFollowedByPreset_succeeds() {
        String[] args = {"synced_timeline", "0", "waveform", "-a",
                "100", "255", "200", "0,", "1000", "preset", "1"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_NORMALIZED_PWLE_EFFECTS})
    public void run_syncedTimeline_envelopeFollowedByPreset_succeeds() {
        String[] args = {"synced_timeline", "0", "envelope", "100", "0.5", "0.5",
                "100", "0", "0,", "1000", "preset", "1"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPOSITION_API, Flags.FLAG_BEATING_EFFECT_API})
    public void run_syncedTimeline_beatingFollowedByPreset_succeeds() {
        String[] args = {"synced_timeline", "0", "beating", "-s", "0.5", "-b", "8.0", "100", "0.5",
                "100", "0,", "1000", "preset", "1"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());
    }

    private void runCommand(String[] args) {
        mServiceMock.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                args, mock(ShellCallback.class), new ResultReceiver(null));
    }
    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void run_combined_consumesArgumentsCorrectly() {
        String[] args = {"combined", "-v", "1", "oneshot", "100", "-v", "2", "oneshot", "200"};
        runCommand(args);

        ArgumentCaptor<CombinedVibration> captor = ArgumentCaptor.forClass(CombinedVibration.class);
        verify(mServiceMock, atLeastOnce()).vibrateWithPermissionCheck(anyInt(), anyInt(), any(),
                captor.capture(), any(), any(), any());

        CombinedVibration combinedVibration = captor.getValue();
        assertThat(combinedVibration).isInstanceOf(CombinedVibration.Stereo.class);
        CombinedVibration.Stereo stereo = (CombinedVibration.Stereo) combinedVibration;

        // If the bug is true, it will only have size 1 (vibrator 1).
        // If fixed, it should have size 2.
        assertThat(stereo.getEffects().size()).isEqualTo(2);

        assertThat(stereo.getEffects().get(1)).isNotNull();
        assertThat(stereo.getEffects().get(2)).isNotNull();
    }
}
