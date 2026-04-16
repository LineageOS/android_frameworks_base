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

package com.android.wm.shell.transition;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;

import android.view.SurfaceControl;
import android.window.WindowAnimationState;

import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.StubTransaction;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
public class AnimatingSurfaceControlTest {

    @Mock
    private SurfaceControl mLeash;

    private AnimatingSurfaceControl mAnimatingSurfaceControl;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mAnimatingSurfaceControl = new AnimatingSurfaceControl(mLeash);
    }

    @Test
    public void testInitialState() {
        WindowAnimationState state = mAnimatingSurfaceControl.getState();
        assertNotNull(state);
        assertEquals(1.0f, state.scale, 0.0f);
        assertNotNull(state.bounds);
        assertNotNull(state.velocityPxPerMs);
        assertEquals(0.0f, state.velocityPxPerMs.x, 0.0f);
        assertEquals(0.0f, state.velocityPxPerMs.y, 0.0f);
    }

    @Test
    public void testUpdateVelocity() {
        SurfaceControl.Transaction t = new StubTransaction();
        long timestamp1 = SECONDS.toNanos(1);
        mAnimatingSurfaceControl.setPosition(0, 0, t);
        mAnimatingSurfaceControl.updateAnimationState(timestamp1);

        long timestamp2 = timestamp1 + MILLISECONDS.toNanos(10);
        mAnimatingSurfaceControl.setPosition(10, 20, t);
        mAnimatingSurfaceControl.updateAnimationState(timestamp2);

        WindowAnimationState state = mAnimatingSurfaceControl.getState();
        // velocity = delta / timeDeltaMs = (10/10, 20/10) = (1.0, 2.0)
        assertEquals(1.0f, state.velocityPxPerMs.x, 0.001f);
        assertEquals(2.0f, state.velocityPxPerMs.y, 0.001f);

        // Verify bounds moved
        assertEquals(10.0f, state.bounds.left, 0.0f);
        assertEquals(20.0f, state.bounds.top, 0.0f);
    }

    @Test
    public void testSetAlpha() {
        SurfaceControl.Transaction t = new StubTransaction();
        mAnimatingSurfaceControl.setAlpha(0.5f, t);
        assertEquals(0.5f, mAnimatingSurfaceControl.getState().alpha, 0.0f);
    }

    @Test
    public void testSetVelocity_ignoresFutureEstimation() {
        SurfaceControl.Transaction t = new StubTransaction();
        mAnimatingSurfaceControl.setVelocity(5.0f, 10.0f);

        WindowAnimationState state = mAnimatingSurfaceControl.getState();
        assertEquals(5.0f, state.velocityPxPerMs.x, 0.0f);
        assertEquals(10.0f, state.velocityPxPerMs.y, 0.0f);

        mAnimatingSurfaceControl.setPosition(100, 200, t);
        mAnimatingSurfaceControl.updateAnimationState(2000);

        assertEquals(5.0f, state.velocityPxPerMs.x, 0.0f);
        assertEquals(10.0f, state.velocityPxPerMs.y, 0.0f);

        assertEquals(100.0f, state.bounds.left, 0.0f);
        assertEquals(200.0f, state.bounds.top, 0.0f);
    }

    @Test
    public void testUpdateVelocity_sameFrame() {
        SurfaceControl.Transaction t = new StubTransaction();

        long timestamp1 = 1000000000L;
        mAnimatingSurfaceControl.setPosition(0, 0, t);
        mAnimatingSurfaceControl.updateAnimationState(timestamp1);

        long timestamp2 = 1010000000L;
        mAnimatingSurfaceControl.setPosition(10, 20, t);
        mAnimatingSurfaceControl.setPosition(15, 25, t);
        mAnimatingSurfaceControl.updateAnimationState(timestamp2);

        WindowAnimationState state = mAnimatingSurfaceControl.getState();
        // Velocity should be calculated based on the LATEST position set in the frame
        // delta = (15-0, 25-0) = (15, 25)
        // timeDeltaMs = 10
        assertEquals(1.5f, state.velocityPxPerMs.x, 0.001f);
        assertEquals(2.5f, state.velocityPxPerMs.y, 0.001f);
        assertEquals(15.0f, state.bounds.left, 0.0f);
        assertEquals(25.0f, state.bounds.top, 0.0f);
    }
}
