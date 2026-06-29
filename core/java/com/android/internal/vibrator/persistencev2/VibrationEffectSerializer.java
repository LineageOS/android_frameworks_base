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

package com.android.internal.vibrator.persistencev2;

import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_AMPLITUDE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_AMPLITUDE_SCALE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_BEATS_PER_SECOND;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_DURATION_MILLIS;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_FREQUENCY_HZ;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_INITIAL_FREQUENCY;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_INITIAL_SHARPNESS;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_INTENSITY;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_PRESET_ENUM;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_REPETITIONS;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_SCALE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_SHARPNESS;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_START_TIME_MILLIS;
import static com.android.internal.vibrator.persistencev2.XmlConstants.ATTRIBUTE_VERSION;
import static com.android.internal.vibrator.persistencev2.XmlConstants.NAMESPACE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.REPETITIONS_INFINITE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_ADVANCED_ENVELOPE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_BASIC_ENVELOPE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_BEATING_ENVELOPE;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_CONTROL_POINT;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_EVENT;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_HAPTIC_EFFECT;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_HAPTIC_PATTERN;
import static com.android.internal.vibrator.persistencev2.XmlConstants.TAG_PRESET;

import android.annotation.NonNull;
import android.os.VibrationEffect;
import android.os.vibrator.BasicPwleSegment;
import android.os.vibrator.BeatingSegment;
import android.os.vibrator.PresetSegment;
import android.os.vibrator.PwleSegment;
import android.os.vibrator.VibrationEffectSegment;

import com.android.internal.vibrator.persistence.XmlSerializerException;
import com.android.modules.utils.TypedXmlSerializer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@android.ravenwood.annotation.RavenwoodKeepWholeClass
public class VibrationEffectSerializer {

    /**
     * Serializes a {@link VibrationEffect} into the provided XML serializer.
     */
    public static void serializeDocument(
            @NonNull TypedXmlSerializer serializer, @NonNull VibrationEffect effect)
            throws XmlSerializerException, IOException {
        if (!(effect instanceof VibrationEffect.Composed)) {
            throw new XmlSerializerException("Unsupported VibrationEffect type " + effect);
        }

        serializer.startDocument(null, true);
        serializer.startTag(NAMESPACE, TAG_HAPTIC_PATTERN);
        serializer.attribute(NAMESPACE, ATTRIBUTE_VERSION, "2.0");

        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        int repeatIndex = composed.getRepeatIndex();

        if (repeatIndex >= 0) {
            List<VibrationEffectSegment> allSegments = composed.getSegments();
            long repeatStartOffset = allSegments.get(repeatIndex).getStartTimeMillis();

            if (repeatIndex > 0) {
                // Serialize preamble
                VibrationEffect.Composed preamble = new VibrationEffect.Composed(
                        allSegments.subList(0, repeatIndex), -1);
                int preambleDuration = (int) repeatStartOffset;
                serializeHapticEffect(serializer, preamble, 1, preambleDuration);
            }

            // Serialize repeating, shifting segments so they are relative to the repeat start
            List<VibrationEffectSegment> repeatingSegments =
                    allSegments.subList(repeatIndex, allSegments.size());
            ArrayList<VibrationEffectSegment> normalizedSegments =
                    new ArrayList<>(repeatingSegments.size());
            for (VibrationEffectSegment segment : repeatingSegments) {
                long segmentStartTime = segment.getStartTimeMillis();
                if (segmentStartTime >= 0) {
                    normalizedSegments.add(
                            segment.applyStartTime(segmentStartTime - repeatStartOffset));
                } else {
                    normalizedSegments.add(segment);
                }
            }
            VibrationEffect repeating = new VibrationEffect.Composed(normalizedSegments, -1);
            int durationMillis = -1;
            if (composed.getRepeatingDurationMillis() > 0) {
                durationMillis = (int) composed.getRepeatingDurationMillis();
            }
            serializeHapticEffect(serializer, repeating, REPETITIONS_INFINITE, durationMillis);
        } else {
            serializeHapticEffect(serializer, effect, 1, -1);
        }

        serializer.endTag(NAMESPACE, TAG_HAPTIC_PATTERN);
        serializer.endDocument();
    }

