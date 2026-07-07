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

import android.graphics.Path;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link PathInterpolator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PathInterpolatorTest {

    @Test
    public void testConstructor_path() throws Exception {
        // Verify that PathInterpolator initializes correctly with a diagonal linear Path.
        Path path = new Path();
        path.moveTo(0.0f, 0.0f);
        path.lineTo(1.0f, 1.0f);
        PathInterpolator interpolator = new PathInterpolator(path);
        assertNotNull(interpolator);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.01f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.01f);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.01f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.01f);
    }

    @Test
    public void testConstructor_quadBezier() throws Exception {
        // Verify that quadratic Bezier constructor initializes and computes interpolation.
        PathInterpolator interpolator = new PathInterpolator(0.5f, 0.5f);
        assertNotNull(interpolator);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.01f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.01f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.01f);
    }

    @Test
    public void testConstructor_cubicBezier() throws Exception {
        // Verify that cubic Bezier constructor initializes and computes interpolation.
        PathInterpolator interpolator = new PathInterpolator(0.25f, 0.1f, 0.25f, 1.0f);
        assertNotNull(interpolator);
        assertTrue(
                interpolator.getInterpolation(0.5f) > 0.5f
                        && interpolator.getInterpolation(0.5f) < 1.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.01f);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.path_interp)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            PathInterpolator obj = new PathInterpolator(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testConstructor_resources_theme_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.path_interp)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            PathInterpolator obj =
                    new PathInterpolator(context.getResources(), context.getTheme(), attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testGetInterpolation() {
        // Verify boundary conditions: values <= 0 return 0, values >= 1 return 1.
        PathInterpolator interpolator = new PathInterpolator(0.5f, 0.5f);
        assertEquals(0.0f, interpolator.getInterpolation(-0.5f), 0.0f);
        assertEquals(0.0f, interpolator.getInterpolation(0.0f), 0.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.0f);
        assertEquals(1.0f, interpolator.getInterpolation(1.5f), 0.0f);
    }

    @Test
    public void testCreateNativeInterpolator() {
        // assertion on interpolator instead of asserting on the returned native
        PathInterpolator interpolator = new PathInterpolator(0.5f, 0.5f);
        long ptr = interpolator.createNativeInterpolator();
        assertTrue(ptr != 0);
    }
}
