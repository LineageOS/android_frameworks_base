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
public class AnimationUtilsTest {

    @Test
    public void testConstructor() {
        AnimationUtils utils = new AnimationUtils();
        assertNotNull(utils);
    }

    @Test
    public void testCurrentAnimationTimeMillis() {
        long time = AnimationUtils.currentAnimationTimeMillis();
        assertTrue(time >= 0);
    }

    @Test
    public void testLockAnimationClock() {
        AnimationUtils.lockAnimationClock(1L, 1000L);
        // lockAnimationClock() is ignored on Ravenwood (@RavenwoodIgnore);
        // call to verify no exceptions.
        AnimationUtils.unlockAnimationClock();
        // unlockAnimationClock() is ignored on Ravenwood (@RavenwoodIgnore);
        // call to verify no exceptions.
    }

    @Test
    public void testUnlockAnimationClock() {
        AnimationUtils.lockAnimationClock(1L, 1000L);
        // lockAnimationClock() is ignored on Ravenwood (@RavenwoodIgnore);
        // call to verify no exceptions.
        AnimationUtils.unlockAnimationClock();
        // unlockAnimationClock() is ignored on Ravenwood (@RavenwoodIgnore);
        // call to verify no exceptions.
    }

    @Test
    public void testLoadAnimation() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Animation anim =
                AnimationUtils.loadAnimation(
                        context, com.android.frameworks.animationtests.R.anim.anim_alpha);
        assertNotNull(anim);
        assertEquals(500L, anim.getDuration());
        assertEquals(150L, anim.getStartOffset());
    }

    @Test
    public void testLoadLayoutAnimation() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        int resId = com.android.frameworks.animationtests.R.anim.layout_anim_controller;
        LayoutAnimationController controller = AnimationUtils.loadLayoutAnimation(context, resId);
        assertNotNull(controller);
        assertEquals(0.3f, controller.getDelay(), 0.001f);
        assertNotNull(controller.getAnimation());
        assertEquals(1000L, controller.getAnimation().getDuration());
    }

    @Test
    public void testMakeInAnimation() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Animation anim = AnimationUtils.makeInAnimation(context, false);
        assertNotNull(anim);
        assertTrue(anim.getDuration() > 0);
    }

    @Test
    public void testMakeOutAnimation() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Animation anim = AnimationUtils.makeOutAnimation(context, false);
        assertNotNull(anim);
        assertTrue(anim.getDuration() > 0);
    }

    @Test
    public void testMakeInChildBottomAnimation() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Animation anim = AnimationUtils.makeInChildBottomAnimation(context);
        assertNotNull(anim);
        assertTrue(anim.getDuration() > 0);
        assertTrue(anim.getInterpolator() instanceof AccelerateInterpolator);
    }

    @Test
    public void testLoadInterpolator() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Interpolator interp =
                AnimationUtils.loadInterpolator(
                        context, android.R.anim.accelerate_decelerate_interpolator);
        assertNotNull(interp);
        assertTrue(interp instanceof AccelerateDecelerateInterpolator);
    }

    @Test
    public void testAnimationTimeMethods() {
        AnimationUtils.AnimationTime time = AnimationUtils.getAnimationTime();
        assertNotNull(time);
        assertTrue(time.getCurrent() >= 0);
        assertTrue(time.getCurrentNanos() >= 0);
        assertTrue(time.getLastVsyncNanos() >= 0);
        assertTrue(time.elapsedSinceAnimationStart() >= 0);
        assertTrue(time.getAnimationCounter() >= 0);
        // These methods modify internal animation time state without return values;
        // we call them to verify no exceptions are thrown.
        time.tick(1000L, 16L);
        time.onVsyncScheduled();
        time.onCallbacksCompleted();
    }
}
