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

package com.android.server.job;

import static android.app.usage.UsageStatsManager.REASON_MAIN_TIMEOUT;
import static android.net.Uri.fromParts;
import static android.text.format.DateUtils.DAY_IN_MILLIS;
import static android.text.format.DateUtils.HOUR_IN_MILLIS;
import static android.text.format.DateUtils.MINUTE_IN_MILLIS;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spy;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.internal.FrameworksBaseInternedDataOuterClass.FrameworksBaseInternedData.ANDROID_JOB_NAME;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.BACK_OFF_POLICY_TYPE;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.DEADLINE_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.DELAY_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.EFFECTIVE_PRIORITY;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.INTERNAL_STOP_REASON;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_ID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_NAME_IID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_START_LATENCY_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.JOB_STATE_FLAGS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.NUM_PREVIOUS_ATTEMPTS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.NUM_RESCHEDULES_DUE_TO_ABANDONMENT;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.NUM_UNCOMPLETED_WORK_ITEMS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_DURATIONS_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PENDING_REASONS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PERIODIC_JOB_FLEX_INTERVAL_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PERIODIC_JOB_INTERVAL_MS;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PROC_STATE;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PROXY_UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.PUBLIC_STOP_REASON;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.REQUESTED_PRIORITY;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.SOURCE_UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.STANDBY_BUCKET;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob.STATE;
import static com.android.server.job.Flags.FLAG_BATCH_CONNECTIVITY_JOBS_PER_NETWORK;
import static com.android.server.job.Flags.FLAG_ENFORCE_PROXIED_JOBS_LIMIT;
import static com.android.server.job.Flags.FLAG_WEAR_CHARGING_BATCH_DELAY;
import static com.android.server.job.JobSchedulerService.ACTIVE_INDEX;
import static com.android.server.job.JobSchedulerService.RARE_INDEX;
import static com.android.server.job.JobSchedulerService.sElapsedRealtimeClock;
import static com.android.server.job.JobSchedulerService.sUptimeMillisClock;
import static com.android.server.job.JobStore.TOTAL_JOB_WORK_ITEM_SIZE_LIMIT;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.AppGlobals;
import android.app.AppOpsManager;
import android.app.IActivityManager;
import android.app.UiModeManager;
import android.app.compat.CompatChanges;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobProtoEnums;
import android.app.job.JobScheduler;
import android.app.job.JobWorkItem;
import android.app.usage.UsageStatsManager;
import android.app.usage.UsageStatsManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.PermissionChecker;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkPolicyManager;
import android.os.BatteryManager;
import android.os.BatteryManagerInternal;
import android.os.BatteryManagerInternal.ChargingPolicyChangeListener;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.ParcelDuration;
import android.os.PermissionEnforcer;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.WorkSource;
import android.os.WorkSource.WorkChain;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;
import android.util.Slog;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidJobSchedulerJob;
import com.android.server.AppStateTracker;
import com.android.server.AppStateTrackerImpl;
import com.android.server.DeviceIdleInternal;
import com.android.server.LocalServices;
import com.android.server.PowerAllowlistInternal;
import com.android.server.SystemServiceManager;
import com.android.server.compat.PlatformCompat;
import com.android.server.job.controllers.ConnectivityController;
import com.android.server.job.controllers.JobStatus;
import com.android.server.job.controllers.QuotaController;
import com.android.server.job.restrictions.JobRestriction;
import com.android.server.job.restrictions.ThermalStatusRestriction;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.pkg.PackageStateInternal;
import com.android.server.usage.AppStandbyInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@SuppressWarnings("GuardedBy")
public class JobSchedulerServiceTest {
    private static final String SOURCE_PACKAGE = "com.android.frameworks.mockingservicestests";
    private static final String TAG = JobSchedulerServiceTest.class.getSimpleName();
    private static final int TEST_UID = 10123;
    private static final String TEST_NAMESPACE = "JobSchedulerServiceTest";
    private static final int TEST_MAX_JOBS_PER_APP = 5;
    private static final String TEST_PCC_PACKAGE = "com.example.pcc";
    private static final String TEST_PACKAGE = "com.example.app";
    private static final int TEST_JOB_ID = 10;
    private static final int DEFAULT_JOB_ID = 20;
    private static final ComponentName TEST_PCC_COMPONENT =
            new ComponentName(TEST_PCC_PACKAGE, "PccJobService");
    private static final int TEST_MAX_PROXIED_JOBS_PER_APP = 2;
    private static final long THREAD_JOIN_TIMEOUT_MS = 2000L;

    @ClassRule
    public static final SetFlagsRule.ClassRule sSetFlagsClassRule = new SetFlagsRule.ClassRule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = sSetFlagsClassRule.createSetFlagsRule();

    private JobSchedulerService mService;
    private JobStore mJobStore;

    private MockitoSession mMockingSession;
    @Mock
    private ActivityManagerInternal mActivityMangerInternal;
    @Mock
    private BatteryManagerInternal mBatteryManagerInternal;
    @Mock
    private Context mContext;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private IPackageManager mIPackageManager;
    @Mock
    private PackageManager mPackageManager;

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private ChargingPolicyChangeListener mChargingPolicyChangeListener;

    private HandlerThread mTestHandlerThread;

    private int mSourceUid;

    // Use RETURNS_SELF to automatically return the mock instance for builder-like fluent methods.
    @Mock(answer = Answers.RETURNS_SELF)
    private JobPerfettoTracer mMockPerfettoTracer;

    private class TestJobSchedulerService extends JobSchedulerService {
        TestJobSchedulerService(Context context, int maxJobs, JobStore jobStore,
                JobPerfettoTracer perfettoTracer) {
            super(context, maxJobs, jobStore, perfettoTracer);
            mAppStateTracker = mock(AppStateTrackerImpl.class);
        }
    }

    @Before
    public void setUp() throws Exception {
        mTestHandlerThread = new HandlerThread("JobSchedulerServiceTestThread");
        mTestHandlerThread.start();

        mMockingSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(CompatChanges.class)
                .mockStatic(LocalServices.class)
                .mockStatic(PermissionChecker.class)
                .mockStatic(ServiceManager.class)
                .mockStatic(AppGlobals.class)
                .mockStatic(Slog.class)
                .startMocking();

        when(AppGlobals.getPackageManager()).thenReturn(mIPackageManager);
        // Default to not finding the package to keep sourceUid == callingUid (1234)
        // for existing tests which might rely on this behavior.
        doThrow(new RemoteException("Not found")).when(mIPackageManager)
                .getPackageUid(anyString(), anyLong(), anyInt());
        doReturn(TEST_UID).when(mIPackageManager)
                .getPackageUid(eq(SOURCE_PACKAGE), anyLong(), anyInt());

        // Called in JobSchedulerService constructor.
        // Note: A TestLooperManager is not used here because we don't need to manually pump
        // or assert on messages from the MainLooper. The HandlerThread is purely for isolation.
        when(mContext.getMainLooper()).thenReturn(mTestHandlerThread.getLooper());
        doReturn(mActivityMangerInternal)
                .when(() -> LocalServices.getService(ActivityManagerInternal.class));
        doReturn(mock(AppStandbyInternal.class))
                .when(() -> LocalServices.getService(AppStandbyInternal.class));
        doReturn(mBatteryManagerInternal)
                .when(() -> LocalServices.getService(BatteryManagerInternal.class));
        doReturn(mPackageManagerInternal)
                .when(() -> LocalServices.getService(PackageManagerInternal.class));
        doReturn(mock(UsageStatsManagerInternal.class))
                .when(() -> LocalServices.getService(UsageStatsManagerInternal.class));
        when(mContext.getString(anyInt())).thenReturn("some_test_string");
        // Called in BackgroundJobsController constructor.
        doReturn(mock(AppStateTrackerImpl.class))
                .when(() -> LocalServices.getService(AppStateTracker.class));
        // Called in ConnectivityController constructor.
        when(mContext.getSystemService(ConnectivityManager.class))
                .thenReturn(mock(ConnectivityManager.class));
        when(mContext.getSystemService(NetworkPolicyManager.class))
                .thenReturn(mock(NetworkPolicyManager.class));
        when(mContext.getSystemService(Context.PERMISSION_ENFORCER_SERVICE))
                .thenReturn(new PermissionEnforcer(mContext));
        when(mContext.getSystemService(PermissionEnforcer.class))
                .thenReturn(new PermissionEnforcer(mContext));
        // Called in DeviceIdleJobsController constructor.
        doReturn(mock(DeviceIdleInternal.class))
                .when(() -> LocalServices.getService(DeviceIdleInternal.class));
        // Used in JobConcurrencyManager.
        doReturn(mock(UserManagerInternal.class))
                .when(() -> LocalServices.getService(UserManagerInternal.class));
        // Used in JobStatus.
        doReturn(mock(JobSchedulerInternal.class))
                .when(() -> LocalServices.getService(JobSchedulerInternal.class));
        // Called via IdleController constructor.
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getResources()).thenReturn(mock(Resources.class));
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkPermission(
                        eq(android.Manifest.permission.DUMP),
                        anyInt(), anyInt());
        // Called in QuotaController constructor.
        doReturn(mock(PowerAllowlistInternal.class))
                .when(() -> LocalServices.getService(PowerAllowlistInternal.class));
        IActivityManager activityManager = ActivityManager.getService();
        spyOn(activityManager);
        try {
            doNothing().when(activityManager).registerUidObserver(any(), anyInt(), anyInt(), any());
        } catch (RemoteException e) {
            fail("registerUidObserver threw exception: " + e.getMessage());
        }
        // Called by QuotaTracker
        doReturn(mock(SystemServiceManager.class))
                .when(() -> LocalServices.getService(SystemServiceManager.class));

        JobSchedulerService.sSystemClock = Clock.fixed(Clock.systemUTC().instant(), ZoneOffset.UTC);
        JobSchedulerService.sElapsedRealtimeClock =
                Clock.fixed(SystemClock.elapsedRealtimeClock().instant(), ZoneOffset.UTC);
        // Make sure the uptime is at least 24 hours so that tests that rely on high uptime work.
        sUptimeMillisClock = getAdvancedClock(sUptimeMillisClock, 24 * HOUR_IN_MILLIS);
        // Called by DeviceIdlenessTracker
        when(mContext.getSystemService(UiModeManager.class)).thenReturn(mock(UiModeManager.class));

        setChargingPolicy(Integer.MIN_VALUE);

        ArgumentCaptor<ChargingPolicyChangeListener> chargingPolicyChangeListenerCaptor =
                ArgumentCaptor.forClass(ChargingPolicyChangeListener.class);

        doReturn(mock(PlatformCompat.class))
                .when(() -> ServiceManager.getService(Context.PLATFORM_COMPAT_SERVICE));

        mJobStore = JobStore.initAndGetForTesting(mContext, mContext.getFilesDir());
        mService = new TestJobSchedulerService(mContext, TEST_MAX_JOBS_PER_APP, mJobStore,
                mMockPerfettoTracer);
        mService.waitOnAsyncLoadingForTesting();

