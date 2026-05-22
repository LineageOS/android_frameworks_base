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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.am.AmReflectionUtils.setField;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

import android.app.AppGlobals;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.AppZygote;
import android.os.Build;
import android.os.HandlerThread;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.os.Zygote;
import com.android.server.LocalServices;
import com.android.server.StorageManagerInternal;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.WindowProcessController;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.lang.reflect.Method;
import java.util.ArrayList;

@RunWith(JUnit4.class)
public final class ProcessListTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_PACKAGE = "com.victim";
    private static final int TEST_UID = 10080;
    private static final int TEST_PID = 12345;
    private static final String PROCESS_NAME_CLIENT = "client";
    private static final String PROCESS_NAME_CLIENT1 = "client1";
    private static final String PROCESS_NAME_CLIENT2 = "client2";
    private static final String PROCESS_NAME_SERVICE = "service";
    private static int sNextPid = 20000;
    private MockitoSession mMockingSession;
    private HandlerThread mHandlerThread;
    private ActivityManagerService mAms;
    private ProcessList mProcessList;

    private int mCapturedRuntimeFlags;

    @Before
    public void setUp() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        mMockingSession = mockitoSession()
                .initMocks(this)
                .mockStatic(Process.class)
                .mockStatic(AppGlobals.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        mHandlerThread = new HandlerThread("ProcessListTestThread");
        mHandlerThread.start();

        mAms = mock(ActivityManagerService.class);
        ActivityManagerGlobalLock procLock = new ActivityManagerGlobalLock() {
        };
        setField(mAms, "mProcLock", procLock);

        ActivityManagerConstants constants = mock(ActivityManagerConstants.class);
        setField(mAms, "mConstants", constants);

        ProcessStateController procStateController = mock(ProcessStateController.class);
        setField(mAms, "mProcessStateController", procStateController);

        setField(mAms, "mProcessesOnHold", new ArrayList<>());
        setField(mAms, "mHandler", mock(ActivityManagerService.MainHandler.class));

        StorageManagerInternal storageManagerInternal = mock(StorageManagerInternal.class);
        LocalServices.removeServiceForTest(StorageManagerInternal.class);
        LocalServices.addService(StorageManagerInternal.class, storageManagerInternal);

        IPackageManager mockPackageManager = mock(IPackageManager.class);
        doReturn(mockPackageManager).when(AppGlobals::getPackageManager);

        setField(mAms, "mContext", context);

        ActiveServices activeServices = mock(ActiveServices.class);
        setField(mAms, "mServices", activeServices);

        ActivityManagerService.HiddenApiSettings hiddenApiSettings = mock(
                ActivityManagerService.HiddenApiSettings.class);
        doReturn(true).when(hiddenApiSettings).isDisabled();
        setField(mAms, "mHiddenApiBlacklist", hiddenApiSettings);

        PackageManagerInternal pmInt = mock(PackageManagerInternal.class);
        doReturn(pmInt).when(mAms).getPackageManagerInternal();
        doReturn(new String[0]).when(pmInt).getSharedUserPackagesForPackage(anyString(), anyInt());
        setField(mAms, "mPackageManagerInt", pmInt);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, pmInt);

        doReturn(new int[0]).when(mockPackageManager).getPackageGids(anyString(), anyInt(),
                anyInt());

        mProcessList = new ProcessList();
        ProcessList.sKillHandler = mock(ProcessList.KillHandler.class);
        PlatformCompat platformCompat = mock(PlatformCompat.class);
        mProcessList.init(mAms, mock(ActiveUids.class), platformCompat);

        setField(mProcessList, "mAppStartInfoTracker", mock(AppStartInfoTracker.class));

        mCapturedRuntimeFlags = 0;

        doAnswer(invocation -> {
            mCapturedRuntimeFlags = invocation.getArgument(6);
            final Process.ProcessStartResult res = new Process.ProcessStartResult();
            res.pid = TEST_PID;
            res.usingWrapper = false;
            return res;
        }).when(() -> Process.start(
                anyString(), anyString(), anyInt(), anyInt(), anyInt(), any(),
                anyInt(), anyInt(), anyInt(), any(), any(), any(),
                any(), any(), any(), anyInt(), anyBoolean(),
                any(), any(), anyBoolean(), any(), any(), anyBoolean(), anyBoolean(),
                anyBoolean(), anyLong(), any(String[].class)));
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
        if (mHandlerThread != null) {
            mHandlerThread.quitSafely();
        }
        LocalServices.removeServiceForTest(StorageManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void startProcessLocked_targetDebuggable_addsZygoteFlags() {
        setField(mAms, "mNativeDebuggingApp", TEST_PACKAGE);

        final ProcessRecord app = createMockProcessRecord(true);
        final HostingRecord hostingRecord = new HostingRecord(HostingRecord.HOSTING_TYPE_ACTIVITY);
        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false,
                /* abiOverride= */ null);

        final int expectedNativeDebugFlags = Zygote.DEBUG_ALWAYS_JIT
                | Zygote.DEBUG_GENERATE_DEBUG_INFO | Zygote.DEBUG_NATIVE_DEBUGGABLE;
        assertThat(mCapturedRuntimeFlags & expectedNativeDebugFlags).isEqualTo(
                expectedNativeDebugFlags);
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void startProcessLocked_targetNonDebuggable_ignoresZygoteFlags() {
        setField(mAms, "mNativeDebuggingApp", TEST_PACKAGE);

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = new HostingRecord(HostingRecord.HOSTING_TYPE_ACTIVITY);

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false,
                /* abiOverride= */ null);

        final int nativeDebugFlags = Zygote.DEBUG_ALWAYS_JIT
                | Zygote.DEBUG_GENERATE_DEBUG_INFO | Zygote.DEBUG_NATIVE_DEBUGGABLE;
        if (!Build.IS_DEBUGGABLE) {
            assertThat(mCapturedRuntimeFlags & nativeDebugFlags).isNotEqualTo(nativeDebugFlags);
        } else {
            assertThat(mCapturedRuntimeFlags & nativeDebugFlags).isEqualTo(nativeDebugFlags);
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void startProcessLocked_targetNonDebuggable_addsZygoteFlags_flagDisabled() {
        setField(mAms, "mNativeDebuggingApp", TEST_PACKAGE);

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = new HostingRecord(HostingRecord.HOSTING_TYPE_ACTIVITY);

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false,
                /* abiOverride= */ null);

        final int nativeDebugFlags = Zygote.DEBUG_ALWAYS_JIT
                | Zygote.DEBUG_GENERATE_DEBUG_INFO | Zygote.DEBUG_NATIVE_DEBUGGABLE;
        assertThat(mCapturedRuntimeFlags & nativeDebugFlags).isEqualTo(nativeDebugFlags);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void startProcessLocked_webviewZygote_childZygote() {
        doAnswer(invocation -> {
            final Process.ProcessStartResult res = new Process.ProcessStartResult();
            res.pid = TEST_PID;
            res.usingWrapper = false;
            res.isChildZygote = true;
            return res;
        }).when(() -> Process.startWebView(
                anyString(), anyString(), anyInt(), anyInt(), any(),
                anyInt(), anyInt(), anyInt(), any(), anyString(),
                any(), any(), any(), any(), any(),
                any(), anyBoolean(), anyLong(), any(String[].class)));

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = HostingRecord.byWebviewZygote(
                HostingRecord.HOSTING_TYPE_EMPTY, new ComponentName(TEST_PACKAGE, "service"),
                TEST_PACKAGE, TEST_UID, "webview_proc", false, TEST_UID, null);

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false, null);

        assertThat(app.mProcessGroupCreated).isFalse();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void startProcessLocked_webviewZygote_fallbackRegularZygote() {
        doAnswer(invocation -> {
            final Process.ProcessStartResult res = new Process.ProcessStartResult();
            res.pid = TEST_PID;
            res.usingWrapper = false;
            res.isChildZygote = false;
            return res;
        }).when(() -> Process.startWebView(
                anyString(), anyString(), anyInt(), anyInt(), any(),
                anyInt(), anyInt(), anyInt(), any(), anyString(),
                any(), any(), any(), any(), any(),
                any(), anyBoolean(), anyLong(), any(String[].class)));

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = HostingRecord.byWebviewZygote(
                HostingRecord.HOSTING_TYPE_EMPTY, new ComponentName(TEST_PACKAGE, "service"),
                TEST_PACKAGE, TEST_UID, "webview_proc", false, TEST_UID, null);

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false, null);

        assertThat(app.mProcessGroupCreated).isTrue();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void startProcessLocked_appZygote_childZygote() {
        final AppZygote mockAppZygote = mock(AppZygote.class);
        final Process.ProcessStartResult res = new Process.ProcessStartResult();
        res.pid = TEST_PID;
        res.usingWrapper = false;
        res.isChildZygote = true;
        doReturn(res).when(mockAppZygote).startProcess(
                any(), any(), anyInt(), any(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), any(), anyBoolean(),
                any(), any(), anyBoolean(), any(), any(), anyLong(), any());

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = HostingRecord.byAppZygote(
                HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                new ComponentName(TEST_PACKAGE, "service"),
                TEST_PACKAGE, TEST_UID, "app_proc", false, 0, null);
        doReturn(hostingRecord).when(app).getHostingRecord();

        final String appZygoteName = (TEST_PACKAGE + "_zygote").intern();
        mProcessList.mAppZygotes.put(appZygoteName, TEST_UID, mockAppZygote);
        mProcessList.mAppZygoteProcesses.put(mockAppZygote, new ArrayList<>());

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false, null);

        assertThat(app.mProcessGroupCreated).isFalse();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void startProcessLocked_nativeServiceAppZygote() {
        final AppZygote mockAppZygote = mock(AppZygote.class);
        final Process.ProcessStartResult res = new Process.ProcessStartResult();
        res.pid = TEST_PID;
        res.usingWrapper = false;
        res.isChildZygote = true;
        doReturn(res).when(mockAppZygote).startProcess(
                any(), any(), anyInt(), any(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), any(), anyBoolean(),
                any(), any(), anyBoolean(), any(), any(), anyLong(), any());

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = HostingRecord.byAppZygote(
                HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                new ComponentName(TEST_PACKAGE, "service"),
                TEST_PACKAGE, TEST_UID, "app_proc",
                true /* isNativeService */, 0 /* definingUid */, null /* callerProcessName */);
        doReturn(hostingRecord).when(app).getHostingRecord();

        final String appZygoteName = (TEST_PACKAGE + "_zygote_native").intern();
        mProcessList.mAppZygotes.put(appZygoteName, TEST_UID, mockAppZygote);
        mProcessList.mAppZygoteProcesses.put(mockAppZygote, new ArrayList<>());

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false, null);

        assertThat(app.mProcessGroupCreated).isFalse();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void startProcessLocked_appZygote_fallbackRegularZygote() {
        final AppZygote mockAppZygote = mock(AppZygote.class);
        final Process.ProcessStartResult res = new Process.ProcessStartResult();
        res.pid = TEST_PID;
        res.usingWrapper = false;
        res.isChildZygote = false;
        doReturn(res).when(mockAppZygote).startProcess(
                any(), any(), anyInt(), any(), anyInt(), anyInt(), anyInt(),
                any(), any(), any(), any(), any(), anyBoolean(),
                any(), any(), anyBoolean(), any(), any(), anyLong(), any());

        final ProcessRecord app = createMockProcessRecord(false);
        final HostingRecord hostingRecord = HostingRecord.byAppZygote(
                HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                new ComponentName(TEST_PACKAGE, "service"),
                TEST_PACKAGE, TEST_UID, "app_proc", false, 0, null);
        doReturn(hostingRecord).when(app).getHostingRecord();

        final String appZygoteName = (TEST_PACKAGE + "_zygote").intern();
        mProcessList.mAppZygotes.put(appZygoteName, TEST_UID, mockAppZygote);
        mProcessList.mAppZygoteProcesses.put(mockAppZygote, new ArrayList<>());

        mProcessList.startProcessLocked(app, hostingRecord, 0, false, false, null);

        assertThat(app.mProcessGroupCreated).isTrue();
    }

    private ProcessRecord createMockProcessRecord(boolean debuggable) {
        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", TEST_PACKAGE);
        doReturn(debuggable).when(app).isDebuggable();
        doReturn(new String[]{TEST_PACKAGE}).when(app).getProcessPackageNames();

        WindowProcessController wpc = mock(WindowProcessController.class);
        doReturn(wpc).when(app).getWindowProcessController();

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.processName = TEST_PACKAGE;
        appInfo.uid = TEST_UID;
        setField(app, "info", appInfo);

        return app;
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_singleActivity_flagEnabled() {
        final ProcessRecord clientApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_CLIENT,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(clientApp, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        // serviceApp should be below clientApp
        assertThat(lruList).containsExactly(serviceApp, clientApp).inOrder();
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_singleActivity_flagDisabled() {
        final ProcessRecord clientApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_CLIENT,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(clientApp, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        // serviceApp should be above clientApp (very top)
        assertThat(lruList).containsExactly(clientApp, serviceApp).inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_noActivity_flagEnabled() {
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        assertThat(lruList).containsExactly(serviceApp);
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_noActivity_flagDisabled() {
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        assertThat(lruList).containsExactly(serviceApp);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_multipleActivities_flagEnabled() {
        final ProcessRecord clientApp1 =
                createMockProcessRecordForLru(TEST_UID + 1, PROCESS_NAME_CLIENT1,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord clientApp2 =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_CLIENT2,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(clientApp1, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(clientApp2, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        // serviceApp should be below clientApp2 (but above clientApp1 because clientApp2 is more
        // recent)
        assertThat(lruList).containsExactly(clientApp1, serviceApp, clientApp2).inOrder();
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_LRU_POSITION_WITH_SINGLE_ACTIVITY)
    @SuppressWarnings("GuardedBy")
    public void updateLruProcess_multipleActivities_flagDisabled() {
        final ProcessRecord clientApp1 =
                createMockProcessRecordForLru(TEST_UID + 1, PROCESS_NAME_CLIENT1,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord clientApp2 =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_CLIENT2,
                        /* hasActivity= */ true, /* hasClientActivities= */ false);
        final ProcessRecord serviceApp =
                createMockProcessRecordForLru(TEST_UID, PROCESS_NAME_SERVICE,
                        /* hasActivity= */ false, /* hasClientActivities= */ true);

        mProcessList.updateLruProcessLocked(clientApp1, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(clientApp2, true, /* client= */ null);
        mProcessList.updateLruProcessLocked(serviceApp, true, /* client= */ null);

        final ArrayList<ProcessRecord> lruList = mProcessList.getLruProcessesLOSP();
        // serviceApp should be below clientApp2 (but above clientApp1 because clientApp2 is more
        // recent)
        assertThat(lruList).containsExactly(clientApp1, serviceApp, clientApp2).inOrder();
    }

    /**
     * Helper to create a mocked {@link ProcessRecord} configured with service and provider
     * states needed for verifying LRU updates.
     *
     * @param uid The process UID.
     * @param processName The name of the process.
     * @param hasActivity Whether the process itself has activities or recent tasks.
     * @param hasClientActivities Whether this process has clients with active activities.
     * @return A mocked {@link ProcessRecord} instance.
     */
    private ProcessRecord createMockProcessRecordForLru(int uid, String processName,
            boolean hasActivity, boolean hasClientActivities) {
        final ProcessRecord app = mock(ProcessRecord.class);
        doReturn(sNextPid++).when(app).getPid(); // Unique PID
        doReturn(false).when(app).isPendingStart();
        doReturn(hasActivity).when(app).hasActivitiesOrRecentTasks();
        setField(app, "processName", processName);

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.uid = uid;
        setField(app, "info", appInfo);

        final ProcessServiceRecord psr = mock(ProcessServiceRecord.class);
        doReturn(hasClientActivities).when(psr).hasClientActivities();
        doReturn(false).when(psr).isTreatLikeActivity();
        doReturn(0).when(psr).numberOfConnections();
        doReturn(0).when(psr).getConnectionGroup();
        doReturn(0).when(psr).getConnectionImportance();
        setField(app, "mServices", psr);

        final ProcessProviderRecord ppr = mock(ProcessProviderRecord.class);
        doReturn(0).when(ppr).numberOfProviderConnections();
        doReturn(ppr).when(app).getProviders();
        setField(app, "mProviders", ppr);

        return app;
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRemoveProcessFromAppZygoteLocked_withNullHostingRecord() throws Exception {
        final int appZygoteUid = Process.FIRST_APP_ZYGOTE_ISOLATED_UID;
        final String processName = "com.example.app.zygote";
        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.uid = appZygoteUid;
        appInfo.processName = processName;

        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", processName);
        setField(app, "info", appInfo);
        setField(app, "uid", appZygoteUid);
        setField(app, "appZygote", true);
        doReturn(appZygoteUid).when(app).getHostingDefiningUid();
        doReturn(false).when(app).isHostingNativeService();
        doReturn(null).when(app).getHostingRecord();

        ProcessList.IsolatedUidRangeAllocator allocator =
                spy(mProcessList.mAppIsolatedUidRangeAllocator);
        mProcessList.mAppIsolatedUidRangeAllocator = allocator;
        ProcessList.IsolatedUidRange mockRange = mock(ProcessList.IsolatedUidRange.class);
        doReturn(mockRange).when(allocator).getIsolatedUidRangeLocked(processName, appZygoteUid);

        Method method = ProcessList.class.getDeclaredMethod(
                "removeProcessFromAppZygoteLocked", ProcessRecord.class);
        method.setAccessible(true);

        // This call used to crash with NPE before the fix
        method.invoke(mProcessList, app);

        // Verify that it correctly freed the Isolated UID instead of skipping it
        verify(mockRange)
                .freeIsolatedUidLocked(appZygoteUid);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRemoveProcessNameLocked_withFailedAppZygote_cleansUp() throws Exception {
        final int appZygoteUid = Process.FIRST_APP_ZYGOTE_ISOLATED_UID;
        final String processName = "com.example.app.zygote";
        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.uid = appZygoteUid;
        appInfo.processName = processName;

        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", processName);
        setField(app, "info", appInfo);
        setField(app, "uid", appZygoteUid);
        setField(app, "appZygote", true);
        doReturn(appZygoteUid).when(app).getHostingDefiningUid();
        doReturn(false).when(app).isHostingNativeService();

        // Explicitly set null to simulate early failure before setStartParams
        doReturn(null).when(app).getHostingRecord();

        ProcessList.IsolatedUidRangeAllocator allocator =
                spy(mProcessList.mAppIsolatedUidRangeAllocator);
        mProcessList.mAppIsolatedUidRangeAllocator = allocator;
        ProcessList.IsolatedUidRange mockRange = mock(ProcessList.IsolatedUidRange.class);
        doReturn(mockRange).when(allocator).getIsolatedUidRangeLocked(processName, appZygoteUid);

        // Simulate AMS triggering a generic teardown cycle
        mProcessList.removeProcessNameLocked(processName, appZygoteUid, app);

        // Native cleanup should safely bubble all the way down without NPE
        verify(mockRange).freeIsolatedUidLocked(appZygoteUid);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRemoveProcessNameLocked_withNativeServiceAppZygote_cleansUp() throws Exception {
        final int appZygoteUid = Process.FIRST_APP_ZYGOTE_ISOLATED_UID;
        final String processName = "com.example.app.zygote";
        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.uid = appZygoteUid;
        appInfo.processName = processName;

        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", processName);
        setField(app, "info", appInfo);
        setField(app, "uid", appZygoteUid);
        setField(app, "appZygote", true);
        doReturn(appZygoteUid).when(app).getHostingDefiningUid();
        doReturn(true).when(app).isHostingNativeService();

        // Explicitly set null to simulate early failure before setStartParams
        doReturn(null).when(app).getHostingRecord();

        ProcessList.IsolatedUidRangeAllocator allocator =
                spy(mProcessList.mAppIsolatedUidRangeAllocator);
        mProcessList.mAppIsolatedUidRangeAllocator = allocator;
        ProcessList.IsolatedUidRange mockRange = mock(ProcessList.IsolatedUidRange.class);
        doReturn(mockRange).when(allocator).getIsolatedUidRangeLocked(processName, appZygoteUid);

        // Simulate AMS triggering a generic teardown cycle
        mProcessList.removeProcessNameLocked(processName, appZygoteUid, app);

        // Native cleanup should safely bubble all the way down without NPE
        verify(mockRange).freeIsolatedUidLocked(appZygoteUid);
    }
}
