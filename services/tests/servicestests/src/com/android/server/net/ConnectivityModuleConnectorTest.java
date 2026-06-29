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

package com.android.server.net;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.ConnectivityModuleConnector;
import android.os.DropBoxManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.TestLooperManager;
import android.os.UserHandle;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;


@RunWith(AndroidJUnit4.class)
@SmallTest
public class ConnectivityModuleConnectorTest {

    private static final String TEST_PACKAGE_NAME = "com.android.networkstack.process";
    private static final String TEST_ACTION = "test_action";
    private static final String TEST_PERMISSION = "test_permission";
    private static final long TEST_CURRENT_TIME = 1_000_000L;
    private static final int TEST_PID = 15667;

    private ConnectivityModuleConnector mConnector;
    private HandlerThread mHandlerThread;
    private Handler mHandler;
    private TestLooperManager mLooperManager;

    @Mock private Context mContext;
    @Mock private PackageManager mPkgManager;
    @Mock private ActivityManager mActManager;
    @Mock private DropBoxManager mDropBoxManager;
    @Mock private ConnectivityModuleConnector.Dependencies mDeps;
    @Mock private ConnectivityModuleConnector.ModuleServiceCallback mCallback;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mHandlerThread = new HandlerThread("ConnectivityModuleConnectorTestThread");
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
        mLooperManager = InstrumentationRegistry.getInstrumentation()
                .acquireLooperManager(mHandlerThread.getLooper());

        doReturn(mPkgManager).when(mContext).getPackageManager();
        doReturn(Context.ACTIVITY_SERVICE).when(mContext)
                .getSystemServiceName(ActivityManager.class);
        doReturn(mActManager).when(mContext).getSystemService(Context.ACTIVITY_SERVICE);
        doReturn(Context.DROPBOX_SERVICE).when(mContext).getSystemServiceName(DropBoxManager.class);
        doReturn(mDropBoxManager).when(mContext).getSystemService(Context.DROPBOX_SERVICE);
        doReturn(TEST_CURRENT_TIME).when(mDeps).currentTimeMillis();

