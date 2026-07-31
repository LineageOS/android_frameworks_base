/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.os.Process.myPid;
import static android.os.Process.myUid;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.eq;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.ActivityManagerInternal;
import android.app.AppGlobals;
import com.android.dx.mockito.inline.extended.ExtendedMockito;
import android.app.usage.UsageStatsManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.AppZygote;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.server.DropBoxManagerInternal;
import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService.HiddenApiSettings;
import com.android.server.am.ActivityManagerService.Injector;
import com.android.server.am.ProcessList.ProcStartHandler;
import com.android.server.am.psc.PlatformCompatCache;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.uri.UriGrantsManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Tests to verify process starts are completed or timeout correctly
 */
@MediumTest
@SuppressWarnings("GuardedBy")
public class AsyncProcessStartTest {
    private static final String TAG = "AsyncProcessStartTest";
    private static final String PACKAGE = "com.foo";
    private static final String SERVICE_NAME = "SomeService";

    private static final int TEST_SPOOFED_PID = 9999;
    private static final int TEST_ZYGOTE_UID = 10123;
    private static final int TEST_APP_ZYGOTE_ISOLATED_UID = Process.FIRST_APP_ZYGOTE_ISOLATED_UID;
    private static final int TEST_TIMEOUT_MS = 1000;
    private static final int TEST_RETRY_WAIT_MS = 30;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final ApplicationExitInfoTest.ServiceThreadRule
            mServiceThreadRule = new ApplicationExitInfoTest.ServiceThreadRule();

    private Context mContext;
    private HandlerThread mHandlerThread;
    private StaticMockitoSession mMockitoSession;

    @Mock
    private AppOpsService mAppOpsService;
    @Mock
    private DropBoxManagerInternal mDropBoxManagerInt;
    @Mock
    private PackageManagerInternal mPackageManagerInt;
    @Mock
    private UsageStatsManagerInternal mUsageStatsManagerInt;
    @Mock
    private ActivityManagerInternal mActivityManagerInt;
    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInt;
    @Mock
    private BatteryStatsService mBatteryStatsService;
    @Mock
    private PlatformCompat mPlatformCompat;

    private ActivityManagerService mRealAms;
    private ActivityManagerService mAms;

    private ProcessList mRealProcessList = new ProcessList();
    private ProcessList mProcessList;

