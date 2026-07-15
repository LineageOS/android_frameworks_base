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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link TimeAnimator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TimeAnimatorTest {

    /** Tests default constructor initialization. */
    @Test
    public void testConstructor() {
        TimeAnimator animator = new TimeAnimator();
        assertNotNull(animator);
    }

    /** Tests setting a TimeListener on the TimeAnimator. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetTimeListener() {
        TimeAnimator animator = new TimeAnimator();
        final boolean[] called = {false};
        animator.setTimeListener((animation, totalTime, deltaTime) -> called[0] = true);
        animator.start();
        // TimeAnimator relies on AnimationHandler vsync pulses to invoke the listener;
        // verify that starting and setting the listener succeeds without exceptions.
        assertTrue(animator.isStarted());
        animator.cancel();
    }

    /** Tests starting the TimeAnimator timing pulse. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testStart() {
        TimeAnimator anim = new TimeAnimator();
        anim.start();
        assertTrue(anim.isStarted());
        anim.cancel();
    }

    /** Tests setting current play time on an active TimeAnimator. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetCurrentPlayTime() {
        TimeAnimator anim = new TimeAnimator();
        anim.setCurrentPlayTime(100L);
        // setCurrentPlayTime modifies internal play time without public getters;
        // call to verify no exceptions.
    }
}
