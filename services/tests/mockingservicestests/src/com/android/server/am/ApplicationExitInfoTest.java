/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE;
import static android.os.Process.INVALID_UID;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.server.am.ActivityManagerService.Injector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.annotation.CurrentTimeMillisLong;
import android.app.ApplicationErrorReport;
import android.app.ApplicationExitInfo;
import android.app.RemoteServiceException;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.os.Debug;
import android.os.FileUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Parcel;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.system.OsConstants;
import android.text.TextUtils;
import android.util.Pair;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.internal.util.ArrayUtils;
import com.android.server.LocalServices;
import com.android.server.PackageWatchdog;
import com.android.server.ServiceThread;
import com.android.server.am.psc.MockUtils;
import com.android.server.am.psc.PlatformCompatCache;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

/**
 * Test class for {@link android.app.ApplicationExitInfo}.
 *
 * Build/Install/Run:
 *  atest ApplicationExitInfoTest
 */
@Presubmit
public class ApplicationExitInfoTest {
    private static final String TAG = ApplicationExitInfoTest.class.getSimpleName();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public ServiceThreadRule mServiceThreadRule = new ServiceThreadRule();
    @Mock private AppOpsService mAppOpsService;
    @Mock private PackageManagerInternal mPackageManagerInt;

    private Context mContext = getInstrumentation().getTargetContext();
    private TestInjector mInjector;
    private ActivityManagerService mAms;
    private ProcessList mProcessList;
    private AppExitInfoTracker mAppExitInfoTracker;
    private Handler mHandler;
    private HandlerThread mHandlerThread;

    private static final int PCC_UID = Process.FIRST_PCC_UID + 1;
    private static final int PCC_PACKAGE_UID = Process.FIRST_APPLICATION_UID + 1;
    private static final int PCC_PID = 12345;
    private static final String PCC_PROCESS = "com.android.test.pcc:process";
    private static final String PCC_PACKAGE = "com.android.test.pcc";
    private static final long NOW = System.currentTimeMillis();
    private static final int CONNECTION_GROUP = 0;
    private static final int EXIT_STATUS = 0;

    @BeforeClass
    public static void setUpOnce() {
        System.setProperty("dexmaker.share_classloader", "true");
    }

