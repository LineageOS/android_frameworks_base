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

import com.android.internal.vibrator.persistence.XmlParserException;
import com.android.internal.vibrator.persistence.XmlReader;
import com.android.internal.vibrator.persistence.XmlValidator;
import com.android.modules.utils.TypedXmlPullParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@android.ravenwood.annotation.RavenwoodKeepWholeClass
public class VibrationEffectXmlParser {

    /**
     * Parses the current XML document into a {@link VibrationEffect}.
     */
    @NonNull
    public static VibrationEffect parseDocument(
            @NonNull TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlReader.readDocumentStartTag(parser, TAG_HAPTIC_PATTERN);
        VibrationEffect effect = parseTag(parser);
        XmlReader.readDocumentEndTag(parser);
        return effect;
    }

    /**
     * Parses the XML tag of a hapticPattern element into a {@link VibrationEffect}.
     */
    @NonNull
    public static VibrationEffect parseTag(
            @NonNull TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        if (!android.os.vibrator.Flags.compositionApi()) {
            throw new XmlParserException("Composition APIs are not supported");
        }
        XmlValidator.checkTagHasNoUnexpectedAttributes(parser, ATTRIBUTE_VERSION);

        String version = parser.getAttributeValue(NAMESPACE, ATTRIBUTE_VERSION);
        if (version == null) {
            throw new XmlParserException("Missing version attribute");
        }
        if (!"2.0".equals(version)) {
            throw new XmlParserException("Unsupported version: " + version);
        }

        List<HapticEffectData> hapticEffects = new ArrayList<>();
        int depth = parser.getDepth();
        while (XmlReader.readNextTagWithin(parser, depth)) {
            if (TAG_HAPTIC_EFFECT.equals(parser.getName())) {
                hapticEffects.add(parseHapticEffect(parser));
            } else {
                throw new XmlParserException("Unexpected tag " + parser.getName());
            }
        }

        if (hapticEffects.isEmpty()) {
            throw new XmlParserException("Missing " + TAG_HAPTIC_EFFECT + " tag");
        }

        if (hapticEffects.size() == 1) {
            HapticEffectData data = hapticEffects.get(0);
            if (data.repetitions == 1) {
                return data.effect;
            } else if (data.repetitions == REPETITIONS_INFINITE) {
                int duration = getDurationMillis(data);
                if (duration <= 0) {
                    throw new XmlParserException(
                            "Unable to determine duration for repeating " + TAG_HAPTIC_EFFECT);
                }
                return new VibrationEffect.Builder()
                        .setRepeatingEffect(0, data.effect, duration)
                        .build();
            } else {
                throw new XmlParserException(
                        "Unsupported repetitions: " + data.repetitions
                                + " in " + TAG_HAPTIC_EFFECT);
            }
        } else if (hapticEffects.size() == 2) {
            HapticEffectData preamble = hapticEffects.get(0);
            HapticEffectData repeating = hapticEffects.get(1);

            if (preamble.repetitions != 1) {
                throw new XmlParserException(
                        "Unsupported repetitions: " + preamble.repetitions
                                + " in preamble " + TAG_HAPTIC_EFFECT);
            }
            if (repeating.repetitions != REPETITIONS_INFINITE) {
                throw new XmlParserException(
                        "Unsupported repetitions: " + repeating.repetitions
                                + " in repeating " + TAG_HAPTIC_EFFECT);
            }

            int preambleDuration = getDurationMillis(preamble);
            int repeatingDuration = getDurationMillis(repeating);

            if (preambleDuration < 0) {
                throw new XmlParserException(
                        "Unable to determine duration for preamble " + TAG_HAPTIC_EFFECT);
            }
            if (repeatingDuration <= 0) {
                throw new XmlParserException(
                        "Unable to determine duration for repeating " + TAG_HAPTIC_EFFECT);
            }

            return new VibrationEffect.Builder()
                    .addEvents(0, preamble.effect.getEvents())
                    .setRepeatingEffect(preambleDuration, repeating.effect, repeatingDuration)
                    .build();
        } else {
            throw new XmlParserException(
                    "Multiple " + TAG_HAPTIC_EFFECT + " tags are not supported "
                            + "unless it's a preamble and a repeating effect");
        }
    }

