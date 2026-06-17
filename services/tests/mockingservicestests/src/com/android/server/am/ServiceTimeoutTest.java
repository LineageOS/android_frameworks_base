/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.app.ActivityManager.PROCESS_STATE_SERVICE;

import static com.android.server.am.ApplicationExitInfoTest.makeProcessRecord;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.ActivityThread;
import android.app.usage.UsageStatsManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManagerInternal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.DropBoxManagerInternal;
import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService.Injector;
import com.android.server.am.ApplicationExitInfoTest.ServiceThreadRule;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Test class for the service timeout.
 *
 * Build/Install/Run:
 *  atest ServiceTimeoutTest
 */
@Presubmit
public final class ServiceTimeoutTest {
    private static final String TAG = ServiceTimeoutTest.class.getSimpleName();
    private static final long DEFAULT_SERVICE_TIMEOUT = 2000;
    private static final int TEST_PID = 12345;
    private static final int TEST_UID = 10123;
    private static final String TEST_PROCESS_NAME = "com.example.foo";

    @Rule
    public final ServiceThreadRule mServiceThreadRule = new ServiceThreadRule();
    private Context mContext;
    private HandlerThread mHandlerThread;

    @Mock
    private AppOpsService mAppOpsService;
    @Mock
    private DropBoxManagerInternal mDropBoxManagerInt;
    @Mock
    private PackageManagerInternal mPackageManagerInt;
    @Mock
    private UsageStatsManagerInternal mUsageStatsManagerInt;
    @Mock
    private PlatformCompat mPlatformCompat;

    private ActivityManagerService mAms;
    private ProcessList mProcessList;
    private ActiveServices mActiveServices;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        mHandlerThread = new HandlerThread(TAG);
        mHandlerThread.start();
        mProcessList = spy(new ProcessList());

