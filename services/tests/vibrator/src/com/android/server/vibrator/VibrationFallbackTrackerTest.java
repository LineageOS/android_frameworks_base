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

import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationEffectSegment;

import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

public class VibrationFallbackTrackerTest {

    private String getRepresentativeType(List<VibrationEffectSegment> segments, int repeatIndex)
            throws Exception {
        Class<?> stateClass =
                Class.forName("com.android.server.vibrator.VibrationFallbackTracker$RecordedState");
        Constructor<?> constructor = stateClass.getDeclaredConstructor(List.class, int.class);
        constructor.setAccessible(true);
        Object state = constructor.newInstance(segments, repeatIndex);
        Method getType = stateClass.getDeclaredMethod("getRepresentativeType");
        getType.setAccessible(true);
        return (String) getType.invoke(state);
    }

    @Test
    public void testRecordedState_BeatingSegment_returnsBeating() throws Exception {
        List<VibrationEffectSegment> segments =
                Arrays.asList(new BeatingSegment(0f, 1f, 10, 0.5f, 0.5f, 0));
        assertThat(getRepresentativeType(segments, -1)).isEqualTo("Beating");
    }

    @Test
    public void testRecordedState_PwleSegment_returnsPWLE() throws Exception {
        List<VibrationEffectSegment> segments =
                Arrays.asList(new BasicPwleSegment(0f, 1f, 0f, 1f, 50, 0));
        assertThat(getRepresentativeType(segments, -1)).isEqualTo("PWLE");
    }

    @Test
    public void testRecordedState_StepSegment_returnsWaveform() throws Exception {
        List<VibrationEffectSegment> segments = Arrays.asList(new StepSegment(0.5f, 50, 0));
        assertThat(getRepresentativeType(segments, -1)).isEqualTo("Waveform");
    }
}
