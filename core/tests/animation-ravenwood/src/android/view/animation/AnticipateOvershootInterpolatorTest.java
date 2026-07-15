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
public class AnticipateOvershootInterpolatorTest {

    @Test
    public void testConstructor_default() throws Exception {
        AnticipateOvershootInterpolator interpolator = new AnticipateOvershootInterpolator();
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_tension() throws Exception {
        AnticipateOvershootInterpolator interpolator = new AnticipateOvershootInterpolator(2.0f);
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_tensionAndExtraTension() throws Exception {
        AnticipateOvershootInterpolator interpolator =
                new AnticipateOvershootInterpolator(2.0f, 1.5f);
        assertNotNull(interpolator);
    }

    @Test
    public void testConstructor_contextAndAttrs() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        int resId = android.R.anim.anticipate_overshoot_interpolator;
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(resId)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            AnticipateOvershootInterpolator obj =
                    new AnticipateOvershootInterpolator(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testGetInterpolation() {
        AnticipateOvershootInterpolator interpolator = new AnticipateOvershootInterpolator();
        assertTrue(interpolator.getInterpolation(0.2f) < 0.0f);
        assertTrue(interpolator.getInterpolation(0.8f) > 1.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
    }

    @Test
    public void testCreateNativeInterpolator() {
        // assertion on interpolator instead of asserting on the returned native
        AnticipateOvershootInterpolator interpolator = new AnticipateOvershootInterpolator();
        long ptr = interpolator.createNativeInterpolator();
        assertTrue(ptr != 0);
    }
}