        LocalServices.removeServiceForTest(DropBoxManagerInternal.class);
        LocalServices.addService(DropBoxManagerInternal.class, mDropBoxManagerInt);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInt);
        doReturn(new ComponentName("", "")).when(mPackageManagerInt).getSystemUiServiceComponent();

        final ActivityManagerService realAms = new ActivityManagerService(
                new TestInjector(mContext), mServiceThreadRule.getThread());
        realAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        realAms.mActivityTaskManager.initialize(null, null, realAms.mProcessStateController,
                mContext.getMainLooper());
        realAms.mAtmInternal = spy(realAms.mActivityTaskManager.getAtmInternal());
        realAms.mPackageManagerInt = mPackageManagerInt;
        realAms.mUsageStatsService = mUsageStatsManagerInt;
        realAms.mProcessesReady = true;
        realAms.mConstants.SERVICE_TIMEOUT = DEFAULT_SERVICE_TIMEOUT;
        realAms.mConstants.SERVICE_BACKGROUND_TIMEOUT = DEFAULT_SERVICE_TIMEOUT;
        mAms = spy(realAms);
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(DropBoxManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        mHandlerThread.quit();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testServiceTimeoutAndProcessKill() throws Exception {
        testServiceTimeoutAndProcessKillVariant(/*isNativeService=*/ false);
    }

    @SuppressWarnings("GuardedBy")
    @EnableFlags(android.os.Flags.FLAG_NATIVE_APP_ZYGOTE)
    @Test
    public void testServiceTimeoutAndProcessKillNative() throws Exception {
        testServiceTimeoutAndProcessKillVariant(/*isNativeService=*/ true);
    }

    @Test
    public void testServiceTimeoutRescheduled() throws Exception {
        testServiceTimeoutRescheduledVariant(/*isNativeService=*/ false);
    }

    @EnableFlags(android.os.Flags.FLAG_NATIVE_APP_ZYGOTE)
    @Test
    public void testServiceTimeoutRescheduledNative() throws Exception {
        testServiceTimeoutRescheduledVariant(/*isNativeService=*/ true);
    }

    @SuppressWarnings("GuardedBy")
    private void testServiceTimeoutRescheduledVariant(boolean isNativeService) throws Exception {
        final ProcessRecord app = setupProcessRecord(isNativeService);

        final long t0 = SystemClock.uptimeMillis();

        // Service A (starts at t0)
        final ServiceRecord srA = setupServiceRecord(app, t0, /*executeFg=*/ true);

        // Schedule timeout for A. (Timeout at t0 + 2000)
        mActiveServices.scheduleServiceTimeoutLocked(app);

        // Wait 1000ms
        SystemClock.sleep(1000);
        final long t1 = SystemClock.uptimeMillis();

        // Service B (starts at t1 = t0 + 1000)
        final ServiceRecord srB = setupServiceRecord(app, t1, /*executeFg=*/ true);
        // Do NOT call scheduleServiceTimeoutLocked for B to avoid rescheduling yet.

        // Now finish Service A (at t0 + 1000)
        mActiveServices.serviceDoneExecutingLocked(srA, ActivityThread.SERVICE_DONE_EXECUTING_START,
                0, 0, false);

        // Verify that serviceTimeout is called for the first time
        // (at t0 + 2000, which is 1000ms from now)
        verify(mActiveServices, timeout(DEFAULT_SERVICE_TIMEOUT).times(1))
                .serviceTimeout(eq(app));

        // Verify that serviceTimeout is called for the second time
        // (rescheduled for srB, timeout at t1 + 2000 = t0 + 3000)
        verify(mActiveServices, timeout(DEFAULT_SERVICE_TIMEOUT * 2).times(2))
                .serviceTimeout(eq(app));
    }

    private void testServiceTimeoutAndProcessKillVariant(boolean isNativeService) throws Exception {
        final ProcessRecord app = setupProcessRecord(isNativeService);

        final long now = SystemClock.uptimeMillis();
        final ServiceRecord sr = setupServiceRecord(app, now, /*executeFg=*/ false);

        mActiveServices.scheduleServiceTimeoutLocked(app);

        verify(mActiveServices, timeout(DEFAULT_SERVICE_TIMEOUT * 2).times(1))
                .serviceTimeout(eq(app));

        clearInvocations(mActiveServices);

        mAms.mProcessStateController.startExecutingService(app.mServices, sr);
        mActiveServices.scheduleServiceTimeoutLocked(app);

        app.killLocked(TAG, 42, false);
        mAms.removeLruProcessLocked(app);

        verify(mActiveServices, after(DEFAULT_SERVICE_TIMEOUT * 4)
                .times(1)).serviceTimeout(eq(app));
    }

    @SuppressWarnings("GuardedBy")
    private ProcessRecord setupProcessRecord(boolean isNativeService) {
        final ProcessRecord app = makeProcessRecord(
                TEST_PID, TEST_UID, TEST_UID, null, 0, PROCESS_STATE_SERVICE, 0, 0,
                TEST_PROCESS_NAME, TEST_PROCESS_NAME, mAms, isNativeService);
        app.makeActive(mock(ApplicationThreadDeferred.class), mAms.mProcessStats);
        mProcessList.updateLruProcessLocked(app, false, null);
        return app;
    }

    @SuppressWarnings("GuardedBy")
    private ServiceRecord setupServiceRecord(ProcessRecord app, long executingStart,
            boolean executeFg) {
        final ServiceRecord sr = spy(ServiceRecord.newEmptyInstanceForTest(mAms));
        doNothing().when(sr).dump(any(), anyString());
        mAms.mProcessStateController.setStartRequested(sr, true);
        sr.executingStart = executingStart;
        sr.executeFg = executeFg;
        mAms.mProcessStateController.setHostProcess(sr, app);
        mAms.mProcessStateController.startExecutingService(app.mServices, sr);
        if (executeFg) {
            mAms.mProcessStateController.setExecServicesFg(app.mServices, true);
        }
        return sr;
    }

    private class TestInjector extends Injector {
        TestInjector(Context context) {
            super(context);
        }

        @Override
        public AppOpsService getAppOpsService(Handler handler) {
            return mAppOpsService;
        }

        @Override
        public Handler getUiHandler(ActivityManagerService service) {
            return mHandlerThread.getThreadHandler();
        }

        @Override
        public ProcessList getProcessList(ActivityManagerService service) {
            return mProcessList;
        }

        @Override
        public ActiveServices getActiveServices(ActivityManagerService service) {
            if (mActiveServices == null) {
                mActiveServices = spy(new ActiveServices(service));
            }
            return mActiveServices;
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mPlatformCompat;
        }
    }

    // TODO: [b/302724778] Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
