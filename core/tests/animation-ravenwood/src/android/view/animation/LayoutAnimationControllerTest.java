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

import android.platform.test.annotations.DisabledOnRavenwood;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link LayoutAnimationController}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class LayoutAnimationControllerTest {

    @Test
    public void testConstructor_animation() throws Exception {
        // Verify constructor taking an Animation with default delay.
        TranslateAnimation anim = new TranslateAnimation(0, 10, 0, 10);
        LayoutAnimationController controller = new LayoutAnimationController(anim);
        assertNotNull(controller);
        assertEquals(anim, controller.getAnimation());
        assertEquals(0.5f, controller.getDelay(), 0.001f);
    }

    @Test
    public void testConstructor_animation_delay() throws Exception {
        // Verify constructor taking an Animation and explicit delay.
        TranslateAnimation anim = new TranslateAnimation(0, 10, 0, 10);
        LayoutAnimationController controller = new LayoutAnimationController(anim, 0.25f);
        assertNotNull(controller);
        assertEquals(0.25f, controller.getDelay(), 0.001f);
    }

    @Test
    public void testConstructor_context_attributeSet() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        int resId = com.android.frameworks.animationtests.R.anim.layout_anim_controller;
        try (android.content.res.XmlResourceParser parser =
                context.getResources().getAnimation(resId)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            LayoutAnimationController controller = new LayoutAnimationController(context, attrs);
            assertNotNull(controller);
            assertEquals(0.3f, controller.getDelay(), 0.001f);
            assertEquals(LayoutAnimationController.ORDER_REVERSE, controller.getOrder());
            assertNotNull(controller.getAnimation());
            assertEquals(1000L, controller.getAnimation().getDuration());
        }
    }

    @Test
    public void testSetAndGetOrder() {
        // Verify setting and getting animation distribution order.
        LayoutAnimationController controller =
                new LayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        assertEquals(LayoutAnimationController.ORDER_NORMAL, controller.getOrder());
        controller.setOrder(LayoutAnimationController.ORDER_REVERSE);
        assertEquals(LayoutAnimationController.ORDER_REVERSE, controller.getOrder());
        controller.setOrder(LayoutAnimationController.ORDER_RANDOM);
        assertEquals(LayoutAnimationController.ORDER_RANDOM, controller.getOrder());
    }

    @Test
    public void testSetAndGetAnimation() {
        // Verify setting and getting the target Animation.
        LayoutAnimationController controller =
                new LayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        ScaleAnimation newAnim = new ScaleAnimation(1, 2, 1, 2);
        controller.setAnimation(newAnim);
        assertEquals(newAnim, controller.getAnimation());
    }

    @Test
    public void testSetAnimation_context_resourceId() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        LayoutAnimationController controller =
                new LayoutAnimationController(new AlphaAnimation(0f, 1f));
        int resId = com.android.frameworks.animationtests.R.anim.anim_alpha;
        controller.setAnimation(context, resId);
        assertNotNull(controller.getAnimation());
    }

    @Test
    public void testSetAndGetInterpolator() {
        // Verify setting and getting delay interpolator.
        LayoutAnimationController controller =
                new LayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        LinearInterpolator interpolator = new LinearInterpolator();
        controller.setInterpolator(interpolator);
        assertEquals(interpolator, controller.getInterpolator());
    }

    @Test
    public void testSetInterpolator_context_resourceId() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        LayoutAnimationController controller =
                new LayoutAnimationController(new AlphaAnimation(0f, 1f));
        int resId = android.R.anim.accelerate_decelerate_interpolator;
        controller.setInterpolator(context, resId);
        assertNotNull(controller.getInterpolator());
    }

    @Test
    public void testSetAndGetDelay() {
        // Verify setting and getting delay fraction.
        LayoutAnimationController controller =
                new LayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        controller.setDelay(0.75f);
        assertEquals(0.75f, controller.getDelay(), 0.001f);
    }

    @Test
    public void testWillOverlap() {
        // Verify overlap check when delay fraction is less than 1.0.
        LayoutAnimationController controller =
                new LayoutAnimationController(new TranslateAnimation(0, 0, 0, 0));
        controller.setDelay(0.5f);
        assertTrue(controller.willOverlap());
        controller.setDelay(1.0f);
        assertFalse(controller.willOverlap());
        controller.setDelay(1.5f);
        assertFalse(controller.willOverlap());
    }

    @Test
    public void testStart() {
        // Verify that start() initializes duration and resets start time.
        TranslateAnimation anim = new TranslateAnimation(0, 0, 0, 0);
        anim.setDuration(1000);
        LayoutAnimationController controller = new LayoutAnimationController(anim);
        controller.start();
        assertEquals(-1, anim.getStartTime());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = View.class)
    public void testGetAnimationForView() {
        LayoutAnimationController controller =
                new LayoutAnimationController(new AlphaAnimation(0f, 1f));
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.View view = new android.view.View(context);
        android.view.ViewGroup.LayoutParams lp = new android.view.ViewGroup.LayoutParams(100, 100);
        lp.layoutAnimationParameters =
                new android.view.animation.LayoutAnimationController.AnimationParameters();
        view.setLayoutParams(lp);
        android.view.animation.Animation anim = controller.getAnimationForView(view);
        assertNotNull(anim);
    }

    @Test
    public void testIsDone() {
        LayoutAnimationController controller =
                new LayoutAnimationController(new AlphaAnimation(0f, 1f));
        assertTrue(controller.isDone());
    }
}
