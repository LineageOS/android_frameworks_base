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

import static org.junit.Assume.assumeTrue;

import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;

import com.android.memorylimitertests.apps.memorylimitertestapp.TestActivity;
import com.android.memorylimitertests.apps.memorylimitertestapp.TestService;

import java.util.HashMap;

/**
 * A class that wraps the helper application, used by the various MemoryLimiter tests.
 */
public class TestApp extends LimiterTarget {

    static final String TAG = "MemoryLimiterTest";

    // Our context, used for sending broadcasts.
    private static Context sContext = ApplicationProvider.getApplicationContext();

    // The test application package.
    static final String HELPER = TestActivity.class.getPackageName();

    // A global list of test apps.  This is used by the TestInjector to find the limiter for a
    // pid.
    static HashMap<Integer, TestApp> sApps = new HashMap<>();

    // The group to which this application belongs.
    final TestGroup mGroup;

    // The name of the process.
    final String mProcessName;

    // The current process state of the process.  This is not the real life-cycle state of the
    // real process, but it is the process state that is known to the MemoryLimiter feature.
    @ProcessState int mState = ActivityManager.PROCESS_STATE_NONEXISTENT;

    // The Limiter assigned to this process.
    MemoryLimiter.Limiter mLimiter;

    // Some test configuration parameters.

    // The manifest budgets information for the test app.  This must be set before the app is
    // attached to the controller to be effective.
    private ManifestMemoryBudgets mManifest = null;

    private TestApp(int uid, int pid, String name) {
        super(uid, pid);
        mGroup = TestGroup.getTestGroup(mUid);
        mGroup.add(this);
        mProcessName = name;
        sApps.put(pid, this);
    }

    // Create a new test app process.
    static TestApp createApp() throws Exception {
        final String args = "-S -W --dismiss-keyguard";
        final String cmd = String.format("am start-activity %s -n %s/.%s",
                args, HELPER, TestActivity.class.getSimpleName());
        final String ans = shellCommand(cmd);
        if (!ans.contains("LaunchState: COLD")) {
            // If the app was not launched cold then it did not initialize as expected and the
            // test cannot run.  This seems to be an issue that is not related to the feature,
            // so the test is skipped with assumption-failed rather than test-failed.  The
            // results of launching the application are logged for debugging.
            Log.i(TAG, "app failed to launch: " + ans);
            assumeTrue(ans.contains("LaunchState: COLD"));
        }

        String name = HELPER;

        if (!waitUntil(() -> TestUtils.findPid(name) > 0)) {
            throw new IllegalStateException("helper process failed to start");
        }

        int uid = TestUtils.findUid(name);
        int pid = TestUtils.findPid(name);
        if (pid < 0) {
            throw new IllegalStateException("helper process not found");
        }
        Log.i(TAG, String.format("helper at pid=%d uid=%d", pid, uid));
        TestUtils.resetCgroup(uid);
        return new TestApp(uid, pid, name);
    }

    // Create a new test service process.
    static TestApp createService() throws Exception {
        final Intent intent = new Intent();
        intent.setComponent(new ComponentName(HELPER, TestService.class.getName()));
        sContext.startService(intent);

        String name = HELPER + ":extra";

        if (!waitUntil(() -> TestUtils.findPid(name) > 0)) {
            throw new IllegalStateException("service process failed to start");
        }
        int uid = TestUtils.findUid(HELPER);
        int pid = TestUtils.findPid(name);
        if (pid < 0) {
            throw new IllegalStateException("helper process not found");
        }
        Log.i(TAG, String.format("service at pid=%d uid=%d", pid, uid));
        TestUtils.resetCgroup(uid);
        return new TestApp(uid, pid, name);
    }

    // Return the limiter for a pid.
    static MemoryLimiter.Limiter limiterForPid(int pid) {
        TestApp app = sApps.get(pid);
        return (app != null) ? app.mLimiter : null;
    }

    int getPid() {
        return mPid;
    }

    int getUid() {
        return mUid;
    }

