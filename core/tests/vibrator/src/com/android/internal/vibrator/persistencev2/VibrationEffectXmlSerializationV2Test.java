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
@EnableFlags(Flags.FLAG_VIBRATION_XML_APIS_V2)
public class VibrationEffectXmlSerializationV2Test {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testBasicEnvelope_serializeAndDeserialize() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(0, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(1.0f, 0.8f, 100)
                                .addControlPoint(0.0f, 0.2f, 200)
                ))
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testAdvancedEnvelope_serializeAndDeserialize() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addEnvelope(10, VibrationEffect.Envelope.create(
                        new VibrationEffect.WaveformEnvelopeBuilder()
                                .setInitialFrequencyHz(150f)
                                .addControlPoint(0.8f, 150f, 100)
                                .addControlPoint(0.2f, 100f, 200)
                ))
                .build();

        assertRoundTrip(effect);
    }


    @Test
    public void testPreset_serializeAndDeserialize() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(30, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testComposition_serializeAndDeserialize() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .addEnvelope(50, VibrationEffect.Envelope.create(
                        new VibrationEffect.BasicEnvelopeBuilder()
                                .setInitialSharpness(0.5f)
                                .addControlPoint(1.0f, 0.8f, 100)
                                .addControlPoint(0.0f, 0.2f, 200)
                ))
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testRepeating_serializeAndDeserialize() throws Exception {
        VibrationEffect repeatingEffect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 1.0f))
                .build();

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_TICK, 0.5f))
                .setRepeatingEffect(50, repeatingEffect, 200)
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testPermanentlyRepeating_serializeAndDeserialize() throws Exception {
        VibrationEffect repeatingEffect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 1.0f))
                .build();

        VibrationEffect effect = new VibrationEffect.Builder()
                .setRepeatingEffect(0, repeatingEffect, 100)
                .build();

        assertRoundTrip(effect);
    }

    @Test
    public void testParseFromXml_success() throws Exception {
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0, VibrationEffect.Preset.create(
                        VibrationEffect.Preset.PRESET_CLICK, 0.8f))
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
}