    @Before
    public void setUp() throws Exception {
        PlatformCompatCache.resetForTesting();
        MockitoAnnotations.initMocks(this);
        mMockitoSession = mockitoSession()
                .spyStatic(Process.class)
                .mockStatic(AppGlobals.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        mHandlerThread = new HandlerThread(TAG);
        mHandlerThread.start();

        LocalServices.removeServiceForTest(DropBoxManagerInternal.class);
        LocalServices.addService(DropBoxManagerInternal.class, mDropBoxManagerInt);

        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInt);

        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInt);

        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInt);

        LocalServices.removeServiceForTest(UriGrantsManagerInternal.class);
        LocalServices.addService(UriGrantsManagerInternal.class,
                mock(UriGrantsManagerInternal.class));

        doReturn(new ComponentName("", "")).when(mPackageManagerInt).getSystemUiServiceComponent();
        doReturn(new String[0]).when(mPackageManagerInt)
                .getSharedUserPackagesForPackage(any(), anyInt());
        doReturn(true).when(mActivityTaskManagerInt).attachApplication(any());
        doNothing().when(mActivityTaskManagerInt).onProcessMapped(anyInt(), any());

        mRealAms = new ActivityManagerService(
                new TestInjector(mContext), mServiceThreadRule.getThread());
        mRealAms.mConstants.loadDeviceConfigConstants();
        mRealAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mRealAms.mActivityTaskManager.initialize(null, null, mRealAms.mProcessStateController,
                mContext.getMainLooper());
        mRealAms.mAtmInternal = mActivityTaskManagerInt;
        mRealAms.mPackageManagerInt = mPackageManagerInt;
        mRealAms.mUsageStatsService = mUsageStatsManagerInt;
        mRealAms.mProcessesReady = true;
        mAms = spy(mRealAms);
        HiddenApiSettings hiddenApiSettings = mock(HiddenApiSettings.class);
        doReturn(true).when(hiddenApiSettings).isDisabled();
        try {
            Field field = ActivityManagerService.class
                    .getDeclaredField("mHiddenApiBlacklist");
            field.setAccessible(true);
            field.set(mRealAms, hiddenApiSettings);
            field.set(mAms, hiddenApiSettings);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        try {
            Field field = ActivityManagerService.class
                    .getDeclaredField("mProcStartHandler");
            field.setAccessible(true);
            ProcStartHandler procStartHandler = new ProcStartHandler(
                    mAms, mServiceThreadRule.getThread().getLooper());
            field.set(mRealAms, procStartHandler);
            field.set(mAms, procStartHandler);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        mRealProcessList.mService = mAms;
        mProcessList = spy(mRealProcessList);

        IPackageManager pm = mock(IPackageManager.class);
        doReturn(pm).when(AppGlobals::getPackageManager);

        doAnswer((invocation) -> {
            Log.v(TAG, "Intercepting isProcStartValidLocked() for "
                    + Arrays.toString(invocation.getArguments()));
            return null;
        }).when(mProcessList).isProcStartValidLocked(any(), anyLong());
    }

    @After
    public void tearDown() throws Exception {
        PlatformCompatCache.resetForTesting();
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
        mHandlerThread.quit();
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
            return mRealProcessList;
        }

        @Override
        public BatteryStatsService getBatteryStatsService() {
            return mBatteryStatsService;
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mPlatformCompat;
        }

        @Override
        public AppErrors getAppErrors() {
            return mock(AppErrors.class);
        }
    }

    private ProcessRecord makeActiveProcessRecord(String packageName, boolean wedge)
            throws Exception {
        final ApplicationInfo ai = makeApplicationInfo(packageName);
        return makeActiveProcessRecord(ai, wedge);
    }

    private ProcessRecord makeActiveProcessRecord(ApplicationInfo ai, boolean wedge)
            throws Exception {
        final ApplicationThreadDeferred thread = mock(ApplicationThreadDeferred.class);
        final IBinder threadBinder = new Binder();
        doReturn(threadBinder).when(thread).asBinder();
        doAnswer((invocation) -> {
            Log.v(TAG, "Intercepting bindApplication() for "
                    + Arrays.toString(invocation.getArguments()));
            if (!wedge) {
                if (mRealAms.mConstants.mEnableWaitForFinishAttachApplication) {
                    mRealAms.finishAttachApplication(0, 0);
                }
            }
            return null;
        }).when(thread).bindApplication(
                any(), any(),
                any(), any(), anyBoolean(),
                any(), any(),
                any(), any(),
                any(),
                any(), anyInt(),
                anyBoolean(), anyBoolean(),
                anyBoolean(), anyBoolean(), any(),
                any(), any(), any(),
                any(), any(),
                any(), any(), any(), any(), anyBoolean(),
                any(), any(),
                anyLong(), anyLong());

        final ProcessRecord r = spy(new ProcessRecord(mAms, ai, ai.processName, ai.uid));
        r.setPid(myPid());
        r.setStartUid(myUid());
        r.setHostingRecord(new HostingRecord(HostingRecord.HOSTING_TYPE_BROADCAST));
        r.makeActive(thread, mAms.mProcessStats);
        ProcessRecord.updateProcessRecordNodes(r);
        doNothing().when(r).killLocked(any(), any(), anyInt(), anyInt(), anyBoolean(),
                anyBoolean());

        return r;
    }

    static ApplicationInfo makeApplicationInfo(String packageName) {
        final ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = packageName;
        ai.processName = packageName;
        ai.uid = myUid();
        ai.seInfo = "default";
        ai.seInfoUser = ":complete";
        return ai;
    }

    /**
     * Verify that we don't kill a normal process
     */
    @Test
    public void testNormal() throws Exception {
        if (mRealAms.mConstants.mEnableWaitForFinishAttachApplication) {
            ProcessRecord app = startProcessAndWait(false);
            verify(app, never()).killLocked(any(), anyInt(), anyBoolean());
        }
    }

    /**
     * Verify that we kill a wedged process after the process start timeout
     */
    @Test
    public void testWedged() throws Exception {
        ProcessRecord app = startProcessAndWait(true);

        verify(app).killLocked(any(), anyInt(), anyBoolean());
    }

    @Test
    public void testInvalidStartKillsProcessGroupWithPid() throws Exception {
        final ProcessRecord app = makeActiveProcessRecord(PACKAGE, true);
        app.setPid(0); // Before process starts, the PID in ProcessRecord is 0
        final int expectedPid = 12345;

        doReturn("Test Reason").when(mProcessList).isProcStartValidLocked(any(), anyLong());
        ExtendedMockito.doNothing().when(mProcessList).noteAppKill(any(), anyInt(), anyInt(),
                org.mockito.Mockito.anyString());

        final ProcessRecord appSpy = spy(app);
        mProcessList.handleProcessStartedLocked(appSpy, expectedPid, /* usingWrapper */ false,
                /* expectedStartSeq */ 0, /* procAttached */ false);

        ExtendedMockito.verify(appSpy, org.mockito.Mockito.never()).getPid();
    }

    private ProcessRecord startProcessAndWait(boolean wedge) throws Exception {
        final ProcessRecord app = makeActiveProcessRecord(PACKAGE, wedge);
        final ApplicationInfo appInfo = makeApplicationInfo(PACKAGE);

        mProcessList.handleProcessStartedLocked(app, app.getPid(), /* usingWrapper */ false,
                /* expectedStartSeq */ 0, /* procAttached */ false);

        app.getThread().bindApplication(PACKAGE, appInfo,
                null, null, false,
                null,
                null,
                null, null,
                null,
                null, 0,
                false, false,
                true, false,
                null,
                null, null,
                null,
                null, null, null,
                null, null, null, false, null, null,
                0, 0);

        // Sleep until timeout should have triggered
        if (wedge) {
            SystemClock.sleep(ActivityManagerService.PROC_START_TIMEOUT + 1000);
        }

        return app;
    }

    @Test
    @EnableFlags(Flags.FLAG_VALIDATE_APP_ZYGOTE_PID_ON_START)
    public void testAppZygotePidSpoofingPrevented() throws Exception {
        final int actualUidOfSpoofedPid = TEST_APP_ZYGOTE_ISOLATED_UID + 1; // Different UID

        runAppZygoteStartTestWithPidValidationMock(TEST_APP_ZYGOTE_ISOLATED_UID,
                TEST_APP_ZYGOTE_ISOLATED_UID, TEST_SPOOFED_PID, actualUidOfSpoofedPid);

        verify(mAms, timeout(TEST_TIMEOUT_MS)).forceStopPackageLocked(eq(PACKAGE), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                anyInt(), eq("start failure"));
    }

    @Test
    @EnableFlags(Flags.FLAG_VALIDATE_APP_ZYGOTE_PID_ON_START)
    public void testAppZygotePidSpoofingNotThrownIfProcessDies() throws Exception {
        runAppZygoteStartTestWithPidValidationMock(TEST_APP_ZYGOTE_ISOLATED_UID,
                TEST_APP_ZYGOTE_ISOLATED_UID, TEST_SPOOFED_PID, Process.INVALID_UID);

        mServiceThreadRule.getThread().getThreadHandler()
                .runWithScissors(() -> {}, TEST_TIMEOUT_MS);

        verify(mAms, never()).forceStopPackageLocked(eq(PACKAGE), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                anyInt(), eq("start failure"));
    }

    @Test
    @EnableFlags(Flags.FLAG_VALIDATE_APP_ZYGOTE_PID_ON_START)
    public void testAppZygotePidTransitionSucceedsWithRetry() throws Exception {
        runAppZygoteStartTestWithPidValidationMock(TEST_ZYGOTE_UID, TEST_APP_ZYGOTE_ISOLATED_UID,
                TEST_SPOOFED_PID, TEST_ZYGOTE_UID, TEST_ZYGOTE_UID, TEST_APP_ZYGOTE_ISOLATED_UID);

        // Sleep to allow the two 2ms delayed retry handler tasks to be posted.
        // Then, runWithScissors flushes all remaining immediate tasks in the queue.
        SystemClock.sleep(TEST_RETRY_WAIT_MS);
        mServiceThreadRule.getThread().getThreadHandler()
                .runWithScissors(() -> {}, TEST_TIMEOUT_MS);

        verify(mAms, never()).forceStopPackageLocked(eq(PACKAGE), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                anyInt(), eq("start failure"));
    }

    @Test
    @DisableFlags(Flags.FLAG_VALIDATE_APP_ZYGOTE_PID_ON_START)
    public void testAppZygotePidSpoofingBypassedIfFlagDisabled() throws Exception {
        final int actualUidOfSpoofedPid = TEST_APP_ZYGOTE_ISOLATED_UID + 1; // Different UID

        runAppZygoteStartTestWithPidValidationMock(TEST_APP_ZYGOTE_ISOLATED_UID,
                TEST_APP_ZYGOTE_ISOLATED_UID, TEST_SPOOFED_PID, actualUidOfSpoofedPid);

        mServiceThreadRule.getThread().getThreadHandler()
                .runWithScissors(() -> {}, TEST_TIMEOUT_MS);

        verify(mAms, never()).forceStopPackageLocked(eq(PACKAGE), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                anyInt(), eq("start failure"));
    }

    /**
     * Helper method to simulate a bounds-service start request via an App Zygote, mocking the
     * responses of {@code Process.getUidForPid(...)} during process start PID ownership validation.
     *
     * @param zygoteUid The UID simulating the defining Zygote process hosting the app zygote.
     * @param isolatedUid The target isolation UID of the spawned client process.
     * @param spoofedPid The PID returned by the App Zygote for the started process.
     * @param getUidForPidReturns A sequence of UIDs returned by successive calls to
     *                            {@code Process.getUidForPid(spoofedPid)} to test validations.
     * @throws Exception If process startup throws an unexpected exception.
     */
    private void runAppZygoteStartTestWithPidValidationMock(
            int zygoteUid, int isolatedUid, int spoofedPid,
            Integer... getUidForPidReturns) throws Exception {
        mAms.mConstants.FLAG_PROCESS_START_ASYNC = false;

        if (getUidForPidReturns.length > 0) {
            if (getUidForPidReturns.length == 1) {
                doReturn(getUidForPidReturns[0]).when(() -> Process.getUidForPid(eq(spoofedPid)));
            } else {
                Integer[] nextReturns = Arrays.copyOfRange(
                        getUidForPidReturns, 1, getUidForPidReturns.length);
                doReturn(getUidForPidReturns[0], (Object[]) nextReturns)
                        .when(() -> Process.getUidForPid(eq(spoofedPid)));
            }
        }

        // Create app info and process record
        final ApplicationInfo ai = makeApplicationInfo(PACKAGE);
        ai.uid = isolatedUid;
        final ProcessRecord r = makeActiveProcessRecord(ai, false);
        r.setPid(0); // must be 0 for process start

        // Set hosting record to use App Zygote
        r.setHostingRecord(HostingRecord.byAppZygote(
                HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                new ComponentName(PACKAGE, SERVICE_NAME),
                PACKAGE, zygoteUid, SERVICE_NAME, false, 0, null));

        // Mock AppZygote
        AppZygote mockAppZygote = mock(AppZygote.class);
        Process.ProcessStartResult startResult = new Process.ProcessStartResult();
        startResult.pid = spoofedPid;
        doAnswer(invocation -> {
            r.mSkipProcessGroupCreation = true;
            return startResult;
        }).when(mockAppZygote).startProcess(any(), any(), anyInt(),
                any(), anyInt(), anyInt(), anyInt(), any(), any(), any(), any(), any(),
                anyBoolean(), any(), any(), anyBoolean(), any(), any(), anyLong(), any());

        // Pre-populate mAppZygotes map in ProcessList
        String appZygoteName = PACKAGE + "_zygote";
        mProcessList.mAppZygotes.put(appZygoteName, zygoteUid, mockAppZygote);
        mProcessList.mAppZygoteProcesses.put(mockAppZygote, new ArrayList<>());

        mProcessList.startProcessLocked(r, r.getHostingRecord(), 0);
    }

    // TODO: [b/302724778] Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