    private static void serializeHapticEffect(
            TypedXmlSerializer serializer, VibrationEffect effect,
            int repetitions, int durationMillis)
            throws XmlSerializerException, IOException {
        if (!(effect instanceof VibrationEffect.Composed)) {
            throw new XmlSerializerException("Unsupported VibrationEffect type " + effect);
        }

        serializer.startTag(NAMESPACE, TAG_HAPTIC_EFFECT);

        if (repetitions != 1) {
            serializer.attributeInt(NAMESPACE, ATTRIBUTE_REPETITIONS, repetitions);
        }
        if (durationMillis >= 0) {
            serializer.attributeInt(NAMESPACE, ATTRIBUTE_DURATION_MILLIS, durationMillis);
        }

        List<VibrationEffect.Event> events;
        try {
            events = effect.getEvents();
        } catch (UnsupportedOperationException | IllegalStateException e) {
            throw new XmlSerializerException("Failed to get events from effect: " + e.getMessage());
        }

        for (VibrationEffect.Event event : events) {
            serializeEvent(serializer, event);
        }

        serializer.endTag(NAMESPACE, TAG_HAPTIC_EFFECT);
    }

    private static void serializeEvent(
            TypedXmlSerializer serializer, VibrationEffect.Event event)
            throws XmlSerializerException, IOException {
        VibrationEffect effect = event.getEffect();
        if (!(effect instanceof VibrationEffect.Composed)) {
            throw new XmlSerializerException("Unsupported Event VibrationEffect type " + effect);
        }

        serializer.startTag(NAMESPACE, TAG_EVENT);
        serializer.attributeInt(NAMESPACE, ATTRIBUTE_START_TIME_MILLIS,
                (int) event.getStartTimeMillis());

        VibrationEffect.Composed composed = (VibrationEffect.Composed) effect;
        List<VibrationEffectSegment> segments = composed.getSegments();
        if (segments.isEmpty()) {
            throw new XmlSerializerException("Empty Event segments");
        }

        VibrationEffectSegment firstSegment = segments.get(0);
        if (firstSegment instanceof BasicPwleSegment) {
            serializeBasicEnvelope(serializer, segments);
        } else if (firstSegment instanceof PwleSegment) {
            serializeAdvancedEnvelope(serializer, segments);
        } else if (firstSegment instanceof BeatingSegment) {
            serializeBeatingEnvelope(serializer, segments);
        } else if (firstSegment instanceof PresetSegment) {
            if (segments.size() > 1) {
                throw new XmlSerializerException("Multiple segments found for Preset event");
            }
            serializePreset(serializer, (PresetSegment) firstSegment);
        } else {
            throw new XmlSerializerException("Unsupported segment type " + firstSegment);
        }

        serializer.endTag(NAMESPACE, TAG_EVENT);
    }

    private static void serializeBasicEnvelope(
            TypedXmlSerializer serializer, List<VibrationEffectSegment> segments)
            throws XmlSerializerException, IOException {
        serializer.startTag(NAMESPACE, TAG_BASIC_ENVELOPE);

        BasicPwleSegment first = (BasicPwleSegment) segments.get(0);
        if (first.getStartSharpness() != first.getEndSharpness()) {
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_INITIAL_SHARPNESS,
                    first.getStartSharpness());
        }

