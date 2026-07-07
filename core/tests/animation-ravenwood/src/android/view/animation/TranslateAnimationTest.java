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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link TranslateAnimation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TranslateAnimationTest {

    @Test
    public void testConstructor_floats() throws Exception {
        // Verify constructor taking absolute delta float values.
        TranslateAnimation anim = new TranslateAnimation(0.0f, 100.0f, 0.0f, 200.0f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_typesAndValues() throws Exception {
        // Verify constructor taking delta types and float values.
        TranslateAnimation anim =
                new TranslateAnimation(
                        Animation.ABSOLUTE, 0.0f,
                        Animation.ABSOLUTE, 50.0f,
                        Animation.RELATIVE_TO_SELF, 0.0f,
                        Animation.RELATIVE_TO_SELF, 1.0f);
        assertNotNull(anim);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(
                                com.android.frameworks.animationtests.R.anim.anim_translate)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            TranslateAnimation obj = new TranslateAnimation(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testIsXAxisTransition() {
        // Verify identification of exclusive X-axis transitions.
        TranslateAnimation xOnly = new TranslateAnimation(0.0f, 100.0f, 0.0f, 0.0f);
        xOnly.initialize(100, 100, 200, 200);
        assertTrue(xOnly.isXAxisTransition());

        TranslateAnimation both = new TranslateAnimation(0.0f, 100.0f, 0.0f, 50.0f);
        both.initialize(100, 100, 200, 200);
        assertFalse(both.isXAxisTransition());

        TranslateAnimation yOnly = new TranslateAnimation(0.0f, 0.0f, 0.0f, 50.0f);
        yOnly.initialize(100, 100, 200, 200);
        assertFalse(yOnly.isXAxisTransition());
    }

    @Test
    public void testIsFullWidthTranslate() {
        TranslateAnimation anim = new TranslateAnimation(0, 100, 0, 0);
        assertTrue(anim.isFullWidthTranslate());
    }
}
