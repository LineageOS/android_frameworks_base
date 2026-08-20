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

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link AnimationLeakDetector}.
 *
 * <p>Leak detection is time-based (a callback running for longer than one hour is considered a
 * potential leak). To avoid waiting, these tests drive a fake clock injected into the detector.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AnimationLeakDetectorTest {

    private static final long HOUR_MS = 60 * 60 * 1000;

    /** A single frame's duration (ns); frame times are monotonic vsync timestamps. */
    private static final long FRAME_NANOS = 16_000_000L;

    /** Fake, manually advanced clock (in ms) fed to the detector. */
    private long mNow = 1000;

    /** Monotonic frame time (ns), advanced once per simulated frame by {@link #tick}. */
    private long mFrameTime;

    private AnimationLeakDetector mDetector;

    /** Counts how many times a {@link Log#wtf} was reported while the test runs. */
    private int mWtfCount;
    private Log.TerribleFailureHandler mOldWtfHandler;

    @Before
    public void setUp() {
        mDetector = new AnimationLeakDetector(() -> mNow);
        // Intercept Log.wtf so leak reports are counted instead of crashing the test process.
        mOldWtfHandler = Log.setWtfHandler((tag, what, system) -> mWtfCount++);
    }

    @After
    public void tearDown() {
        if (mOldWtfHandler != null) {
            Log.setWtfHandler(mOldWtfHandler);
        }
    }

    /** Simulates one animation frame in which each of the given callbacks is dispatched. */
    private void tick(TestCallback... callbacks) {
        mFrameTime += FRAME_NANOS;
        for (TestCallback callback : callbacks) {
            mDetector.detectLeaks(callback, mFrameTime);
        }
    }

    @Test
    public void detectLeaks_belowThreshold_runsCallbackWithoutReporting() {
        TestCallback callback = new TestCallback();

        // First frame registers the start time.
        tick(callback);
        // A second frame, still well within the threshold.
        mNow += HOUR_MS / 2;
        tick(callback);

        assertWithMessage("frame callback should always run")
                .that(callback.mRunCount).isEqualTo(2);
        assertWithMessage("no leak should be reported below the threshold")
                .that(mWtfCount).isEqualTo(0);
    }

    @Test
    public void detectLeaks_aboveThreshold_runsCallbackAndReportsLeakOnce() {
        TestCallback callback = new TestCallback();

        // First frame registers the start time.
        tick(callback);
        // Cross the leak threshold on the next (consecutive) frame.
        mNow += HOUR_MS + 1;
        tick(callback);
        // Keep dispatching further consecutive frames past the threshold.
        mNow += HOUR_MS;
        tick(callback);

        assertWithMessage("frame callback should always run")
                .that(callback.mRunCount).isEqualTo(3);
        assertWithMessage("a leaking callback should be reported exactly once")
                .that(mWtfCount).isEqualTo(1);
    }

    @Test
    public void removeCallback_resetsLeakState() {
        TestCallback callback = new TestCallback();

        tick(callback);
        mNow += HOUR_MS + 1;
        tick(callback);
        assertThat(mWtfCount).isEqualTo(1);

        // Removing the callback should clear all tracking state, so the next dispatch is treated
        // as a fresh start and does not immediately re-report a leak.
        mDetector.removeCallback(callback);
        tick(callback);
        mNow += HOUR_MS / 2;
        tick(callback);

        assertWithMessage("removed callback should not report again below threshold")
                .that(mWtfCount).isEqualTo(1);
        assertThat(callback.mRunCount).isAtLeast(4);
    }

    @Test
    public void detectLeaks_tracksCallbacksIndependently() {
        TestCallback leaking = new TestCallback();
        TestCallback healthy = new TestCallback();

        // Register both on the same starting frame.
        tick(leaking, healthy);

        // Only the leaking callback keeps animating (on consecutive frames) past the threshold.
        mNow += HOUR_MS + 1;
        tick(leaking);

        assertWithMessage("only the long-running callback should be reported")
                .that(mWtfCount).isEqualTo(1);
    }

    @Test
    public void detectLeaks_resetsWindowWhenCallbackSkipsFrame() {
        TestCallback callback = new TestCallback();

        // The callback starts animating.
        tick(callback);

        // An hour passes, but on the intervening frame this callback does NOT run (a different,
        // freshly-started callback runs instead, which advances the frame clock).
        mNow += HOUR_MS + 1;
        tick(new TestCallback());

        // When the original callback runs again it has skipped a frame, so its window is reset
        // and it is treated as freshly started: no leak is reported despite the hour that passed.
        tick(callback);

        assertWithMessage("a callback that skipped a frame should have its window reset")
                .that(mWtfCount).isEqualTo(0);
    }

    /** Simple {@link AnimationHandler.AnimationFrameCallback} that counts how often it runs. */
    private static final class TestCallback implements AnimationHandler.AnimationFrameCallback {
        int mRunCount;

        @Override
        public boolean doAnimationFrame(long frameTime) {
            mRunCount++;
            return false;
        }
    }
}