        verify(mBatteryManagerInternal).registerChargingPolicyChangeListener(
                chargingPolicyChangeListenerCaptor.capture());
        mChargingPolicyChangeListener = chargingPolicyChangeListenerCaptor.getValue();
        mSourceUid = AppGlobals.getPackageManager().getPackageUid(SOURCE_PACKAGE, 0, 0);
    }

    @After
    public void tearDown() throws Exception {
        try {
            try {
                if (mService != null) {
                    mService.cancelJobsForUid(TEST_UID, true,
                            JobParameters.STOP_REASON_UNDEFINED,
                            JobParameters.INTERNAL_STOP_REASON_UNKNOWN,
                            "test cleanup");
                    mService.cancelJobsForUid(Process.myUid(), true,
                            JobParameters.STOP_REASON_UNDEFINED,
                            JobParameters.INTERNAL_STOP_REASON_UNKNOWN,
                            "test cleanup");
                }
                if (mJobStore != null) {
                    mJobStore.waitForWriteToCompleteForTesting(10000);
                }
            } finally {
                if (mJobStore != null) {
                    mJobStore.shutdownForTesting();
                }
            }
        } finally {
            try {
                if (mTestHandlerThread != null) {
                    mTestHandlerThread.quit();
                    // join() throws InterruptedException, which will bubble up and fail the test
                    mTestHandlerThread.join(THREAD_JOIN_TIMEOUT_MS);
                    if (mTestHandlerThread.isAlive()) {
                        fail("Failed to join on Looper HandlerThread after "
                                + THREAD_JOIN_TIMEOUT_MS + "ms");
                    }
                }
            } finally {
                // finishMocking must happen after joining the handler thread to avoid
                // races where the handler thread tries to access the Mockito mocks after
                // they've been torn down.
                if (mMockingSession != null) {
                    mMockingSession.finishMocking();
                }
            }
        }
    }

    private Clock getAdvancedClock(Clock clock, long incrementMs) {
        return Clock.offset(clock, Duration.ofMillis(incrementMs));
    }

    private void advanceElapsedClock(long incrementMs) {
        JobSchedulerService.sElapsedRealtimeClock = getAdvancedClock(
                JobSchedulerService.sElapsedRealtimeClock, incrementMs);
    }

    private static JobInfo.Builder createJobInfo() {
        return createJobInfo(351);
    }

    private static JobInfo.Builder createJobInfo(int jobId) {
        return new JobInfo.Builder(jobId, new ComponentName("foo", "bar"));
    }

    private JobStatus createJobStatus(String testTag, JobInfo.Builder jobInfoBuilder) {
        return createJobStatus(testTag, jobInfoBuilder, 1234);
    }

    private JobStatus createJobStatus(String testTag, JobInfo.Builder jobInfoBuilder,
            int callingUid) {
        return createJobStatus(testTag, jobInfoBuilder, callingUid, "com.android.test");
    }

    private JobStatus createJobStatus(String testTag, JobInfo.Builder jobInfoBuilder,
            int callingUid, String sourcePkg) {
        return JobStatus.createFromJobInfo(
                jobInfoBuilder.build(), callingUid, sourcePkg, 0, "JSSTest", testTag);
    }

    private void grantRunUserInitiatedJobsPermission(boolean grant) {
        final int permissionStatus = grant
                ? PermissionChecker.PERMISSION_GRANTED : PermissionChecker.PERMISSION_HARD_DENIED;
        doReturn(permissionStatus)
                .when(() -> PermissionChecker.checkPermissionForPreflight(
                        any(), eq(android.Manifest.permission.RUN_USER_INITIATED_JOBS),
                        anyInt(), anyInt(), anyString()));
    }

    @Test
    public void testGetMinJobExecutionGuaranteeMs() {
        JobStatus ejMax = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(1).setExpedited(true));
        JobStatus ejHigh = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(2).setExpedited(true).setPriority(JobInfo.PRIORITY_HIGH));
        JobStatus ejMaxDowngraded = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(3).setExpedited(true));
        JobStatus ejHighDowngraded = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(4).setExpedited(true).setPriority(JobInfo.PRIORITY_HIGH));
        JobStatus jobHigh = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(5).setPriority(JobInfo.PRIORITY_HIGH));
        JobStatus jobDef = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(6));
        JobStatus jobUIDT = createJobStatus("testGetMinJobExecutionGuaranteeMs",
                createJobInfo(9)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));

        spyOn(ejMax);
        spyOn(ejHigh);
        spyOn(ejMaxDowngraded);
        spyOn(ejHighDowngraded);
        spyOn(jobHigh);
        spyOn(jobDef);
        spyOn(jobUIDT);

        when(ejMax.shouldTreatAsExpeditedJob()).thenReturn(true);
        when(ejHigh.shouldTreatAsExpeditedJob()).thenReturn(true);
        when(ejMaxDowngraded.shouldTreatAsExpeditedJob()).thenReturn(false);
        when(ejHighDowngraded.shouldTreatAsExpeditedJob()).thenReturn(false);
        when(jobHigh.shouldTreatAsExpeditedJob()).thenReturn(false);
        when(jobDef.shouldTreatAsExpeditedJob()).thenReturn(false);
        when(jobUIDT.shouldTreatAsUserInitiatedJob()).thenReturn(true);

        ConnectivityController connectivityController = mService.getConnectivityController();
        spyOn(connectivityController);
        mService.mConstants.RUNTIME_MIN_GUARANTEE_MS = 10 * MINUTE_IN_MILLIS;
        mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS = 2 * HOUR_IN_MILLIS;
        mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_BUFFER_FACTOR = 1.5f;
        mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_MS = HOUR_IN_MILLIS;
        mService.mConstants.RUNTIME_UI_LIMIT_MS = 6 * HOUR_IN_MILLIS;

        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(ejMax));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(ejHigh));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(ejMaxDowngraded));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(ejHighDowngraded));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobHigh));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobDef));
        // UserInitiated
        grantRunUserInitiatedJobsPermission(false);
        // Permission isn't granted, so it should just be treated as a regular job.
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));

        grantRunUserInitiatedJobsPermission(true); // With permission
        mService.mConstants.RUNTIME_USE_DATA_ESTIMATES_FOR_LIMITS = true;
        doReturn(ConnectivityController.UNKNOWN_TIME)
                .when(connectivityController).getEstimatedTransferTimeMs(any());
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));
        doReturn(mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_MS / 2)
                .when(connectivityController).getEstimatedTransferTimeMs(any());
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));
        final long estimatedTransferTimeMs =
                mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_MS * 2;
        doReturn(estimatedTransferTimeMs)
                .when(connectivityController).getEstimatedTransferTimeMs(any());
        assertEquals((long) (estimatedTransferTimeMs
                        * mService.mConstants.RUNTIME_MIN_UI_DATA_TRANSFER_GUARANTEE_BUFFER_FACTOR),
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));
        doReturn(mService.mConstants.RUNTIME_UI_LIMIT_MS * 2)
                .when(connectivityController).getEstimatedTransferTimeMs(any());
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));

        mService.mConstants.RUNTIME_USE_DATA_ESTIMATES_FOR_LIMITS = false;
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUIDT));
    }

    @Test
    public void testGetMinJobExecutionGuaranteeMs_timeoutSafeguards_disabled() {
        JobStatus jobUij = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(1)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus jobEj = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(2).setExpedited(true));
        JobStatus jobReg = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(3));
        spyOn(jobUij);
        when(jobUij.shouldTreatAsUserInitiatedJob()).thenReturn(true);
        jobUij.startedAsUserInitiatedJob = true;
        spyOn(jobEj);
        when(jobEj.shouldTreatAsExpeditedJob()).thenReturn(true);
        jobEj.startedAsExpeditedJob = true;

        mService.mConstants.ENABLE_EXECUTION_SAFEGUARDS_UDC = false;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_UIJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_EJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_REG_COUNT = 2;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        // Safeguards disabled -> no penalties.
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 UIJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 UIJ timeouts. Safeguards disabled -> no penalties.
        jobUij.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 EJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 EJ timeouts. Safeguards disabled -> no penalties.
        jobEj.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 reg timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 Reg timeouts. Safeguards disabled -> no penalties.
        jobReg.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));
    }

    @Test
    public void testGetMinJobExecutionGuaranteeMs_timeoutSafeguards_enabled() {
        JobStatus jobUij = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(1)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus jobEj = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(2).setExpedited(true));
        JobStatus jobReg = createJobStatus("testGetMinJobExecutionGuaranteeMs_timeoutSafeguards",
                createJobInfo(3));
        spyOn(jobUij);
        when(jobUij.shouldTreatAsUserInitiatedJob()).thenReturn(true);
        jobUij.startedAsUserInitiatedJob = true;
        spyOn(jobEj);
        when(jobEj.shouldTreatAsExpeditedJob()).thenReturn(true);
        jobEj.startedAsExpeditedJob = true;

        mService.mConstants.ENABLE_EXECUTION_SAFEGUARDS_UDC = true;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_UIJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_EJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_REG_COUNT = 2;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        // No timeouts -> no penalties.
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 UIJ timeout. No execution penalty yet.
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // Not a timeout -> 1 UIJ timeout. No execution penalty yet.
        jobUij.madeActive = sUptimeMillisClock.millis() - 1;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 UIJ timeouts. Min execution penalty only for UIJs.
        jobUij.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 EJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 EJ timeouts. Max execution penalty for EJs.
        jobEj.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 1 reg timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));

        // 2 Reg timeouts. Max execution penalty for regular jobs.
        jobReg.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMinJobExecutionGuaranteeMs(jobReg));
    }

    @Test
    public void testGetMaxJobExecutionTimeMs() {
        JobStatus jobUIDT = createJobStatus("testGetMaxJobExecutionTimeMs",
                createJobInfo(10)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus jobEj = createJobStatus("testGetMaxJobExecutionTimeMs",
                createJobInfo(2).setExpedited(true));
        JobStatus jobReg = createJobStatus("testGetMaxJobExecutionTimeMs",
                createJobInfo(3));
        spyOn(jobUIDT);
        when(jobUIDT.shouldTreatAsUserInitiatedJob()).thenReturn(true);
        spyOn(jobEj);
        when(jobEj.shouldTreatAsExpeditedJob()).thenReturn(true);

        QuotaController quotaController = mService.getQuotaController();
        spyOn(quotaController);
        doReturn(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS)
                .when(quotaController).getMaxJobExecutionTimeMsLocked(any());

        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUIDT));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUIDT));

        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));
    }

    @Test
    public void testGetMaxJobExecutionTimeMs_timeoutSafeguards_disabled() {
        JobStatus jobUij = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(1)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus jobEj = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(2).setExpedited(true));
        JobStatus jobReg = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(3));
        spyOn(jobUij);
        when(jobUij.shouldTreatAsUserInitiatedJob()).thenReturn(true);
        jobUij.startedAsUserInitiatedJob = true;
        spyOn(jobEj);
        when(jobEj.shouldTreatAsExpeditedJob()).thenReturn(true);
        jobEj.startedAsExpeditedJob = true;

        QuotaController quotaController = mService.getQuotaController();
        spyOn(quotaController);
        doReturn(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS)
                .when(quotaController).getMaxJobExecutionTimeMsLocked(any());

        mService.mConstants.ENABLE_EXECUTION_SAFEGUARDS_UDC = false;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_UIJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_EJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_REG_COUNT = 2;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        // Safeguards disabled -> no penalties.
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 UIJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 UIJ timeouts. Safeguards disabled -> no penalties.
        jobUij.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 EJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 EJ timeouts. Safeguards disabled -> no penalties.
        jobEj.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 reg timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 Reg timeouts. Safeguards disabled -> no penalties.
        jobReg.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));
    }

    @Test
    public void testGetMaxJobExecutionTimeMs_timeoutSafeguards_enabled() {
        JobStatus jobUij = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(1)
                        .setUserInitiated(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus jobEj = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(2).setExpedited(true));
        JobStatus jobReg = createJobStatus("testGetMaxJobExecutionTimeMs_timeoutSafeguards",
                createJobInfo(3));
        spyOn(jobUij);
        when(jobUij.shouldTreatAsUserInitiatedJob()).thenReturn(true);
        jobUij.startedAsUserInitiatedJob = true;
        spyOn(jobEj);
        when(jobEj.shouldTreatAsExpeditedJob()).thenReturn(true);
        jobEj.startedAsExpeditedJob = true;

        QuotaController quotaController = mService.getQuotaController();
        spyOn(quotaController);
        doReturn(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS)
                .when(quotaController).getMaxJobExecutionTimeMsLocked(any());

        mService.mConstants.ENABLE_EXECUTION_SAFEGUARDS_UDC = true;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_UIJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_EJ_COUNT = 2;
        mService.mConstants.EXECUTION_SAFEGUARDS_UDC_TIMEOUT_REG_COUNT = 2;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        // No timeouts -> no penalties.
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 UIJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // Not a timeout -> 1 UIJ timeout. No max execution penalty yet.
        jobUij.madeActive = sUptimeMillisClock.millis() - 1;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_UI_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 UIJ timeouts. Max execution penalty only for UIJs.
        jobUij.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_UI_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobUij, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 EJ timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // Not a timeout -> 1 EJ timeout. No max execution penalty yet.
        jobEj.madeActive = sUptimeMillisClock.millis() - 1;
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 EJ timeouts. Max execution penalty for EJs.
        jobEj.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_EJ_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobEj, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 1 reg timeout. No max execution penalty yet.
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // Not a timeout -> 1 reg timeout. No max execution penalty yet.
        jobReg.madeActive = sUptimeMillisClock.millis() - 1;
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));

        // 2 Reg timeouts. Max execution penalty for regular jobs.
        jobReg.madeActive =
                sUptimeMillisClock.millis() - mService.mConstants.RUNTIME_MIN_GUARANTEE_MS;
        mService.maybeProcessBuggyJob(jobReg, JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        grantRunUserInitiatedJobsPermission(true);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        grantRunUserInitiatedJobsPermission(false);
        assertEquals(mService.mConstants.RUNTIME_FREE_QUOTA_MAX_LIMIT_MS,
                mService.getMaxJobExecutionTimeMs(jobUij));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobEj));
        assertEquals(mService.mConstants.RUNTIME_MIN_GUARANTEE_MS,
                mService.getMaxJobExecutionTimeMs(jobReg));
    }

    /**
     * Confirm that
     * {@link JobSchedulerService#getRescheduleJobForFailureLocked(JobStatus, int, int)}
     * correctly copies over pending job reason stats from the original job.
     */
    @Test
    public void testGetRescheduleJobForFailure_copiesPendingJobReasonStats() {
        JobStatus originalJob = createJobStatus("testGetRescheduleJobForFailure",
                createJobInfo()
                        .setRequiresCharging(true)
                        .setRequiresBatteryNotLow(true));
        // advance the clock a little so there's some data in the pending job reason stats
        advanceElapsedClock(5 * MINUTE_IN_MILLIS); // now + 5 minutes
        Map<String, ParcelDuration> pendingReasons = originalJob.getPendingJobReasonStats();
        // ensure the job is pending due to at least 1 reason
        assertFalse(pendingReasons.isEmpty());

        JobStatus rescheduledJob = mService.getRescheduleJobForFailureLocked(originalJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        assertNotNull(rescheduledJob);
        Map<String, ParcelDuration> newPendingReasons = rescheduledJob.getPendingJobReasonStats();

        assertEquals(pendingReasons.size(), newPendingReasons.size());
        for (String reason : pendingReasons.keySet()) {
            assertTrue(newPendingReasons.containsKey(reason));
            assertEquals(pendingReasons.get(reason).getDuration(),
                    newPendingReasons.get(reason).getDuration());
        }
    }

    /**
     * Confirm that
     * {@link JobSchedulerService#getRescheduleJobForFailureLocked(JobStatus, int, int)}
     * returns a job that is no longer allowed to run as a user-initiated job after it hits
     * the cumulative execution limit.
     */
    @Test
    public void testGetRescheduleJobForFailure_cumulativeExecution() {
        JobStatus originalJob = createJobStatus("testGetRescheduleJobForFailure",
                createJobInfo()
                        .setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        assertTrue(originalJob.shouldTreatAsUserInitiatedJob());

        // Cumulative time = 0
        JobStatus rescheduledJob = mService.getRescheduleJobForFailureLocked(originalJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());

        // Cumulative time = 50% of limit
        rescheduledJob.incrementCumulativeExecutionTime(
                mService.mConstants.RUNTIME_CUMULATIVE_UI_LIMIT_MS / 2);
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());

        // Cumulative time = 99.999999% of limit
        rescheduledJob.incrementCumulativeExecutionTime(
                mService.mConstants.RUNTIME_CUMULATIVE_UI_LIMIT_MS / 2 - 1);
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        assertTrue(rescheduledJob.shouldTreatAsUserInitiatedJob());

        // Cumulative time = 100+% of limit
        rescheduledJob.incrementCumulativeExecutionTime(2);
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_UNKNOWN);
        assertFalse(rescheduledJob.shouldTreatAsUserInitiatedJob());
    }

    /**
     * Confirm that
     * {@link JobSchedulerService#getRescheduleJobForFailureLocked(JobStatus, int, int)}
     * returns a job with the correct delay and deadline constraints.
     */
    @Test
    public void testGetRescheduleJobForFailure_timingCalculations() {
        final long nowElapsed = sElapsedRealtimeClock.millis();
        final long initialBackoffMs = MINUTE_IN_MILLIS;
        mService.mConstants.SYSTEM_STOP_TO_FAILURE_RATIO = 3;

        JobStatus originalJob = createJobStatus("testGetRescheduleJobForFailure",
                createJobInfo()
                        .setBackoffCriteria(initialBackoffMs, JobInfo.BACKOFF_POLICY_LINEAR));
        assertEquals(JobStatus.NO_EARLIEST_RUNTIME, originalJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, originalJob.getLatestRunTimeElapsed());

        // failure = 0, systemStop = 1
        JobStatus rescheduledJob = mService.getRescheduleJobForFailureLocked(originalJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        assertEquals(JobStatus.NO_EARLIEST_RUNTIME, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 0, systemStop = 2
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_PREEMPT);
        assertEquals(JobStatus.NO_EARLIEST_RUNTIME, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());
        // failure = 0, systemStop = 3
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_CONSTRAINT_CHARGING,
                JobParameters.INTERNAL_STOP_REASON_CONSTRAINTS_NOT_SATISFIED);
        assertEquals(nowElapsed + initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 0, systemStop = 2 * SYSTEM_STOP_TO_FAILURE_RATIO
        for (int i = 0; i < mService.mConstants.SYSTEM_STOP_TO_FAILURE_RATIO; ++i) {
            rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                    JobParameters.STOP_REASON_SYSTEM_PROCESSING,
                    JobParameters.INTERNAL_STOP_REASON_RTC_UPDATED);
        }
        assertEquals(nowElapsed + 2 * initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 1, systemStop = 2 * SYSTEM_STOP_TO_FAILURE_RATIO
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_TIMEOUT,
                JobParameters.INTERNAL_STOP_REASON_TIMEOUT);
        assertEquals(nowElapsed + 3 * initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 2, systemStop = 2 * SYSTEM_STOP_TO_FAILURE_RATIO
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        assertEquals(nowElapsed + 4 * initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 3, systemStop = 2 * SYSTEM_STOP_TO_FAILURE_RATIO
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_ANR);
        assertEquals(nowElapsed + 5 * initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that
     * {@link JobSchedulerService#getRescheduleJobForFailureLocked(JobStatus, int, int)}
     * returns a job with the correct delay for abandoned jobs.
     */
    @Test
    public void testGetRescheduleJobForFailure_abandonedJob() {
        final long nowElapsed = sElapsedRealtimeClock.millis();
        final long initialBackoffMs = MINUTE_IN_MILLIS;
        mService.mConstants.SYSTEM_STOP_TO_FAILURE_RATIO = 3;

        // Mock the OVERRIDE_HANDLE_ABANDONED_JOBS compat change overrides.
        when(CompatChanges.isChangeEnabled(
                eq(JobParameters.OVERRIDE_HANDLE_ABANDONED_JOBS), anyInt())).thenReturn(false);

        JobStatus originalJob = createJobStatus("testGetRescheduleJobForFailure",
                createJobInfo()
                        .setBackoffCriteria(initialBackoffMs, JobInfo.BACKOFF_POLICY_LINEAR));
        assertEquals(JobStatus.NO_EARLIEST_RUNTIME, originalJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, originalJob.getLatestRunTimeElapsed());

        spyOn(originalJob);
        doReturn(mSourceUid).when(originalJob).getSourceUid();

        // failure = 1, systemStop = 0, abandoned = 1
        JobStatus rescheduledJob = mService.getRescheduleJobForFailureLocked(originalJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED);
        assertEquals(nowElapsed + initialBackoffMs, rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        spyOn(rescheduledJob);
        doReturn(mSourceUid).when(rescheduledJob).getSourceUid();
        // failure = 2, systemstop = 0, abandoned = 2
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED);
        assertEquals(nowElapsed + (2 * initialBackoffMs), rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 3, systemstop = 0, abandoned = 3
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED);
        assertEquals(nowElapsed + (3 * initialBackoffMs), rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 4, systemstop = 0, abandoned = 4
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_TIMEOUT_ABANDONED);
        assertEquals(
                nowElapsed + ((long) Math.scalb((float) initialBackoffMs, 3)),
                rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 4, systemstop = 1, abandoned = 4
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        assertEquals(
                nowElapsed + ((long) Math.scalb((float) initialBackoffMs, 3)),
                rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());

        // failure = 4, systemStop =  4  / SYSTEM_STOP_TO_FAILURE_RATIO, abandoned = 4
        for (int i = 0; i < mService.mConstants.SYSTEM_STOP_TO_FAILURE_RATIO; ++i) {
            rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                    JobParameters.STOP_REASON_SYSTEM_PROCESSING,
                    JobParameters.INTERNAL_STOP_REASON_RTC_UPDATED);
        }
        assertEquals(
                nowElapsed + ((long) Math.scalb((float) initialBackoffMs, 4)),
                rescheduledJob.getEarliestRunTime());
        assertEquals(JobStatus.NO_LATEST_RUNTIME, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#shouldUseAggressiveBackoff(int, int)} returns true
     * when the number of abandoned jobs is greater than the threshold.
     */
    @Test
    public void testGetRescheduleJobForFailure_DisableCompatCheckAggressiveBackoff() {
        // Mock the OVERRIDE_HANDLE_ABANDONED_JOBS compat change overrides.
        when(CompatChanges.isChangeEnabled(
                eq(JobParameters.OVERRIDE_HANDLE_ABANDONED_JOBS), anyInt())).thenReturn(false);
        assertFalse(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF - 1,
                        mSourceUid));
        assertFalse(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF,
                        mSourceUid));
        assertTrue(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF + 1,
                        mSourceUid));
    }

    /**
     * Confirm that {@link JobSchedulerService#shouldUseAggressiveBackoff(int, int)} returns false
     * always when the compat change is enabled.
     */
    @Test
    public void testGetRescheduleJobForFailure_EnableCompatCheckAggressiveBackoff() {
        // Mock the OVERRIDE_HANDLE_ABANDONED_JOBS compat change overrides.
        when(CompatChanges.isChangeEnabled(
                eq(JobParameters.OVERRIDE_HANDLE_ABANDONED_JOBS), anyInt())).thenReturn(true);
        assertFalse(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF - 1,
                        mSourceUid));
        assertFalse(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF,
                        mSourceUid));
        assertFalse(mService.shouldUseAggressiveBackoff(
                        mService.mConstants.ABANDONED_JOB_TIMEOUTS_BEFORE_AGGRESSIVE_BACKOFF + 1,
                        mSourceUid));
    }

    /**
     * Confirm that
     * {@link JobSchedulerService#getRescheduleJobForFailureLocked(JobStatus, int, int)}
     * returns a job that is correctly marked as demoted by the user.
     */
    @Test
    public void testGetRescheduleJobForFailure_userDemotion() {
        JobStatus originalJob = createJobStatus("testGetRescheduleJobForFailure", createJobInfo());
        assertEquals(0, originalJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);

        // Reschedule for a non-user reason
        JobStatus rescheduledJob = mService.getRescheduleJobForFailureLocked(originalJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        assertEquals(0,
                rescheduledJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);

        // Reschedule for a user reason
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_USER,
                JobParameters.INTERNAL_STOP_REASON_USER_UI_STOP);
        assertNotEquals(0,
                rescheduledJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);

        // Reschedule a previously demoted job for a non-user reason
        rescheduledJob = mService.getRescheduleJobForFailureLocked(rescheduledJob,
                JobParameters.STOP_REASON_CONSTRAINT_CHARGING,
                JobParameters.INTERNAL_STOP_REASON_CONSTRAINTS_NOT_SATISFIED);
        assertNotEquals(0,
                rescheduledJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER);
    }

    /**
     * Confirm that
     * returns {@code null} when for user-visible jobs stopped by the user.
     */
    @Test
    public void testGetRescheduleJobForFailure_userStopped() {
        JobStatus uiJob = createJobStatus("testGetRescheduleJobForFailure",
                createJobInfo().setUserInitiated(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        JobStatus uvJob = createJobStatus("testGetRescheduleJobForFailure", createJobInfo());
        spyOn(uvJob);
        doReturn(true).when(uvJob).isUserVisibleJob();
        JobStatus regJob = createJobStatus("testGetRescheduleJobForFailure", createJobInfo());

        // Reschedule for a non-user reason
        JobStatus rescheduledUiJob = mService.getRescheduleJobForFailureLocked(uiJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        JobStatus rescheduledUvJob = mService.getRescheduleJobForFailureLocked(uvJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        JobStatus rescheduledRegJob = mService.getRescheduleJobForFailureLocked(regJob,
                JobParameters.STOP_REASON_DEVICE_STATE,
                JobParameters.INTERNAL_STOP_REASON_DEVICE_THERMAL);
        assertNotNull(rescheduledUiJob);
        assertNotNull(rescheduledUvJob);
        assertNotNull(rescheduledRegJob);

        // Reschedule for a user reason. The user-visible jobs shouldn't be rescheduled.
        spyOn(rescheduledUvJob);
        doReturn(true).when(rescheduledUvJob).isUserVisibleJob();
        rescheduledUiJob = mService.getRescheduleJobForFailureLocked(rescheduledUiJob,
                JobParameters.STOP_REASON_USER,
                JobParameters.INTERNAL_STOP_REASON_USER_UI_STOP);
        rescheduledUvJob = mService.getRescheduleJobForFailureLocked(rescheduledUvJob,
                JobParameters.STOP_REASON_USER,
                JobParameters.INTERNAL_STOP_REASON_USER_UI_STOP);
        rescheduledRegJob = mService.getRescheduleJobForFailureLocked(rescheduledRegJob,
                JobParameters.STOP_REASON_USER,
                JobParameters.INTERNAL_STOP_REASON_USER_UI_STOP);
        assertNull(rescheduledUiJob);
        assertNull(rescheduledUvJob);
        assertNotNull(rescheduledRegJob);
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job is scheduled with the
     * minimum possible period.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_minPeriod() {
        final long now = sElapsedRealtimeClock.millis();
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_insideWindow",
                createJobInfo().setPeriodic(15 * MINUTE_IN_MILLIS));
        final long nextWindowStartTime = now + 15 * MINUTE_IN_MILLIS;
        final long nextWindowEndTime = now + 30 * MINUTE_IN_MILLIS;

        for (int i = 0; i < 25; i++) {
            JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
            assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
            assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
            advanceElapsedClock(30_000); // 30 seconds
        }

        for (int i = 0; i < 5; i++) {
            // Window buffering in last 1/6 of window.
            JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
            assertEquals(nextWindowStartTime + i * 30_000, rescheduledJob.getEarliestRunTime());
            assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
            advanceElapsedClock(30_000); // 30 seconds
        }
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job is scheduled with a
     * period that's too large.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_largePeriod() {
        final long now = sElapsedRealtimeClock.millis();
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_insideWindow",
                createJobInfo().setPeriodic(2 * 365 * DAY_IN_MILLIS));
        assertEquals(now, job.getEarliestRunTime());
        // Periods are capped at 365 days (1 year).
        assertEquals(now + 365 * DAY_IN_MILLIS, job.getLatestRunTimeElapsed());
        final long nextWindowStartTime = now + 365 * DAY_IN_MILLIS;
        final long nextWindowEndTime = nextWindowStartTime + 365 * DAY_IN_MILLIS;

        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job is completed and
     * rescheduled while run in its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_insideWindow() {
        final long now = sElapsedRealtimeClock.millis();
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_insideWindow",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS));
        final long nextWindowStartTime = now + HOUR_IN_MILLIS;
        final long nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;

        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(10 * MINUTE_IN_MILLIS); // now + 10 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(20 * MINUTE_IN_MILLIS); // now + 30 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(25 * MINUTE_IN_MILLIS); // now + 55 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        // Shifted because it's close to the end of the window.
        assertEquals(nextWindowStartTime + 5 * MINUTE_IN_MILLIS,
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(4 * MINUTE_IN_MILLIS); // now + 59 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        // Shifted because it's close to the end of the window.
        assertEquals(nextWindowStartTime + 9 * MINUTE_IN_MILLIS,
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with an extra delay and correct deadline constraint if the periodic job is completed near the
     * end of its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_closeToEndOfWindow() {
        JobStatus frequentJob = createJobStatus(
                "testGetRescheduleJobForPeriodic_closeToEndOfWindow",
                createJobInfo().setPeriodic(15 * MINUTE_IN_MILLIS));
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + 15 * MINUTE_IN_MILLIS;
        long nextWindowEndTime = now + 30 * MINUTE_IN_MILLIS;

        // At the beginning of the window. Next window should be unaffected.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(frequentJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Halfway through window. Next window should be unaffected.
        advanceElapsedClock((long) (7.5 * MINUTE_IN_MILLIS));
        rescheduledJob = mService.getRescheduleJobForPeriodic(frequentJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window start time should be shifted slightly.
        advanceElapsedClock(6 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(frequentJob);
        assertEquals(nextWindowStartTime + MINUTE_IN_MILLIS,
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        JobStatus mediumJob = createJobStatus("testGetRescheduleJobForPeriodic_closeToEndOfWindow",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS));
        now = sElapsedRealtimeClock.millis();
        nextWindowStartTime = now + HOUR_IN_MILLIS;
        nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;

        // At the beginning of the window. Next window should be unaffected.
        rescheduledJob = mService.getRescheduleJobForPeriodic(mediumJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Halfway through window. Next window should be unaffected.
        advanceElapsedClock(30 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(mediumJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // At the edge 1/6 of window. Next window should be unaffected.
        advanceElapsedClock(20 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(mediumJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window start time should be shifted slightly.
        advanceElapsedClock(6 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(mediumJob);
        assertEquals(nextWindowStartTime + (6 * MINUTE_IN_MILLIS),
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        JobStatus longJob = createJobStatus("testGetRescheduleJobForPeriodic_closeToEndOfWindow",
                createJobInfo().setPeriodic(6 * HOUR_IN_MILLIS));
        now = sElapsedRealtimeClock.millis();
        nextWindowStartTime = now + 6 * HOUR_IN_MILLIS;
        nextWindowEndTime = now + 12 * HOUR_IN_MILLIS;

        // At the beginning of the window. Next window should be unaffected.
        rescheduledJob = mService.getRescheduleJobForPeriodic(longJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Halfway through window. Next window should be unaffected.
        advanceElapsedClock(3 * HOUR_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(longJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // At the edge 1/6 of window. Next window should be unaffected.
        advanceElapsedClock(2 * HOUR_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(longJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window should be unaffected since we're over the shift cap.
        advanceElapsedClock(15 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(longJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window start time should be shifted slightly.
        advanceElapsedClock(30 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(longJob);
        assertEquals(nextWindowStartTime + (30 * MINUTE_IN_MILLIS),
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Flex duration close to period duration.
        JobStatus gameyFlex = createJobStatus("testGetRescheduleJobForPeriodic_closeToEndOfWindow",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 59 * MINUTE_IN_MILLIS));
        now = sElapsedRealtimeClock.millis();
        nextWindowStartTime = now + HOUR_IN_MILLIS + MINUTE_IN_MILLIS;
        nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;
        advanceElapsedClock(MINUTE_IN_MILLIS);

        // At the beginning of the window. Next window should be unaffected.
        rescheduledJob = mService.getRescheduleJobForPeriodic(gameyFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Halfway through window. Next window should be unaffected.
        advanceElapsedClock(29 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(gameyFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // At the edge 1/6 of window. Next window should be unaffected.
        advanceElapsedClock(20 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(gameyFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window start time should be shifted slightly.
        advanceElapsedClock(6 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(gameyFlex);
        assertEquals(nextWindowStartTime + (5 * MINUTE_IN_MILLIS),
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Very short flex duration compared to period duration.
        JobStatus superFlex = createJobStatus("testGetRescheduleJobForPeriodic_closeToEndOfWindow",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 10 * MINUTE_IN_MILLIS));
        now = sElapsedRealtimeClock.millis();
        nextWindowStartTime = now + HOUR_IN_MILLIS + 50 * MINUTE_IN_MILLIS;
        nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;
        advanceElapsedClock(MINUTE_IN_MILLIS);

        // At the beginning of the window. Next window should be unaffected.
        rescheduledJob = mService.getRescheduleJobForPeriodic(superFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Halfway through window. Next window should be unaffected.
        advanceElapsedClock(29 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(superFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // At the edge 1/6 of window. Next window should be unaffected.
        advanceElapsedClock(20 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(superFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // In last 1/6 of window. Next window should be unaffected since the flex duration pushes
        // the next window start time far enough away.
        advanceElapsedClock(6 * MINUTE_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(superFlex);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job with a custom flex
     * setting is completed and rescheduled while run in its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_insideWindow_flex() {
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_insideWindow_flex",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 30 * MINUTE_IN_MILLIS));
        // First window starts 30 minutes from now.
        advanceElapsedClock(30 * MINUTE_IN_MILLIS);
        final long now = sElapsedRealtimeClock.millis();
        final long nextWindowStartTime = now + HOUR_IN_MILLIS;
        final long nextWindowEndTime = now + 90 * MINUTE_IN_MILLIS;

        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(10 * MINUTE_IN_MILLIS); // now + 10 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(15 * MINUTE_IN_MILLIS); // now + 25 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(4 * MINUTE_IN_MILLIS); // now + 29 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job failed but then ran
     * successfully and was rescheduled while run in its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_insideWindow_failedJob() {
        final long now = sElapsedRealtimeClock.millis();
        final long nextWindowStartTime = now + HOUR_IN_MILLIS;
        final long nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_insideWindow_failedJob",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS));
        JobStatus failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);

        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(5 * MINUTE_IN_MILLIS); // now + 5 minutes
        failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        advanceElapsedClock(5 * MINUTE_IN_MILLIS); // now + 10 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(35 * MINUTE_IN_MILLIS); // now + 45 minutes
        failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        advanceElapsedClock(10 * MINUTE_IN_MILLIS); // now + 55 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        // Shifted because it's close to the end of the window.
        assertEquals(nextWindowStartTime + 5 * MINUTE_IN_MILLIS,
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(2 * MINUTE_IN_MILLIS); // now + 57 minutes
        failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        advanceElapsedClock(2 * MINUTE_IN_MILLIS); // now + 59 minutes

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        // Shifted because it's close to the end of the window.
        assertEquals(nextWindowStartTime + 9 * MINUTE_IN_MILLIS,
                rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job is completed and
     * rescheduled when run after its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_outsideWindow() {
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_outsideWindow",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS));
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + HOUR_IN_MILLIS;
        long nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;

        advanceElapsedClock(HOUR_IN_MILLIS + MINUTE_IN_MILLIS);
        // Say the job ran at the very end of its previous window. The intended JSS behavior is to
        // have consistent windows, so the new window should start as soon as the previous window
        // ended and end PERIOD time after the previous window ended.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(2 * HOUR_IN_MILLIS);
        // Say that the job ran at this point, possibly due to device idle.
        // The next window should be consistent (start and end at the time it would have had the job
        // run normally in previous windows).
        nextWindowStartTime += 2 * HOUR_IN_MILLIS;
        nextWindowEndTime += 2 * HOUR_IN_MILLIS;

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job with a custom flex
     * setting is completed and rescheduled when run after its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_outsideWindow_flex() {
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_outsideWindow_flex",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 30 * MINUTE_IN_MILLIS));
        // First window starts 30 minutes from now.
        advanceElapsedClock(30 * MINUTE_IN_MILLIS);
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + HOUR_IN_MILLIS;
        long nextWindowEndTime = now + 90 * MINUTE_IN_MILLIS;

        advanceElapsedClock(31 * MINUTE_IN_MILLIS);
        // Say the job ran at the very end of its previous window. The intended JSS behavior is to
        // have consistent windows, so the new window should start as soon as the previous window
        // ended and end PERIOD time after the previous window ended.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 5 minutes before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        advanceElapsedClock(24 * MINUTE_IN_MILLIS);
        nextWindowStartTime += HOUR_IN_MILLIS;
        nextWindowEndTime += HOUR_IN_MILLIS;
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(2 * HOUR_IN_MILLIS + 10 * MINUTE_IN_MILLIS);
        // Say that the job ran at this point, possibly due to device idle.
        // The next window should be consistent (start and end at the time it would have had the job
        // run normally in previous windows).
        nextWindowStartTime += 2 * HOUR_IN_MILLIS;
        nextWindowEndTime += 2 * HOUR_IN_MILLIS;

        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job failed but then ran
     * successfully and was rescheduled when run after its expected running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_outsideWindow_failedJob() {
        JobStatus job = createJobStatus("testGetRescheduleJobForPeriodic_outsideWindow_failedJob",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS));
        JobStatus failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + HOUR_IN_MILLIS;
        long nextWindowEndTime = now + 2 * HOUR_IN_MILLIS;

        advanceElapsedClock(HOUR_IN_MILLIS + MINUTE_IN_MILLIS);
        // Say the job ran at the very end of its previous window. The intended JSS behavior is to
        // have consistent windows, so the new window should start as soon as the previous window
        // ended and end PERIOD time after the previous window ended.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(2 * HOUR_IN_MILLIS);
        // Say that the job ran at this point, possibly due to device idle.
        // The next window should be consistent (start and end at the time it would have had the job
        // run normally in previous windows).
        nextWindowStartTime += 2 * HOUR_IN_MILLIS;
        nextWindowEndTime += 2 * HOUR_IN_MILLIS;

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    /**
     * Confirm that {@link JobSchedulerService#getRescheduleJobForPeriodic(JobStatus)} returns a job
     * with the correct delay and deadline constraints if the periodic job with a custom flex
     * setting failed but then ran successfully and was rescheduled when run after its expected
     * running window.
     */
    @Test
    public void testGetRescheduleJobForPeriodic_outsideWindow_flex_failedJob() {
        JobStatus job = createJobStatus(
                "testGetRescheduleJobForPeriodic_outsideWindow_flex_failedJob",
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 30 * MINUTE_IN_MILLIS));
        JobStatus failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        // First window starts 30 minutes from now.
        advanceElapsedClock(30 * MINUTE_IN_MILLIS);
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + HOUR_IN_MILLIS;
        long nextWindowEndTime = now + 90 * MINUTE_IN_MILLIS;

        advanceElapsedClock(31 * MINUTE_IN_MILLIS);
        // Say the job ran at the very end of its previous window. The intended JSS behavior is to
        // have consistent windows, so the new window should start as soon as the previous window
        // ended and end PERIOD time after the previous window ended.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 5 minutes before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        advanceElapsedClock(24 * MINUTE_IN_MILLIS);
        nextWindowStartTime += HOUR_IN_MILLIS;
        nextWindowEndTime += HOUR_IN_MILLIS;
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(2 * HOUR_IN_MILLIS);
        // Say that the job ran at this point, possibly due to device idle.
        // The next window should be consistent (start and end at the time it would have had the job
        // run normally in previous windows).
        nextWindowStartTime += 2 * HOUR_IN_MILLIS;
        nextWindowEndTime += 2 * HOUR_IN_MILLIS;

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    @Test
    public void testGetRescheduleJobForPeriodic_outsideWindow_flex_failedJob_longPeriod() {
        JobStatus job = createJobStatus(
                "testGetRescheduleJobForPeriodic_outsideWindow_flex_failedJob_longPeriod",
                createJobInfo().setPeriodic(7 * DAY_IN_MILLIS, 9 * HOUR_IN_MILLIS));
        JobStatus failedJob = mService.getRescheduleJobForFailureLocked(job,
                JobParameters.STOP_REASON_UNDEFINED,
                JobParameters.INTERNAL_STOP_REASON_SUCCESSFUL_FINISH);
        // First window starts 6.625 days from now.
        advanceElapsedClock(6 * DAY_IN_MILLIS + 15 * HOUR_IN_MILLIS);
        long now = sElapsedRealtimeClock.millis();
        long nextWindowStartTime = now + 7 * DAY_IN_MILLIS;
        long nextWindowEndTime = nextWindowStartTime + 9 * HOUR_IN_MILLIS;

        advanceElapsedClock(6 * HOUR_IN_MILLIS + MINUTE_IN_MILLIS);
        // Say the job ran at the very end of its previous window. The intended JSS behavior is to
        // have consistent windows, so the new window should start as soon as the previous window
        // ended and end PERIOD time after the previous window ended.
        JobStatus rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(DAY_IN_MILLIS);
        // Say the job ran a day late. Since the period is massive compared to the flex, JSS should
        // put the rescheduled job in the original window.
        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 1 day before the start of the next window. Given the large period, respect the original
        // next window.
        advanceElapsedClock(nextWindowStartTime - sElapsedRealtimeClock.millis() - DAY_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 1 hour before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        long oneHourBeforeNextWindow =
                nextWindowStartTime - sElapsedRealtimeClock.millis() - HOUR_IN_MILLIS;
        long fiveMinsBeforeNextWindow =
                nextWindowStartTime - sElapsedRealtimeClock.millis() - 5 * MINUTE_IN_MILLIS;
        advanceElapsedClock(oneHourBeforeNextWindow);
        nextWindowStartTime += 7 * DAY_IN_MILLIS;
        nextWindowEndTime += 7 * DAY_IN_MILLIS;
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 5 minutes before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        advanceElapsedClock(fiveMinsBeforeNextWindow);
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        advanceElapsedClock(14 * DAY_IN_MILLIS);
        // Say that the job ran at this point, probably because the phone was off the entire time.
        // The next window should be consistent (start and end at the time it would have had the job
        // run normally in previous windows).
        nextWindowStartTime += 14 * DAY_IN_MILLIS;
        nextWindowEndTime += 14 * DAY_IN_MILLIS;

        rescheduledJob = mService.getRescheduleJobForPeriodic(failedJob);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // Test original job again but with a huge delay from the original execution window

        // 1 day before the start of the next window. Given the large period, respect the original
        // next window.
        advanceElapsedClock(nextWindowStartTime - sElapsedRealtimeClock.millis() - DAY_IN_MILLIS);
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 1 hour before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        oneHourBeforeNextWindow =
                nextWindowStartTime - sElapsedRealtimeClock.millis() - HOUR_IN_MILLIS;
        fiveMinsBeforeNextWindow =
                nextWindowStartTime - sElapsedRealtimeClock.millis() - 5 * MINUTE_IN_MILLIS;
        advanceElapsedClock(oneHourBeforeNextWindow);
        nextWindowStartTime += 7 * DAY_IN_MILLIS;
        nextWindowEndTime += 7 * DAY_IN_MILLIS;
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());

        // 5 minutes before the start of the next window. It's too close to the next window, so the
        // returned job should be for the window after.
        advanceElapsedClock(fiveMinsBeforeNextWindow);
        rescheduledJob = mService.getRescheduleJobForPeriodic(job);
        assertEquals(nextWindowStartTime, rescheduledJob.getEarliestRunTime());
        assertEquals(nextWindowEndTime, rescheduledJob.getLatestRunTimeElapsed());
    }

    @Test
    public void testBatteryStateTrackerRegistersForImportantIntents() {
        verify(mContext).registerReceiver(any(), ArgumentMatchers.argThat(filter -> true
                && filter.hasAction(BatteryManager.ACTION_CHARGING)
                && filter.hasAction(BatteryManager.ACTION_DISCHARGING)
                && filter.hasAction(Intent.ACTION_BATTERY_LEVEL_CHANGED)
                && filter.hasAction(Intent.ACTION_BATTERY_LOW)
                && filter.hasAction(Intent.ACTION_BATTERY_OKAY)
                && filter.hasAction(Intent.ACTION_POWER_CONNECTED)
                && filter.hasAction(Intent.ACTION_POWER_DISCONNECTED)));
    }

    @Test
    public void testIsCharging_standardChargingIntent() {
        JobSchedulerService.BatteryStateTracker tracker = mService.mBatteryStateTracker;

        Intent chargingIntent = new Intent(BatteryManager.ACTION_CHARGING);
        Intent dischargingIntent = new Intent(BatteryManager.ACTION_DISCHARGING);
        tracker.onReceive(mContext, dischargingIntent);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        tracker.onReceive(mContext, chargingIntent);
        assertTrue(tracker.isCharging());
        assertTrue(mService.isBatteryCharging());

        tracker.onReceive(mContext, dischargingIntent);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());
    }

    @Test
    public void testIsCharging_adaptiveCharging_batteryTooLow() {
        JobSchedulerService.BatteryStateTracker tracker = mService.mBatteryStateTracker;

        tracker.onReceive(mContext, new Intent(BatteryManager.ACTION_DISCHARGING));
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(15);
        setChargingPolicy(BatteryManager.CHARGING_POLICY_ADAPTIVE_AC);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        tracker.onReceive(mContext, new Intent(Intent.ACTION_POWER_CONNECTED));

        setBatteryLevel(70);
        assertTrue(tracker.isCharging());
        assertTrue(mService.isBatteryCharging());
    }

    @Test
    public void testIsCharging_adaptiveCharging_chargeBelowThreshold() {
        JobSchedulerService.BatteryStateTracker tracker = mService.mBatteryStateTracker;

        setChargingPolicy(BatteryManager.CHARGING_POLICY_ADAPTIVE_AC);
        tracker.onReceive(mContext, new Intent(Intent.ACTION_POWER_CONNECTED));
        setBatteryLevel(5);

        tracker.onReceive(mContext, new Intent(BatteryManager.ACTION_CHARGING));
        assertTrue(tracker.isCharging());
        assertTrue(mService.isBatteryCharging());

        for (int level = 5; level < 80; ++level) {
            setBatteryLevel(level);
            assertTrue(tracker.isCharging());
            assertTrue(mService.isBatteryCharging());
        }
    }

    @Test
    public void testIsCharging_adaptiveCharging_dischargeAboveThreshold() {
        JobSchedulerService.BatteryStateTracker tracker = mService.mBatteryStateTracker;

        setChargingPolicy(BatteryManager.CHARGING_POLICY_ADAPTIVE_AC);
        tracker.onReceive(mContext, new Intent(Intent.ACTION_POWER_CONNECTED));
        setBatteryLevel(80);

        tracker.onReceive(mContext, new Intent(BatteryManager.ACTION_DISCHARGING));
        assertTrue(tracker.isCharging());
        assertTrue(mService.isBatteryCharging());

        for (int level = 80; level > 60; --level) {
            setBatteryLevel(level);
            assertEquals(level >= 70, tracker.isCharging());
            assertEquals(level >= 70, mService.isBatteryCharging());
        }
    }

    @Test
    public void testIsCharging_adaptiveCharging_notPluggedIn() {
        JobSchedulerService.BatteryStateTracker tracker = mService.mBatteryStateTracker;

        tracker.onReceive(mContext, new Intent(Intent.ACTION_POWER_DISCONNECTED));
        tracker.onReceive(mContext, new Intent(BatteryManager.ACTION_DISCHARGING));
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(15);
        setChargingPolicy(BatteryManager.CHARGING_POLICY_ADAPTIVE_AC);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(50);
        setChargingPolicy(BatteryManager.CHARGING_POLICY_ADAPTIVE_AC);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(70);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(95);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());

        setBatteryLevel(100);
        assertFalse(tracker.isCharging());
        assertFalse(mService.isBatteryCharging());
    }

    /** Tests that connectivity job batching works as expected. */
    private Network setupConnectivityTestEnvironment(JobSchedulerService service) {
        spyOn(service);
        doReturn(false).when(service).evaluateControllerStatesLocked(any());
        doNothing().when(service).noteJobsPending(any());
        doReturn(true).when(service).isReadyToBeExecutedLocked(any(), anyBoolean());
        ConnectivityController connectivityController = service.getConnectivityController();
        spyOn(connectivityController);
        advanceElapsedClock(24 * HOUR_IN_MILLIS);

        service.mConstants.CONN_TRANSPORT_BATCH_THRESHOLD.clear();
        service.mConstants.CONN_TRANSPORT_BATCH_THRESHOLD
                .put(NetworkCapabilities.TRANSPORT_CELLULAR, 5);
        service.mConstants.CONN_MAX_CONNECTIVITY_JOB_BATCH_DELAY_MS = HOUR_IN_MILLIS;

        final Network network = mock(Network.class);
        NetworkCapabilities capabilities = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build();
        doReturn(capabilities).when(connectivityController).getNetworkCapabilities(network);
        doReturn(false).when(connectivityController).isNetworkInStateForJobRunLocked(any());
        return network;
    }

    /** Tests that connectivity job batching works as expected. */
    @Test
    @EnableFlags(FLAG_BATCH_CONNECTIVITY_JOBS_PER_NETWORK)
    public void testConnectivityJobBatching() {
        final Network network = setupConnectivityTestEnvironment(mService);
        mService.mConstants.CONN_TRANSPORT_BATCH_THRESHOLD
                .put(NetworkCapabilities.TRANSPORT_WIFI, 2);

        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                mService.new MaybeReadyJobQueuePolicyApplier();
        ConnectivityController connectivityController = mService.getConnectivityController();

        // Not enough connectivity jobs to run.
        mService.getPendingJobQueue().clear();
        NetworkCapabilities capabilities = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build();
        ArraySet<JobStatus> jobs = new ArraySet<>();
        for (int i = 0; i < 4; ++i) {
            JobStatus job = createJobStatus(
                    "testConnectivityJobBatching",
                    createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
            job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
            job.network = network;
            jobs.add(job);
        }
        maybeQueueFunctor.applyPolicyTo(jobs);
        for (JobStatus job : jobs) {
            assertEquals(sElapsedRealtimeClock.millis(), job.getFirstForceBatchedTimeElapsed());
        }
        assertEquals(0, mService.getPendingJobQueue().size());

        // Not enough connectivity jobs to run, but the network is already active
        mService.getPendingJobQueue().clear();
        doReturn(capabilities).when(connectivityController).getNetworkCapabilities(network);
        doReturn(true).when(connectivityController).isNetworkInStateForJobRunLocked(any());
        ArraySet<JobStatus> jobs2 = new ArraySet<>();
        for (int i = 0; i < 4; ++i) {
            JobStatus job = createJobStatus(
                    "testConnectivityJobBatching",
                    createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
            job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
            job.network = network;
            jobs2.add(job);
        }
        maybeQueueFunctor.applyPolicyTo(jobs2);
        for (JobStatus job : jobs2) {
            assertEquals(0, job.getFirstForceBatchedTimeElapsed());
        }
        assertEquals(4, mService.getPendingJobQueue().size());

        // Enough connectivity jobs to run.
        mService.getPendingJobQueue().clear();
        capabilities = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build();
        doReturn(capabilities).when(connectivityController).getNetworkCapabilities(network);
        doReturn(false).when(connectivityController).isNetworkInStateForJobRunLocked(any());
        ArraySet<JobStatus> jobs3 = new ArraySet<>();
        for (int i = 0; i < 3; ++i) {
            JobStatus job = createJobStatus(
                    "testConnectivityJobBatching",
                    createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
            job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
            job.network = network;
            jobs3.add(job);
        }
        maybeQueueFunctor.applyPolicyTo(jobs3);
        for (JobStatus job : jobs3) {
            assertEquals(sElapsedRealtimeClock.millis(), job.getFirstForceBatchedTimeElapsed());
        }
        assertEquals(3, mService.getPendingJobQueue().size());

        // Not enough connectivity jobs to run, but a non-batched job saves the day.
        mService.getPendingJobQueue().clear();
        JobStatus runningJob = createJobStatus(
                "testConnectivityJobBatching",
                createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        runningJob.network = network;
        doReturn(true).when(mService).isCurrentlyRunningLocked(runningJob);
        capabilities = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build();
        doReturn(capabilities).when(connectivityController).getNetworkCapabilities(network);
        ArraySet<JobStatus> jobs4 = new ArraySet<>();
        for (int i = 0; i < 3; ++i) {
            JobStatus job = createJobStatus(
                    "testConnectivityJobBatching",
                    createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
            job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
            job.network = network;
            jobs4.add(job);
        }
        jobs4.add(runningJob);
        maybeQueueFunctor.applyPolicyTo(jobs4);
        assertEquals(3, mService.getPendingJobQueue().size());

        // Not enough connectivity jobs to run, but an old connectivity job saves the day.
        mService.getPendingJobQueue().clear();
        JobStatus oldConnJob = createJobStatus("testConnectivityJobBatching",
                createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        oldConnJob.network = network;
        final long oldBatchTime = sElapsedRealtimeClock.millis()
                - 2 * mService.mConstants.CONN_MAX_CONNECTIVITY_JOB_BATCH_DELAY_MS;
        oldConnJob.setFirstForceBatchedTimeElapsed(oldBatchTime);
        ArraySet<JobStatus> jobs5 = new ArraySet<>();
        for (int i = 0; i < 2; ++i) {
            JobStatus job = createJobStatus(
                    "testConnectivityJobBatching",
                    createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
            job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
            job.network = network;
            jobs5.add(job);
        }
        jobs5.add(oldConnJob);
        maybeQueueFunctor.applyPolicyTo(jobs5);
        assertEquals(oldBatchTime, oldConnJob.getFirstForceBatchedTimeElapsed());
        assertEquals(3, mService.getPendingJobQueue().size());

        // Transport type doesn't have a set threshold. One job should be the default threshold.
        mService.getPendingJobQueue().clear();
        capabilities = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build();
        doReturn(capabilities).when(connectivityController).getNetworkCapabilities(network);
        JobStatus job = createJobStatus(
                "testConnectivityJobBatching",
                createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
        job.network = network;
        maybeQueueFunctor.applyPolicyTo(new ArraySet<>(List.of(job)));
        assertEquals(sElapsedRealtimeClock.millis(), job.getFirstForceBatchedTimeElapsed());
        assertEquals(1, mService.getPendingJobQueue().size());
    }

    private TestJobSchedulerService setUpWearService() throws Exception {
        PackageManager packageManager = mock(PackageManager.class);
        when(packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);
        when(mContext.getPackageManager()).thenReturn(packageManager);

        TestJobSchedulerService wearService = new TestJobSchedulerService(mContext,
                TEST_MAX_JOBS_PER_APP, mJobStore, mMockPerfettoTracer);
        wearService.waitOnAsyncLoadingForTesting();
        return wearService;
    }

    /**
     * Tests that Wear charging batch delay scenario works for connectivity jobs on stable power.
     */
    @Test
    @EnableFlags({FLAG_BATCH_CONNECTIVITY_JOBS_PER_NETWORK, FLAG_WEAR_CHARGING_BATCH_DELAY})
    public void testWearChargingBatchDelay_connectivity_stablePower_delayExpired()
            throws Exception {
        TestJobSchedulerService wearService = setUpWearService();
        final Network network = setupConnectivityTestEnvironment(wearService);
        JobSchedulerService.WearMaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                wearService.new WearMaybeReadyJobQueuePolicyApplier();

        // Watch is charging and battery is not low (stable power).
        // The delay threshold should be WEAR_CHARGING_JOB_BATCH_DELAY_MS (5 minutes).
        doReturn(true).when(wearService).isBatteryCharging();
        doReturn(true).when(wearService).isBatteryNotLow();
        JobStatus job = createJobStatus(
                "testWearChargingBatchDelay_connectivity_stablePower_delayExpired",
                createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
        job.network = network;

        // Set the batch time to 6 minutes ago (expired under 5 mins Wear threshold).
        final long batchTime = sElapsedRealtimeClock.millis() - (6 * MINUTE_IN_MILLIS);
        job.setFirstForceBatchedTimeElapsed(batchTime);

        maybeQueueFunctor.applyPolicyTo(new ArraySet<>(List.of(job)));
        // Since the delay expired (6 mins > 5 mins threshold), it should have run.
        assertEquals(1, wearService.getPendingJobQueue().size());
    }

    /**
     * Tests that Wear charging batch delay does not apply for connectivity jobs if not charging.
     */
    @Test
    @EnableFlags({FLAG_BATCH_CONNECTIVITY_JOBS_PER_NETWORK, FLAG_WEAR_CHARGING_BATCH_DELAY})
    public void testWearChargingBatchDelay_connectivity_notCharging_delayNotExpired()
            throws Exception {
        TestJobSchedulerService wearService = setUpWearService();
        final Network network = setupConnectivityTestEnvironment(wearService);
        JobSchedulerService.WearMaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                wearService.new WearMaybeReadyJobQueuePolicyApplier();

        // Watch is NOT charging.
        // The delay threshold should revert to CONN_MAX_CONNECTIVITY_JOB_BATCH_DELAY_MS (1 hour).
        doReturn(false).when(wearService).isBatteryCharging();
        JobStatus job = createJobStatus(
                "testWearChargingBatchDelay_connectivity_notCharging_delayNotExpired",
                createJobInfo().setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY));
        job.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
        job.network = network;

        // Set the batch time to 6 minutes ago (not expired under 1 hour threshold).
        final long batchTime = sElapsedRealtimeClock.millis() - (6 * MINUTE_IN_MILLIS);
        job.setFirstForceBatchedTimeElapsed(batchTime);

        maybeQueueFunctor.applyPolicyTo(new ArraySet<>(List.of(job)));
        // Since the delay did not expire (6 mins < 1 hour threshold), it should NOT run.
        assertEquals(0, wearService.getPendingJobQueue().size());
    }

    private JobSchedulerService.MaybeReadyJobQueuePolicyApplier setupRareJobBatchingTest() {
        spyOn(mService);
        doReturn(false).when(mService).evaluateControllerStatesLocked(any());
        doNothing().when(mService).noteJobsPending(any());
        doReturn(true).when(mService).isReadyToBeExecutedLocked(any(), anyBoolean());
        advanceElapsedClock(24 * HOUR_IN_MILLIS);

        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                mService.new MaybeReadyJobQueuePolicyApplier();
        mService.mConstants.MIN_READY_NON_ACTIVE_JOBS_COUNT = 5;
        mService.mConstants.MAX_NON_ACTIVE_JOB_BATCH_DELAY_MS = HOUR_IN_MILLIS;

        return maybeQueueFunctor;
    }

    /** Tests that rare job batching holds jobs back when not enough are ready. */
    @Test
    public void testRareJobBatching_notEnoughJobs() {
        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                setupRareJobBatchingTest();

        ArraySet<JobStatus> rareJobs = new ArraySet<>();
        for (int i = 0; i < mService.mConstants.MIN_READY_NON_ACTIVE_JOBS_COUNT / 2; ++i) {
            JobStatus job = createJobStatus("testRareJobBatching_notEnoughJobs", createJobInfo());
            job.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
            rareJobs.add(job);
        }
        maybeQueueFunctor.applyPolicyTo(rareJobs);
        for (JobStatus job : rareJobs) {
            assertEquals(sElapsedRealtimeClock.millis(), job.getFirstForceBatchedTimeElapsed());
        }

        assertEquals(0, mService.getPendingJobQueue().size());
    }

    /** Tests that rare job batching releases jobs when enough are ready. */
    @Test
    public void testRareJobBatching_enoughJobs() {
        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                setupRareJobBatchingTest();

        ArraySet<JobStatus> rareJobs = new ArraySet<>();
        for (int i = 0; i < mService.mConstants.MIN_READY_NON_ACTIVE_JOBS_COUNT; ++i) {
            JobStatus job = createJobStatus("testRareJobBatching_enoughJobs", createJobInfo());
            job.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
            rareJobs.add(job);
        }
        maybeQueueFunctor.applyPolicyTo(rareJobs);
        for (JobStatus job : rareJobs) {
            assertEquals(sElapsedRealtimeClock.millis(), job.getFirstForceBatchedTimeElapsed());
        }

        assertEquals(5, mService.getPendingJobQueue().size());
    }

    /**
     * Tests that rare job batching works as expected.
     */
    @Test
    public void testRareJobBatching_activeJobSavesTheDay_activeBatchingDisabled() {
        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                setupRareJobBatchingTest();

        // Not enough RARE jobs to run, but a non-batched job saves the day.
        JobStatus activeJob = createJobStatus("testRareJobBatching_activeJobSavesTheDay",
                createJobInfo());
        activeJob.setStandbyBucket(ACTIVE_INDEX, UsageStatsManager.REASON_MAIN_USAGE);
        ArraySet<JobStatus> rareJobs = new ArraySet<>();
        for (int i = 0; i < mService.mConstants.MIN_READY_NON_ACTIVE_JOBS_COUNT / 2; ++i) {
            JobStatus job = createJobStatus("testRareJobBatching_activeJobSavesTheDay",
                    createJobInfo());
            job.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
            rareJobs.add(job);
        }
        rareJobs.add(activeJob);
        maybeQueueFunctor.applyPolicyTo(rareJobs);
        assertEquals(3, mService.getPendingJobQueue().size());
    }

    /**
     * Tests that rare job batching works as expected when an old RARE job saves the day.
     */
    @Test
    public void testRareJobBatching_oldRareJobSavesTheDay_activeBatchingDisabled() {
        JobSchedulerService.MaybeReadyJobQueuePolicyApplier maybeQueueFunctor =
                setupRareJobBatchingTest();

        // Not enough RARE jobs to run, but an old RARE job saves the day.
        JobStatus oldRareJob = createJobStatus("testRareJobBatching_oldRareJobSavesTheDay",
                createJobInfo());
        oldRareJob.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
        final long oldBatchTime = sElapsedRealtimeClock.millis()
                - 2 * mService.mConstants.MAX_NON_ACTIVE_JOB_BATCH_DELAY_MS;
        oldRareJob.setFirstForceBatchedTimeElapsed(oldBatchTime);
        ArraySet<JobStatus> rareJobs = new ArraySet<>();
        for (int i = 0; i < mService.mConstants.MIN_READY_NON_ACTIVE_JOBS_COUNT / 2; ++i) {
            JobStatus job = createJobStatus("testRareJobBatching_oldRareJobSavesTheDay",
                    createJobInfo());
            job.setStandbyBucket(RARE_INDEX, REASON_MAIN_TIMEOUT);
            rareJobs.add(job);
        }
        rareJobs.add(oldRareJob);
        maybeQueueFunctor.applyPolicyTo(rareJobs);
        assertEquals(oldBatchTime, oldRareJob.getFirstForceBatchedTimeElapsed());
        assertEquals(3, mService.getPendingJobQueue().size());
    }

    /** Tests that jobs scheduled by the app itself are counted towards scheduling limits. */
    @Test
    public void testScheduleLimiting_RegularSchedule_Blocked() {
        mService.mConstants.ENABLE_API_QUOTAS = true;
        mService.mConstants.API_QUOTA_SCHEDULE_COUNT = 300;
        mService.mConstants.API_QUOTA_SCHEDULE_WINDOW_MS = 300000;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = true;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(true).build();
        for (int i = 0; i < 500; ++i) {
            final int expected =
                    i < 300 ? JobScheduler.RESULT_SUCCESS : JobScheduler.RESULT_FAILURE;
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    expected,
                    mService.scheduleAsPackage(job, null, TEST_UID, null, 0, "JSSTest", ""));
        }
    }

    /**
     * Tests that jobs scheduled by the app itself succeed even if the app is above the scheduling
     * limit.
     */
    @Test
    public void testScheduleLimiting_RegularSchedule_Allowed() {
        mService.mConstants.ENABLE_API_QUOTAS = true;
        mService.mConstants.API_QUOTA_SCHEDULE_COUNT = 300;
        mService.mConstants.API_QUOTA_SCHEDULE_WINDOW_MS = 300000;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = false;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(true).build();
        for (int i = 0; i < 500; ++i) {
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(job, null, TEST_UID, null, 0, "JSSTest", ""));
        }
    }

    /**
     * Tests that jobs scheduled through a proxy (eg. system server) don't count towards scheduling
     * limits.
     */
    @Test
    public void testScheduleLimiting_Proxy_CountTowardsLimit() {
        mService.mConstants.ENABLE_API_QUOTAS = true;
        mService.mConstants.API_QUOTA_SCHEDULE_COUNT = 300;
        mService.mConstants.API_QUOTA_SCHEDULE_WINDOW_MS = 300000;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = true;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(true).build();
        for (int i = 0; i < 500; ++i) {
            final int expected =
                    i < 300 ? JobScheduler.RESULT_SUCCESS : JobScheduler.RESULT_FAILURE;
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    expected,
                    mService.scheduleAsPackage(job, null, TEST_UID, "proxied.package", 0, "JSSTest",
                            ""));
        }
    }

    /**
     * Tests that jobs scheduled by an app for itself as if through a proxy are counted towards
     * scheduling limits.
     */
    @Test
    public void testScheduleLimiting_SelfProxy() {
        mService.mConstants.ENABLE_API_QUOTAS = true;
        mService.mConstants.API_QUOTA_SCHEDULE_COUNT = 300;
        mService.mConstants.API_QUOTA_SCHEDULE_WINDOW_MS = 300000;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = true;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(true).build();
        for (int i = 0; i < 500; ++i) {
            final int expected =
                    i < 300 ? JobScheduler.RESULT_SUCCESS : JobScheduler.RESULT_FAILURE;
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    expected,
                    mService.scheduleAsPackage(job, null, TEST_UID,
                            job.getService().getPackageName(),
                            0, "JSSTest", ""));
        }
    }

    /**
     * Tests that the number of persisted JobWorkItems is capped.
     */
    @Test
    public void testScheduleLimiting_JobWorkItems_Nonpersisted() {
        mService.mConstants.MAX_NUM_PERSISTED_JOB_WORK_ITEMS = 500;
        mService.mConstants.ENABLE_API_QUOTAS = false;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = false;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(false).build();
        final JobWorkItem item = new JobWorkItem.Builder().build();
        for (int i = 0; i < 1000; ++i) {
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(job, item, TEST_UID,
                            job.getService().getPackageName(),
                            0, "JSSTest", ""));
        }
    }

    /**
     * Tests that the number of persisted JobWorkItems is capped.
     */
    @Test
    public void testScheduleLimiting_JobWorkItems_Persisted() {
        mService.mConstants.MAX_NUM_PERSISTED_JOB_WORK_ITEMS = 500;
        mService.mConstants.ENABLE_API_QUOTAS = false;
        mService.mConstants.API_QUOTA_SCHEDULE_THROW_EXCEPTION = false;
        mService.mConstants.API_QUOTA_SCHEDULE_RETURN_FAILURE_RESULT = false;
        mService.updateQuotaTracker();
        mService.resetScheduleQuota();

        final JobInfo job = createJobInfo().setPersisted(true).build();
        final JobWorkItem item = new JobWorkItem.Builder().build();
        for (int i = 0; i < 500; ++i) {
            assertEquals("Got unexpected result for schedule #" + (i + 1),
                    JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(job, item, TEST_UID,
                            job.getService().getPackageName(),
                            0, "JSSTest", ""));
        }
        try {
            mService.scheduleAsPackage(job, item, TEST_UID, job.getService().getPackageName(),
                    0, "JSSTest", "");
            fail("Added more items than allowed");
        } catch (IllegalStateException expected) {
            // Success
        }
    }

    /** Tests that jobs are removed from the pending list if the user stops the app. */
    @Test
    public void testUserStopRemovesPending_withPendingJobReasonsApi() {
        spyOn(mService);

        JobStatus job1a = createJobStatus("testUserStopRemovesPending",
                createJobInfo(1), 1, "pkg1");
        JobStatus job1b = createJobStatus("testUserStopRemovesPending",
                createJobInfo(2), 1, "pkg1");
        JobStatus job2a = createJobStatus("testUserStopRemovesPending",
                createJobInfo(1), 2, "pkg2");
        JobStatus job2b = createJobStatus("testUserStopRemovesPending",
                createJobInfo(2), 2, "pkg2");
        doReturn(1).when(mPackageManagerInternal).getPackageUid("pkg1", 0, 0);
        doReturn(11).when(mPackageManagerInternal).getPackageUid("pkg1", 0, 1);
        doReturn(2).when(mPackageManagerInternal).getPackageUid("pkg2", 0, 0);

        mService.getPendingJobQueue().clear();
        mService.getPendingJobQueue().add(job1a);
        mService.getPendingJobQueue().add(job1b);
        mService.getPendingJobQueue().add(job2a);
        mService.getPendingJobQueue().add(job2b);
        mService.getJobStore().add(job1a);
        mService.getJobStore().add(job1b);
        mService.getJobStore().add(job2a);
        mService.getJobStore().add(job2b);

        mService.notePendingUserRequestedAppStopInternal("pkg1", 1, "test");
        assertEquals(4, mService.getPendingJobQueue().size());
        assertTrue(mService.getPendingJobQueue().contains(job1a));
        assertTrue(mService.getPendingJobQueue().contains(job1b));
        assertTrue(mService.getPendingJobQueue().contains(job2a));
        assertTrue(mService.getPendingJobQueue().contains(job2b));

        mService.notePendingUserRequestedAppStopInternal("pkg1", 0, "test");
        assertEquals(2, mService.getPendingJobQueue().size());
        assertFalse(mService.getPendingJobQueue().contains(job1a));
        assertEquals(JobScheduler.PENDING_JOB_REASON_USER, mService.getPendingJobReasons(job1a)[0]);
        assertFalse(mService.getPendingJobQueue().contains(job1b));
        assertEquals(JobScheduler.PENDING_JOB_REASON_USER, mService.getPendingJobReasons(job1b)[0]);
        assertTrue(mService.getPendingJobQueue().contains(job2a));
        assertTrue(mService.getPendingJobQueue().contains(job2b));

        mService.notePendingUserRequestedAppStopInternal("pkg2", 0, "test");
        assertEquals(0, mService.getPendingJobQueue().size());
        assertFalse(mService.getPendingJobQueue().contains(job1a));
        assertFalse(mService.getPendingJobQueue().contains(job1b));
        assertFalse(mService.getPendingJobQueue().contains(job2a));
        assertEquals(JobScheduler.PENDING_JOB_REASON_USER, mService.getPendingJobReasons(job2a)[0]);
        assertFalse(mService.getPendingJobQueue().contains(job2b));
        assertEquals(JobScheduler.PENDING_JOB_REASON_USER, mService.getPendingJobReasons(job2b)[0]);
    }

    /**
     * Unit tests {@link JobSchedulerService#checkIfRestricted(JobStatus)} with single {@link
     * JobRestriction} registered.
     */
    @Test
    public void testCheckIfRestrictedSingleRestriction() {
        int bias = JobInfo.BIAS_BOUND_FOREGROUND_SERVICE;
        JobStatus fgsJob =
                createJobStatus(
                        "testCheckIfRestrictedSingleRestriction", createJobInfo(1).setBias(bias));
        ThermalStatusRestriction mockThermalStatusRestriction =
                mock(ThermalStatusRestriction.class);
        mService.mJobRestrictions.clear();
        mService.mJobRestrictions.add(mockThermalStatusRestriction);
        when(mockThermalStatusRestriction.isJobRestricted(fgsJob, bias)).thenReturn(true);

        synchronized (mService.mLock) {
            assertEquals(mService.checkIfRestricted(fgsJob), mockThermalStatusRestriction);
        }

        when(mockThermalStatusRestriction.isJobRestricted(fgsJob, bias)).thenReturn(false);
        synchronized (mService.mLock) {
            assertNull(mService.checkIfRestricted(fgsJob));
        }
    }

    /**
     * Test that a non-running job gets the correct thermal pending reason
     * when it's restricted by thermal conditions.
     */
    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testPendingReason_Thermal() {
        final JobStatus job = JobStatus.createFromJobInfo(
                new JobInfo.Builder(1, new ComponentName("foo", "bar")).build(),
                1000, "foo", 0, "test", "test");
        final JobStatus jobSpy = spy(job);

        ThermalStatusRestriction mockThermalStatusRestriction =
                mock(ThermalStatusRestriction.class);

        when(mockThermalStatusRestriction.isJobRestricted(any(), anyInt()))
                .thenReturn(true);
        when(mockThermalStatusRestriction.getPendingReason())
                .thenReturn(JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL);

        synchronized (mService.mLock) {
            mService.getJobStore().add(jobSpy);

            mService.mJobRestrictions.clear();
            mService.mJobRestrictions.add(mockThermalStatusRestriction);

            assertThat(mService.getPendingJobReasons(jobSpy))
                    .asList()
                    .contains(JobScheduler.PENDING_JOB_REASON_DEVICE_STATE_THERMAL);
        }
    }


    /**
     * Test that a non-running job gets the correct thermal stop reason
     * when it's restricted by thermal conditions.
     */
    @EnableFlags({
            android.app.job.Flags.FLAG_ENHANCED_PENDING_AND_STOP_REASONS_API
    })
    @Test
    public void testStopReason_DeviceStateThermal() {
        final JobStatus job = JobStatus.createFromJobInfo(
                new JobInfo.Builder(1, new ComponentName("foo", "bar")).build(),
                1000, "foo", 0, "test", "test");
        final JobStatus jobSpy = spy(job);

        final ThermalStatusRestriction mockThermalRestriction =
                mock(ThermalStatusRestriction.class);
        mService.mJobRestrictions.add(mockThermalRestriction);

        when(mockThermalRestriction.isJobRestricted(jobSpy, JobInfo.BIAS_DEFAULT))
                .thenReturn(true);
        when(mockThermalRestriction.getStopReason())
                .thenReturn(JobParameters.STOP_REASON_DEVICE_STATE_THERMAL);

        final JobRestriction restriction;
        synchronized (mService.mLock) {
            restriction = mService.checkIfRestricted(jobSpy);
        }

        assertNotNull("Job should be restricted", restriction);
        assertEquals("Incorrect stop reason for thermal restriction",
                JobParameters.STOP_REASON_DEVICE_STATE_THERMAL, restriction.getStopReason());
    }

    /**
     * Unit tests {@link JobSchedulerService#checkIfRestricted(JobStatus)} with multiple {@link
     * JobRestriction} registered.
     */
    @Test
    public void testCheckIfRestrictedMultipleRestrictions() {
        int bias = JobInfo.BIAS_BOUND_FOREGROUND_SERVICE;
        JobStatus fgsJob =
                createJobStatus(
                        "testGetMinJobExecutionGuaranteeMs", createJobInfo(1).setBias(bias));
        JobRestriction mock1JobRestriction = mock(JobRestriction.class);
        JobRestriction mock2JobRestriction = mock(JobRestriction.class);
        mService.mJobRestrictions.clear();
        mService.mJobRestrictions.add(mock1JobRestriction);
        mService.mJobRestrictions.add(mock2JobRestriction);

        // Jobs will be restricted if any one of the registered {@link JobRestriction}
        // reports true.
        when(mock1JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(true);
        when(mock2JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(false);
        synchronized (mService.mLock) {
            assertEquals(mService.checkIfRestricted(fgsJob), mock1JobRestriction);
        }

        when(mock1JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(false);
        when(mock2JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(true);
        synchronized (mService.mLock) {
            assertEquals(mService.checkIfRestricted(fgsJob), mock2JobRestriction);
        }

        when(mock1JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(false);
        when(mock2JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(false);
        synchronized (mService.mLock) {
            assertNull(mService.checkIfRestricted(fgsJob));
        }

        when(mock1JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(true);
        when(mock2JobRestriction.isJobRestricted(fgsJob, bias)).thenReturn(true);
        synchronized (mService.mLock) {
            assertNotEquals(mService.checkIfRestricted(fgsJob), mock1JobRestriction);
        }
    }

    /** Jobs with top app biases must not be restricted. */
    @Test
    public void testCheckIfRestricted_highJobBias() {
        JobStatus topAppJob = createJobStatus(
                "testCheckIfRestrictedJobBiasTopApp",
                createJobInfo(1).setBias(JobInfo.BIAS_TOP_APP));
        synchronized (mService.mLock) {
            assertNull(mService.checkIfRestricted(topAppJob));
        }
    }

    @Test
    public void testDeriveWorkSource() {
        final WorkSource workSource = mService.deriveWorkSource(TEST_UID);
        assertEquals(TEST_UID, workSource.getAttributionUid());

        assertEquals(1, workSource.getWorkChains().size());
        final WorkChain workChain = workSource.getWorkChains().get(0);
        final int[] expectedUids = {TEST_UID, Process.SYSTEM_UID};
        assertArrayEquals(expectedUids, workChain.getUids());
    }

    private void setBatteryLevel(int level) {
        doReturn(level).when(mBatteryManagerInternal).getBatteryLevel();
        mService.mBatteryStateTracker
                .onReceive(mContext, new Intent(Intent.ACTION_BATTERY_LEVEL_CHANGED));
    }

    private void setChargingPolicy(int policy) {
        doReturn(policy).when(mBatteryManagerInternal).getChargingPolicy();
        if (mChargingPolicyChangeListener != null) {
            mChargingPolicyChangeListener.onChargingPolicyChanged(policy);
        }
    }

    @Test
    public void testSchedule_jobCountLimit_systemUid_enhancedException() throws Exception {
        // Schedule up to and including the max number of jobs.
        for (int i = 0; i <= TEST_MAX_JOBS_PER_APP; i++) {
            JobInfo job = createJobInfo(i).setMinimumLatency(HOUR_IN_MILLIS).build();
            assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                    job, null, Process.SYSTEM_UID, null, 0, TEST_NAMESPACE, ""));
        }

        JobInfo extraJob = createJobInfo(TEST_MAX_JOBS_PER_APP + 1).setMinimumLatency(
                HOUR_IN_MILLIS).build();
        try {
            mService.scheduleAsPackage(
                    extraJob, null, Process.SYSTEM_UID, null, 0, TEST_NAMESPACE, "");
            fail("Scheduling extra job should have thrown an exception");
        } catch (IllegalStateException e) {
            // Success
            final int actualValue = TEST_MAX_JOBS_PER_APP + 1;
            final String expected = "Apps may not schedule more than "
                    + TEST_MAX_JOBS_PER_APP + " distinct jobs"
                    + ". Top jobs: @" + TEST_NAMESPACE + "@foo/bar:" + actualValue;
            assertEquals(expected, e.getMessage());
        }
    }

    @Test
    public void testSchedule_jobCountLimit_regularUid() throws Exception {
        // Schedule up to and including the max number of jobs.
        for (int i = 0; i <= TEST_MAX_JOBS_PER_APP; i++) {
            JobInfo job = createJobInfo(i).setMinimumLatency(HOUR_IN_MILLIS).build();
            assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                    job, null, TEST_UID, null, 0, TEST_NAMESPACE, ""));
        }

        JobInfo extraJob = createJobInfo(TEST_MAX_JOBS_PER_APP + 1).setMinimumLatency(
                HOUR_IN_MILLIS).build();
        try {
            mService.scheduleAsPackage(
                    extraJob, null, TEST_UID, null, 0, TEST_NAMESPACE, "");
            fail("Scheduling extra job should have thrown an exception");
        } catch (IllegalStateException e) {
            // Success
            final String expected = "Apps may not schedule more than "
                    + TEST_MAX_JOBS_PER_APP + " distinct jobs";
            assertEquals(expected, e.getMessage());
        }
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobLimit_enforced() throws Exception {
        mService.mConstants.MAX_NUM_PROXIED_JOBS_PER_APP = TEST_MAX_PROXIED_JOBS_PER_APP;
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule up to the limit.
        for (int i = 0; i < TEST_MAX_PROXIED_JOBS_PER_APP; i++) {
            final JobInfo job = createJobInfo(i)
                    .setMinimumLatency(HOUR_IN_MILLIS).build();
            assertEquals("Job " + i + " should succeed", JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(
                            job, null, callingUid, sourcePackage,
                            sourceUserId, TEST_NAMESPACE, /* tag= */ ""));
        }

        // Try to schedule one more, it should fail.
        final JobInfo extraJob =
                createJobInfo(TEST_MAX_PROXIED_JOBS_PER_APP)
                        .setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals("Scheduling proxied job beyond limit should have failed",
                JobScheduler.RESULT_FAILURE,
                mService.scheduleAsPackage(
                        extraJob, null, callingUid, sourcePackage,
                        sourceUserId, TEST_NAMESPACE, /* tag= */ ""));
    }

    @Test
    @DisableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobLimit_notEnforced() throws Exception {
        mService.mConstants.MAX_NUM_PROXIED_JOBS_PER_APP = TEST_MAX_PROXIED_JOBS_PER_APP;
        final String sourcePackage = "test.source.pkg";
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        // Schedule up to the limit and then some more. All should succeed.
        for (int i = 0; i < TEST_MAX_PROXIED_JOBS_PER_APP + 5; i++) {
            final JobInfo job = createJobInfo(i)
                    .setMinimumLatency(HOUR_IN_MILLIS).build();
            assertEquals("Job " + i + " should succeed", JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(
                            job, null, callingUid, sourcePackage,
                            sourceUserId, TEST_NAMESPACE, /* tag= */ ""));
        }
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_replaceProxyJobWithAnotherProxyJob_keepsCount()
            throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule job 1 as Proxied
        final JobInfo job1 = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));
        assertEquals("Count should be 1 after scheduling Proxy job", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Get the JobStatus for job 1
        JobStatus js1 = mService.getJobStore().getJobByUidAndJobId(
                callingUid, TEST_NAMESPACE, 1);
        assertNotNull(js1);

        // Reschedule/Replace job 1 as Proxied. This cancels the old job 1 and adds the new job 1.
        // (Proxy -> Proxy)
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));
        assertEquals("Count should remain 1 after replacement", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Now simulate the old job 1 completing
        synchronized (mService.mLock) {
            mService.onJobCompletedLocked(js1, JobParameters.STOP_REASON_CANCELLED_BY_APP,
                    JobParameters.INTERNAL_STOP_REASON_CANCELED, false);
        }

        assertEquals("Count should remain 1 when cancelled job completes", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_replaceProxyJobWithNonProxyJob_decrementsCount()
            throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule job 1 as Proxied
        final JobInfo job1 = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));
        assertEquals("Count should be 1 after scheduling Proxy job", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Replace job 1 with a Non-Proxied job (calling UID = SYSTEM_UID, source = SYSTEM_UID)
        // (Proxy -> Non-Proxy)
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, null, sourceUserId, TEST_NAMESPACE, /* tag= */ ""));

        assertEquals("Count should decrement to 0 after replacement with Non-Proxy job", 0,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_replaceNonProxyJobWithProxyJob_incrementsCount()
            throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule job 1 as Non-Proxied (calling UID = SYSTEM_UID, source = SYSTEM_UID)
        final JobInfo job1 = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, null, sourceUserId, TEST_NAMESPACE, /* tag= */ ""));
        assertEquals("Count should be 0 after scheduling Non-Proxy job", 0,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Replace job 1 with a Proxied job (calling UID = SYSTEM_UID, source = sourceUid)
        // (Non-Proxy -> Proxy)
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));

        assertEquals("Count should increment to 1 after replacement with Proxy job", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_replaceNonProxyJobWithAnotherNonProxyJob_keepsCount()
            throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule job 1 as Non-Proxied (calling UID = SYSTEM_UID, source = SYSTEM_UID)
        final JobInfo job1 = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, null, sourceUserId, TEST_NAMESPACE, /* tag= */ ""));
        assertEquals("Count should be 0 after scheduling Non-Proxy job", 0,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Replace job 1 with another Non-Proxied job (Non-Proxy -> Non-Proxy)
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, null, sourceUserId, TEST_NAMESPACE, /* tag= */ ""));

        assertEquals("Count should remain 0 after Non-Proxy job -> Non-Proxy job replacement", 0,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_initializeProxiedJobCountsAtBoot_preventsDoubleCounting()
            throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        // Schedule two proxied jobs (simulating jobs loaded/scheduled before or during boot)
        final JobInfo job1 = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        final JobInfo job2 = createJobInfo(2).setMinimumLatency(HOUR_IN_MILLIS).build();
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job1, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job2, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));
        assertEquals("Count should be 2 after scheduling 2 Proxy jobs", 2,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Simulate boot stage initializing proxied job counts from existing jobs
        mService.initializeProxiedJobCountsAtBoot();

        // Without clear() in boot init, this would double-count to 4.
        // With clear(), count remains 2.
        assertEquals("Count should remain 2 without double-counting after boot initialization", 2,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_removesEntryWhenCountDecrementsToZero() throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;
        final int sourceUserId = 0;
        final int callingUid = Process.SYSTEM_UID;

        doReturn(sourceUid).when(mIPackageManager)
                .getPackageUid(eq(sourcePackage), anyLong(), eq(sourceUserId));

        final JobInfo job = createJobInfo(1).setMinimumLatency(HOUR_IN_MILLIS).build();
        // Schedule job 1 as Proxied
        assertEquals(JobScheduler.RESULT_SUCCESS, mService.scheduleAsPackage(
                job, null, callingUid, sourcePackage, sourceUserId, TEST_NAMESPACE,
                /* tag= */ ""));

        assertTrue("Package should be tracked after scheduling proxy job",
                mService.isTrackingProxiedJobsForPackage(sourcePackage));
        assertTrue("UID should be tracked after scheduling proxy job",
                mService.isTrackingProxiedJobForUid(sourceUid, sourcePackage));
        assertEquals("Count should be 1 after scheduling proxy job", 1,
                mService.getProxiedJobCount(sourceUid, sourcePackage));

        // Decrement the proxied job count directly
        synchronized (mService.mLock) {
            mService.decrementProxiedJobCountLocked(sourceUid, sourcePackage);
        }

        assertEquals("Count should decrement to 0 after decrementing proxy job", 0,
                mService.getProxiedJobCount(sourceUid, sourcePackage));
        assertFalse("UID should no longer be tracked after count hits 0",
                mService.isTrackingProxiedJobForUid(sourceUid, sourcePackage));
        assertFalse("Package should no longer be tracked after count hits 0",
                mService.isTrackingProxiedJobsForPackage(sourcePackage));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_PROXIED_JOBS_LIMIT)
    public void testProxiedJobCount_decrementBeforeBootInit_doesNotCrash() throws Exception {
        final String sourcePackage = "test.source.pkg";
        final int sourceUid = 10001;

        // Simulate decrementing before boot initialization finishes.
        // It shouldn't crash or throw exceptions even if the package is not tracked yet.
        try {
            synchronized (mService.mLock) {
                mService.decrementProxiedJobCountLocked(sourceUid, sourcePackage);
            }
        } catch (Exception e) {
            fail("Decrementing proxied job count before boot initialization should not crash: "
                    + e.getMessage());
        }

        // Verify that no warning or WTF logs were generated.
        ExtendedMockito.verify(() -> Slog.w(eq(JobSchedulerService.TAG), anyString()), never());
        ExtendedMockito.verify(() -> Slog.wtf(eq(JobSchedulerService.TAG), anyString()), never());
    }

    @Test
    public void testPerfettoTracing_ScheduleJob() {
        runPerfettoTracing_ScheduleJobTest();
    }

    @Test
    @EnableFlags(com.android.server.job.Flags.FLAG_INTERN_JOB_NAMES_IN_PERFETTO)
    public void testPerfettoTracing_ScheduleJob_InterningEnabled() {
        runPerfettoTracing_ScheduleJobTest();
    }

    private void runPerfettoTracing_ScheduleJobTest() {
        // Given the job has been scheduled.
        when(mMockPerfettoTracer.isTraceEnabled()).thenReturn(true);
        final JobInfo job =
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 10 * MINUTE_IN_MILLIS).build();
        mService.updateUidState(TEST_UID, ActivityManager.PROCESS_STATE_TOP, 0);
        final JobStatus jobStatus =
                JobStatus.createFromJobInfo(job, TEST_UID, null, 0, "JSSTest", "");
        final long loggingId = jobStatus.getLoggingJobId();
        // Job is periodic. Other flags are cleared.
        final long expectedFlags =
                JobStatus.JOB_STATE_FLAG_IS_PERIODIC
                        | JobStatus.JOB_STATE_FLAG_HAS_TIMING_DELAY_CONSTRAINT
                        | JobStatus.JOB_STATE_FLAG_HAS_DEADLINE_CONSTRAINT
                        | JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT;

        mService.scheduleAsPackage(job, null, TEST_UID, null, 0, "JSSTest", "");

        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            verify(mMockPerfettoTracer).startEvent(eq(JobPerfettoTracer.JOB_SCHEDULER_EVENT_NAME));
        } else {
            verify(mMockPerfettoTracer).startEvent(eq(jobStatus.getBatteryName()));
        }
        verify(mMockPerfettoTracer).addField(eq((long) JOB_ID), eq(loggingId));
        verify(mMockPerfettoTracer)
                .addField(eq((long) SOURCE_UID), eq((long) TEST_UID));
        verify(mMockPerfettoTracer).addField(eq((long) PROXY_UID), eq(-1L));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) STATE),
                        eq((long) AndroidJobSchedulerJob.JOB_STATE_SCHEDULED));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) STANDBY_BUCKET),
                        eq((long) JobPerfettoTracer.standbyBucketToProto(
                                JobSchedulerService.EXEMPTED_INDEX)));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) REQUESTED_PRIORITY),
                        eq((long) JobInfo.PRIORITY_DEFAULT));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) EFFECTIVE_PRIORITY),
                        eq((long) JobInfo.PRIORITY_DEFAULT));
        verify(mMockPerfettoTracer)
                .addField(eq((long) NUM_PREVIOUS_ATTEMPTS), eq(0L));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) DEADLINE_MS),
                        eq(job.getMaxExecutionDelayMillis()));
        verify(mMockPerfettoTracer)
                .addField(eq((long) DELAY_MS), eq(job.getMinLatencyMillis()));
        verify(mMockPerfettoTracer)
                .addField(eq((long) JOB_START_LATENCY_MS), eq(0L));
        verify(mMockPerfettoTracer)
                .addField(eq((long) NUM_UNCOMPLETED_WORK_ITEMS), eq(0L));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) PROC_STATE),
                        eq((long) ActivityManager.processStateAmToProto(
                                        ActivityManager.PROCESS_STATE_TOP)));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) PERIODIC_JOB_INTERVAL_MS),
                        eq(HOUR_IN_MILLIS));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) PERIODIC_JOB_FLEX_INTERVAL_MS),
                        eq(10L * MINUTE_IN_MILLIS));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) NUM_RESCHEDULES_DUE_TO_ABANDONMENT), eq(0L));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) BACK_OFF_POLICY_TYPE),
                        eq((long) JobPerfettoTracer.backoffPolicyToProto(
                                JobInfo.BACKOFF_POLICY_EXPONENTIAL)));
        verify(mMockPerfettoTracer, never())
                .addIntArrayField(eq((long) PENDING_REASONS), any());
        verify(mMockPerfettoTracer, never())
                .addLongArrayField(eq((long) PENDING_DURATIONS_MS), any());
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) INTERNAL_STOP_REASON),
                        eq((long) JobPerfettoTracer.internalStopReasonToProto(
                                JobProtoEnums.INTERNAL_STOP_REASON_UNKNOWN)));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) PUBLIC_STOP_REASON),
                        eq((long) JobProtoEnums.STOP_REASON_UNDEFINED));
        verify(mMockPerfettoTracer)
                .addField(eq((long) JOB_STATE_FLAGS), eq(expectedFlags));
        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            verify(mMockPerfettoTracer)
                    .addFieldWithInterning(eq((long) JOB_NAME_IID),
                            eq(jobStatus.getBatteryName()),
                            eq(ANDROID_JOB_NAME));
        }
        verify(mMockPerfettoTracer).emit();
    }

    @Test
    @DisableFlags(com.android.server.job.Flags.FLAG_INTERN_JOB_NAMES_IN_PERFETTO)
    public void testPerfettoTracing_CancelJob() {
        runPerfettoTracing_CancelJobTest();
    }

    @Test
    @EnableFlags(com.android.server.job.Flags.FLAG_INTERN_JOB_NAMES_IN_PERFETTO)
    public void testPerfettoTracing_CancelJob_InterningEnabled() {
        runPerfettoTracing_CancelJobTest();
    }

    private void runPerfettoTracing_CancelJobTest() {
        when(mMockPerfettoTracer.isTraceEnabled()).thenReturn(true);
        // Given the job has been scheduled.
        final JobInfo job =
                createJobInfo().setPeriodic(HOUR_IN_MILLIS, 10 * MINUTE_IN_MILLIS).build();
        mService.updateUidState(TEST_UID, ActivityManager.PROCESS_STATE_TOP, 0);
        final JobStatus jobStatus =
                JobStatus.createFromJobInfo(job, TEST_UID, null, 0, "JSSTest", "");
        final long loggingId = jobStatus.getLoggingJobId();
        // When we cancel the job
        final int stopReason = JobParameters.STOP_REASON_CANCELLED_BY_APP;
        final int internalStopReason = JobParameters.INTERNAL_STOP_REASON_CANCELED;
        final long expectedFlags =
                JobStatus.JOB_STATE_FLAG_IS_PERIODIC
                        | JobStatus.JOB_STATE_FLAG_HAS_TIMING_DELAY_CONSTRAINT
                        | JobStatus.JOB_STATE_FLAG_HAS_DEADLINE_CONSTRAINT
                        | JobStatus.JOB_STATE_FLAG_HAS_FLEXIBILITY_CONSTRAINT;

        mService.scheduleAsPackage(job, null, TEST_UID, null, 0, "JSSTest", "");
        final JobStatus scheduledJob = mService.getJobStore().getJobByUidAndJobId(
                TEST_UID, "JSSTest", job.getId());
        Mockito.clearInvocations(mMockPerfettoTracer);
        mService.cancelJobsForUid(
                TEST_UID,
                false /* includeSourceApp */,
                stopReason,
                internalStopReason,
                "test cancellation");

        // Then Perfetto tracing should be called for cancellation.
        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            verify(mMockPerfettoTracer).startEvent(eq(JobPerfettoTracer.JOB_SCHEDULER_EVENT_NAME));
        } else {
            verify(mMockPerfettoTracer).startEvent(eq(jobStatus.getBatteryName()));
        }
        // Verify cancelled event.
        verify(mMockPerfettoTracer).addField(eq((long) JOB_ID), eq(loggingId));
        verify(mMockPerfettoTracer)
                .addField(eq((long) SOURCE_UID), eq((long) TEST_UID));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) STATE),
                        eq((long) AndroidJobSchedulerJob.JOB_STATE_CANCELLED));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) STANDBY_BUCKET),
                        eq((long) JobPerfettoTracer.standbyBucketToProto(
                                JobSchedulerService.EXEMPTED_INDEX)));
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) PROC_STATE),
                        eq((long) ActivityManager.processStateAmToProto(
                                        ActivityManager.PROCESS_STATE_TOP)));
        ArgumentCaptor<int[]> reasonsCaptor = ArgumentCaptor.forClass(int[].class);
        ArgumentCaptor<long[]> durationsCaptor = ArgumentCaptor.forClass(long[].class);
        verify(mMockPerfettoTracer)
                .addIntArrayField(eq((long) PENDING_REASONS), reasonsCaptor.capture());
        verify(mMockPerfettoTracer)
                .addLongArrayField(eq((long) PENDING_DURATIONS_MS), durationsCaptor.capture());
        assertArrayEquals(
                scheduledJob.getPendingJobReasonLoggingStats().getReasons(),
                reasonsCaptor.getValue());
        assertArrayEquals(
                scheduledJob.getPendingJobReasonLoggingStats().getDurationsMs(),
                durationsCaptor.getValue());
        verify(mMockPerfettoTracer)
                .addField(
                        eq((long) INTERNAL_STOP_REASON),
                        eq((long) JobPerfettoTracer.internalStopReasonToProto(
                                internalStopReason)));
        verify(mMockPerfettoTracer)
                .addField(eq((long) PUBLIC_STOP_REASON),
                            eq((long) stopReason));
        verify(mMockPerfettoTracer)
                .addField(eq((long) JOB_STATE_FLAGS), eq(expectedFlags));
        if (com.android.server.job.Flags.internJobNamesInPerfetto()) {
            verify(mMockPerfettoTracer).addFieldWithInterning(
                    eq((long) JOB_NAME_IID),
                    eq(jobStatus.getBatteryName()),
                    eq(ANDROID_JOB_NAME));
        }
        verify(mMockPerfettoTracer).emit();
    }

    private ServiceInfo createMockPccServiceInfo(int appUid, int pccUid) {
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PCC_PACKAGE;
        serviceInfo.permission = android.app.job.JobService.PERMISSION_BIND;
        serviceInfo.flags |= ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;

        ApplicationInfo applicationInfo = new ApplicationInfo();
        applicationInfo.uid = appUid;
        applicationInfo.pccUid = pccUid;
        serviceInfo.applicationInfo = applicationInfo;

        return serviceInfo;
    }

    private void setupPccMocking(int appUid, int pccUid) throws Exception {
        doReturn(mContext).when(mContext).createContextAsUser(any(UserHandle.class), anyInt());
        ServiceInfo serviceInfo = createMockPccServiceInfo(appUid, pccUid);
        when(mPackageManager.getServiceInfo(eq(TEST_PCC_COMPONENT), anyInt()))
                .thenReturn(serviceInfo);
    }

    /**
     * Verifies that {@link JobScheduler#schedule(JobInfo)} throws an
     * {@link IllegalArgumentException} when PCC framework support is enabled and the calling
     * UID does not match the service's PCC-aware UID.
     */
    @Test
    public void testSchedule_PccServiceCallingUidPccUidDifferentThrowException()
            throws Exception {
        final int testAppUid = Process.myUid();
        final int testPccUid = testAppUid + Process.FIRST_PCC_UID - Process.FIRST_APPLICATION_UID;

        setupPccMocking(testAppUid, testPccUid);

        JobInfo job = new JobInfo.Builder(1, TEST_PCC_COMPONENT).build();

        try {
            mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job);
            fail("Scheduling a PCC job from a non-PCC UID should fail when PCC support is enabled");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("uid " + testAppUid + " cannot schedule job in "
                    + TEST_PCC_PACKAGE));
        }
    }

    /**
     * Verifies that {@link JobScheduler#schedule(JobInfo)} succeeds when PCC framework
     * support is enabled and the calling UID matches the service's PCC-aware UID.
     */
    @Test
    public void testSchedule_PccServiceCallingUidSameAsPccUidSuccess()
            throws Exception {
        final int testAppUid = Process.myUid();

        setupPccMocking(testAppUid, testAppUid);

        JobInfo job = new JobInfo.Builder(1, TEST_PCC_COMPONENT).build();

        try {
            assertEquals(JobScheduler.RESULT_SUCCESS,
                    mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job));
        } catch (IllegalArgumentException e) {
            fail("Scheduling should succeed when PccUid matches AppUid: " + e.getMessage());
        }
    }

    /**
     * Verifies that {@link JobScheduler#schedule(JobInfo)} succeeds when PCC framework
     * support is disabled, even if the service has a different PCC-aware UID,
     * as long as the calling UID matches the base application UID.
     */
    @Test
    @EnableFlags(com.android.server.job.Flags.FLAG_LIMIT_PER_UID_CUMULATIVE_WORKITEM_SIZE)
    public void testTotalJobWorkItemSizeLimit_scheduleJobWorkItems() {
        final int divisor = 5;
        final int largeStringSize = TOTAL_JOB_WORK_ITEM_SIZE_LIMIT / divisor;

        final JobInfo job = createJobInfo().setPersisted(false).build();
        // Create a JobWorkItem with a really long string.
        final PersistableBundle extras = new PersistableBundle();
        extras.putString("really_long_string", largeString(largeStringSize));
        final JobWorkItem item = new JobWorkItem.Builder()
                .setExtras(extras)
                .build();
        // Simulate a transaction by parcelling and unparcelling the JobWorkItem
        Parcel p = Parcel.obtain();
        item.writeToParcel(p, 0);
        p.setDataPosition(0);
        final JobWorkItem transactedItem = JobWorkItem.CREATOR.createFromParcel(p);
        try {
            // Strings can be encoded down to 8 bits per character, guarantee hitting the total
            // size limit be scheduling N + 1 Jobs with JobWorkItems of size >= limit / N.
            for (int i = 0; i < divisor + 1; ++i) {
                mService.scheduleAsPackage(job, transactedItem, TEST_UID,
                        job.getService().getPackageName(),
                        0, "JSSTest", "");
            }
            fail("Excessive JobWorkItem scheduling should have triggered an "
                    + "IllegalStateException.");
        } catch (IllegalStateException ise) {
            // Success
        }
    }

    @Test
    @EnableFlags(com.android.server.job.Flags.FLAG_LIMIT_PER_UID_CUMULATIVE_WORKITEM_SIZE)
    public void testTotalJobWorkItemSizeLimit_multipleApps() {
        final int divisor = 5;
        final int largeStringSize = TOTAL_JOB_WORK_ITEM_SIZE_LIMIT / divisor;

        final JobInfo job = createJobInfo().setPersisted(false).build();
        // Create a JobWorkItem with a really long string.
        final PersistableBundle extras = new PersistableBundle();
        extras.putString("really_long_string", largeString(largeStringSize));
        final JobWorkItem item = new JobWorkItem.Builder()
                .setExtras(extras)
                .build();
        // Simulate a transaction by parcelling and unparcelling the JobWorkItem
        Parcel p = Parcel.obtain();
        item.writeToParcel(p, 0);
        p.setDataPosition(0);
        final JobWorkItem transactedItem = JobWorkItem.CREATOR.createFromParcel(p);

        // Schedule several large JobWorkItems from different apps. None should hit the size limit.
        for (int i = 0; i < divisor + 1; ++i) {
            assertEquals(JobScheduler.RESULT_SUCCESS,
                    mService.scheduleAsPackage(job, transactedItem, TEST_UID + i,
                            job.getService().getPackageName(),
                            0, "JSSTest", ""));
        }
    }

    @Test
    public void testUserStopRemovesPendingPccUid() {
        final String pkgName = "pcc_pkg";
        final int userId = 0;
        final int standardAppId = 10001;
        final int standardUid = UserHandle.getUid(userId, standardAppId);
        final int pccId = 30001;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus standardJob = createJobStatus("testUserStopRemovesPendingPccUid",
                jobInfoBuilder, standardUid, pkgName);
        JobInfo.Builder jobInfoBuilder2 = new JobInfo.Builder(2,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testUserStopRemovesPendingPccUid",
                jobInfoBuilder2, pccUid, pkgName);

        doReturn(standardUid).when(mPackageManagerInternal)
                .getPackageUid(eq(pkgName), anyLong(), eq(userId));

        PackageStateInternal mockPackageState = mock(PackageStateInternal.class);
        doReturn(pccId).when(mockPackageState).getPccId();
        doReturn(mockPackageState).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        mService.getPendingJobQueue().clear();
        mService.getPendingJobQueue().add(standardJob);
        mService.getPendingJobQueue().add(pccJob);
        mService.getJobStore().add(standardJob);
        mService.getJobStore().add(pccJob);

        mService.notePendingUserRequestedAppStopInternal(pkgName, userId, "test");

        assertEquals(0, mService.getPendingJobQueue().size());
        assertFalse(mService.getPendingJobQueue().contains(standardJob));
        assertFalse(mService.getPendingJobQueue().contains(pccJob));

        assertEquals(JobScheduler.PENDING_JOB_REASON_USER,
                mService.getPendingJobReasons(standardJob)[0]);
        assertEquals(JobScheduler.PENDING_JOB_REASON_USER,
                mService.getPendingJobReasons(pccJob)[0]);

        assertTrue((standardJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER) != 0);
        assertTrue((pccJob.getInternalFlags() & JobStatus.INTERNAL_FLAG_DEMOTED_BY_USER) != 0);
    }

    @Test
    public void testPackageRemovedCancelsPccJobs() {
        final String pkgName = "pcc_pkg";
        final int userId = 0;
        final int standardUid = UserHandle.getUid(userId, 10001);
        final int pccId = 30001;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testPackageRemovedCancelsPccJobs",
                jobInfoBuilder, pccUid, pkgName);
        mService.getJobStore().add(pccJob);

        // Mock PM returning null because the package is already fully removed.
        doReturn(null).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        // Add to mUidToPackageCache so primary lookup logic (cache) can find it.
        synchronized (mService.mLock) {
            mService.mUidToPackageCache.add(pccUid, pkgName);
        }

        spyOn(mService);

        Intent intent = new Intent(Intent.ACTION_PACKAGE_FULLY_REMOVED);
        intent.setData(fromParts("package", pkgName, null));
        intent.putExtra(Intent.EXTRA_UID, standardUid);

        mService.mBroadcastReceiver.onReceive(mContext, intent);

        verify(mService).cancelJobsForPackageAndUidLocked(eq(pkgName), eq(standardUid), eq(pccUid),
                anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyString());
    }

    @Test
    public void testPackageRemovedCancelsPccJobs_EmptyCache() {
        final String pkgName = "pcc_pkg_empty_cache";
        final int userId = 0;
        final int standardUid = UserHandle.getUid(userId, 10002);
        final int pccId = 30002;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testPackageRemovedCancelsPccJobs_EmptyCache",
                jobInfoBuilder, pccUid, pkgName);
        mService.getJobStore().add(pccJob);

        // Mock PM returning null because the package is already fully removed.
        doReturn(null).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        // DO NOT add to mUidToPackageCache. This is the condition we want to test.

        spyOn(mService);

        Intent intent = new Intent(Intent.ACTION_PACKAGE_FULLY_REMOVED);
        intent.setData(fromParts("package", pkgName, null));
        intent.putExtra(Intent.EXTRA_UID, standardUid);

        mService.mBroadcastReceiver.onReceive(mContext, intent);

        verify(mService).cancelJobsForPackageAndUidLocked(eq(pkgName), eq(standardUid),
                eq(pccUid), anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyString());
    }

    @Test
    public void testPackageRestartedCancelsPccJobs() {
        final String pkgName = "pcc_pkg";
        final int userId = 0;
        final int standardUid = UserHandle.getUid(userId, 10001);
        final int pccId = 30001;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testPackageRestartedCancelsPccJobs",
                jobInfoBuilder, pccUid, pkgName);
        mService.getJobStore().add(pccJob);

        PackageStateInternal mockPackageState = mock(PackageStateInternal.class);
        doReturn(pccId).when(mockPackageState).getPccId();
        doReturn(mockPackageState).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        spyOn(mService);

        Intent intent = new Intent(Intent.ACTION_PACKAGE_RESTARTED);
        intent.setData(fromParts("package", pkgName, null));
        intent.putExtra(Intent.EXTRA_UID, standardUid);

        mService.mBroadcastReceiver.onReceive(mContext, intent);

        verify(mService).cancelJobsForPackageAndUidLocked(eq(pkgName), eq(standardUid), eq(pccUid),
                anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyString());
    }

    @Test
    public void testPackageChangedDisabledCancelsPccJobs() throws Exception {
        final String pkgName = "pcc_pkg";
        final int userId = 0;
        final int standardUid = UserHandle.getUid(userId, 10001);
        final int pccId = 30001;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testPackageChangedDisabledCancelsPccJobs",
                jobInfoBuilder, pccUid, pkgName);
        mService.getJobStore().add(pccJob);

        PackageStateInternal mockPackageState = mock(PackageStateInternal.class);
        doReturn(pccId).when(mockPackageState).getPccId();
        doReturn(mockPackageState).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        when(mIPackageManager.getApplicationEnabledSetting(eq(pkgName), eq(userId)))
                .thenReturn(PackageManager.COMPONENT_ENABLED_STATE_DISABLED);

        spyOn(mService);

        Intent intent = new Intent(Intent.ACTION_PACKAGE_CHANGED);
        intent.setData(fromParts("package", pkgName, null));
        intent.putExtra(Intent.EXTRA_UID, standardUid);
        intent.putExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST, new String[]{pkgName});

        mService.mBroadcastReceiver.onReceive(mContext, intent);

        verify(mService).cancelJobsForPackageAndUidLocked(eq(pkgName), eq(standardUid), eq(pccUid),
                anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyString());
    }

    @Test
    public void testQueryPackageRestartReturnsOkForPccJobs() {
        final String pkgName = "pcc_pkg";
        final int userId = 0;
        final int standardUid = UserHandle.getUid(userId, 10001);
        final int pccId = 30001;
        final int pccUid = UserHandle.getUid(userId, pccId);

        JobInfo.Builder jobInfoBuilder = new JobInfo.Builder(1,
                new ComponentName(pkgName, "bar"));
        JobStatus pccJob = createJobStatus("testQueryPackageRestartReturnsOkForPccJobs",
                jobInfoBuilder, pccUid, pkgName);
        mService.getJobStore().add(pccJob);

        PackageStateInternal mockPackageState = mock(PackageStateInternal.class);
        doReturn(pccId).when(mockPackageState).getPccId();
        doReturn(mockPackageState).when(mPackageManagerInternal)
                .getPackageStateInternal(eq(pkgName));

        Intent intent = new Intent(Intent.ACTION_QUERY_PACKAGE_RESTART);
        intent.setData(fromParts("package", pkgName, null));
        intent.putExtra(Intent.EXTRA_UID, standardUid);

        spyOn(mService.mBroadcastReceiver);
        doNothing().when(mService.mBroadcastReceiver).setResultCode(anyInt());

        mService.mBroadcastReceiver.onReceive(mContext, intent);

        verify(mService.mBroadcastReceiver).setResultCode(Activity.RESULT_OK);
    }

    String largeString(int length) {
        char[] manyChars = new char[length];
        Arrays.fill(manyChars, 'A');
        return new String(manyChars);
    }

    @Test
    @EnableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDump_protoArg_flagEnabled() throws Exception {
        setupPermissionsForDump();

        String output = runDump("--proto");

        assertTrue(output.contains("Unknown option: --proto"));
    }

    @Test
    @DisableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDump_protoArg_flagDisabled() throws Exception {
        setupPermissionsForDump();

        String output = runDump("--proto");

        assertFalse(output.contains("Unknown option: --proto"));
    }

    @Test
    @EnableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDumpHelp_flagEnabled() throws Exception {
        setupPermissionsForDump();

        String output = runDump("-h");

        assertTrue(output.contains("[-h] [package] ..."));
        assertFalse(output.contains("--proto"));
    }

    @Test
    @DisableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDumpHelp_flagDisabled() throws Exception {
        setupPermissionsForDump();

        String output = runDump("-h");

        assertTrue(output.contains("[-h] [package] [--proto] ..."));
        assertTrue(output.contains("--proto: output dump in protocol buffer format."));
    }

    @Test
    @EnableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDumpInternalProto_flagEnabled() throws Exception {
        int protoSize = getDumpInternalProtoSize(-1);

        assertEquals(0, protoSize);
    }

    @Test
    @DisableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDumpInternalProto_flagDisabled() throws Exception {
        int protoSize = getDumpInternalProtoSize(-1);

        assertTrue(protoSize > 0);
    }

    @Test
    public void testDump_unknownArg() throws Exception {
        setupPermissionsForDump();

        String output = runDump("-z");

        assertTrue(output.contains("Unknown option: -z"));
    }

    @Test
    public void testDump_invalidPackage() throws Exception {
        setupPermissionsForDump();
        when(mPackageManager.getPackageUid(eq("invalid.package.name"), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        String output = runDump("invalid.package.name");

        assertTrue(output.contains("Invalid package: invalid.package.name"));
    }

    @Test
    public void testDump_validPackage() throws Exception {
        setupPermissionsForDump();

        String output = runDump(SOURCE_PACKAGE);

        assertFalse(output.contains("Invalid package"));
    }

    @Test
    @DisableFlags(Flags.FLAG_REMOVE_PROTO_DUMPSYS)
    public void testDump_allAndProtoArgs_flagDisabled() throws Exception {
        setupPermissionsForDump();

        String output = runDump("-a", "--proto");

        assertFalse(output.contains("Unknown option: --proto"));
    }

    private void setupPermissionsForDump() {
        when(mContext.checkCallingOrSelfPermission(anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        AppOpsManager appOps = mock(AppOpsManager.class);
        when(mContext.getSystemService(AppOpsManager.class)).thenReturn(appOps);
        when(appOps.noteOpNoThrow(anyInt(), anyInt(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        when(mPackageManager.getPackagesForUid(anyInt()))
                .thenReturn(new String[] { SOURCE_PACKAGE });
    }

    private String runDump(String... args) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(baos, true);
        File tempFile = File.createTempFile("dump_out", ".tmp");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                mService.mJobSchedulerStub.dump(fos.getFD(), pw, args);
            }
            pw.flush();
            return baos.toString();
        } finally {
            tempFile.delete();
        }
    }

    private int getDumpInternalProtoSize(int filterUid) throws Exception {
        File tempFile = File.createTempFile("dump_proto", ".bin");
        try {
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                mService.dumpInternalProto(fos.getFD(), filterUid);
                fos.flush();
            }
            return (int) tempFile.length();
        } finally {
            tempFile.delete();
        }
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testSchedule_RegisteredAppStoreJob_permissionEnforcement_withoutPermission()
            throws Exception {
        final int testUid = Process.myUid();
        JobInfo job = createJobInfo(1).setCategory(JobInfo.CATEGORY_APP_UPDATES).build();
        setupValidJobRequestMocking(testUid, job);

        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(
                        eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                        anyInt(), eq(testUid));
        assertThrows(SecurityException.class,
                () -> mService.mJobSchedulerStub.schedule(null, job));
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testSchedule_RegisteredAppStoreJob_permissionEnforcement_withPermission()
            throws Exception {
        final int testUid = Process.myUid();
        JobInfo job = createJobInfo(2).setCategory(JobInfo.CATEGORY_APP_UPDATES).build();
        setupValidJobRequestMocking(testUid, job);

        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkPermission(
                        eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                        anyInt(), eq(testUid));
        mService.mJobSchedulerStub.schedule(null, job);
        JobStatus scheduledJob = mJobStore.getJobByUidAndJobId(testUid, null, 2);
        assertNotNull(scheduledJob);
        assertEquals(JobInfo.CATEGORY_APP_UPDATES, scheduledJob.getJob().getCategory());
    }

    @Test
    @DisableFlags(android.permission.flags.Flags.FLAG_REGISTERED_APP_STORE)
    public void testSchedule_RegisteredAppStoreJob_permissionEnforcement_flagDisabled()
            throws Exception {
        final int testUid = Process.myUid();
        JobInfo job = createJobInfo(3).setCategory(JobInfo.CATEGORY_APP_UPDATES).build();
        setupValidJobRequestMocking(testUid, job);

        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(
                        eq(android.Manifest.permission.INSTALL_PACKAGES_AS_REGISTERED_APP_STORE),
                        anyInt(), eq(testUid));
        mService.mJobSchedulerStub.schedule(null, job);
        JobStatus scheduledJob = mJobStore.getJobByUidAndJobId(testUid, null, 3);
        assertNotNull(scheduledJob);
        assertEquals(JobInfo.CATEGORY_APP_UPDATES, scheduledJob.getJob().getCategory());
    }

    /**
     * Helper method to set up package manager mocks required for a valid job schedule request.
     */
    private void setupValidJobRequestMocking(int testUid, JobInfo job) throws Exception {
        PackageManager mockPackageManager = mContext.getPackageManager();
        doReturn(mContext).when(mContext).createContextAsUser(any(), anyInt());
        ServiceInfo si = new ServiceInfo();
        si.applicationInfo = new ApplicationInfo();
        si.applicationInfo.uid = testUid;
        si.permission = android.Manifest.permission.BIND_JOB_SERVICE;
        doReturn(si).when(mockPackageManager)
                .getServiceInfo(eq(job.getService()), anyInt());
    }

    @Test
    public void testGetPendingJobForPackage_success() throws Exception {
        final int testUid = Process.myUid();
        final int testUserId = UserHandle.getUserId(testUid);

        JobInfo job = createJobInfo(TEST_JOB_ID).build();
        setupValidJobRequestMocking(testUid, job);
        JobInfo defaultJob = createJobInfo(DEFAULT_JOB_ID).build();
        setupValidJobRequestMocking(testUid, defaultJob);

        doReturn(testUid).when(mIPackageManager)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));
        doReturn(testUid).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));

        // Schedule jobs in TEST_NAMESPACE and default namespace (null)
        mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job);
        mService.mJobSchedulerStub.schedule(null, defaultJob);

        // Query job in TEST_NAMESPACE
        JobInfo retrievedJob = mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, TEST_NAMESPACE, TEST_JOB_ID);
        assertNotNull(retrievedJob);
        assertEquals(TEST_JOB_ID, retrievedJob.getId());

        // Query job in default namespace (null)
        JobInfo retrievedDefaultJob = mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, null, DEFAULT_JOB_ID);
        assertNotNull(retrievedDefaultJob);
        assertEquals(DEFAULT_JOB_ID, retrievedDefaultJob.getId());
    }

    @Test
    public void testGetPendingJobForPackage_crossNamespace_returnsNull() throws Exception {
        final int testUid = Process.myUid();
        final int testUserId = UserHandle.getUserId(testUid);

        JobInfo job = createJobInfo(TEST_JOB_ID).build();
        setupValidJobRequestMocking(testUid, job);
        JobInfo defaultJob = createJobInfo(DEFAULT_JOB_ID).build();
        setupValidJobRequestMocking(testUid, defaultJob);

        doReturn(testUid).when(mIPackageManager)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));
        doReturn(testUid).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));

        mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job);
        mService.mJobSchedulerStub.schedule(null, defaultJob);

        // Cross-namespace queries return null
        assertNull(mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, null, TEST_JOB_ID));
        assertNull(mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, TEST_NAMESPACE, DEFAULT_JOB_ID));
        assertNull(mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, "wrong_namespace", TEST_JOB_ID));
    }

    @Test
    public void testGetPendingJobForPackage_notFound_returnsNull() throws Exception {
        final int testUid = Process.myUid();
        final int testUserId = UserHandle.getUserId(testUid);

        JobInfo job = createJobInfo(TEST_JOB_ID).build();
        setupValidJobRequestMocking(testUid, job);

        doReturn(testUid).when(mIPackageManager)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));
        doReturn(testUid).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));

        mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job);

        // Non-existent jobId returns null
        JobInfo notFoundJobId = mService.mJobSchedulerStub
                .getPendingJobForPackage(testUserId, TEST_PACKAGE, TEST_NAMESPACE, 999);
        assertNull(notFoundJobId);

        // Unknown package returns null
        doReturn(-1).when(mPackageManagerInternal)
                .getPackageUid(eq("com.unknown.app"), anyLong(), eq(testUserId));
        JobInfo notFoundPackage = mService.mJobSchedulerStub
                .getPendingJobForPackage(
                        testUserId, "com.unknown.app", TEST_NAMESPACE, TEST_JOB_ID);
        assertNull(notFoundPackage);

        // Invalid userId (< 0) returns null
        doReturn(-1).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(-1));
        JobInfo notFoundUser = mService.mJobSchedulerStub
                .getPendingJobForPackage(-1, TEST_PACKAGE, TEST_NAMESPACE, TEST_JOB_ID);
        assertNull(notFoundUser);
    }

    @Test
    public void testGetPendingJobForPackage_userIsolation() throws Exception {
        final int testUid = Process.myUid();
        final int testUserId = UserHandle.getUserId(testUid);

        JobInfo job = createJobInfo(TEST_JOB_ID).build();
        setupValidJobRequestMocking(testUid, job);

        doReturn(testUid).when(mIPackageManager)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));
        doReturn(testUid).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(testUserId));

        mService.mJobSchedulerStub.schedule(TEST_NAMESPACE, job);

        // User isolation: query for another distinct valid user ID returns null
        final int secondUserId = testUserId + 10;
        final int secondUserUid = UserHandle.getUid(secondUserId, UserHandle.getAppId(testUid));
        doReturn(secondUserUid).when(mPackageManagerInternal)
                .getPackageUid(eq(TEST_PACKAGE), anyLong(), eq(secondUserId));
        JobInfo secondUserJob = mService.mJobSchedulerStub
                .getPendingJobForPackage(secondUserId, TEST_PACKAGE, TEST_NAMESPACE, TEST_JOB_ID);
        assertNull(secondUserJob);
    }

    @Test
    public void testGetPendingJobForPackage_nullPackageName_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () ->
                mService.mJobSchedulerStub.getPendingJobForPackage(
                        0, null, TEST_NAMESPACE, TEST_JOB_ID));
    }

    @Test
    public void testGetPendingJobForPackage_invalidNamespace_throwsIllegalArgumentException() {
        final int testUserId = 0;

        // Empty namespace throws IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () ->
                mService.mJobSchedulerStub.getPendingJobForPackage(
                        testUserId, TEST_PACKAGE, "", TEST_JOB_ID));

        // Namespace over 1000 characters throws IllegalArgumentException
        final String longNamespace = "a".repeat(1001);
        assertThrows(IllegalArgumentException.class, () ->
                mService.mJobSchedulerStub.getPendingJobForPackage(
                        testUserId, TEST_PACKAGE, longNamespace, TEST_JOB_ID));
    }

    @Test
    public void testGetPendingJobForPackage_permissionEnforcement() {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkPermission(
                        eq(android.Manifest.permission.DUMP),
                        anyInt(), anyInt());

        assertThrows(SecurityException.class, () ->
                mService.mJobSchedulerStub.getPendingJobForPackage(
                        0, TEST_PACKAGE, "ns", TEST_JOB_ID));
    }
}
