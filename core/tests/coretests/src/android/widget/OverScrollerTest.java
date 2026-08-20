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

package android.widget;

import static android.view.flags.Flags.FLAG_PHYSICAL_SCROLLING;
import static android.view.flags.Flags.FLAG_PHYSICAL_SCROLLING_FEATURE;
import static android.view.flags.Flags.FLAG_PHYSICAL_SCROLLING_HORIZONTAL;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link OverScroller}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class OverScrollerTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private OverScroller mScroller;
    private long mCurrentTime = 1000;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        mScroller = new OverScroller(context, null, true, () -> mCurrentTime);
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_FEATURE})
    public void testFlingFinishes() {
        // Start a fling
        mScroller.fling(0, 0, 0, 1000, 0, 0, -10000, 10000);
        assertFalse(mScroller.isFinished());

        // Fast forward 5 seconds
        mCurrentTime += 5000;

        // One call to settle the simulation, another to verify it's stopped.
        mScroller.computeScrollOffset();
        mScroller.computeScrollOffset();
        assertTrue(mScroller.isFinished());
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_HORIZONTAL})
    public void testFlingFinishesHorizontal() {
        // Start a horizontal fling
        mScroller.fling(0, 0, 1000, 0, -10000, 10000, 0, 0);
        assertFalse(mScroller.isFinished());

        // Fast forward 5 seconds
        mCurrentTime += 5000;

        // One call to settle the simulation, another to verify it's stopped.
        mScroller.computeScrollOffset();
        mScroller.computeScrollOffset();
        assertTrue(mScroller.isFinished());
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_FEATURE})
    public void testFlingHitsBoundary() {
        // Fling towards a boundary that is close (max = 100)
        mScroller.fling(0, 0, 0, 5000, 0, 0, 0, 100, 0, 100);

        // Fast forward 5 seconds
        mCurrentTime += 5000;

        // Two calls are sufficient to transition and settle
        mScroller.computeScrollOffset();
        mScroller.computeScrollOffset();

        assertTrue("Scroller should have reached the boundary", mScroller.getCurrY() >= 100);
        assertTrue(mScroller.isFinished());
    }

    @Test
    @DisableFlags(FLAG_PHYSICAL_SCROLLING_FEATURE)
    public void testFlagsDisabledFallback() {
        // This should use the regular spline scroller
        mScroller.fling(0, 0, 0, 1000, 0, 0, -10000, 10000);
        assertFalse(mScroller.isFinished());

        mCurrentTime += 5000;
        mScroller.computeScrollOffset();
        mScroller.computeScrollOffset();

        assertTrue(mScroller.isFinished());
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_FEATURE})
    public void testFlingInterruption() {
        // Start first fling
        mScroller.fling(0, 0, 0, 2000, 0, 0, -10000, 10000);
        mCurrentTime += 100;
        mScroller.computeScrollOffset();
        int positionAfterStart = mScroller.getCurrY();
        assertFalse(mScroller.isFinished());

        // Interrupt with a new fling at a different velocity
        mScroller.fling(0, positionAfterStart, 0, 1000, 0, 0, -10000, 10000);
        assertEquals("New fling should start from current position",
                positionAfterStart, mScroller.getStartY());

        // Verify it continues from there
        mCurrentTime += 100;
        mScroller.computeScrollOffset();
        assertTrue("Scroller should have moved from the interruption point",
                mScroller.getCurrY() > positionAfterStart);
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_FEATURE})
    public void testFlingDirectionality() {
        // Fling "down" (negative velocity)
        mScroller.fling(0, 0, 0, -1000, 0, 0, -10000, 10000);

        mCurrentTime += 100;
        mScroller.computeScrollOffset();
        assertTrue("Negative velocity should result in negative position delta",
                mScroller.getCurrY() < 0);
    }

    @Test
    @EnableFlags({FLAG_PHYSICAL_SCROLLING, FLAG_PHYSICAL_SCROLLING_FEATURE})
    public void testFlingBallisticContinuity() {
        // Fling towards boundary at 100
        mScroller.fling(0, 0, 0, 5000, 0, 0, 0, 100, 0, 100);

        // Advance until we hit the edge
        while (mScroller.getCurrY() < 100) {
            mCurrentTime += 16;
            if (!mScroller.computeScrollOffset()) break;
        }

        assertEquals("Should be exactly at the edge when transition occurs",
                100, mScroller.getCurrY());

        // Next frame should be in BALLISTIC overscroll (moving past 100)
        mCurrentTime += 16;
        mScroller.computeScrollOffset();
        assertTrue("Should have entered overscroll", mScroller.getCurrY() > 100);
    }
}
