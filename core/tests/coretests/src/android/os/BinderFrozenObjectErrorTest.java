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

package android.os;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.util.Log;
import android.util.PollingCheck;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.uiautomator.UiDevice;

import com.android.frameworks.coretests.aidl.IBfsccTestAppCmdService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tests binder transaction behavior when the target process is frozen.
 * Verifies that the sender gets {@link DeadObjectException} or {@link FrozenObjectException}
 * depending on the aconfig flag {@code android.os.binder.flags.enable_frozen_object_error}.
 */
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = ActivityManager.class)
public class BinderFrozenObjectErrorTest {
    private static final String TAG = BinderFrozenObjectErrorTest.class.getSimpleName();

    private static final String TEST_PACKAGE_NAME =
            "com.android.frameworks.coretests.bfscctestapp";
    private static final String TEST_APP_CMD_SERVICE =
            TEST_PACKAGE_NAME + ".BfsccTestAppCmdService";

    private IBfsccTestAppCmdService mBfsccTestAppCmdService;
    private ServiceConnection mTestAppConnection;
    private Context mContext;
    private int mHelperPid;
    private int mHelperUid;

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getTargetContext();
        mHelperUid = mContext.getPackageManager().getPackageUid(TEST_PACKAGE_NAME, 0);
        // Ensure the test package is not frozen initially and starts fresh
        mContext.getSystemService(ActivityManager.class).killUid(
                mHelperUid,
                "Wiping Test Package");
        mTestAppConnection = bindService();
        mHelperPid = mBfsccTestAppCmdService.getPid();
        Log.i(TAG, "Helper app bound. PID: " + mHelperPid + ", UID: " + mHelperUid);
    }

    @After
    public void tearDown() throws Exception {
        try {
            unfreezeApp();
        } catch (Exception e) {
            Log.e(TAG, "Failed to unfreeze app in tearDown", e);
        }
        if (mTestAppConnection != null) {
            mContext.unbindService(mTestAppConnection);
        }
    }

    private ServiceConnection bindService() throws Exception {
        final CountDownLatch bindLatch = new CountDownLatch(1);
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                Log.i(TAG, "Service connected");
                mBfsccTestAppCmdService = IBfsccTestAppCmdService.Stub.asInterface(service);
                bindLatch.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                Log.i(TAG, "Service disconnected");
            }
        };
        mContext.bindService(
                new Intent().setComponent(
                        new ComponentName(TEST_PACKAGE_NAME, TEST_APP_CMD_SERVICE)),
                connection,
                Context.BIND_AUTO_CREATE | Context.BIND_NOT_FOREGROUND);
        if (!bindLatch.await(10, TimeUnit.SECONDS)) {
            fail("Timed out waiting for the service to bind");
        }
        return connection;
    }

    private String executeShellCommand(String cmd) throws Exception {
        return UiDevice.getInstance(
                InstrumentationRegistry.getInstrumentation()).executeShellCommand(cmd);
    }

    private void freezeApp() throws Exception {
        executeShellCommand("am freeze " + TEST_PACKAGE_NAME);
    }

    private void unfreezeApp() throws Exception {
        executeShellCommand("am unfreeze " + TEST_PACKAGE_NAME);
    }

    private boolean isAppFrozen()  {
        try {
            final String rsp = executeShellCommand("am isfrozen " + TEST_PACKAGE_NAME);
            return rsp.contains("true");
        } catch (Exception e) {
            return false;
        }
    }

    // A short method to return true if the FrozenObjectException will be seen.
    private boolean isFrozenExceptionEnabled() {
        return android.os.Flags.enableFrozenObjectException();
    }

    /**
     * Tests binder transaction behavior when the target process is frozen.  Verifies that the
     * sender gets {@link DeadObjectException} or {@link FrozenObjectException} depending on the
     * aconfig flag {@code android.os.binder.flags.enable_frozen_object_error}.
     */
    @Test
    public void testFrozenObjectErrorBehavior() throws Exception {
        boolean isFlagEnabled = isFrozenExceptionEnabled();
        Log.i(TAG, "enableFrozenObjectError flag: " + isFlagEnabled);

        freezeApp();

        // Poll until the process is frozen, up to 10 seconds.
        PollingCheck.waitFor(10_1000, () -> isAppFrozen());
        assertTrue("Process was not frozen within 10s", isAppFrozen());

        if (isFlagEnabled) {
            assertThrows(FrozenObjectException.class, () -> {
                mBfsccTestAppCmdService.listenTo(null);
            });
        } else {
            assertThrows(DeadObjectException.class, () -> {
                mBfsccTestAppCmdService.listenTo(null);
            });
        }
    }
}
