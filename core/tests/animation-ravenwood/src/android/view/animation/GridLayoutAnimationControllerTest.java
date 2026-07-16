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
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link GridLayoutAnimationController}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class GridLayoutAnimationControllerTest {

    @Test
    public void testConstructor_animation() throws Exception {
        // Verify constructor taking an Animation with default row and column delays.
        TranslateAnimation anim = new TranslateAnimation(0, 10, 0, 10);
        GridLayoutAnimationController controller = new GridLayoutAnimationController(anim);
        assertNotNull(controller);
        assertEquals(0.5f, controller.getColumnDelay(), 0.001f);
        assertEquals(0.5f, controller.getRowDelay(), 0.001f);
    }

    @Test
    public void testConstructor_animation_delays() throws Exception {
        // Verify constructor taking an Animation and explicit row/column delays.
        TranslateAnimation anim = new TranslateAnimation(0, 10, 0, 10);
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(anim, 0.2f, 0.3f);
        assertNotNull(controller);
        assertEquals(0.2f, controller.getColumnDelay(), 0.001f);
        assertEquals(0.3f, controller.getRowDelay(), 0.001f);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        int resId = com.android.frameworks.animationtests.R.anim.anim_gridlayout;
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(resId)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            GridLayoutAnimationController controller =
                    new GridLayoutAnimationController(context, attrs);
            assertNotNull(controller);
        }
    }

    @Test
    public void testSetAndGetColumnDelay() {
        // Verify setting and getting column animation delay.
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        controller.setColumnDelay(0.4f);
        assertEquals(0.4f, controller.getColumnDelay(), 0.001f);
    }

    @Test
    public void testSetAndGetRowDelay() {
        // Verify setting and getting row animation delay.
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        controller.setRowDelay(0.6f);
        assertEquals(0.6f, controller.getRowDelay(), 0.001f);
    }

    @Test
    public void testSetAndGetDirection() {
        // Verify setting and getting animation traversal direction bitmask.
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        int direction =
                GridLayoutAnimationController.DIRECTION_RIGHT_TO_LEFT
                        | GridLayoutAnimationController.DIRECTION_BOTTOM_TO_TOP;
        controller.setDirection(direction);
        assertEquals(direction, controller.getDirection());
    }

    @Test
    public void testSetAndGetDirectionPriority() {
        // Verify setting and getting animation direction priority.
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        assertEquals(
                GridLayoutAnimationController.PRIORITY_NONE, controller.getDirectionPriority());
        controller.setDirectionPriority(GridLayoutAnimationController.PRIORITY_COLUMN);
        assertEquals(
                GridLayoutAnimationController.PRIORITY_COLUMN, controller.getDirectionPriority());
        controller.setDirectionPriority(GridLayoutAnimationController.PRIORITY_ROW);
        assertEquals(GridLayoutAnimationController.PRIORITY_ROW, controller.getDirectionPriority());
    }

    @Test
    public void testWillOverlap() {
        // Verify overlap check when either column or row delay is less than 1.0.
        GridLayoutAnimationController controller =
                new GridLayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        controller.setColumnDelay(0.5f);
        controller.setRowDelay(1.0f);
        assertTrue(controller.willOverlap());

        controller.setColumnDelay(1.0f);
        controller.setRowDelay(0.5f);
        assertTrue(controller.willOverlap());

        controller.setColumnDelay(1.0f);
        controller.setRowDelay(1.0f);
        assertFalse(controller.willOverlap());
    }
}
