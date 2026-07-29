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
import static com.android.server.am.AmReflectionUtils.setField;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

import android.app.AppGlobals;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManagerInternal;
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

import java.util.ArrayList;

@RunWith(JUnit4.class)
public final class ProcessListTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_PACKAGE = "com.victim";
    private static final int TEST_UID = 10080;
    private static final int TEST_PID = 12345;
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

    private ProcessRecord createMockProcessRecord(boolean debuggable) {
        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", TEST_PACKAGE);
        doReturn(debuggable).when(app).isDebuggable();
        doReturn(new String[]{TEST_PACKAGE}).when(app).getProcessPackageNames();

        WindowProcessController wpc = mock(WindowProcessController.class);
        doReturn(wpc).when(app).getWindowProcessController();

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.uid = TEST_UID;
        setField(app, "info", appInfo);

        return app;
    }
}
