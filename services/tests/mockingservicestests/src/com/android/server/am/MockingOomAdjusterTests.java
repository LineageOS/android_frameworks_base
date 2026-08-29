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

import static android.app.ActivityManager.PROCESS_CAPABILITY_ALL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_BFSL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_RECENT;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_TOP_SLEEPING;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_ACTIVITY;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BACKUP;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_NONE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.server.am.HostingRecord.HOSTING_TYPE_ACTIVITY;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_ADDED_APPLICATION;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_BACKUP;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_BOUND_SERVICE;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_BROADCAST;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_CONTENT_PROVIDER;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_EMPTY;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_LINK_FAIL;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_NEXT_ACTIVITY;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_NEXT_TOP_ACTIVITY;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_ON_HOLD;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_RESTART;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_STARTED_SERVICE;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_SYSTEM;
import static com.android.server.am.HostingRecord.HOSTING_TYPE_TOP_ACTIVITY;
import static com.android.server.am.ProcessStateAssert.assertThatProcess;
import static com.android.server.am.psc.Constants.BACKUP_APP_ADJ;
import static com.android.server.am.psc.Constants.CACHED_APP_IMPORTANCE_LEVELS;
import static com.android.server.am.psc.Constants.CACHED_APP_MAX_ADJ;
import static com.android.server.am.psc.Constants.CACHED_APP_MIN_ADJ;
import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.HEAVY_WEIGHT_APP_ADJ;
import static com.android.server.am.psc.Constants.HOME_APP_ADJ;
import static com.android.server.am.psc.Constants.INVALID_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_LOW_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_MEDIUM_APP_ADJ;
import static com.android.server.am.psc.Constants.PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.PERSISTENT_PROC_ADJ;
import static com.android.server.am.psc.Constants.PERSISTENT_SERVICE_ADJ;
import static com.android.server.am.psc.Constants.PREVIOUS_APP_ADJ;
import static com.android.server.am.psc.Constants.PREVIOUS_APP_MAX_ADJ;
import static com.android.server.am.psc.Constants.SCHED_GROUP_BACKGROUND;
import static com.android.server.am.psc.Constants.SCHED_GROUP_DEFAULT;
import static com.android.server.am.psc.Constants.SCHED_GROUP_FOREGROUND_WINDOW;
import static com.android.server.am.psc.Constants.SCHED_GROUP_RESTRICTED;
import static com.android.server.am.psc.Constants.SCHED_GROUP_TOP_APP;
import static com.android.server.am.psc.Constants.SCHED_GROUP_TOP_APP_BOUND;
import static com.android.server.am.psc.Constants.SERVICE_ADJ;
import static com.android.server.am.psc.Constants.SERVICE_B_ADJ;
import static com.android.server.am.psc.Constants.SYSTEM_ADJ;
import static com.android.server.am.psc.Constants.UNKNOWN_ADJ;
import static com.android.server.am.psc.Constants.VISIBLE_APP_ADJ;
import static com.android.server.am.psc.Constants.VISIBLE_APP_MAX_ADJ;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_ALLOW_LIST;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_FREEZE_DEBOUNCE;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.ProcessStateController.FOLLOW_UP_UPDATE_MSG;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_VISIBLE;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_RESUMED_SPLIT_SCREEN;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_VISIBLE_MULTI_WINDOW_MODE;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.ApplicationExitInfo;
import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManagerInternal;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.DesktopTest;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;

import com.android.server.LocalServices;
import com.android.server.am.psc.ActiveUidsInternal;
import com.android.server.am.psc.Constants.OomAdjust;
import com.android.server.am.psc.Constants.SchedGroup;
import com.android.server.am.psc.MockUtils;
import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.ProcStatsUpdater;
import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.am.psc.ProcessStateController.ProcessLruUpdater;
import com.android.server.am.psc.ServiceRecordInternal;
import com.android.server.am.psc.UidRecordInternal;
import com.android.server.wm.ActivityServiceConnectionsHolder;
import com.android.server.wm.ActivityTaskManagerService;
import com.android.server.wm.WindowProcessController;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Test class for {@link com.android.server.am.psc.OomAdjuster}.
 *
 * Build/Install/Run:
 * atest MockingOomAdjusterTests
 */
@Presubmit
public class MockingOomAdjusterTests {
    private static final int MOCKAPP_PID = 12345;
    private static final int MOCKAPP_UID = 12345;
    private static final String MOCKAPP_PROCESSNAME = "test #1";
    private static final String MOCKAPP_PACKAGENAME = "com.android.test.test1";
    private static final int MOCKAPP2_PID = MOCKAPP_PID + 1;
    private static final int MOCKAPP2_UID = MOCKAPP_UID + 1;
    private static final String MOCKAPP2_PROCESSNAME = "test #2";
    private static final String MOCKAPP2_PACKAGENAME = "com.android.test.test2";
    private static final int MOCKAPP3_PID = MOCKAPP_PID + 2;
    private static final int MOCKAPP3_UID = MOCKAPP_UID + 2;
    private static final String MOCKAPP3_PROCESSNAME = "test #3";
    private static final String MOCKAPP3_PACKAGENAME = "com.android.test.test3";
    private static final int MOCKAPP4_PID = MOCKAPP_PID + 3;
    private static final int MOCKAPP4_UID = MOCKAPP_UID + 3;
    private static final String MOCKAPP4_PROCESSNAME = "test #4";
    private static final String MOCKAPP4_PACKAGENAME = "com.android.test.test4";
    private static final int MOCKAPP5_PID = MOCKAPP_PID + 4;
    private static final int MOCKAPP5_UID = MOCKAPP_UID + 4;
    private static final String MOCKAPP5_PROCESSNAME = "test #5";
    private static final String MOCKAPP5_PACKAGENAME = "com.android.test.test5";
    private static final int MOCKAPP2_UID_OTHER = MOCKAPP2_UID + UserHandle.PER_USER_RANGE;
    private static final int MOCKAPP_ISOLATED_UID = Process.FIRST_ISOLATED_UID + 321;
    private static final String MOCKAPP_ISOLATED_PROCESSNAME = "isolated test #1";
    private static final int MOCKAPP_SDK_SANDBOX_UID = Process.FIRST_SDK_SANDBOX_UID + 654;
    private static final String MOCKAPP_SDK_SANDBOX_PROCESSNAME = "sandbox test #1";

    private static final long HANDLER_THREAD_TIMEOUT_MILLIS = 1_000L;

    private static int sFirstCachedAdj = CACHED_APP_MIN_ADJ + CACHED_APP_IMPORTANCE_LEVELS;

    private Context mContext;
    private OomAdjuster.Constants mOomConstants;
    private ProcessStateController mProcessStateController;
    private ProcessStateController.ActivityStateAsyncUpdater mActivityStateAsyncUpdater;
    private ActiveUidsInternal mActiveUids;
    private PackageManagerInternal mPackageManagerInternal;
    private ActivityManagerService mService;
    private TestCachedAppOptimizer mTestCachedAppOptimizer;
    private OomAdjusterInjector mInjector = new OomAdjusterInjector();
    private ActivityManagerService.OomAdjusterCallback mCallback;
    private final Handler mUpdateHandler = mock(Handler.class);
    // A limiter that does nothing, because it is created without an Injector, outside
    // system_server.
    private final MemoryLimiter mMemoryLimiter =
            MemoryLimiter.getDefaultMemoryLimiter(mContext, null);

    private HandlerThread mActivityStateHandlerThread;
    private Handler mActivityStateHandler;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @BeforeClass
    public static void setUpClass() {
        System.loadLibrary("mockingservicestestjni");
    }

    @SuppressWarnings("GuardedBy")
    @Before
    public void setUp() {
        mContext = getInstrumentation().getTargetContext();
        System.setProperty("dexmaker.share_classloader", "true");

        mPackageManagerInternal = mock(PackageManagerInternal.class);
        doReturn(new ComponentName("", "")).when(mPackageManagerInternal)
                .getSystemUiServiceComponent();
        // Remove stale instance of PackageManagerInternal if there is any
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);

        mService = mock(ActivityManagerService.class);
        mService.mPackageManagerInt = mPackageManagerInternal;

        mService.mConstants = new ActivityManagerConstants(mContext, mService,
                mContext.getMainThreadHandler());
        setFieldValue(ActivityManagerService.class, mService, "mContext",
                mContext);
        ProcessList pr = spy(new ProcessList());
        pr.mService = mService;
        AppProfiler profiler = mock(AppProfiler.class);
        setFieldValue(ActivityManagerService.class, mService, "mOomAdjObserverLock",
                new Object());
        setFieldValue(ActivityManagerService.class, mService, "mProcessList",
                pr);
        setFieldValue(ActivityManagerService.class, mService, "mHandler",
                mock(ActivityManagerService.MainHandler.class));
        setFieldValue(ActivityManagerService.class, mService, "mProcessStats",
                new ProcessStatsService(mService, new File(mContext.getFilesDir(), "procstats")));
        setFieldValue(ActivityManagerService.class, mService, "mBackupTargets",
                mock(SparseArray.class));
        setFieldValue(ActivityManagerService.class, mService, "mUserController",
                mock(UserController.class));
        setFieldValue(ActivityManagerService.class, mService, "mAppProfiler", profiler);
        setFieldValue(ActivityManagerService.class, mService, "mProcLock",
                new ActivityManagerProcLock());
        setFieldValue(ActivityManagerService.class, mService, "mServices",
                spy(new ActiveServices(mService)));
        setFieldValue(ActivityManagerService.class, mService, "mInternal",
                mock(ActivityManagerService.LocalService.class));
        setFieldValue(ActivityManagerService.class, mService, "mBatteryStatsService",
                mock(BatteryStatsService.class));
        setFieldValue(ActivityManagerService.class, mService, "mInjector",
                new ActivityManagerService.Injector(mContext));
        setFieldValue(ActivityManagerService.class, mService, "mProcStatsUpdater",
                mock(ProcStatsUpdater.class));
        setFieldValue(ActivityManagerService.class, mService, "mProcessStateInfoMap",
                new ProcessStateInfoMap());

        PhantomProcessList ppl = mock(PhantomProcessList.class);
        doNothing().when(ppl).setProcessGroupForPhantomProcessOfApp(any(ProcessRecord.class),
                anyInt());
        setFieldValue(ActivityManagerService.class, mService, "mPhantomProcessList", ppl);

