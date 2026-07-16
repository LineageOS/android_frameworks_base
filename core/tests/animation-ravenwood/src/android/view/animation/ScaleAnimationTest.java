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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ScaleAnimation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ScaleAnimationTest {

    @Test
    public void testConstructor_floats() throws Exception {
        // Verify constructor taking scaling factor floats.
        ScaleAnimation anim = new ScaleAnimation(0.5f, 1.5f, 0.5f, 1.5f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_floats_pivots() throws Exception {
        // Verify constructor taking scaling factors and absolute pivot coordinates.
        ScaleAnimation anim = new ScaleAnimation(0.5f, 1.5f, 0.5f, 1.5f, 50.0f, 50.0f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_typesAndValues() throws Exception {
        // Verify constructor taking scaling factors, pivot types, and pivot values.
        ScaleAnimation anim =
                new ScaleAnimation(
                        0.5f,
                        1.5f,
                        0.5f,
                        1.5f,
                        Animation.ABSOLUTE,
                        50.0f,
                        Animation.RELATIVE_TO_SELF,
                        0.5f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.anim_scale)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            ScaleAnimation obj = new ScaleAnimation(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testInitialize() {
        ScaleAnimation anim = new ScaleAnimation(0f, 1f, 0f, 1f);
        anim.initialize(100, 100, 200, 200);
        assertTrue(anim.isInitialized());
    }
}