    private static final class HapticEffectData {
        final VibrationEffect effect;
        final int repetitions;
        final int durationMillis;

        HapticEffectData(VibrationEffect effect, int repetitions, int durationMillis) {
            this.effect = effect;
            this.repetitions = repetitions;
            this.durationMillis = durationMillis;
        }
    }

    private static int getDurationMillis(HapticEffectData data) {
        if (data.durationMillis >= 0) {
            return data.durationMillis;
        }
        if (data.effect instanceof VibrationEffect.Composed composed) {
            return (int) composed.getEstimatedDuration();
        }
        return (int) data.effect.getDuration();
    }

    private static HapticEffectData parseHapticEffect(TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_HAPTIC_EFFECT);
        XmlValidator.checkTagHasNoUnexpectedAttributes(
                parser, ATTRIBUTE_REPETITIONS, ATTRIBUTE_DURATION_MILLIS);

        int repetitions = 1;
        if (parser.getAttributeIndex(NAMESPACE, ATTRIBUTE_REPETITIONS) >= 0) {
            repetitions = XmlReader.readAttributeIntInRange(
                    parser, ATTRIBUTE_REPETITIONS, REPETITIONS_INFINITE, Integer.MAX_VALUE);
        }
        int durationMillis =
                XmlReader.readAttributeIntNonNegative(parser, ATTRIBUTE_DURATION_MILLIS, -1);

        int depth = parser.getDepth();
        VibrationEffect.Builder builder = new VibrationEffect.Builder();

        while (XmlReader.readNextTagWithin(parser, depth)) {
            if (TAG_EVENT.equals(parser.getName())) {
                parseEvent(parser, builder);
            } else {
                throw new XmlParserException(
                        "Unexpected tag " + parser.getName() + " in " + TAG_HAPTIC_EFFECT);
            }
        }

        XmlReader.readEndTag(parser, TAG_HAPTIC_EFFECT, depth);

