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

package android.view.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link LinearInterpolator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class LinearInterpolatorTest {

    @Test
    public void testConstructor_default() throws Exception {
        // Verify that default constructor creates an instance successfully.
        LinearInterpolator interpolator = new LinearInterpolator();
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(android.R.anim.linear_interpolator)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            LinearInterpolator obj = new LinearInterpolator(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testGetInterpolation() {
        // Verify that LinearInterpolator returns the exact input value unchanged (identity
        // mapping).
        LinearInterpolator interpolator = new LinearInterpolator();
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.001f);
        assertEquals(0.25f, interpolator.getInterpolation(0.25f), 0.001f);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.0f);
        assertEquals(-0.5f, interpolator.getInterpolation(-0.5f), 0.0f);
        assertEquals(1.5f, interpolator.getInterpolation(1.5f), 0.0f);
    }

    @Test
    public void testCreateNativeInterpolator() {
        // assertion on interpolator instead of asserting on the returned native
        LinearInterpolator interpolator = new LinearInterpolator();
        long ptr = interpolator.createNativeInterpolator();
        assertTrue(ptr != 0);
    }
}