    static int getHelperUid() throws Exception {
        return TestUtils.findUid(HELPER);
    }

    // Set the manifest information for the test app.  This throws an error if the limiter has
    // already been created, because that is when the manifest information is consumed.
    void setManifest(ManifestMemoryBudgets manifest) {
        if (mLimiter != null) {
            throw new IllegalStateException("manifest cannot be set after attach");
        } else if (mManifest != null) {
            throw new IllegalStateException("manifest cannot be changed once set");
        } else {
            mManifest = manifest;
        }
    }

    // Attach to the MemoryLimiter.
    MemoryLimiter.Limiter attach(MemoryLimiter.Controller controller) {
        mLimiter = controller.newLimiter(mUid, HELPER, mManifest);
        mLimiter.setPid(mPid);
        return mLimiter;
    }

    // Attach to the MemoryLimiter.
    MemoryLimiter.Limiter attach(MemoryLimiter controller) {
        mLimiter = controller.newLimiter(mUid, HELPER, mManifest);
        mLimiter.setPid(mPid);
        return mLimiter;
    }

    // Report a state change for the process.  Under the assumption that there is only one
    // process in the group, state changes are reported to the process and to the uid
    // observer.
    void stateUpdated(@ProcessState int newState) {
        mState = newState;
        mLimiter.onProcStateUpdated(mState);
        // Order is important.  The group reads mState back, so mState must have the new value
        // before this call executes.
        mGroup.onProcStateChange();
    }

    @ProcessState int getProcState() {
        return mState;
    }

    // Return true if the process exists.  The process must have existed for the constructor
    // to succeed, but it might no longer exist.
    boolean exists() {
        return TestUtils.findPid(mProcessName) > 0;
    }

    // Wait for the helper to be not-alive.
    boolean waitExited(long maxWaitMs) {
        return waitUntil(() -> !exists(), maxWaitMs);
    }

    // Send a request to the application to change its memory.  The size is in units of bytes.
    void resize(long size, long delay) {
        final Intent intent = new Intent(); // SendActivity.this, SendActivity.class);
        intent.setAction(mProcessName + ".MEMORY");
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        intent.putExtra("size", size);
        intent.putExtra("delay", delay);
        sContext.sendBroadcast(intent);
    }

    void resize(long size) {
        resize(size, 0);
    }

    // Send a request to the application to exit.
    void exit() {
        final Intent intent = new Intent(); // SendActivity.this, SendActivity.class);
        intent.setAction(mProcessName + ".EXIT");
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        sContext.sendBroadcast(intent);
    }

    // Configure a manual limit on the in-process limiter.  This is a simple redirect to the local
    // limiter.  The limit is in units of bytes.
    void setManualLimit(long limit) {
        mLimiter.setManualLimit(limit);
    }

    // Configure a manual limit in the system_server limiter.  This is not to be confused with
    // setting a manual limit in the in-process limiter, which uses a direct API call.  The limit
    // is in units of bytes.
    void setSystemManualLimit(long limit) {
        shellCommand(String.format("am memory-limiter manual %d %d", getPid(), limit));
    }

    // Force-stop the test app package.
    static void forceStop() {
        shellCommand("am force-stop " + HELPER);
    }

    // Return true if the system memory-limiter status contains the string.
    static boolean statusContains(String key) {
        return shellCommand("am memory-limiter status").contains(key);
    }

    // Ignore (or not), the test app uid. This method spins until the system memory limiter status
    // matches the desired setting. Spinning is required because the shell command to ignore a uid
    // sends an "ignore" message to the memory limiter and returns.  The memory limiter processes
    // the "ignore" command some time later.
    static void ignore(int uid, boolean blocked) {
        shellCommand("am memory-limiter ignore " + ((blocked) ? Integer.toString(uid) : "none"));

        if (blocked) {
            String expected = String.format("ignored=%d", uid);
            TestUtils.waitUntil(() -> statusContains(expected));
        } else {
            String expected = "ignored=none";
            TestUtils.waitUntil(() -> statusContains(expected));
        }
    }
}
