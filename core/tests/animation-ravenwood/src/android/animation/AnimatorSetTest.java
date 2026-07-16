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

package android.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

/** Unit tests for {@link AnimatorSet}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimatorSetTest {

    @Test
    public void testConstructorAndGetChildAnimations() {
        AnimatorSet set = new AnimatorSet();
        assertNotNull(set.getChildAnimations());
        assertTrue(set.getChildAnimations().isEmpty());
    }

    @Test
    public void testPlayTogetherArray() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        set.playTogether(anim1, anim2);
        assertEquals(2, set.getChildAnimations().size());
    }

    @Test
    public void testPlayTogetherCollection() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        set.playTogether(Arrays.asList(anim1, anim2));
        assertEquals(2, set.getChildAnimations().size());
    }

    @Test
    public void testPlaySequentiallyArray() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        set.playSequentially(anim1, anim2);
        assertEquals(2, set.getChildAnimations().size());
    }

    @Test
    public void testPlaySequentiallyList() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        set.playSequentially(Arrays.asList(anim1, anim2));
        assertEquals(2, set.getChildAnimations().size());
    }

    @Test
    public void testPlayAndBuilder() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim3 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim4 = ValueAnimator.ofFloat(0f, 1f);

        AnimatorSet.Builder builder = set.play(anim1);
        assertNotNull(builder);
        builder.with(anim2).before(anim3).after(anim4).after(100L);
        assertEquals(
                5,
                set.getChildAnimations().size()); // 4 anims + 1 delay anim created by after(long)
    }

    @Test
    public void testSetTarget() {
        AnimatorSet set = new AnimatorSet();
        ObjectAnimator anim1 = new ObjectAnimator();
        set.play(anim1);
        Object target = new Object();
        set.setTarget(target);
        assertEquals(target, anim1.getTarget());
    }

    @Test
    public void testInterpolator() {
        AnimatorSet set = new AnimatorSet();
        assertNull(set.getInterpolator());
        LinearInterpolator interpolator = new LinearInterpolator();
        set.setInterpolator(interpolator);
        assertEquals(interpolator, set.getInterpolator());
    }

    @Test
    public void testStartDelay() {
        AnimatorSet set = new AnimatorSet();
        assertEquals(0, set.getStartDelay());
        set.setStartDelay(200);
        assertEquals(200, set.getStartDelay());
    }

    @Test
    public void testDuration() {
        AnimatorSet set = new AnimatorSet();
        assertEquals(-1, set.getDuration());
        set.setDuration(500);
        assertEquals(500, set.getDuration());
    }

    @Test
    public void testSetupStartAndEndValues() {
        // visible state effects without target properties.
        // These methods are empty in the target class, so we just call them.
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        set.play(anim1);
        set.setupStartValues();
        set.setupEndValues();
    }

    @Test
    public void testClone() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        set.play(anim1);
        set.setDuration(400);
        set.setStartDelay(100);

        AnimatorSet clone = set.clone();
        assertNotNull(clone);
        assertNotSame(set, clone);
        assertEquals(400, clone.getDuration());
        assertEquals(100, clone.getStartDelay());
        assertEquals(1, clone.getChildAnimations().size());
    }

    @Test
    public void testToString() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        set.play(anim1);
        String str = set.toString();
        assertNotNull(str);
        assertTrue(str.contains("AnimatorSet"));
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testStart() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        assertTrue(set.isStarted());
        set.cancel();
        assertFalse(set.isRunning());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testCancel() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        set.cancel();
        assertFalse(set.isRunning());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testEnd() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        assertTrue(set.isStarted());
        set.end();
        assertFalse(set.isRunning());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testPause() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        assertFalse(set.isPaused());
        set.pause();
        assertTrue(set.isPaused());
        set.cancel();
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testResume() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        set.pause();
        set.resume();
        assertFalse(set.isPaused());
        set.cancel();
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testReverse() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        set.start();
        set.reverse();
        assertTrue(set.isStarted());
        set.cancel();
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsRunning() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        assertFalse(set.isRunning());
        set.start();
        assertTrue(set.isStarted());
        set.cancel();
        assertFalse(set.isRunning());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsStarted() {
        AnimatorSet set = new AnimatorSet();
        set.play(ValueAnimator.ofFloat(0f, 1f));
        assertFalse(set.isStarted());
        set.start();
        assertTrue(set.isStarted());
        set.cancel();
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetCurrentPlayTime() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setDuration(1000L);
        set.play(anim);
        set.setCurrentPlayTime(500L);
        assertEquals(500L, set.getCurrentPlayTime());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetCurrentPlayTime() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setDuration(1000L);
        set.play(anim);
        set.setCurrentPlayTime(250L);
        assertEquals(250L, set.getCurrentPlayTime());
    }

    @Test
    public void testAnimatorSetMethods() {
        AnimatorSet set = new AnimatorSet();
        ValueAnimator anim1 = ValueAnimator.ofFloat(0f, 1f);
        ValueAnimator anim2 = ValueAnimator.ofFloat(0f, 1f);
        set.playTogether(anim1, anim2);
        assertTrue(set.shouldPlayTogether());
        assertTrue(set.canReverse());
        set.setChangingConfigurations(5);
        assertEquals(5, set.getChangingConfigurations());
        assertTrue(set.getTotalDuration() >= 0);
    }
}