        mConnector = new ConnectivityModuleConnector(mDeps);
        mConnector.init(mContext);
    }

    @After
    public void tearDown() throws Exception {
        if (mLooperManager != null) {
            mLooperManager.release();
        }
        mHandlerThread.quitSafely();
    }

    private ServiceConnection startServiceAndGetConnection() {
        final Intent intent = new Intent(TEST_ACTION);
        intent.setComponent(new ComponentName(TEST_PACKAGE_NAME, "some_class"));
        doReturn(intent).when(mDeps).getModuleServiceIntent(any(), any(), any(), anyBoolean());
        doReturn(true).when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        mConnector.startModuleService(TEST_ACTION, TEST_PERMISSION, mCallback);

        final ArgumentCaptor<ServiceConnection> connCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mContext).bindServiceAsUser(eq(intent), connCaptor.capture(), anyInt(),
                eq(UserHandle.SYSTEM));
        return connCaptor.getValue();
    }

    private ApplicationExitInfo createExitInfo(int reason, int status, long timestamp,
            String description) {
        final ApplicationExitInfo info = new ApplicationExitInfo();
        info.setReason(reason);
        info.setStatus(status);
        info.setTimestamp(timestamp);
        info.setProcessName(TEST_PACKAGE_NAME);
        info.setDescription(description);
        info.setPid(TEST_PID);
        return info;
    }

    private IllegalStateException assertDisconnectThrows(ServiceConnection conn, int numPolls) {
        mHandler.post(() -> {
            conn.onServiceDisconnected(new ComponentName(TEST_PACKAGE_NAME, "class"));
        });
        mLooperManager.execute(mLooperManager.next());

        for (int i = 0; i < numPolls - 1; i++) {
            mLooperManager.execute(mLooperManager.next());
        }

        final RuntimeException re = assertThrows(RuntimeException.class,
                () -> mLooperManager.execute(mLooperManager.next()));
        assertTrue("Cause should be IllegalStateException",
                re.getCause() instanceof IllegalStateException);
        return (IllegalStateException) re.getCause();
    }

    @Test
    public void testJavaCrashDetailsExtracted() throws Exception {
        final ServiceConnection conn = startServiceAndGetConnection();
        conn.onServiceConnected(new ComponentName(TEST_PACKAGE_NAME, "class"), mock(IBinder.class));

        final long crashTimestamp = TEST_CURRENT_TIME;
        final ApplicationExitInfo exitInfo = createExitInfo(
                ApplicationExitInfo.REASON_CRASH, 0 /* status */, crashTimestamp,
                "Force crash by shell command");
        doReturn(Collections.singletonList(exitInfo))
                .when(mActManager).getHistoricalProcessExitReasons(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt());

        final String logText = "SystemUptimeMs: 4307246\n"
                + "Process: " + TEST_PACKAGE_NAME + "\n"
                + "PID: " + TEST_PID + "\n"
                + "UID: " + Process.NETWORK_STACK_UID + "\n\n"
                + "java.lang.RuntimeException: Force crash\n"
                + "\tat com.android.server.NetworkStackService.crash(NetworkStackService.java:10)\n"
                + "\tat java.lang.Thread.run(Thread.java:1571)\n";
        final DropBoxManager.Entry entry = new DropBoxManager.Entry(
                "system_app_crash", crashTimestamp, logText);
        doReturn(entry).when(mDropBoxManager).getNextEntry(eq("system_app_crash"), anyLong());

        final IllegalStateException e = assertDisconnectThrows(conn, 1);

        final String msg = e.getMessage();
        assertTrue("Message does not contain crash reason. Message: " + msg,
                msg.contains("com.android.networkstack.process crashed with reason "
                        + "APP CRASH(EXCEPTION)"));
        assertTrue("Message does not contain details. Message: " + msg,
                msg.contains("Details: java.lang.RuntimeException: Force crash"));
        assertTrue("Message does not contain stacktrace. Message: " + msg,
                msg.contains("at com.android.server.NetworkStackService.crash"));
    }

    @Test
    public void testNativeCrashDetailsExtracted() throws Exception {
        final ServiceConnection conn = startServiceAndGetConnection();
        conn.onServiceConnected(new ComponentName(TEST_PACKAGE_NAME, "class"), mock(IBinder.class));

        final long crashTimestamp = TEST_CURRENT_TIME;
        final ApplicationExitInfo exitInfo = createExitInfo(
                ApplicationExitInfo.REASON_SIGNALED, 11 /* SIGSEGV */, crashTimestamp, null);
        doReturn(Collections.singletonList(exitInfo))
                .when(mActManager).getHistoricalProcessExitReasons(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt());

        final String logText = "Cmdline: " + TEST_PACKAGE_NAME + "\n"
                + "pid: " + TEST_PID + ", ppid: 21350, tid: 22526, name: Thread-2\n"
                + "uid: " + Process.NETWORK_STACK_UID + "\n"
                + "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0\n"
                + "Abort message: 'null pointer pointer'\n";
        final DropBoxManager.Entry entry = new DropBoxManager.Entry(
                "SYSTEM_TOMBSTONE", crashTimestamp, logText);
        doReturn(entry).when(mDropBoxManager).getNextEntry(eq("SYSTEM_TOMBSTONE"), anyLong());

        final IllegalStateException e = assertDisconnectThrows(conn, 1);

        final String msg = e.getMessage();
        assertTrue("Message does not contain crash reason. Message: " + msg,
                msg.contains("com.android.networkstack.process crashed with reason SIGNALED"));
        assertTrue("Message does not contain details. Message: " + msg,
                msg.contains("Details: signal 11 (SIGSEGV)"));
        assertTrue("Message does not contain abort message. Message: " + msg,
                msg.contains("Abort message: 'null pointer pointer'"));
    }

    @Test
    public void testNoDetailsIfExitInfoTooOld() throws Exception {
        final ServiceConnection conn = startServiceAndGetConnection();
        conn.onServiceConnected(new ComponentName(TEST_PACKAGE_NAME, "class"), mock(IBinder.class));

        final ApplicationExitInfo exitInfo = createExitInfo(
                ApplicationExitInfo.REASON_CRASH, 0, 123L /* old timestamp */, null);
        doReturn(Collections.singletonList(exitInfo))
                .when(mActManager).getHistoricalProcessExitReasons(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt());

        final IllegalStateException e = assertDisconnectThrows(conn, 6);

        final String msgStr = e.getMessage();
        assertTrue("Message was: " + msgStr, msgStr.contains("Lost network stack."));
        assertTrue("Message was: " + msgStr, !msgStr.contains("Details:"));
    }

    @Test
    public void testPolling_noExitInfoAtFirst() throws Exception {
        final ServiceConnection conn = startServiceAndGetConnection();
        conn.onServiceConnected(new ComponentName(TEST_PACKAGE_NAME, "class"), mock(IBinder.class));

        final long crashTimestamp = TEST_CURRENT_TIME;
        final ApplicationExitInfo exitInfo = createExitInfo(
                ApplicationExitInfo.REASON_CRASH, 0, crashTimestamp, "Force crash");

        // First call returns null, second call returns exitInfo
        doReturn(null)
                .doReturn(Collections.singletonList(exitInfo))
                .when(mActManager).getHistoricalProcessExitReasons(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt());

        final String logText = "SystemUptimeMs: 4307246\n"
                + "Process: " + TEST_PACKAGE_NAME + "\n"
                + "PID: " + TEST_PID + "\n"
                + "UID: " + Process.NETWORK_STACK_UID + "\n\n"
                + "java.lang.RuntimeException: Force crash\n";
        final DropBoxManager.Entry entry = new DropBoxManager.Entry(
                "system_app_crash", crashTimestamp, logText);
        doReturn(entry).when(mDropBoxManager).getNextEntry(eq("system_app_crash"), anyLong());

        final IllegalStateException e = assertDisconnectThrows(conn, 2);

        final String msg = e.getMessage();
        assertTrue("Message does not contain crash reason. Message: " + msg,
                msg.contains("com.android.networkstack.process crashed with reason "
                        + "APP CRASH(EXCEPTION)"));
        assertTrue("Message does not contain details. Message: " + msg,
                msg.contains("Details: java.lang.RuntimeException: Force crash"));
    }

    @Test
    public void testPolling_noDropBoxInfoAtFirst() throws Exception {
        final ServiceConnection conn = startServiceAndGetConnection();
        conn.onServiceConnected(new ComponentName(TEST_PACKAGE_NAME, "class"), mock(IBinder.class));

        final long crashTimestamp = TEST_CURRENT_TIME;
        final ApplicationExitInfo exitInfo = createExitInfo(
                ApplicationExitInfo.REASON_CRASH, 0, crashTimestamp, "Force crash");
        doReturn(Collections.singletonList(exitInfo))
                .when(mActManager).getHistoricalProcessExitReasons(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt());

        final String logText = "SystemUptimeMs: 4307246\n"
                + "Process: " + TEST_PACKAGE_NAME + "\n"
                + "PID: " + TEST_PID + "\n"
                + "UID: " + Process.NETWORK_STACK_UID + "\n\n"
                + "java.lang.RuntimeException: Force crash\n";
        final DropBoxManager.Entry entry = new DropBoxManager.Entry(
                "system_app_crash", crashTimestamp, logText);

        // First DropBox query returns null, second returns entry
        doReturn(null)
                .doReturn(entry)
                .when(mDropBoxManager).getNextEntry(eq("system_app_crash"), anyLong());

        final IllegalStateException e = assertDisconnectThrows(conn, 2);

        final String msg = e.getMessage();
        assertTrue("Message does not contain crash reason. Message: " + msg,
                msg.contains("com.android.networkstack.process crashed with reason "
                        + "APP CRASH(EXCEPTION)"));
        assertTrue("Message does not contain details. Message: " + msg,
                msg.contains("Details: java.lang.RuntimeException: Force crash"));
    }
}
