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

package android.util;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;

/**
 * Unit tests for {@link XmlPullAttributes}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class XmlPullAttributesTest {

    private XmlPullParser mParser;
    private AttributeSet mAttributes;

    /** Initializes an XML pull parser and wraps it in XmlPullAttributes for testing. */
    @Before
    public void setUp() throws Exception {
        mParser = Xml.newPullParser();
        String xml = "<root xmlns:ns=\"http://test.com\" "
                + "attrString=\"hello\" "
                + "attrInt=\"123\" "
                + "attrBool=\"true\" "
                + "attrFloat=\"3.14\" "
                + "id=\"my_id\" "
                + "class=\"my_class\" "
                + "style=\"456\" />";
        mParser.setInput(new StringReader(xml));
        mParser.nextTag();
        mAttributes = Xml.asAttributeSet(mParser);
    }

    /** Verifies attribute counting and string value retrieval by name. */
    @Test
    public void testGetAttributeCountAndNames() {
        assertThat(mAttributes.getAttributeCount()).isEqualTo(7);
        assertThat(mAttributes.getAttributeValue(null, "attrString")).isEqualTo("hello");
    }

    /** Verifies retrieval of primitive typed attribute values (int, boolean, float). */
    @Test
    public void testGetAttributeTypedValues() {
        assertThat(mAttributes.getAttributeIntValue(null, "attrInt", 0)).isEqualTo(123);
        assertThat(mAttributes.getAttributeBooleanValue(null, "attrBool", false)).isTrue();
        assertThat(mAttributes.getAttributeFloatValue(null, "attrFloat", 0f))
                .isWithin(0.001f).of(3.14f);
    }

    /** Verifies that missing attributes return the specified default values. */
    @Test
    public void testGetAttributeDefaultValues() {
        assertThat(mAttributes.getAttributeIntValue(null, "nonExistent", 42)).isEqualTo(42);
        assertThat(mAttributes.getAttributeBooleanValue(null, "nonExistent", true)).isTrue();
        assertThat(mAttributes.getAttributeFloatValue(null, "nonExistent", 9.9f))
                .isWithin(0.001f).of(9.9f);
    }

    /** Verifies special convenience methods for id, class, and style attributes. */
    @Test
    public void testSpecialAttributes() {
        assertThat(mAttributes.getIdAttribute()).isEqualTo("my_id");
        assertThat(mAttributes.getClassAttribute()).isEqualTo("my_class");
        assertThat(mAttributes.getStyleAttribute()).isEqualTo(456);
    }

    /** Verifies position description returns non-null string from parser. */
    @Test
    public void testGetPositionDescription() {
        assertThat(mAttributes.getPositionDescription()).isNotNull();
    }
}
