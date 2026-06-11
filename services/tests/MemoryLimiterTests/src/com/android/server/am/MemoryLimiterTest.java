/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal;
import android.app.ApplicationExitInfo;
import android.app.UidObserver;
import android.content.Context;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.util.ArrayMap;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;

import com.android.server.am.MemoryLimiter.Configuration;
import com.android.server.am.MemoryLimiter.ControllerEnabled;
import com.android.server.am.MemoryLimiter.ControllerEnabled.LimiterEnabled;
import com.android.server.am.MemoryLimiter.Limits;
import com.android.server.am.MemoryLimiter.ProcessLimits;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * The tests in this class are hermetic MemoryLimiter tests.  The system_server MemoryLimiter is
 * instructed to ignore the test package UID before any test runs.  The tests must never depend on
 * the running system_server.
 *
 * Build/Install/Run:
 *   atest MemoryLimiterTest
 */
@LargeTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MemoryLimiterTest {

    private static final String TAG = "MemoryLimiterTest";

    @Rule public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mFlagRule = new SetFlagsRule();

    // Our context, used for sending broadcasts.
    private Context mContext = ApplicationProvider.getApplicationContext();

    // The location of data files on the device.
    private static final String DATA_DIR = "/data/local/tmp/cts/memorylimiter/";

    // Return the path to a data file.
    private static String dataFile(String file) {
        return DATA_DIR + file;
    }

    // The UID of the test application.  This can change every time the package is installed but
    // should not change for the duration of the test.
    private int mUid;

    // Two convenience constants, 1MB and 1GB, and a function to express GB as MB.
    static final long MB = 1024L * 1024;
    static final long GB = 1024L * MB;

    // The mapping between process states and sizes is arbitrary.  Constants are declared to
    // make it more obvious in the test routine just what the memory limit will be.
    @ProcessState
    private static final int PROCESS_STATE_FG = ActivityManager.PROCESS_STATE_TOP;
    @ProcessState
    private static final int PROCESS_STATE_BG = ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
    @ProcessState
    private static final int PROCESS_STATE_MAX = ActivityManager.PROCESS_STATE_PERSISTENT;

    // High limits, in MB.
    private static final int LIMIT_MEM = 100;
    private static final int LIMIT_SWAP = 50;

    // The memory assigned to a process in PROCESS_STATE_FG.
    private static final long sProcessMemoryFG = LIMIT_MEM * MB;

    // The memory assigned to a process in PROCESS_STATE_BG.
    private static final long sProcessMemoryBG = (LIMIT_MEM / 2) * MB;

    // The memory assigned to a process in PROCESS_STATE_FG.
    private static final long sProcessSwapFG = LIMIT_SWAP * MB;

    // The memory assigned to a process in PROCESS_STATE_FG.
    private static final long sProcessSwapBG = LIMIT_SWAP * MB;

    // The memory assigned to a process in PROCESS_STATE_MAX.  A value of -1 is converted to "max"
    // in the native handler.
    private static final long sProcessMemoryMax = MemoryLimiter.LIMIT_IS_DISABLED;

    // The memory that will make the process exceed mem-high.  Units are MB.
    private static final int sProcessSizeOverHigh = LIMIT_MEM + 10;

    // The memory that will make the process exceed mem-high + swap-max.  Units are MB.
    private static final int sProcessSizeOverAnon = LIMIT_MEM + LIMIT_SWAP + 10;

    // The memory margin granted to a process that exceeds memory.high.  The margin does not
    // affect the anon+swap limit but it gives the process extra headroom to run and possibly shed
    // memory.
    // TODO: This value is defined in the native layer and is not exposed to the Java layer except
    // right here, for these tests.  Expose the value formally or find a way to avoid relying on
    // it in tests.
    private static final long MEM_MARGIN = 100 * MB;

    // The limits for FG and BG processes, and the limits for an unlimited process.
    private static final Limits limitsFG = new Limits(LIMIT_MEM * MB, LIMIT_SWAP * MB);
    private static final Limits limitsBG = new Limits(LIMIT_MEM / 2 * MB, LIMIT_SWAP * MB);
    private static final Limits limitsMax = new Limits(sProcessMemoryMax, sProcessMemoryMax);

    // An Injector for testing.
    private class TestInjector extends MemoryLimiter.Injector {

        private final String mConfigFile;

        TestInjector(String config) {
            super(MemoryLimiterTest.this.mContext);
            mConfigFile = (config != null) ? dataFile(config) : super.configFile();
            Log.i(TAG, "config-file " + mConfigFile);
        }

        TestInjector() {
            this("config-testapp.xml");
        }

        @Override
        String configFile() {
            return mConfigFile;
        }

        @Override
        String getPackageNameForPid(int pid) {
            // By default return the helper package name, regardless of the pid.
            return TestApp.HELPER;
        }

        @Override
        String getPackageNameForUid(int uid) {
            // By default return the helper package name, regardless of the uid.
            return TestApp.HELPER;
        }

        // The observer.
        private UidObserver mObserver = null;

        // The sequence number for uid events.
        private int mSeqNum = 0;

        @Override
        void registerUidObserver(UidObserver o) {
            if (limitUids()) {
                mObserver = o;
            }
        }

        @Override
        void unregisterUidObserver(UidObserver o) {
            mObserver = null;
        }

        // Report a UID state change event here.  If an observer is registered, the call is
        // forwarded to the observer.
        @Override
        void reportStateChange(int uid, @ProcessState int newState) {
            // Always increment the sequence number.  This mimics system behavior in which an
            // observer registers after some number of events have already been reported.
            mSeqNum++;
            if (mObserver != null) {
                mObserver.onUidStateChanged(uid, newState, mSeqNum, 0xbeef);
            }
        }
    }

    // Take a Limiter that must be of type LimiterEnabled and return the limits for the input
    // state.  This will fail if the input limiter is not a LimiterEnabled.
    private static Limits getStateLimit(MemoryLimiter.Limiter limiter, int procState) {
        return ((LimiterEnabled) limiter).getStateLimit(procState);
    }

    // Capture over-limit events.
    private class EventCounter extends MemoryLimiter.ControllerEnabled {
        // A lock that ensures the countdown latch and the event count are consistent.
        private final Object mLock = new Object();

        // A countdown latch that tests can wait on.  This is atomic so that changes to attribute
        // made in the test thread are visible in the callback thread.
        private CountDownLatch mLatch;

        // A single over-limit event.  The limit is configured limit in bytes.  The percent is the
        // percentage of available memory represented by the limit.
        record Event(int pid, int uid, int limit, long memHigh, long swapHigh) {}

        // The events received by this counter.
        final ArrayList<Event> mEvents = new ArrayList<>();

        // The instance is created with the expected number of events.
        EventCounter(int expected) {
            super(new TestInjector("config-testapp.xml"));
            mLatch = new CountDownLatch(expected);
        }

        void reset(int expected) {
            synchronized (mLock) {
                mLatch = new CountDownLatch(expected);
                mEvents.clear();
            }
        }

        // Wait for the counter to go to zero within timeout seconds.  This cannot take the lock!
        boolean await(long timeout) {
            try {
                return mLatch.await(timeout, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Log.e(TAG, "exception while waiting for event", e);
                return false;
            }
        }

        // Return the total number of events ever received by this object.
        int eventCount() {
            synchronized (mLock) {
                return mEvents.size();
            }
        }

        // Match the n'th event.  Fail the test if there is no match.
        void expect(int index, TestApp helper, int limit, Limits expected) {
            final Event event = mEvents.get(index);
            int eventPid = mInjector.limitUids() ? 0 : helper.getPid();
            assertThat(event.pid).isEqualTo(eventPid);
            assertThat(event.uid).isEqualTo(helper.getUid());
            assertThat(event.limit).isEqualTo(limit);
            assertThat(event.memHigh).isEqualTo(expected.memHigh());
            assertThat(event.swapHigh).isEqualTo(expected.swapHigh());
        }

        // Capture an actual event.
        @Override
        public void onLimitExceeded(int pid, int uid, int type, long memHigh, long swapHigh,
                String pkg) {
            synchronized (mLock) {
                mLatch.countDown();
                mEvents.add(new Event(pid, uid, type, memHigh, swapHigh));
            }
        }

        // Complete initialization. This method launches the initialization routine and then waits
        // for initialization to complete.
        @Override
        public void onSystemReady() {
            super.onSystemReady();
            waitUntil(()-> mInitialized, 2000);
        }

        // Add the helper app to the exemption list.  This must be done before a limiter is
        // created with the helper UID and package.
        void setHelperExempt() {
            Log.i(TAG, "adding " + TestApp.HELPER + " to the exempt list");
            mExemptList.add(TestApp.HELPER);
        }

        /**
         * Fetch the status from a MemoryLimiter and return the native statistics as a hash.
         * Values that are not long are discarded.
         */
        ArrayMap<String, Long> stats() {
            // Fetch the native string.
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            dump(pw);
            pw.close();
            String statsString = sw.getBuffer().toString();

            ArrayMap<String, Long> stats = new ArrayMap<>();

            // Now dice it for the hashmap
            for (String word: statsString.split("\\s+")) {
                String[] kv = word.split("=");
                if (kv.length != 2) {
                    continue;
                }
                try {
                    stats.put(kv[0], Long.parseLong(kv[1]));
                } catch (NumberFormatException e) {
                    // Do nothing.  This is not a native statistic.
                }
            }
            return stats;
        }

        // Fetch the named statistics from the native layer.  On any error, this returns zero.
        // That simplifies the test code below.
        long stat(String key) {
            return stats().get(key);
        }
    }

    @BeforeClass
    public static void setUpEarly() throws Exception {
        TestApp.forceStop();
    }

    @Before
    public void setUp() throws Exception {
        mUid = TestApp.getHelperUid(mContext);
        TestApp.ignore(mUid, true);
        TestApp.resetCgroup(mUid);
    }

    @After
    public void tearDown() throws Exception {
        TestApp.forceStop();
        TestApp.ignore(mUid, false);
    }

    // This test will fail if MemoryLimiter fails to cover all possible process states.
    @Test
    public void testLimiterStructure() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                MemoryLimiter.Limiter limiter = controller.newLimiter();
                for (int state = ActivityManager.MIN_PROCESS_STATE;
                        state <= ActivityManager.MAX_PROCESS_STATE;
                        state++) {
                    assertThat(getStateLimit(limiter, state)).isNotNull();
                }
            }
        }
    }

    /**
     * This is the basic limiter test.  It creates a process and waits for the limiter to
     * recognize and apply limits to the process. Then it grows the process over the limit and
     * waits for memory.high over-limit event.  It checks that the over-limit event is correct and
     * that the process limit is set to the high limit plus the well-known grace factor (100MB).
     */
    @Test
    public void testLimiter() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);

                // Set the limit, grow the app, and wait for the over-limit event.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectMemHigh(sProcessMemoryFG, helper.mForUid);

                helper.resize(sProcessSizeOverHigh);
                assertTrue(counter.await(10));

                // There should be exactly one event in the counter.
                assertThat(counter.eventCount()).isEqualTo(1);
                counter.expect(0, helper, MemoryLimiter.LIMIT_TYPE_MEMORY, limitsFG);

                assertThat(helper.currentMemHigh()).isEqualTo(sProcessMemoryFG + MEM_MARGIN);
            }
        }
    }

    /**
     * This is like the {@link testLimiter} test except that it forces the test application over
     * the anon+swap limit.  It verifies that the process limits are disabled (set to "max") after
     * the anon+swap limit is hit.
     */
    @Test
    public void testLimiterAnonSwap() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);

                // Set the limit, grow the app, and wait for the over-limit event.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.resize(sProcessSizeOverHigh);
                assertTrue(counter.await(10));

                // There should be exactly one event in the counter.
                assertThat(counter.eventCount()).isEqualTo(1);
                counter.expect(0, helper, MemoryLimiter.LIMIT_TYPE_MEMORY, limitsFG);

                assertThat(helper.currentMemHigh()).isEqualTo(sProcessMemoryFG + MEM_MARGIN);
                assertThat(helper.currentSwapMax()).isEqualTo(sProcessSwapFG);

                // Grow the helper another 10M.  This should fill swap and then should exceed
                // anon+rss.
                counter.reset(1);
                helper.resize(sProcessSizeOverAnon);
                assertTrue(counter.await(300));

                // There should be one event in the counter: AnonRss
                assertThat(counter.eventCount()).isEqualTo(1);
                // The anon+swap limit.
                counter.expect(0, helper, MemoryLimiter.LIMIT_TYPE_ANON_SWAP, limitsFG);

                // The memory.high and memory.swap.high limits have been released.
                assertThat(helper.currentMemHigh()).isEqualTo(sProcessMemoryMax);
                assertThat(helper.currentSwapMax()).isEqualTo(sProcessMemoryMax);
            }
        }
    }

    /**
     * This is like {@link testLimiter} test except that the state is updated after the process
     * has been resized.  The intent is to verify that a process which rapidly increases in size
     * before the first process state change will still be limited properly.
     */
    @Test
    public void testLimiterAfter() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);

                // Grow the app by 10M, set the limit, and wait for the over-limit event.
                helper.resize(sProcessSizeOverHigh);
                helper.stateUpdated(PROCESS_STATE_FG);
                assertTrue(counter.await(10));

                // There should be exactly one event in the counter.
                assertThat(counter.eventCount()).isEqualTo(1);
                counter.expect(0, helper, MemoryLimiter.LIMIT_TYPE_MEMORY, limitsFG);
            }
        }
    }

    /**
     * This verifies the runtime flag that disables limits.  This flag is an emergency shut-off of
     * the limiter.
     */
    @Test
    public void testLimiterNoLimits() throws Exception {
        try (EventCounter counter = new EventCounter(0)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);
                // Update the process state and verify that memory.high is correct.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectMemHigh(sProcessMemoryFG, helper.mForUid);

                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectMemHigh(sProcessMemoryBG, helper.mForUid);

                // Disable limits and verify that memory.high is set to max.
                setRuntimeFlags(counter, true, null);
                assertThat(counter.mDisableLimits).isEqualTo(true);
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectMemHigh(sProcessMemoryMax, helper.mForUid);
            }
        }
    }

    /**
     * This verifies that manual limits are set properly on a process.  The first half of the test
     * verifies that the limits are set as expected.  The second half verifies that the system
     * limits cannot be exceeded by using the "manual" command.
     */
    @Test
    public void testLimiterManualUserApp() throws Exception {
        try (EventCounter counter = new EventCounter(0)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);

                final long newLimit = 45;
                helper.mLimiter.setManualLimit(newLimit /* in MB */);
                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);

                helper.expectMemHigh(newLimit * MB, helper.mForUid);
                helper.expectSwapMax(newLimit * MB, helper.mForUid);

                try {
                    helper.mLimiter.setManualLimit(MemoryLimiter.LIMIT_IS_DISABLED);
                    fail("Exceeding the system limit is not permitted");
                } catch (IllegalArgumentException e) {
                    // This is the pass condition.  The manual target cannot override the system
                    // limits.
                }
            }
        }
    }

    /**
     * Verify that processes in the exempt list have no limits set.
     */
    @Test
    public void testExemptList() throws Exception {
        try (EventCounter counter = new EventCounter(0)) {
            counter.setHelperExempt();

            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                helper.attach(counter);
                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);

                // An exempt PID/UID has max memory and max swap.
                helper.expectMemHigh(sProcessMemoryMax, helper.mForUid);
                helper.expectSwapMax(sProcessMemoryMax, helper.mForUid);

                helper.exit();
            }
        }

        // Repeat, but override the exempt process's limits.  The process should be managed with
        // the dynamic limits.
        try (EventCounter counter = new EventCounter(0)) {
            counter.setHelperExempt();

            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                TestApp helper = new TestApp();
                // Attach the helper and apply dynamic limits.
                helper.attach(counter);
                final long newLimit = 75;
                helper.mLimiter.setManualLimit(newLimit /* in MB */);
                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);

                // An exempt PID/UID has max memory and max swap.
                helper.expectMemHigh(newLimit * MB, helper.mForUid);
                helper.expectSwapMax(newLimit * MB, helper.mForUid);

                helper.exit();
            }
        }
    }

    // Compare the two fields of a Configuration to the inputs.
    private static void testConfig(Configuration cfg, long visible, long notVisible) {
        assertThat(cfg.memVisible()).isEqualTo(visible);
        assertThat(cfg.memNotVisible()).isEqualTo(notVisible);
    }

    private static void testConfig(Configuration cfg, Configuration ref) {
        testConfig(cfg, ref.memVisible(), ref.memNotVisible());
    }

    /**
     * Test that process exit is captured.
     */
    @Test
    public void testProcessExit() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            try (MemoryLimiter controller = new MemoryLimiter(counter)) {
                controller.onSystemReady();

                assertThat(counter.stat("started")).isEqualTo(0);
                assertThat(counter.stat("processes")).isEqualTo(0);

                TestApp helper = new TestApp();
                helper.attach(counter);

                // This call causes the native layer to start monitoring the process.  The process
                // is not monitored until the first time a limit is configured.
                helper.stateUpdated(PROCESS_STATE_MAX);

                BooleanSupplier ready = () -> counter.stat("processes") == 1;
                assertThat(waitUntil(ready, 4000)).isTrue();
                assertThat(counter.stat("started")).isEqualTo(1);
                assertThat(counter.stat("process-hwm")).isEqualTo(1);
                assertThat(counter.stat("watched")).isEqualTo(1);

                helper.exit();
                BooleanSupplier exit = () -> !helper.exists();
                waitUntil(exit, 4000);

                // If limitUids() is true then the "process" in the native side is monitoring the
                // UID and the process will not exit just because the helper exited.  If
                // limitUids() is false then the native "process" will disappear.
                int remaining = counter.mInjector.limitUids() ? 1 : 0;

                BooleanSupplier pidGone = () -> counter.stat("processes") == remaining;
                assertThat(waitUntil(pidGone, 4000)).isTrue();

                var stats = counter.stats();
                Log.i(TAG, counter.stats().toString());
                assertThat(stats.get("started")).isEqualTo(1);
                assertThat(stats.get("process-hwm")).isEqualTo(1);
                assertThat(stats.get("watched")).isEqualTo(1);
                assertThat(stats.get("processes")).isEqualTo(remaining);
            }
        }
    }

    @Test
    public void testXmlConfig() throws Exception {
        Configuration cfg;

        // The default case.
        cfg = MemoryLimiter.getConfiguration(null, 0);
        testConfig(cfg, MemoryLimiter.sDefaultConfig);

        // A valid configuration file that specifies the defaults.
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 10 * GB);
        testConfig(cfg, 6 * GB, 3 * GB);
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 14 * GB);
        testConfig(cfg, 8 * GB, 4 * GB);
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 8 * GB);
        assertThat(cfg).isNull();

        // Parse an invalid XML file.  There must be an error.
        try {
            cfg = MemoryLimiter.getConfiguration(dataFile("config-error.xml"), 10 * GB);
            fail("failed to detect XML parse error");
        } catch (IllegalArgumentException e) {
            // Success.
        }
    }

    /**
     * Test the statsd rate limiter.  Care is taken always to use the
     */
    @Test
    public void testStatsdAtomRateLimiter() throws Exception {
        try (EventCounter counter = new EventCounter(1)) {
            long clock = 0;

            // Start by verifying that the system allows MAX_TOKEN events at the beginning of
            // time.
            int total;
            for (total = 0; total < 100 && counter.shouldLogAtom(clock); total++) {
                // Nothing to do - this is just counting the number of permitted tokens.
            }
            assertThat(total).isEqualTo(EventCounter.MAX_TOKENS);

            // Advance the clock to 1.5 periods.  Verify that a single event is permitted.
            clock = (long) (EventCounter.TOKEN_PERIOD_MS * 1.5);
            assertThat(counter.shouldLogAtom(clock)).isTrue();
            assertThat(counter.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 1.75 periods.  Verify that no event is permitted.
            clock = (long) (EventCounter.TOKEN_PERIOD_MS * 1.75);
            assertThat(counter.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 2.5 periods.  Verify that a single event is permitted.
            clock = (long) (EventCounter.TOKEN_PERIOD_MS * 2.5);
            assertThat(counter.shouldLogAtom(clock)).isTrue();
            assertThat(counter.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 50 periods.  Verify that MAX_TOKEN events are permitted.
            clock = EventCounter.TOKEN_PERIOD_MS * 100;
            for (total = 0; total < 100 && counter.shouldLogAtom(clock); total++) {
                // Nothing to do - this is just counting the number of permitted tokens.
            }
            assertThat(total).isEqualTo(EventCounter.MAX_TOKENS);
        }
    }

    /**
     * A small helper function to cgroup data parsing for a helper.
     */
    private long[] testParsing(TestApp helper, String which) throws Exception {
        String data = helper.cgroupData(which, helper.mForUid);
        long[] expected = MemoryLimiter.testParseCgroup(which, data);
        return expected;
    }

    /**
     * Verify the native cgroup file parsing routines.  The first set of tests verifies that
     * fields are processed in order and return the expected values.
     */
    @Test
    public void testCgroupParsing() throws Exception {
        final String memEvents = """
                                 low 1
                                 high 3
                                 max 5
                                 oom 7
                                 oom_kill 9
                                 oom_group_kill 11
                                 """;
        {
            long[] expected = {1, 3, 5, 7, 9, 11};
            long[] parsed = MemoryLimiter.testParseCgroup("memory.events", memEvents);
            assertThat(Arrays.equals(expected, parsed)).isTrue();
        }

        // This is the leading fragment of a memory.stat file.  It includes all fields that the code
        // parses but not the entire file.  It includes some lines following what is parsed, just in
        // case those can cause errors.
        final String memStats = """
                                anon 110718976
                                file 1063903232
                                kernel 0
                                kernel_stack 0
                                pagetables 0
                                sec_pagetables 0
                                percpu 0
                                sock 0
                                vmalloc 0
                                shmem 2269184
                                file_mapped 671019008
                                file_dirty 0
                                file_writeback 0
                                swapcached 0
                                anon_thp 0
                                file_thp 0
                                shmem_thp 0
                                inactive_anon 85643264
                                active_anon 26238976
                                inactive_file 689344512
                                active_file 107540480
                                unevictable 265846784
                                """;
        {
            // "anon" and "shmem" are the extracted fields.
            long[] expected = {110718976, 2269184};
            long[] parsed = MemoryLimiter.testParseCgroup("memory.stat", memStats);
            assertThat(Arrays.equals(expected, parsed)).isTrue();
        }

        // Now, a negative test.  Verify that out-of-order fields are not parsed correctly.
        // Look closely: "max" and "high" have changed position.
        final String badEvents = """
                                 low 1
                                 max 5
                                 high 3
                                 oom 7
                                 oom_kill 9
                                 oom_group_kill 11
                                 """;
        {
            long[] parsed = MemoryLimiter.testParseCgroup("memory.events", badEvents);
            assertThat(parsed).isNull();
        }

        // Real-time tests: verify that the cgroup files returned from a running helper can be
        // successfully parsed.
        TestApp helper = new TestApp();
        assertThat(testParsing(helper, "memory.events")).isNotNull();
        assertThat(testParsing(helper, "memory.stat")).isNotNull();
    }

    // Set the runtime flags.  The inputs are Booleans; a null value is not pushed to the
    // controller.
    private void setRuntimeFlags(ControllerEnabled controller, Boolean limits, Boolean kill) {
        final String limitsKey = ControllerEnabled.DISABLE_LIMITS_KEY;
        final String killKey = ControllerEnabled.DISABLE_KILL_KEY;

        DeviceConfig.Properties.Builder updated =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER);
        if (limits != null) {
            updated.setBoolean(limitsKey, limits);
        }
        if (kill != null) {
            updated.setBoolean(killKey, kill);
        }
        controller.updateRuntimeFlags(updated.build());
    }

    private void validateRuntimeFlags(ControllerEnabled controller) {
        final String limitsKey = ControllerEnabled.DISABLE_LIMITS_KEY;
        final String killKey = ControllerEnabled.DISABLE_KILL_KEY;
        DeviceConfig.Properties actual =
                DeviceConfig.getProperties(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                        limitsKey, killKey);
        for (String key : actual.getKeyset()) {
            if (limitsKey.equals(key)) {
                boolean val = actual.getBoolean(key, false);
                assertThat(controller.mDisableLimits).isEqualTo(val);
            } else if (killKey.equals(key)) {
                boolean val = actual.getBoolean(key, false);
                assertThat(controller.mDisableKill).isEqualTo(val);
            }
        }
    }

    @Test
    public void testRuntimeFlags() {
        try (EventCounter counter = new EventCounter(0)) {
            assertThat(counter.mDisableKill).isEqualTo(false);
            assertThat(counter.mDisableLimits).isEqualTo(false);

            counter.onSystemReady();
            assertThat(counter.mInitialized).isTrue();

            // Verify that the values loaded reflect the current operational state of the system,
            // whatever that might be.
            validateRuntimeFlags(counter);

            // Toggle the flags and verify that they change as expected.
            setRuntimeFlags(counter, true, false);
            assertThat(counter.mDisableKill).isEqualTo(false);
            assertThat(counter.mDisableLimits).isEqualTo(true);
            setRuntimeFlags(counter, false, true);
            assertThat(counter.mDisableKill).isEqualTo(true);
            assertThat(counter.mDisableLimits).isEqualTo(false);
        }
    }

    @Test
    public void testLimitBounds() {
        final long disabled = MemoryLimiter.LIMIT_IS_DISABLED;
        assertThat(Limits.contains(disabled, disabled)).isTrue();
        assertThat(Limits.contains(disabled, 0L)).isTrue();
        assertThat(Limits.contains(disabled, 16 * GB)).isTrue();

        final long ignored = MemoryLimiter.LIMIT_IS_IGNORED;
        assertThat(Limits.contains(ignored, ignored)).isTrue();
        assertThat(Limits.contains(disabled, ignored)).isFalse();
        assertThat(Limits.contains(ignored, disabled)).isFalse();
        assertThat(Limits.contains(ignored, 16 * GB)).isFalse();
        assertThat(Limits.contains(16 * GB, ignored)).isFalse();

        Limits big1 = new Limits(2 * GB, 1 * GB);
        Limits big2 = new Limits(2 * GB, 2 * GB);
        assertThat(big2.contains(big1)).isTrue();

        ProcessLimits pbig1 = new ProcessLimits(big1, big1);
        ProcessLimits pbig2 = new ProcessLimits(big2, big2);
        ProcessLimits pbig3 = new ProcessLimits(big2, big2);
        assertThat(pbig2.contains(pbig1)).isTrue();
        assertThat(pbig2.contains(pbig3)).isTrue();
        assertThat(pbig3.contains(pbig2)).isTrue();

        try {
            new Limits(-3, 10);
            fail("Limits cannot accept a negative value");
        } catch (IllegalArgumentException e) {
            // Expected result
        }
        try {
            new ProcessLimits(new Limits(3, 3), null);
            fail("ProcessLimits cannot accept a null value");
        } catch (NullPointerException e) {
            // Expected result
        }
    }

    @RequiresFlagsEnabled(android.app.Flags.FLAG_MEMORY_LIMITER_APP_EXITINFO)
    @Test
    public void testKillProcess_withReason() throws Exception {
        final ActivityManagerInternal mockAmi = mock(ActivityManagerInternal.class);
        TestInjector injector = new TestInjector() {
            @Override
            ActivityManagerInternal getAmi() {
                return mockAmi;
            }
        };

        // We test the Injector's killProcess method directly to avoid the delay in Controller.
        injector.killProcess(1234, 10001, "MemoryLimiter:AnonSwap");

        verify(mockAmi).killProcess(eq(1234),
                eq(ApplicationExitInfo.REASON_MEMORY_LIMITER),
                eq(ApplicationExitInfo.SUBREASON_KILL_PID),
                eq("MemoryLimiter:AnonSwap"));
    }

    static {
        System.loadLibrary("servicestestjni");
    }
}
