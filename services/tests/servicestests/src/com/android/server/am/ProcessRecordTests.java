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

import static android.testing.DexmakerShareClassLoaderRule.runWithDexmakerShareClassLoader;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.server.am.psc.Constants.SCHED_GROUP_TOP_APP;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.app.AnrTypes;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.os.Process;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.FlakyTest;

import com.android.internal.os.TimeoutRecord;
import com.android.server.LocalServices;
import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.wm.ActivityTaskManagerService;
import com.android.server.wm.WindowProcessController;

import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.ExecutorService;

/**
 * Build/Install/Run:
 *  atest FrameworksServicesTests:ProcessRecordTests
 */
@Presubmit
@FlakyTest(detail = "Promote to presubmit when shown to be stable.")
public class ProcessRecordTests {
    private static Context sContext;
    private static ActivityManagerService sService;

    private ProcessRecord mProcessRecord;
    private ProcessErrorStateRecord mProcessErrorState;
    private ExecutorService mExecutorService;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @BeforeClass
    public static void setUpOnce() throws Exception {
        sContext = getInstrumentation().getTargetContext();

        // We need to run with dexmaker share class loader to make use of ActivityTaskManagerService
        // from wm package.
        runWithDexmakerShareClassLoader(() -> {
            final ProcessStateController psc = mock(ProcessStateController.class);
            doReturn(mock(ProcessStateController.ActivityStateAsyncUpdater.class)).when(
                    psc).createActivityStateAsyncUpdater(any());
            doCallRealMethod().when(psc).setKilled(any(ProcessRecordInternal.class), anyBoolean());
            doCallRealMethod().when(psc).setKilledByAm(any(ProcessRecordInternal.class),
                    anyBoolean());

            sService = mock(ActivityManagerService.class);
            final MemoryLimiter.Limiter limiter = mock(MemoryLimiter.Limiter.class);
            doReturn(limiter).when(sService).newMemoryLimiter(any());
            sService.mOomAdjuster = mock(OomAdjuster.class);
            sService.mConstants = new ActivityManagerConstants(sContext, sService,
                    new android.os.Handler(sContext.getMainLooper()));
            sService.mProcessStateController = psc;
            sService.mActivityTaskManager = new ActivityTaskManagerService(sContext);
            sService.mActivityTaskManager.initialize(null, null, psc, sContext.getMainLooper());
            sService.mAtmInternal = sService.mActivityTaskManager.getAtmInternal();
            final AppProfiler profiler = mock(AppProfiler.class);
            setFieldValue(AppProfiler.class, profiler, "mProfilerLock", new Object());
            setFieldValue(ActivityManagerService.class, sService, "mAppProfiler", profiler);
            setFieldValue(ActivityManagerService.class, sService, "mProcLock",
                    new ActivityManagerProcLock());
            final ProcessList processList = new ProcessList();
            setFieldValue(ActivityManagerService.class, sService, "mProcessList", processList);
        });

        // Avoid NPE when initializing {@link ProcessRecord#mWindowProcessController}.
        final PackageManagerInternal packageManagerInternal = mock(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, packageManagerInternal);
        final ComponentName sysUiName = new ComponentName(sContext.getPackageName(), "test");
        doReturn(sysUiName).when(packageManagerInternal).getSystemUiServiceComponent();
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

    @AfterClass
    public static void tearDownOnce() {
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
    }

    @Before
    public void setUpProcess() throws Exception {
        // Need to run with dexmaker share class loader to mock package private class.
        runWithDexmakerShareClassLoader(() -> {
            mProcessRecord = new ProcessRecord(sService, sContext.getApplicationInfo(),
                    "name", 12345);
            mExecutorService = mock(ExecutorService.class);
            mProcessErrorState = spy(mProcessRecord.mErrorState);
            doNothing().when(mProcessErrorState).startAppProblemLSP();
            doReturn(false).when(mProcessErrorState).isSilentAnr();
            doReturn(false).when(mProcessErrorState).isMonitorCpuUsage();
        });
    }


    /**
     * This test verifies the process default status. If this doesn't pass, none of the other tests
     * should be able to pass.
     */
    @Test
    public void testProcessDefaultAnrRelatedStatus() {
        assertFalse(mProcessErrorState.isNotResponding());
        assertFalse(mProcessErrorState.isCrashing());
        assertFalse(mProcessRecord.isKilledByAm());
        assertFalse(mProcessRecord.isKilled());
    }

    /**
     * This test verifies that if the process is crashing, Anr will do nothing.
     */
    @Test
    public void testAnrWhenCrash() {
        mProcessErrorState.setCrashing(true);
        assertTrue(mProcessErrorState.isCrashing());
        appNotResponding(mProcessErrorState, "Test ANR when crash");
        assertFalse(mProcessErrorState.isNotResponding());
        assertFalse(mProcessRecord.isKilledByAm());
        assertFalse(mProcessRecord.isKilled());
    }

    /**
     * This test verifies that if the process is killed by AM, Anr will do nothing.
     */
    @Test
    public void testAnrWhenKilledByAm() {
        sService.mProcessStateController.setKilledByAm(mProcessRecord, true);
        appNotResponding(mProcessErrorState, "Test ANR when killed by AM");
        assertFalse(mProcessErrorState.isNotResponding());
        assertFalse(mProcessErrorState.isCrashing());
        assertFalse(mProcessRecord.isKilled());
    }

    /**
     * This test verifies that if the process is killed, Anr will do nothing.
     */
    @Test
    public void testAnrWhenKilled() {
        sService.mProcessStateController.setKilled(mProcessRecord, true);
        appNotResponding(mProcessErrorState, "Test ANR when killed");
        assertFalse(mProcessErrorState.isNotResponding());
        assertFalse(mProcessErrorState.isCrashing());
        assertFalse(mProcessRecord.isKilledByAm());
    }

    /**
     * This test verifies that non-silent ANR can run through successfully and the corresponding
     * flags can be set correctly.
     */
    @Test
    public void testNonSilentAnr() {
        appNotResponding(mProcessErrorState, "Test non-silent ANR");
        assertTrue(mProcessErrorState.isNotResponding());
        assertFalse(mProcessErrorState.isCrashing());
        assertFalse(mProcessRecord.isKilledByAm());
        assertFalse(mProcessRecord.isKilled());
    }

    /**
     * This test verifies that silent ANR can run through successfully and the corresponding flags
     * can be set correctly.
     */
    @Test
    public void testSilentAnr() {
        // Silent Anr will run through even without a parent process, and directly killed by AM.
        doReturn(true).when(mProcessErrorState).isSilentAnr();
        appNotResponding(mProcessErrorState, "Test silent ANR");
        assertTrue(mProcessErrorState.isNotResponding());
        assertFalse(mProcessErrorState.isCrashing());
        assertTrue(mProcessRecord.isKilledByAm());
        assertTrue(mProcessRecord.isKilled());
    }

    @Test
    public void testAppNotResponding_checksRegisteredAppStoreInstaller() {
        final PackageManagerInternal pmInternal =
                LocalServices.getService(PackageManagerInternal.class);
        doReturn(pmInternal).when(sService).getPackageManagerInternal();

        final int installerUid = 10050;
        doReturn(installerUid).when(pmInternal).getPackageInstallerUid(
                eq(mProcessRecord.info.packageName), eq(mProcessRecord.userId));
        doReturn(true).when(pmInternal).isUidRegisteredAppStore(eq(installerUid));

        try {
            appNotResponding(mProcessErrorState, "Test ANR for registered app store");

            verify(pmInternal).getPackageInstallerUid(
                    eq(mProcessRecord.info.packageName), eq(mProcessRecord.userId));
            verify(pmInternal).isUidRegisteredAppStore(eq(installerUid));
        } finally {
            doReturn(null).when(sService).getPackageManagerInternal();
        }
    }

    @Test
    public void testHostingRecordCallerInfo() {
        final int callerUid = 54321;
        final String callerProcessName = "com.caller";
        final HostingRecord hostingRecord = new HostingRecord(HostingRecord.HOSTING_TYPE_BROADCAST,
                new ComponentName(sContext.getPackageName(), "Receiver"), "action",
                HostingRecord.TRIGGER_TYPE_PUSH_MESSAGE, false, callerUid, callerProcessName);
        mProcessRecord.setHostingRecord(hostingRecord);

        assertEquals(hostingRecord, mProcessRecord.getHostingRecord());
        assertEquals(callerUid, mProcessRecord.getHostingRecord().getCallerUid());
        assertEquals(callerProcessName, mProcessRecord.getHostingRecord().getCallerProcessName());
    }

    @Test
    public void testLastProcStateChangeTimeUpdated() {
        ActivityManagerService.OomAdjusterCallback callback = sService.new OomAdjusterCallback();

        long nowUptime = SystemClock.uptimeMillis() + 1000;

        callback.onProcStateUpdated(mProcessRecord,
                ActivityManager.PROCESS_STATE_NONEXISTENT,
                ActivityManager.PROCESS_STATE_TOP,
                0, 0, nowUptime, SystemClock.elapsedRealtime(),
                true /* doingAll */, false /* reportDebugMsgs */);

        assertEquals(nowUptime, mProcessRecord.getLastProcStateChangeTime());
    }

    @Test
    public void testLastProcStateChangeTimeNotUpdatedWhenStateUnchanged() {
        ActivityManagerService.OomAdjusterCallback callback = sService.new OomAdjusterCallback();

        long initialTime = mProcessRecord.getLastProcStateChangeTime();
        long nowUptime = SystemClock.uptimeMillis() + 1000;

        callback.onProcStateUpdated(mProcessRecord,
                ActivityManager.PROCESS_STATE_TOP,
                ActivityManager.PROCESS_STATE_TOP,
                0, 0, nowUptime, SystemClock.elapsedRealtime(),
                true /* doingAll */, false /* reportDebugMsgs */);

        assertEquals(initialTime, mProcessRecord.getLastProcStateChangeTime());
    }

    private void appNotResponding(ProcessErrorStateRecord processErrorState,
            String annotation) {
        TimeoutRecord timeoutRecord = TimeoutRecord.forAnrType(annotation,
                AnrTypes.ANR_TYPE_INPUT_DISPATCH_NO_FOCUSED_WINDOW, 0);
        processErrorState.appNotResponding(null /* activityShortComponentName */, null /* aInfo */,
                null /* parentShortComponentName */, null /* parentProcess */,
                false /* aboveSystem */, timeoutRecord, mExecutorService, false /* onlyDumpSelf */,
                false /*isContinuousAnr*/, null);
    }

    /**
     * Verify that when isolated_process_accounting flag is DISABLED, getCgroupUid()
     * returns the isolated process's own isolated UID.
     */
    @Test
    @DisableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    public void testGetCgroupUid_isolatedProcessAccounting_disabled() {
        // Isolated process record
        final int isolatedUid = Process.FIRST_ISOLATED_UID + 12;
        final ProcessRecord pr = new ProcessRecord(sService, sContext.getApplicationInfo(),
                "isolated", isolatedUid);

        // Under disabled flag, should return isolatedUid
        assertEquals(isolatedUid, pr.getCgroupUid());
    }

    /**
     * Verify that when isolated_process_accounting flag is ENABLED:
     * 1. For normal processes, getCgroupUid() returns the process's own UID.
     * 2. For isolated processes, getCgroupUid() returns the parent package's UID,
     *    ensuring they share the parent's cgroup memory limit.
     */
    @Test
    @EnableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    public void testGetCgroupUid_isolatedProcessAccounting_enabled() {
        final ApplicationInfo info = sContext.getApplicationInfo();

        // Normal process record
        final ProcessRecord prNormal = new ProcessRecord(sService, info,
                "normal", 12345);
        assertEquals(12345, prNormal.getCgroupUid());

        // Isolated process record
        final int isolatedUid = Process.FIRST_ISOLATED_UID + 12;
        final int parentUid = info.uid;
        final ProcessRecord prIsolated = new ProcessRecord(sService, info,
                "isolated", isolatedUid);

        // Under enabled flag, should return parentUid (info.uid)
        assertEquals(parentUid, prIsolated.getCgroupUid());
    }

    /**
     * Verify that when isolated_process_accounting flag is ENABLED but the
     * process record info (ApplicationInfo) is null, getCgroupUid() safely
     * falls back to the isolated process's own UID rather than throwing an NPE.
     */
    @Test
    @EnableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    public void testGetCgroupUid_isolatedProcessAccounting_enabled_nullInfo() {
        // Isolated process record with null ApplicationInfo
        final int isolatedUid = Process.FIRST_ISOLATED_UID + 12;
        final ProcessRecord prIsolatedNullInfo = new ProcessRecord(sService,
                sContext.getApplicationInfo(), "isolated_null_info", isolatedUid);
        prIsolatedNullInfo.info = null;

        // Under enabled flag but null info, should return isolatedUid (defensive NPE check)
        assertEquals(isolatedUid, prIsolatedNullInfo.getCgroupUid());
    }

    /**
     * Verify that when isolated_process_accounting flag is ENABLED but the parent UID
     * is a system UID (e.g. SYSTEM_UID), getCgroupUid() falls back to the isolated
     * process's own UID to avoid rooting them under system cgroup.
     */
    @Test
    @EnableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    public void testGetCgroupUid_isolatedProcessAccounting_enabled_systemParent() {
        final ApplicationInfo info = new ApplicationInfo();
        info.packageName = "android";
        info.uid = Process.SYSTEM_UID; // System parent UID

        // Isolated process record
        final int isolatedUid = Process.FIRST_ISOLATED_UID + 12;
        final ProcessRecord prIsolatedSystemParent = new ProcessRecord(sService, info,
                "isolated_system", isolatedUid);

        // Under enabled flag but system parent, should return isolatedUid (fallback)
        assertEquals(isolatedUid, prIsolatedSystemParent.getCgroupUid());
    }

    @Test
    @EnableFlags(com.android.server.am.Flags.FLAG_ENCAPSULATE_CUR_SCHED_GROUP)
    public void onSchedGroupUpdated_flagEnabled_updatesWindowProcessController() {
        final WindowProcessController wpc = spy(mProcessRecord.getWindowProcessController());
        setFieldValue(ProcessRecord.class, mProcessRecord, "mWindowProcessController", wpc);

        mProcessRecord.onSchedGroupUpdated(SCHED_GROUP_TOP_APP);
        verify(wpc).setCurrentSchedulingGroup(SCHED_GROUP_TOP_APP);
    }

    @Test
    @DisableFlags(com.android.server.am.Flags.FLAG_ENCAPSULATE_CUR_SCHED_GROUP)
    public void onSchedGroupUpdated_flagDisabled_doesNotUpdateWindowProcessController() {
        final WindowProcessController wpc = spy(mProcessRecord.getWindowProcessController());
        setFieldValue(ProcessRecord.class, mProcessRecord, "mWindowProcessController", wpc);

        mProcessRecord.onSchedGroupUpdated(SCHED_GROUP_TOP_APP);
        verify(wpc, never()).setCurrentSchedulingGroup(anyInt());
    }
}
