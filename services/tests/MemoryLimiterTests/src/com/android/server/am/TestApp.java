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

import static com.android.server.am.TestUtils.shellCommand;
import static com.android.server.am.TestUtils.waitUntil;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.app.ActivityManager.ProcessState;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A class that wraps the helper application, used by the various MemoryLimiter tests.
 */
public class TestApp {

    private static final String TAG = "TestApp";

    // Our context, used for sending broadcasts.
    private Context mContext = ApplicationProvider.getApplicationContext();

    // The test application package and activity name.
    // LINT.IfChange(testapp)
    static final String HELPER =
            "com.android.memorylimitertests.apps.memorylimitertestapp";
    static final String ACTIVITY = "TestActivity";
    // LINT.ThenChange(
    // /services/tests/MemoryLimiterTests/test-app/MemoryLimiterTestApp/AndroidManifest.xml:testapp
    // )

    // The memory assigned to a process in PROCESS_STATE_MAX.  Any negative value turns into
    // maximum memory in the native handlers, but the test uses -1 for consistency.
    private static final long sProcessMemoryMax = MemoryLimiter.LIMIT_IS_DISABLED;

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

    // Fetch the uid of the helper application.
    static int getHelperUid(Context context) throws PackageManager.NameNotFoundException {
        PackageManager pm = context.getPackageManager();
        return pm.getApplicationInfo(HELPER, 0).uid;
    }

    int getHelperUid() throws PackageManager.NameNotFoundException {
        return getHelperUid(mContext);
    }

    // True if this instance is managing limits against UIDs.
    boolean mForUid = Flags.memoryLimiterUid();

    // The helper pid.  The uid is inherited from the parent.
    final int mPid;

    // The UID of the test application.  This can change every time the package is installed but
    // should not change for the duration of the test.
    final int mUid = getHelperUid();

    // The Limiter assigned to this process.
    MemoryLimiter.Limiter mLimiter;

    // The TestInjector for the Controller/Limiter.
    MemoryLimiter.Injector mInjector;

    TestApp() throws Exception {
        final String args = "-S -W --dismiss-keyguard";
        final String cmd = String.format("am start-activity %s -n %s/.%s",
                args, HELPER, ACTIVITY);
        final String ans = shellCommand(cmd);
        if (!ans.contains("LaunchState: COLD")) {
            // If the app was not launched cold then it did not initialize as expected and the
            // test cannot run.  This seems to be an issue that is not related to the feature,
            // so the test is skipped with assumption-failed rather than test-failed.  The
            // results of launching the application are logged for debugging.
            Log.i(TAG, "app failed to launch: " + ans);
            assumeTrue(ans.contains("LaunchState: COLD"));
        }

        mPid = findPid();
        if (mPid < 0) {
            throw new IllegalStateException("helper process not found");
        }
        Log.i(TAG, String.format("helper at pid=%d uid=%d", mPid, mUid));
        resetCgroup(mUid);
    }

    // Fetch the pid of the helper application.
    int findPid() {
        String pid = shellCommand("pidof " + HELPER).trim();
        if (pid == null || pid.equals("")) {
            return -1;
        }
        try {
            return Integer.parseInt(pid);
        } catch (NumberFormatException e) {
            Log.i(TAG, "helper pid not a number: " + pid);
            return -1;
        }
    }

    int getPid() {
        return mPid;
    }

    int getUid() {
        return mUid;
    }

    // Attach to the MemoryLimiter.
    MemoryLimiter.Limiter attach(MemoryLimiter.ControllerEnabled controller) {
        mInjector = controller.mInjector;
        mForUid = mInjector.limitUids();
        mLimiter = controller.newLimiter();
        mLimiter.setUid(mUid, HELPER);
        mLimiter.setPid(mPid);
        return mLimiter;
    }

    // Report a state change for the process.  Under the assumption that there is only one
    // process in the group, state changes are reported to the process and to the uid
    // observer.
    void stateUpdated(@ProcessState int newState) {
        mLimiter.onProcStateUpdated(newState);
        mInjector.reportStateChange(mUid, newState);
    }

    // Return true if the process exists.  The process must have existed for the constructor
    // to succeed, but it might no longer exist.
    boolean exists() {
        return findPid() > 0;
    }

    // Return the path to the memcg file.  A null file returns the directory.
    String cgroupFile(String file, boolean forUid) {
        String root = String.format("/sys/fs/cgroup/apps/uid_%d", mUid);
        if (!forUid) {
            root = root + String.format("/pid_%d", mPid);
        }
        if (file == null) {
            return root;
        }
        return root + "/" + file;
    }

