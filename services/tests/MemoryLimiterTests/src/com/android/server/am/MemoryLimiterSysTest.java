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

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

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
@LargeTest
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
     * it verifies that system_server correctly handles manual limits and correctly kills the
     * application when it exceeds its limits.
     */
    @Test
    public void testOperation() throws Exception {
        assumeTrue(TestUtils.isMemoryLimiterRunning());

        TestApp helper = TestApp.createApp();

        // Wait for the system server to act on the new process.  If ceilings are configured, the
        // cgroup limits will change from "max" to something else and the test will continue.  If
        // ceilings are not configured then the limits will stay at "max" and the test will
        // continue after the default delay (5s).
        waitUntil(() -> helper.currentMemHigh() != sProcessMemoryMax);

        // Now test the manual shell command.  This goes through system_server so it cannot be done
        // locally.  Set the limit to 975MB, which is unlikely to be confused with a value from the
        // currently running configuration file.
        long limit = 975 * MB;
        helper.setSystemManualLimit(limit);
        helper.expectMemHigh(limit);
        helper.expectSwapMax(limit);

        // Now try to exceed the limits.  Set a lower limit (40MB), otherwise the test will time
        // out as the app tries to grow.  Then grow the app and wait for the app to exit.  The
        // test completes as soon as the process exits, with a maximum wait of 120s.  The long wait
        // time accommodates the long poll cycle in the system_server MemoryLimiter.
        helper.setSystemManualLimit(40 * MB);
        helper.resize(100 * MB);
        assertTrue(helper.waitExited(120_000));
    }
}
