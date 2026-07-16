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

/** Unit tests for {@link RotateAnimation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RotateAnimationTest {

    @Test
    public void testConstructor_degrees() throws Exception {
        // Verify constructor taking start and end rotation degrees.
        RotateAnimation anim = new RotateAnimation(0.0f, 360.0f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_degrees_pivots() throws Exception {
        // Verify constructor taking rotation degrees and absolute pivot coordinates.
        RotateAnimation anim = new RotateAnimation(0.0f, 360.0f, 50.0f, 50.0f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_typesAndValues() throws Exception {
        // Verify constructor taking rotation degrees, pivot types, and pivot values.
        RotateAnimation anim =
                new RotateAnimation(
                        0.0f, 360.0f, Animation.ABSOLUTE, 50.0f, Animation.RELATIVE_TO_SELF, 0.5f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.anim_rotate)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            RotateAnimation obj = new RotateAnimation(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testInitialize() {
        RotateAnimation anim = new RotateAnimation(0f, 90f);
        anim.initialize(100, 100, 200, 200);
        assertTrue(anim.isInitialized());
    }
}
