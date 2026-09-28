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

import static android.os.Process.INVALID_PID;

import static com.android.server.am.TestUtils.GB;
import static com.android.server.am.TestUtils.MB;
import static com.android.server.am.TestUtils.STD_DELAY_MS;
import static com.android.server.am.TestUtils.MEM_MARGIN;
import static com.android.server.am.TestUtils.dataFile;
import static com.android.server.am.TestUtils.expectAtLeast;
import static com.android.server.am.TestUtils.expectThat;
import static com.android.server.am.TestUtils.waitUntil;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal;
import android.app.ApplicationExitInfo;
import android.app.UidObserver;
import android.content.Context;
import android.content.pm.MemoryBudgetInfo;
import android.graphics.Rect;
import android.view.WindowInsets;
import android.view.WindowMetrics;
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
import com.android.server.am.MemoryLimiter.Limits;
import com.android.server.am.PmgdConfigReader.WatchedProcess;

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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

    // The UID of the test application.  This can change every time the package is installed but
    // should not change for the duration of the test.
    private int mUid;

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

    // A bit of extra memory that pushes the target process over a limit.
    private static final long MEM_EXTRA = 10 * MB;

    // The memory assigned to a process in PROCESS_STATE_FG.
    private static final long MEM_FG = LIMIT_MEM * MB;

    // The memory assigned to a process in PROCESS_STATE_BG.
    private static final long MEM_BG = (LIMIT_MEM / 2) * MB;

    // The memory assigned to a process in PROCESS_STATE_FG.
    private static final long SWAP_FG = LIMIT_SWAP * MB;

    // The memory assigned to a process in PROCESS_STATE_BG.  It is the same as the memory in the
    // foreground state.
    private static final long SWAP_BG = SWAP_FG;

    // The memory assigned to a process in PROCESS_STATE_MAX.  A value of -1 is converted to "max"
    // in the native handler.
    private static final long MEM_MAX = MemoryLimiter.LIMIT_IS_DISABLED;

    // The memory that will make the process exceed mem-high.
    private static final long MEM_OVER_HIGH = MEM_FG + MEM_EXTRA;

    // The memory that will make the process exceed mem-high + swap-max.
    private static final long MEM_OVER_ANON = MEM_FG + SWAP_FG + MEM_EXTRA;

    // The memory that makes a process about 60% of memory.high. Two processes this size will
    // exceed the 100MB mem limit but not the mem+swap limit.
    private static final long MEM_HALF_HIGH = 60 * MB;

    // The limits for an FG process.
    private static final Limits limitsFG = new Limits(LIMIT_MEM * MB, LIMIT_SWAP * MB);

    // An Injector for testing.
    private class TestInjector extends MemoryLimiter.Injector {

        private final String mConfigFile;
        private WindowMetrics mWindowMetrics = null;
        private boolean mWindowMetricsSet = false;

        TestInjector(String config) {
            super(MemoryLimiterTest.this.mContext, null);
            mConfigFile = (config != null) ? dataFile(config) : super.configFile();
            Log.i(TAG, "config-file " + mConfigFile);
        }

        TestInjector() {
            this("config-testapp.xml");
        }

        void setWindowMetrics(WindowMetrics wm) {
            mWindowMetrics = wm;
            mWindowMetricsSet = true;
        }

        @Override
        WindowMetrics getWindowMetrics() {
            return mWindowMetricsSet ? mWindowMetrics : super.getWindowMetrics();
        }

        private WindowMetricsListener mListener = null;

        @Override
        synchronized void registerWindowMetricsListener(
                @NonNull WindowMetricsListener listener) {
            mListener = listener;
        }

        @Override
        synchronized void unregisterWindowMetricsListener() {
            mListener = null;
        }

        @Override
        synchronized boolean isWindowMetricsListenerRegistered() {
            return mListener != null;
        }

        void notifyWindowMetricsChanged() {
            final WindowMetricsListener l;
            synchronized (this) {
                l = mListener;
            }
            if (l != null) {
                l.onWindowMetricsChanged();
            }
        }

        @Override
        String configFile() {
            return mConfigFile;
        }

        @Override
        boolean limitUids() {
            return true;
        }

        @Override
        List<WatchedProcess> readPmgdProcesses() {
            return List.of();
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

        @Override
        void registerUidObserver(UidObserver o) {
            TestGroup.registerUidObserver(o);
        }

        @Override
        void unregisterUidObserver(UidObserver o) {
            TestGroup.unRegisterUidObserver(o);
        }

        private boolean mIsRestrictedPcc = false;

        void setIsRestrictedPcc(boolean isRestricted) {
            mIsRestrictedPcc = isRestricted;
        }

        @Override
        boolean isRestrictedPccUid(int uid, @Nullable String packageName) {
            return mIsRestrictedPcc;
        }

        @Override
        MemoryLimiter.Limiter limiterForPid(int pid) {
            return TestApp.limiterForPid(pid);
        }

        @Override
        long memTotal() {
            // Return a very big value that any plausible vendor config will fit inside.
            return 32 * GB;
        }
    }

    // An instrumented ControllerEnabled that can capture over-limit events.
    private class TestController extends MemoryLimiter.ControllerEnabled {
        // A lock that ensures the countdown latch and the event count are consistent.
        private final Object mLock = new Object();

        // A countdown latch that tests can wait on.  This is atomic so that changes to attribute
        // made in the test thread are visible in the callback thread.
        private CountDownLatch mLatch;

        // A single over-limit event.  The limit is configured limit in bytes.  The percent is the
        // percentage of available memory represented by the limit.
        record Event(int pid, int uid, int type, long limit, @ProcessState int state) {}

        // The events received by this controller.
        final ArrayList<Event> mEvents = new ArrayList<>();

        // The instance is created with the expected number of events.
        TestController(int expected) {
            super(new TestInjector("config-testapp.xml"));
            mLatch = new CountDownLatch(expected);
        }

        // The instance is created with zero expected events and a non-existent config file.
        TestController() {
            super(new TestInjector("config-does-not-exist.xml"));
            mLatch = new CountDownLatch(0);
        }

        TestController(int expected, MemoryLimiter.Injector injector) {
            super(injector);
            mLatch = new CountDownLatch(expected);
        }

        TestInjector getTestInjector() {
            return (TestInjector) mInjector;
        }

        void reset(int expected) {
            synchronized (mLock) {
                mLatch = new CountDownLatch(expected);
                mEvents.clear();
            }
        }

        // Wait for the controller to go to zero.  This cannot take the lock!  The timeout is 5
        // seconds.
        boolean await() {
            try {
                return mLatch.await(TestUtils.STD_DELAY_MS, TimeUnit.MILLISECONDS);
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

        void expectAnonSwap(int index, LimiterTarget helper, long expected) {
            final Event event = mEvents.get(index);
            assertThat(event.pid).isAnyOf(0, helper.mPid);
            assertThat(event.uid).isEqualTo(helper.mUid);
            assertThat(event.type).isEqualTo(MemoryLimiter.LIMIT_TYPE_ANON_SWAP);
            assertThat(event.limit).isEqualTo(expected);
        }

        // Capture an actual event.
        @Override
        public void onLimitExceeded(int pid, int uid, int type, long limit, String pkg,
                @ProcessState int state) {
            if (type != MemoryLimiter.LIMIT_TYPE_ANON_SWAP) {
                // The test only evaluates AnonSwap events.
                return;
            }
            synchronized (mLock) {
                mLatch.countDown();
                mEvents.add(new Event(pid, uid, type, limit, state));
            }
        }

        // Complete initialization. This method launches the initialization routine and then waits
        // for initialization to complete.
        @Override
        public void onSystemReady() {
            super.onSystemReady();
            waitUntil(()-> mInitialized);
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
        TestGroup.reset();
        mUid = TestApp.getHelperUid();
        TestApp.ignore(mUid, true);
        TestUtils.resetCgroupFull(mUid);
        ManifestMemoryBudgets.initialize(MemoryBudgetInfo.FEATURE_UNSPECIFIED);
    }

    @After
    public void tearDown() throws Exception {
        TestApp.forceStop();
        TestApp.ignore(mUid, false);
        TestGroup.reset();
    }

    /**
     * This test ensures that MemoryLimiter covers all possible process states.
     */
    @Test
    public void testStructure() throws Exception {
        try (TestController controller = new TestController(1)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                for (int state = ActivityManager.MIN_PROCESS_STATE;
                        state <= ActivityManager.MAX_PROCESS_STATE;
                        state++) {
                    // Call the method.  If it throws, there is a failure.  This relies on the
                    // method throwing for out-of-bounds inputs.
                    MemoryLimiter.bucketForLimit(state);
                    MemoryLimiter.bucketForBudget(state);
                }
            }
        }
    }

    /**
     * This is the basic limiter test.
     *
     * 1. It creates a process and waits for the limiter to recognize and apply the initial limits
     *    to the process.
     *
     * 2. It grows the process over the memory.high limit and waits for the cgroup limits to be
     *    updated.  The cgroup memory limit is set to the high limit plus the well-known grace
     *    factor (100MB).
     *
     * 3. It grows the process over the anon+swap limit and waits for the over-limit event. It
     *    verifies that the process limits are disabled (set to "max") after the anon+swap limit
     *    is hit.
     */
    @Test
    public void testLimiter() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Grow the app and wait for the over-limit event.
                helper.resize(MEM_OVER_HIGH);
                helper.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

                // Grow the helper over the AnonSwap limit and wait for the event.
                controller.reset(1);
                helper.resize(MEM_OVER_ANON);
                assertTrue(controller.await());

                // There should be one event in the controller: AnonSwap
                assertThat(controller.eventCount()).isEqualTo(1);
                // The anon+swap limit.
                controller.expectAnonSwap(0, helper, limitsFG.anonSwap());

                // The memory.high and memory.swap.high limits have been released.
                helper.expectLimits(MEM_MAX, MEM_MAX);

                // The group did not hit its limits (because the process got there first, so the
                // group limits are unchanged.
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);
            }
        }
    }

    @Test
    public void testService() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);
                TestApp extra = TestApp.createService();
                extra.attach(service);

                // Update state and verify limits on extra process
                extra.stateUpdated(PROCESS_STATE_FG);
                extra.expectLimits(MEM_FG, SWAP_FG);

                // Grow the extra process over limit
                extra.resize(MEM_OVER_HIGH);
                extra.waitForMemory(MEM_OVER_HIGH);

                // Verify limits are increased by margin
                extra.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);

                extra.exit();
                helper.exit();
            }
        }
    }

    /**
     * Test manifest process budgets in which the fg and bg budgets are below the system ceilings.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testManifestBudgets() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long memFg = budgetFg * MB;
                final long unused = 81;
                final long budgetBg = 45;
                final long memBg = budgetBg * MB;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND),
                    new MemoryBudgetInfo(unused, MemoryBudgetInfo.STATE_PERCEPTIBLE),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Switch to the background bucket.
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(memBg, SWAP_BG);
                group.expectLimits(MEM_BG, MEM_MAX);

                // Switch back to the foreground bucket.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);
            }
        }
    }

    /**
     * Test manifest budgets with display scaling (additionalBytesPerDisplayPixel and
     * additionalMbPerDensity). Verifies that when WindowMetrics is available, the display-scaled
     * terms are included in the calculated limits.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testManifestBudgetsWithDisplayScaling() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        // Note: Linux cgroups v2 stores memory.high in page units (PAGE_SIZE), truncating
        // sub-page byte amounts upon write. We choose bounds whose area * addBytesPerPixel
        // is an exact multiple of 64KB (128 x 256 = 32,768 px * 10 = 327,680 bytes) so that
        // the expected cgroup limits are strictly page-aligned across 4KB and 16KB kernels.
        Rect bounds = new Rect(0, 0, 128, 256); // area = 32,768 px
        WindowMetrics wm = new WindowMetrics(bounds, new WindowInsets.Builder().build(), 2.5f);
        injector.setWindowMetrics(wm);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long unused = 81;
                final long budgetBg = 40;
                final long addBytesPerPixel = 10;
                final long addMbPerDensity = 2;

                // Expected calculation:
                // fg: 85 * MB + 10 * 32,768 + (long) (2 * 2.5 * MB)
                //   = 89,128,960 + 327,680 + 5,242,880 = 94,699,520 bytes.
                // bg: 40 * MB + 10 * 32,768 + (long) (2 * 2.5 * MB)
                //   = 41,943,040 + 327,680 + 5,242,880 = 47,513,600 bytes.
                final long expectedFg = budgetFg * MB + addBytesPerPixel * 32768L
                        + (long) (addMbPerDensity * 2.5f * MB);
                final long expectedBg = budgetBg * MB + addBytesPerPixel * 32768L
                        + (long) (addMbPerDensity * 2.5f * MB);

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND,
                            addBytesPerPixel, addMbPerDensity),
                    new MemoryBudgetInfo(unused, MemoryBudgetInfo.STATE_PERCEPTIBLE,
                            addBytesPerPixel, addMbPerDensity),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND,
                            addBytesPerPixel, addMbPerDensity),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(expectedFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Switch to the background bucket.
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(expectedBg, SWAP_BG);
                group.expectLimits(MEM_BG, MEM_MAX);

                // Switch back to the foreground bucket.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(expectedFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                helper.exit();
            }
        }
    }

    /**
     * Test manifest budgets when WindowMetrics is null (e.g. headless or early boot).
     * Verifies graceful fallback to base maxMb.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testManifestBudgetsWithNullWindowMetrics() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        injector.setWindowMetrics(null);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long budgetBg = 40;
                final long addBytesPerPixel = 10;
                final long addMbPerDensity = 2;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND,
                            addBytesPerPixel, addMbPerDensity),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND,
                            addBytesPerPixel, addMbPerDensity),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                helper.attach(service);

                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(budgetFg * MB, SWAP_FG);

                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(budgetBg * MB, SWAP_BG);

                helper.exit();
            }
        }
    }

    /**
     * Test that if a process starts during early boot when WindowMetrics is null, once
     * WindowMetrics becomes available, setManifest re-evaluates limits with display scaling.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testManifestBudgetsReevaluatesWhenWindowMetricsAvailable() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        injector.setWindowMetrics(null);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long budgetBg = 40;
                final long addBytesPerPixel = 10;
                final long addMbPerDensity = 2;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND,
                            addBytesPerPixel, addMbPerDensity),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND,
                            addBytesPerPixel, addMbPerDensity),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(Arrays.asList(pkg), null);

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                helper.stateUpdated(PROCESS_STATE_FG);
                group.expectLimits(budgetFg * MB, MEM_MAX);

                // WindowMetrics becomes available
                Rect bounds = new Rect(0, 0, 128, 256); // area = 32,768 px
                WindowMetrics wm = new WindowMetrics(bounds, new WindowInsets.Builder().build(),
                        2.5f);
                injector.setWindowMetrics(wm);

                // setManifest is re-invoked
                controller.mUidObserver.setManifest(helper.getUid(), manifest);

                final long expectedFg = budgetFg * MB + addBytesPerPixel * 32768L
                        + (long) (addMbPerDensity * 2.5f * MB);
                group.expectLimits(expectedFg, MEM_MAX);

                helper.exit();
            }
        }
    }

    /**
     * Test that runtime WindowMetrics changes dynamically update limits for both UID
     * groups and individual processes with display-scaled budgets.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testDynamicWindowMetricsUpdatesOnWindowResize() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        Rect initialBounds = new Rect(0, 0, 128, 256); // 32,768 px
        WindowMetrics initialWm = new WindowMetrics(initialBounds,
                new WindowInsets.Builder().build(), 2.5f);
        injector.setWindowMetrics(initialWm);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long budgetBg = 40;
                final long addBytesPerPixel = 10;
                final long addMbPerDensity = 2;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND,
                            addBytesPerPixel, addMbPerDensity),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND,
                            addBytesPerPixel, addMbPerDensity),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(Arrays.asList(pkg), Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                helper.stateUpdated(PROCESS_STATE_FG);
                final long expectedFgInitial = budgetFg * MB + addBytesPerPixel * 32768L
                        + (long) (addMbPerDensity * 2.5f * MB);
                group.expectLimits(expectedFgInitial, MEM_MAX);
                helper.expectLimits(expectedFgInitial, SWAP_FG);

                // Resize display / window dynamically
                Rect newBounds = new Rect(0, 0, 256, 256); // 65,536 px
                WindowMetrics newWm = new WindowMetrics(newBounds,
                        new WindowInsets.Builder().build(), 3.0f);
                injector.setWindowMetrics(newWm);
                injector.notifyWindowMetricsChanged();

                final long expectedFgResized = budgetFg * MB + addBytesPerPixel * 65536L
                        + (long) (addMbPerDensity * 3.0f * MB);
                group.expectLimits(expectedFgResized, MEM_MAX);
                helper.expectLimits(expectedFgResized, SWAP_FG);

                helper.exit();
                assertThat(helper.waitExited(STD_DELAY_MS)).isTrue();
            }
        }
    }

    // Constants for runtime display resize tests (80% scale factor, even-pixel alignment).
    private static final int RESIZE_SCALE_NUMERATOR = 4;
    private static final int RESIZE_SCALE_DENOMINATOR = 5;
    private static final int EVEN_PIXEL_ALIGNMENT_MASK = ~1;
    private static final String CMD_GET_DISPLAY_SIZE_FORCED =
            "settings get global display_size_forced";
    private static final String NULL_SETTING_VALUE = "null";
    private static final String CMD_WM_SIZE_PREFIX = "wm size ";
    private static final String CMD_WM_SIZE_RESET = "wm size reset";

    private static int scaleToEvenDimension(int dimension) {
        return (dimension * RESIZE_SCALE_NUMERATOR / RESIZE_SCALE_DENOMINATOR)
                & EVEN_PIXEL_ALIGNMENT_MASK;
    }

    private static void restoreDisplaySize(Rect initialBounds, boolean hadSizeOverride) {
        if (hadSizeOverride) {
            TestUtils.shellCommand(
                    CMD_WM_SIZE_PREFIX + initialBounds.width() + "x" + initialBounds.height());
        } else {
            TestUtils.shellCommand(CMD_WM_SIZE_RESET);
        }
    }

    /**
     * Test that {@link MemoryLimiter.Injector#getWindowMetrics()} reads logical display bounds
     * and density from the default display so runtime display resize callbacks observe the updated
     * DisplayInfo immediately.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testInjectorGetWindowMetricsUsesDefaultDisplay() {
        MemoryLimiter.Injector injector = new MemoryLimiter.Injector(mContext, null);
        WindowMetrics initialWm = injector.getWindowMetrics();
        assertThat(initialWm).isNotNull();
        Rect initialBounds = initialWm.getBounds();
        assertThat(initialBounds.width()).isGreaterThan(0);
        assertThat(initialBounds.height()).isGreaterThan(0);
        assertThat(initialWm.getDensity()).isGreaterThan(0f);

        String rawForcedSize = TestUtils.shellCommand(CMD_GET_DISPLAY_SIZE_FORCED);
        String initialForcedSize = rawForcedSize != null ? rawForcedSize.trim() : "";
        boolean hadSizeOverride =
                !initialForcedSize.isEmpty() && !NULL_SETTING_VALUE.equals(initialForcedSize);

        int targetWidth = scaleToEvenDimension(initialBounds.width());
        int targetHeight = scaleToEvenDimension(initialBounds.height());
        AtomicReference<WindowMetrics> callbackMetrics = new AtomicReference<>();
        injector.registerWindowMetricsListener(
                () -> callbackMetrics.set(injector.getWindowMetrics()));
        try {
            TestUtils.shellCommand(CMD_WM_SIZE_PREFIX + targetWidth + "x" + targetHeight);
            assertThat(waitUntil(() -> {
                WindowMetrics m = callbackMetrics.get();
                return m != null
                        && m.getBounds().width() == targetWidth
                        && m.getBounds().height() == targetHeight
                        && m.getDensity() == initialWm.getDensity();
            }, STD_DELAY_MS)).isTrue();

            callbackMetrics.set(null);
            restoreDisplaySize(initialBounds, hadSizeOverride);
            assertThat(waitUntil(() -> {
                WindowMetrics m = callbackMetrics.get();
                return m != null
                        && m.getBounds().width() == initialBounds.width()
                        && m.getBounds().height() == initialBounds.height()
                        && m.getDensity() == initialWm.getDensity();
            }, STD_DELAY_MS)).isTrue();
        } finally {
            injector.unregisterWindowMetricsListener();
            try {
                restoreDisplaySize(initialBounds, hadSizeOverride);
                waitUntil(() -> {
                    WindowMetrics m = injector.getWindowMetrics();
                    return m != null
                            && m.getBounds().width() == initialBounds.width()
                            && m.getBounds().height() == initialBounds.height();
                }, STD_DELAY_MS);
            } catch (Exception e) {
                Log.w(TAG, "Failed to restore display size during cleanup", e);
            }
        }
    }

    /**
     * Test the two key invariants for WindowMetrics monitoring:
     * 1. No work is done if no budget clauses are defined or active.
     * 2. All monitoring resources are torn down once budgets are deactivated or apps exit.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testWindowMetricsMonitoringInvariants() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        Rect bounds = new Rect(0, 0, 100, 200);
        WindowMetrics wm = new WindowMetrics(bounds, new WindowInsets.Builder().build(), 2.5f);
        injector.setWindowMetrics(wm);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                // Invariant 1: App with static budgets (no display scaling) does not register
                final MemoryBudgetInfo[] staticPkg = {
                    new MemoryBudgetInfo(80, MemoryBudgetInfo.STATE_FOREGROUND),
                };
                ManifestMemoryBudgets staticManifest =
                        new ManifestMemoryBudgets(Arrays.asList(staticPkg),
                                Arrays.asList(staticPkg));
                TestApp staticApp = TestApp.createApp();
                staticApp.setManifest(staticManifest);
                staticApp.attach(service);
                staticApp.stateUpdated(PROCESS_STATE_FG);
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();
                staticApp.exit();
                assertThat(staticApp.waitExited(STD_DELAY_MS)).isTrue();
                staticApp.mLimiter.setPid(INVALID_PID);
                controller.mUidObserver.onUidGone(staticApp.getUid(), true);
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();

                // App with display-scaled budgets
                final MemoryBudgetInfo[] scaledPkg = {
                    new MemoryBudgetInfo(85, MemoryBudgetInfo.STATE_FOREGROUND, 10, 2),
                };
                ManifestMemoryBudgets scaledManifest =
                        new ManifestMemoryBudgets(Arrays.asList(scaledPkg),
                                Arrays.asList(scaledPkg));
                TestApp scaledApp = TestApp.createApp();
                scaledApp.setManifest(scaledManifest);
                scaledApp.attach(service);

                // Invariant 1: Inactive state (cached) does not activate monitoring
                scaledApp.stateUpdated(ActivityManager.PROCESS_STATE_CACHED_EMPTY);
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();

                // Invariant 1: Transition to FG activates monitoring
                scaledApp.stateUpdated(PROCESS_STATE_FG);
                assertThat(injector.isWindowMetricsListenerRegistered()).isTrue();

                // Override limits deactivates monitoring
                scaledApp.mLimiter.setManualLimit(40 * MB);
                // UID limiter is still active with manifest budget
                assertThat(injector.isWindowMetricsListenerRegistered()).isTrue();
                controller.mUidObserver.setManualLimit(scaledApp.getUid(), 40 * MB);
                // Both limiters are overridden: monitoring deactivated
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();

                // Clearing override reactivates monitoring
                scaledApp.mLimiter.setManualLimit(MemoryLimiter.LIMIT_IS_IGNORED);
                assertThat(injector.isWindowMetricsListenerRegistered()).isTrue();
                controller.mUidObserver.setManualLimit(scaledApp.getUid(),
                        MemoryLimiter.LIMIT_IS_IGNORED);
                assertThat(injector.isWindowMetricsListenerRegistered()).isTrue();

                // Invariant 2: Transition to cached state tears down monitoring
                scaledApp.stateUpdated(ActivityManager.PROCESS_STATE_CACHED_ACTIVITY);
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();

                // Return to FG reactivates monitoring
                scaledApp.stateUpdated(PROCESS_STATE_FG);
                assertThat(injector.isWindowMetricsListenerRegistered()).isTrue();

                // Invariant 2: App exit tears down monitoring
                scaledApp.exit();
                assertThat(scaledApp.waitExited(STD_DELAY_MS)).isTrue();
                scaledApp.mLimiter.setPid(INVALID_PID);
                controller.mUidObserver.onUidGone(scaledApp.getUid(), true);
                assertThat(injector.isWindowMetricsListenerRegistered()).isFalse();
            }
        }
    }

    /**
     * Test that a PID limiter created before WindowMetrics was available re-evaluates
     * and scales properly when WindowMetrics updates.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testDynamicWindowMetricsUpdatesPidLimiterEarlyBoot() throws Exception {
        TestInjector injector = new TestInjector("config-testapp.xml");
        injector.setWindowMetrics(null);

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long addBytesPerPixel = 10;
                final long addMbPerDensity = 2;

                final MemoryBudgetInfo[] proc = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND,
                            addBytesPerPixel, addMbPerDensity),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(proc));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                helper.attach(service);
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(budgetFg * MB, SWAP_FG);

                // WindowMetrics becomes available
                Rect bounds = new Rect(0, 0, 128, 256); // 32,768 px
                WindowMetrics wm = new WindowMetrics(bounds, new WindowInsets.Builder().build(),
                        2.5f);
                injector.setWindowMetrics(wm);
                injector.notifyWindowMetricsChanged();

                final long expectedFg = budgetFg * MB + addBytesPerPixel * 32768L
                        + (long) (addMbPerDensity * 2.5f * MB);
                helper.expectLimits(expectedFg, SWAP_FG);

                helper.exit();
                assertThat(helper.waitExited(STD_DELAY_MS)).isTrue();
            }
        }
    }

    /**
     * Test manifest process budgets in which the fg budget is below the system ceiling and the bg
     * budget is above the ceiling.  The bg limit will be capped.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testManifestBudgetsCapped() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long memFg = budgetFg * MB;
                final long unused = 81;
                final long budgetBg = 77;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND),
                    new MemoryBudgetInfo(unused, MemoryBudgetInfo.STATE_PERCEPTIBLE),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Switch to the background bucket.  The budget exceeded the ceiling, so the
                // ceiling is still in place.
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(MEM_BG, SWAP_FG);
                group.expectLimits(MEM_BG, MEM_MAX);

                // Switch back to the foreground bucket.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);
            }
        }
    }

    /**
     * Test dynamic process budgets in which the fg and bg budgets are below the system ceilings.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testDynamicBudgets() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long memFg = budgetFg * MB;
                final long unused = 81;
                final long budgetBg = 45;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND),
                    new MemoryBudgetInfo(unused, MemoryBudgetInfo.STATE_PERCEPTIBLE),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Set a dynamic budget that is lower than the manifest budgets.
                long dynamic = 40 * MB;
                service.setProcessBudget(helper.getPid(), helper.getUid(), dynamic);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                service.setPackageBudget(group.getUid(), dynamic);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(dynamic, MEM_MAX);

                // Switch to the background bucket.
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(dynamic, SWAP_BG);
                group.expectLimits(dynamic, MEM_MAX);

                // Switch back to the foreground bucket.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(dynamic, MEM_MAX);

                // Clear the budgets and watch the limit return to the manifest level.
                service.clearProcessBudget(helper.getPid(), helper.getUid());
                service.clearPackageBudget(group.getUid());
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);
            }
        }
    }

    /**
     * Test dynamic process budgets in which the fg and bg budgets hit the system limits.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testDynamicBudgetsCapped() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                final int pid = helper.getPid();
                final int uid = helper.getUid();

                // Initialize by setting the first process state.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Set a dynamic budget that is lower than the system limits
                long dynamic = 50 * MB;
                service.setProcessBudget(pid, uid, dynamic);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                service.setPackageBudget(group.getUid(), dynamic);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(dynamic, MEM_MAX);

                // Switch to the background bucket.
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(dynamic, SWAP_BG);
                group.expectLimits(dynamic, MEM_MAX);

                // Switch back to the foreground bucket.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(dynamic, SWAP_FG);
                group.expectLimits(dynamic, MEM_MAX);

                // Now set a limit that is too large for the background case but not the
                // foreground case.
                final long between = MEM_FG - 10 * MB;
                assertThrows(MemoryLimiter.InvalidLimitsException.class,
                        () -> service.setProcessBudget(pid, uid, between));
                helper.expectLimits(between, SWAP_FG);
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(dynamic, SWAP_BG);

                helper.stateUpdated(PROCESS_STATE_FG);

                // Clear the budgets and watch the limit return to the manifest level.
                service.clearProcessBudget(pid, uid);
                service.clearPackageBudget(group.getUid());
                helper.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);
            }
        }
    }

    /**
     * Test the behavior of a process that has a budget and ceilings, and exceeds its budget and
     * then its ceiling.
     */
    @RequiresFlagsEnabled(Flags.FLAG_MEMORY_LIMITER_SETS_MEMORY_BUDGET)
    @Test
    public void testBudgetBreach() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long budgetFg = 85;
                final long memFg = budgetFg * MB;
                final long unused = 81;
                final long budgetBg = 77;

                final MemoryBudgetInfo[] pkg = {
                    new MemoryBudgetInfo(budgetFg, MemoryBudgetInfo.STATE_FOREGROUND),
                    new MemoryBudgetInfo(unused, MemoryBudgetInfo.STATE_PERCEPTIBLE),
                    new MemoryBudgetInfo(budgetBg, MemoryBudgetInfo.STATE_BACKGROUND),
                };
                ManifestMemoryBudgets manifest =
                        new ManifestMemoryBudgets(null, Arrays.asList(pkg));

                TestApp helper = TestApp.createApp();
                helper.setManifest(manifest);
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(memFg, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Grow the app and wait for evidence of the over-limit detection.
                controller.reset(1);
                helper.resize(memFg + MEM_EXTRA);
                helper.expectLimits(memFg + MEM_MARGIN, SWAP_FG);
                if (controller.mInjector.limitUids()) {
                    group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);
                } else {
                    group.expectLimits(MEM_MAX, MEM_MAX);
                }

                // Grow the helper over the AnonSwap limit and wait for the event.
                helper.resize(MEM_OVER_ANON);
                assertTrue(controller.await());

                // There should be one event in the controller: AnonSwap.  The memHigh value is
                // the budget but the anon+swap limit is the baseline from the ceilings.
                assertThat(controller.eventCount()).isEqualTo(1);
                controller.expectAnonSwap(0, helper, MEM_FG + SWAP_FG);
            }
        }
    }

    /**
     * Test that a process can grow until it is in the red zone and then shrink and exit the red
     * zone.
     */
    @Test
    public void testRecovery() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Initialize by setting the first process state
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);
                assertThat(controller.stat("red-limiter")).isEqualTo(0);
                assertThat(controller.stat("red-poll")).isEqualTo(0);

                // Grow the app and wait for the limits to reflect exceeding the MemHigh event.
                helper.resize(MEM_OVER_HIGH);
                helper.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

                // Wait for the red-limiter count to reach 2 (uid limiting).  Then wait for
                // the number of red polls to reach 3.
                long expectedLimiters = 2;
                expectThat(() -> controller.stat("red-limiter"), expectedLimiters);
                expectAtLeast(() -> controller.stat("red-poll"), 3);

                // Now shrink the test app back below the MemHigh size and verify the new limits.
                helper.resize(0);
                helper.waitForMemoryBelow(MEM_FG - MEM_MARGIN);
                helper.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // There should be no more red limiters.
                expectThat(() -> controller.stat("red-limiter"), 0);

                // Repeat the over-limit process.
                helper.resize(MEM_OVER_HIGH);
                helper.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

                // Wait for the red-limiter count to reach 2 (uid limiting).
                expectThat(() -> controller.stat("red-limiter"), expectedLimiters);

                helper.exit();
            }
        }
    }

    /**
     * Verifies that ignoring a UID while it is in the red zone correctly cleans up its
     * triggered state. This prevents memory limiter state leaks where a target is permanently
     * considered to be in the red zone and polled continuously after it is unwatched.
     */
    @Test
    public void testIgnoreDoesNotLeakUid() throws Exception {
        try (TestController controller = new TestController(0);
             MemoryLimiter service = new MemoryLimiter(controller)) {
            service.onSystemReady();

            TestApp helper = TestApp.createApp();
            TestGroup group = helper.mGroup;
            helper.attach(service);

            // Start in FG
            helper.stateUpdated(PROCESS_STATE_FG);
            helper.expectLimits(MEM_FG, SWAP_FG);
            group.expectLimits(MEM_FG, MEM_MAX);

            // Grow to enter red zone
            helper.resize(MEM_OVER_HIGH);
            helper.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);
            group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

            // Wait for both PID and UID limiters to go red
            expectThat(() -> controller.stat("red-limiter"), 2);
            expectAtLeast(() -> controller.stat("red-poll"), 3);

            // Ignore the UID (calls configureLimiter with watch=false for UID)
            service.ignoreUid(helper.mUid, true);

            // If fixed, the UID limiter is no longer red, so count drops to 1
            // (only PID remains). If leaked, it remains red (count = 2) and
            // this will time out.
            expectThat(() -> controller.stat("red-limiter"), 1);

            helper.exit();
        }
    }

    /**
     * This tests that two processes, neither of which exceeds its own limits, can together trip
     * the package limits.
     */
    @Test
    public void testUidLimits() throws Exception {
        try (TestController controller = new TestController(1)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);
                TestGroup group = helper.mGroup;
                TestApp extra = TestApp.createService();
                extra.attach(service);

                // Update state and verify limits on extra process
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG, SWAP_FG);
                extra.stateUpdated(PROCESS_STATE_FG);
                extra.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG, MEM_MAX);

                // Grow the helper and the extra by 60% of "high".  This will push the group
                // over-limit without causing the individual processes to go over-limit.
                long growth = MEM_HALF_HIGH;
                helper.resize(growth);
                extra.resize(growth);
                helper.waitForMemory(growth);
                extra.waitForMemory(growth);

                // Verify process limits have not changed but the group limits are increased by
                // margin
                helper.expectLimits(MEM_FG, SWAP_FG);
                extra.expectLimits(MEM_FG, SWAP_FG);
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

                // Grow the processes again to exceed their margin.  The individual processes are
                // meant to stay below their memHigh threshold.
                helper.resize(MEM_OVER_HIGH);
                extra.resize(MEM_OVER_HIGH);

                // Wait for the AnonRss event.
                assertTrue(controller.await());
                assertThat(controller.eventCount()).isEqualTo(1);
                controller.expectAnonSwap(0, group, limitsFG.anonSwap());

                extra.exit();
                helper.exit();
            }
        }
    }

    /**
     * Test the APIs to set and clear a budget.
     */
    @RequiresFlagsEnabled({Flags.FLAG_MEMORY_LIMITER_LIMIT_STACK, Flags.FLAG_MEMORY_LIMITER_UID})
    @Test
    public void testBudgets() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long baseline = MEM_FG;
                final long swapBaseline = SWAP_FG;

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Trigger a state update and wait for MemoryLimiter to acknowledge the change.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);

                // Set the process budget to 1/2 MEM_FG
                long budget = MEM_FG / 2;
                service.setProcessBudget(helper.getPid(), helper.getUid(), budget);
                helper.expectLimits(budget, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);

                // Clear the budget.  The limits return to the ceiling values.
                service.clearProcessBudget(helper.getPid(), helper.getUid());
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);

                // Set the package budget.  The process limits are unchanged.
                service.setPackageBudget(helper.getUid(), budget);
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(budget, MEM_MAX);

                // Clear the package budget.
                service.clearPackageBudget(helper.getUid());
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);
            }
        }
    }

    /**
     * Test the APIs to set and clear a budget, when the memory limiter has no system limits.
     */
    @RequiresFlagsEnabled({Flags.FLAG_MEMORY_LIMITER_LIMIT_STACK, Flags.FLAG_MEMORY_LIMITER_UID})
    @Test
    public void testBudgetsNoConfig() throws Exception {
        try (TestController controller = new TestController()) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                final long baseline = MEM_MAX;
                final long swapBaseline = MEM_MAX;

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Trigger a state update and wait for MemoryLimiter to acknowledge the change.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);

                // Set the process budget to 1/2 MEM_FG
                long budget = MEM_FG / 2;
                service.setProcessBudget(helper.getPid(), helper.getUid(), budget);
                helper.expectLimits(budget, MEM_MAX);
                group.expectLimits(baseline, MEM_MAX);

                // Clear the budget.  The limits return to the ceiling values.
                service.clearProcessBudget(helper.getPid(), helper.getUid());
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);

                // Set the package budget.  The process limits are unchanged.
                service.setPackageBudget(helper.getUid(), budget);
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(budget, MEM_MAX);

                // Clear the package budget.
                service.clearPackageBudget(helper.getUid());
                helper.expectLimits(baseline, swapBaseline);
                group.expectLimits(baseline, MEM_MAX);
            }
        }
    }

    /**
     * This is like {@link testLimiter} test except that the state is updated after the process
     * has been resized.  The intent is to verify that a process which rapidly increases in size
     * before the first process state change will still be limited properly.
     */
    @Test
    public void testAfterLaunch() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                TestGroup group = helper.mGroup;
                helper.attach(service);

                // Set the limit, grow the app, and wait for the over-limit event.
                helper.resize(MEM_OVER_HIGH);
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG + MEM_MARGIN, SWAP_FG);
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);

                // Grow the helper over the AnonSwap limit and wait for the event.
                controller.reset(1);
                helper.resize(MEM_OVER_ANON);
                assertTrue(controller.await());

                // There should be one event in the controller: AnonSwap
                assertThat(controller.eventCount()).isEqualTo(1);
                // The anon+swap limit.
                controller.expectAnonSwap(0, helper, limitsFG.anonSwap());

                // The memory.high and memory.swap.high limits have been released.
                helper.expectLimits(MEM_MAX, MEM_MAX);

                // The group did not hit its limits (because the process got there first, so the
                // group limits are unchanged.
                group.expectLimits(MEM_FG + MEM_MARGIN, MEM_MAX);
            }
        }
    }

    /**
     * This verifies the runtime flag that disables limits.  This flag is an emergency shut-off of
     * the limiter.
     */
    @Test
    public void testNoLimits() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);
                // Update the process state and verify that memory.high is correct.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectMemHigh(MEM_FG);

                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectMemHigh(MEM_BG);

                // Disable limits and verify that memory.high is set to max.
                setRuntimeFlags(controller, true, null);
                assertThat(controller.mDisableLimits).isEqualTo(true);
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectMemHigh(MEM_MAX);
            }
        }
    }

    /**
     * This verifies that manual limits are set properly on a process.  The first half of the test
     * verifies that the limits are set as expected.  The second half verifies that the system
     * limits cannot be exceeded by using the "manual" command.
     */
    @Test
    public void testManualLimit() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);

                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(MEM_FG, SWAP_FG);

                // Short-hand variables to make the lambdas fit in one line.
                final int pid = helper.getPid();
                final int uid = helper.getUid();

                final long newLimit = 45 * MB;
                controller.setManualLimit(pid, uid, newLimit);
                helper.expectLimits(newLimit, newLimit);

                // Setting the limit to "disabled" is not legal.
                assertThrows(IllegalArgumentException.class,
                        () -> controller.setManualLimit(pid, uid, MEM_MAX));

                // And, the limits are not changed.
                helper.expectLimits(newLimit, newLimit);

                // Setting the limit over the system limits is not legal.
                assertThrows(MemoryLimiter.InvalidLimitsException.class,
                        () -> controller.setManualLimit(pid, uid, MEM_FG * 2));

                // The limits are still not changed.
                helper.expectLimits(newLimit, newLimit);

                // Clear the limits.  They return to the system default.
                controller.setManualLimit(pid, uid, MemoryLimiter.LIMIT_IS_IGNORED);
                helper.expectLimits(MEM_FG, SWAP_FG);
            }
        }
    }

    /**
     * This verifies that budgets are set properly on a process.  The first half of the test
     * verifies that the limits are set as expected.  The second half verifies that the system
     * limits cannot be exceeded by a budget request.
     */
    @Test
    public void testBudget() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);

                final int pid = helper.getPid();
                final int uid = helper.getUid();

                final long newLimit = 45 * MB;
                service.setProcessBudget(pid, uid, newLimit);

                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(newLimit, SWAP_FG);

                assertThrows(IllegalArgumentException.class,
                        () -> service.setProcessBudget(pid, uid, MemoryLimiter.LIMIT_IS_DISABLED));
                helper.expectLimits(newLimit, SWAP_FG);

                service.clearProcessBudget(pid, uid);
                helper.expectLimits(MEM_FG, SWAP_FG);
            }
        }
    }

    /**
     * Verify that processes in the exempt list have no limits set.
     */
    @Test
    public void testExemptList() throws Exception {
        try (TestController controller = new TestController(0)) {
            controller.setHelperExempt();

            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);
                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);

                // An exempt PID/UID has max memory and max swap.
                helper.expectLimits(MEM_MAX, MEM_MAX);

                helper.exit();
            }
        }

        // Repeat, but override the exempt process's limits.  The process should be managed with
        // the dynamic limits.
        try (TestController controller = new TestController(0)) {
            controller.setHelperExempt();

            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                // Attach the helper and apply dynamic limits.
                helper.attach(service);
                final long newLimit = 75 * MB;
                controller.setManualLimit(helper.getPid(), helper.getUid(), newLimit);
                // Set the process state: this must occur once for the Limiter to assign values to
                // the target.
                helper.stateUpdated(PROCESS_STATE_FG);

                // Expect dynamic limits.
                helper.expectLimits(newLimit, newLimit);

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
        final int expectedLimiters = 2;
        try (TestController controller = new TestController(expectedLimiters)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                assertThat(controller.stat("started")).isEqualTo(0);
                assertThat(controller.stat("limiters")).isEqualTo(0);

                TestApp helper = TestApp.createApp();
                helper.attach(service);

                // This call causes the native layer to start monitoring the process.  The process
                // is not monitored until the first time a limit is configured.
                helper.stateUpdated(PROCESS_STATE_MAX);

                BooleanSupplier ready = () -> controller.stat("limiters") == expectedLimiters;
                TestUtils.expectThat(() -> controller.stat("limiters"), expectedLimiters);
                assertThat(waitUntil(ready)).isTrue();
                assertThat(controller.stat("started")).isEqualTo(expectedLimiters);
                assertThat(controller.stat("limiters-hwm")).isEqualTo(expectedLimiters);
                assertThat(controller.stat("watched")).isEqualTo(expectedLimiters);

                helper.exit();
                waitUntil(() -> !helper.exists());

                // The "process" in the native side is monitoring the UID and the process will not
                // exit just because the helper exited.
                int remaining = 1;

                BooleanSupplier pidGone = () -> controller.stat("limiters") == remaining;
                assertThat(waitUntil(pidGone)).isTrue();

                var stats = controller.stats();
                Log.i(TAG, controller.stats().toString());
                assertThat(stats.get("started")).isEqualTo(expectedLimiters);
                assertThat(stats.get("limiters-hwm")).isEqualTo(expectedLimiters);
                assertThat(stats.get("watched")).isEqualTo(expectedLimiters);
                assertThat(stats.get("limiters")).isEqualTo(remaining);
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
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 18432 * MB - 1);
        testConfig(cfg, 8 * GB, 4 * GB);
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 14336 * MB - 1);
        testConfig(cfg, 6 * GB, 3 * GB);
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 10240 * MB - 1);
        assertThat(cfg).isNull();
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 8 * GB);
        assertThat(cfg).isNull();
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 18432 * MB);
        assertThat(cfg).isNull();
        cfg = MemoryLimiter.getConfiguration(dataFile("config-default.xml"), 20 * GB);
        assertThat(cfg).isNull();

        // Parse an invalid XML file.  There must be an error.
        try {
            cfg = MemoryLimiter.getConfiguration(dataFile("config-error.xml"), 10 * GB);
            fail("failed to detect XML parse error");
        } catch (IllegalArgumentException e) {
            // Success.
        }

        // Test public/VisibleForTesting overloads and configFile resolution.
        String configFile = new MemoryLimiter.Injector(null, null).configFile();
        assertThat(configFile).isNotEmpty();
        MemoryLimiter.isMemoryLimiterSupported();
        MemoryLimiter.getConfiguration();
        MemoryLimiter.getConfiguration(10 * GB);
    }

    /**
     * Test the statsd rate limiter.  Care is taken always to use the
     */
    @Test
    public void testStatsdAtomRateLimiter() throws Exception {
        try (TestController controller = new TestController(1)) {
            long clock = 0;

            // Start by verifying that the system allows MAX_TOKEN events at the beginning of
            // time.
            int total;
            for (total = 0; total < 100 && controller.shouldLogAtom(clock); total++) {
                // Nothing to do - this is just counting the number of permitted tokens.
            }
            assertThat(total).isEqualTo(TestController.MAX_TOKENS);

            // Advance the clock to 1.5 periods.  Verify that a single event is permitted.
            clock = (long) (TestController.TOKEN_PERIOD_MS * 1.5);
            assertThat(controller.shouldLogAtom(clock)).isTrue();
            assertThat(controller.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 1.75 periods.  Verify that no event is permitted.
            clock = (long) (TestController.TOKEN_PERIOD_MS * 1.75);
            assertThat(controller.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 2.5 periods.  Verify that a single event is permitted.
            clock = (long) (TestController.TOKEN_PERIOD_MS * 2.5);
            assertThat(controller.shouldLogAtom(clock)).isTrue();
            assertThat(controller.shouldLogAtom(clock)).isFalse();

            // Advance the clock to 50 periods.  Verify that MAX_TOKEN events are permitted.
            clock = TestController.TOKEN_PERIOD_MS * 100;
            for (total = 0; total < 100 && controller.shouldLogAtom(clock); total++) {
                // Nothing to do - this is just counting the number of permitted tokens.
            }
            assertThat(total).isEqualTo(TestController.MAX_TOKENS);
        }
    }

    /**
     * A small helper function to cgroup data parsing for a helper.
     */
    private long[] testParsing(TestApp helper, String which) throws Exception {
        String data = helper.cgroupData(which);
        long[] expected = MemoryLimiter.testParseCgroup(which, data);
        return expected;
    }

    /**
     * Verify the native cgroup file parsing routines.  The first set of tests verifies that
     * fields are processed in order and return the expected values.
     */
    @Test
    public void testCgroupParsing() throws Exception {
        final String memEvents =
                """
                low 1
                high 3
                max 5
                oom 7
                oom_kill 9
                oom_group_kill 11
                """;
        {
            long[] expected = {1, 3, 5, 7, 9, 11};
            long[] parsed = MemoryLimiter.testParseCgroup("memory.events.local", memEvents);
            assertThat(Arrays.equals(expected, parsed)).isTrue();
        }

        // This is the leading fragment of a memory.stat file.  It includes all fields that the code
        // parses but not the entire file.  It includes some lines following what is parsed, just in
        // case those can cause errors.
        final String memStats =
                """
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
        final String badEvents =
                """
                low 1
                max 5
                high 3
                oom 7
                oom_kill 9
                oom_group_kill 11
                """;
        {
            long[] parsed = MemoryLimiter.testParseCgroup("memory.events.local", badEvents);
            assertThat(parsed).isNull();
        }

        // Real-time tests: verify that the cgroup files returned from a running helper can be
        // successfully parsed.
        TestApp helper = TestApp.createApp();
        assertThat(testParsing(helper, "memory.events.local")).isNotNull();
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
        try (TestController controller = new TestController(0)) {
            assertThat(controller.mDisableKill).isEqualTo(false);
            assertThat(controller.mDisableLimits).isEqualTo(false);

            controller.onSystemReady();
            assertThat(controller.mInitialized).isTrue();

            // Verify that the values loaded reflect the current operational state of the system,
            // whatever that might be.
            validateRuntimeFlags(controller);

            // Toggle the flags and verify that they change as expected.
            setRuntimeFlags(controller, true, false);
            assertThat(controller.mDisableKill).isEqualTo(false);
            assertThat(controller.mDisableLimits).isEqualTo(true);
            setRuntimeFlags(controller, false, true);
            assertThat(controller.mDisableKill).isEqualTo(true);
            assertThat(controller.mDisableLimits).isEqualTo(false);
        }
    }

    @RequiresFlagsEnabled(android.app.Flags.FLAG_MEMORY_LIMITER_APP_EXITINFO)
    @Test
    public void testKillProcess_withReason() throws Exception {
        final ActivityManagerInternal mockAmi = mock(ActivityManagerInternal.class);
        MemoryLimiter.Injector injector = new MemoryLimiter.Injector(null, null, mockAmi);

        // We test the Injector's killProcess method directly to avoid the delay in Controller.
        injector.killProcess(1234, 10001,
                new MemoryLimiter.KillRequest("MemoryLimiter:AnonSwap", false));

        verify(mockAmi).killProcess(eq(1234),
                eq(ApplicationExitInfo.REASON_MEMORY_LIMITER),
                eq(ApplicationExitInfo.SUBREASON_KILL_PID),
                eq("MemoryLimiter:AnonSwap"));

        // Test again, simulating a group kill.
        injector.killProcess(1234, 10001,
                new MemoryLimiter.KillRequest("MemoryLimiter:AnonSwap", true));

        verify(mockAmi).killProcess(eq(1234),
                eq(ApplicationExitInfo.REASON_MEMORY_LIMITER),
                eq(ApplicationExitInfo.SUBREASON_KILL_UID),
                eq("MemoryLimiter:AnonSwap"));
    }

    /**
     * Regression test for b/531593493#comment9.
     * Verifies that limits are still set correctly if the process state update
     * occurs before the PID is set on the limiter (simulating a process restart
     * where the state is resolved before the PID is registered).
     */
    @Test
    public void testRaceStateUpdateBeforePid() throws Exception {
        try (TestController controller = new TestController(0)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);
                MemoryLimiter.Limiter limiter = helper.mLimiter;

                // 1. State update happens first (when PID is not set in limiter yet)
                limiter.onProcStateUpdated(PROCESS_STATE_FG);

                // 2. PID is set later
                limiter.setPid(helper.getPid());

                // 3. Verify limits are set.
                helper.expectLimits(MEM_FG, SWAP_FG);

                helper.exit();
            }
        }
    }

    @Test
    public void testPmgdConfigParsing() throws Exception {
        MemoryLimiter.Injector injector = new TestInjector("config-testapp.xml") {
            @Override
            List<WatchedProcess> readPmgdProcesses() {
                return PmgdConfigReader.readPmgdProcesses(dataFile("pmgd-config-test.json"));
            }
        };

        try (TestController controller = new TestController(0, injector)) {
            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                String[] exempt = new String[0];
                exempt = controller.mExemptList.toArray(exempt);

                assertThat(exempt).asList()
                        .containsAtLeast("com.android.systemui", "system_server");
            }
        }
    }

    @Test
    public void testRestrictedPccLimits() throws Exception {
        try (TestController controller = new TestController(0)) {
            controller.getTestInjector().setIsRestrictedPcc(true);

            try (MemoryLimiter service = new MemoryLimiter(controller)) {
                service.onSystemReady();

                TestApp helper = TestApp.createApp();
                helper.attach(service);

                // 1. FG state
                helper.stateUpdated(PROCESS_STATE_FG);
                helper.expectLimits(100 * MB, 100 * MB);

                // 2. BG state
                helper.stateUpdated(PROCESS_STATE_BG);
                helper.expectLimits(100 * MB, 100 * MB);

                helper.exit();
            }
        }
    }

    static {
        System.loadLibrary("servicestestjni");
    }
}
