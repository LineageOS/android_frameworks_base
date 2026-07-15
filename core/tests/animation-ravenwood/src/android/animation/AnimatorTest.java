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

import java.util.ArrayList;

/** Unit tests for {@link Animator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimatorTest {

    private static class TestAnimator extends Animator {
        private long mStartDelay = 0;
        private long mDuration = 300;
        private TimeInterpolator mInterpolator = null;
        private boolean mIsRunning = false;

        @Override
        public long getStartDelay() {
            return mStartDelay;
        }

        @Override
        public void setStartDelay(long startDelay) {
            mStartDelay = startDelay;
        }

        @Override
        public Animator setDuration(long duration) {
            mDuration = duration;
            return this;
        }

        @Override
        public long getDuration() {
            return mDuration;
        }

        @Override
        public void setInterpolator(TimeInterpolator value) {
            mInterpolator = value;
        }

        @Override
        public TimeInterpolator getInterpolator() {
            return mInterpolator;
        }

        @Override
        public boolean isRunning() {
            return mIsRunning;
        }

        void setRunning(boolean running) {
            mIsRunning = running;
        }
    }

    @Test
    public void testStartCancelEnd() {
        // on a dummy animator where these methods are no-ops; consider adding an
        // These methods are empty in the target class, so we just call them.
        TestAnimator animator = new TestAnimator();
        animator.start();
        animator.cancel();
        animator.end();
    }

    @Test
    public void testPauseResumeAndIsPaused() {
        TestAnimator animator = new TestAnimator();
        assertFalse(animator.isPaused());
        animator.setRunning(true);
        animator.pause();
        assertTrue(animator.isPaused());
        animator.resume();
        assertFalse(animator.isPaused());
    }

    @Test
    public void testStartDelay() {
        TestAnimator animator = new TestAnimator();
        assertEquals(0, animator.getStartDelay());
        animator.setStartDelay(150);
        assertEquals(150, animator.getStartDelay());
    }

    @Test
    public void testDurationAndTotalDuration() {
        TestAnimator animator = new TestAnimator();
        assertEquals(300, animator.getDuration());
        assertEquals(300, animator.getTotalDuration());
        animator.setDuration(500);
        animator.setStartDelay(100);
        assertEquals(500, animator.getDuration());
        assertEquals(600, animator.getTotalDuration());
    }

    @Test
    public void testInterpolator() {
        TestAnimator animator = new TestAnimator();
        assertNull(animator.getInterpolator());
        LinearInterpolator interpolator = new LinearInterpolator();
        animator.setInterpolator(interpolator);
        assertEquals(interpolator, animator.getInterpolator());
    }

    @Test
    public void testIsRunningAndIsStarted() {
        TestAnimator animator = new TestAnimator();
        assertFalse(animator.isRunning());
        assertFalse(animator.isStarted());
        animator.setRunning(true);
        assertTrue(animator.isRunning());
        assertTrue(animator.isStarted());
    }

    @Test
    public void testListenerManagement() {
        TestAnimator animator = new TestAnimator();
        assertNull(animator.getListeners());

        AnimatorListenerAdapter listener = new AnimatorListenerAdapter() {};
        animator.addListener(listener);
        ArrayList<Animator.AnimatorListener> listeners = animator.getListeners();
        assertNotNull(listeners);
        assertEquals(1, listeners.size());

        animator.removeListener(listener);
        assertNull(animator.getListeners());
    }

    @Test
    public void testPauseListenerManagement() {
        // These methods modify internal state without public getters, so we
        // just call them to verify no exceptions are thrown.
        TestAnimator animator = new TestAnimator();
        AnimatorListenerAdapter listener = new AnimatorListenerAdapter() {};
        animator.addPauseListener(listener);
        animator.removePauseListener(listener);
    }

    @Test
    public void testRemoveAllListeners() {
        TestAnimator animator = new TestAnimator();
        AnimatorListenerAdapter listener = new AnimatorListenerAdapter() {};
        animator.addListener(listener);
        animator.addPauseListener(listener);
        animator.removeAllListeners();
        assertNull(animator.getListeners());
    }

    @Test
    public void testClone() {
        TestAnimator animator = new TestAnimator();
        animator.setDuration(400);
        animator.setStartDelay(50);
        AnimatorListenerAdapter listener = new AnimatorListenerAdapter() {};
        animator.addListener(listener);

        Animator clone = animator.clone();
        assertNotNull(clone);
        assertNotSame(animator, clone);
        assertEquals(400, clone.getDuration());
        assertEquals(50, clone.getStartDelay());
        assertNotNull(clone.getListeners());
        assertEquals(1, clone.getListeners().size());
    }

    @Test
    public void testSetupStartAndEndValues() {
        // These methods are empty in the target class, so we just call them.
        TestAnimator animator = new TestAnimator();
        animator.setupStartValues();
        animator.setupEndValues();
    }

    @Test
    public void testSetTarget() {
        // comment on an empty method.
        // This method is empty in the target class, so we just call it.
        TestAnimator animator = new TestAnimator();
        animator.setTarget(new Object());
    }

    @Test
    public void testAnimatorMethods() {
        TestAnimator animator = new TestAnimator();
        assertFalse(animator.canReverse());
        animator.setAllowRunningAsynchronously(true);
        animator.setChangingConfigurations(10);
        assertEquals(10, animator.getChangingConfigurations());
        animator.appendChangingConfigurations(20);
        assertEquals(30, animator.getChangingConfigurations());
        animator.setPostNotifyEndListenerEnabled(true);
        assertTrue(animator.isPostNotifyEndListenerEnabled());
        Animator.setBackgroundPauseDelay(100L);
        assertEquals(100L, Animator.getBackgroundPauseDelay());
        Animator.setAnimatorPausingEnabled(true);
    }

    @Test(expected = IllegalStateException.class)
    public void testReverseThrowsWhenNotSupported() {
        new TestAnimator().reverse();
    }
}
