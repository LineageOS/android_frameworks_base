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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AttributeSetTest {

    @Test
    public void testXmlAsAttributeSet() throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader("<tag attr1=\"val1\" attr2=\"123\" />"));
        parser.next(); // START_TAG

        AttributeSet attrs = Xml.asAttributeSet(parser);
        assertNotNull(attrs);
        assertEquals(2, attrs.getAttributeCount());
        assertEquals("attr1", attrs.getAttributeName(0));
        assertEquals("val1", attrs.getAttributeValue(0));
        assertEquals("attr2", attrs.getAttributeName(1));
        assertEquals(123, attrs.getAttributeIntValue(1, -1));
    }
}
