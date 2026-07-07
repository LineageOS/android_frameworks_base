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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.graphics.Insets;
import android.view.WindowInsets;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ExtendAnimation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ExtendAnimationTest {

    @Test
    public void testConstructor_insets() throws Exception {
        // Verify constructor taking Insets objects.
        ExtendAnimation anim =
                new ExtendAnimation(Insets.of(-10, -20, -30, -40), Insets.of(-50, -60, -70, -80));
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_ints() throws Exception {
        // Verify constructor taking individual int outset parameters.
        ExtendAnimation anim = new ExtendAnimation(10, 20, 30, 40, 50, 60, 70, 80);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.anim_alpha)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            ExtendAnimation obj = new ExtendAnimation(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testWillChangeTransformationMatrix() {
        // Verify that ExtendAnimation does not modify the transformation matrix.
        ExtendAnimation anim = new ExtendAnimation(10, 10, 10, 10, 20, 20, 20, 20);
        assertFalse(anim.willChangeTransformationMatrix());
    }

    @Test
    public void testGetExtensionEdges() {
        // Verify bitmask of extension edges when negative insets (outsets) are animated.
        ExtendAnimation anim =
                new ExtendAnimation(Insets.of(-10, 0, -20, 0), Insets.of(-10, 0, -20, 0));
        anim.initialize(100, 100, 200, 200);
        int edges = anim.getExtensionEdges();
        assertEquals(WindowInsets.Side.LEFT | WindowInsets.Side.RIGHT, edges);
    }
}
