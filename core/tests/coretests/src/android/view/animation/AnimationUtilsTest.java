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
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
public final class AnimationUtilsTest {
    private static final long FT_120HZ = 8_333_333;
    private static final long START_TIME = 10 * FT_120HZ;

    private AnimationUtils.AnimationTime mTime;
    private AnimationUtils.AnimationTime.JankHistory mJankHistory;
    private long mClock;
    private long mAnimationTime;
    private long mAccumulatedJank;

    @Before
    public void setup() {
        mTime = new AnimationUtils.AnimationTime();
        mJankHistory = new AnimationUtils.AnimationTime.JankHistory();
        mClock = START_TIME;
        mAnimationTime = 0;
        mAccumulatedJank = 0;
    }

    @Test
    public void testAnimationTime_usesUptimeWithoutChoreographer() {
        assertEquals(0, mTime.elapsedSinceAnimationStart());

        long uptime = SystemClock.uptimeNanos();
        long current = mTime.getCurrentNanos();
        // Allow some delta due to execution mTime
        assertTrue(Math.abs(current - uptime) < 1_000_000); // 1 millisecond
    }

    @Test
    public void testAnimationTime_noAdjustmentIfNotAnimating() {
        assertEquals(0, mTime.tick(START_TIME, FT_120HZ));
        assertEquals(0, mTime.elapsedSinceAnimationStart());
        assertEquals(START_TIME, mTime.getLastVsyncNanos());
        assertEquals(START_TIME, mTime.getCurrentNanos());

        assertEquals(0, mTime.tick(2 * START_TIME, FT_120HZ));
        assertEquals(0, mTime.elapsedSinceAnimationStart());
        assertEquals(2 * START_TIME, mTime.getLastVsyncNanos());
        assertEquals(2 * START_TIME, mTime.getCurrentNanos());
    }

    @Test
    public void testAnimationTime_noJank() {
        firstFrame();
        assertEquals(0, nonJankyFrame());
        assertEquals(0, nonJankyFrame());
        assertEquals(0, nonJankyFrame());
    }

    @Test
    public void testAnimationTime_smallJank() {
        firstFrame();
        assertEquals(0, nonJankyFrame());
        assertEquals(0, jankyFrame(true));
        assertEquals(0, nonJankyFrame());
    }

    @Test
    public void testAnimationTime_extraSevereJankCausesResync() {
        firstFrame();
        assertEquals(0, nonJankyFrame());
        assertEquals(5 * FT_120HZ + 1, extraSevereJankyFrame());
        assertEquals(0, nonJankyFrame());
    }

    @Test
    public void testAnimationTime_recentJankCausesResync() {
        firstFrame();
        assertEquals(0, jankyFrame(true));
        assertEquals(0, jankyFrame(true));
        assertEquals(FT_120HZ, jankyFrame(false));
        assertEquals(0, jankyFrame(true));
        assertEquals(0, nonJankyFrame());
    }

    @Test
    public void testAnimationTime_lotsOfOverallJankCausesResync() {
        firstFrame();

        // Accumulate some jank over the last 10 frames.
        for (int i = 0; i < 5; i++) {
            moreJankyFrame(true);
            nonJankyFrame(); // don't trigger recent jank logic.
        }

        // Should resync due to accumulated jank.
        assertEquals(FT_120HZ, jankyFrame(false));
    }

    @Test
    public void testJankHistory_pushingAndTotal() {
        assertEquals(0L, mJankHistory.getTotalJankOverWindow());
        long total = 0;
        for (int i = 0; i < 16; i++) { // 16 must match size of jank history.
            total += i + 1;
            assertFalse(mJankHistory.push(i + 1, FT_120HZ / 2));
            assertEquals(total, mJankHistory.getTotalJankOverWindow());
        }

        for (int i = 0; i < 16; i++) { // 16 must match size of jank history.
            total -= i + 1;
            assertFalse(mJankHistory.push(0, FT_120HZ / 2));
            assertEquals(total, mJankHistory.getTotalJankOverWindow());
        }
    }

    @Test
    public void testJankHistory_smallDifferenceIsNotTreatedAsJank() {
        for (int i = 0; i < 5; i++) {
            assertFalse(mJankHistory.push(2_000_000, FT_120HZ / 2)); // 2ms.
        }
        assertEquals(10_000_000, mJankHistory.getTotalJankOverWindow());

        mJankHistory.clear();
        assertEquals(0, mJankHistory.getTotalJankOverWindow());
    }

    @Test
    public void testJankHistory_3rdJankyFrameIsIgnored() {
        assertFalse(mJankHistory.push(FT_120HZ, FT_120HZ / 2));
        assertFalse(mJankHistory.push(FT_120HZ, FT_120HZ / 2));
        assertEquals(2 * FT_120HZ, mJankHistory.getTotalJankOverWindow());

        assertTrue(mJankHistory.push(FT_120HZ, FT_120HZ / 2)); // 3rd one should trigger resync
        assertEquals(2 * FT_120HZ, mJankHistory.getTotalJankOverWindow());
    }

    @Test
    public void testJankHistory_resetMostRecent() {
        mJankHistory.push(FT_120HZ, FT_120HZ / 2);
        assertEquals(FT_120HZ, mJankHistory.getTotalJankOverWindow());
        mJankHistory.push(FT_120HZ, FT_120HZ / 2);
        assertEquals(2 * FT_120HZ, mJankHistory.getTotalJankOverWindow());
        mJankHistory.resetMostRecent();
        assertEquals(FT_120HZ, mJankHistory.getTotalJankOverWindow());
    }

    private void firstFrame() {
        assertEquals(0, animatingFrame());
        assertTimes();
    }

    private long nonJankyFrame() {
        mClock += FT_120HZ;
        mAnimationTime += FT_120HZ;
        long resync = animatingFrame();
        assertTimes();
        return resync;
    }

    private long jankyFrame(boolean accumulates) {
        mClock += 2 * FT_120HZ;
        if (accumulates) {
            mAccumulatedJank += FT_120HZ;
            mAnimationTime += FT_120HZ;
        } else {
            mAnimationTime += 2 * FT_120HZ;
        }

        long resync = animatingFrame();
        assertTimes();
        return resync;
    }

    private long moreJankyFrame(boolean accumulates) {
        mClock += 3 * FT_120HZ;
        if (accumulates) {
            mAccumulatedJank += 2 * FT_120HZ;
            mAnimationTime += FT_120HZ;
        } else {
            mAnimationTime += 3 * FT_120HZ;
        }

        long resync = animatingFrame();
        assertTimes();
        return resync;
    }

    private long extraSevereJankyFrame() {
        mClock += 6 * FT_120HZ + 1;
        mAnimationTime += 6 * FT_120HZ + 1;

        long resync = animatingFrame();
        assertTimes();
        return resync;
    }

    private long animatingFrame() {
        long resync = mTime.tick(mClock, FT_120HZ);
        mTime.onVsyncScheduled();
        mTime.onCallbacksCompleted();

        return resync;
    }

    private void assertTimes() {
        assertEquals(mAnimationTime, mTime.elapsedSinceAnimationStart());
        assertEquals(mClock - mAccumulatedJank, mTime.getCurrentNanos());
        assertEquals(mClock, mTime.getLastVsyncNanos());
    }
}