    @Before
    public void setUp() {
        PlatformCompatCache.resetForTesting();
        MockitoAnnotations.initMocks(this);

        mHandlerThread = new HandlerThread(TAG);
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper(), msg -> {
            if (msg.what == ActivityManagerService.SHOW_ERROR_UI_MSG) {
                if (mAms != null && mAms.mAppErrors != null) {
                    mAms.mAppErrors.handleShowAppErrorUi(msg);
                }
                return true;
            }
            return false;
        });
        mProcessList = spy(new ProcessList());
        ProcessList.sKillHandler = null;
        mAppExitInfoTracker = spy(new AppExitInfoTracker());
        setFieldValue(AppExitInfoTracker.class, mAppExitInfoTracker, "mIsolatedUidRecords",
                spy(mAppExitInfoTracker.new IsolatedUidRecords()));
        setFieldValue(AppExitInfoTracker.class, mAppExitInfoTracker, "mAppExitInfoSourceZygote",
                spy(mAppExitInfoTracker.new AppExitInfoExternalSource("zygote", null)));
        setFieldValue(AppExitInfoTracker.class, mAppExitInfoTracker, "mAppExitInfoSourceLmkd",
                spy(mAppExitInfoTracker.new AppExitInfoExternalSource("lmkd",
                        ApplicationExitInfo.REASON_LOW_MEMORY)));
        setFieldValue(AppExitInfoTracker.class, mAppExitInfoTracker, "mAppTraceRetriever",
                spy(mAppExitInfoTracker.new AppTraceRetriever()));
        setFieldValue(ProcessList.class, mProcessList, "mAppExitInfoTracker", mAppExitInfoTracker);
        mInjector = new TestInjector(mContext);
        mAms = new ActivityManagerService(mInjector, mServiceThreadRule.getThread());
        AppErrors appErrors = spy(new AppErrors(mContext, mAms, mock(PackageWatchdog.class)));
        doAnswer(invocation -> {
            Message msg = invocation.getArgument(0);
            AppErrorDialog.Data data = (AppErrorDialog.Data) msg.obj;
            data.result.set(0);
            return null;
        }).when(appErrors).handleShowAppErrorUi(any());
        setFieldValue(ActivityManagerService.class, mAms, "mAppErrors", appErrors);
        mAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mAms.mActivityTaskManager.initialize(null, null, mAms.mProcessStateController,
                mContext.getMainLooper());
        mAms.mAtmInternal = spy(mAms.mActivityTaskManager.getAtmInternal());
        doReturn(0).when(mAms.mAtmInternal).finishTopCrashedActivities(any(), anyString());
        mAms.mPackageManagerInt = mPackageManagerInt;
        doReturn(new ComponentName("", "")).when(mPackageManagerInt).getSystemUiServiceComponent();
        // Remove stale instance of PackageManagerInternal if there is any
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInt);

        mAppExitInfoTracker.clearProcessExitInfo(true);
        mAppExitInfoTracker.mAppExitInfoLoaded.set(true);
        mAppExitInfoTracker.mProcExitStoreDir = new File(mContext.getFilesDir(),
                AppExitInfoTracker.APP_EXIT_STORE_DIR);
        assertTrue(FileUtils.createDir(mAppExitInfoTracker.mProcExitStoreDir));
        mAppExitInfoTracker.mProcExitInfoFile = new File(mAppExitInfoTracker.mProcExitStoreDir,
                AppExitInfoTracker.APP_EXIT_INFO_FILE);

        doNothing().when(mAppExitInfoTracker).schedulePersistProcessExitInfo(anyBoolean());
        doReturn(/* toBeReturned */ true).when(mAppExitInfoTracker).isFresh(anyLong());
    }

    @After
    public void tearDown() {
        PlatformCompatCache.resetForTesting();
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        mHandlerThread.quit();
        ProcessList.sKillHandler = null;
    }

    private static <T> void setFieldValue(Class clazz, Object obj, String fieldName, T val) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            Field mfield = Field.class.getDeclaredField("accessFlags");
            mfield.setAccessible(true);
            mfield.setInt(field, mfield.getInt(field) & ~(Modifier.FINAL | Modifier.PRIVATE));
            field.set(obj, val);
        } catch (NoSuchFieldException | IllegalAccessException e) {
        }
    }

    private void updateExitInfo(ProcessRecord app, @CurrentTimeMillisLong long timestamp) {
        ApplicationExitInfo raw = mAppExitInfoTracker.obtainRawRecord(app, timestamp);
        mAppExitInfoTracker.handleNoteProcessDiedLocked(raw);
        mAppExitInfoTracker.recycleRawRecord(raw);
    }

    private void noteAppKill(ProcessRecord app, int reason, int subReason, String msg,
            @CurrentTimeMillisLong long timestamp) {
        ApplicationExitInfo raw = mAppExitInfoTracker.obtainRawRecord(app, timestamp);
        raw.setReason(reason);
        raw.setSubReason(subReason);
        raw.setDescription(msg);
        mAppExitInfoTracker.handleNoteAppKillLocked(raw);
        mAppExitInfoTracker.recycleRawRecord(raw);
    }

    @Test
    public void testApplicationExitInfo() throws Exception {
        testApplicationExitInfoVariant(/*isNativeService=*/ false);
    }

    @Test
    @EnableFlags(android.os.Flags.FLAG_NATIVE_APP_ZYGOTE)
    public void testApplicationExitInfoNative() throws Exception {
        testApplicationExitInfoVariant(/*isNativeService=*/ true);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testAnomalyReasonToString() {
        assertEquals("ANOMALY", ApplicationExitInfo.reasonCodeToString(
                ApplicationExitInfo.REASON_ANOMALY));
        assertEquals("GENERIC ANOMALY", ApplicationExitInfo.subreasonToString(
        ApplicationExitInfo.SUBREASON_ANOMALY_GENERIC));
    }

    @Test
    public void testApplicationExitInfoPcc() throws Exception {
        mAppExitInfoTracker.clearProcessExitInfo(true);
        mAppExitInfoTracker.mAppExitInfoLoaded.set(true);
        mAppExitInfoTracker.mProcExitStoreDir = new File(mContext.getFilesDir(),
                AppExitInfoTracker.APP_EXIT_STORE_DIR);
        assertTrue(FileUtils.createDir(mAppExitInfoTracker.mProcExitStoreDir));
        mAppExitInfoTracker.mProcExitInfoFile = new File(mAppExitInfoTracker.mProcExitStoreDir,
                AppExitInfoTracker.APP_EXIT_INFO_FILE);

        doNothing().when(mAppExitInfoTracker).schedulePersistProcessExitInfo(anyBoolean());
        doReturn(/* toBeReturned */ true).when(mAppExitInfoTracker).isFresh(anyLong());

        final int pccUid = Process.FIRST_PCC_UID + 1;
        final int packageUid = Process.FIRST_APPLICATION_UID + 1;
        final int pid = 12345;
        final String processName = "com.android.test.pcc:process";
        final String packageName = "com.android.test.pcc";
        final long now = System.currentTimeMillis();
        final int connectionGroup = 0;
        final int status = 0;
        final int pss = 1000;
        final int rss = 2000;

        final byte[] pccData = {(byte) 0x01, (byte) 0x02, (byte) 0x03, (byte) 0x04};
        mAppExitInfoTracker.setProcessStateSummary(PCC_UID, PCC_PID, pccData);

        final File traceFile = new File(mContext.getFilesDir(), "anr_pcc.txt");
        final int traceSize = 1024;
        final int traceStart = 0;
        final int traceEnd = 1024;
        createRandomFile(traceFile, traceSize);
        mAppExitInfoTracker.handleLogAnrTrace(PCC_PID, PCC_UID, new String[]{PCC_PACKAGE},
                traceFile, traceStart, traceEnd);

        ProcessRecord app = makeProcessRecord(
                PCC_PID,                     // pid
                PCC_UID,                     // uid
                PCC_PACKAGE_UID,             // packageUid
                null,                        // definingUid
                CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, // procstate
                pss,
                rss,
                PCC_PROCESS,
                PCC_PACKAGE,
                false);         // isNativeService

        doReturn(new Pair<Long, Object>(NOW,
                Integer.valueOf(makeExitStatus(/* exitCode */ 0))))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(/* lmkdReportedRss */ null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());

        updateExitInfo(app, NOW);

        ArrayList<ApplicationExitInfo> list = new ArrayList<>();

        // Should be retrievable by package name and PCC UID
        mAppExitInfoTracker.getExitInfo(packageName, pccUid, pid, /* maxNum */ 0, list);
        assertEquals(1, list.size());
        verifyApplicationExitInfo(list.get(0), now, pid, pccUid, packageUid, /* definingUid */ null,
                processName, connectionGroup, ApplicationExitInfo.REASON_EXIT_SELF,
                /* subReason */ null, status, (long) pss, (long) rss, IMPORTANCE_CACHED,
                /* description */ null);
        ApplicationExitInfo info = list.get(0);

        // Trace file and processStateSummary should exist under pcc uid
        assertTrue(ArrayUtils.equals(info.getProcessStateSummary(), pccData, pccData.length));
        verifyTraceFile(traceFile, traceStart, info.getTraceFile(), /* traceStart */ 0,
                /* length */ traceEnd - traceStart);
        traceFile.delete();
        info.getTraceFile().delete();

        // Should also be retrievable by package name and package UID
        list.clear();
        mAppExitInfoTracker.getExitInfo(packageName, packageUid, pid, 0, list);
        assertEquals(1, list.size());
        info = list.get(0);
        verifyApplicationExitInfo(info, now, pid, pccUid, packageUid,
                /* definingUid */ null, processName, connectionGroup,
                ApplicationExitInfo.REASON_EXIT_SELF, /* subReason */ null, status, (long) pss,
                (long) rss, IMPORTANCE_CACHED, /* description */ null);
        // Trace file and processStateSummary should not exist under package uid
        assertNull(info.getProcessStateSummary());
        assertNull(info.getTraceFile());
    }

    @Test
    public void testApplicationExitInfoPccUpdate() throws Exception {
        final int pss = 1000;
        final int rss = 2000;

        ProcessRecord app = makeProcessRecord(
                PCC_PID,                     // pid
                PCC_UID,                     // uid
                PCC_PACKAGE_UID,
                null,              // definingUid
                CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, // procstate
                pss,
                rss,
                PCC_PROCESS,
                PCC_PACKAGE,
                false);         // isNativeService

        // 1. Create the records first via noteAppKill
        noteAppKill(app, ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_UNKNOWN, "initial kill", NOW);

        // 2. Mock Zygote info for later update
        doReturn(new Pair<Long, Object>(NOW, makeExitStatus(0)))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());

        // 3. Update the exit info (this calls handleNoteProcessDiedLocked)
        updateExitInfo(app, NOW);

        ArrayList<ApplicationExitInfo> list = new ArrayList<>();

        // Verify PCC UID info has updated reason
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_UID, PCC_PID, /* maxNum */ 0, list);
        int expectedExitInfoListSize = 1;
        assertEquals(expectedExitInfoListSize, list.size());
        ApplicationExitInfo info = list.get(expectedExitInfoListSize - 1);
        assertEquals(ApplicationExitInfo.REASON_EXIT_SELF, info.getReason());
        list.clear();

        // Verify package UID info has updated reason (REASON_EXIT_SELF because of Zygote status
        // 0)
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_PACKAGE_UID, PCC_PID, /* maxNum */ 0,
                list);
        assertEquals(1, list.size());
        info = list.get(0);
        assertEquals(ApplicationExitInfo.REASON_EXIT_SELF, info.getReason());
    }

    @Test
    public void testApplicationExitInfoPccLateUpdate() throws Exception {
        final int pss = 1000;
        final int rss = 2000;

        ProcessRecord app = makeProcessRecord(
                PCC_PID,                         // pid
                PCC_UID,                         // uid
                PCC_PACKAGE_UID,
                null,                 // definingUid
                CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY,    // procstate
                pss,
                rss,
                PCC_PROCESS,
                PCC_PACKAGE,
                false);           // isNativeService

        // 1. Create the records first via noteProcessDied
        // This will create records with REASON_UNKNOWN because Zygote/Lmkd haven't reported yet
        doReturn(/* zygoteReportedRss */ null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(/* lmkdReportedRss */ null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());

        mAppExitInfoTracker.handleNoteProcessDiedLocked(
                mAppExitInfoTracker.obtainRawRecord(app, NOW));

        ArrayList<ApplicationExitInfo> list = new ArrayList<ApplicationExitInfo>();

        // Verify initial state: package record should be REASON_UNKNOWN
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_PACKAGE_UID, PCC_PID,
                /* maxNum */ 0, list);
        assertEquals(/* expected */ 1, list.size());
        assertEquals(ApplicationExitInfo.REASON_UNKNOWN, list.get(0).getReason());
        // Verify initial state: PCC record should be REASON_UNKNOWN
        list.clear();
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_UID, PCC_PID, /* maxNum */ 0, list);
        assertEquals(/* expected */ 1, list.size());
        assertEquals(ApplicationExitInfo.REASON_UNKNOWN, list.get(0).getReason());

        // 2. Late Zygote report (this calls updateExitInfoIfNecessaryLocked)
        final int exitStatus = makeExitStatus(/* exitCode */ 0);
        mAppExitInfoTracker.mAppExitInfoSourceZygote.onProcDied(PCC_PID, PCC_UID, exitStatus,
                /* rssKb */ null);

        // Verify package UID info has updated reason (REASON_EXIT_SELF because of Zygote
        // status 0)
        list.clear();
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_PACKAGE_UID, PCC_PID,
                /* maxNum */ 0, list);
        assertEquals(/* expected */ 1, list.size());
        assertEquals(ApplicationExitInfo.REASON_EXIT_SELF, list.get(0).getReason());

        // Verify PCC UID info ALSO has updated reason
        list.clear();
        mAppExitInfoTracker.getExitInfo(PCC_PACKAGE, PCC_UID, PCC_PID, /* maxNum */ 0,
                list);
        assertEquals(/* expected */ 1, list.size());
        assertEquals(ApplicationExitInfo.REASON_EXIT_SELF, list.get(0).getReason());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testScheduleAppCrash_writesCustomCrashInfo() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        synchronized (mAms.mPidsSelfLocked) {
            mAms.mPidsSelfLocked.doAddInternal(pid, app);
        }

        mAms.mAppErrors.scheduleAppCrashLocked(
                uid, pid, packageName, app.userId,
                "Custom Anomaly Message",
                /* force= */ false,
                RemoteServiceException.AnomalyDetectedException.TYPE_ID,
                /* extras= */ null,
                ApplicationExitInfo.REASON_ANOMALY,
                ApplicationExitInfo.SUBREASON_UNKNOWN);

        assertEquals(ApplicationExitInfo.REASON_ANOMALY,
                app.mErrorState.getPendingCrashReason());
        assertEquals(ApplicationExitInfo.SUBREASON_UNKNOWN,
                app.mErrorState.getPendingCrashSubReason());
        assertEquals("Custom Anomaly Message",
                app.mErrorState.getPendingCrashDescription());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testScheduleAppCrash_preservesCustomCrashInfoWhenForceKillApplication() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        synchronized (mAms.mPidsSelfLocked) {
            mAms.mPidsSelfLocked.doAddInternal(pid, app);
        }

        Handler spyHandler = spy(mAms.mHandler);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(spyHandler).postDelayed(any(Runnable.class), anyLong());
        setFieldValue(ActivityManagerService.class, mAms, "mHandler", spyHandler);

        mAms.mAppErrors.scheduleAppCrashLocked(
                uid, pid, packageName, app.userId,
                "Custom Anomaly Message",
                /* force= */ true,
                RemoteServiceException.AnomalyDetectedException.TYPE_ID,
                /* extras= */ null,
                ApplicationExitInfo.REASON_ANOMALY,
                ApplicationExitInfo.SUBREASON_ANOMALY_GENERIC);

        verify(mProcessList).noteAppKill(
                eq(app),
                eq(ApplicationExitInfo.REASON_ANOMALY),
                eq(ApplicationExitInfo.SUBREASON_ANOMALY_GENERIC),
                eq("Custom Anomaly Message"),
                any());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testScheduleAppCrash_preservesStandardCrashInfoWhenForceKillApplication() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        synchronized (mAms.mPidsSelfLocked) {
            mAms.mPidsSelfLocked.doAddInternal(pid, app);
        }

        Handler spyHandler = spy(mAms.mHandler);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            r.run();
            return true;
        }).when(spyHandler).postDelayed(any(Runnable.class), anyLong());
        setFieldValue(ActivityManagerService.class, mAms, "mHandler", spyHandler);

        mAms.mAppErrors.scheduleAppCrashLocked(
                uid, pid, packageName, app.userId,
                /* message= */ "",
                /* force= */ true,
                RemoteServiceException.AnomalyDetectedException.TYPE_ID,
                /* extras= */ null,
                ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.SUBREASON_UNKNOWN);

        verify(mProcessList).noteAppKill(
                eq(app),
                eq(ApplicationExitInfo.REASON_OTHER),
                eq(ApplicationExitInfo.SUBREASON_INVALID_STATE),
                eq("killed for invalid state"),
                any());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testCrashApplicationInner_readsCustomCrashInfo() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        app.mErrorState.setPendingCrashReason(ApplicationExitInfo.REASON_ANOMALY);
        app.mErrorState.setPendingCrashSubReason(ApplicationExitInfo.SUBREASON_ANOMALY_GENERIC);
        app.mErrorState.setPendingCrashDescription("Custom Anomaly Message");

        ApplicationErrorReport.CrashInfo crashInfo = new ApplicationErrorReport.CrashInfo();
        crashInfo.exceptionClassName = "RemoteServiceException$AnomalyDetectedException";
        crashInfo.exceptionMessage = "Custom Anomaly Message";

        mAms.mAppErrors.crashApplication(app, crashInfo);

        verify(mProcessList).noteAppKill(
                eq(app),
                eq(ApplicationExitInfo.REASON_ANOMALY),
                eq(ApplicationExitInfo.SUBREASON_ANOMALY_GENERIC),
                eq("Custom Anomaly Message"));
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testCrashApplicationInner_standardNativeCrashPreservesNativeReason() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        app.mErrorState.setPendingCrashReason(ApplicationExitInfo.REASON_CRASH);

        ApplicationErrorReport.CrashInfo crashInfo = new ApplicationErrorReport.CrashInfo();
        crashInfo.exceptionClassName = "Native crash";

        mAms.mAppErrors.crashApplication(app, crashInfo);

        verify(mProcessList).noteAppKill(
                eq(app),
                eq(ApplicationExitInfo.REASON_CRASH_NATIVE),
                anyInt(),
                anyString());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @DisableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testScheduleAppCrash_writesStandardCrashInfo() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        synchronized (mAms.mPidsSelfLocked) {
            mAms.mPidsSelfLocked.doAddInternal(pid, app);
        }

        mAms.mAppErrors.scheduleAppCrashLocked(
                uid, pid, packageName, app.userId,
                "Custom Anomaly Message",
                /* force= */ false,
                RemoteServiceException.AnomalyDetectedException.TYPE_ID,
                /* extras= */ null,
                ApplicationExitInfo.REASON_ANOMALY,
                ApplicationExitInfo.SUBREASON_UNKNOWN);

        assertEquals(ApplicationExitInfo.REASON_CRASH, app.mErrorState.getPendingCrashReason());
        assertNull(app.mErrorState.getPendingCrashDescription());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @DisableFlags(android.app.Flags.FLAG_ANOMALY_TREATMENTS_PLATFORM)
    public void testCrashApplicationInner_readsStandardCrashInfo() {
        final int pid = 12345;
        final int uid = 10123;
        final String processName = "com.android.test.app";
        final String packageName = "com.android.test.app";

        ProcessRecord app = makeProcessRecord(
                pid, uid, uid, null, CONNECTION_GROUP,
                PROCESS_STATE_LAST_ACTIVITY, 1000, 2000,
                processName, packageName, false);

        app.mErrorState.setPendingCrashReason(ApplicationExitInfo.REASON_CRASH);
        app.mErrorState.setPendingCrashSubReason(
                ApplicationExitInfo.SUBREASON_EXCESSIVE_ENQUEUED_BROADCASTS_COUNT);
        app.mErrorState.setPendingCrashDescription("Excessive enqueued broadcasts");

        ApplicationErrorReport.CrashInfo crashInfo = new ApplicationErrorReport.CrashInfo();
        crashInfo.exceptionClassName =
                "RemoteServiceException$ExcessiveEnqueuedBroadcastsException";
        crashInfo.exceptionMessage = "Excessive enqueued broadcasts";

        mAms.mAppErrors.crashApplication(app, crashInfo);

        verify(mProcessList).noteAppKill(
                eq(app),
                eq(ApplicationExitInfo.REASON_CRASH),
                eq(ApplicationExitInfo.SUBREASON_EXCESSIVE_ENQUEUED_BROADCASTS_COUNT),
                eq("Excessive enqueued broadcasts"));
    }

    private void testApplicationExitInfoVariant(boolean isNativeService) throws Exception {
        final int app1Uid = 10123;
        final int app1Pid1 = 12345;
        final int app1Pid2 = 12346;
        final int app1sPid1 = 13456;
        final int app1DefiningUid = 23456;
        final int app1ConnectiongGroup = 10;
        final int app1UidUser2 = 1010123;
        final int app1PidUser2 = 12347;
        final long app1Pss1 = 34567;
        final long app1Rss1 = 45678;
        final long app1Pss2 = 34568;
        final long app1Rss2 = 45679;
        final long app1Pss3 = 34569;
        final long app1Rss3 = 45680;
        final long app1sPss1 = 56789;
        final long app1sRss1 = 67890;
        final String app1ProcessName = "com.android.test.stub1:process";
        final String app1PackageName = "com.android.test.stub1";
        final String app1sProcessName = "com.android.test.stub_shared:process";
        final String app1sPackageName = "com.android.test.stub_shared";
        final byte[] app1Cookie1 = {(byte) 0x01, (byte) 0x02, (byte) 0x03, (byte) 0x04,
                (byte) 0x05, (byte) 0x06, (byte) 0x07, (byte) 0x08};
        final byte[] app1Cookie2 = {(byte) 0x08, (byte) 0x07, (byte) 0x06, (byte) 0x05,
                (byte) 0x04, (byte) 0x03, (byte) 0x02, (byte) 0x01};

        final long now1 = 1;
        ProcessRecord app = makeProcessRecord(
                app1Pid1,                    // pid
                app1Uid,                     // uid
                app1Uid,                     // packageUid
                null,                        // definingUid
                0,                           // connectionGroup
                PROCESS_STATE_LAST_ACTIVITY, // procstate
                app1Pss1,                    // pss
                app1Rss1,                    // rss
                app1ProcessName,             // processName
                app1PackageName,             // packageName
                isNativeService);
        MockUtils.setHasShownUi(app, true);

        // Case 1: basic System.exit() test
        int exitCode = 5;
        mAppExitInfoTracker.setProcessStateSummary(app1Uid, app1Pid1, app1Cookie1);
        assertTrue(ArrayUtils.equals(mAppExitInfoTracker.getProcessStateSummary(app1Uid,
                app1Pid1), app1Cookie1, app1Cookie1.length));
        doReturn(new Pair<Long, Object>(now1, Integer.valueOf(makeExitStatus(exitCode))))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        updateExitInfo(app, now1);

        ArrayList<ApplicationExitInfo> list = new ArrayList<ApplicationExitInfo>();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1Uid, app1Pid1, 0, list);
        assertEquals(1, list.size());

        ApplicationExitInfo info = list.get(0);

        verifyApplicationExitInfo(
                info,                                 // info
                now1,                                 // timestamp
                app1Pid1,                             // pid
                app1Uid,                              // uid
                app1Uid,                              // packageUid
                null,                                 // definingUid
                app1ProcessName,                      // processName
                0,                                    // connectionGroup
                ApplicationExitInfo.REASON_EXIT_SELF, // reason
                null,                                 // subReason
                exitCode,                             // status
                app1Pss1,                             // pss
                app1Rss1,                             // rss
                IMPORTANCE_CACHED,                    // importance
                null);                                // description

        assertTrue(ArrayUtils.equals(info.getProcessStateSummary(), app1Cookie1,
                app1Cookie1.length));
        assertEquals(info.getTraceInputStream(), null);

        // Now create a process record from a different package but shared UID.
        sleep(1);
        final long now1s = System.currentTimeMillis();
        app = makeProcessRecord(
                app1sPid1,                   // pid
                app1Uid,                     // uid
                app1Uid,                     // packageUid
                null,                        // definingUid
                0,                           // connectionGroup
                PROCESS_STATE_BOUND_TOP,     // procstate
                app1sPss1,                   // pss
                app1sRss1,                   // rss
                app1sProcessName,            // processName
                app1sPackageName,            // packageName
                isNativeService);
        doReturn(new Pair<Long, Object>(now1s, Integer.valueOf(0)))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        noteAppKill(app, ApplicationExitInfo.REASON_USER_REQUESTED,
                ApplicationExitInfo.SUBREASON_UNKNOWN, null, now1s);

        // Case 2: create another app1 process record with a different pid
        sleep(1);
        final long now2 = 2;
        app = makeProcessRecord(
                app1Pid2,               // pid
                app1Uid,                // uid
                app1Uid,                // packageUid
                app1DefiningUid,        // definingUid
                app1ConnectiongGroup,   // connectionGroup
                PROCESS_STATE_RECEIVER, // procstate
                app1Pss2,               // pss
                app1Rss2,               // rss
                app1ProcessName,        // processName
                app1PackageName,        // packageName
                isNativeService);
        exitCode = 6;

        mAppExitInfoTracker.setProcessStateSummary(app1Uid, app1Pid2, app1Cookie1);
        // Override with a different cookie
        mAppExitInfoTracker.setProcessStateSummary(app1Uid, app1Pid2, app1Cookie2);
        assertTrue(ArrayUtils.equals(mAppExitInfoTracker.getProcessStateSummary(app1Uid,
                app1Pid2), app1Cookie2, app1Cookie2.length));
        doReturn(new Pair<Long, Object>(now2, Integer.valueOf(makeExitStatus(exitCode))))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        updateExitInfo(app, now2);
        list.clear();

        // Get all the records for app1Uid
        mAppExitInfoTracker.getExitInfo(null, app1Uid, 0, 0, list);
        assertEquals(3, list.size());

        info = list.get(1);

        verifyApplicationExitInfo(
                info,                                 // info
                now2,                                 // timestamp
                app1Pid2,                             // pid
                app1Uid,                              // uid
                app1Uid,                              // packageUid
                app1DefiningUid,                      // definingUid
                app1ProcessName,                      // processName
                app1ConnectiongGroup,                 // connectionGroup
                ApplicationExitInfo.REASON_EXIT_SELF, // reason
                null,                                 // subReason
                exitCode,                             // status
                app1Pss2,                             // pss
                app1Rss2,                             // rss
                IMPORTANCE_SERVICE,                   // importance
                null);                                // description

        assertTrue(ArrayUtils.equals(info.getProcessStateSummary(), app1Cookie2,
                app1Cookie2.length));

        info = list.get(0);
        verifyApplicationExitInfo(
                info,                                      // info
                now1s,                                     // timestamp
                app1sPid1,                                 // pid
                app1Uid,                                   // uid
                app1Uid,                                   // packageUid
                null,                                      // definingUid
                app1sProcessName,                          // processName
                0,                                         // connectionGroup
                ApplicationExitInfo.REASON_USER_REQUESTED, // reason
                null,                                      // subReason
                null,                                      // status
                app1sPss1,                                 // pss
                app1sRss1,                                 // rss
                IMPORTANCE_FOREGROUND,                     // importance
                null);                                     // description

        info = list.get(2);
        assertTrue(ArrayUtils.equals(info.getProcessStateSummary(), app1Cookie1,
                app1Cookie1.length));

        // Only the first exit info has HasShownUi flag, so it should be returned
        // even though it's not the latest exit info.
        info = mAppExitInfoTracker.getLastExitInfoForUiProcess(
                app1PackageName, app1Uid, app1ProcessName);
        assertNotNull(info);
        assertEquals(app1Pid1, info.getPid());

        // Case 3: Create an instance of app1 with different user, and died because of SIGKILL
        sleep(1);
        final long now3 = System.currentTimeMillis();
        int sigNum = OsConstants.SIGKILL;
        app = makeProcessRecord(
                app1PidUser2,                           // pid
                app1UidUser2,                           // uid
                app1UidUser2,                           // packageUid
                null,                                   // definingUid
                0,                                      // connectionGroup
                PROCESS_STATE_BOUND_FOREGROUND_SERVICE, // procstate
                app1Pss3,                               // pss
                app1Rss3,                               // rss
                app1ProcessName,                        // processName
                app1PackageName,                        // packageName
                isNativeService);
        doReturn(new Pair<Long, Object>(now3, Integer.valueOf(makeSignalStatus(sigNum))))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        updateExitInfo(app, now3);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1UidUser2, app1PidUser2, 0, list);

        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                // info
                now3,                                // timestamp
                app1PidUser2,                        // pid
                app1UidUser2,                        // uid
                app1UidUser2,                        // packageUid
                null,                                // definingUid
                app1ProcessName,                     // processName
                0,                                   // connectionGroup
                ApplicationExitInfo.REASON_SIGNALED, // reason
                null,                                 // subReason
                sigNum,                              // status
                app1Pss3,                            // pss
                app1Rss3,                            // rss
                IMPORTANCE_FOREGROUND_SERVICE,       // importance
                null);                               // description

        // try go get all from app1UidUser2
        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1UidUser2, 0, 0, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                // info
                now3,                                // timestamp
                app1PidUser2,                        // pid
                app1UidUser2,                        // uid
                app1UidUser2,                        // packageUid
                null,                                // definingUid
                app1ProcessName,                     // processName
                0,                                   // connectionGroup
                ApplicationExitInfo.REASON_SIGNALED, // reason
                null,                                // subReason
                sigNum,                              // status
                app1Pss3,                            // pss
                app1Rss3,                            // rss
                IMPORTANCE_FOREGROUND_SERVICE,       // importance
                null);                               // description

        // Since the exit info doesn't have HasShownUi flag set, we should get null.
        info = mAppExitInfoTracker.getLastExitInfoForUiProcess(
                app1PackageName, app1UidUser2, app1ProcessName);
        assertNull(info);

        /*
         * Case 4: Create a process from another package with kill from lmkd
         * We expect LMKD's reported RSS to be the process' last seen RSS.
         */
        final int app2UidUser2 = 1010234;
        final int app2PidUser2 = 12348;
        final long app2Pss1 = 54321;
        final long app2Rss1 = 65432;
        final long lmkd_reported_rss = 43215;
        final String app2ProcessName = "com.android.test.stub2:process";
        final String app2PackageName = "com.android.test.stub2";

        sleep(1);
        final long now4 = System.currentTimeMillis();
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(new Pair<Long, Object>(now4, Long.valueOf(lmkd_reported_rss)))
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());

        app = makeProcessRecord(
                app2PidUser2,                // pid
                app2UidUser2,                // uid
                app2UidUser2,                // packageUid
                null,                        // definingUid
                0,                           // connectionGroup
                PROCESS_STATE_CACHED_EMPTY,  // procstate
                app2Pss1,                    // pss
                app2Rss1,                    // rss
                app2ProcessName,             // processName
                app2PackageName,             // packageName
                isNativeService);
        updateExitInfo(app, now4);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app2PackageName, app2UidUser2, app2PidUser2, 0, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                     // info
                now4,                                     // timestamp
                app2PidUser2,                             // pid
                app2UidUser2,                             // uid
                app2UidUser2,                             // packageUid
                null,                                     // definingUid
                app2ProcessName,                          // processName
                0,                                        // connectionGroup
                ApplicationExitInfo.REASON_LOW_MEMORY,    // reason
                null,                                     // subReason
                0,                                        // status
                app2Pss1,                                 // pss
                lmkd_reported_rss,                        // rss
                IMPORTANCE_CACHED,                        // importance
                null);                                    // description

        // Verify to get all from User2 regarding app2
        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app2UidUser2, 0, 0, list);
        assertEquals(1, list.size());

        info = list.get(0);

        // Verify the AppExitInfo has the LMKD reported RSS
        assertEquals(lmkd_reported_rss, info.getRss());

        // Case 5: App native crash
        final int app3UidUser2 = 1010345;
        final int app3PidUser2 = 12349;
        final int app3ConnectiongGroup = 4;
        final long app3Pss1 = 54320;
        final long app3Rss1 = 65430;
        final String app3ProcessName = "com.android.test.stub3:process";
        final String app3PackageName = "com.android.test.stub3";
        final String app3Description = "native crash";

        sleep(1);
        final long now5 = System.currentTimeMillis();
        sigNum = OsConstants.SIGABRT;
        doReturn(new Pair<Long, Object>(now5, Integer.valueOf(makeSignalStatus(sigNum))))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        app = makeProcessRecord(
                app3PidUser2,            // pid
                app3UidUser2,            // uid
                app3UidUser2,            // packageUid
                null,                    // definingUid
                app3ConnectiongGroup,    // connectionGroup
                PROCESS_STATE_BOUND_TOP, // procstate
                app3Pss1,                // pss
                app3Rss1,                // rss
                app3ProcessName,         // processName
                app3PackageName,         // packageName
                isNativeService);
        noteAppKill(app, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.SUBREASON_UNKNOWN, app3Description, now5);

        updateExitInfo(app, now5);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app3PackageName, app3UidUser2, app3PidUser2, 0, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                            // info
                now5,                                            // timestamp
                app3PidUser2,                                    // pid
                app3UidUser2,                                    // uid
                app3UidUser2,                                    // packageUid
                null,                                            // definingUid
                app3ProcessName,                                 // processName
                app3ConnectiongGroup,                            // connectionGroup
                ApplicationExitInfo.REASON_CRASH_NATIVE,         // reason
                null,                                            // subReason
                sigNum,                                          // status
                app3Pss1,                                        // pss
                app3Rss1,                                        // rss
                IMPORTANCE_FOREGROUND,                           // importance
                app3Description);                                // description

        // Verify the most recent kills, sorted by timestamp
        int maxNum = 3;
        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app3UidUser2, 0, maxNum, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                            // info
                now5,                                            // timestamp
                app3PidUser2,                                    // pid
                app3UidUser2,                                    // uid
                app3UidUser2,                                    // packageUid
                null,                                            // definingUid
                app3ProcessName,                                 // processName
                app3ConnectiongGroup,                            // connectionGroup
                ApplicationExitInfo.REASON_CRASH_NATIVE,         // reason
                null,                                            // subReason
                sigNum,                                          // status
                app3Pss1,                                        // pss
                app3Rss1,                                        // rss
                IMPORTANCE_FOREGROUND,                           // importance
                app3Description);                                // description

        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app2UidUser2, 0, maxNum, list);
        assertEquals(1, list.size());
        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                     // info
                now4,                                     // timestamp
                app2PidUser2,                             // pid
                app2UidUser2,                             // uid
                app2UidUser2,                             // packageUid
                null,                                     // definingUid
                app2ProcessName,                          // processName
                0,                                        // connectionGroup
                ApplicationExitInfo.REASON_LOW_MEMORY,    // reason
                null,                                     // subReason
                0,                                        // status
                app2Pss1,                                 // pss
                lmkd_reported_rss,                        // rss
                IMPORTANCE_CACHED,                        // importance
                null);                                    // description

        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app1UidUser2, 0, maxNum, list);
        assertEquals(1, list.size());
        info = list.get(0);

        sigNum = OsConstants.SIGKILL;
        verifyApplicationExitInfo(
                info,                                // info
                now3,                                // timestamp
                app1PidUser2,                        // pid
                app1UidUser2,                        // uid
                app1UidUser2,                        // packageUid
                null,                                // definingUid
                app1ProcessName,                     // processName
                0,                                   // connectionGroup
                ApplicationExitInfo.REASON_SIGNALED, // reason
                null,                                // subReason
                sigNum,                              // status
                app1Pss3,                            // pss
                app1Rss3,                            // rss
                IMPORTANCE_FOREGROUND_SERVICE,       // importance
                null);                               // description

        // Case 6: App Java crash
        final int app3Uid = 10345;
        final int app3IsolatedUid = 99001; // it's an isolated process
        final int app3Pid = 12350;
        final long app3Pss2 = 23232;
        final long app3Rss2 = 32323;
        final String app3Description2 = "force close";

        sleep(1);
        final long now6 = System.currentTimeMillis();
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        app = makeProcessRecord(
                app3Pid,                     // pid
                app3IsolatedUid,             // uid
                app3Uid,                     // packageUid
                null,                        // definingUid
                0,                           // connectionGroup
                PROCESS_STATE_CACHED_EMPTY,  // procstate
                app3Pss2,                    // pss
                app3Rss2,                    // rss
                app3ProcessName,             // processName
                app3PackageName,             // packageName
                isNativeService);
        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(app3IsolatedUid, app3Uid);
        noteAppKill(app, ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.SUBREASON_UNKNOWN, app3Description2, now6);

        assertEquals(app3Uid, mAppExitInfoTracker.mIsolatedUidRecords
                .getUidByIsolatedUid(app3IsolatedUid).longValue());
        updateExitInfo(app, now6);
        assertNull(mAppExitInfoTracker.mIsolatedUidRecords.getUidByIsolatedUid(app3IsolatedUid));

        list.clear();
        mAppExitInfoTracker.getExitInfo(app3PackageName, app3Uid, 0, 1, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                     // info
                now6,                                     // timestamp
                app3Pid,                                  // pid
                app3IsolatedUid,                          // uid
                app3Uid,                                  // packageUid
                null,                                     // definingUid
                app3ProcessName,                          // processName
                0,                                        // connectionGroup
                ApplicationExitInfo.REASON_CRASH,         // reason
                null,                                     // subReason
                0,                                        // status
                app3Pss2,                                 // pss
                app3Rss2,                                 // rss
                IMPORTANCE_CACHED,                        // importance
                app3Description2);                        // description

        // Case 7: App1 is "uninstalled" from User2
        mAppExitInfoTracker.onPackageRemoved(app1PackageName, app1UidUser2, false);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1UidUser2, 0, 0, list);
        assertEquals(0, list.size());

        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1Uid, 0, 0, list);
        assertEquals(2, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                 // info
                now2,                                 // timestamp
                app1Pid2,                             // pid
                app1Uid,                              // uid
                app1Uid,                              // packageUid
                app1DefiningUid,                      // definingUid
                app1ProcessName,                      // processName
                app1ConnectiongGroup,                 // connectionGroup
                ApplicationExitInfo.REASON_EXIT_SELF, // reason
                null,                                 // subReason
                exitCode,                             // status
                app1Pss2,                             // pss
                app1Rss2,                             // rss
                IMPORTANCE_SERVICE,                   // importance
                null);                                // description

        // Case 8: App1 gets "remove task"
        sleep(1);
        final int app1IsolatedUidUser2 = 1099002; // isolated uid
        final long app1Pss4 = 34343;
        final long app1Rss4 = 43434;
        final long now8 = System.currentTimeMillis();
        sigNum = OsConstants.SIGKILL;
        doReturn(new Pair<Long, Object>(now8, makeSignalStatus(sigNum)))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        app = makeProcessRecord(
                app1PidUser2,                 // pid
                app1IsolatedUidUser2,         // uid
                app1UidUser2,                 // packageUid
                null,                         // definingUid
                0,                            // connectionGroup
                PROCESS_STATE_CACHED_EMPTY,   // procstate
                app1Pss4,                     // pss
                app1Rss4,                     // rss
                app1ProcessName,              // processName
                app1PackageName,              // packageName
                isNativeService);

        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(app1IsolatedUidUser2, app1UidUser2);
        noteAppKill(app, ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_REMOVE_TASK, null, now8);

        updateExitInfo(app, now8);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1UidUser2, app1PidUser2, 1, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                       // info
                now8,                                       // timestamp
                app1PidUser2,                               // pid
                app1IsolatedUidUser2,                       // uid
                app1UidUser2,                               // packageUid
                null,                                       // definingUid
                app1ProcessName,                            // processName
                0,                                          // connectionGroup
                ApplicationExitInfo.REASON_OTHER,           // reason
                ApplicationExitInfo.SUBREASON_REMOVE_TASK,  // subReason
                0,                                          // status
                app1Pss4,                                   // pss
                app1Rss4,                                   // rss
                IMPORTANCE_CACHED,                          // importance
                null);                                      // description

        // App1 gets "too many empty"
        final String app1Description2 = "too many empty";
        sleep(1);
        final int app1Pid2User2 = 56565;
        final int app1IsolatedUid2User2 = 1099003; // isolated uid
        final long app1Pss5 = 34344;
        final long app1Rss5 = 43435;
        final long now9 = System.currentTimeMillis();
        sigNum = OsConstants.SIGKILL;
        doReturn(new Pair<Long, Object>(now9, makeSignalStatus(sigNum)))
                .when(mAppExitInfoTracker.mAppExitInfoSourceZygote)
                .remove(anyInt(), anyInt());
        doReturn(null)
                .when(mAppExitInfoTracker.mAppExitInfoSourceLmkd)
                .remove(anyInt(), anyInt());
        app = makeProcessRecord(
                app1Pid2User2,                // pid
                app1IsolatedUid2User2,        // uid
                app1UidUser2,                 // packageUid
                null,                         // definingUid
                0,                            // connectionGroup
                PROCESS_STATE_CACHED_EMPTY,   // procstate
                app1Pss5,                     // pss
                app1Rss5,                     // rss
                app1ProcessName,              // processName
                app1PackageName,              // packageName
                isNativeService);

        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(app1IsolatedUid2User2, app1UidUser2);

        // Pretent it gets an ANR trace too (although the reason here should be REASON_ANR)
        final File traceFile = new File(mContext.getFilesDir(), "anr_original.txt");
        final int traceSize = 10240;
        final int traceStart = 1024;
        final int traceEnd = 8192;
        createRandomFile(traceFile, traceSize);
        assertEquals(traceSize, traceFile.length());
        mAppExitInfoTracker.handleLogAnrTrace(app.getPid(), app.uid,
                app.getProcessPackageNames(), traceFile, traceStart, traceEnd);

        noteAppKill(app, ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_TOO_MANY_EMPTY, app1Description2, now9);
        updateExitInfo(app, now9);
        list.clear();
        mAppExitInfoTracker.getExitInfo(app1PackageName, app1UidUser2, app1Pid2User2, 1, list);
        assertEquals(1, list.size());

        info = list.get(0);

        verifyApplicationExitInfo(
                info,                                         // info
                now9,                                         // timestamp
                app1Pid2User2,                                // pid
                app1IsolatedUid2User2,                        // uid
                app1UidUser2,                                 // packageUid
                null,                                         // definingUid
                app1ProcessName,                              // processName
                0,                                            // connectionGroup
                ApplicationExitInfo.REASON_OTHER,             // reason
                ApplicationExitInfo.SUBREASON_TOO_MANY_EMPTY, // subReason
                0,                                            // status
                app1Pss5,                                     // pss
                app1Rss5,                                     // rss
                IMPORTANCE_CACHED,                            // importance
                app1Description2);                            // description

        // Verify if the traceFile get copied into the records correctly.
        verifyTraceFile(traceFile, traceStart, info.getTraceFile(), 0, traceEnd - traceStart);
        traceFile.delete();
        info.getTraceFile().delete();

        // Case 9: User2 gets removed
        sleep(1);
        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(app1IsolatedUidUser2, app1UidUser2);
        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(app3IsolatedUid, app3Uid);

        mAppExitInfoTracker.onUserRemoved(UserHandle.getUserId(app1UidUser2));

        assertNull(mAppExitInfoTracker.mIsolatedUidRecords.getUidByIsolatedUid(
                app1IsolatedUidUser2));
        assertNotNull(mAppExitInfoTracker.mIsolatedUidRecords.getUidByIsolatedUid(
                app3IsolatedUid));
        mAppExitInfoTracker.mIsolatedUidRecords.addIsolatedUid(
                app1IsolatedUidUser2, app1UidUser2);
        mAppExitInfoTracker.mIsolatedUidRecords.removeAppUid(app1UidUser2, false);
        assertNull(mAppExitInfoTracker.mIsolatedUidRecords.getUidByIsolatedUid(
                app1IsolatedUidUser2));
        mAppExitInfoTracker.mIsolatedUidRecords.removeAppUid(app3Uid, true);
        assertNull(mAppExitInfoTracker.mIsolatedUidRecords.getUidByIsolatedUid(app3IsolatedUid));

        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app1UidUser2, 0, 0, list);
        assertEquals(0, list.size());

        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app1Uid, 0, 0, list);
        assertEquals(3, list.size());

        info = list.get(1);

        exitCode = 6;
        verifyApplicationExitInfo(
                info,                                 // info
                now2,                                 // timestamp
                app1Pid2,                             // pid
                app1Uid,                              // uid
                app1Uid,                              // packageUid
                app1DefiningUid,                      // definingUid
                app1ProcessName,                      // processName
                app1ConnectiongGroup,                 // connectionGroup
                ApplicationExitInfo.REASON_EXIT_SELF, // reason
                null,                                 // subReason
                exitCode,                             // status
                app1Pss2,                             // pss
                app1Rss2,                             // rss
                IMPORTANCE_SERVICE,                   // importance
                null);                                // description

        info = list.get(0);
        verifyApplicationExitInfo(
                info,                                      // info
                now1s,                                     // timestamp
                app1sPid1,                                 // pid
                app1Uid,                                   // uid
                app1Uid,                                   // packageUid
                null,                                      // definingUid
                app1sProcessName,                          // processName
                0,                                         // connectionGroup
                ApplicationExitInfo.REASON_USER_REQUESTED, // reason
                null,                                      // subReason
                null,                                      // status
                app1sPss1,                                 // pss
                app1sRss1,                                 // rss
                IMPORTANCE_FOREGROUND,                     // importance
                null);                                     // description

        info = list.get(2);
        exitCode = 5;
        verifyApplicationExitInfo(
                info,                                 // info
                now1,                                 // timestamp
                app1Pid1,                             // pid
                app1Uid,                              // uid
                app1Uid,                              // packageUid
                null,                                 // definingUid
                app1ProcessName,                      // processName
                0,                                    // connectionGroup
                ApplicationExitInfo.REASON_EXIT_SELF, // reason
                null,                                 // subReason
                exitCode,                             // status
                app1Pss1,                             // pss
                app1Rss1,                             // rss
                IMPORTANCE_CACHED,                    // importance
                null);                                // description

        // Case 10: Save the info and load them again
        ArrayList<ApplicationExitInfo> original = new ArrayList<ApplicationExitInfo>();
        mAppExitInfoTracker.getExitInfo(null, app1Uid, 0, 0, original);
        assertTrue(original.size() > 0);

        mAppExitInfoTracker.persistProcessExitInfo();
        assertTrue(mAppExitInfoTracker.mProcExitInfoFile.exists());

        mAppExitInfoTracker.clearProcessExitInfo(false);
        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app1Uid, 0, 0, list);
        assertEquals(0, list.size());

        mAppExitInfoTracker.loadExistingProcessExitInfo();
        list.clear();
        mAppExitInfoTracker.getExitInfo(null, app1Uid, 0, 0, list);
        assertEquals(original.size(), list.size());

        for (int i = list.size() - 1; i >= 0; i--) {
            assertTrue(list.get(i).equals(original.get(i)));
        }
    }

    private ApplicationExitInfo createExitInfo(int i) {
        ApplicationExitInfo info = new ApplicationExitInfo();
        info.setPid(i);
        info.setTimestamp(1000 + i);
        info.setPackageUid(2000);
        return info;
    }

    @SuppressWarnings("GuardedBy")
    private ArrayList<ApplicationExitInfo> getExitInfosHelper(
            AppExitInfoTracker.AppExitInfoContainer container, int filterPid, int maxNum) {
        ArrayList<ApplicationExitInfo> infos = new ArrayList<ApplicationExitInfo>();
        container.getExitInfosLocked(filterPid, maxNum, infos);
        return infos;
    }

    @SuppressWarnings("GuardedBy")
    private void checkAreHelper(AppExitInfoTracker.AppExitInfoContainer container, int filterPid,
            int maxNum, List<Integer> expected, Function<ApplicationExitInfo, Integer> func) {
        ArrayList<Integer> values = new ArrayList<Integer>();
        getExitInfosHelper(container, filterPid, maxNum)
                .forEach((exitInfo) -> values.add(func.apply(exitInfo)));
        assertEquals(values, expected);

        HashMap<Integer, Integer> expectedMultiset = new HashMap<Integer, Integer>();
        expected.forEach(
                (elem) -> expectedMultiset.put(elem, expectedMultiset.getOrDefault(elem, 0) + 1));
        // `maxNum` isn't a parameter supported by `forEachRecordLocked()s`, but we can emulate it
        // by stopping iteration when we've seen enough elements.
        int[] numElementsToObserveWrapped = {maxNum};
        container.forEachRecordLocked((exitInfo) -> {
            // Same thing as above, `filterPid` isn't a parameter supported out of the box for
            // `forEachRecordLocked()`, but we emulate it here.
            if (filterPid > 0 && filterPid != exitInfo.getPid()) {
                return AppExitInfoTracker.FOREACH_ACTION_NONE;
            }

            Integer key = func.apply(exitInfo);
            assertTrue(expectedMultiset.toString(), expectedMultiset.containsKey(key));
            Integer references = expectedMultiset.get(key);
            if (references == 1) {
                expectedMultiset.remove(key);
            } else {
                expectedMultiset.put(key, references - 1);
            }
            if (--numElementsToObserveWrapped[0] == 0) {
                return AppExitInfoTracker.FOREACH_ACTION_STOP_ITERATION;
            }
            return AppExitInfoTracker.FOREACH_ACTION_NONE;
        });
        assertEquals(expectedMultiset.size(), 0);
    }

    private void checkPidsAre(AppExitInfoTracker.AppExitInfoContainer container, int filterPid,
            int maxNum, List<Integer> expectedPids) {
        checkAreHelper(container, filterPid, maxNum, expectedPids, (exitInfo) -> exitInfo.getPid());
    }

    private void checkPidsAre(
            AppExitInfoTracker.AppExitInfoContainer container, List<Integer> expectedPids) {
        checkPidsAre(container, 0, 0, expectedPids);
    }

    private void checkTimestampsAre(AppExitInfoTracker.AppExitInfoContainer container,
            int filterPid, int maxNum, List<Integer> expectedTimestamps) {
        checkAreHelper(container, filterPid, maxNum, expectedTimestamps,
                (exitInfo) -> (int) exitInfo.getTimestamp());
    }

    private void checkTimestampsAre(
            AppExitInfoTracker.AppExitInfoContainer container, List<Integer> expectedTimestamps) {
        checkTimestampsAre(container, 0, 0, expectedTimestamps);
    }

    @SuppressWarnings("GuardedBy")
    private AppExitInfoTracker.AppExitInfoContainer createBasicContainer() {
        AppExitInfoTracker.AppExitInfoContainer container =
                mAppExitInfoTracker.new AppExitInfoContainer(3);
        container.addExitInfoLocked(createExitInfo(10), /* fillAppStateAndTraceFile */ true);
        container.addExitInfoLocked(createExitInfo(30), /* fillAppStateAndTraceFile */ true);
        container.addExitInfoLocked(createExitInfo(20), /* fillAppStateAndTraceFile */ true);
        return container;
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerGetExitInfosIsSortedNewestFirst() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        checkPidsAre(container, Arrays.asList(30, 20, 10));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerRemovesOldestReports() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        container.addExitInfoLocked(createExitInfo(40), /* fillAppStateAndTraceFile */ true);
        checkPidsAre(container, Arrays.asList(40, 30, 20));

        container.addExitInfoLocked(createExitInfo(50), /* fillAppStateAndTraceFile */ true);
        checkPidsAre(container, Arrays.asList(50, 40, 30));

        container.addExitInfoLocked(createExitInfo(45), /* fillAppStateAndTraceFile */ true);
        checkPidsAre(container, Arrays.asList(50, 45, 40));

        // Adding an older report shouldn't remove the newer ones.
        container.addExitInfoLocked(createExitInfo(15), /* fillAppStateAndTraceFile */ true);
        checkPidsAre(container, Arrays.asList(50, 45, 40));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerFilterByPid() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        assertEquals(1, getExitInfosHelper(container, 30, 0).size());
        assertEquals(30, getExitInfosHelper(container, 0, 0).get(0).getPid());

        assertEquals(1, getExitInfosHelper(container, 30, 0).size());
        assertEquals(20, getExitInfosHelper(container, 20, 0).get(0).getPid());

        assertEquals(1, getExitInfosHelper(container, 10, 0).size());
        assertEquals(10, getExitInfosHelper(container, 10, 0).get(0).getPid());

        assertEquals(0, getExitInfosHelper(container, 1337, 0).size());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerGetMostRecentExitInfo() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container =
                mAppExitInfoTracker.new AppExitInfoContainer(3);

        ApplicationExitInfo exitInfo = createExitInfo(/* pid */ 10);
        exitInfo.setProcessName("process1");
        exitInfo.setHasShownUi(true);
        container.addExitInfoLocked(exitInfo, /* fillAppStateAndTraceFile */ true);

        exitInfo = createExitInfo(/* pid */ 30);
        exitInfo.setProcessName("process1");
        container.addExitInfoLocked(exitInfo, /* fillAppStateAndTraceFile */ true);

        exitInfo = createExitInfo(/* pid */ 20);
        exitInfo.setProcessName("process2");
        container.addExitInfoLocked(exitInfo, /* fillAppStateAndTraceFile */ true);

        exitInfo = container.getMostRecentExitInfoLocked(
                /* processNameFilter */ "process1", /* hasShownUiFilter */ null);
        assertNotNull(exitInfo);
        assertEquals(30, exitInfo.getPid());

        exitInfo = container.getMostRecentExitInfoLocked(
                /* processNameFilter */ "process1", /* hasShownUiFilter */ true);
        assertNotNull(exitInfo);
        assertEquals(10, exitInfo.getPid());

        exitInfo = container.getMostRecentExitInfoLocked(
                /* processNameFilter */ "process2", /* hasShownUiFilter */ true);
        assertNull(exitInfo);

        exitInfo = container.getMostRecentExitInfoLocked(
                /* processNameFilter */ "non existent", /* hasShownUiFilter */ null);
        assertNull(exitInfo);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerLimitQuantityOfResults() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        checkPidsAre(container, /* filterPid */ 30, /* maxNum */ 1, Arrays.asList(30));
        checkPidsAre(container, /* filterPid */ 30, /* maxNum */ 1000, Arrays.asList(30));

        checkPidsAre(container, /* filterPid */ 20, /* maxNum */ 1, Arrays.asList(20));
        checkPidsAre(container, /* filterPid */ 20, /* maxNum */ 1000, Arrays.asList(20));

        checkPidsAre(container, /* filterPid */ 10, /* maxNum */ 1, Arrays.asList(10));
        checkPidsAre(container, /* filterPid */ 10, /* maxNum */ 1000, Arrays.asList(10));

        checkPidsAre(container, /* filterPid */ 1337, /* maxNum */ 1, Arrays.asList());
        checkPidsAre(container, /* filterPid */ 1337, /* maxNum */ 1000, Arrays.asList());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerLastExitInfoForPid() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        assertEquals(30, container.getLastExitInfoForPid(30).getPid());
        assertEquals(20, container.getLastExitInfoForPid(20).getPid());
        assertEquals(10, container.getLastExitInfoForPid(10).getPid());
        assertEquals(null, container.getLastExitInfoForPid(1337));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerCanHoldMultipleFromSamePid() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        ApplicationExitInfo info = createExitInfo(100);
        ApplicationExitInfo info2 = createExitInfo(100);
        ApplicationExitInfo info3 = createExitInfo(100);
        info2.setTimestamp(1337);
        info3.setTimestamp(31337);

        container.addExitInfoLocked(info, /* fillAppStateAndTraceFile */ true);
        assertEquals(1100, container.getLastExitInfoForPid(100).getTimestamp());
        container.addExitInfoLocked(info2, /* fillAppStateAndTraceFile */ true);
        assertEquals(1337, container.getLastExitInfoForPid(100).getTimestamp());
        container.addExitInfoLocked(info3, /* fillAppStateAndTraceFile */ true);
        assertEquals(31337, container.getLastExitInfoForPid(100).getTimestamp());

        checkPidsAre(container, Arrays.asList(100, 100, 100));
        checkTimestampsAre(container, Arrays.asList(31337, 1337, 1100));

        checkPidsAre(container, /* filterPid */ 100, /* maxNum */ 0, Arrays.asList(100, 100, 100));
        checkTimestampsAre(
                container, /* filterPid */ 100, /* maxNum */ 0, Arrays.asList(31337, 1337, 1100));

        checkPidsAre(container, /* filterPid */ 100, /* maxNum */ 2, Arrays.asList(100, 100));
        checkTimestampsAre(
                container, /* filterPid */ 100, /* maxNum */ 2, Arrays.asList(31337, 1337));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerIteration() throws Exception {
        AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
        checkPidsAre(container, Arrays.asList(30, 20, 10));

        // Unfortunately relying on order for this test, which is implemented as "last inserted" ->
        // "first inserted". Note that this is insertion order, not timestamp. Thus, it's 20 -> 30
        // -> 10, as defined by `createBasicContainer()`.
        List<Integer> elements = Arrays.asList(20, 30, 10);
        for (int i = 0, size = elements.size(); i < size; i++) {
            ArrayList<Integer> processedEntries = new ArrayList<Integer>();
            final int finalIndex = i;
            container.forEachRecordLocked((exitInfo) -> {
                processedEntries.add(new Integer(exitInfo.getPid()));
                if (exitInfo.getPid() == elements.get(finalIndex)) {
                    return AppExitInfoTracker.FOREACH_ACTION_STOP_ITERATION;
                }
                return AppExitInfoTracker.FOREACH_ACTION_NONE;
            });
            assertEquals(processedEntries, elements.subList(0, i + 1));
        }
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testContainerIterationRemove() throws Exception {
        for (int pidToRemove : Arrays.asList(30, 20, 10)) {
            AppExitInfoTracker.AppExitInfoContainer container = createBasicContainer();
            container.forEachRecordLocked((exitInfo) -> {
                if (exitInfo.getPid() == pidToRemove) {
                    return AppExitInfoTracker.FOREACH_ACTION_REMOVE_ITEM;
                }
                return AppExitInfoTracker.FOREACH_ACTION_NONE;
            });
            ArrayList<Integer> pidsRemaining = new ArrayList<Integer>(Arrays.asList(30, 20, 10));
            pidsRemaining.remove(new Integer(pidToRemove));
            checkPidsAre(container, pidsRemaining);
        }
    }

    @Test
    public void testStartSeqParcelingAndCopying() throws Exception {
        ApplicationExitInfo info = new ApplicationExitInfo();
        info.setPid(1234);
        info.setStartSeq(987654321L);
        assertEquals(987654321L, info.getStartSeq());

        // Verify copy constructor preserves startSeq
        ApplicationExitInfo copy = new ApplicationExitInfo(info);
        assertEquals(987654321L, copy.getStartSeq());
        assertEquals(info, copy);
        assertEquals(info.hashCode(), copy.hashCode());

        // Verify equals and hashCode differentiate by startSeq
        ApplicationExitInfo diffSeq = new ApplicationExitInfo(info);
        diffSeq.setStartSeq(111111L);
        assertNotEquals(info, diffSeq);
        assertNotEquals(info.hashCode(), diffSeq.hashCode());

        // Verify toString includes startSeq
        assertTrue(info.toString().contains("startSeq=987654321"));

        // Verify Binder IPC Parceling preserves startSeq
        Parcel parcel = Parcel.obtain();
        try {
            info.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            ApplicationExitInfo unparceled = ApplicationExitInfo.CREATOR.createFromParcel(parcel);
            assertEquals(1234, unparceled.getPid());
            assertEquals(987654321L, unparceled.getStartSeq());
            assertEquals(info, unparceled);
        } finally {
            parcel.recycle();
        }

        // Verify Proto serialization and deserialization preserves startSeq
        long fieldId = ProtoOutputStream.makeFieldId(1,
                ProtoOutputStream.FIELD_TYPE_MESSAGE | ProtoOutputStream.FIELD_COUNT_SINGLE);
        ProtoOutputStream protoOut = new ProtoOutputStream();
        info.writeToProto(protoOut, fieldId);
        ProtoInputStream protoIn = new ProtoInputStream(protoOut.getBytes());
        protoIn.nextField();
        ApplicationExitInfo fromProto = new ApplicationExitInfo();
        fromProto.readFromProto(protoIn, fieldId);
        assertEquals(1234, fromProto.getPid());
        assertEquals(987654321L, fromProto.getStartSeq());
    }

    private static int makeExitStatus(int exitCode) {
        return (exitCode << 8) & 0xff00;
    }

    private static int makeSignalStatus(int sigNum) {
        return sigNum & 0x7f;
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
        }
    }

    private static void createRandomFile(File file, int size) throws IOException {
        try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
            Random random = new Random();
            byte[] buf = random.ints('a', 'z').limit(size).collect(
                    StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                    .toString().getBytes();
            out.write(buf);
        }
    }

    private static void verifyTraceFile(File originFile, int originStart, File traceFile,
            int traceStart, int length) throws IOException {
        assertTrue(originFile.exists());
        assertTrue(traceFile.exists());
        assertTrue(originStart < originFile.length());
        try (GZIPInputStream traceIn = new GZIPInputStream(new FileInputStream(traceFile));
                BufferedInputStream originIn = new BufferedInputStream(
                        new FileInputStream(originFile))) {
            assertEquals(traceStart, traceIn.skip(traceStart));
            assertEquals(originStart, originIn.skip(originStart));
            byte[] buf1 = new byte[8192];
            byte[] buf2 = new byte[8192];
            while (length > 0) {
                int len = traceIn.read(buf1, 0, Math.min(buf1.length, length));
                assertEquals(len, originIn.read(buf2, 0, len));
                assertTrue(ArrayUtils.equals(buf1, buf2, len));
                length -= len;
            }
        }
    }

    private ProcessRecord makeProcessRecord(int pid, int uid, int packageUid, Integer definingUid,
            int connectionGroup, int procState, long pss, long rss,
            String processName, String packageName, boolean isNativeService) {
        return makeProcessRecord(pid, uid, packageUid, definingUid, connectionGroup,
                procState, pss, rss, processName, packageName, mAms, isNativeService);
    }

    static ProcessRecord makeProcessRecord(int pid, int uid, int packageUid, Integer definingUid,
            int connectionGroup, int procState, long pss, long rss,
            String processName, String packageName, ActivityManagerService ams,
            boolean isNativeService) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = packageName;
        ProcessRecord app = new ProcessRecord(ams, ai, processName, uid);
        app.setPid(pid);
        app.info.uid = packageUid;
        if (definingUid != null) {
            final String dummyPackageName = "com.android.test";
            final String dummyClassName = ".Foo";
            app.setHostingRecord(HostingRecord.byAppZygote(
                    HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                    new ComponentName(
                            dummyPackageName, dummyClassName), "", definingUid, "",
                    isNativeService,
                    INVALID_UID /* callerUid */, null /* callerProcessName */));
        }
        ams.mProcessStateController.setConnectionGroup(app.mServices, connectionGroup);
        MockUtils.setReportedProcState(app, procState);
        app.mProfile.setLastMemInfo(spy(new Debug.MemoryInfo()));
        app.mProfile.setLastPss(pss);
        app.mProfile.setLastRss(rss);
        return app;
    }

    private void verifyApplicationExitInfo(ApplicationExitInfo info,
            Long timestamp, Integer pid, Integer uid, Integer packageUid,
            Integer definingUid, String processName, Integer connectionGroup,
            Integer reason, Integer subReason, Integer status,
            Long pss, Long rss, Integer importance, String description) {
        assertNotNull(info);

        if (timestamp != null) {
            final long tolerance = 10000; // ms
            assertTrue(timestamp - tolerance <= info.getTimestamp());
            assertTrue(timestamp + tolerance >= info.getTimestamp());
        }
        if (pid != null) {
            assertEquals(pid.intValue(), info.getPid());
        }
        if (uid != null) {
            assertEquals(uid.intValue(), info.getRealUid());
        }
        if (packageUid != null) {
            assertEquals(packageUid.intValue(), info.getPackageUid());
        }
        if (definingUid != null) {
            assertEquals(definingUid.intValue(), info.getDefiningUid());
        }
        if (processName != null) {
            assertTrue(TextUtils.equals(processName, info.getProcessName()));
        }
        if (connectionGroup != null) {
            assertEquals(connectionGroup.intValue(), info.getConnectionGroup());
        }
        if (reason != null) {
            assertEquals(reason.intValue(), info.getReason());
        }
        if (subReason != null) {
            assertEquals(subReason.intValue(), info.getSubReason());
        }
        if (status != null) {
            assertEquals(status.intValue(), info.getStatus());
        }
        if (pss != null) {
            assertEquals(pss.longValue(), info.getPss());
        }
        if (rss != null) {
            assertEquals(rss.longValue(), info.getRss());
        }
        if (importance != null) {
            assertEquals(importance.intValue(), info.getImportance());
        }

        // info.getDescription returns a combination of subReason & description
        if ((subReason != null) && (subReason != ApplicationExitInfo.SUBREASON_UNKNOWN)
                && (description != null)) {
            assertTrue(TextUtils.equals(
                    "[" + info.subreasonToString(subReason) + "] " + description,
                    info.getDescription()));
        } else if ((subReason != null) && (subReason != ApplicationExitInfo.SUBREASON_UNKNOWN)) {
            assertTrue(TextUtils.equals(
                    "[" + info.subreasonToString(subReason) + "]",
                    info.getDescription()));
        } else if (description != null) {
            assertTrue(TextUtils.equals(description, info.getDescription()));
        }
    }

    private class TestInjector extends Injector {
        TestInjector(Context context) {
            super(context);
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mock(PlatformCompat.class);
        }

        @Override
        public AppOpsService getAppOpsService(Handler handler) {
            return mAppOpsService;
        }

        @Override
        public Handler getUiHandler(ActivityManagerService service) {
            return mHandler;
        }

        @Override
        public ProcessList getProcessList(ActivityManagerService service) {
            return mProcessList;
        }
    }

    static class ServiceThreadRule implements TestRule {

        private ServiceThread mThread;

        ServiceThread getThread() {
            return mThread;
        }

        @Override
        public Statement apply(Statement base, Description description) {
            return new Statement() {
                @Override
                public void evaluate() throws Throwable {
                    mThread = new ServiceThread("TestServiceThread",
                            Process.THREAD_PRIORITY_DEFAULT, true /* allowIo */);
                    mThread.start();
                    try {
                        base.evaluate();
                    } finally {
                        mThread.getThreadHandler().runWithScissors(mThread::quit, 0 /* timeout */);
                    }
                }
            };
        }
    }

    // TODO: [b/302724778] Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
