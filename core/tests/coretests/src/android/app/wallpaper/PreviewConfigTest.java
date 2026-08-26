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
package android.app.wallpaper;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.content.Context;
import android.os.Parcel;
import android.os.PersistableBundle;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.util.Xml;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.frameworks.coretests.R;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood
public class PreviewConfigTest {

    Context context = ApplicationProvider.getApplicationContext();
    ComponentName componentName = new ComponentName(context, PreviewConfigTest.class);

    @Test
    public void parcel_roundTripSucceeds() {
        PreviewConfig source =
                new PreviewConfig.Builder()
                        .setEffectsButton(
                                new PreviewConfig.Option.Builder(componentName, context)
                                        .setIconId(R.drawable.test_icon)
                                        .setLabelId(R.string.test_label)
                                        .build())
                        .setOptionsButton(
                                new PreviewConfig.Option.Builder(componentName, context)
                                        .setIconId(R.drawable.big_a)
                                        .setLabelId(R.string.app_name)
                                        .build())
                        .build();

        Parcel parcel = Parcel.obtain();
        source.writeToParcel(parcel, 0);
        // Reset parcel for reading
        parcel.setDataPosition(0);
        PreviewConfig destination = PreviewConfig.CREATOR.createFromParcel(parcel);

        assertThat(destination.getEffectsButton()).isNotNull();
        assertThat(destination.getEffectsButton().getIcon(context)).isNotNull();
        assertThat(destination.getEffectsButton().getLabel(context))
                .isEqualTo(source.getEffectsButton().getLabel(context));
        assertThat(destination.getOptionsButton()).isNotNull();
        assertThat(destination.getOptionsButton().getIcon(context)).isNotNull();
        assertThat(destination.getOptionsButton().getLabel(context))
                .isEqualTo(source.getOptionsButton().getLabel(context));
    }

    @Test
    public void xml_roundTripSucceeds() throws IOException, XmlPullParserException {
        PersistableBundle content = new PersistableBundle();
        content.putString("key", "val");
        PreviewConfig.Option groupOption =
                new PreviewConfig.Option.Builder(componentName, context)
                        .setIconId(R.drawable.test_icon)
                        .setLabelId(R.string.test_label)
                        .build();
        PreviewConfig.Option option =
                new PreviewConfig.Option.Builder(componentName, context)
                        .setIconId(R.drawable.big_a)
                        .setLabelId(R.string.app_name)
                        .setContent(content)
                        .build();
        PreviewConfig.OptionGroup optionGroup =
                new PreviewConfig.OptionGroup(groupOption, List.of(option));
        optionGroup.setSelectedIndex(0);

        PreviewConfig source =
                new PreviewConfig.Builder()
                        .setEffectsButton(
                                new PreviewConfig.Option.Builder(componentName, context)
                                        .setIconId(R.drawable.test_icon)
                                        .setLabelId(R.string.test_label)
                                        .build())
                        .setOptionsButton(
                                new PreviewConfig.Option.Builder(componentName, context)
                                        .setIconId(R.drawable.big_a)
                                        .setLabelId(R.string.app_name)
                                        .build())
                        .addOptionGroup(optionGroup)
                        .build();
        String test1 = context.getString(R.string.test_label);
        String test2 = context.getString(R.string.app_name);

        ByteArrayOutputStream ostream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newBinarySerializer();
        serializer.setOutput(ostream, StandardCharsets.UTF_8.name());
        serializer.startDocument(null, true);
        serializer.startTag(null, "test");
        source.saveToXml(serializer);
        serializer.endTag(null, "test");
        serializer.endDocument();
        ostream.close();

        PreviewConfig destination = null;
        ByteArrayInputStream istream = new ByteArrayInputStream(ostream.toByteArray());
        TypedXmlPullParser parser = Xml.newBinaryPullParser();
        parser.setInput(istream, StandardCharsets.UTF_8.name());
        int type;
        do {
            type = parser.next();
            if (type == XmlPullParser.START_TAG && "test".equals(parser.getName())) {
                destination = PreviewConfig.restoreFromXml(parser);
            }
        } while (type != XmlPullParser.END_DOCUMENT);

        assertThat(destination).isNotNull();
        assertThat(destination.getEffectsButton()).isNotNull();
        assertThat(destination.getEffectsButton().getIcon(context)).isNotNull();
        assertThat(destination.getEffectsButton().getLabel(context)).isEqualTo(test1);
        assertThat(destination.getOptionsButton()).isNotNull();
        assertThat(destination.getOptionsButton().getIcon(context)).isNotNull();
        assertThat(destination.getOptionsButton().getLabel(context)).isEqualTo(test2);

        assertThat(destination.getOptionGroups()).hasSize(1);
        PreviewConfig.OptionGroup destGroup = destination.getOptionGroups().get(0);
        assertThat(destGroup.getSelectedIndex()).isEqualTo(0);
        // Verify group option
        assertThat(destGroup.getGroupOption()).isNotNull();
        assertThat(destGroup.getGroupOption().getLabel(context))
                .isEqualTo(groupOption.getLabel(context));
        // Verify options
        assertThat(destGroup.getOptions()).hasSize(1);
        PreviewConfig.Option destOption = destGroup.getOptions().get(0);
        assertThat(destOption.getLabel(context)).isEqualTo(option.getLabel(context));
        assertThat(destOption.content).isNotNull();
        assertThat(destOption.content.getString("key")).isEqualTo("val");
    }

    @Test
    public void xml_roundTripSucceeds_withNulls() throws IOException, XmlPullParserException {
        PreviewConfig source = new PreviewConfig.Builder().build();

        ByteArrayOutputStream ostream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newBinarySerializer();
        serializer.setOutput(ostream, StandardCharsets.UTF_8.name());
        serializer.startDocument(null, true);
        serializer.startTag(null, "test");
        source.saveToXml(serializer);
        serializer.endTag(null, "test");
        serializer.endDocument();
        ostream.close();

        PreviewConfig destination = null;
        ByteArrayInputStream istream = new ByteArrayInputStream(ostream.toByteArray());
        TypedXmlPullParser parser = Xml.newBinaryPullParser();
        parser.setInput(istream, StandardCharsets.UTF_8.name());
        int type;
        do {
            type = parser.next();
            if (type == XmlPullParser.START_TAG && "test".equals(parser.getName())) {
                destination = PreviewConfig.restoreFromXml(parser);
            }
        } while (type != XmlPullParser.END_DOCUMENT);

        assertThat(destination).isNull();
    }
}
