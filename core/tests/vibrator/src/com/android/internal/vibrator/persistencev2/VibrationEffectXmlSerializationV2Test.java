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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.VibrationEffect;
import android.os.vibrator.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Xml;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.vibrator.persistence.XmlParserException;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RunWith(AndroidJUnit4.class)
@EnableFlags({
        Flags.FLAG_VIBRATION_XML_APIS_V2,
        Flags.FLAG_COMPOSITION_API,
        Flags.FLAG_BEATING_EFFECT_API,
        Flags.FLAG_NORMALIZED_PWLE_EFFECTS
})
public class VibrationEffectXmlSerializationV2Test {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testBasicEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(0, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(1.0f, 0.8f, 100)
                                .addControlPoint(0.4f, 0.5f, 150)
                                .addControlPoint(0.0f, 0.2f, 200)
                ))
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testAdvancedEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(10, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .setInitialFrequencyHz(150f)
                                .addControlPoint(0.8f, 150f, 100)
                                .addControlPoint(0.5f, 120f, 150)
                                .addControlPoint(0.2f, 100f, 200)
                ))
                .build();

        assertRoundTrip(effect);
    }


    @Test
    public void testBeatingEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(20, new VibrationEffect.Envelope.BeatingEnvelopeBuilder(
                        0.7f, 10.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.5f, 150)
                        .addControlPoint(0.0f, 200)
                        .build())
                .build();

        assertRoundTrip(effect);
    }


    @Test
    public void testPreset() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addPreset(20, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_LOW_TICK, 1.0f))
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testMixedEvents() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addPreset(20, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_LOW_TICK, 1.0f))
                .addEnvelope(50, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(1.0f, 0.8f, 100)
                                .addControlPoint(0.4f, 0.5f, 150)
                                .addControlPoint(0.0f, 0.2f, 200)))
                .addEnvelope(500, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .setInitialFrequencyHz(150.0f)
                                .addControlPoint(0.5f, 200.0f, 150)
                                .addControlPoint(0.8f, 150.0f, 100)
                                .addControlPoint(0.2f, 100.0f, 200)))
                .addEnvelope(950, new VibrationEffect.Envelope.BeatingEnvelopeBuilder(
                        0.7f, 10.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.5f, 150)
                        .addControlPoint(0.0f, 200)
                        .build())
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testRepeating() throws Exception {
        VibrationEffect repeatingEffect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 1.0f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .build();

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_LOW_TICK, 1.0f))
                .setRepeatingEffect(50, repeatingEffect, 200)
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testPermanentlyRepeating() throws Exception {
        VibrationEffect repeatingEffect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 1.0f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .build();

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .setRepeatingEffect(10, repeatingEffect, 100)
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testVibrationEffect_parseFromXml_presets() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addPreset(20, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_LOW_TICK, 1.0f))
                .build();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());
        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        VibrationEffect parsedEffect = VibrationEffect.parseFromXml(inputStream);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    @Test
    public void testVibrationEffect_parseFromXml_basicEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(0, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(0.8f, 0.6f, 120)
                                .addControlPoint(0.4f, 0.5f, 100)
                                .addControlPoint(0.0f, 0.4f, 30)
                ))
                .build();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());
        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        VibrationEffect parsedEffect = VibrationEffect.parseFromXml(inputStream);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    @Test
    public void testVibrationEffect_parseFromXml_advancedEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(10, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .setInitialFrequencyHz(150f)
                                .addControlPoint(0.8f, 150f, 100)
                                .addControlPoint(0.5f, 120f, 150)
                                .addControlPoint(0.2f, 100f, 200)
                ))
                .build();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());
        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        VibrationEffect parsedEffect = VibrationEffect.parseFromXml(inputStream);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    @Test
    public void testVibrationEffect_parseFromXml_beatingEnvelope() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(20, new VibrationEffect.Envelope.BeatingEnvelopeBuilder(
                        0.7f, 10.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.5f, 150)
                        .addControlPoint(0.0f, 200)
                        .build())
                .build();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());
        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        VibrationEffect parsedEffect = VibrationEffect.parseFromXml(inputStream);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    @Test
    public void testVibrationEffect_parseFromXml_mixedEvents() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .addPreset(10, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addPreset(20, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_LOW_TICK, 1.0f))
                .addEnvelope(50, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(1.0f, 0.8f, 100)
                                .addControlPoint(0.4f, 0.5f, 150)
                                .addControlPoint(0.0f, 0.2f, 200)))
                .addEnvelope(500, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .setInitialFrequencyHz(150.0f)
                                .addControlPoint(0.5f, 200.0f, 150)
                                .addControlPoint(0.8f, 150.0f, 100)
                                .addControlPoint(0.2f, 100.0f, 200)))
                .addEnvelope(950, new VibrationEffect.Envelope.BeatingEnvelopeBuilder(
                        0.7f, 10.0f)
                        .addControlPoint(1.0f, 100)
                        .addControlPoint(0.5f, 150)
                        .addControlPoint(0.0f, 200)
                        .build())
                .build();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());
        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        VibrationEffect parsedEffect = VibrationEffect.parseFromXml(inputStream);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    private void assertRoundTrip(VibrationEffect effect) throws Exception {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name());

        VibrationEffectSerializer.serializeDocument(serializer, effect);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        parser.setInput(inputStream, StandardCharsets.UTF_8.name());

        VibrationEffect parsedEffect = VibrationEffectXmlParser.parseDocument(parser);

        assertThat(parsedEffect).isEqualTo(effect);
    }

    private VibrationEffect parseXml(String xml) throws Exception {
        ByteArrayInputStream inputStream = new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        parser.setInput(inputStream, StandardCharsets.UTF_8.name());
        return VibrationEffectXmlParser.parseDocument(parser);
    }

    @Test
    public void testInvalidHapticEffectDuration_throwsException() {
        String xml = """
                <hapticPattern version="2.0">
                    <hapticEffect durationMillis="0">
                        <event startTimeMillis="0">
                            <preset presetEnum="CLICK" />
                        </event>
                    </hapticEffect>
                </hapticPattern>
                """;
        assertThrows(XmlParserException.class, () -> parseXml(xml));
    }

    @Test
    public void testInvalidBasicControlPointDuration_throwsException() {
        String xml = """
                <hapticPattern version="2.0">
                    <hapticEffect>
                        <event startTimeMillis="0">
                            <basicEnvelope>
                                <controlPoint intensity="1.0" sharpness="1.0" durationMillis="0" />
                            </basicEnvelope>
                        </event>
                    </hapticEffect>
                </hapticPattern>
                """;
        assertThrows(XmlParserException.class, () -> parseXml(xml));
    }

    @Test
    public void testInvalidAdvancedControlPointDuration_throwsException() {
        String xml = """
                <hapticPattern version="2.0">
                    <hapticEffect>
                        <event startTimeMillis="0">
                            <advancedEnvelope>
                                <controlPoint amplitude="1.0" frequencyHz="150" durationMillis="0" />
                            </advancedEnvelope>
                        </event>
                    </hapticEffect>
                </hapticPattern>
                """;
        assertThrows(XmlParserException.class, () -> parseXml(xml));
    }

    @Test
    public void testInvalidBeatingControlPointDuration_throwsException() {
        String xml = """
                <hapticPattern version="2.0">
                    <hapticEffect>
                        <event startTimeMillis="0">
                            <beatingEnvelope sharpness="0.7" beatsPerSecond="10">
                                <controlPoint amplitudeScale="1.0" durationMillis="0" />
                            </beatingEnvelope>
                        </event>
                    </hapticEffect>
                </hapticPattern>
                """;
        assertThrows(XmlParserException.class, () -> parseXml(xml));
    }
}
