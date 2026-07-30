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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Common utilities in the MemoryLimiter test suite.
 */
public class TestUtils {

    private static final String TAG = "MemoryLimiterTest.TestUtils";

    // The standard delay for most MemoryLimiter actions.  The value is 5s, in milliseconds.
    static final long STD_DELAY_MS = 5_000;

    // Two convenience constants, 1MB and 1GB.
    static final long MB = 1024L * 1024;
    static final long GB = 1024L * MB;

    // The memory margin granted to a process that exceeds memory.high.  The margin does not
    // affect the anon+swap limit but it gives the process extra headroom to run and possibly shed
    // memory.
    // TODO: This value is defined in the native layer and is not exposed to the Java layer except
    // right here, for these tests.  Expose the value formally or find a way to avoid relying on
    // it in tests.
    static final long MEM_MARGIN = 100 * MB;

    // The location of data files on the device.
    private static final String DATA_DIR = "/data/local/tmp/cts/memorylimiter/";

    // Return the path to a single data file.
    static String dataFile(String file) {
        return DATA_DIR + file;
    }

    // Wrap the instrumentation shell command API.
    static String shellCommand(String cmd) {
        ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                                   .executeShellCommand(cmd);
        try (var result = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            return new String(result.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.e(TAG, "Error running command: '" + cmd + "'", e);
        }
        return null;
    }

    // Spin until the predicate returns true or <timeout> milliseconds have elapsed.  Return true
    // if the predicate returned true and false on timeout.  This polls every 10ms.  The function
    // throws if the sleep() throws.
    static boolean waitUntil(BooleanSupplier f, long timeoutMs) {
        final long start = SystemClock.uptimeMillis();
        while (true) {
            if (f.getAsBoolean()) {
                return true;
            }
            final long now = SystemClock.uptimeMillis();
            if (now - start > timeoutMs) {
                return false;
            }
            SystemClock.sleep(10);
        }
    }

    // Spin with the default timeout.
    static boolean waitUntil(BooleanSupplier f) {
        return waitUntil(f, STD_DELAY_MS);
    }

    // Spin until the long value detected by the function matches the expected value.  If there is
    // no match, fail, but do so showing the actual and expected values.
    static void expectThat(LongSupplier l, long expected, long  timeoutMs) {
        if (!waitUntil(() -> l.getAsLong() == expected, timeoutMs)) {
            assertThat(l.getAsLong()).isEqualTo(expected);
        }
    }

    // Spin with the default timeout.
    static void expectThat(LongSupplier l, long expected) {
        expectThat(l, expected, STD_DELAY_MS);
    }

    // Wait for the supplier to have a value at least as large as the limit.
    static void expectAtLeast(LongSupplier l, long expected) {
        if (!waitUntil(() -> l.getAsLong() >= expected)) {
            assertThat(l.getAsLong()).isAtLeast(expected);
        }
    }

    // Wait for the supplier to have a value at least as large as the limit.
    static void expectAtMost(LongSupplier l, long expected) {
        if (!waitUntil(() -> l.getAsLong() <= expected)) {
            assertThat(l.getAsLong()).isAtMost(expected);
        }
    }

    // Prepare the helper group by allowing world access to the cgroup tree for the helper UID.
    // The UID is specific to the helper package, so there is no impact to any other functions on
    // the system.  This must be done every time the helper app is started because the cgroup path
    // disappears if there are no processes with the UID.
    static void resetCgroup(int uid) throws Exception {
        String path = String.format("/sys/fs/cgroup/apps/uid_%d", uid);
        String r = shellCommand("chmod -R a+rw " + path);
        if (r != null && !r.trim().equals("")) {
            Log.i(TAG, "unprotecting " + path + ": \"" + r + "\"");
            fail("failed to prepare cgroup");
        }
    }

    // Reset a single cgroup limit for the test app.
    static void resetCgroupLimit(int uid, String file) throws Exception {
        String src = TestUtils.dataFile("value-for-max-limit");
        String dst = String.format("/sys/fs/cgroup/apps/uid_%d/%s", uid, file);

        String r = shellCommand("cp " + src + " " + dst);
        if (r != null && !r.trim().equals("")) {
            Log.i(TAG, "resetting " + dst + ": \"" + r + "\"");
            fail("failed to reset cgroup limit");
        }
    }

    // Update the permissions on the helper group and set the uid-level limits to "max".  This is
    // useful because the kernel does not erase the uid cgroup as soon as the uid is no longer in
    // use, which means that values from one test can confuse the next test.
    static void resetCgroupFull(int uid) throws Exception {
        resetCgroup(uid);
        resetCgroupLimit(uid, "memory.high");
        resetCgroupLimit(uid, "memory.swap.max");
    }

    // Return true if MemoryLimiter is running in system_server.
    static boolean isMemoryLimiterRunning() {
        String response = shellCommand("am memory-limiter status");
        return (response != null) && response.contains("killing=true");
    }

    // Fetch the pid of a process, given the name of the process.
    static int findPid(String name) {
        String pid = shellCommand("pidof " + name).trim();
        if (pid == null || pid.equals("")) {
            return -1;
        }
        try {
            return Integer.parseInt(pid);
        } catch (NumberFormatException e) {
            Log.i(TAG, "pid for \"" + name + "\" is not a number: " + pid);
            return -1;
        }
    }

    // Fetch the uid of an application.
    static int findUid(String app) throws Exception {
        PackageManager pm = ApplicationProvider.getApplicationContext().getPackageManager();
        return pm.getApplicationInfo(app, 0).uid;
    }
}
