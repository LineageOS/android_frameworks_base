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

package android.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.os.SystemClock;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link InsetsAnimationThread}.
 *
 * <p>Build/Install/Run:
 *  atest FrameworksCoreTests:InsetsAnimationThreadTest
 *
 * <p>This test class is a part of Window Manager Service tests and specified in
 * {@link com.android.server.wm.test.filters.FrameworksTestsFilter}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
public class InsetsAnimationThreadTest {

    @Test
    public void testKeepAlive() {
        // Test keepAlive before calling release.
        final InsetsAnimationThread t1 = InsetsAnimationThread.get();
        InsetsAnimationThread.keepAlive(300 /* durationMs */);
        InsetsAnimationThread.release();
        SystemClock.sleep(200 /* ms */);
        assertEquals("The thread must be the same.", t1, InsetsAnimationThread.get());
        SystemClock.sleep(200 /* ms */);
        assertNotEquals("The first thread must be released.", t1, InsetsAnimationThread.get());

        // Test keepAlive while releasing is in progress.
        final InsetsAnimationThread t2 = InsetsAnimationThread.get();
        InsetsAnimationThread.keepAlive(300 /* durationMs */);
        InsetsAnimationThread.release();
        SystemClock.sleep(200 /* ms */);
        InsetsAnimationThread.keepAlive(300 /* durationMs */);
        SystemClock.sleep(200 /* ms */);
        assertEquals("The thread must be the same.", t2, InsetsAnimationThread.get());
        SystemClock.sleep(200 /* ms */);
        assertNotEquals("The second thread must be released.", t2, InsetsAnimationThread.get());
    }
}
