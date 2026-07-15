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

import android.graphics.Rect;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class ClipRectAnimationTest {

    @Test
    public void testConstructor_rects() throws Exception {
        ClipRectAnimation animation =
                new ClipRectAnimation(new Rect(0, 0, 100, 100), new Rect(0, 0, 200, 200));
        assertNotNull(animation);
    }

    @Test
    public void testConstructor_ints() throws Exception {
        ClipRectAnimation animation = new ClipRectAnimation(0, 0, 100, 100, 0, 0, 200, 200);
        assertNotNull(animation);
    }

    @Test
    public void testConstructor_contextAndAttrs() throws Exception {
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
            ClipRectAnimation obj = new ClipRectAnimation(context, attrs);
            assertNotNull(obj);
        }
    }

    @Test
    public void testWillChangeTransformationMatrix() {
        ClipRectAnimation animation = new ClipRectAnimation(0, 0, 100, 100, 0, 0, 200, 200);
        assertFalse(animation.willChangeTransformationMatrix());
    }

    @Test
    public void testInitialize() {
        ClipRectAnimation anim = new ClipRectAnimation(0, 0, 100, 100, 0, 0, 200, 200);
        anim.initialize(100, 100, 200, 200);
        assertTrue(anim.isInitialized());
    }
}
