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

package com.android.server.am;

import static com.android.server.am.TestUtils.waitUntil;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The tests in this class test the MemoryLimiter in system_server, which means they will exit with
 * an ASSUMPTION_FAILED status if the MemoryLimiter is disabled.  Note that it is quite common for
 * the MemoryLimiter to be disabled on any device with less than 12GB of ram.
 *
 * Build/Install/Run:
 *   atest MemoryLimiterSysTest
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MemoryLimiterSysTest {

    private static final String TAG = "MemoryLimiterSysTest";

    // A convenience constant.  1Mib.
    static final long MB = 1024L * 1024;

    // The memory assigned to a process in PROCESS_STATE_MAX.  A value of -1 is converted to "max"
    // in the native handler.
    private static final long sProcessMemoryMax = MemoryLimiter.LIMIT_IS_DISABLED;

    @BeforeClass
    public static void setUpEarly() throws Exception {
        TestApp.forceStop();
    }

    @After
    public void tearDown() throws Exception {
        TestApp.forceStop();
    }

    /**
     * This test starts the test application but instead of taking control from ActivityManager,
     * it verifies that the application's limits are set as expected. The test assumes that the
     * test app is not moved out of a foreground (visible) procstate before the memory limit is
     * checked.
     */
    @Test
    public void testOperation() throws Exception {
        assumeTrue(TestUtils.isMemoryLimiterRunning());

        TestApp helper = new TestApp();

        // Wait for the system server to set its limits.  Any limit that is not "max" is okay; it
        // means the system server knows about the test app and is ready to handle "manual"
        // commands.  The test only runs if app limits are configured not "max".
        assertTrue(waitUntil(() ->
                        helper.currentMemHigh() != sProcessMemoryMax
                        && helper.currentSwapMax() != sProcessMemoryMax, 5000));

        // Now test the manual shell command.  This goes through system_server so it cannot be done
        // locally.  Set the limit to 975MB, which is unlikely to be confused with a valid from the
        // currently running configuration file.
        int limitInMB = 975;
        helper.setSystemManualLimit(limitInMB);
        long expected = limitInMB * MB;
        helper.expectMemHigh(expected, helper.mForUid);
        helper.expectSwapMax(expected, helper.mForUid);

        // Now try to exceed the limits.  Set a lower limit (40MB), otherwise the test will time
        // out as the app tries to grow.  Then grow the app and wait for the app to exit.  The
        // test completes as soon as the process exits, with a maximum wait of 120s.
        helper.setSystemManualLimit(40);
        helper.resize(100);
        assertTrue(helper.waitExited(120_000));
    }
}
