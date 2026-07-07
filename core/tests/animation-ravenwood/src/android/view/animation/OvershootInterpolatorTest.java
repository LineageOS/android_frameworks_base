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

/** Unit tests for {@link OvershootInterpolator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class OvershootInterpolatorTest {

    @Test
    public void testConstructor_default() throws Exception {
        // Verify that default constructor initializes with default tension (2.0f).
        OvershootInterpolator interpolator = new OvershootInterpolator();
        assertNotNull(interpolator);
        assertTrue(interpolator.getInterpolation(0.5f) > 1.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
        // At t=0.5 with tension 2.0, value should overshoot 1.0.
        assertTrue(interpolator.getInterpolation(0.5f) > 1.0f);
    }

    @Test
    public void testConstructor_tension() throws Exception {
        // Verify that custom tension of 0.0f results in simple deceleration without overshoot.
        OvershootInterpolator zeroTensionInterpolator = new OvershootInterpolator(0.0f);
        assertNotNull(zeroTensionInterpolator);
        assertTrue(zeroTensionInterpolator.getInterpolation(0.5f) < 1.0f);
        assertEquals(1.0f, zeroTensionInterpolator.getInterpolation(1.0f), 0.001f);
        // With tension 0, interpolation at 0.5 should be less than 1.0.
        assertTrue(zeroTensionInterpolator.getInterpolation(0.5f) < 1.0f);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(android.R.anim.overshoot_interpolator)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            OvershootInterpolator obj = new OvershootInterpolator(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testConstructor_resources_theme_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(android.R.anim.overshoot_interpolator)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            OvershootInterpolator obj =
                    new OvershootInterpolator(context.getResources(), context.getTheme(), attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testGetInterpolation() {
        // Verify formula correctness: o(t) = (t-1)^2 * ((tension+1)*(t-1) + tension) + 1.
        float tension = 2.0f;
        OvershootInterpolator interpolator = new OvershootInterpolator(tension);
        assertTrue(interpolator.getInterpolation(0.5f) > 1.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);

        float t = 0.5f;
        float tMinusOne = t - 1.0f;
        float expected = tMinusOne * tMinusOne * ((tension + 1.0f) * tMinusOne + tension) + 1.0f;
        assertEquals(expected, interpolator.getInterpolation(t), 0.001f);
    }

    @Test
    public void testCreateNativeInterpolator() {
        // assertion on interpolator instead of asserting on the returned native
        OvershootInterpolator interpolator = new OvershootInterpolator();
        long ptr = interpolator.createNativeInterpolator();
        assertTrue(ptr != 0);
    }
}
