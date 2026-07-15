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

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnticipateInterpolatorTest {

    @Test
    public void testConstructor_default() throws Exception {
        AnticipateInterpolator interpolator = new AnticipateInterpolator();
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_tension() throws Exception {
        AnticipateInterpolator interpolator = new AnticipateInterpolator(3.0f);
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_contextAndAttrs() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(android.R.anim.anticipate_interpolator)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            AnticipateInterpolator obj = new AnticipateInterpolator(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testGetInterpolation_defaultTension() {
        AnticipateInterpolator interpolator = new AnticipateInterpolator();
        assertTrue(interpolator.getInterpolation(0.2f) < 0.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
    }

    @Test
    public void testGetInterpolation_customTension() {
        AnticipateInterpolator interpolator = new AnticipateInterpolator(3.0f);
        assertTrue(interpolator.getInterpolation(0.2f) < 0.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
    }

    @Test
    public void testCreateNativeInterpolator() {
        // assertion on interpolator instead of asserting on the returned native
        AnticipateInterpolator interpolator = new AnticipateInterpolator();
        long ptr = interpolator.createNativeInterpolator();
        assertTrue(ptr != 0);
    }
}
