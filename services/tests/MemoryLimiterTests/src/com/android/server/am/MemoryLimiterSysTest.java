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

import static com.android.server.am.TestUtils.MB;
import static com.android.server.am.TestUtils.waitUntil;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.MemoryBudgetManager;
import android.os.Process;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Rule;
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

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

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
     *
     * The test starts test app inflation to 100MB and then waits for the app memory to reach that
     * number.  If the app fails to reach 100MB in 60s, the test exits with ASSUMPTION FAILED.
     */
    @Test(timeout = 180_000)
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
        // out as the app tries to grow.  Then issue a "grow" command to the app and wait for it
        // to reach 80MB.  Only wait for 60s: if growth takes longer, abandon the test.  Note that
        // the process will not be killed until anon+swap exceeds 80MB (twice the manual limit).
        helper.setSystemManualLimit(40 * MB);
        helper.resize(100 * MB);
        assumeTrue(waitUntil(() -> helper.currentMemory() >= 80 * MB, 60_000));

        // The test app is close to breaching anon+swap.  Once it does breach, the event will be
        // sent to MemoryLimiter, which kills the process after a fixed, 30s delay.
        assertTrue(helper.waitExited(60_000));
    }

    // Construct a write-cgroup-file command to set memory.high to the specified value.  The pid
    // and uid come from the LimiterTarget.
    private String writeCmd(int uid, int pid, String data) {
        return String.format("am memory-limiter write-cgroup-file MemHigh %d %d %s",
                uid, pid, data);
    }

    private String writeCmd(LimiterTarget target, String data) {
        return writeCmd(target.mUid, target.mPid, data);
    }

    private String writeCmd(LimiterTarget target, long data) {
        return writeCmd(target, Long.toString(data));
    }

    // Ask MemoryLimiter to read the MemHigh cgroup file for self.
    private String readCmd(int uid, int pid) {
        if (pid != 0) {
            return String.format("am memory-limiter read-cgroup-file MemHigh %d %d", uid, pid);
        } else {
            return String.format("am memory-limiter read-cgroup-file MemHigh %d", uid);
        }
    }

    /**
     * Test the write-cgroup-file command.  This starts the test application and then instructs
     * system_server to ignore the application.  This only tests writing to memory.high.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_LIMIT_STACK)
    @Test
    public void testCgroupFileWrite() throws Exception {

        boolean limitUids = Flags.memoryLimiterUid();

        int uid = TestApp.getHelperUid();

        TestApp.ignore(uid, true);
        TestUtils.resetCgroupFull(uid);
        TestApp helper = TestApp.createApp();
        TestGroup group = helper.mGroup;

        try {
            helper.expectMemHigh(MemoryLimiter.LIMIT_IS_DISABLED);
            if (limitUids) {
                group.expectMemHigh(MemoryLimiter.LIMIT_IS_DISABLED);
            }

            long limit = 100 * MB;
            TestUtils.shellCommand(writeCmd(helper, limit));
            helper.expectMemHigh(limit);
            TestUtils.shellCommand(writeCmd(helper, "max"));
            helper.expectMemHigh(MemoryLimiter.LIMIT_IS_DISABLED);
            limit = 200 * MB;
            TestUtils.shellCommand(writeCmd(helper, limit));
            helper.expectMemHigh(limit);

            if (limitUids) {
                limit = 100 * MB;
                TestUtils.shellCommand(writeCmd(group, limit));
                group.expectMemHigh(limit);
                TestUtils.shellCommand(writeCmd(group, "max"));
                group.expectMemHigh(MemoryLimiter.LIMIT_IS_DISABLED);
                limit = 200 * MB;
                TestUtils.shellCommand(writeCmd(group, limit));
                group.expectMemHigh(limit);
            }

        } finally {
            helper.exit();
            helper.waitExited(120_000);
            TestApp.ignore(uid, false);
        }
    }

    // Compare a long memHigh budget to the string recovered via cgroup read.
    private void testMemHigh(long budget, String memHigh) {
        if (memHigh.equals("max")) {
            assertThat(budget).isEqualTo(sProcessMemoryMax);
        } else {
            assertThat(budget).isEqualTo(Long.parseLong(memHigh));
        }
    }

    /**
     * A quick check that the MemoryBudgetManager "get" APIs return plausible values.
     */
    @Test
    public void testManagerGet() {
        // A null service is okay for this test, which only validates the direct JNI calls.
        MemoryBudgetManager mgr = new MemoryBudgetManager(null);

        int uid = Process.myUid();
        int pid = Process.myPid();

        long budget;
        String memHigh;

        budget = mgr.getProcessBudgetBytes();
        memHigh = TestUtils.shellCommand(readCmd(uid, pid)).trim();
        testMemHigh(budget, memHigh);

        // Set the process budget to the received value less 10MB.
        long updated = budget - 10 * MB;
        TestUtils.shellCommand(writeCmd(uid, pid, Long.toString(updated)));
        budget = mgr.getProcessBudgetBytes();
        assertThat(budget).isEqualTo(updated);

        budget = mgr.getPackageBudgetBytes();
        memHigh = TestUtils.shellCommand(readCmd(uid, 0)).trim();
        testMemHigh(budget, memHigh);

        // Set the package budget to "max".
        TestUtils.shellCommand(writeCmd(uid, 0, "max"));
        memHigh = TestUtils.shellCommand(readCmd(uid, 0)).trim();
        assertThat(memHigh).isEqualTo("max");
        budget = mgr.getPackageBudgetBytes();
        assertThat(budget).isEqualTo(sProcessMemoryMax);
    }
}
