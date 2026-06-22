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
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;

/**
 * A class that wraps the helper application, used by the various MemoryLimiter tests.
 */
public class TestApp extends LimiterTarget {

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

    // The group to which this application belongs.
    final TestGroup mGroup;

    // The current process state of the process.  This is not the real life-cycle state of the
    // real process, but it is the process state that is known to the MemoryLimiter feature.
    @ProcessState int mState = ActivityManager.PROCESS_STATE_NONEXISTENT;

    // The Limiter assigned to this process.
    MemoryLimiter.Limiter mLimiter;

    private TestApp(int uid, int pid) {
        super(uid, pid);
        mGroup = TestGroup.getTestGroup(mUid);
        mGroup.add(this);
    }

    // Create a new test app process.
    static TestApp create() throws Exception {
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

        int uid = TestUtils.findUid(HELPER);
        int pid = TestUtils.findPid(HELPER);
        if (pid < 0) {
            throw new IllegalStateException("helper process not found");
        }
        Log.i(TAG, String.format("helper at pid=%d uid=%d", pid, uid));
        TestUtils.resetCgroup(uid);
        return new TestApp(uid, pid);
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

    // Attach to the MemoryLimiter.
    MemoryLimiter.Limiter attach(MemoryLimiter.ControllerEnabled controller) {
        mLimiter = controller.newLimiter();
        mLimiter.setUid(mUid, HELPER);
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
        return TestUtils.findPid(HELPER) > 0;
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