        for (VibrationEffectSegment segment : segments) {
            if (!(segment instanceof BasicPwleSegment)) {
                throw new XmlSerializerException("Mixed segment types in BasicEnvelope");
            }
            BasicPwleSegment basic = (BasicPwleSegment) segment;
            serializer.startTag(NAMESPACE, TAG_CONTROL_POINT);
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_INTENSITY, basic.getEndIntensity());
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_SHARPNESS, basic.getEndSharpness());
            serializer.attributeInt(NAMESPACE, ATTRIBUTE_DURATION_MILLIS,
                    (int) basic.getDuration());
            serializer.endTag(NAMESPACE, TAG_CONTROL_POINT);
        }

        serializer.endTag(NAMESPACE, TAG_BASIC_ENVELOPE);
    }

    private static void serializeAdvancedEnvelope(
            TypedXmlSerializer serializer, List<VibrationEffectSegment> segments)
            throws XmlSerializerException, IOException {
        serializer.startTag(NAMESPACE, TAG_ADVANCED_ENVELOPE);

        PwleSegment first = (PwleSegment) segments.get(0);
        if (first.getStartFrequencyHz() != first.getEndFrequencyHz()) {
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_INITIAL_FREQUENCY,
                    first.getStartFrequencyHz());
        }

        for (VibrationEffectSegment segment : segments) {
            if (!(segment instanceof PwleSegment)) {
                throw new XmlSerializerException("Mixed segment types in AdvancedEnvelope");
            }
            PwleSegment advanced = (PwleSegment) segment;
            serializer.startTag(NAMESPACE, TAG_CONTROL_POINT);
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_AMPLITUDE, advanced.getEndAmplitude());
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_FREQUENCY_HZ,
                    advanced.getEndFrequencyHz());
            serializer.attributeInt(NAMESPACE, ATTRIBUTE_DURATION_MILLIS,
                    (int) advanced.getDuration());
            serializer.endTag(NAMESPACE, TAG_CONTROL_POINT);
        }

        serializer.endTag(NAMESPACE, TAG_ADVANCED_ENVELOPE);
    }

    private static void serializeBeatingEnvelope(
            TypedXmlSerializer serializer, List<VibrationEffectSegment> segments)
            throws XmlSerializerException, IOException {
        serializer.startTag(NAMESPACE, TAG_BEATING_ENVELOPE);

        BeatingSegment first = (BeatingSegment) segments.get(0);
        if (Float.isNaN(first.getSharpness()) || Float.isNaN(first.getBeatsPerSecond())) {
            throw new XmlSerializerException("NaN values are not supported for BeatingEnvelope");
        }

        serializer.attributeFloat(NAMESPACE, ATTRIBUTE_SHARPNESS, first.getSharpness());
        serializer.attributeFloat(NAMESPACE, ATTRIBUTE_BEATS_PER_SECOND, first.getBeatsPerSecond());

        for (VibrationEffectSegment segment : segments) {
            if (!(segment instanceof BeatingSegment)) {
                throw new XmlSerializerException("Mixed segment types in BeatingEnvelope");
            }
            BeatingSegment beating = (BeatingSegment) segment;
            serializer.startTag(NAMESPACE, TAG_CONTROL_POINT);
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_AMPLITUDE_SCALE,
                    beating.getEndAmplitudeScale());
            serializer.attributeInt(NAMESPACE, ATTRIBUTE_DURATION_MILLIS,
                    (int) beating.getDuration());
            serializer.endTag(NAMESPACE, TAG_CONTROL_POINT);
        }

        serializer.endTag(NAMESPACE, TAG_BEATING_ENVELOPE);
    }

    private static void serializePreset(
            TypedXmlSerializer serializer, PresetSegment preset)
            throws XmlSerializerException, IOException {
        serializer.startTag(NAMESPACE, TAG_PRESET);

        if (preset.getScale() != 1.0f) {
            serializer.attributeFloat(NAMESPACE, ATTRIBUTE_SCALE, preset.getScale());
        }

        XmlConstants.PresetEnum presetEnum =
                XmlConstants.PresetEnum.findById(preset.getPresetId());
        if (presetEnum == null) {
            throw new XmlSerializerException("Unsupported Preset ID " + preset.getPresetId());
        }

        serializer.attribute(NAMESPACE, ATTRIBUTE_PRESET_ENUM, presetEnum.name());
        serializer.endTag(NAMESPACE, TAG_PRESET);
    }
}