    // Return the contents of a cgroup file, as a string.
    String cgroupData(String which, boolean forUid) throws Exception {
        // The system resets the protections of the memory.events file every time it
        // changes.  Rerun the prepare operation to ensure the data can be read.
        resetCgroup(mUid);
        String path = cgroupFile(which, forUid);
        Path filePath = Paths.get(path);

        // Always specify the Charset, e.g., UTF_8.  This may throw: allow the test to fail.
        return Files.readString(filePath, StandardCharsets.UTF_8).trim();
    }

    // Return the value from a cgroup file.  As a special case, this converts the string "max"
    // to sProcessMemoryMax (aka, -1).
    private long cgroupValue(String which, boolean forUid) {
        try {
            String value = cgroupData(which, forUid);

            // The value can be the string "max"; if so, return -1.  Otherwise, the string
            // must be a valid integer.
            if (value.equals("max")) {
                return sProcessMemoryMax;
            } else {
                return Long.parseLong(value);
            }
        } catch (Exception e) {
            fail(e.toString());
        }
        // Satisfy Java that the function actually returns a value.
        return -1;
    }

    // Return the current memory of the helper app, as reported by memcg.  This always reports
    // the pid-level memory.
    long currentMemory() throws Exception {
        return cgroupValue("memory.current", true);
    }

    // Return the current memory.high limit of the helper app, as reported by memcg.
    long currentMemHigh(boolean forUid) {
        return cgroupValue("memory.high", forUid);
    }

    long currentMemHigh() {
        Log.i(TAG, "currentMemHigh uid=" + mForUid);
        return currentMemHigh(mForUid);
    }

    // Wait for memory.high to meet some limit.  Return true if it meets the limit.
    boolean waitMemHigh(long want, boolean forUid) {
        return waitUntil(() -> currentMemHigh(forUid) == want, 10000);
    }

    // Expect that memory.high will meet the limit.  This fails if the limit is not met.  The
    // failure generates a useful failure message.
    void expectMemHigh(long want, boolean forUid) {
        if (!waitMemHigh(want, forUid)) {
            Log.i(TAG, "expectMemHigh fails for " + cgroupFile("memory.high", forUid));
            assertThat(currentMemHigh(forUid)).isEqualTo(want);
        }
    }

    // Return the current memory.swap.max limit of the helper app, as reported by memcg.
    long currentSwapMax(boolean forUid) {
        return cgroupValue("memory.swap.max", forUid);
    }

    long currentSwapMax() {
        return currentSwapMax(mForUid);
    }

    // Wait for memory.swap.max to meet some limit.  Return true if it meets the limit.
    boolean waitSwapMax(long want, boolean forUid) {
        return waitUntil(() -> currentSwapMax(forUid) == want, 5000);
    }

    // Expect that memory.swap.max meets the requested limit.
    void expectSwapMax(long want, boolean forUid) {
        if (!waitSwapMax(want, forUid)) {
            Log.i(TAG, "expectSwapMap fails for " + cgroupFile("memory.swap.max", forUid));
            assertThat(currentSwapMax(forUid)).isEqualTo(want);
        }
    }

    // Wait for the helper to be not-alive.
    boolean waitExited(long maxWaitMs) {
        return waitUntil(() -> !exists(), maxWaitMs);
    }

    // Send a request to the application to change its memory.  The size has unit MB.
    void resize(int size, int delay) {
        final Intent intent = new Intent(); // SendActivity.this, SendActivity.class);
        intent.setAction(HELPER + ".MEMORY");
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        intent.putExtra("size", size);
        intent.putExtra("delay", delay);
        mContext.sendBroadcast(intent);
    }

    void resize(int size) {
        resize(size, 0);
    }

    // Send a request to the application to exit.
    void exit() {
        final Intent intent = new Intent(); // SendActivity.this, SendActivity.class);
        intent.setAction(HELPER + ".EXIT");
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        mContext.sendBroadcast(intent);
    }

    // Configure a manual limit in the system_server limiter.  This is not to be confused with
    // setting a manual limit in the in-process limiter, which uses a direct API call.
    void setSystemManualLimit(int limitInMB) {
        shellCommand(String.format("am memory-limiter manual %d %d", getPid(), limitInMB));
    }

    // Force-stop the test app package.
    static void forceStop() {
        shellCommand("am force-stop " + HELPER);
    }

    // Ignore (or not), the test app uid.
    static void ignore(int uid, boolean blocked) {
        shellCommand("am memory-limiter ignore " + ((blocked) ? Integer.toString(uid) : "none"));
    }
}
