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
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ValueAnimator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ValueAnimatorTest {

    /** Tests default constructor initialization. */
    @Test
    public void testConstructor() {
        ValueAnimator animator = new ValueAnimator();
        assertNotNull(animator);
    }

    /** Tests duration scale configuration and listener callbacks. */
    @Test
    public void testDurationScale() {
        float oldScale = ValueAnimator.getDurationScale();
        try {
            ValueAnimator.setDurationScale(2.0f);
            assertEquals(2.0f, ValueAnimator.getDurationScale(), 0.001f);
            assertTrue(ValueAnimator.areAnimatorsEnabled());

            ValueAnimator.setDurationScale(0.0f);
            assertFalse(ValueAnimator.areAnimatorsEnabled());

            ValueAnimator.DurationScaleChangeListener listener =
                    new ValueAnimator.DurationScaleChangeListener() {
                        @Override
                        public void onChanged(float scale) {}
                    };
            assertTrue(ValueAnimator.registerDurationScaleChangeListener(listener));
            assertTrue(ValueAnimator.unregisterDurationScaleChangeListener(listener));
        } finally {
            ValueAnimator.setDurationScale(oldScale);
        }
    }

    /** Tests that setting an unchanged duration scale does not trigger listener callbacks. */
    @Test
    public void testDurationScaleListener_UnchangedValueDoesNotTriggerCallback() {
        float oldScale = ValueAnimator.getDurationScale();
        ValueAnimator.DurationScaleChangeListener listener =
                mock(ValueAnimator.DurationScaleChangeListener.class);
        try {
            assertTrue(ValueAnimator.registerDurationScaleChangeListener(listener));

            // Setting identical scale to the initial scale must not trigger callback.
            ValueAnimator.setDurationScale(oldScale);
            verify(listener, never()).onChanged(anyFloat());

            // Changing scale must trigger callback
            float newScale = oldScale + 1.0f;
            ValueAnimator.setDurationScale(newScale);
            verify(listener, times(1)).onChanged(newScale);

            // Setting identical scale must NOT trigger additional callback
            ValueAnimator.setDurationScale(newScale);
            verifyNoMoreInteractions(listener);
        } finally {
            ValueAnimator.unregisterDurationScaleChangeListener(listener);
            ValueAnimator.setDurationScale(oldScale);
        }
    }

    /** Tests overriding duration scale on a specific ValueAnimator instance. */
    @Test
    public void testOverrideDurationScale() {
        ValueAnimator animator = new ValueAnimator();
        // overrideDurationScale sets internal duration scale; verify no exceptions are thrown.
        animator.overrideDurationScale(1.5f);
    }

    /** Tests static factory method for int animations. */
    @Test
    public void testOfInt() {
        ValueAnimator animator = ValueAnimator.ofInt(0, 100);
        assertNotNull(animator);
        assertNotNull(animator.getValues());
    }

    /** Tests static factory method for ARGB color animations. */
    @Test
    public void testOfArgb() {
        ValueAnimator animator = ValueAnimator.ofArgb(0xFF000000, 0xFFFFFFFF);
        assertNotNull(animator);
    }

    /** Tests static factory method for float animations. */
    @Test
    public void testOfFloat() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        assertNotNull(animator);
    }

    /** Tests static factory method using PropertyValuesHolder objects. */
    @Test
    public void testOfPropertyValuesHolder() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        ValueAnimator animator = ValueAnimator.ofPropertyValuesHolder(pvh);
        assertNotNull(animator);
        assertEquals(1, animator.getValues().length);
    }

    /** Tests static factory method for arbitrary Object animations. */
    @Test
    public void testOfObject() {
        ValueAnimator animator = ValueAnimator.ofObject(new FloatEvaluator(), 0f, 100f);
        assertNotNull(animator);
    }

    /** Tests setting int values on an existing animator. */
    @Test
    public void testSetIntValues() {
        ValueAnimator animator = ValueAnimator.ofInt(0, 100);
        animator.setIntValues(10, 20);
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("", values[0].getPropertyName());
    }

    /** Tests setting float values on an existing animator. */
    @Test
    public void testSetFloatValues() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 100f);
        animator.setFloatValues(10f, 20f);
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("", values[0].getPropertyName());
    }

    /** Tests setting Object values on an existing animator. */
    @Test
    public void testSetObjectValues() {
        ValueAnimator animator = ValueAnimator.ofObject(new FloatEvaluator(), 0f, 100f);
        animator.setObjectValues(2f, 3f);
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("", values[0].getPropertyName());
    }

    /** Tests setting PropertyValuesHolder objects directly. */
    @Test
    public void testSetValues_getValues() {
        ValueAnimator animator = new ValueAnimator();
        PropertyValuesHolder pvh = PropertyValuesHolder.ofInt("x", 0, 10);
        animator.setValues(pvh);
        assertNotNull(animator.getValues());
        assertEquals(pvh, animator.getValues()[0]);
    }

    /** Tests setting and getting duration and total duration. */
    @Test
    public void testSetDuration_getDuration_getTotalDuration() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(500L);
        assertEquals(500L, animator.getDuration());
        assertEquals(500L, animator.getTotalDuration());

        animator.setRepeatCount(1);
        assertEquals(1000L, animator.getTotalDuration());
    }

    /** Tests setting and getting start delay. */
    @Test
    public void testSetStartDelay_getStartDelay() {
        ValueAnimator animator = new ValueAnimator();
        animator.setStartDelay(200L);
        assertEquals(200L, animator.getStartDelay());
    }

    /** Tests setting and getting repeat count and mode. */
    @Test
    public void testSetRepeatCount_getRepeatCount_setRepeatMode_getRepeatMode() {
        ValueAnimator animator = new ValueAnimator();
        animator.setRepeatCount(ValueAnimator.INFINITE);
        assertEquals(ValueAnimator.INFINITE, animator.getRepeatCount());

        animator.setRepeatMode(ValueAnimator.REVERSE);
        assertEquals(ValueAnimator.REVERSE, animator.getRepeatMode());
    }

    /** Tests adding, removing, and clearing update listeners. */
    @Test
    public void testUpdateListeners() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 100f);
        final boolean[] called = {false};
        ValueAnimator.AnimatorUpdateListener listener = a -> called[0] = true;
        animator.addUpdateListener(listener);
        animator.setCurrentFraction(0.5f);
        assertTrue(called[0]);
        animator.removeUpdateListener(listener);
        called[0] = false;
        animator.setCurrentFraction(0.8f);
        assertFalse(called[0]);
    }

    /** Tests setting and getting time interpolator. */
    @Test
    public void testSetInterpolator_getInterpolator() {
        ValueAnimator animator = new ValueAnimator();
        TimeInterpolator interpolator = new LinearInterpolator();
        animator.setInterpolator(interpolator);
        assertEquals(interpolator, animator.getInterpolator());
    }

    /** Tests setting custom TypeEvaluator. */
    @Test
    public void testSetEvaluator() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 100f);
        animator.setEvaluator((fraction, startValue, endValue) -> 777f);
        animator.setCurrentFraction(0.5f);
        assertEquals(777f, (Float) animator.getAnimatedValue(), 0.001f);
    }

    /** Tests cloning a ValueAnimator instance. */
    @Test
    public void testClone() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(400L);
        ValueAnimator clone = animator.clone();
        assertNotNull(clone);
        assertEquals(400L, clone.getDuration());
    }

    /** Tests string representation of the animator. */
    @Test
    public void testToString() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        assertNotNull(animator.toString());
    }

    /** Tests setting asynchronous execution hint. */
    @Test
    public void testSetAllowRunningAsynchronously() {
        ValueAnimator animator = new ValueAnimator();
        // setAllowRunningAsynchronously modifies internal configuration; verify no exceptions.
        // setAllowRunningAsynchronously modifies internal state; call to verify no exceptions.
        animator.setAllowRunningAsynchronously(true);
    }

    /** Tests setting custom trace name. */
    @Test
    public void testSetTraceName() {
        ValueAnimator animator = new ValueAnimator();
        // setTraceName modifies internal state; verify no exceptions are thrown.
        // setTraceName modifies internal state; call to verify no exceptions.
        animator.setTraceName("CustomAnimTrace");
    }

    /** Tests querying active animations count. */
    @Test
    public void testGetCurrentAnimationsCount() {
        int count = ValueAnimator.getCurrentAnimationsCount();
        assertTrue(count >= 0);
    }

    /** Tests starting the animation loop on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testStart() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.start();
        assertTrue(anim.isStarted());
        anim.cancel();
    }

    /** Tests canceling the running animation on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testCancel() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.start();
        anim.cancel();
        assertFalse(anim.isRunning());
    }

    /** Tests ending the running animation on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testEnd() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.start();
        anim.end();
        assertFalse(anim.isRunning());
    }

    /** Tests pausing the running animation on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testPause() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.start();
        anim.pause();
        assertTrue(anim.isPaused());
        anim.cancel();
    }

    /** Tests resuming the paused animation on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testResume() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.start();
        anim.pause();
        anim.resume();
        assertFalse(anim.isPaused());
        anim.cancel();
    }

    /** Tests reversing the animation direction on UI thread. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testReverse() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.reverse();
        assertTrue(anim.isStarted());
        anim.cancel();
    }

    /** Tests checking if the animation supports reverse play. */
    @Test
    public void testCanReverse() {
        ValueAnimator animator = new ValueAnimator();
        assertTrue(animator.canReverse());
    }

    /** Tests checking if the animation is currently running. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsRunning() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        assertFalse(anim.isRunning());
        anim.start();
        anim.cancel();
        assertFalse(anim.isRunning());
    }

    /** Tests checking if the animation has been started. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsStarted() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        assertFalse(anim.isStarted());
        anim.start();
        assertTrue(anim.isStarted());
        anim.cancel();
    }

    /** Tests setting and getting current play time. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetCurrentPlayTime_getCurrentPlayTime() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setDuration(1000L);
        anim.setCurrentPlayTime(500L);
        assertEquals(500L, anim.getCurrentPlayTime());
    }

    /** Tests setting current animation fraction. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetCurrentFraction() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setCurrentFraction(0.5f);
        assertEquals(50f, (Float) anim.getAnimatedValue(), 0.001f);
    }

    /** Tests retrieving animated fraction. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetAnimatedFraction() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setInterpolator(null);
        anim.setCurrentFraction(0.25f);
        assertEquals(0.25f, anim.getAnimatedFraction(), 0.001f);
    }

    /** Tests retrieving animated value. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetAnimatedValue() {
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 100f);
        anim.setCurrentFraction(0.5f);
        assertEquals(50f, (Float) anim.getAnimatedValue(), 0.001f);
    }

    /** Tests retrieving animated value by property name. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetAnimatedValueByName() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("x", 0f, 100f);
        ValueAnimator anim = ValueAnimator.ofPropertyValuesHolder(pvh);
        anim.setCurrentFraction(0.5f);
        assertEquals(50f, (Float) anim.getAnimatedValue("x"), 0.001f);
    }

    /** Tests getting and setting frame delay. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetFrameDelay_setFrameDelay() {
        long orig = ValueAnimator.getFrameDelay();
        try {
            ValueAnimator.setFrameDelay(20L);
            assertEquals(20L, ValueAnimator.getFrameDelay());
        } finally {
            ValueAnimator.setFrameDelay(orig);
        }
    }

    /** Tests getting and setting custom animation handler. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetAnimationHandler_getAnimationHandler() {
        AnimationHandler handler = new AnimationHandler();
        ValueAnimator anim = new ValueAnimator();
        anim.setAnimationHandler(handler);
        assertEquals(handler, anim.getAnimationHandler());
    }

    @Test
    public void testRemoveAllUpdateListeners() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.addUpdateListener(a -> {});
        // Listener methods modify internal lists; call to verify no exceptions.
        animator.removeAllUpdateListeners();
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testDoAnimationFrame() {
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.start();
        animator.doAnimationFrame(0L);
        assertNotNull(animator);
        animator.cancel();
    }
}
