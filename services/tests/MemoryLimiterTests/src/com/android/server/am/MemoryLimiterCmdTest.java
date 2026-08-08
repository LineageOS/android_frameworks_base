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

import static android.os.Process.INVALID_PID;
import static android.os.Process.INVALID_UID;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.os.ShellCommand;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.am.MemoryLimiter.Limits;
import com.android.server.am.MemoryLimiter.ProcessLimits;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * The tests in this class check aspects of MemoryLimiter that do not require a test process.
 * This currently tests shell command parsing and bounds checking.  Command behavior is tested in
 * MemoryLimiterTest.
 *
 * Build/Install/Run:
 *   atest MemoryLimiterCmdTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MemoryLimiterCmdTest {

    @Rule public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    // Two convenience constants, 1MB and 1GB.
    static final long MB = 1024L * 1024;
    static final long GB = 1024L * MB;

    /**
     * A ShellCommand that uses StringBuffers for I/O.  The sole input is a command string which
     * is immediately split into words.
     */
    private static class TestCommand extends ShellCommand {
        final StringWriter mOutString = new StringWriter();
        final StringWriter mErrString = new StringWriter();

        final PrintWriter mOut = new PrintWriter(mOutString);
        final PrintWriter mErr = new PrintWriter(mErrString);

        TestCommand(String cmd) {
            init(null, null, null, null, cmd.split("\\s+"), 0);
        }
        @Override
        public PrintWriter getOutPrintWriter() {
            return mOut;
        }
        @Override
        public PrintWriter getErrPrintWriter() {
            return mErr;
        }
        // These two methods are not used in the test.
        @Override
        public int onCommand(String cmd) {
            return 0;
        }
        @Override
        public void onHelp() {
        }
        // Return the output string.
        String out() {
            return mOutString.toString();
        }
    }

    // A class to test the manual command
    static class ManualCommandTester implements AutoCloseable {
        // A single manual limit request.
        private record Request(int pid, int uid, long limit) {}

        // The MemoryLimiter service that will parse commands.
        final MemoryLimiter mService;

        // The result of the last manual command.
        Request mRequest;

        ManualCommandTester() {
            mService = new MemoryLimiter(new MemoryLimiter.ControllerDisabled() {
                @Override
                public boolean isEnabled() {
                    return true;
                }

                @Override
                public void setManualLimit(int pid, int uid, long limit) {
                    mRequest = new Request(pid, uid, limit);
                }});
        }

        public void close() throws Exception {
            mService.close();
        }

        boolean mLegacyMode = false;

        void legacyMode(boolean enable) {
            mLegacyMode = enable;
        }

        boolean manual(String args) {
            // First, clear the result.
            mRequest = null;

            // Issue the command.
            String cmd = "manual " + args;
            TestCommand parser = new TestCommand(cmd);
            int result = mService.shellCommand(null, parser);
            return result == 0;
        }

        // Issue a single manual request with an arbitrary string for the limit.
        boolean manual(Integer pid, Integer uid, String limit) {
            if ((pid == null) == (uid == null)) {
                throw new IllegalArgumentException("exactly one of pid and uid must be non-null");
            }
            if (pid != null) {
                if (mLegacyMode) {
                    return manual(String.format("%d %s", pid, limit));
                } else {
                    return manual(String.format("-p %d %s", pid, limit));
                }
            } else {
                return manual(String.format("-u %d %s", uid, limit));
            }
        }

        // Issue a single manual request with a formatted string for the limit.
        boolean manual(Integer pid, Integer uid, String fmt, long val) {
            return manual(pid, uid, String.format(fmt, val));
        }

        void expect(int pid, int uid, long limit) {
            if (pid == 0) pid = INVALID_PID;
            if (uid == 0) uid = INVALID_UID;
            assertThat(mRequest).isEqualTo(new Request(pid, uid, limit));
        }

        void expectNull() {
            assertThat(mRequest).isNull();
        }
    }

    /**
     * This test focuses on the "manual" shell command parsing, including error conditions.
     */
    @Test
    public void testManualCommand() throws Exception {
        try (ManualCommandTester tester = new ManualCommandTester()) {
            final int pid = 1000;
            final int uid = 10101;

            long limit = 10;

            // Disable legacy mode
            tester.legacyMode(false);

            assertTrue(tester.manual(pid, null, "%dMB", limit));
            tester.expect(pid, 0, limit * MB);

            assertTrue(tester.manual(pid, null, "%dGB", limit));
            tester.expect(pid, 0, limit * GB);

            // Now check that the suffixes are case-insensitive.
            assertTrue(tester.manual(pid, null, "%dgb", limit));
            tester.expect(pid, 0, limit * GB);

            assertTrue(tester.manual(pid, null, "%dgB", limit));
            tester.expect(pid, 0, limit * GB);

            assertTrue(tester.manual(pid, null, "none"));
            tester.expect(pid, 0, MemoryLimiter.LIMIT_IS_IGNORED);

            // Error conditions
            assertFalse(tester.manual(pid, null, "57XB"));
            tester.expectNull();

            assertFalse(tester.manual(pid, null, "3.5GB"));
            tester.expectNull();

            assertFalse(tester.manual(""));
            tester.expectNull();

            assertFalse(tester.manual("1000"));
            tester.expectNull();

            assertTrue(tester.manual(pid, null, "%dMB", limit));
            tester.expect(pid, 0, limit * MB);

            assertTrue(tester.manual(pid, null, "%dGB", limit));
            tester.expect(pid, 0, limit * GB);

            // Now check that the suffixes are case-insensitive.
            assertTrue(tester.manual(pid, null, "%dgb", limit));
            tester.expect(pid, 0, limit * GB);

            assertTrue(tester.manual(pid, null, "%dgB", limit));
            tester.expect(pid, 0, limit * GB);

            assertTrue(tester.manual(pid, null, "none"));
            tester.expect(pid, 0, MemoryLimiter.LIMIT_IS_IGNORED);

            // Test UID-based manual limit parsing with -u flag.
            limit = 20;
            assertTrue(tester.manual(null, uid, "%dMB", limit));
            tester.expect(0, uid, limit * MB);

            assertTrue(tester.manual(null, uid, "%dGB", limit));
            tester.expect(0, uid, limit * GB);

            assertTrue(tester.manual(null, uid, "none"));
            tester.expect(0, uid, MemoryLimiter.LIMIT_IS_IGNORED);

            // Quick tests around the back-compat limit.
            if (Flags.memoryLimiterManualCompatDisable()) {
                try {
                    tester.legacyMode(true);
                    limit = MemoryLimiter.LEGACY_MANUAL_LIMIT;
                    assertTrue(tester.manual(pid, null, "%d", limit));
                    tester.expect(pid, 0, limit);

                    limit = MemoryLimiter.LEGACY_MANUAL_LIMIT - 1;
                    assertTrue(tester.manual(pid, null, "%d", limit));
                    tester.expect(pid, 0, limit * MB);
                } finally {
                    tester.legacyMode(false);
                }
            }
        }
    }

    // A class to test the ignore command
    static class IgnoreCommandTester implements AutoCloseable {
        // A single ignore-uid request.
        private record Request(int uid, boolean ignore) {}

        // The MemoryLimiter service that will parse commands.
        final MemoryLimiter mService;

        // The result of the last ignore command.
        Request mRequest;

        IgnoreCommandTester() {
            mService = new MemoryLimiter(new MemoryLimiter.ControllerDisabled() {
                @Override
                public boolean isEnabled() {
                    return true;
                }

                @Override
                public void ignoreUid(int uid, boolean ignore) {
                    mRequest = new Request(uid, ignore);
                }});
        }

        public void close() throws Exception {
            mService.close();
        }

        boolean ignore(String args) {
            // First, clear the result.
            mRequest = null;

            // Issue the command.
            String cmd = "ignore " + args;
            TestCommand parser = new TestCommand(cmd);
            int result = mService.shellCommand(null, parser);
            return result == 0;
        }

        void expect(int uid, boolean ignore) {
            assertThat(mRequest).isEqualTo(new Request(uid, ignore));
        }

        void expectNull() {
            assertThat(mRequest).isNull();
        }
    }

    /**
     * This test focuses on the "ignore" shell command parsing, including error conditions.
     */
    @Test
    public void testIgnoreCommand() throws Exception {
        try (IgnoreCommandTester tester = new IgnoreCommandTester()) {

            int uid = 10101;

            assertTrue(tester.ignore(Integer.toString(uid)));
            tester.expect(uid, true);

            assertTrue(tester.ignore("none"));
            tester.expect(MemoryLimiter.ALL_UIDS, false);

            assertFalse(tester.ignore("1010x1"));
            tester.expectNull();
        }
    }

    // A class to test the sync and reset commands
    static class SyncCommandTester implements AutoCloseable {
        // The MemoryLimiter service that will parse commands.
        final MemoryLimiter mService;

        // A single sync request and a single reset request.
        private record Sync(int pid, int uid) {}
        private record Reset(int pid, int uid, boolean all) {}

        // The last sync and/or reset requests.
        Sync mSync;
        Reset mReset;

        SyncCommandTester() {
            mService = new MemoryLimiter(new MemoryLimiter.ControllerDisabled() {
                @Override
                public boolean isEnabled() {
                    return true;
                }

                @Override
                public boolean sync(int pid, int uid, long timeoutMs) {
                    // Do not capture the timeout.  The timeout is not configurable.
                    mSync = new Sync(pid, uid);
                    // The return here is irrelevant, as this code is only testing parsing.
                    return true;
                }

                @Override
                public void reset(int pid, int uid, boolean all) {
                    mReset = new Reset(pid, uid, all);
                }});
        }

        public void close() throws Exception {
            mService.close();
        }

        // Send a command and return the status.
        boolean cmd(String msg) {
            mSync = null;
            mReset = null;

            TestCommand parser = new TestCommand(msg);
            int result = mService.shellCommand(null, parser);
            return result == 0;
        }

        // Expect a sync message.
        void expectSync(int pid, int uid) {
            assertThat(mSync).isEqualTo(new Sync(pid, uid));
        }

        // Expect a reset message.
        void expectReset(int pid, int uid, boolean all) {
            assertThat(mReset).isEqualTo(new Reset(pid, uid, all));
        }
    }

    /**
     * This test focuses on the "ignore" shell command parsing, including error conditions.
     */
    @Test
    public void testSyncReset() throws Exception {
        try (SyncCommandTester tester = new SyncCommandTester()) {

            // Run the sync command.

            assertTrue(tester.cmd("sync"));
            tester.expectSync(INVALID_PID, INVALID_UID);

            assertTrue(tester.cmd("sync -p 30"));
            tester.expectSync(30, INVALID_UID);

            assertTrue(tester.cmd("sync -p 30 -u 70"));
            tester.expectSync(30, 70);

            assertTrue(tester.cmd("sync -p 30 -U 70"));
            tester.expectSync(30, 70);

            assertTrue(tester.cmd("sync -U 70"));
            tester.expectSync(INVALID_PID, 70);

            // Now run the reset command.

            // The command must specify a pid, a uid, or both.
            assertFalse(tester.cmd("reset"));

            assertTrue(tester.cmd("reset -p 37"));
            tester.expectReset(37, INVALID_UID, false);

            assertTrue(tester.cmd("reset -u 10101"));
            tester.expectReset(INVALID_PID, 10101, false);

            assertTrue(tester.cmd("reset -U 10101"));
            tester.expectReset(INVALID_PID, 10101, true);

            assertTrue(tester.cmd("reset -p 37 -U 10202"));
            tester.expectReset(37, 10202, true);
        }
    }

    @Test
    public void testVersionMessage() throws Exception {
        try (MemoryLimiter service = new MemoryLimiter(new MemoryLimiter.ControllerDisabled())) {
            String cmd = "status version";
            TestCommand parser = new TestCommand(cmd);
            assertThat(service.shellCommand(null, parser)).isEqualTo(0);
            // This is testing the disabled version number, which is 0.
            assertThat(parser.out().trim()).isEqualTo("0");
        }
    }

    @Test
    public void testHelpMessage() throws Exception {
        try (MemoryLimiter service = new MemoryLimiter(new MemoryLimiter.ControllerDisabled())) {
            String cmd = "help";
            TestCommand parser = new TestCommand(cmd);
            assertThat(service.shellCommand(null, parser)).isEqualTo(0);
        }
    }

    @Test
    public void testBoundsChecking() {
        final long disabled = MemoryLimiter.LIMIT_IS_DISABLED;
        assertThat(Limits.contains(disabled, disabled)).isTrue();
        assertThat(Limits.contains(disabled, 0L)).isTrue();
        assertThat(Limits.contains(disabled, 16 * GB)).isTrue();

        final long ignored = MemoryLimiter.LIMIT_IS_IGNORED;
        final @MemoryLimiter.TargetBucket int bucket = MemoryLimiter.BUCKET_IGNORED;
        assertThat(Limits.contains(ignored, ignored)).isTrue();
        assertThat(Limits.contains(disabled, ignored)).isTrue();
        assertThat(Limits.contains(ignored, disabled)).isTrue();
        assertThat(Limits.contains(ignored, 16 * GB)).isTrue();
        assertThat(Limits.contains(16 * GB, ignored)).isFalse();

        Limits big1 = new Limits(2 * GB, 1 * GB, bucket);
        Limits big2 = new Limits(2 * GB, 2 * GB, bucket);
        assertThat(big2.contains(big1)).isTrue();

        ProcessLimits pbig1 = new ProcessLimits(big1, big1, big1);
        ProcessLimits pbig2 = new ProcessLimits(big2, big2, big2);
        ProcessLimits pbig3 = new ProcessLimits(big2, big2, big2);
        assertThat(pbig2.contains(pbig1)).isTrue();
        assertThat(pbig2.contains(pbig3)).isTrue();
        assertThat(pbig3.contains(pbig2)).isTrue();

        assertThrows(IllegalArgumentException.class, () -> new Limits(-3, 10, bucket));
        assertThrows(NullPointerException.class, () -> new ProcessLimits(big1, null, big2));
    }
}
