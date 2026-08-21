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

package android.app.customization.clock;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.os.Parcel;
import android.os.PersistableBundle;
import android.util.Xml;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClockDescriptionTest {

    private ComponentName mTestComponent;
    private PersistableBundle mTestContent;
    private List<String> mTestAssets;

    @Before
    public void setUp() {
        mTestComponent = new ComponentName("com.android.test", "com.android.test.ClockService");
        mTestContent = new PersistableBundle();
        mTestContent.putString("test_key", "test_value");
        mTestAssets = Arrays.asList("asset_a", "asset_b", "asset_c");
    }

    @Test
    public void equals_returnsTrue_whenComponentAndIdMatch() {
        ClockDescription clock1 = new ClockDescription(
                mTestComponent, "clock_1", "Title A", "Desc A", 0xFF0000, null, null);
        ClockDescription clock2 = new ClockDescription(
                mTestComponent, "clock_1", "Title B", "Desc B", 0x00FF00, mTestAssets,
                mTestContent);

        // Even though title, description, color, assets, and content differ,
        // the clocks should evaluate as equal based on ComponentName and ID.
        assertThat(clock1).isEqualTo(clock2);
    }

    @Test
    public void hashCode_isEqual_whenComponentAndIdMatch() {
        ClockDescription clock1 = new ClockDescription(
                mTestComponent, "clock_1", "Title A", "Desc A", 0xFF0000, null, null);
        ClockDescription clock2 = new ClockDescription(
                mTestComponent, "clock_1", "Title B", "Desc B", 0x00FF00, mTestAssets,
                mTestContent);

        assertThat(clock1.hashCode()).isEqualTo(clock2.hashCode());
    }

    @Test
    public void equals_returnsFalse_whenIdDiffers() {
        ClockDescription clock1 = new ClockDescription(
                mTestComponent, "clock_1", "Title A", "Desc A", 0xFF0000, null, null);
        ClockDescription clock2 = new ClockDescription(
                mTestComponent, "clock_2", "Title A", "Desc A", 0xFF0000, null, null);

        assertThat(clock1).isNotEqualTo(clock2);
    }

    @Test
    public void equals_returnsFalse_whenComponentDiffers() {
        ClockDescription clock1 = new ClockDescription(
                mTestComponent, "clock_1", "Title A", "Desc A", 0xFF0000, null, null);

        ComponentName differentComponent =
                new ComponentName("com.android.other", "com.android.other.ClockService");
        ClockDescription clock2 = new ClockDescription(
                differentComponent, "clock_1", "Title A", "Desc A", 0xFF0000, null, null);

        assertThat(clock1).isNotEqualTo(clock2);
    }

    @Test
    public void parcel_roundTripSucceeds_fullData() {
        ClockDescription source = new ClockDescription(
                mTestComponent,
                "clock_1",
                "My Clock",
                "A nice clock",
                0x123456,
                mTestAssets,
                mTestContent);

        Parcel parcel = Parcel.obtain();
        source.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ClockDescription destination = ClockDescription.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(destination.getComponentName()).isEqualTo(source.getComponentName());
        assertThat(destination.getId()).isEqualTo(source.getId());
        assertThat(destination.getTitle()).isEqualTo(source.getTitle());
        assertThat(destination.getDescription()).isEqualTo(source.getDescription());
        assertThat(destination.getSeedColor()).isEqualTo(source.getSeedColor());
        assertThat(destination.getAssetNames()).isEqualTo(source.getAssetNames());
        assertThat(destination.getContent().getString("test_key")).isEqualTo("test_value");
    }

    @Test
    public void parcel_roundTripSucceeds_withNulls() {
        ClockDescription source = new ClockDescription(
                mTestComponent, "clock_1", null, null, null, null, null);

        Parcel parcel = Parcel.obtain();
        source.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ClockDescription destination = ClockDescription.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(destination.getComponentName()).isEqualTo(source.getComponentName());
        assertThat(destination.getId()).isEqualTo(source.getId());
        assertThat(destination.getTitle()).isNull();
        assertThat(destination.getDescription()).isNull();
        assertThat(destination.getSeedColor()).isNull();
        assertThat(destination.getAssetNames()).isNull();
        // The constructor guarantees mContent is never null, even if passed null
        assertThat(destination.getContent()).isNotNull();
        assertThat(destination.getContent().isEmpty()).isTrue();
    }

    @Test
    public void xml_roundTripSucceeds_fullData() throws Exception {
        ClockDescription source = new ClockDescription(
                mTestComponent,
                "clock_1",
                "My Clock",
                "A nice clock",
                0x123456,
                mTestAssets,
                mTestContent);

        ClockDescription destination = writeAndReadXml(source);

        assertThat(destination).isNotNull();
        assertThat(destination.getComponentName()).isEqualTo(source.getComponentName());
        assertThat(destination.getId()).isEqualTo(source.getId());
        assertThat(destination.getTitle()).isEqualTo(source.getTitle());
        assertThat(destination.getDescription()).isEqualTo(source.getDescription());
        assertThat(destination.getSeedColor()).isEqualTo(source.getSeedColor());
        assertThat(destination.getAssetNames()).isEqualTo(source.getAssetNames());
        assertThat(destination.getContent().getString("test_key")).isEqualTo("test_value");
    }

    @Test
    public void xml_roundTripSucceeds_withNulls() throws Exception {
        ClockDescription source = new ClockDescription(
                mTestComponent, "clock_1", null, null, null, null, null);

        ClockDescription destination = writeAndReadXml(source);

        assertThat(destination).isNotNull();
        assertThat(destination.getComponentName()).isEqualTo(source.getComponentName());
        assertThat(destination.getId()).isEqualTo(source.getId());
        assertThat(destination.getTitle()).isNull();
        assertThat(destination.getDescription()).isNull();
        assertThat(destination.getSeedColor()).isNull();
        assertThat(destination.getAssetNames()).isNull();
        assertThat(destination.getContent()).isNotNull();
        assertThat(destination.getContent().isEmpty()).isTrue();
    }

    /**
     * Helper method to execute an XML serialization and deserialization pass.
     */
    private ClockDescription writeAndReadXml(ClockDescription source) throws Exception {
        ByteArrayOutputStream ostream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newBinarySerializer();
        serializer.setOutput(ostream, StandardCharsets.UTF_8.name());
        serializer.startDocument(null, true);
        serializer.startTag(null, "test_root");

        source.saveToXml(serializer);

        serializer.endTag(null, "test_root");
        serializer.endDocument();
        ostream.close();

        ByteArrayInputStream istream = new ByteArrayInputStream(ostream.toByteArray());
        TypedXmlPullParser parser = Xml.newBinaryPullParser();
        parser.setInput(istream, StandardCharsets.UTF_8.name());

        int type;
        do {
            type = parser.next();
            if (type == XmlPullParser.START_TAG && "test_root".equals(parser.getName())) {
                return ClockDescription.restoreFromXml(parser);
            }
        } while (type != XmlPullParser.END_DOCUMENT);

        return null;
    }
}
