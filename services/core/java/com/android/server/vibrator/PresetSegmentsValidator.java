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

import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.os.vibrator.Flags;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.VibrationEffectSegment;

import java.util.List;

/**
 * Validates preset segments to ensure they are compatible with the device's capabilities.
 *
 * <p>The segments will be considered invalid if one of the presets is not supported.
 */
final class PresetSegmentsValidator implements VibrationSegmentsValidator {

    @Override
    public boolean hasValidSegments(VibratorInfo info, List<VibrationEffectSegment> segments) {
        if (!Flags.compositionApi()) {
            return true;
        }
        int segmentCount = segments.size();
        for (int i = 0; i < segmentCount; i++) {
            if (!(segments.get(i) instanceof PresetSegment preset)) {
                continue;
            }
            if (VibrationEffect.Preset.isPrimitive(preset.getPresetId())) {
                if (!info.isPrimitiveSupported(preset.getPresetId())) {
                    return false;
                }
            } else {
                return false;
            }
        }
        return true;
    }
}