        doReturn(mock(AppOpsManager.class)).when(mService).getAppOpsManager();
        doReturn(HOSTING_TYPE_EMPTY).when(mService).getHostingType(any());
        doCallRealMethod().when(mService).enqueueOomAdjTargetLocked(any(ProcessRecord.class));
        doCallRealMethod().when(mService).updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_ACTIVITY);
        setFieldValue(AppProfiler.class, profiler, "mProfilerLock", new Object());

        doNothing().when(pr).enqueueProcessChangeItemLocked(anyInt(), anyInt(), anyInt(),
                anyInt());
        doNothing().when(pr).enqueueProcessChangeItemLocked(anyInt(), anyInt(), anyInt(),
                anyBoolean());
        mActiveUids = new ActiveUidsInternal();
        mActivityStateHandlerThread = new HandlerThread("ActivityStateThread");
        mActivityStateHandlerThread.start();
        mActivityStateHandler = new Handler(mActivityStateHandlerThread.getLooper());
        ProcessLruUpdater lruUpdater = new ProcessLruUpdater() {
            @Override
            public void updateLruProcessLocked(ProcessRecordInternal appInternal,
                    boolean activityChange, ProcessRecordInternal client) {
                final ProcessRecord app = (ProcessRecord) appInternal;
                ArrayList<ProcessRecord> lru = mService.mProcessList.getLruProcessesLOSP();
                lru.remove(app);
                lru.add(app);
            }

            @Override
            public void removeLruProcessLocked(ProcessRecordInternal appInternal) {
                final ProcessRecord app = (ProcessRecord) appInternal;
                ArrayList<ProcessRecord> lru = mService.mProcessList.getLruProcessesLOSP();
                lru.remove(app);
            }
        };

        doCallRealMethod().when(mService).setCachedAppOptimizer(any(CachedAppOptimizer.class));
        doCallRealMethod().when(mService).getCachedAppOptimizer();
        mTestCachedAppOptimizer = new TestCachedAppOptimizer(mService);
        mService.setCachedAppOptimizer(mTestCachedAppOptimizer);

        mCallback = spy(mService.new OomAdjusterCallback());
        doNothing().when(mCallback).enqueuePendingTopAppIfNecessaryLocked();

        doAnswer(invocation -> {
            ArrayList<ProcessRecordInternal> procs = invocation.getArgument(0);
            for (ProcessRecordInternal proc : procs) {
                final int pid = proc.getPid();
                if (pid <= 0) continue;
                mInjector.mLastSetOomAdj.put(pid, proc.getOomAdj());
                mInjector.mSetOomAdjAppliedAt.put(pid, mInjector.mLastAppliedAt++);
            }
            return null;
        }).when(mCallback).batchSetOomAdj(any());

        doAnswer(invocation -> {
            int pid = invocation.getArgument(0);
            int uid = invocation.getArgument(1);
            int adj = invocation.getArgument(2);
            boolean forLmkdOnly = invocation.getArgument(3);
            if (pid <= 0) return null;
            mInjector.mLastSetOomAdj.put(pid, adj);
            mInjector.mSetOomAdjAppliedAt.put(pid, mInjector.mLastAppliedAt++);
            mInjector.mLastSetForLmkdOnly.put(pid, forLmkdOnly);
            return null;
        }).when(mCallback).setOomAdj(anyInt(), anyInt(), anyInt(), anyBoolean());

        mProcessStateController = new ProcessStateController.Builder(
                mService.mProcessList, mActiveUids, mService.mConstants.createOomConstants(),
                mCallback)
                .setProcessLruUpdater(lruUpdater)
                .setOomAdjusterInjector(mInjector)
                .setHostingTypeProvider(mService)
                .build();
        mOomConstants = mProcessStateController.getOomConstants();
        mOomConstants.mApwsEnabled = false;
        mActivityStateAsyncUpdater = mProcessStateController.createActivityStateAsyncUpdater(
                mActivityStateHandlerThread.getLooper());
        mService.mProcessStateController = mProcessStateController;
        mService.mOomAdjuster = mService.mProcessStateController.getOomAdjuster();
        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mAdjSeq", 10000);
        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mUpdateHandler", mUpdateHandler);
        mService.mWakefulness = new AtomicInteger(PowerManagerInternal.WAKEFULNESS_AWAKE);

        mService.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mService.mActivityTaskManager.initialize(null, null, mProcessStateController,
                mActivityStateHandlerThread.getLooper());
        mService.mAtmInternal = spy(mService.mActivityTaskManager.getAtmInternal());
        // Ensure clients can get a valid memory limiter.  The limiter will do nothing.
        when(mService.newMemoryLimiter(any())).thenReturn(mock(MemoryLimiter.Limiter.class));
    }

    @SuppressWarnings("GuardedBy")
    @After
    public void tearDown() {
        mTestCachedAppOptimizer.throwFailure();
        mProcessStateController.getOomAdjuster().resetInternal();
        mActiveUids.clear();
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        mInjector.reset();
        mActivityStateHandlerThread.quitSafely();
        mTestCachedAppOptimizer.mCachedAppOptimizerThread.quitSafely();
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

    @SuppressWarnings("GuardedBy")
    private void setProcessesToLru(ProcessRecord... apps) {
        for (ProcessRecord app : apps) {
            updateProcessLru(app);
        }
    }

    private void updateProcessLru(ProcessRecord app) {
        mProcessStateController.updateLruProcess(app, false, null);
    }

    /**
     * Run updateOomAdjLocked().
     * - If there is no process specified, run updateOomAdjLocked(int) on existing lru
     * - If there's only one process, then it calls updateOomAdjLocked(ProcessRecord, int).
     * - Otherwise, sets the processes to the LRU and run updateOomAdjLocked(int).
     */
    @SuppressWarnings("GuardedBy")
    private void updateOomAdj(ProcessRecord... apps) {
        if (apps.length == 0) {
            updateProcessRecordNodes(mService.mProcessList.getLruProcessesLOSP());
            mProcessStateController.runFullUpdate(OOM_ADJ_REASON_NONE);
        } else {
            updateProcessRecordNodes(Arrays.asList(apps));
            if (apps.length == 1) {
                final ProcessRecord app = apps[0];
                updateProcessLru(app);
                mProcessStateController.runUpdate(app, OOM_ADJ_REASON_NONE);
            } else {
                setProcessesToLru(apps);
                mProcessStateController.runFullUpdate(OOM_ADJ_REASON_NONE);
                mService.mProcessList.getLruProcessesLOSP().clear();
            }
        }
    }

    /**
     * Run updateOomAdjPendingTargetsLocked().
     * - enqueues all provided processes to the pending list and lru before running
     */
    @SuppressWarnings("GuardedBy")
    private void updateOomAdjPending(ProcessRecord... apps) {
        setProcessesToLru(apps);
        for (ProcessRecord app : apps) {
            mProcessStateController.enqueueUpdateTarget(app);
        }
        mProcessStateController.runPendingUpdate(OOM_ADJ_REASON_NONE);
        mService.mProcessList.getLruProcessesLOSP().clear();
    }

    /**
     * Fix up the pointers in the {@link ProcessRecordNode#mApp}:
     * because we used the mokito spy objects all over the tests here, but the internal
     * pointers in the {@link ProcessRecordNode#mApp} actually point to the real object.
     * This needs to be fixed up here.
     */
    private void updateProcessRecordNodes(List<ProcessRecord> apps) {
        for (ProcessRecord app : apps) {
            ProcessRecord.updateProcessRecordNodes(app);
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsProcessRunning() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        app.makeInactive(mService.mProcessStats);
        assertFalse(app.isProcessRunning());

        app.makeActive(mock(ApplicationThreadDeferred.class), mService.mProcessStats);
        assertTrue(app.isProcessRunning());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Persistent_TopUi_Sleeping() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(app, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasTopUi(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_ASLEEP);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_RESTRICTED);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Persistent_TopUi_Awake() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(app, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasTopUi(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_PERSISTENT_UI, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Persistent_TopApp() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(app, PERSISTENT_PROC_ADJ);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);
        setTopProcess(null);

        assertProcStates(app, PROCESS_STATE_PERSISTENT_UI, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopApp_Awake() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);
        setTopProcess(null);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_RunningAnimations() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP_SLEEPING);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        mProcessStateController.setRunningRemoteAnimation(app, true);

        assertProcStates(app, PROCESS_STATE_TOP_SLEEPING, VISIBLE_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_RunningInstrumentation() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasActiveInstrumentation(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);
        mProcessStateController.setHasActiveInstrumentation(app, false);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, FOREGROUND_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ReceivingBroadcast() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setIsReceivingBroadcast(app, true, SCHED_GROUP_BACKGROUND);
        if (Flags.pscAutoUpdateBroadcastState()) {
            // No need to manually trigger an update.
        } else {
            updateOomAdj(app);
        }

        assertProcStates(app, PROCESS_STATE_RECEIVER, FOREGROUND_APP_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopSleepingReceivingBroadcast() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP_SLEEPING);
        setTopProcess(app);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP_SLEEPING, FOREGROUND_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertTrue(app.getHasForegroundActivities());

        setIsReceivingBroadcast(app, true, SCHED_GROUP_BACKGROUND);
        if (Flags.pscAutoUpdateBroadcastState()) {
            // No need to manually trigger an update.
        } else {
            updateOomAdj(app);
        }

        assertProcStates(app, PROCESS_STATE_RECEIVER, FOREGROUND_APP_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertTrue(app.getHasForegroundActivities());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ExecutingService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.startExecutingService(app.mServices, makeServiceRecord());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_SERVICE, FOREGROUND_APP_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopApp_Sleeping() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP_SLEEPING);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_ASLEEP);
        updateOomAdj(app);
        setTopProcess(null);
        setTopProcessState(PROCESS_STATE_TOP);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        assertProcStates(app, PROCESS_STATE_TOP_SLEEPING, FOREGROUND_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_CachedEmpty() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        MockUtils.setCurRawAdj(app, CACHED_APP_MIN_ADJ);
        MockUtils.setCurAdj(app, CACHED_APP_MIN_ADJ);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_VisibleActivities() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertFalse(app.isCached());
        assertFalse(app.isEmpty());
        assertEquals("vis-activity", app.getAdjType());
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ACTIVITY_STATE_FLAG_RESUMED_SPLIT_SCREEN);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertEquals("resumed-split-screen-activity", app.getAdjType());
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertEquals("perceptible-free-resize-activity", app.getAdjType());
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ACTIVITY_STATE_FLAG_VISIBLE_MULTI_WINDOW_MODE);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ,
                SCHED_GROUP_FOREGROUND_WINDOW);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertEquals("vis-multi-window-activity", app.getAdjType());
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertEquals("occluded-free-resize-activity", app.getAdjType());
        assertThatProcess(app).hasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PausingStoppingActivities() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, PERCEPTIBLE_APP_ADJ, SCHED_GROUP_DEFAULT,
                "pause-activity");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_STOPPING);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_LAST_ACTIVITY, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "stop-activity");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCpuTimeCapability();

        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_CACHED_ACTIVITY, CACHED_APP_MIN_ADJ,
                SCHED_GROUP_BACKGROUND, "cch-act");
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_RecentTasks() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasRecentTasks(app, true);
        MockUtils.setLastTopTime(app, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(PROCESS_STATE_CACHED_RECENT, app.getSetProcState());
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_FgServiceLocation() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, /* hasNoneType=*/false);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_FgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true, 0, /* hasNoneType=*/
                true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_FgService_ShortFgs() {
        mOomConstants.mTopToFgsGraceDuration = 100_000;
        mOomConstants.mShortFgsProcStateExtraWaitDuration = 200_000;

        ServiceRecord s = makeShortFgsServiceRecord(SystemClock.uptimeMillis());

        // SHORT_SERVICE FGS will get IMP_FG and a slightly different recent-adjustment.
        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            app.mServices.startService(s);
            mProcessStateController.setHasForegroundServices(app.mServices, true,
                    FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
            MockUtils.setLastTopTime(app, SystemClock.uptimeMillis());
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

            updateOomAdj(app);

            assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE,
                    PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 1, SCHED_GROUP_DEFAULT);
            assertThatProcess(app).hasImplicitCpuTimeCapability();
            assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        }

        // SHORT_SERVICE, but no longer recent.
        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            mProcessStateController.setHasForegroundServices(app.mServices, true,
                    FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
            app.mServices.startService(s);
            MockUtils.setLastTopTime(app,
                    SystemClock.uptimeMillis() - mOomConstants.mTopToFgsGraceDuration);
            mService.mWakefulness.set(PowerManagerInternal.WAKEFULNESS_AWAKE);

            updateOomAdj(app);

            assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE,
                    PERCEPTIBLE_MEDIUM_APP_ADJ + 1, SCHED_GROUP_DEFAULT);
            assertThatProcess(app).hasImplicitCpuTimeCapability();
            assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        }

        // SHORT_SERVICE, timed out already.
        s = makeShortFgsServiceRecord(SystemClock.uptimeMillis()
                - mOomConstants.mShortFgsTimeoutDuration
                - mOomConstants.mShortFgsProcStateExtraWaitDuration);
        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            mProcessStateController.setHasForegroundServices(app.mServices, true,
                    FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
            app.mServices.startService(s);
            MockUtils.setLastTopTime(app,
                    SystemClock.uptimeMillis() - mOomConstants.mTopToFgsGraceDuration);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

            updateOomAdj(app);

            // Procstate should be lower than FGS. (It should be SERVICE)
            assertEquals(app.getSetProcState(), PROCESS_STATE_SERVICE);
            assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_ALWAYS_REVOKE_AUDIO_CAPABILITY_ABOVE_BFGS)
    public void testUpdateOomAdj_alwaysRevokeAudioCapabilityAboveBfgs_enabled() {
        runTestUpdateOomAdj_alwaysRevokeAudioCapabilityAboveBfgs(/* expectRevoked= */ true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @DisableFlags(Flags.FLAG_ALWAYS_REVOKE_AUDIO_CAPABILITY_ABOVE_BFGS)
    public void testUpdateOomAdj_alwaysRevokeAudioCapabilityAboveBfgs_disabled() {
        runTestUpdateOomAdj_alwaysRevokeAudioCapabilityAboveBfgs(/* expectRevoked= */ false);
    }

    private void runTestUpdateOomAdj_alwaysRevokeAudioCapabilityAboveBfgs(boolean expectRevoked) {
        mOomConstants.mTopToFgsGraceDuration = 100_000;
        mOomConstants.mShortFgsProcStateExtraWaitDuration = 200_000;

        // We want a timed-out short FGS here so that the process state is demoted to
        // PROCESS_STATE_SERVICE (which is > PROCESS_STATE_BOUND_FOREGROUND_SERVICE). This provides
        // the exact condition where capability revocation should occur.
        ServiceRecord s = makeShortFgsServiceRecord(SystemClock.uptimeMillis()
                - mOomConstants.mShortFgsTimeoutDuration
                - mOomConstants.mShortFgsProcStateExtraWaitDuration);

        // We want isFgsAllowedWiu_forCapabilities to return true so that the service is initially
        // granted the PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL capability (which requires
        // while-in-use permission). Without this, the capability won't even be granted in the first
        // place, causing the revocation test to be meaningless.
        doReturn(true).when(s).isFgsAllowedWiu_forCapabilities();

        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true,
                FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
        app.mServices.startService(s);

        MockUtils.setLastTopTime(app,
                SystemClock.uptimeMillis() - mOomConstants.mTopToFgsGraceDuration);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        updateOomAdj(app);

        assertEquals(PROCESS_STATE_SERVICE, app.getSetProcState());
        if (expectRevoked) {
            assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
        } else {
            assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
        }
    }


    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_bindingWithAllowFreeze() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        // App with a visible activity binds to app2 without any special flag.
        bindService(app2, app, null, null, 0, mock(IBinder.class));

        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // App with a visible activity binds to app3 with ALLOW_FREEZE.
        bindService(app3, app, null, null, Context.BIND_ALLOW_FREEZE, mock(IBinder.class));

        setProcessesToLru(app, app2, app3);

        updateOomAdj(app);

        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability()
                .withExactReasons(CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app3).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_bindingWithSimulateAllowFreeze() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        // App with a visible activity binds to app2 with SIMULATE_ALLOW_FREEZE
        bindService(app2, app, null, null, Context.BIND_SIMULATE_ALLOW_FREEZE,
                mock(IBinder.class));

        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // App with a visible activity binds to app2 with both SIMULATE_ALLOW_FREEZE and
        // ALLOW_FREEZE.
        bindService(app3, app, null, null,
                Context.BIND_ALLOW_FREEZE | Context.BIND_SIMULATE_ALLOW_FREEZE,
                mock(IBinder.class));

        setProcessesToLru(app, app2, app3);

        updateOomAdj(app);

        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED_LEGACY);
        // ALLOW_FREEZE takes precedence over SIMULATE_ALLOW_FREEZE.
        assertThatProcess(app3).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_bindingWithSimulateAllowFreeze_cycle_branch() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        // App with a visible activity binds to app2 with SIMULATE_ALLOW_FREEZE
        bindService(app2, app, null, null, Context.BIND_SIMULATE_ALLOW_FREEZE,
                mock(IBinder.class));

        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // App2 binds to App3
        bindService(app3, app2, null, null, 0, mock(IBinder.class));
        // App3 binds to App
        bindService(app, app3, null, null, 0, mock(IBinder.class));

        ProcessRecord app4 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app4, true);
        setActivityStateFlags(app4, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        // App4 with a visible activity binds to App3
        bindService(app3, app4, null, null, 0, mock(IBinder.class));

        updateOomAdj(app, app2, app3, app4);

        // app has a visible activity, but it is in a cycle and can get other transmitted reasons
        // depending on the traversal path of the algorithm. We don't care about those reasons.
        assertThatProcess(app).hasCpuTimeCapability().withReasons(CPU_TIME_REASON_OTHER);
        // The only incoming binding has simulate_allow_freeze so the only reason present should be
        // transmitted_legacy.
        assertThatProcess(app2).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED_LEGACY);
        // Direct (non-simulated) binding from app4 should definitely grant CPU_TIME with the
        // reason transmitted, but never reason_other because there is no non-transmitted reason for
        // app3 to have cpu_time. It may or may not get reason transmitted_legacy from app2.
        assertThatProcess(app3)
                .hasCpuTimeCapability()
                .withReasons(CPU_TIME_REASON_TRANSMITTED)
                .withoutReasons(CPU_TIME_REASON_OTHER);
        // App4 has an activity and is out of the cycle.
        assertThatProcess(app4).hasCpuTimeCapability().withExactReasons(CPU_TIME_REASON_OTHER);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_bindingWithSimulateAllowFreeze_branch() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        // App with a visible activity binds to app2 with SIMULATE_ALLOW_FREEZE
        bindService(app2, app, null, null, Context.BIND_SIMULATE_ALLOW_FREEZE,
                mock(IBinder.class));

        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        setHasActivity(app3, true);
        setActivityStateFlags(app3, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        // App3 also with a visible activity binds to App2
        bindService(app2, app3, null, null, 0, mock(IBinder.class));

        updateOomAdj(app, app2, app3);

        assertThatProcess(app).hasCpuTimeCapability().withExactReasons(CPU_TIME_REASON_OTHER);
        // Two incoming bindings, where one has simulate_allow_freeze and the other doesn't. Both
        // transmitted and transmitted_legacy reasons must be present. No other reason is expected.
        assertThatProcess(app2).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED_LEGACY | CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app3).hasCpuTimeCapability().withExactReasons(CPU_TIME_REASON_OTHER);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_allowFreezeBinding_ongoingBinderCalls() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // App with a visible activity binds to app2 with ALLOW_FREEZE.
        final IBinder mockBinder = mock(IBinder.class);
        final ServiceRecord sr = bindService(app2, app, null, null, Context.BIND_ALLOW_FREEZE,
                mockBinder);

        setProcessesToLru(app, app2);

        updateOomAdj(app);
        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).notHasCpuTimeCapability();

        final ConnectionRecord cr = sr.getConnections().get(mockBinder).get(0);
        mProcessStateController.updateBinderServiceCalls(cr, true);

        updateOomAdj(app);
        assertThatProcess(app2).hasCpuTimeCapability()
                .withExactReasons(CPU_TIME_REASON_TRANSMITTED);

        mProcessStateController.updateBinderServiceCalls(cr, false);
        updateOomAdj(app);
        assertThatProcess(app2).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_simulateAllowFreezeBinding_ongoingBinderCalls() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        setHasActivity(app, true);
        setActivityStateFlags(app, ACTIVITY_STATE_FLAG_IS_VISIBLE);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // App with a visible activity binds to app2 with SIMULATE_ALLOW_FREEZE.
        final IBinder mockBinder = mock(IBinder.class);
        final ServiceRecord sr = bindService(app2, app, null, null,
                Context.BIND_SIMULATE_ALLOW_FREEZE, mockBinder);

        setProcessesToLru(app, app2);

        updateOomAdj(app);
        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED_LEGACY);

        final ConnectionRecord cr = sr.getConnections().get(mockBinder).get(0);
        mProcessStateController.updateBinderServiceCalls(cr, true);

        updateOomAdj(app);
        assertThatProcess(app2).hasCpuTimeCapability()
                .withExactReasons(CPU_TIME_REASON_TRANSMITTED);

        mProcessStateController.updateBinderServiceCalls(cr, false);
        updateOomAdj(app);
        assertThatProcess(app2).hasCpuTimeCapability()
                .withExactReasons(CPU_TIME_REASON_TRANSMITTED_LEGACY);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_bindingFromFgs() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true,
                FOREGROUND_SERVICE_TYPE_SPECIAL_USE, false);

        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        // App with a foreground service binds to app2
        bindService(app2, app, null, null, 0, mock(IBinder.class));

        setProcessesToLru(app, app2);
        updateOomAdj(app);

        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability()
                .withExactReasons(CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_soloFgs() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true,
                FOREGROUND_SERVICE_TYPE_SPECIAL_USE, false);

        setProcessesToLru(app);
        updateOomAdj(app);

        assertThatProcess(app).hasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_receivers() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);

        updateOomAdj(app);
        assertThatProcess(app).notHasCpuTimeCapability();

        mProcessStateController.noteBroadcastDeliveryStarted(app, SCHED_GROUP_BACKGROUND);
        if (Flags.pscAutoUpdateBroadcastState()) {
            // No need to manually trigger an update.
        } else {
            updateOomAdj(app);
        }
        assertThatProcess(app).hasCpuTimeCapability();

        mProcessStateController.noteBroadcastDeliveryEnded(app);
        if (Flags.pscAutoUpdateBroadcastState()) {
            // No need to manually trigger an update.
        } else {
            updateOomAdj(app);
        }
        assertThatProcess(app).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_executingServices() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);

        updateOomAdj(app);
        assertThatProcess(app).notHasCpuTimeCapability();

        mProcessStateController.startExecutingService(app.mServices, makeServiceRecord());
        updateOomAdj(app);
        assertThatProcess(app).hasCpuTimeCapability();

        mProcessStateController.stopAllExecutingServices(app.mServices);
        updateOomAdj(app);
        assertThatProcess(app).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdjFreezeState_activeInstrumentation() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        updateOomAdj(app);
        assertThatProcess(app).notHasCpuTimeCapability();

        mProcessStateController.setHasActiveInstrumentation(app, true);
        updateOomAdj(app);
        assertThatProcess(app).hasCpuTimeCapability();

        mProcessStateController.setHasActiveInstrumentation(app, false);
        updateOomAdj(app);
        assertThatProcess(app).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_OverlayUi() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasOverlayUi(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PerceptibleRecent_FgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasForegroundServices(app.mServices, true, 0, /* hasNoneType=*/
                true);
        MockUtils.setLastTopTime(app, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE,
                PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT, "fg-service-act");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);

        final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        mProcessStateController.runFollowUpUpdate();

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT, "fg-service");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        // Follow up should not have been called again.
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PerceptibleRecent_AlmostPerceptibleService() {
        // Grace period allows the adjustment.
        {
            ProcessRecord system = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
            long nowUptime = SystemClock.uptimeMillis();
            MockUtils.setLastTopTime(app, nowUptime);
            // Simulate the system starting and binding to a service in the app.
            ServiceRecord s = bindService(app, system,
                    null, null, Context.BIND_ALMOST_PERCEPTIBLE, mock(IBinder.class));
            mProcessStateController.setLastTopAlmostPerceptibleBindRequest(s, nowUptime);
            s.getConnections().clear();
            mProcessStateController.updateHasTopStartedAlmostPerceptibleServices(app.mServices);
            mService.mWakefulness.set(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(app);

            assertEquals(PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 2, app.getSetAdj());

            final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
            verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                    followUpTimeCaptor.capture());
            mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
            mProcessStateController.runFollowUpUpdate();

            final int expectedAdj = sFirstCachedAdj;
            assertEquals(expectedAdj, app.getSetAdj());
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
            // Follow up should not have been called again.
            verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                    followUpTimeCaptor.capture());
        }

        // Out of grace period but valid binding allows the adjustment.
        {
            ProcessRecord system = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
            long nowUptime = SystemClock.uptimeMillis();
            MockUtils.setLastTopTime(app, nowUptime);
            // Simulate the system starting and binding to a service in the app.
            ServiceRecord s = bindService(app, system,
                    null, null, Context.BIND_ALMOST_PERCEPTIBLE + 2, mock(IBinder.class));
            mProcessStateController.setLastTopAlmostPerceptibleBindRequest(s,
                    nowUptime - 2 * mOomConstants.mServiceBindAlmostPerceptibleTimeoutMs);
            mProcessStateController.updateHasTopStartedAlmostPerceptibleServices(app.mServices);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(app);

            assertEquals(PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 2, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }

        // Out of grace period and no valid binding so no adjustment.
        {
            ProcessRecord system = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
            long nowUptime = SystemClock.uptimeMillis();
            MockUtils.setLastTopTime(app, nowUptime);
            // Simulate the system starting and binding to a service in the app.
            ServiceRecord s = bindService(app, system,
                    null, null, Context.BIND_ALMOST_PERCEPTIBLE, mock(IBinder.class));
            mProcessStateController.setLastTopAlmostPerceptibleBindRequest(s,
                    nowUptime - 2 * mOomConstants.mServiceBindAlmostPerceptibleTimeoutMs);
            s.getConnections().clear();
            mProcessStateController.updateHasTopStartedAlmostPerceptibleServices(app.mServices);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(app);

            assertNotEquals(PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 2, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ImpFg_AlmostPerceptibleService() {
        ProcessRecord system = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(system, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasTopUi(system, true);
        // Simulate the system starting and binding to a service in the app.
        ServiceRecord s = bindService(app, system,
                null, null, Context.BIND_ALMOST_PERCEPTIBLE, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(system, app);

        assertProcStates(app, PROCESS_STATE_IMPORTANT_FOREGROUND,
                PERCEPTIBLE_APP_ADJ + 1, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ForcedImportant() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setForcedToImportant(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_HeavyWeight() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHeavyWeightProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);
        setHeavyWeightProcess(null);

        assertProcStates(app, PROCESS_STATE_HEAVY_WEIGHT, HEAVY_WEIGHT_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_HomeApp() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHomeProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_HOME, HOME_APP_ADJ, SCHED_GROUP_BACKGROUND);
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app).hasImplicitCpuTimeCapability();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PreviousApp() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setPreviousProcess(app);
        setHasActivity(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_LAST_ACTIVITY, PREVIOUS_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "previous");
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app).hasImplicitCpuTimeCapability();
        }

        final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        mProcessStateController.runFollowUpUpdate();

        int expectedAdj = CACHED_APP_MIN_ADJ;
        assertProcStates(app, PROCESS_STATE_LAST_ACTIVITY, expectedAdj,
                SCHED_GROUP_BACKGROUND, "previous-expired");
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        // Follow up should not have been called again.
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoPending_PreviousApp() {
        testUpdateOomAdj_PreviousApp(apps -> {
            for (ProcessRecord app : apps) {
                mProcessStateController.enqueueUpdateTarget(app);
            }
            mProcessStateController.runPendingUpdate(OOM_ADJ_REASON_NONE);
        });
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_PreviousApp() {
        testUpdateOomAdj_PreviousApp(apps -> {
            mProcessStateController.runFullUpdate(OOM_ADJ_REASON_NONE);
        });
    }

    private void testUpdateOomAdj_PreviousApp(Consumer<ProcessRecord[]> updater) {
        final int numberOfApps = 105;
        final ProcessRecord[] apps = new ProcessRecord[numberOfApps];
        // Create an activity that has recently been backgrounded.
        final ProcessRecord previous = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        setPreviousProcess(previous);
        setHasActivity(previous, true);

        // Bind to many services from that previous activity and populated an LRU list.
        for (int i = 0; i < numberOfApps - 1; i++) {
            apps[i] = makeDefaultProcessRecord(MOCKAPP_PID + i + 1, MOCKAPP_UID + i + 1,
                    MOCKAPP_PROCESSNAME + i, MOCKAPP_PACKAGENAME + i, false);
            bindService(apps[i], previous,
                    null, null, Context.BIND_IMPORTANT, mock(IBinder.class));
        }
        // Set the most recently used spot as the activity.
        apps[numberOfApps - 1] = previous;
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setProcessesToLru(apps);
        updater.accept(apps);
        assertProcStates(previous, PROCESS_STATE_LAST_ACTIVITY, PREVIOUS_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "previous");
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(previous).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(previous).hasImplicitCpuTimeCapability();
        }
        for (int i = 0; i < numberOfApps - 1; i++) {
            final int mruIndex = numberOfApps - i - 1;
            final int expectedAdj = Math.min(PREVIOUS_APP_ADJ + mruIndex, PREVIOUS_APP_MAX_ADJ);
            assertProcStates(apps[i], PROCESS_STATE_LAST_ACTIVITY, expectedAdj,
                    SCHED_GROUP_BACKGROUND, "service");
            if (Flags.prototypeAggressiveFreezing()) {
                assertThatProcess(apps[i]).notHasImplicitCpuTimeCapability();
            } else {
                assertThatProcess(apps[i]).hasImplicitCpuTimeCapability().withExactReasons(
                        IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
            }
        }

        for (int i = 0; i < numberOfApps; i++) {
            final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
            verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                    followUpTimeCaptor.capture());
            mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        }

        mProcessStateController.runFollowUpUpdate();

        for (int i = 0; i < numberOfApps - 1; i++) {
            final int mruIndex = numberOfApps - i - 1;
            @OomAdjust int expectedAdj =
                    CACHED_APP_MIN_ADJ + (mruIndex * 2 * CACHED_APP_IMPORTANCE_LEVELS);
            if (expectedAdj > CACHED_APP_MAX_ADJ) {
                expectedAdj = CACHED_APP_MAX_ADJ;
            }
            assertProcStates(apps[i], PROCESS_STATE_LAST_ACTIVITY, expectedAdj,
                    SCHED_GROUP_BACKGROUND, "service");
            assertThatProcess(apps[i]).notHasImplicitCpuTimeCapability();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_REMOVE_LRU_SPAM_PREVENTION, Flags.FLAG_OOMADJUSTER_VIS_LADDERING})
    public void testUpdateOomAdj_DoPending_VisibleApp() {
        testUpdateOomAdj_VisibleApp(apps -> {
            for (ProcessRecord app : apps) {
                mProcessStateController.enqueueUpdateTarget(app);
            }
            mProcessStateController.runPendingUpdate(OOM_ADJ_REASON_NONE);
        });
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_REMOVE_LRU_SPAM_PREVENTION, Flags.FLAG_OOMADJUSTER_VIS_LADDERING})
    public void testUpdateOomAdj_DoAll_VisibleApp() {
        testUpdateOomAdj_VisibleApp(apps -> {
            mProcessStateController.runFullUpdate(OOM_ADJ_REASON_NONE);
        });
    }

    private void testUpdateOomAdj_VisibleApp(Consumer<ProcessRecord[]> updater) {
        final int numberOfApps = 105;
        final ProcessRecord[] apps = new ProcessRecord[numberOfApps];
        // Create an activity that has recently been backgrounded.
        final ProcessRecord visible = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        setTopProcess(visible);
        setHasActivity(visible, true);

        // Bind to many services from that previous activity and populated an LRU list.
        for (int i = 0; i < numberOfApps - 1; i++) {
            apps[i] = makeDefaultProcessRecord(MOCKAPP_PID + i + 1, MOCKAPP_UID + i + 1,
                    MOCKAPP_PROCESSNAME + i, MOCKAPP_PACKAGENAME + i, false);
            bindService(apps[i], visible,
                    null, null, Context.BIND_AUTO_CREATE, mock(IBinder.class));
        }
        // Set the most recently used spot as the activity.
        apps[numberOfApps - 1] = visible;
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setProcessesToLru(apps);
        updater.accept(apps);
        assertProcStates(visible, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ,
                SCHED_GROUP_TOP_APP, "top-activity");
        assertThatProcess(visible).hasImplicitCpuTimeCapability();
        for (int i = 0; i < numberOfApps - 1; i++) {
            final int mruIndex = numberOfApps - i - 2;
            final int expectedAdj = Math.min(VISIBLE_APP_ADJ + mruIndex, VISIBLE_APP_MAX_ADJ);
            assertProcStates(apps[i], PROCESS_STATE_BOUND_TOP, expectedAdj,
                    SCHED_GROUP_DEFAULT, "service");
            assertThatProcess(apps[i]).hasImplicitCpuTimeCapability().withExactReasons(
                    IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Backup() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setBackupTarget(app);
        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, BACKUP_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        stopBackupTarget(app.userId);
        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ClientActivities() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setHasClientActivities(app.mServices, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(PROCESS_STATE_CACHED_ACTIVITY_CLIENT, app.getSetProcState());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TreatLikeActivity() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setTreatLikeActivity(app.mServices, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(PROCESS_STATE_CACHED_ACTIVITY, app.getSetProcState());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ServiceB() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        MockUtils.setServiceB(app, true);
        ServiceRecord s = makeServiceRecord();
        doReturn(new ArrayMap<IBinder, ArrayList<ConnectionRecord>>()).when(s).getConnections();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        app.mServices.startService(s);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_B_ADJ, SCHED_GROUP_BACKGROUND);
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app).hasImplicitCpuTimeCapability();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_MaxAdj() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(app, PERCEPTIBLE_LOW_APP_ADJ);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, PERCEPTIBLE_LOW_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_NonCachedToCached() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        MockUtils.setCurRawAdj(app, SERVICE_ADJ);
        MockUtils.setCurAdj(app, SERVICE_ADJ);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertTrue(CACHED_APP_MIN_ADJ <= app.getSetAdj());
        assertTrue(CACHED_APP_MAX_ADJ >= app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_CallbackOnOomAdjustChanged() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        final int oldAdj = CACHED_APP_MIN_ADJ;
        MockUtils.setCurRawAdj(app, oldAdj);
        MockUtils.setCurAdj(app, oldAdj);
        MockUtils.setSetAdj(app, oldAdj);

        setTopProcess(app);
        updateOomAdj(app);
        final int newAdj = app.getSetAdj();

        assertTrue(oldAdj != newAdj);
        verify(mCallback).onOomAdjustChanged(oldAdj, newAdj, app);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Started() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ServiceRecord s = makeServiceRecord();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        app.mServices.startService(s);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    public void testUpdateOomAdj_DoOne_FreezeDebounce_ResetAndInitiate() {
        mTestCachedAppOptimizer.mFreezerDebounceTimeout = 10_000L;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // 1. Process starts as cached (freezable); fresh debounce timer is initiated
        final long startUptime = SystemClock.uptimeMillis();
        updateOomAdj(app);

        assertTrue(app.getSetAdj() >= CACHED_APP_MIN_ADJ);
        assertTrue(app.getFrozenStartTimeMillis() >= startUptime
                + mTestCachedAppOptimizer.mFreezerDebounceTimeout);
        assertTrue(app.isFreezeDebouncing(startUptime));
        assertThatProcess(app).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_FREEZE_DEBOUNCE);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // 2. Process starts a service below freezer cutoff; active debounce timer is cleared
        ServiceRecord s = makeServiceRecord();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        app.mServices.startService(s);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        // Process is below freezer cutoff without intrinsic CPU needs; debounce timer is cleared
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();
        assertEquals(0L, app.getFrozenStartTimeMillis());
        assertFalse(app.isFreezeDebouncing(SystemClock.uptimeMillis()));

        // 3. Service stops and process returns to cached; a fresh debounce timer is initiated
        final long beforeStop = SystemClock.uptimeMillis();
        app.mServices.stopService(s);
        updateOomAdj(app);

        assertTrue(app.getSetAdj() >= CACHED_APP_MIN_ADJ);
        assertTrue(app.getFrozenStartTimeMillis() >= beforeStop
                + mTestCachedAppOptimizer.mFreezerDebounceTimeout);
        assertTrue(app.isFreezeDebouncing(beforeStop));
        assertThatProcess(app).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_FREEZE_DEBOUNCE);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    public void testUpdateOomAdj_DoOne_FreezeDebounce_TopToService_NoDebounce() {
        mTestCachedAppOptimizer.mFreezerDebounceTimeout = 10_000L;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // 1. Set app as TOP
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCpuTimeCapability();
        assertEquals(0L, app.getFrozenStartTimeMillis());
        assertFalse(app.isFreezeDebouncing(SystemClock.uptimeMillis()));

        // 2. Transition directly from TOP to SERVICE (no longer TOP, but has started service)
        setTopProcess(null);
        ServiceRecord s = makeServiceRecord();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        app.mServices.startService(s);
        updateOomAdj(app);

        // Below cutoff without intrinsic CPU requirements: mFrozenStartTimeMillis must stay 0
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();
        assertEquals(0L, app.getFrozenStartTimeMillis());
        assertFalse(app.isFreezeDebouncing(SystemClock.uptimeMillis()));
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    public void testUpdateOomAdj_DoOne_FreezeDebounce_MaxAdjBelowCutoff_NoDebounce() {
        mTestCachedAppOptimizer.mFreezerDebounceTimeout = 10_000L;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // Process has maxAdj capping it below freezer cutoff
        mProcessStateController.setMaxAdj(app, PERCEPTIBLE_APP_ADJ);
        updateOomAdj(app);

        assertTrue(PERCEPTIBLE_APP_ADJ < mOomConstants.mFreezerCutoffAdj);
        assertTrue(app.getSetAdj() <= PERCEPTIBLE_APP_ADJ);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();
        assertEquals(0L, app.getFrozenStartTimeMillis());
        assertFalse(app.isFreezeDebouncing(SystemClock.uptimeMillis()));
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @DisableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    public void testUpdateOomAdj_DoOne_FreezeDebounce_FlagDisabled() {
        mTestCachedAppOptimizer.mFreezerDebounceTimeout = 10_000L;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // Process starts as cached (freezable)
        updateOomAdj(app);

        assertTrue(app.getSetAdj() >= CACHED_APP_MIN_ADJ);
        // With flag disabled, frozenStartTimeMillis is not tracked in
        // processCpuCapabilityAndReasons
        assertEquals(0L, app.getFrozenStartTimeMillis());
        assertFalse(app.isFreezeDebouncing(SystemClock.uptimeMillis()));
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // Process starts a service below freezer cutoff
        ServiceRecord s = makeServiceRecord();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        app.mServices.startService(s);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();
        assertEquals(0L, app.getFrozenStartTimeMillis());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Started_WaivePriority() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ServiceRecord s = bindService(app, client, null, null, Context.BIND_WAIVE_PRIORITY,
                mock(IBinder.class));
        mProcessStateController.setStartRequested(s, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client);
        updateOomAdj(client, app);
        setTopProcess(null);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_SERVICE, expectedAdj, SCHED_GROUP_BACKGROUND);
        // This WPRIO service oom score is in the FREEZER_CUTOFF_ADJ range, but the client is not
        // frozen, so neither should the service.
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Started_WaivePriority_TreatLikeActivity() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setTreatLikeActivity(client.mServices, true);
        bindService(app, client, null, null, Context.BIND_WAIVE_PRIORITY
                | Context.BIND_TREAT_LIKE_ACTIVITY, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_CACHED_ACTIVITY, app.getSetProcState());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Started_WaivePriority_AdjustWithActivity() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        IBinder binder = mock(IBinder.class);
        ServiceRecord s = bindService(app, client, null, null, Context.BIND_WAIVE_PRIORITY
                | Context.BIND_ADJUST_WITH_ACTIVITY | Context.BIND_IMPORTANT, binder);
        ConnectionRecord cr = s.getConnections().get(binder).get(0);
        setFieldValue(ConnectionRecord.class, cr, "activity",
                mock(ActivityServiceConnectionsHolder.class));
        setTopProcess(client);
        doReturn(true).when(cr.activity).isActivityVisible();
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());
        assertEquals(SCHED_GROUP_TOP_APP_BOUND, app.getSetSchedGroup());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Self() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        bindService(app, app, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_toasts() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setIsToastActive(app, true);

        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);

        mProcessStateController.setIsToastActive(app, false);

        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, sFirstCachedAdj,
                SCHED_GROUP_BACKGROUND);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_CachedActivity() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setTreatLikeActivity(client.mServices, true);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_CACHED_EMPTY, app.getSetProcState());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_AllowOomManagement() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setHomeProcess(null);
        setPreviousProcess(app);
        setHasActivity(app, true);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_ALLOW_OOM_MANAGEMENT,
                mock(IBinder.class));
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);
        setTopProcess(null);

        assertEquals(PREVIOUS_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundByPersistentService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_FOREGROUND_SERVICE, mock(IBinder.class));
        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasTopUi(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Bound_ImportantFg() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_IMPORTANT, mock(IBinder.class));
        mProcessStateController.startExecutingService(client.mServices, makeServiceRecord());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_FIX_BOUND_SERVICE_STATE_ON_CLIENT_DEATH)
    public void testUpdateOomAdj_Service_Bound_DeadClient() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null,
                Context.BIND_ABOVE_CLIENT | Context.BIND_IMPORTANT, mock(IBinder.class));
        client.onCleanupApplicationRecordLSP(); // Sets clientAdj = INVALID_ADJ (-10000)
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(PROCESS_STATE_CACHED_EMPTY, app.getSetProcState());
        assertTrue(app.getSetAdj() >= CACHED_APP_MIN_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundByTop() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);
        setTopProcess(null);

        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
        assertProcStates(app, PROCESS_STATE_BOUND_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundFgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_FOREGROUND_SERVICE, mock(IBinder.class));
        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_BOUND_FOREGROUND_SERVICE, app.getSetProcState());
        assertEquals(PROCESS_STATE_PERSISTENT, client.getSetProcState());
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundByPersistent_NoFlags() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        bindService(app, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_IMPORTANT_FOREGROUND, app.getSetProcState());
        assertEquals(PROCESS_STATE_PERSISTENT, client.getSetProcState());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_BoundFgService_Sleeping() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_FOREGROUND_SERVICE, mock(IBinder.class));
        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_ASLEEP);
        updateOomAdj(client, app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_RESTRICTED);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client, PROCESS_STATE_PERSISTENT, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundNotForeground() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_NOT_FOREGROUND, mock(IBinder.class));
        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_TRANSIENT_BACKGROUND, app.getSetProcState());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_ImportantFgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client.mServices, true,
                0, /* hasNoneType=*/true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, client.getSetProcState());
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, app.getSetProcState());
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_ImportantFgService_ShortFgs() {
        // Client has a SHORT_SERVICE FGS, which isn't allowed BFSL.
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));

        // In order to trick OomAdjuster to think it has a short-service, we need this logic.
        ServiceRecord s = makeShortFgsServiceRecord(SystemClock.uptimeMillis());
        client.mServices.startService(s);
        MockUtils.setLastTopTime(client, SystemClock.uptimeMillis());

        mProcessStateController.setHasForegroundServices(client.mServices, true,
                FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        // Client only has a SHORT_FGS, so it doesn't have BFSL, and that's propagated.
        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, client.getSetProcState());
        assertThatProcess(client).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, app.getSetProcState());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundForegroundService_with_ShortFgs() {

        // app2, which is bound by app1 (which makes it BFGS)
        // but it also has a short-fgs.
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);

        // In order to trick OomAdjuster to think it has a short-service, we need this logic.
        ServiceRecord s = makeShortFgsServiceRecord(SystemClock.uptimeMillis());
        app2.mServices.startService(s);
        MockUtils.setLastTopTime(app2, SystemClock.uptimeMillis());

        mProcessStateController.setHasForegroundServices(app2.mServices, true,
                FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, /* hasNoneType=*/false);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app2);

        // Client only has a SHORT_FGS, so it doesn't have BFSL, and that's propagated.
        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, app2.getSetProcState());
        assertThatProcess(app2).notHasCapability(PROCESS_CAPABILITY_BFSL);

        // Now, create a BFGS process (app1), and make it bind to app 2

        // Persistent process
        ProcessRecord pers = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(pers, PERSISTENT_PROC_ADJ);

        // app1, which is bound by pers (which makes it BFGS)
        ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        bindService(app1, pers, null, null, Context.BIND_FOREGROUND_SERVICE, mock(IBinder.class));
        bindService(app2, app1, null, null, 0, mock(IBinder.class));

        updateOomAdj(pers, app1, app2);

        assertEquals(PROCESS_STATE_BOUND_FOREGROUND_SERVICE, app1.getSetProcState());
        assertThatProcess(app1).hasCapability(PROCESS_CAPABILITY_BFSL);

        // Now, app2 gets BFSL from app1.
        assertEquals(PROCESS_STATE_FOREGROUND_SERVICE, app2.getSetProcState());
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundByBackup_AboveClient() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_ABOVE_CLIENT, mock(IBinder.class));
        setBackupTarget(client);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        mProcessStateController.stopBackupTarget(UserHandle.getUserId(MOCKAPP2_UID));

        assertEquals(BACKUP_APP_ADJ, app.getSetAdj());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);

        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        updateOomAdj(client, app);

        assertEquals(PERSISTENT_SERVICE_ADJ, app.getSetAdj());
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_NotPerceptible() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_NOT_PERCEPTIBLE, mock(IBinder.class));
        mProcessStateController.setRunningRemoteAnimation(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PERCEPTIBLE_LOW_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_NotPerceptible_AboveClient() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ProcessRecord service = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_NOT_PERCEPTIBLE, mock(IBinder.class));
        bindService(service, app, null, null, Context.BIND_ABOVE_CLIENT, mock(IBinder.class));
        mProcessStateController.setRunningRemoteAnimation(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app, service);

        assertEquals(SERVICE_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_NotVisible() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_NOT_VISIBLE, mock(IBinder.class));
        mProcessStateController.setRunningRemoteAnimation(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PERCEPTIBLE_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Perceptible() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasOverlayUi(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PERCEPTIBLE_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_AlmostPerceptible() {
        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
            ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
            bindService(app, client, null, null,
                    Context.BIND_ALMOST_PERCEPTIBLE | Context.BIND_NOT_FOREGROUND,
                    mock(IBinder.class));
            mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(client, app);

            assertEquals(PERCEPTIBLE_MEDIUM_APP_ADJ + 2, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }

        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
            ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
            setHeavyWeightProcess(client);
            bindService(app, client, null, null,
                    Context.BIND_ALMOST_PERCEPTIBLE | Context.BIND_NOT_FOREGROUND,
                    mock(IBinder.class));
            mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(client, app);
            setHeavyWeightProcess(null);

            assertEquals(PERCEPTIBLE_MEDIUM_APP_ADJ + 2, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }

        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
            ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
            bindService(app, client, null, null,
                    Context.BIND_ALMOST_PERCEPTIBLE,
                    mock(IBinder.class));
            mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(client, app);

            assertEquals(PERCEPTIBLE_APP_ADJ + 1, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }

        {
            ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                    MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
            ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                    MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
            setHeavyWeightProcess(client);
            bindService(app, client, null, null,
                    Context.BIND_ALMOST_PERCEPTIBLE,
                    mock(IBinder.class));
            mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
            setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
            updateOomAdj(client, app);
            setHeavyWeightProcess(null);

            assertEquals(PERCEPTIBLE_APP_ADJ + 1, app.getSetAdj());

            mProcessStateController.getOomAdjuster().resetInternal();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Other() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setRunningRemoteAnimation(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(VISIBLE_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Bind_ImportantBg() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_IMPORTANT_BACKGROUND,
                mock(IBinder.class));
        mProcessStateController.setHasOverlayUi(client, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertEquals(PROCESS_STATE_IMPORTANT_BACKGROUND, app.getSetProcState());
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_Self() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(app, cpr);
        updateOomAdj(app);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_Cached_Activity() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        mProcessStateController.setTreatLikeActivity(client.mServices, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_TopApp() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);
        setTopProcess(null);

        assertProcStates(app, PROCESS_STATE_BOUND_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_FgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(client.mServices, true, 0, true);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_FgService_ShortFgs() {
        // Client has a SHORT_SERVICE FGS, which isn't allowed BFSL.
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        // In order to trick OomAdjuster to think it has a short-service, we need this logic.
        ServiceRecord s = makeShortFgsServiceRecord(SystemClock.uptimeMillis());
        client.mServices.startService(s);
        MockUtils.setLastTopTime(client, SystemClock.uptimeMillis());

        mProcessStateController.setHasForegroundServices(client.mServices, true,
                FOREGROUND_SERVICE_TYPE_SHORT_SERVICE, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        // Client only has a SHORT_FGS, so it doesn't have BFSL, and that's propagated.
        assertProcStates(client, PROCESS_STATE_FOREGROUND_SERVICE,
                PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 1,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(client).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE,
                PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ + 1,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_ExternalProcessHandles() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, true);
        bindProvider(client, cpr);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertProcStates(app, PROCESS_STATE_IMPORTANT_FOREGROUND, FOREGROUND_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_Retention() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final String providerName = "aProvider";
        // Go through the motions of binding a provider
        final ContentProviderRecord cpr = createContentProviderRecord(app, providerName, false);
        final ContentProviderConnection conn = bindProvider(client, cpr);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, app);

        assertProcStates(app, PROCESS_STATE_BOUND_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        unbindProvider(client, cpr, conn);
        mProcessStateController.removePublishedProvider(app, providerName);
        mProcessStateController.setLastProviderTime(app, SystemClock.uptimeMillis());
        updateOomAdj(client, app);

        assertProcStates(app, PROCESS_STATE_LAST_ACTIVITY, PREVIOUS_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "recent-provider");
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app).hasImplicitCpuTimeCapability();
        }

        final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());

        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        setProcessesToLru(client, app);
        mProcessStateController.runFollowUpUpdate();

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND,
                "cch-empty");
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        // Follow up should not have been called again.
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByTop() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client2);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, app);
        setTopProcess(null);

        assertProcStates(app, PROCESS_STATE_BOUND_TOP, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_BoundByFgService_Branch() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        bindService(client2, app, null, null, 0, mock(IBinder.class));

        // Note: We add processes to LRU but still call updateOomAdjLocked() with a specific
        // processes.
        setProcessesToLru(app, client, client2);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client2).hasCapability(PROCESS_CAPABILITY_BFSL);

        mProcessStateController.setHasForegroundServices(client2.mServices, false, 0, false);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client2);

        assertEquals(PROCESS_STATE_CACHED_EMPTY, client2.getSetProcState());
        assertEquals(PROCESS_STATE_CACHED_EMPTY, client.getSetProcState());
        assertEquals(PROCESS_STATE_CACHED_EMPTY, app.getSetProcState());
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        assertThatProcess(client).notHasImplicitCpuTimeCapability();
        assertThatProcess(client2).notHasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).notHasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client2).notHasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle_2() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        bindService(client, app, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client2, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(client2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client2).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle_3() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        bindService(client2, client, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(client2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client2).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle_4() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        bindService(client2, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        bindService(client3, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client4 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        bindService(client3, client4, null, null, 0, mock(IBinder.class));
        bindService(client4, client3, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3, client4);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(client2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client3).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(client4, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client4).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client3).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(client4).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle_Branch() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        bindService(client2, app, null, null, 0, mock(IBinder.class));
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setForcedToImportant(client3, true);
        bindService(app, client3, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_Perceptible_Cycle_Branch() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        bindService(client2, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(client2);
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setForcedToImportant(client3, true);
        bindService(app, client3, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3);

        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_Perceptible_Cycle_2() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        bindService(client2, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(client2);
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        ProcessRecord client4 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setForcedToImportant(client4, true);
        bindService(app, client4, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3, client4);

        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Cycle_Branch_2() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, 0, mock(IBinder.class));
        bindService(client2, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(client2);
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setForcedToImportant(client3, true);
        bindService(app, client3, null, null, 0, mock(IBinder.class));
        ProcessRecord client4 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(client4.mServices, true, 0, true);
        bindService(app, client4, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3, client4);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Chain_BoundByFgService_Branch_3() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        setHomeProcess(client);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setForcedToImportant(client3, true);
        bindService(app, client3, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, client3, app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Provider() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(client, null, false);
        bindProvider(client2, cpr);
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, app);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Service_Provider_Cycle() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(client, null, false);
        bindProvider(client2, cpr);
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        bindService(client2, app, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_Chain_BoundByFgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ContentProviderRecord cpr2 = createContentProviderRecord(client, null, false);
        bindProvider(client2, cpr2);
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client, client2, app);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Provider_Chain_BoundByFgService_Cycle() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(client, cpr);
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ContentProviderRecord cpr2 = createContentProviderRecord(client, null, false);
        bindProvider(client2, cpr2);
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);
        final ContentProviderRecord cpr3 = createContentProviderRecord(client2, null, false);
        bindProvider(app, cpr3);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ScheduleLikeTop() {
        final ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ProcessRecord client1 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        bindService(app1, client1, null, null, Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE,
                mock(IBinder.class));
        bindService(app2, client2, null, null, Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE,
                mock(IBinder.class));
        mProcessStateController.setMaxAdj(client1, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasForegroundServices(client2.mServices, true, 0, true);

        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(client1, client2, app1, app2);

        assertProcStates(app1, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app1).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);

        bindService(app1, client1, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        bindService(app2, client2, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        updateOomAdj(client1, client2, app1, app2);

        assertProcStates(app1, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_TOP_APP);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        setWakefulness(PowerManagerInternal.WAKEFULNESS_ASLEEP);
        updateOomAdj(client1, client2, app1, app2);
        assertProcStates(app1, PROCESS_STATE_IMPORTANT_FOREGROUND, VISIBLE_APP_ADJ,
                SCHED_GROUP_TOP_APP);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);

        bindService(client2, app1, null, null, 0, mock(IBinder.class));
        bindService(app1, client2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(client2.mServices, false, 0, false);
        updateOomAdj(app1, client1, client2);
        assertProcStates(app1, PROCESS_STATE_IMPORTANT_FOREGROUND, VISIBLE_APP_ADJ
                        + (Flags.oomadjusterVisLaddering() && Flags.removeLruSpamPrevention()
                        ? 1 : 0), SCHED_GROUP_TOP_APP);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TreatLikeVisFGS() {
        final ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ProcessRecord client1 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client1, PERSISTENT_PROC_ADJ);
        mProcessStateController.setMaxAdj(client2, PERSISTENT_PROC_ADJ);

        final ServiceRecord s1 = bindService(app1, client1, null, null,
                Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE, mock(IBinder.class));
        final ServiceRecord s2 = bindService(app2, client2, null, null,
                Context.BIND_IMPORTANT, mock(IBinder.class));

        updateOomAdj(client1, client2, app1, app2);

        assertProcStates(app1, PROCESS_STATE_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_PERSISTENT, PERSISTENT_SERVICE_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        bindService(app2, client1, null, s2, Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE,
                mock(IBinder.class));
        updateOomAdj(app2);
        assertProcStates(app2, PROCESS_STATE_PERSISTENT, PERSISTENT_SERVICE_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        s1.getConnections().clear();
        s2.getConnections().clear();
        mProcessStateController.removeAllConnections(client1.mServices);
        mProcessStateController.removeAllConnections(client2.mServices);
        mProcessStateController.setMaxAdj(client1, UNKNOWN_ADJ);
        mProcessStateController.setMaxAdj(client2, UNKNOWN_ADJ);
        mProcessStateController.setHasForegroundServices(client1.mServices, true, 0, true);
        mProcessStateController.setHasOverlayUi(client2, true);

        bindService(app1, client1, null, s1, Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE,
                mock(IBinder.class));
        bindService(app2, client2, null, s2, Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE,
                mock(IBinder.class));

        updateOomAdj(client1, client2, app1, app2);

        // VISIBLE_APP_ADJ is the max oom-adj for BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE.
        assertProcStates(app1, PROCESS_STATE_FOREGROUND_SERVICE, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        mProcessStateController.setHasOverlayUi(client2, false);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(client2);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        updateOomAdj(client2, app2);
        assertProcStates(app2, PROCESS_STATE_BOUND_TOP, VISIBLE_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_BindNotPerceptibleFGS() {
        final ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord client1 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client1, PERSISTENT_PROC_ADJ);

        mProcessStateController.setHasForegroundServices(app1.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        bindService(app1, client1, null, null, Context.BIND_NOT_PERCEPTIBLE, mock(IBinder.class));

        updateOomAdj(client1, app1);

        assertProcStates(app1, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER | IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertThatProcess(app1).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_BindAlmostPerceptibleFGS() {
        final ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord client1 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client1, PERSISTENT_PROC_ADJ);

        mProcessStateController.setHasForegroundServices(app1.mServices, true, 0, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        bindService(app1, client1, null, null, Context.BIND_ALMOST_PERCEPTIBLE,
                mock(IBinder.class));

        updateOomAdj(client1, app1);

        assertProcStates(app1, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app1).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app1).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PendingFinishAttach() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setPendingFinishAttach(app, true);
        MockUtils.setHasForegroundActivities(app, false);

        mProcessStateController.setAttachingProcessStatesLSP(app);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, FOREGROUND_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopApp_PendingFinishAttach() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setPendingFinishAttach(app, true);
        MockUtils.setHasForegroundActivities(app, true);
        setTopProcess(app);

        mProcessStateController.setAttachingProcessStatesLSP(app);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ,
                SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_UidIdle_StopService() {
        final ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ProcessRecord client1 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP3_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        final UidRecord app1UidRecord = new UidRecord(MOCKAPP_UID, mService);
        final UidRecord app2UidRecord = new UidRecord(MOCKAPP2_UID, mService);
        final UidRecord app3UidRecord = new UidRecord(MOCKAPP5_UID, mService);
        final UidRecord clientUidRecord = new UidRecord(MOCKAPP3_UID, mService);
        app1.setUidRecord(app1UidRecord);
        app2.setUidRecord(app2UidRecord);
        app3.setUidRecord(app3UidRecord);
        client1.setUidRecord(clientUidRecord);
        client2.setUidRecord(clientUidRecord);

        mProcessStateController.setHasForegroundServices(client1.mServices, true, 0, true);
        mProcessStateController.setForcedToImportant(client2, true);
        setProcessesToLru(app1, app2, app3, client1, client2);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        final ComponentName cn1 = ComponentName.unflattenFromString(
                MOCKAPP_PACKAGENAME + "/.TestService");
        final ServiceRecord s1 = bindService(app1, client1, null, null, 0, mock(IBinder.class));
        setFieldValue(ServiceRecord.class, s1, "name", cn1);
        mProcessStateController.setStartRequested(s1, true);

        final ComponentName cn2 = ComponentName.unflattenFromString(
                MOCKAPP2_PACKAGENAME + "/.TestService");
        final ServiceRecord s2 = bindService(app2, client2, null, null, 0, mock(IBinder.class));
        setFieldValue(ServiceRecord.class, s2, "name", cn2);
        mProcessStateController.setStartRequested(s2, true);

        final ComponentName cn3 = ComponentName.unflattenFromString(
                MOCKAPP5_PACKAGENAME + "/.TestService");
        final ServiceRecord s3 = bindService(app3, client1, null, null, 0, mock(IBinder.class));
        setFieldValue(ServiceRecord.class, s3, "name", cn3);
        mProcessStateController.setStartRequested(s3, true);

        final ComponentName cn4 = ComponentName.unflattenFromString(
                MOCKAPP3_PACKAGENAME + "/.TestService");
        final ServiceRecord c2s = makeServiceRecord(client2);
        setFieldValue(ServiceRecord.class, c2s, "name", cn4);
        mProcessStateController.setStartRequested(c2s, true);

        try {
            mActiveUids.put(MOCKAPP_UID, app1UidRecord);
            mActiveUids.put(MOCKAPP2_UID, app2UidRecord);
            mActiveUids.put(MOCKAPP5_UID, app3UidRecord);
            mActiveUids.put(MOCKAPP3_UID, clientUidRecord);

            setServiceMap(s1, MOCKAPP_UID, cn1);
            setServiceMap(s2, MOCKAPP2_UID, cn2);
            setServiceMap(s3, MOCKAPP5_UID, cn3);
            setServiceMap(c2s, MOCKAPP3_UID, cn4);
            mProcessStateController.setUidIdle(app2UidRecord, false);
            updateOomAdj();

            assertProcStates(app1, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                    SCHED_GROUP_DEFAULT);
            assertThatProcess(app1)
                    .hasImplicitCpuTimeCapability()
                    .withReasons(IMPLICIT_CPU_TIME_REASON_TRANSMITTED)
                    .withoutReasons(IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
            assertProcStates(app3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                    SCHED_GROUP_DEFAULT);
            assertThatProcess(app3)
                    .hasImplicitCpuTimeCapability()
                    .withReasons(IMPLICIT_CPU_TIME_REASON_TRANSMITTED)
                    .withoutReasons(IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
            assertProcStates(client1, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                    SCHED_GROUP_DEFAULT);
            assertThatProcess(client1).hasImplicitCpuTimeCapability().withExactReasons(
                    IMPLICIT_CPU_TIME_REASON_OTHER);
            assertEquals(PROCESS_STATE_TRANSIENT_BACKGROUND, app2.getSetProcState());
            assertEquals(PROCESS_STATE_TRANSIENT_BACKGROUND, client2.getSetProcState());

            mProcessStateController.setHasForegroundServices(client1.mServices, false, 0, false);
            mProcessStateController.setForcedToImportant(client2, false);
            app1UidRecord.reset();
            app2UidRecord.reset();
            app3UidRecord.reset();
            clientUidRecord.reset();
            mProcessStateController.setUidIdle(app1UidRecord, true);
            mProcessStateController.setUidIdle(app2UidRecord, true);
            mProcessStateController.setUidIdle(app3UidRecord, true);
            mProcessStateController.setUidIdle(clientUidRecord, true);
            doReturn(ActivityManager.APP_START_MODE_DELAYED).when(mService)
                    .getAppStartModeLOSP(anyInt(), any(String.class), anyInt(),
                            anyInt(), anyBoolean(), anyBoolean(), anyBoolean());
            doNothing().when(mService.mServices)
                    .scheduleServiceTimeoutLocked(any(ProcessRecord.class));
            updateOomAdj(client1, client2, app1, app2, app3);

            assertEquals(PROCESS_STATE_CACHED_EMPTY, client1.getSetProcState());
            assertEquals(PROCESS_STATE_SERVICE, app1.getSetProcState());
            assertEquals(PROCESS_STATE_SERVICE, client2.getSetProcState());
        } finally {
            doCallRealMethod().when(mService)
                    .getAppStartModeLOSP(anyInt(), any(String.class), anyInt(),
                            anyInt(), anyBoolean(), anyBoolean(), anyBoolean());
            mService.mServices.mServiceMap.clear();
            mActiveUids.clear();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Unbound() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        mProcessStateController.setForcedToImportant(app, true);
        mProcessStateController.setHasForegroundServices(app2.mServices, true, 0, /* hasNoneType=*/
                true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, app2);

        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability();
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundFgService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        mProcessStateController.setForcedToImportant(app, true);
        mProcessStateController.setHasForegroundServices(app2.mServices, true, 0, /* hasNoneType=*/
                true);
        bindService(app, app2, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, app2);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundFgService_Cycle() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, app2, null, null, 0, mock(IBinder.class));
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app2, app3, null, null, 0, mock(IBinder.class));
        mProcessStateController.setHasForegroundServices(app3.mServices, true, 0, true);
        bindService(app3, app, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, app2, app3);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app3).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_OTHER);
        assertEquals("service", app.getAdjType());
        assertEquals("service", app2.getAdjType());
        assertEquals("fg-service", app3.getAdjType());
        assertEquals(false, app.isCached());
        assertEquals(false, app2.isCached());
        assertEquals(false, app3.isCached());
        assertEquals(false, app.isEmpty());
        assertEquals(false, app2.isEmpty());
        assertEquals(false, app3.isEmpty());
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app3).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundFgService_Cycle_Branch_2() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ServiceRecord s = bindService(app, app2, null, null, 0, mock(IBinder.class));
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app2, app3, null, null, 0, mock(IBinder.class));
        bindService(app3, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(app3);
        ProcessRecord app4 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setHasOverlayUi(app4, true);
        bindService(app, app4, null, s, 0, mock(IBinder.class));
        ProcessRecord app5 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(app5.mServices, true, 0, true);
        bindService(app, app5, null, s, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, app2, app3, app4, app5);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        final int app3selfReasons =
                Flags.prototypeAggressiveFreezing() ? 0 : IMPLICIT_CPU_TIME_REASON_OTHER;
        assertThatProcess(app3).hasImplicitCpuTimeCapability().withExactReasons(
                app3selfReasons | IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app4, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app4).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(app5, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app5).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app3).hasCapability(PROCESS_CAPABILITY_BFSL);
        // 4 is IMP_FG
        assertThatProcess(app5).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundFgService_Cycle_Branch_3() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ServiceRecord s = bindService(app, app2, null, null, 0, mock(IBinder.class));
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app2, app3, null, null, 0, mock(IBinder.class));
        bindService(app3, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(app3);
        ProcessRecord app4 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setHasOverlayUi(app4, true);
        bindService(app, app4, null, s, 0, mock(IBinder.class));
        ProcessRecord app5 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(app5.mServices, true, 0, true);
        bindService(app, app5, null, s, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app5, app4, app3, app2, app);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        final int app3selfReasons =
                Flags.prototypeAggressiveFreezing() ? 0 : IMPLICIT_CPU_TIME_REASON_OTHER;
        assertThatProcess(app3).hasImplicitCpuTimeCapability().withExactReasons(
                app3selfReasons | CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app4, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app4).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(app5, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app5).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);

        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app3).hasCapability(PROCESS_CAPABILITY_BFSL);
        // 4 is IMP_FG
        assertThatProcess(app5).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundFgService_Cycle_Branch_4() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ServiceRecord s = bindService(app, app2, null, null, 0, mock(IBinder.class));
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(app2, app3, null, null, 0, mock(IBinder.class));
        bindService(app3, app, null, null, 0, mock(IBinder.class));
        setHomeProcess(app3);
        ProcessRecord app4 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setHasOverlayUi(app4, true);
        bindService(app, app4, null, s, 0, mock(IBinder.class));
        ProcessRecord app5 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(app5.mServices, true, 0, true);
        bindService(app, app5, null, s, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app3, app4, app2, app, app5);

        assertProcStates(app, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app3, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        final int app3selfReasons =
                Flags.prototypeAggressiveFreezing() ? 0 : IMPLICIT_CPU_TIME_REASON_OTHER;
        assertThatProcess(app3).hasImplicitCpuTimeCapability().withExactReasons(
                app3selfReasons | IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app4, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app4).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(app5, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app5).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app3).hasCapability(PROCESS_CAPABILITY_BFSL);
        // 4 is IMP_FG
        assertThatProcess(app5).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BoundByPersService_Cycle_Branch_Capability() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        bindService(app, client, null, null, Context.BIND_INCLUDE_CAPABILITIES,
                mock(IBinder.class));
        ProcessRecord client2 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        bindService(client, client2, null, null, Context.BIND_INCLUDE_CAPABILITIES,
                mock(IBinder.class));
        bindService(client2, app, null, null, Context.BIND_INCLUDE_CAPABILITIES,
                mock(IBinder.class));
        ProcessRecord client3 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client3, PERSISTENT_PROC_ADJ);
        bindService(app, client3, null, null, Context.BIND_INCLUDE_CAPABILITIES,
                mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client, client2, client3);

        // The following two capabilities are additionally constrained by the proc state (at least
        // bfgs, or higher).
        int expected = PROCESS_CAPABILITY_ALL & ~PROCESS_CAPABILITY_BFSL &
                ~PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;

        assertEquals(expected, client.getSetCapability());
        assertEquals(expected, client2.getSetCapability());
        assertEquals(expected, app.getSetCapability());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Provider_Cycle_Branch_2() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ContentProviderRecord cpr = createContentProviderRecord(app, null, false);
        bindProvider(app2, cpr);
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        final ContentProviderRecord cpr2 = createContentProviderRecord(app2, null, false);
        bindProvider(app3, cpr2);
        final ContentProviderRecord cpr3 = createContentProviderRecord(app3, null, false);
        bindProvider(app, cpr3);
        setHomeProcess(app3);
        ProcessRecord app4 = makeDefaultProcessRecord(MOCKAPP4_PID, MOCKAPP4_UID,
                MOCKAPP4_PROCESSNAME, MOCKAPP4_PACKAGENAME, false);
        mProcessStateController.setHasOverlayUi(app4, true);
        bindProvider(app4, cpr);
        ProcessRecord app5 = makeDefaultProcessRecord(MOCKAPP5_PID, MOCKAPP5_UID,
                MOCKAPP5_PROCESSNAME, MOCKAPP5_PACKAGENAME, false);
        mProcessStateController.setHasForegroundServices(app5.mServices, true, 0, true);
        bindProvider(app5, cpr);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, app2, app3, app4, app5);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app2, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app2).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app3, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        final int app3selfReasons =
                Flags.prototypeAggressiveFreezing() ? 0 : IMPLICIT_CPU_TIME_REASON_OTHER;
        assertThatProcess(app3).hasImplicitCpuTimeCapability().withExactReasons(
                app3selfReasons | IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        assertProcStates(app4, PROCESS_STATE_IMPORTANT_FOREGROUND, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app4).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertProcStates(app5, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(app5).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app2).hasCapability(PROCESS_CAPABILITY_BFSL);
        assertThatProcess(app3).hasCapability(PROCESS_CAPABILITY_BFSL);
        // 4 is IMP_FG
        assertThatProcess(app5).hasCapability(PROCESS_CAPABILITY_BFSL);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_ServiceB() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        long now = SystemClock.uptimeMillis();
        ServiceRecord s = bindService(app, app2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);
        s = bindService(app2, app, null, null, 0, mock(IBinder.class));
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);
        ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        s = makeServiceRecord();
        mProcessStateController.setHostProcess(s, app3);
        setFieldValue(ServiceRecord.class, s, "connections",
                new ArrayMap<IBinder, ArrayList<ConnectionRecord>>());
        app3.mServices.startService(s);
        doCallRealMethod().when(s).getConnections();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mNumServiceProcs", 3);
        updateOomAdj(app3, app2, app);

        assertEquals(SERVICE_B_ADJ, app3.getSetAdj());
        assertEquals(SERVICE_ADJ, app2.getSetAdj());
        assertEquals(SERVICE_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Service_KeepWarmingList() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID_OTHER,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final int userOwner = 0;
        final int userOther = 1;

        final int cachedAdj1 = CACHED_APP_MIN_ADJ + CACHED_APP_IMPORTANCE_LEVELS;
        final int cachedAdj2 = cachedAdj1 + CACHED_APP_IMPORTANCE_LEVELS * 2;
        doReturn(userOwner).when(mService.mUserController).getCurrentUserId();

        final ArrayList<ProcessRecord> lru = mService.mProcessList.getLruProcessesLOSP();
        lru.clear();
        lru.add(app2);
        lru.add(app);

        final ComponentName cn = ComponentName.unflattenFromString(
                MOCKAPP_PACKAGENAME + "/.TestService");
        final ComponentName cn2 = ComponentName.unflattenFromString(
                MOCKAPP2_PACKAGENAME + "/.TestService");
        final long now = SystemClock.uptimeMillis();

        mService.mConstants.KEEP_WARMING_SERVICES.clear();
        final ServiceInfo si = mock(ServiceInfo.class);
        si.applicationInfo = mock(ApplicationInfo.class);
        ServiceRecord s = spy(new ServiceRecord(mService, cn, cn, null, 0, null,
                si, false, null));
        doReturn(new ArrayMap<IBinder, ArrayList<ConnectionRecord>>()).when(s).getConnections();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);

        app.mServices.startService(s);
        mProcessStateController.setHasShownUi(app, true);

        final ServiceInfo si2 = mock(ServiceInfo.class);
        si2.applicationInfo = mock(ApplicationInfo.class);
        si2.applicationInfo.uid = MOCKAPP2_UID_OTHER;
        ServiceRecord s2 = spy(new ServiceRecord(mService, cn2, cn2, null, 0, null,
                si2, false, null));
        doReturn(new ArrayMap<IBinder, ArrayList<ConnectionRecord>>()).when(s2).getConnections();
        mProcessStateController.setStartRequested(s2, true);
        mProcessStateController.setServiceLastActivityTime(s2,
                now - mOomConstants.mMaxServiceInactivity - 1);

        app2.mServices.startService(s2);
        mProcessStateController.setHasShownUi(app2, false);

        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj();

        assertProcStates(app, PROCESS_STATE_SERVICE, cachedAdj1,
                SCHED_GROUP_BACKGROUND, "cch-started-ui-services", true);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        assertProcStates(app2, PROCESS_STATE_SERVICE, cachedAdj2,
                SCHED_GROUP_BACKGROUND, "cch-started-services", true);
        assertThatProcess(app2).notHasImplicitCpuTimeCapability();

        MockUtils.setSetProcState(app, PROCESS_STATE_NONEXISTENT);
        MockUtils.setAdjType(app, null);
        MockUtils.setSetAdj(app, UNKNOWN_ADJ);
        mProcessStateController.setHasShownUi(app, false);
        updateOomAdj();

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "started-services", false);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        MockUtils.setSetProcState(app, PROCESS_STATE_NONEXISTENT);
        MockUtils.setAdjType(app, null);
        MockUtils.setSetAdj(app, UNKNOWN_ADJ);
        mProcessStateController.setServiceLastActivityTime(s,
                now - mOomConstants.mMaxServiceInactivity - 1);
        updateOomAdj();

        assertProcStates(app, PROCESS_STATE_SERVICE, cachedAdj1,
                SCHED_GROUP_BACKGROUND, "cch-started-services", true);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        app.mServices.stopService(s);
        MockUtils.setSetProcState(app, PROCESS_STATE_NONEXISTENT);
        MockUtils.setAdjType(app, null);
        MockUtils.setSetAdj(app, UNKNOWN_ADJ);
        mProcessStateController.setHasShownUi(app, true);
        mService.mConstants.KEEP_WARMING_SERVICES.add(cn);
        mService.mConstants.KEEP_WARMING_SERVICES.add(cn2);
        s = spy(new ServiceRecord(mService, cn, cn, null, 0, null,
                si, false, null));
        doReturn(new ArrayMap<IBinder, ArrayList<ConnectionRecord>>()).when(s).getConnections();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);

        app.mServices.startService(s);
        updateOomAdj();

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "started-services", false);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertProcStates(app2, PROCESS_STATE_SERVICE, cachedAdj1,
                SCHED_GROUP_BACKGROUND, "cch-started-services", true);
        assertThatProcess(app2).notHasImplicitCpuTimeCapability();

        MockUtils.setSetProcState(app, PROCESS_STATE_NONEXISTENT);
        MockUtils.setAdjType(app, null);
        MockUtils.setSetAdj(app, UNKNOWN_ADJ);
        mProcessStateController.setHasShownUi(app, false);
        mProcessStateController.setServiceLastActivityTime(s,
                now - mOomConstants.mMaxServiceInactivity - 1);
        updateOomAdj();

        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "started-services", false);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertProcStates(app2, PROCESS_STATE_SERVICE, cachedAdj1,
                SCHED_GROUP_BACKGROUND, "cch-started-services", true);
        assertThatProcess(app2).notHasImplicitCpuTimeCapability();

        doReturn(userOther).when(mService.mUserController).getCurrentUserId();
        mService.mOomAdjuster.prewarmServicesIfNecessary();

        updateOomAdj();
        assertProcStates(app, PROCESS_STATE_SERVICE, cachedAdj1,
                SCHED_GROUP_BACKGROUND, "cch-started-services", true);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        assertProcStates(app2, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "started-services", false);
        assertThatProcess(app2).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_AboveClient() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord service = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());

        // Simulate binding to a service in the same process using BIND_ABOVE_CLIENT and
        // verify that its OOM adjustment level is unaffected.
        bindService(service, app, null, null, Context.BIND_ABOVE_CLIENT, mock(IBinder.class));
        assertTrue(app.mServices.hasBindAboveClient());

        updateOomAdj(app);
        assertEquals(VISIBLE_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_AboveClient_SameProcess() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());

        // Simulate binding to a service in the same process using BIND_ABOVE_CLIENT and
        // verify that its OOM adjustment level is unaffected.
        bindService(app, app, null, null, Context.BIND_ABOVE_CLIENT, mock(IBinder.class));
        assertFalse(app.mServices.hasBindAboveClient());

        updateOomAdj(app);
        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Side_Cycle() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        long now = SystemClock.uptimeMillis();
        ServiceRecord s = bindService(app, app2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, now);
        s = bindService(app2, app3, null, null, 0, mock(IBinder.class));
        mProcessStateController.setServiceLastActivityTime(s, now);
        s = bindService(app3, app2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setServiceLastActivityTime(s, now);

        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mNumServiceProcs", 3);
        updateOomAdj(app, app2, app3);

        assertEquals(SERVICE_ADJ, app.getSetAdj());
        assertTrue(sFirstCachedAdj <= app2.getSetAdj());
        assertTrue(sFirstCachedAdj <= app3.getSetAdj());
        assertTrue(CACHED_APP_MAX_ADJ >= app2.getSetAdj());
        assertTrue(CACHED_APP_MAX_ADJ >= app3.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_AboveClient_NotStarted() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        assertEquals(FOREGROUND_APP_ADJ, app.getSetAdj());

        // Start binding to a service that isn't running yet.
        ServiceRecord sr = makeServiceRecord(app);
        mProcessStateController.setHostProcess(sr, null);
        bindService(null, app, null, sr, Context.BIND_ABOVE_CLIENT, mock(IBinder.class));

        // Since sr.app is null, this service cannot be in the same process as the
        // client so we expect the BIND_ABOVE_CLIENT adjustment to take effect.
        updateOomAdj(app);
        assertTrue(app.mServices.hasBindAboveClient());
        assertNotEquals(FOREGROUND_APP_ADJ, app.getSetAdj());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Isolated_stopService() {
        ProcessRecord app = makeSpiedProcessRecord(MOCKAPP_PID, MOCKAPP_ISOLATED_UID,
                MOCKAPP_ISOLATED_PROCESSNAME, MOCKAPP_PACKAGENAME, false);

        setProcessesToLru(app);
        ServiceRecord s = makeServiceRecord(app);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj();
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        app.mServices.stopService(s);
        updateOomAdj();
        // isolated process should be killed immediately after service stop.
        verify(app).killLocked("isolated not needed", ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_ISOLATED_NOT_NEEDED, true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoPending_Isolated_stopService() {
        ProcessRecord app = makeSpiedProcessRecord(MOCKAPP_PID, MOCKAPP_ISOLATED_UID,
                MOCKAPP_ISOLATED_PROCESSNAME, MOCKAPP_PACKAGENAME, false);

        ServiceRecord s = makeServiceRecord(app);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdjPending(app);
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        app.mServices.stopService(s);
        updateOomAdjPending(app);
        // isolated process should be killed immediately after service stop.
        verify(app).killLocked("isolated not needed", ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_ISOLATED_NOT_NEEDED, true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Isolated_stopServiceWithEntryPoint() {
        ProcessRecord app = makeSpiedProcessRecord(MOCKAPP_PID, MOCKAPP_ISOLATED_UID,
                MOCKAPP_ISOLATED_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setIsolatedEntryPoint(app, "test");

        setProcessesToLru(app);
        ServiceRecord s = makeServiceRecord(app);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj();
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        app.mServices.stopService(s);
        updateOomAdj();
        // isolated process with entry point should not be killed
        verify(app, never()).killLocked("isolated not needed", ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_ISOLATED_NOT_NEEDED, true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoPending_Isolated_stopServiceWithEntryPoint() {
        ProcessRecord app = makeSpiedProcessRecord(MOCKAPP_PID, MOCKAPP_ISOLATED_UID,
                MOCKAPP_ISOLATED_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setIsolatedEntryPoint(app, "test");

        ServiceRecord s = makeServiceRecord(app);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdjPending(app);
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        app.mServices.stopService(s);
        updateOomAdjPending(app);
        // isolated process with entry point should not be killed
        verify(app, never()).killLocked("isolated not needed", ApplicationExitInfo.REASON_OTHER,
                ApplicationExitInfo.SUBREASON_ISOLATED_NOT_NEEDED, true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_SdkSandbox_attributedClient() {
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ProcessRecord attributedClient = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, true);
        ProcessRecord sandboxService = spy(new ProcessRecordBuilder(MOCKAPP_PID,
                MOCKAPP_SDK_SANDBOX_UID, MOCKAPP_SDK_SANDBOX_PROCESSNAME, MOCKAPP_PACKAGENAME)
                .setSdkSandboxClientAppPackage(MOCKAPP3_PACKAGENAME)
                .build());

        setProcessesToLru(sandboxService, client, attributedClient);

        mProcessStateController.setMaxAdj(client, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasForegroundServices(attributedClient.mServices, true, 0, true);
        bindService(sandboxService, client, attributedClient, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj();
        assertProcStates(client, PROCESS_STATE_PERSISTENT, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(client).hasImplicitCpuTimeCapability();
        assertProcStates(attributedClient, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(attributedClient).hasImplicitCpuTimeCapability();
        assertProcStates(sandboxService, PROCESS_STATE_FOREGROUND_SERVICE, PERCEPTIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT);
        assertThatProcess(sandboxService).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testSetUidTempAllowlistState() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        setProcessesToLru(app, app2);

        // App1 binds to app2 and gets temp allowlisted.
        bindService(app2, app, null, null, 0, mock(IBinder.class));
        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP_UID, true);

        assertEquals(true, app.getUidRecord().isSetAllowListed());
        assertFreezeState(app, false);
        assertFreezeState(app2, false);
        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED);

        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP_UID, false);
        assertEquals(false, app.getUidRecord().isSetAllowListed());
        assertFreezeState(app, true);
        assertFreezeState(app2, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app2).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testSetUidTempAllowlistState_multipleAllowlistClients() {
        final ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        final ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        final ProcessRecord app3 = makeDefaultProcessRecord(MOCKAPP3_PID, MOCKAPP3_UID,
                MOCKAPP3_PROCESSNAME, MOCKAPP3_PACKAGENAME, false);
        setProcessesToLru(app, app2, app3);

        // App1 and app2 both bind to app3 and get temp allowlisted.
        bindService(app3, app, null, null, 0, mock(IBinder.class));
        bindService(app3, app2, null, null, 0, mock(IBinder.class));
        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP_UID, true);
        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP2_UID, true);

        assertEquals(true, app.getUidRecord().isSetAllowListed());
        assertEquals(true, app2.getUidRecord().isSetAllowListed());
        assertFreezeState(app, false);
        assertFreezeState(app2, false);
        assertFreezeState(app3, false);
        assertThatProcess(app).hasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability();
        assertThatProcess(app3).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED);

        // Remove app1 from allowlist.
        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP_UID, false);
        assertEquals(false, app.getUidRecord().isSetAllowListed());
        assertEquals(true, app2.getUidRecord().isSetAllowListed());
        assertFreezeState(app, true);
        assertFreezeState(app2, false);
        assertFreezeState(app3, false);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app2).hasCpuTimeCapability();
        assertThatProcess(app3).hasCpuTimeCapability().withExactReasons(
                CPU_TIME_REASON_TRANSMITTED);

        // Now remove app2 from allowlist.
        mProcessStateController.setUidTempAllowlistStateLSP(MOCKAPP2_UID, false);
        assertEquals(false, app.getUidRecord().isSetAllowListed());
        assertEquals(false, app2.getUidRecord().isSetAllowListed());
        assertFreezeState(app, true);
        assertFreezeState(app2, true);
        assertFreezeState(app3, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app2).notHasCpuTimeCapability();
        assertThatProcess(app3).notHasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_ClientlessService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        setProcessesToLru(app);
        ServiceRecord s = makeServiceRecord(app);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj();
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "started-services");
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        mProcessStateController.runFollowUpUpdate();

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_SERVICE, expectedAdj, SCHED_GROUP_BACKGROUND,
                "cch-started-services");
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
        // Follow up should not have been called again.
        verify(mUpdateHandler).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
    }

    /**
     * For Perceptible Tasks adjustment, this solely unit-tests OomAdjuster -> onOtherActivity()
     */
    @SuppressWarnings("GuardedBy")
    @Test
    @DesktopTest(cujs = {"b/429993976"})
    public void testPerceptibleAdjustment() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        long now = mInjector.getUptimeMillis();

        // GIVEN: perceptible adjustment is NOT enabled (perceptible stop time is not set)
        // EXPECT: zero adjustment
        // TLDR: App is not set as a perceptible task and hence no oom_adj boosting.
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.initialize(app, CACHED_APP_MIN_ADJ,
                false, false, PROCESS_STATE_CACHED_ACTIVITY,
                SCHED_GROUP_DEFAULT, PROCESS_STATE_IMPORTANT_FOREGROUND, true);
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.onOtherActivity(-1);
        assertEquals(CACHED_APP_MIN_ADJ, mService.mOomAdjuster.mTmpOomAdjWindowCalculator.getAdj());

        // GIVEN: perceptible adjustment is enabled (perceptible stop time is set) and
        //        elapsed time < PERCEPTIBLE_TASK_TIMEOUT
        // EXPECT: adjustment to PERCEPTIBLE_MEDIUM_APP_ADJ
        // TLDR: App is a perceptible task (e.g. opened from launcher) and has oom_adj boosting.
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.initialize(app, CACHED_APP_MIN_ADJ,
                false, false, PROCESS_STATE_CACHED_ACTIVITY,
                SCHED_GROUP_DEFAULT, PROCESS_STATE_IMPORTANT_FOREGROUND, true);
        mInjector.reset();
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.onOtherActivity(now);
        assertEquals(PERCEPTIBLE_MEDIUM_APP_ADJ,
                mService.mOomAdjuster.mTmpOomAdjWindowCalculator.getAdj());

        // GIVEN: perceptible adjustment is enabled (perceptible stop time is set) and
        //        elapsed time >  PERCEPTIBLE_TASK_TIMEOUT
        // EXPECT: adjustment to PREVIOUS_APP_ADJ
        // TLDR: App is a perceptible task (e.g. opened from launcher) and has oom_adj boosting, but
        //       time has elapsed and has dropped to a lower boosting of PREVIOUS_APP_ADJ
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.initialize(app, CACHED_APP_MIN_ADJ,
                false, false, PROCESS_STATE_CACHED_ACTIVITY,
                SCHED_GROUP_DEFAULT, PROCESS_STATE_IMPORTANT_FOREGROUND, true);
        mInjector.jumpUptimeAheadTo(OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 1000);
        mService.mOomAdjuster.mTmpOomAdjWindowCalculator.onOtherActivity(0);
        assertEquals(PREVIOUS_APP_ADJ, mService.mOomAdjuster.mTmpOomAdjWindowCalculator.getAdj());
    }

    /**
     * For Perceptible Tasks adjustment, this tests overall adjustment flow.
     */
    @SuppressWarnings("GuardedBy")
    @Test
    @DesktopTest(cujs = {"b/429993976"})
    public void testUpdateOomAdjPerceptible() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        // Set uptime to be at least the timeout time + buffer, so that we don't end up with
        // negative stopTime in our test input
        mInjector.jumpUptimeAheadTo(OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 60L * 1000L);
        long now = mInjector.getUptimeMillis();
        setHasActivity(app, true);

        // GIVEN: perceptible adjustment is is enabled
        // EXPECT: perceptible-act adjustment
        setActivityState(app, ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING, now);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_IMPORTANT_BACKGROUND, PERCEPTIBLE_MEDIUM_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "perceptible-act");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();

        // GIVEN: perceptible adjustment is is enabled and timeout has been reached
        // EXPECT: stale-perceptible-act adjustment
        setActivityState(app, ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING,
                now - OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_LAST_ACTIVITY, PREVIOUS_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "stale-perceptible-act");
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app).hasImplicitCpuTimeCapability();
        }
        assertThatProcess(app).notHasCpuTimeCapability();

        // GIVEN: perceptible adjustment is is disabled
        // EXPECT: no perceptible adjustment
        setActivityState(app, ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING, Long.MIN_VALUE);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_CACHED_ACTIVITY, CACHED_APP_MIN_ADJ,
                SCHED_GROUP_BACKGROUND, "cch-act");
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // GIVEN: perceptible app is in foreground
        // EXPECT: no perceptible adjustment
        setActivityState(app, ACTIVITY_STATE_FLAG_IS_VISIBLE, now);
        updateOomAdj(app);
        assertProcStates(app, PROCESS_STATE_TOP, VISIBLE_APP_ADJ,
                SCHED_GROUP_DEFAULT, "vis-activity");
        assertThatProcess(app).hasImplicitCpuTimeCapability();
        assertThatProcess(app).hasCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_Multiple_Provider_Retention() {
        ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setLastProviderTime(app1, SystemClock.uptimeMillis());
        mProcessStateController.setLastProviderTime(app2, SystemClock.uptimeMillis() + 2000);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setProcessesToLru(app1, app2);
        mProcessStateController.runFullUpdate(OOM_ADJ_REASON_NONE);

        assertProcStates(app1, PROCESS_STATE_LAST_ACTIVITY,
                PREVIOUS_APP_ADJ + (Flags.oomadjusterPrevLaddering() ? 1 : 0),
                SCHED_GROUP_BACKGROUND, "recent-provider");
        assertProcStates(app2, PROCESS_STATE_LAST_ACTIVITY, PREVIOUS_APP_ADJ,
                SCHED_GROUP_BACKGROUND, "recent-provider");
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(app1).notHasImplicitCpuTimeCapability();
            assertThatProcess(app2).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(app1).hasImplicitCpuTimeCapability();
            assertThatProcess(app2).hasImplicitCpuTimeCapability();
        }

        final ArgumentCaptor<Long> followUpTimeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mUpdateHandler, atLeastOnce()).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        mProcessStateController.runFollowUpUpdate();

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app1, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND,
                "cch-empty");
        assertThatProcess(app1).notHasImplicitCpuTimeCapability();

        verify(mUpdateHandler, atLeastOnce()).sendEmptyMessageAtTime(eq(FOLLOW_UP_UPDATE_MSG),
                followUpTimeCaptor.capture());
        mInjector.jumpUptimeAheadTo(followUpTimeCaptor.getValue());
        mProcessStateController.runFollowUpUpdate();
        assertProcStates(app2, PROCESS_STATE_CACHED_EMPTY, expectedAdj, SCHED_GROUP_BACKGROUND,
                "cch-empty");
        assertThatProcess(app2).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_FIX_APPLY_OOMADJ_ORDER)
    public void testUpdateOomAdj_ApplyOomAdjInCorrectOrder() {
        final int numberOfApps = 5;
        final ProcessRecord[] apps = new ProcessRecord[numberOfApps];
        for (int i = 0; i < numberOfApps; i++) {
            apps[i] = makeDefaultProcessRecord(MOCKAPP_PID + i, MOCKAPP_UID + i,
                    MOCKAPP_PROCESSNAME + i, MOCKAPP_PACKAGENAME + i, true);
        }
        updateOomAdj(apps);
        for (int i = 1; i < numberOfApps; i++) {
            final int pre = mInjector.mSetOomAdjAppliedAt.get(apps[i - 1].mPid);
            final int cur = mInjector.mSetOomAdjAppliedAt.get(apps[i].mPid);
            assertTrue("setOomAdj is called in wrong order", pre < cur);
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BindUiServiceFromClientService() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        ServiceRecord s = makeServiceRecord(client);
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setServiceLastActivityTime(s, SystemClock.uptimeMillis());
        bindService(app, client, null, null, 0, mock(IBinder.class));

        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client);
        assertProcStates(app, PROCESS_STATE_SERVICE, SERVICE_ADJ, SCHED_GROUP_BACKGROUND,
                "service");
        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoAll_BindUiServiceFromClientHome() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);

        setHomeProcess(client);
        bindService(app, client, null, null, 0, mock(IBinder.class));
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app, client);

        final int expectedAdj = sFirstCachedAdj;
        assertProcStates(app, PROCESS_STATE_HOME, expectedAdj, SCHED_GROUP_BACKGROUND,
                "cch-bound-ui-services");
        // CPU_TIME is not granted to the client and so cannot be propagated to the service.
        assertThatProcess(client).notHasCpuTimeCapability();
        assertThatProcess(app).notHasCpuTimeCapability();
        // Granting of IMPLICIT_CPU_TIME will depend on the freezer oomAdj cutoff and will be
        // propagated to the service from the client when available.
        if (Flags.prototypeAggressiveFreezing()) {
            assertThatProcess(client).notHasImplicitCpuTimeCapability();
            assertThatProcess(app).notHasImplicitCpuTimeCapability();
        } else {
            assertThatProcess(client).hasImplicitCpuTimeCapability();
            assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                    IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopApp_Unlocking() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setDeviceUnlocking(true);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        setDeviceUnlocking(false);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_TopApp_ExpandedNotificationShade() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setExpandedNotificationShade(true);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        setExpandedNotificationShade(false);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }
    //setVisibleDozeUiProcess

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_PersistentTopApp_VisibleDozeUi() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        setExpandedNotificationShade(true);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_DEFAULT);
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        setExpandedNotificationShade(false);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_TOP, FOREGROUND_APP_ADJ, SCHED_GROUP_TOP_APP);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_Persistent_TopUi_VisibleDozeUi() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(app, PERSISTENT_PROC_ADJ);
        mProcessStateController.setHasTopUi(app, true);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_DOZING);
        setVisibleDozeUiProcess(app);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_PERSISTENT, PERSISTENT_PROC_ADJ, SCHED_GROUP_DEFAULT);
        // Oom adj score below the freeze cutoff should always have the IMPLICIT_CPU_TIME.
        assertThatProcess(app).hasImplicitCpuTimeCapability();

        setVisibleDozeUiProcess(null);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE, PERSISTENT_PROC_ADJ,
                SCHED_GROUP_RESTRICTED);
        assertThatProcess(app).hasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_bindScheduleLikeTopApp_systemClient_hostGetsTopSchedGroup() {
        // When system client binds a service with BIND_SCHEDULE_LIKE_TOP_APP, the service should
        // will be prioritized as top app.
        ProcessRecord host = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        MockUtils.setCurrentSchedulingGroup(host, SCHED_GROUP_DEFAULT);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client, SYSTEM_ADJ);

        bindService(host, client, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        updateOomAdj(client);

        assertTrue(host.getScheduleLikeTopApp());
        assertEquals(SCHED_GROUP_TOP_APP, host.getSchedGroup());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_bindScheduleLikeTopApp_nonSystemClient_hostNotGetTopSchedGroup() {
        ProcessRecord host = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client, PERCEPTIBLE_RECENT_FOREGROUND_APP_ADJ);

        bindService(host, client, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        updateOomAdj(client);

        assertFalse(host.getScheduleLikeTopApp());
        assertNotEquals(SCHED_GROUP_TOP_APP, host.getSchedGroup());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_bindScheduleLikeTopApp_systemClient_hostPrivileged_notSkipConnectionCompute_hostGetsTopSchedGroup() {
        // The evaluation of connection with BIND_SCHEDULE_LIKE_TOP_APP will not be skipped even if
        // the host process is already marked as privileged.
        ProcessRecord host = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        mProcessStateController.setMaxAdj(host, PERSISTENT_SERVICE_ADJ);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client, SYSTEM_ADJ);

        bindService(host, client, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        updateOomAdj(client);

        assertTrue(host.getScheduleLikeTopApp());
        assertEquals(SCHED_GROUP_TOP_APP, host.getSchedGroup());
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_ENCAPSULATE_CUR_SCHED_GROUP)
    public void testUpdateOomAdj_encapsulateCurSchedGroup_callsOnSchedGroupChangedCallback() {
        ProcessRecord host = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, true);
        MockUtils.setCurrentSchedulingGroup(host, SCHED_GROUP_BACKGROUND);
        MockUtils.setSetSchedGroup(host, SCHED_GROUP_BACKGROUND);
        ProcessRecord client = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(client, SYSTEM_ADJ);

        bindService(host, client, null, null, Context.BIND_SCHEDULE_LIKE_TOP_APP,
                mock(IBinder.class));
        updateOomAdj(client);

        assertEquals(SCHED_GROUP_TOP_APP, host.getSchedGroup());
        verify(mCallback).onSchedGroupChanged(host, SCHED_GROUP_TOP_APP);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_repeatedFreeze() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // trigger an update that will freeze app.
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // trigger again
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testBatchSession() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        try (var unused = mProcessStateController.startBatchSession(OOM_ADJ_REASON_BACKUP)) {
            setBackupTarget(app);
            updateOomAdj(app);
            // While in the BatchSession the update should not have run.
            assertProcStates(app, PROCESS_STATE_NONEXISTENT, INVALID_ADJ, SCHED_GROUP_BACKGROUND);
        }
        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, BACKUP_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testBatchSession_nested() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);

        try (var unused = mProcessStateController.startBatchSession(OOM_ADJ_REASON_BACKUP)) {
            try (var unused2 = mProcessStateController.startBatchSession(OOM_ADJ_REASON_NONE)) {
                setBackupTarget(app);
                updateOomAdj(app);
            }
            // While in the BatchSession the update should not have run.
            assertProcStates(app, PROCESS_STATE_NONEXISTENT, INVALID_ADJ,
                    SCHED_GROUP_BACKGROUND);
        }
        assertProcStates(app, PROCESS_STATE_TRANSIENT_BACKGROUND, BACKUP_APP_ADJ,
                SCHED_GROUP_BACKGROUND);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_repeatedFreeze_notPendingFreeze() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // trigger an update that will freeze app.
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // Move app from pending freeze to frozen
        app.mOptRecord.setPendingFreeze(false);
        app.mOptRecord.setFrozen(true);

        // trigger again
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_addToAllowList() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);

        // trigger an update that will freeze app.
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        // add to the allow list
        final UidRecordInternal uidRec = app.getUidRecord();
        mProcessStateController.setUidCurAllowListed(uidRec, true);

        // trigger again
        updateOomAdj(app);

        assertFreezeState(app, false);
        assertThatProcess(app).hasCpuTimeCapability().withExactReasons(CPU_TIME_REASON_ALLOW_LIST);

        // remove from the allow list
        mProcessStateController.setUidCurAllowListed(uidRec, false);

        // trigger again
        updateOomAdj(app);

        assertFreezeState(app, true);
        assertThatProcess(app).notHasCpuTimeCapability();
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUpdateOomAdj_DoOne_ZramWrittenBack() {
        final int TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK = 249;
        mService.mOomAdjuster.configureAdjForZramWriteback(TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK);
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        MockUtils.setCurAdj(app, CACHED_APP_MIN_ADJ);
        MockUtils.setCurRawAdj(app, CACHED_APP_MIN_ADJ);
        MockUtils.setSetAdj(app, CACHED_APP_MIN_ADJ);

        mProcessStateController.setIsZramWrittenBack(app, true);

        assertEquals(TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK, mInjector.mLastSetOomAdj.get(app.getPid()));
        assertEquals(TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK, app.getSetAdj());

        assertTrue(mInjector.mLastSetForLmkdOnly.get(app.getPid()));
        verify(mCallback)
                .onOomAdjustChanged(eq(CACHED_APP_MIN_ADJ), eq(TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK),
                        eq(app));

        mProcessStateController.setIsZramWrittenBack(app, false);

        assertEquals(CACHED_APP_MIN_ADJ, mInjector.mLastSetOomAdj.get(app.getPid()));
        assertEquals(CACHED_APP_MIN_ADJ, app.getSetAdj());
        assertFalse(mInjector.mLastSetForLmkdOnly.get(app.getPid()));
        verify(mCallback)
                .onOomAdjustChanged(eq(TEST_OOM_ADJ_FOR_ZRAM_WRITEBACK), eq(CACHED_APP_MIN_ADJ),
                        eq(app));
    }

    @Test
    public void testUpdateOomAdj_TopOrBetter_GrantsCpuCapabilityWithReason() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);

        updateOomAdj(app);

        assertThatProcess(app).hasCpuTimeCapability().withExactReasons(CPU_TIME_REASON_OTHER);
    }

    @Test
    @DisableFlags(Flags.FLAG_EXPLICIT_CPU_CAPABILITY_FOR_TOP_PROCESSES)
    public void testUpdateOomAdj_TopOrBetter_HasImplicitCpuTimeWithReason() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        setTopProcessState(PROCESS_STATE_TOP);
        setTopProcess(app);

        updateOomAdj(app);

        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
    }

    @Test
    @EnableFlags(Flags.FLAG_EXPLICIT_CPU_CAPABILITY_FOR_TOP_PROCESSES)
    public void testUpdateOomAdj_ScoreLessThanFreezerCutOff_HasImplicitCpuTime() {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID,
                MOCKAPP_PROCESSNAME, MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setMaxAdj(app, PERCEPTIBLE_APP_ADJ);

        updateOomAdj(app);

        assertThatProcess(app).hasImplicitCpuTimeCapability().withExactReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER);
    }

    private ProcessRecord makeDefaultProcessRecord(int pid, int uid, String processName,
            String packageName, boolean hasShownUi) {
        final ProcessRecord proc = new ProcessRecordBuilder(pid, uid, processName,
                packageName).setHasShownUi(hasShownUi).build();
        updateProcessLru(proc);
        return proc;
    }

    private ProcessRecord makeSpiedProcessRecord(int pid, int uid, String processName,
            String packageName, boolean hasShownUi) {
        final ProcessRecord proc = spy(new ProcessRecordBuilder(pid, uid, processName,
                packageName).setHasShownUi(hasShownUi).build());
        final WindowProcessController wpc = proc.getWindowProcessController();
        // Need to overwrite the WindowProcessController.mOwner with the new spy object
        setFieldValue(WindowProcessController.class, wpc, "mOwner", proc);
        updateProcessLru(proc);
        return proc;
    }

    private ServiceRecord makeServiceRecord() {
        final ServiceRecord record = mock(ServiceRecord.class);
        // Don't mock getter/setter methods at ServiceRecordInternal.
        MockUtils.passThroughServiceRecordInternal(record);
        doCallRealMethod().when(record).isStartRequested();
        doCallRealMethod().when(record).isForeground();
        doCallRealMethod().when(record).isKeepWarming();
        doCallRealMethod().when(record).updateKeepWarmLocked();
        doCallRealMethod().when(record).getLastActivity();
        doCallRealMethod().when(record).getForegroundServiceType();
        doCallRealMethod().when(record).getHostProcess();
        doCallRealMethod().when(record).getHostProcessInternal();
        doCallRealMethod().when(record).getIsolationHostProcess();
        doCallRealMethod().when(record).getLastTopAlmostPerceptibleBindRequestUptimeMs();

        setFieldValue(ServiceRecord.class, record, "connections",
                new ArrayMap<IBinder, ArrayList<ConnectionRecord>>());
        doCallRealMethod().when(record).getConnectionsSize();
        doCallRealMethod().when(record).getConnectionAt(any(int.class));
        doCallRealMethod().when(record).getConnections();
        return record;
    }

    private ServiceRecord makeServiceRecord(ProcessRecord app) {
        final ServiceRecord record = makeServiceRecord();
        mProcessStateController.setHostProcess(record, app);
        setFieldValue(ServiceRecord.class, record, "packageName", app.info.packageName);
        app.mServices.startService(record);
        record.appInfo = app.info;
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.applicationInfo = app.info;
        setFieldValue(ServiceRecord.class, record, "serviceInfo", serviceInfo);
        setFieldValue(ServiceRecord.class, record, "bindings", new ArrayMap<>());
        setFieldValue(ServiceRecord.class, record, "pendingStarts", new ArrayList<>());
        setFieldValue(ServiceRecordInternal.class, record, "isSdkSandbox", app.isSdkSandbox);
        return record;
    }

    private ServiceRecord makeShortFgsServiceRecord(long startTimeMs) {
        ServiceRecord s = spy(ServiceRecord.newEmptyInstanceForTest(mService));
        s.appInfo = new ApplicationInfo();
        mProcessStateController.setStartRequested(s, true);
        mProcessStateController.setIsForegroundService(s, true);
        mProcessStateController.setForegroundServiceType(s, FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
        s.setShortFgsInfo(startTimeMs);
        return s;
    }


    private void setServiceMap(ServiceRecord s, int uid, ComponentName cn) {
        ActiveServices.ServiceMap serviceMap = mService.mServices.mServiceMap.get(
                UserHandle.getUserId(uid));
        if (serviceMap == null) {
            serviceMap = mock(ActiveServices.ServiceMap.class);
            setFieldValue(ActiveServices.ServiceMap.class, serviceMap, "mServicesByInstanceName",
                    new ArrayMap<>());
            setFieldValue(ActiveServices.ServiceMap.class, serviceMap, "mActiveForegroundApps",
                    new ArrayMap<>());
            setFieldValue(ActiveServices.ServiceMap.class, serviceMap, "mServicesByIntent",
                    new ArrayMap<>());
            setFieldValue(ActiveServices.ServiceMap.class, serviceMap, "mDelayedStartList",
                    new ArrayList<>());
            mService.mServices.mServiceMap.put(UserHandle.getUserId(uid), serviceMap);
        }
        serviceMap.mServicesByInstanceName.put(cn, s);
    }

    private ServiceRecord bindService(ProcessRecord service, ProcessRecord client,
            ProcessRecord attributedClient, ServiceRecord record, long bindFlags, IBinder binder) {
        if (record == null) {
            record = makeServiceRecord(service);
        }
        AppBindRecord binding = new AppBindRecord(record, null, client, attributedClient);
        ConnectionRecord cr = spy(new ConnectionRecord(binding,
                mock(ActivityServiceConnectionsHolder.class),
                mock(IServiceConnection.class), bindFlags,
                0, null, client.uid, client.processName, client.info.packageName, null));
        doCallRealMethod().when(record).addConnection(any(IBinder.class),
                any(ConnectionRecord.class));
        record.addConnection(binder, cr);
        mProcessStateController.addConnection(client.mServices, cr);
        binding.connections.add(cr);
        return record;
    }

    private void setTopProcessState(int procState) {
        mActivityStateAsyncUpdater.setTopProcessStateAsync(procState);
        flushActivityStateHandler();
    }

    private void setDeviceUnlocking(boolean unlocking) {
        mActivityStateAsyncUpdater.setDeviceUnlocking(unlocking);
    }

    private void setExpandedNotificationShade(boolean expandedShade) {
        mActivityStateAsyncUpdater.setExpandedNotificationShadeAsync(expandedShade);
        flushActivityStateHandler();
    }

    private void setTopProcess(@Nullable ProcessRecord proc) {
        mActivityStateAsyncUpdater.setTopProcessAsync(proc, false, false);
        flushActivityStateHandler();
    }

    private void setPreviousProcess(@Nullable ProcessRecord proc) {
        mActivityStateAsyncUpdater.setPreviousProcessAsync(proc);
        flushActivityStateHandler();
    }

    private void setHomeProcess(@Nullable ProcessRecord proc) {
        mActivityStateAsyncUpdater.setHomeProcessAsync(proc);
        flushActivityStateHandler();
    }

    private void setHeavyWeightProcess(@Nullable ProcessRecord proc) {
        mActivityStateAsyncUpdater.setHeavyWeightProcessAsync(proc);
        flushActivityStateHandler();
    }

    private void setVisibleDozeUiProcess(@Nullable ProcessRecord proc) {
        mActivityStateAsyncUpdater.setVisibleDozeUiProcessAsync(proc);
        flushActivityStateHandler();
    }

    private void setWakefulness(int state) {
        mProcessStateController.setWakefulness(state);
    }

    @SuppressWarnings("GuardedBy")
    private void setBackupTarget(ProcessRecord app) {
        mProcessStateController.setBackupTarget(app, app.userId);
    }

    @SuppressWarnings("GuardedBy")
    private void stopBackupTarget(int userId) {
        mProcessStateController.stopBackupTarget(userId);
    }

    private void setHasActivity(@NonNull ProcessRecord proc, boolean hasActivity) {
        mActivityStateAsyncUpdater.setHasActivityAsync(proc, hasActivity);
        flushActivityStateHandler();
    }

    private void setActivityStateFlags(@NonNull ProcessRecord proc, int flags) {
        mActivityStateAsyncUpdater.setActivityStateAsync(proc, flags, Long.MIN_VALUE);
        flushActivityStateHandler();
    }

    private void setActivityState(@NonNull ProcessRecord proc, int flags,
            long perceptibleStopTimeMs) {
        mActivityStateAsyncUpdater.setActivityStateAsync(proc, flags, perceptibleStopTimeMs);
        flushActivityStateHandler();
    }

    private void setHasRecentTasks(@NonNull ProcessRecord proc, boolean hasRecentTasks) {
        mActivityStateAsyncUpdater.setHasRecentTasksAsync(proc, hasRecentTasks);
        flushActivityStateHandler();
    }

    @SuppressWarnings("GuardedBy")
    private void setIsReceivingBroadcast(ProcessRecord app, boolean isReceivingBroadcast,
            @SchedGroup int schedGroup) {
        if (isReceivingBroadcast) {
            mProcessStateController.noteBroadcastDeliveryStarted(app, schedGroup);
        } else {
            mProcessStateController.noteBroadcastDeliveryEnded(app);
        }
    }

    private ContentProviderRecord createContentProviderRecord(ProcessRecord publisher, String name,
            boolean hasExternalProviders) {
        ContentProviderRecord record = mock(ContentProviderRecord.class);
        mProcessStateController.addPublishedProvider(publisher, name, record);
        record.mProc = publisher;
        setFieldValue(ContentProviderRecord.class, record, "mConnections",
                new ArrayList<ContentProviderConnection>());
        doCallRealMethod().when(record).getHostProcess();
        doCallRealMethod().when(record).numberOfConnections();
        doCallRealMethod().when(record).getConnectionsAt(any(int.class));
        doReturn(hasExternalProviders).when(record).getHasExternalProcessHandles();
        return record;
    }

    private ContentProviderConnection bindProvider(ProcessRecord client,
            ContentProviderRecord record) {
        ContentProviderConnection conn = spy(new ContentProviderConnection(record, client,
                client.info.packageName, UserHandle.getUserId(client.uid)));
        record.mConnections.add(conn);
        mProcessStateController.addProviderConnection(client, conn);
        return conn;
    }

    private void unbindProvider(ProcessRecord client, ContentProviderRecord record,
            ContentProviderConnection conn) {
        record.mConnections.remove(conn);
        mProcessStateController.removeProviderConnection(client, conn);
    }

    @SuppressWarnings("GuardedBy")
    private void assertProcStates(ProcessRecord app, int expectedProcState,
            @OomAdjust int expectedAdj, @SchedGroup int expectedSchedGroup) {
        final ProcessRecordInternal state = app;
        final int pid = app.getPid();
        assertEquals(expectedProcState, state.getSetProcState());
        assertEquals(expectedAdj, state.getSetAdj());
        assertEquals(expectedAdj, mInjector.mLastSetOomAdj.get(pid, INVALID_ADJ));
        assertEquals(expectedSchedGroup, state.getSetSchedGroup());

        // Below BFGS should never have BFSL.
        if (expectedProcState > PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            assertThatProcess(app).notHasCapability(PROCESS_CAPABILITY_BFSL);
        }
        // Above FGS should always have BFSL.
        if (expectedProcState < PROCESS_STATE_FOREGROUND_SERVICE) {
            assertThatProcess(app).hasCapability(PROCESS_CAPABILITY_BFSL);
        }
    }

    @SuppressWarnings("GuardedBy")
    private void assertProcStates(ProcessRecord app, int expectedProcState,
            @OomAdjust int expectedAdj, @SchedGroup int expectedSchedGroup,
            String expectedAdjType) {
        assertProcStates(app, expectedProcState, expectedAdj, expectedSchedGroup);
        final ProcessRecordInternal state = app;
        assertEquals(expectedAdjType, state.getAdjType());
    }

    @SuppressWarnings("GuardedBy")
    private void assertProcStates(ProcessRecord app, int expectedProcState, int expectedAdj,
            @SchedGroup int expectedSchedGroup, String expectedAdjType, boolean expectedCached) {
        assertProcStates(app, expectedProcState, expectedAdj, expectedSchedGroup, expectedAdjType);
        final ProcessRecordInternal state = app;
        assertEquals(expectedCached, state.isCached());
    }

    @SuppressWarnings("GuardedBy")
    private void assertFreezeState(ProcessRecord app, boolean expectedFreezeState) {
        boolean actualFreezeState = mTestCachedAppOptimizer.mLastSetFreezeState.get(app.getPid(),
                false);
        assertEquals("Unexcepted freeze state for " + app.processName, expectedFreezeState,
                actualFreezeState);
    }

    private void flushActivityStateHandler() {
        CountDownLatch latch = new CountDownLatch(1);
        mActivityStateHandler.post(() -> {
            latch.countDown();
        });
        try {
            assertTrue("Timed-out waiting for flushActivityStateHandler to complete",
                    latch.await(HANDLER_THREAD_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            fail("Unexpected exception in flushActivityStateHandler: " + e.toString());
        }
    }

    private class ProcessRecordBuilder {
        @SuppressWarnings("UnusedVariable")
        int mPid;
        int mUid;
        String mProcessName;
        String mPackageName;
        long mVersionCode = 12345;
        int mTargetSdkVersion = Build.VERSION_CODES.CUR_DEVELOPMENT;
        long mLastActivityTime;
        long mLastPssTime;
        long mNextPssTime;
        long mLastPss = 12345;
        @OomAdjust
        int mMaxAdj = UNKNOWN_ADJ;
        @OomAdjust
        int mSetRawAdj = INVALID_ADJ;
        @OomAdjust
        int mCurAdj = INVALID_ADJ;
        @OomAdjust
        int mSetAdj = INVALID_ADJ;
        @SchedGroup int mCurSchedGroup = SCHED_GROUP_BACKGROUND;
        @SchedGroup int mSetSchedGroup = SCHED_GROUP_BACKGROUND;
        int mCurProcState = PROCESS_STATE_NONEXISTENT;
        int mRepProcState = PROCESS_STATE_NONEXISTENT;
        int mCurRawProcState = PROCESS_STATE_NONEXISTENT;
        int mSetProcState = PROCESS_STATE_NONEXISTENT;
        int mConnectionGroup = 0;
        int mConnectionImportance = 0;
        boolean mServiceb = false;
        boolean mHasClientActivities = false;
        boolean mHasForegroundServices = false;
        int mFgServiceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
        boolean mHasForegroundActivities = false;
        boolean mRepForegroundActivities = false;
        boolean mSystemNoUi = false;
        boolean mHasShownUi = false;
        boolean mHasTopUi = false;
        boolean mHasOverlayUi = false;
        boolean mRunningRemoteAnimation = false;
        boolean mHasAboveClient = false;
        boolean mTreatLikeActivity = false;
        boolean mKilledByAm = false;
        boolean mForcedToImportant;
        long mLastProviderTime = Long.MIN_VALUE;
        long mLastTopTime = Long.MIN_VALUE;
        int mNumOfExecutingServices = 0;
        String mIsolatedEntryPoint = null;
        boolean mExecServicesFg = false;
        String mSdkSandboxClientAppPackage = null;

        ProcessRecordBuilder(int pid, int uid, String processName, String packageName) {
            mPid = pid;
            mUid = uid;
            mProcessName = processName;
            mPackageName = packageName;

            long now = SystemClock.uptimeMillis();
            mLastActivityTime = now;
            mLastPssTime = now;
            mNextPssTime = now;
        }

        ProcessRecordBuilder setHasShownUi(boolean hasShownUi) {
            mHasShownUi = hasShownUi;
            return this;
        }

        ProcessRecordBuilder setSdkSandboxClientAppPackage(String sdkSandboxClientAppPackage) {
            mSdkSandboxClientAppPackage = sdkSandboxClientAppPackage;
            return this;
        }

        @SuppressWarnings("GuardedBy")
        public ProcessRecord build() {
            ApplicationInfo ai = spy(new ApplicationInfo());
            ai.uid = mUid;
            ai.packageName = mPackageName;
            ai.longVersionCode = mVersionCode;
            ai.targetSdkVersion = mTargetSdkVersion;
            doCallRealMethod().when(mService).getPackageManagerInternal();
            doReturn(null).when(mPackageManagerInternal).getApplicationInfo(
                    eq(mSdkSandboxClientAppPackage), anyLong(), anyInt(), anyInt());
            ProcessRecord app = new ProcessRecord(mService, ai, mProcessName, mUid,
                    mSdkSandboxClientAppPackage, -1, null);
            app.setPid(mPid);
            final ProcessRecordInternal state = app;
            final ProcessServiceRecord services = app.mServices;
            final ProcessProfileRecord profile = app.mProfile;
            final ProcessProviderRecord providers = app.mProviders;
            app.makeActive(mock(ApplicationThreadDeferred.class), mService.mProcessStats);
            mProcessStateController.setLastActivityTime(app, mLastActivityTime);
            mProcessStateController.setKilledByAm(app, mKilledByAm);
            mProcessStateController.setIsolatedEntryPoint(app, mIsolatedEntryPoint);
            final WindowProcessController wpc = spy(app.getWindowProcessController());
            setFieldValue(ProcessRecord.class, app, "mWindowProcessController", wpc);
            doReturn(Long.MIN_VALUE)
                .when(wpc)
                .getPerceptibleTaskStoppedTimeMillis();
            profile.setLastPssTime(mLastPssTime);
            profile.setNextPssTime(mNextPssTime);
            profile.setLastPss(mLastPss);
            mProcessStateController.setMaxAdj(state, mMaxAdj);
            MockUtils.setSetRawAdj(state, mSetRawAdj);
            MockUtils.setCurAdj(state, mCurAdj);
            MockUtils.setSetAdj(state, mSetAdj);
            MockUtils.setCurrentSchedulingGroup(state, mCurSchedGroup);
            MockUtils.setSetSchedGroup(state, mSetSchedGroup);
            MockUtils.setCurProcState(state, mCurProcState);
            MockUtils.setReportedProcState(state, mRepProcState);
            MockUtils.setCurRawProcState(state, mCurRawProcState);
            MockUtils.setSetProcState(state, mSetProcState);
            MockUtils.setServiceB(state, mServiceb);
            MockUtils.setRepForegroundActivities(state, mRepForegroundActivities);
            MockUtils.setHasForegroundActivities(state, mHasForegroundActivities);
            MockUtils.setSystemNoUi(state, mSystemNoUi);
            MockUtils.setHasShownUi(state, mHasShownUi);
            mProcessStateController.setHasTopUi(state, mHasTopUi);
            mProcessStateController.setRunningRemoteAnimation(state, mRunningRemoteAnimation);
            mProcessStateController.setHasOverlayUi(state, mHasOverlayUi);
            MockUtils.setLastTopTime(state, mLastTopTime);
            mProcessStateController.setForcedToImportant(state, mForcedToImportant);
            mProcessStateController.setConnectionGroup(services, mConnectionGroup);
            mProcessStateController.setConnectionImportance(services, mConnectionImportance);
            mProcessStateController.setHasClientActivities(services, mHasClientActivities);
            mProcessStateController.setHasForegroundServices(services, mHasForegroundServices,
                    mFgServiceTypes, /* hasNoneType=*/false);
            mProcessStateController.setTreatLikeActivity(services, mTreatLikeActivity);
            mProcessStateController.setExecServicesFg(services, mExecServicesFg);
            for (int i = 0; i < mNumOfExecutingServices; i++) {
                mProcessStateController.startExecutingService(services, makeServiceRecord());
            }
            mProcessStateController.setLastProviderTime(app, mLastProviderTime);

            UidRecord uidRec = (UidRecord) mActiveUids.get(mUid);
            if (uidRec == null) {
                uidRec = new UidRecord(mUid, mService);
                mActiveUids.put(mUid, uidRec);
            }
            uidRec.addProcess(app);
            app.setUidRecord(uidRec);
            return app;
        }
    }

    private static final class TestProcessDependencies
            implements CachedAppOptimizer.ProcessDependencies {
        @Override
        public long[] getRss(int pid) {
            return new long[]{/*totalRSS*/ 0, /*fileRSS*/ 0, /*anonRSS*/ 0, /*swap*/ 0};
        }

        @Override
        public void performCompaction(@CachedAppOptimizer.CompactProfile int action, int pid)
                throws IOException {}

        @Override
        public void performMemcgCompaction(
                @CachedAppOptimizer.CompactProfile int action, int uid, int pid
        )
                throws IOException {}

        @Override
        public void performNativeCompaction(@CachedAppOptimizer.CompactProfile int action, int pid)
                throws IOException {}
    }

    private static class TestCachedAppOptimizer extends CachedAppOptimizer {
        private AssertionError mAssertionError = null;
        private SparseBooleanArray mLastSetFreezeState = new SparseBooleanArray();

        TestCachedAppOptimizer(ActivityManagerService ams) {
            super(ams, null, new TestProcessDependencies());
            mFreezerDebounceTimeout = 0;
        }

        @Override
        public boolean useFreezer() {
            return true;
        }

        @Override
        public long getFreezerDebounceTimeout() {
            return mFreezerDebounceTimeout;
        }

        @Override
        public void freezeAppAsyncLSP(ProcessRecord app) {
            try {
                // This try-catch and throw later is a workaround for b/437137965.
                // TODO: b/437137965 - When mid-update exceptions are no longer caught, assert here.
                assertFalse("Should not try to freeze an already frozen process.",
                        app.mOptRecord.isFrozen());
                assertFalse("Should not try to freeze a process pending freeze",
                        app.mOptRecord.isPendingFreeze());
            } catch (AssertionError ae) {
                if (mAssertionError == null) {
                    // Just capture the first assert;
                    mAssertionError = ae;
                }
            }
            mLastSetFreezeState.put(app.getPid(), true);
            app.mOptRecord.setPendingFreeze(true);
        }

        @Override
        public void unfreezeAppLSP(ProcessRecord app, @UnfreezeReason int reason) {
            mLastSetFreezeState.put(app.getPid(), false);
            app.mOptRecord.setPendingFreeze(false);
            app.mOptRecord.setFrozen(false);
        }

        public void throwFailure() {
            if (mAssertionError == null) return;
            throw mAssertionError;
        }
    }

    static class OomAdjusterInjector extends OomAdjuster.Injector {
        // Jump ahead in time by this offset amount.
        long mTimeOffsetMillis = 0;
        private SparseIntArray mLastSetOomAdj = new SparseIntArray();
        private SparseBooleanArray mLastSetForLmkdOnly = new SparseBooleanArray();

        // A sequence number that increases every time setOomAdj is called
        int mLastAppliedAt = 0;
        // Holds the last sequence number setOomAdj is called for a pid
        private SparseIntArray mSetOomAdjAppliedAt = new SparseIntArray();

        void reset() {
            mTimeOffsetMillis = 0;
            mLastSetOomAdj.clear();
            mLastAppliedAt = 0;
            mSetOomAdjAppliedAt.clear();
            mLastSetForLmkdOnly.clear();
        }

        void jumpUptimeAheadTo(long uptimeMillis) {
            final long jumpMs = uptimeMillis - getUptimeMillis();
            if (jumpMs <= 0) return;
            mTimeOffsetMillis += jumpMs;
        }

        @Override
        public long getUptimeMillis() {
            return SystemClock.uptimeMillis() + mTimeOffsetMillis;
        }

        @Override
        public long getElapsedRealtimeMillis() {
            return SystemClock.elapsedRealtime() + mTimeOffsetMillis;
        }

        @Override
        public void setThreadPriority(int tid, int priority) {
            // do nothing
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_TopActivity() {
        testInitialOomScore(HOSTING_TYPE_TOP_ACTIVITY, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_NextTopActivity() {
        testInitialOomScore(HOSTING_TYPE_NEXT_TOP_ACTIVITY, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_Activity() {
        testInitialOomScore(HOSTING_TYPE_ACTIVITY, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_NextActivity() {
        testInitialOomScore(HOSTING_TYPE_NEXT_ACTIVITY, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ,
            Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ_FOR_TYPE_BROADCAST})
    public void testSetAttachingProcessStates_InitialOomScore_Broadcast() {
        testInitialOomScore(HOSTING_TYPE_BROADCAST, PERCEPTIBLE_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_ContentProvider() {
        testInitialOomScore(HOSTING_TYPE_CONTENT_PROVIDER, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_Backup() {
        testInitialOomScore(HOSTING_TYPE_BACKUP, BACKUP_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_StartedService() {
        testInitialOomScore(HOSTING_TYPE_STARTED_SERVICE, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_BoundService() {
        testInitialOomScore(HOSTING_TYPE_BOUND_SERVICE, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ,
            Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ_FOR_TYPE_ADDED_APPLICATION})
    public void testSetAttachingProcessStates_InitialOomScore_AddedApplication() {
        testInitialOomScore(HOSTING_TYPE_ADDED_APPLICATION, PREVIOUS_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ,
            Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ_FOR_TYPE_LINK_FAILED})
    public void testSetAttachingProcessStates_InitialOomScore_LinkFail() {
        testInitialOomScore(HOSTING_TYPE_LINK_FAIL, CACHED_APP_MIN_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags({Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ,
            Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ_FOR_TYPE_ON_HOLD})
    public void testSetAttachingProcessStates_InitialOomScore_OnHold() {
        testInitialOomScore(HOSTING_TYPE_ON_HOLD, CACHED_APP_MIN_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_System() {
        testInitialOomScore(HOSTING_TYPE_SYSTEM, SYSTEM_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_Empty() {
        testInitialOomScore(HOSTING_TYPE_EMPTY, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_Unknown() {
        testInitialOomScore("unknown type" /* unknown type */, FOREGROUND_APP_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_Restart() {
        testInitialOomScore(HOSTING_TYPE_RESTART, SERVICE_ADJ, SERVICE_ADJ);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @DisableFlags(Flags.FLAG_SET_INITIAL_OOM_SCORE_ADJ)
    public void testSetAttachingProcessStates_InitialOomScore_FlagDisabled() {
        // With flag disabled, it should always be FOREGROUND_APP_ADJ, regardless of hosting type.
        testInitialOomScore(HOSTING_TYPE_BROADCAST, FOREGROUND_APP_ADJ);
    }

    private void testInitialOomScore(String hostingType, int expectedAdj) {
        testInitialOomScore(hostingType, expectedAdj, INVALID_ADJ);
    }

    private void testInitialOomScore(String hostingType, int expectedAdj, int prevAdj) {
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, false);
        mProcessStateController.setPendingFinishAttach(app, true);

        if (prevAdj != INVALID_ADJ) {
            setFieldValue(ProcessRecordInternal.class, app, "mPrevSetRawAdj", prevAdj);
        }

        doReturn(hostingType).when(mService).getHostingType(app);

        mProcessStateController.setAttachingProcessStatesLSP(app);

        assertEquals("Unexpected initial oom adj for hosting type " + hostingType,
                expectedAdj, MockUtils.getCurAdj(app));
        assertEquals("Unexpected initial oom raw adj for hosting type " + hostingType,
                expectedAdj, MockUtils.getCurRawAdj(app));
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testUpdateOomAdj_DoOne_PrewarmedApp() {
        mOomConstants.mApwsEnabled = true;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        MockUtils.setCurRawAdj(app, CACHED_APP_MIN_ADJ);
        MockUtils.setCurAdj(app, CACHED_APP_MIN_ADJ);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME), null, app.userId,
                true);
        updateOomAdj(app);

        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, CACHED_APP_MIN_ADJ,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();

        mService.mOomAdjuster.setPrewarmedApps(null, List.of(MOCKAPP_PACKAGENAME), app.userId,
                true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testUpdateOomAdj_setPrewarmedApps_triggerOomAdjUpdateTrue() {
        mOomConstants.mApwsEnabled = true;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        // Add package first
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME), null, app.userId,
                true);
        // Reset app score to standard cached adj manually
        MockUtils.setCurAdj(app, sFirstCachedAdj + 1);
        assertEquals(sFirstCachedAdj + 1, MockUtils.getCurAdj(app));

        // Call setPrewarmedApps with no new package changes, but triggerOomAdjUpdate = true
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME), null, app.userId,
                true);

        // Since triggerOomAdjUpdate is true, the state should get updated to boosted immediately!
        assertEquals(CACHED_APP_MIN_ADJ, MockUtils.getCurAdj(app));

        // Cleanup
        mService.mOomAdjuster.setPrewarmedApps(null, List.of(MOCKAPP_PACKAGENAME), app.userId,
                true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testUpdateOomAdj_setPrewarmedApps_triggerOomAdjUpdateFalse() {
        mOomConstants.mApwsEnabled = true;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        // Add package first
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME), null, app.userId,
                true);
        // Reset app score to standard cached adj manually
        MockUtils.setCurAdj(app, sFirstCachedAdj + 1);
        final int expectedStandardAdj = sFirstCachedAdj + 1;
        assertEquals(expectedStandardAdj, MockUtils.getCurAdj(app));

        // Call setPrewarmedApps with no new package changes and triggerOomAdjUpdate = false
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME), null, app.userId,
                false);

        // Since no list change occurred and triggerOomAdjUpdate is false, state should NOT get
        // updated immediately.
        assertEquals(expectedStandardAdj, MockUtils.getCurAdj(app));

        // Run update manually now, and verify it gets boosted now.
        updateOomAdj();
        assertEquals(CACHED_APP_MIN_ADJ, MockUtils.getCurAdj(app));

        // Cleanup
        mService.mOomAdjuster.setPrewarmedApps(null, List.of(MOCKAPP_PACKAGENAME), app.userId,
                true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testUpdateOomAdj_setPrewarmedApps_multipleApps() {
        mOomConstants.mApwsEnabled = true;
        ProcessRecord app1 = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        ProcessRecord app2 = makeDefaultProcessRecord(MOCKAPP2_PID, MOCKAPP2_UID,
                MOCKAPP2_PROCESSNAME, MOCKAPP2_PACKAGENAME, true);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);

        // Put both under standard cached adj first.
        updateOomAdj(app1);
        updateOomAdj(app2);
        final int preWarmAdj1 = MockUtils.getCurAdj(app1);
        final int preWarmAdj2 = MockUtils.getCurAdj(app2);
        assertNotEquals(CACHED_APP_MIN_ADJ, preWarmAdj1);
        assertNotEquals(CACHED_APP_MIN_ADJ, preWarmAdj2);

        // Add both packages
        mService.mOomAdjuster.setPrewarmedApps(List.of(MOCKAPP_PACKAGENAME, MOCKAPP2_PACKAGENAME),
                null, app1.userId, true);

        // Since triggerOomAdjUpdate is true, both got updated to boosted adj
        assertEquals(CACHED_APP_MIN_ADJ, MockUtils.getCurAdj(app1));
        assertEquals(CACHED_APP_MIN_ADJ, MockUtils.getCurAdj(app2));

        // Now remove one of the packages (MOCKAPP2_PACKAGENAME)
        mService.mOomAdjuster.setPrewarmedApps(null, List.of(MOCKAPP2_PACKAGENAME), app1.userId,
                true);

        // app1 should still be boosted, but app2 should no longer be boosted
        assertEquals(CACHED_APP_MIN_ADJ, MockUtils.getCurAdj(app1));
        assertEquals(preWarmAdj2, MockUtils.getCurAdj(app2));

        // Cleanup all
        mService.mOomAdjuster.setPrewarmedApps(null, List.of(MOCKAPP_PACKAGENAME), app1.userId,
                true);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testUpdateOomAdj_CachedAdjOffset_PrewarmingEnabled() {
        mOomConstants.mApwsEnabled = true;
        ProcessRecord app = makeDefaultProcessRecord(MOCKAPP_PID, MOCKAPP_UID, MOCKAPP_PROCESSNAME,
                MOCKAPP_PACKAGENAME, true);
        MockUtils.setCurRawAdj(app, CACHED_APP_MIN_ADJ);
        MockUtils.setCurAdj(app, CACHED_APP_MIN_ADJ);
        setTopProcess(null);
        setWakefulness(PowerManagerInternal.WAKEFULNESS_AWAKE);
        updateOomAdj(app);

        final int expectedAdj = sFirstCachedAdj + 1;
        assertProcStates(app, PROCESS_STATE_CACHED_EMPTY, expectedAdj,
                SCHED_GROUP_BACKGROUND);
        assertThatProcess(app).notHasImplicitCpuTimeCapability();
    }

    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testOnUserStoppedOrRemoved_removesPrewarmedPackages() {
        mOomConstants.mApwsEnabled = true;

        SparseArray<ArraySet<String>> prewarmedPackages = new SparseArray<>();
        ArraySet<String> pkgs10 = new ArraySet<>();
        pkgs10.add("com.example.app");
        prewarmedPackages.put(10, pkgs10);
        ArraySet<String> pkgs20 = new ArraySet<>();
        pkgs20.add("com.example.app2");
        prewarmedPackages.put(20, pkgs20);

        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mPrewarmedPackages",
                prewarmedPackages);

        mService.mOomAdjuster.onUserStoppedOrRemoved(10);

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mUpdateHandler).post(runnableCaptor.capture());

        runnableCaptor.getValue().run();

        assertEquals(-1, prewarmedPackages.indexOfKey(10));
        assertTrue(prewarmedPackages.indexOfKey(20) >= 0);
    }

    @Test
    @DisableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testOnUserStoppedOrRemoved_featureDisabled_doesNothing() {
        mOomConstants.mApwsEnabled = false;

        mService.mOomAdjuster.onUserStoppedOrRemoved(10);

        verify(mUpdateHandler, never()).post(any(Runnable.class));
    }

    @Test
    @EnableFlags(android.server.Flags.FLAG_ENABLE_WEAR_ACTIVITY_PREWARMING_SERVICE)
    public void testOnUserStoppedOrRemoved_notPrewarmed_doesNothing() {
        mOomConstants.mApwsEnabled = true;

        SparseArray<ArraySet<String>> prewarmedPackages = new SparseArray<>();
        ArraySet<String> pkgs20 = new ArraySet<>();
        pkgs20.add("com.example.app");
        prewarmedPackages.put(20, pkgs20);

        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mPrewarmedPackages",
                prewarmedPackages);

        mService.mOomAdjuster.onUserStoppedOrRemoved(10);

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mUpdateHandler).post(runnableCaptor.capture());

        runnableCaptor.getValue().run();

        assertEquals(1, prewarmedPackages.size());
        assertTrue(prewarmedPackages.indexOfKey(20) >= 0);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testDumpPrewarmedPackagesLocked_featureDisabled_doesNothing() {
        mOomConstants.mApwsEnabled = false;
        android.util.IndentingPrintWriter pw = mock(android.util.IndentingPrintWriter.class);
        mService.mOomAdjuster.dumpPrewarmedPackagesLocked(pw, null);

        verify(pw, never()).println();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testDumpPrewarmedPackagesLocked_doesNotCrash() {
        mOomConstants.mApwsEnabled = true;

        SparseArray<ArraySet<String>> prewarmedPackages = new SparseArray<>();
        ArraySet<String> pkgs10 = new ArraySet<>();
        pkgs10.add("com.example.app");
        prewarmedPackages.put(10, pkgs10);

        setFieldValue(OomAdjuster.class, mService.mOomAdjuster, "mPrewarmedPackages",
                prewarmedPackages);

        android.util.IndentingPrintWriter pw = mock(android.util.IndentingPrintWriter.class);

        // Verify that this doesn't throw any exceptions
        mService.mOomAdjuster.dumpPrewarmedPackagesLocked(pw, null);
        mService.mOomAdjuster.dumpPrewarmedPackagesLocked(pw, "com.example.app");
    }
}