        return new HapticEffectData(builder.build(), repetitions, durationMillis);
    }

    private static void parseEvent(
            TypedXmlPullParser parser, VibrationEffect.Builder builder)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_EVENT);
        XmlValidator.checkTagHasNoUnexpectedAttributes(parser, ATTRIBUTE_START_TIME_MILLIS);

        int startTimeMillis =
                XmlReader.readAttributeIntNonNegative(parser, ATTRIBUTE_START_TIME_MILLIS);

        int depth = parser.getDepth();
        XmlValidator.checkParserCondition(
                XmlReader.readNextTagWithin(parser, depth), "Empty event tag");

        String tagName = parser.getName();
        switch (tagName) {
            case TAG_BASIC_ENVELOPE ->
                    builder.addEnvelope(startTimeMillis, parseBasicEnvelope(parser));
            case TAG_ADVANCED_ENVELOPE ->
                    builder.addEnvelope(startTimeMillis, parseAdvancedEnvelope(parser));
            case TAG_BEATING_ENVELOPE ->
                    builder.addEnvelope(startTimeMillis, parseBeatingEnvelope(parser));
            case TAG_PRESET ->
                    builder.addPreset(startTimeMillis, parsePreset(parser));
            default ->
                    throw new XmlParserException(
                            "Unexpected tag " + tagName + " in " + TAG_EVENT);
        }

        // Check no more tags
        XmlValidator.checkParserCondition(!XmlReader.readNextTagWithin(parser, depth),
                "Multiple elements in event tag not supported");

        XmlReader.readEndTag(parser, TAG_EVENT, depth);
    }

    private static VibrationEffect.Envelope parseBasicEnvelope(TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_BASIC_ENVELOPE);
        XmlValidator.checkTagHasNoUnexpectedAttributes(parser, ATTRIBUTE_INITIAL_SHARPNESS);

        VibrationEffect.BasicEnvelopeBuilder builder = new VibrationEffect.BasicEnvelopeBuilder();
        if (parser.getAttributeIndex(NAMESPACE, ATTRIBUTE_INITIAL_SHARPNESS) >= 0) {
            builder.setInitialSharpness(
                    XmlReader.readAttributeFloatInRange(
                            parser, ATTRIBUTE_INITIAL_SHARPNESS, 0f, 1f));
        }

        int depth = parser.getDepth();
        boolean hasControlPoints = false;
        while (XmlReader.readNextTagWithin(parser, depth)) {
            if (TAG_CONTROL_POINT.equals(parser.getName())) {
                XmlValidator.checkTagHasNoUnexpectedAttributes(
                        parser,
                        ATTRIBUTE_INTENSITY,
                        ATTRIBUTE_SHARPNESS,
                        ATTRIBUTE_DURATION_MILLIS);
                float intensity =
                        XmlReader.readAttributeFloatInRange(parser, ATTRIBUTE_INTENSITY, 0f, 1f);
                float sharpness =
                        XmlReader.readAttributeFloatInRange(parser, ATTRIBUTE_SHARPNESS, 0f, 1f);
                int durationMillis =
                        XmlReader.readAttributeIntNonNegative(parser, ATTRIBUTE_DURATION_MILLIS);
                builder.addControlPoint(intensity, sharpness, durationMillis);
                hasControlPoints = true;
                XmlReader.readEndTag(parser);
            } else {
                throw new XmlParserException(
                        "Unexpected tag " + parser.getName() + " in " + TAG_BASIC_ENVELOPE);
            }
        }

        XmlValidator.checkParserCondition(
                hasControlPoints, "BasicEnvelope must have at least one controlPoint");
        XmlReader.readEndTag(parser, TAG_BASIC_ENVELOPE, depth);
        return VibrationEffect.Envelope.create(builder);
    }

    private static VibrationEffect.Envelope parseAdvancedEnvelope(TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_ADVANCED_ENVELOPE);
        XmlValidator.checkTagHasNoUnexpectedAttributes(parser, ATTRIBUTE_INITIAL_FREQUENCY);

        VibrationEffect.WaveformEnvelopeBuilder builder =
                new VibrationEffect.WaveformEnvelopeBuilder();
        if (parser.getAttributeIndex(NAMESPACE, ATTRIBUTE_INITIAL_FREQUENCY) >= 0) {
            float initialFreq =
                    XmlReader.readAttributeFloatInRange(
                            parser, ATTRIBUTE_INITIAL_FREQUENCY, 0f, Float.MAX_VALUE);
            builder.setInitialFrequencyHz(initialFreq);
        }

        int depth = parser.getDepth();
        boolean hasControlPoints = false;
        while (XmlReader.readNextTagWithin(parser, depth)) {
            if (TAG_CONTROL_POINT.equals(parser.getName())) {
                XmlValidator.checkTagHasNoUnexpectedAttributes(
                        parser,
                        ATTRIBUTE_AMPLITUDE,
                        ATTRIBUTE_FREQUENCY_HZ,
                        ATTRIBUTE_DURATION_MILLIS);
                float amplitude =
                        XmlReader.readAttributeFloatInRange(parser, ATTRIBUTE_AMPLITUDE, 0f, 1f);
                float freq =
                        XmlReader.readAttributeFloatInRange(
                                parser, ATTRIBUTE_FREQUENCY_HZ, 0f, Float.MAX_VALUE);
                int durationMillis =
                        XmlReader.readAttributeIntNonNegative(parser, ATTRIBUTE_DURATION_MILLIS);
                builder.addControlPoint(amplitude, freq, durationMillis);
                hasControlPoints = true;
                XmlReader.readEndTag(parser);
            } else {
                throw new XmlParserException(
                        "Unexpected tag " + parser.getName() + " in " + TAG_ADVANCED_ENVELOPE);
            }
        }

        XmlValidator.checkParserCondition(
                hasControlPoints, "AdvancedEnvelope must have at least one controlPoint");
        XmlReader.readEndTag(parser, TAG_ADVANCED_ENVELOPE, depth);
        return VibrationEffect.Envelope.create(builder);
    }

    private static VibrationEffect.Envelope parseBeatingEnvelope(TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_BEATING_ENVELOPE);
        if (!android.os.vibrator.Flags.beatingEffectApi()) {
            throw new XmlParserException("Beating envelopes are not supported");
        }
        XmlValidator.checkTagHasNoUnexpectedAttributes(
                parser, ATTRIBUTE_SHARPNESS, ATTRIBUTE_BEATS_PER_SECOND);

        float sharpness =
                XmlReader.readAttributeFloatInRange(parser, ATTRIBUTE_SHARPNESS, 0f, 1f);
        float bps = XmlReader.readAttributePositiveFloat(
                parser, ATTRIBUTE_BEATS_PER_SECOND);

        VibrationEffect.Envelope.BeatingEnvelopeBuilder builder =
                new VibrationEffect.Envelope.BeatingEnvelopeBuilder(sharpness, bps);

        int depth = parser.getDepth();
        boolean hasControlPoints = false;
        while (XmlReader.readNextTagWithin(parser, depth)) {
            if (TAG_CONTROL_POINT.equals(parser.getName())) {
                XmlValidator.checkTagHasNoUnexpectedAttributes(
                        parser, ATTRIBUTE_AMPLITUDE_SCALE, ATTRIBUTE_DURATION_MILLIS);
                float amplitudeScale = XmlReader.readAttributeFloatInRange(
                        parser, ATTRIBUTE_AMPLITUDE_SCALE, 0f, 1f);
                int durationMillis =
                        XmlReader.readAttributeIntNonNegative(parser, ATTRIBUTE_DURATION_MILLIS);
                builder.addControlPoint(amplitudeScale, durationMillis);
                hasControlPoints = true;
                XmlReader.readEndTag(parser);
            } else {
                throw new XmlParserException(
                        "Unexpected tag " + parser.getName() + " in " + TAG_BEATING_ENVELOPE);
            }
        }

        XmlValidator.checkParserCondition(
                hasControlPoints, "BeatingEnvelope must have at least one controlPoint");
        XmlReader.readEndTag(parser, TAG_BEATING_ENVELOPE, depth);
        return builder.build();
    }

    private static VibrationEffect.Preset parsePreset(TypedXmlPullParser parser)
            throws XmlParserException, IOException {
        XmlValidator.checkStartTag(parser, TAG_PRESET);
        XmlValidator.checkTagHasNoUnexpectedAttributes(
                parser, ATTRIBUTE_SCALE, ATTRIBUTE_PRESET_ENUM);

        float scale =
                XmlReader.readAttributeFloatInRange(parser, ATTRIBUTE_SCALE, 0f, 1f, 1f);
        String presetEnumStr = parser.getAttributeValue(NAMESPACE, ATTRIBUTE_PRESET_ENUM);
        if (presetEnumStr == null) {
            throw new XmlParserException("Missing presetEnum attribute");
        }

        XmlConstants.PresetEnum presetEnum =
                XmlConstants.PresetEnum.findByName(presetEnumStr);
        if (presetEnum == null) {
            throw new XmlParserException("Unknown presetEnum: " + presetEnumStr);
        }

        XmlReader.readEndTag(parser);
        return VibrationEffect.Preset.create(presetEnum.getPresetId(), scale);
    }
}
