/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.usage;

import static android.app.supervision.flags.Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS;
import static android.app.usage.Flags.FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.IActivityManager;
import android.app.role.RoleManager;
import android.app.usage.AppStandbyInfo;
import android.app.usage.AppUsageDuration;
import android.app.usage.AppUsageDurationQuery;
import android.app.usage.Flags;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.app.usage.UsageStatsManagerInternal;
import android.app.usage.UsageStatsManagerInternal.AppUsageLimitListener;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;

import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.IoThread;
import com.android.server.LocalServices;
import com.android.server.SystemService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class UsageStatsServiceTest {
    private static final long TIMEOUT = 5000;
    private static final String TEST_PKG = "com.android.test";
    private static final String TEST_APP_PKG = "com.test.app";
    private static final String TEST_NEW_APP_PKG = "com.test.newapp";
    private static final String SIMULATED_WRITE_FAILURE = "Simulated write failure";
    private static final String TEST_ACTIVITY = "com.android.test.TestActivity";
    private static final String OTHER_PKG = "com.android.test1";
    private static final int TEST_USER_ID = 0;
    private static final int OTHER_USER_ID = 1;
    private static final int TEST_UID = 10100;
    private static final int PCC_UID = Process.getPrivateComputeCoreUidForAppUid(TEST_UID);
    private static final int OTHER_UID = 10200;
    private static final int TEST_PID = 1000;
    private static final int INVALID_PKG_UID = -1;
    private static final int TEST_INSTANCE_ID = 12345;
    private static final String GET_APP_STANDBY_BUCKET = "getAppStandbyBucket";
    private static final String GET_APP_MIN_STANDBY_BUCKET = "getAppMinStandbyBucket";
    private static final String IS_APP_INACTIVE = "isAppInactive";
    private static final String QUERY_EVENTS_FOR_PACKAGE = "queryEventsForPackage";
    private static final String GET_APP_STANDBY_BUCKETS = "getAppStandbyBuckets";
    private static final String QUERY_APP_USAGE_DURATION = "queryAppUsageDuration";
    private static final String SYSTEM_ENTITY = "system_entity";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    private UsageStatsService mService;
    private TestInjector mInjector;

    private MockitoSession mMockingSession;
    @Mock
    private Context mContext;
    @Mock
    private ContentResolver mContentResolver;
    @Mock
    private AlarmManager mAlarmManager;
    @Mock
    private RoleManager mRoleManager;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private AppOpsManager mAppOpsManager;
    @Mock
    private UserManager mUserManager;
    @Mock
    private PackageManager mPackageManager;

    private static class TestInjector extends UsageStatsService.Injector {
        int mCallingUid = Process.myUid();
        int mCallingPid = Process.myPid();

        @Override
        AppStandbyInternal getAppStandbyController(Context context) {
            return mock(AppStandbyInternal.class);
        }

        @Override
        int getCallingUid() {
            return mCallingUid;
        }

        @Override
        int getCallingPid() {
            return mCallingPid;
        }
    }

    @Before
    public void setUp() {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .mockStatic(FrameworkStatsLog.class)
                .mockStatic(Environment.class, Mockito.CALLS_REAL_METHODS)
                .mockStatic(UsageStatsProtoV2.class, Mockito.CALLS_REAL_METHODS)
                .strictness(Strictness.LENIENT)
                .startMocking();
        IActivityManager activityManager = ActivityManager.getService();
        spyOn(activityManager);
        try {
            doNothing().when(activityManager).registerUidObserver(any(), anyInt(), anyInt(), any());
        } catch (RemoteException e) {
            fail("registerUidObserver threw exception: " + e.getMessage());
        }
        LocalServices.removeAllServicesForTest();
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        mInjector = new TestInjector();
        mService = new UsageStatsService(mContext, mInjector);

        when(mContext.getContentResolver()).thenReturn(mContentResolver);
        when(mContext.getSystemService(AlarmManager.class)).thenReturn(mAlarmManager);
        when(mContext.getSystemService(RoleManager.class)).thenReturn(mRoleManager);
        when(mContext.getSystemService(Context.APP_OPS_SERVICE)).thenReturn(mAppOpsManager);
        when(mContext.getSystemService(Context.USER_SERVICE)).thenReturn(mUserManager);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        spyOn(mService);
        doNothing().when(mService).publishBinderServices();
        mService.onStart();
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
        LocalServices.removeAllServicesForTest();
    }

    @Test
    public void testUsageEventListener() throws Exception {
        TestUsageEventListener listener = new TestUsageEventListener();
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        usmi.registerListener(listener);

        UsageEvents.Event event = new UsageEvents.Event(UsageEvents.Event.CONFIGURATION_CHANGE, 10);
        usmi.reportEvent("com.android.test", 10, event.getEventType());
        listener.setExpectation(10, event);
        listener.mCountDownLatch.await(TIMEOUT, TimeUnit.MILLISECONDS);

        usmi.unregisterListener(listener);
        listener.reset();

        usmi.reportEvent("com.android.test", 0, UsageEvents.Event.CHOOSER_ACTION);
        Thread.sleep(TIMEOUT);
        assertNull(listener.mLastReceivedEvent);
    }

    // getAppStandbyBucket tests
    @Test
    public void getAppStandbyBucket_invalidPackageIdReturned_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/ TEST_PID, TEST_PKG,
                /*packageAppId=*/ INVALID_PKG_UID, GET_APP_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppStandbyBucket(TEST_PKG, TEST_PKG,
                        TEST_USER_ID));
    }

    @Test
    public void getAppStandbyBucket_sameUid_success() throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/ TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_STANDBY_BUCKET);
        mService.new BinderService().getAppStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID);
    }

    @Test
    public void getAppStandbyBucket_sameAppSameUserCallFromPcc_success()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_STANDBY_BUCKET);
        mService.new BinderService().getAppStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID);
    }

    @Test
    public void getAppStandbyBucket_sameAppDiffUserCallFromPcc_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, OTHER_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppStandbyBucket(TEST_PKG, TEST_PKG,
                        OTHER_USER_ID));
    }

    @Test
    public void getAppStandbyBucket_differentAppSameUserCallFromPcc_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, OTHER_PKG,
                /*packageAppId=*/ OTHER_UID, GET_APP_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppStandbyBucket(OTHER_PKG, TEST_PKG,
                        TEST_USER_ID));
    }

    // getAppMinStandbyBucket tests
    @Test
    public void getAppMinStandbyBucket_invalidPackageIdReturned_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/ TEST_PID, TEST_PKG,
                /*packageAppId=*/ INVALID_PKG_UID, GET_APP_MIN_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppMinStandbyBucket(TEST_PKG, TEST_PKG,
                        TEST_USER_ID));
    }

    @Test
    public void getAppMinStandbyBucket_sameUid_success() throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_MIN_STANDBY_BUCKET);
        mService.new BinderService().getAppMinStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID);
    }

    @Test
    public void getAppMinStandbyBucket_sameAppSameUserCallFromPcc_success()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_MIN_STANDBY_BUCKET);
        mService.new BinderService().getAppMinStandbyBucket(TEST_PKG, TEST_PKG, TEST_USER_ID);
    }

    @Test
    public void getAppMinStandbyBucket_sameAppDiffUserCallFromPcc_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, OTHER_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_MIN_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppMinStandbyBucket(TEST_PKG, TEST_PKG,
                        OTHER_USER_ID));
    }

    @Test
    public void getAppMinStandbyBucket_differentAppSameUserCallFromPcc_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, OTHER_PKG,
                /*packageAppId=*/ OTHER_UID, GET_APP_MIN_STANDBY_BUCKET);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().getAppMinStandbyBucket(OTHER_PKG, TEST_PKG,
                        TEST_USER_ID));
    }

    // isAppInactive tests
    @Test
    public void isAppInactive_invalidPackageIdReturned_returnsFalse()
            throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/ TEST_PID, TEST_PKG,
                /*packageAppId=*/ INVALID_PKG_UID, IS_APP_INACTIVE);
        assertFalse(mService.new BinderService().isAppInactive(TEST_PKG, TEST_USER_ID, TEST_PKG));
    }

    @Test
    public void isAppInactive_sameUid_returnsTrue() throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, IS_APP_INACTIVE);
        assertTrue(mService.new BinderService().isAppInactive(TEST_PKG, TEST_USER_ID, TEST_PKG));
    }

    @Test
    public void isAppInactive_sameAppSameUserCallFromPcc_returnsTrue()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, IS_APP_INACTIVE);
        assertTrue(mService.new BinderService().isAppInactive(TEST_PKG, TEST_USER_ID, TEST_PKG));
    }

    @Test
    public void isAppInactive_sameAppDiffUserCallFromPcc_returnsFalse()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, OTHER_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, IS_APP_INACTIVE);
        assertFalse(mService.new BinderService().isAppInactive(TEST_PKG, OTHER_USER_ID, TEST_PKG));
    }

    // queryEventsForPackage tests
    @Test
    public void queryEventsForPackage_invalidPackageIdReturned_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/ TEST_PID, TEST_PKG,
                /*packageAppId=*/ INVALID_PKG_UID, QUERY_EVENTS_FOR_PACKAGE);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().queryEventsForPackage(/* beginTime= */ 0,
                        /* endTime= */ 1000, TEST_PKG));
    }

    @Test
    public void queryEventsForPackage_sameUid_success() throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, /*callingPid*/TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, QUERY_EVENTS_FOR_PACKAGE);
        mService.new BinderService().queryEventsForPackage(/* beginTime= */ 0, /* endTime= */ 1000,
                TEST_PKG);
    }

    @Test
    public void queryEventsForPackage_sameAppSameUserCallFromPcc_success()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, QUERY_EVENTS_FOR_PACKAGE);
        mService.new BinderService().queryEventsForPackage(/* beginTime= */ 0, /* endTime= */ 1000,
                TEST_PKG);
    }

    @Test
    public void queryEventsForPackage_differentAppSameUserCallFromPcc_throws()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, OTHER_PKG,
                /*packageAppId=*/ OTHER_UID, QUERY_EVENTS_FOR_PACKAGE);
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().queryEventsForPackage(/* beginTime= */ 0,
                        /* endTime= */ 1000, OTHER_PKG));
    }

    // getAppStandbyBuckets tests
    @Test
    public void getAppStandbyBuckets_sameUid_unfiltered()
            throws Exception {
        setupCallingState(/*callingUid=*/ TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_STANDBY_BUCKETS);

        ParceledListSlice<AppStandbyInfo> slice = mService.new BinderService()
                .getAppStandbyBuckets(TEST_PKG, TEST_USER_ID);
        assertEquals(1, slice.getList().size());
        assertEquals(TEST_PKG, slice.getList().get(0).mPackageName);
    }

    @Test
    public void getAppStandbyBuckets_sameAppSameUserCallFromPcc_unfiltered()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, TEST_PKG,
                /*packageAppId=*/ TEST_UID, GET_APP_STANDBY_BUCKETS);

        ParceledListSlice<AppStandbyInfo> slice = mService.new BinderService()
                .getAppStandbyBuckets(TEST_PKG, TEST_USER_ID);
        assertEquals(1, slice.getList().size());
        assertEquals(TEST_PKG, slice.getList().get(0).mPackageName);
    }

    @Test
    public void getAppStandbyBuckets_differentAppSameUserCallFromPcc_filtered()
            throws Exception {
        setupCallingState(/*callingUid=*/ PCC_UID, TEST_USER_ID, TEST_PID, OTHER_PKG,
                /*packageAppId=*/ OTHER_UID, GET_APP_STANDBY_BUCKETS);

        ParceledListSlice<AppStandbyInfo> slice = mService.new BinderService()
                .getAppStandbyBuckets(TEST_PKG, TEST_USER_ID);
        assertTrue(slice.getList().isEmpty());
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportPastUsageStart_throwsSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportPastUsageStart");
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().reportPastUsageStart(
                        mock(IBinder.class), "token", 0, OTHER_PKG));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportUsageStop_throwsSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportUsageStop");
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().reportUsageStop(
                        mock(IBinder.class), "token", OTHER_PKG));
    }

    @Test
    @DisableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportPastUsageStart_doesNotThrowSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportPastUsageStart");
        mService.new BinderService().reportPastUsageStart(
                mock(IBinder.class), "token", 0, OTHER_PKG);
    }

    @Test
    @DisableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportUsageStop_doesNotThrowSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportUsageStop");
        // An IllegalArgumentException is expected here because the usage session was never
        // started, rather than a SecurityException because the caller check is not enabled
        // (i.e. the flag is OFF).
        assertThrows(IllegalArgumentException.class,
                () -> mService.new BinderService().reportUsageStop(
                        mock(IBinder.class), "token", OTHER_PKG));
    }

    @Test
    @EnableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportUsageStart_throwsSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportUsageStart");
        assertThrows(SecurityException.class,
                () -> mService.new BinderService().reportUsageStart(
                        mock(IBinder.class), "token", OTHER_PKG));
    }

    @Test
    @DisableFlags(FLAG_ENFORCE_CALLER_CHECK_ON_USAGE_REPORTING)
    public void reportUsageStart_doesNotThrowSecurityExceptionWithMismatchedPackage()
            throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, OTHER_PKG, OTHER_UID,
                "reportUsageStart");
        mService.new BinderService().reportUsageStart(
                mock(IBinder.class), "token", OTHER_PKG);
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_flagDisabled_returnsEmptyList() throws Exception {
        setupCallingState(
                /* callingUid= */ TEST_UID,
                TEST_USER_ID,
                TEST_PID,
                TEST_PKG,
                /* packageAppId= */ TEST_UID,
                QUERY_APP_USAGE_DURATION);

        ParceledListSlice<AppUsageDuration> result =
                mService.new BinderService()
                        .queryAppUsageDuration(
                                new AppUsageDurationQuery.Builder(
                                                0L, 1000L, UsageStatsManager.INTERVAL_DAILY)
                                        .build(),
                                TEST_USER_ID,
                                TEST_PKG);

        assertNotNull(result);
        assertTrue(result.getList().isEmpty());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_noQueryAppUsageDurationPermission_throws() throws Exception {
        setupCallingState(
                /* callingUid= */ TEST_UID,
                TEST_USER_ID,
                TEST_PID,
                TEST_PKG,
                /* packageAppId= */ TEST_UID,
                QUERY_APP_USAGE_DURATION);

        when(mContext.checkCallingPermission(Manifest.permission.QUERY_APP_USAGE))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(
                SecurityException.class,
                () ->
                        mService.new BinderService()
                                .queryAppUsageDuration(
                                        new AppUsageDurationQuery.Builder(
                                                        0L, 1000L, UsageStatsManager.INTERVAL_DAILY)
                                                .build(),
                                        TEST_USER_ID,
                                        TEST_PKG));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_withPermission_returnsResults() throws Exception {
        setupCallingState(
                /* callingUid= */ TEST_UID,
                TEST_USER_ID,
                TEST_PID,
                TEST_PKG,
                /* packageAppId= */ TEST_UID,
                QUERY_APP_USAGE_DURATION);

        grantQueryAppUsagePermission();

        // Mock the internal service call to simulate an unlocked user returning data
        doReturn(new ArrayList<AppUsageDuration>())
                .when(mService)
                .queryAppUsageDuration(
                        eq(TEST_USER_ID), any(AppUsageDurationQuery.class), anyBoolean());

        ParceledListSlice<AppUsageDuration> result =
                mService.new BinderService()
                        .queryAppUsageDuration(
                                new AppUsageDurationQuery.Builder(
                                                0L, 1000L, UsageStatsManager.INTERVAL_DAILY)
                                        .build(),
                                TEST_USER_ID,
                                TEST_PKG);

        assertNotNull(result);
        assertTrue(result.getList().isEmpty());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_obfuscatesInstantApps() throws Exception {
        setupCallingState(
                /* callingUid= */ TEST_UID,
                TEST_USER_ID,
                TEST_PID,
                TEST_PKG,
                /* packageAppId= */ TEST_UID,
                QUERY_APP_USAGE_DURATION);

        grantQueryAppUsagePermission();

        // Simulate that the caller cannot access instant apps, and TEST_PKG is an instant app.
        when(mPackageManagerInternal.canAccessInstantApps(TEST_UID, TEST_USER_ID))
                .thenReturn(false);
        when(mPackageManagerInternal.isPackageEphemeral(TEST_USER_ID, TEST_PKG)).thenReturn(true);

        // Setup real UserUsageStatsService and populate fake data without reflection or mocks.
        File testDir = mTemporaryFolder.newFolder();
        try {
            long currentTimeMs = System.currentTimeMillis();
            UserUsageStatsService userUsageStatsService =
                    setupUserUsageStatsService(TEST_USER_ID, testDir, currentTimeMs);

            long baseTime1 = currentTimeMs - 10000;
            long baseTime2 = currentTimeMs - 5000;
            IntervalStats dailyStats =
                    userUsageStatsService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY];
            dailyStats.update(
                    TEST_PKG,
                    TEST_ACTIVITY,
                    baseTime1,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    TEST_INSTANCE_ID);
            dailyStats.update(
                    TEST_PKG,
                    TEST_ACTIVITY,
                    baseTime2,
                    UsageEvents.Event.ACTIVITY_STOPPED,
                    TEST_INSTANCE_ID);

            ParceledListSlice<AppUsageDuration> result =
                    mService.new BinderService()
                            .queryAppUsageDuration(
                                    new AppUsageDurationQuery.Builder(
                                                    currentTimeMs - 20000,
                                                    currentTimeMs,
                                                    UsageStatsManager.INTERVAL_DAILY)
                                            .build(),
                                    TEST_USER_ID,
                                    TEST_PKG);

            assertNotNull(result);
            assertFalse(result.getList().isEmpty());

            AppUsageDuration appUsageDuration = result.getList().get(0);
            assertEquals(UsageEvents.INSTANT_APP_PACKAGE_NAME, appUsageDuration.getPackageName());
            assertEquals(5000L, appUsageDuration.getTotalUsageDurationMillis());
        } finally {
            mService.removeUserUsageStatsServiceForTest(TEST_USER_ID);
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void queryAppUsageDuration_appIsRunning_returnsPartialAppUsage() throws Exception {
        // Mock dependencies
        mService.mPackageManagerInternal = mock(PackageManagerInternal.class);
        when(mService.mPackageManagerInternal.getPackageUid(anyString(), anyInt(), anyInt()))
                .thenReturn(TEST_INSTANCE_ID);

        // Setup UserUsageStatsService with a test directory
        File testDir = mTemporaryFolder.newFolder();
        try {
            long currentTimeMs = System.currentTimeMillis();
            UserUsageStatsService userUsageStatsService =
                    setupUserUsageStatsService(TEST_USER_ID, testDir, currentTimeMs);

            long baseTime1 = currentTimeMs - 10000;
            long baseTime2 = currentTimeMs - 5000;
            long baseTime3 = currentTimeMs - 2000;
            IntervalStats dailyStats =
                    userUsageStatsService.mCurrentStats[UsageStatsManager.INTERVAL_DAILY];
            // Complete usage cycle (5000ms)
            dailyStats.update(
                    TEST_PKG,
                    TEST_ACTIVITY,
                    baseTime1,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    TEST_INSTANCE_ID);
            dailyStats.update(
                    TEST_PKG,
                    TEST_ACTIVITY,
                    baseTime2,
                    UsageEvents.Event.ACTIVITY_STOPPED,
                    TEST_INSTANCE_ID);
            // Partial usage cycle (started 2000ms ago)
            dailyStats.update(
                    TEST_PKG,
                    TEST_ACTIVITY,
                    baseTime3,
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    TEST_INSTANCE_ID);

            long startTimeMillis = currentTimeMs - TimeUnit.HOURS.toMillis(1);
            long endTimeMillis = currentTimeMs + TimeUnit.HOURS.toMillis(1);

            long beforeQueryTime = System.currentTimeMillis();
            List<AppUsageDuration> appUsageDurations =
                    mService.queryAppUsageDuration(
                            TEST_USER_ID,
                            new AppUsageDurationQuery.Builder(
                                            startTimeMillis,
                                            endTimeMillis,
                                            UsageStatsManager.INTERVAL_DAILY)
                                    .build(),
                            true);
            long afterQueryTime = System.currentTimeMillis();

            assertNotNull(appUsageDurations);
            assertFalse(appUsageDurations.isEmpty());

            AppUsageDuration appUsageDuration =
                    appUsageDurations.stream()
                            .filter(d -> TEST_PKG.equals(d.getPackageName()))
                            .findFirst()
                            .orElse(null);
            assertNotNull(appUsageDuration);

            long completedDurationMs = baseTime2 - baseTime1;
            long minExpectedMs = completedDurationMs + (beforeQueryTime - baseTime3);
            long maxExpectedMs = completedDurationMs + (afterQueryTime - baseTime3);
            long durationMs = appUsageDuration.getTotalUsageDurationMillis();

            assertTrue(
                    "Usage duration " + durationMs + "ms should be >= " + minExpectedMs + "ms",
                    durationMs >= minExpectedMs);
            assertTrue(
                    "Usage duration " + durationMs + "ms should be <= " + maxExpectedMs + "ms",
                    durationMs <= maxExpectedMs);
        } finally {
            mService.removeUserUsageStatsServiceForTest(TEST_USER_ID);
        }
    }

    private static class TestUsageEventListener
            implements UsageStatsManagerInternal.UsageEventListener {
        UsageEvents.Event mLastReceivedEvent;
        int mLastReceivedUserId;
        UsageEvents.Event mExpectedEvent;
        int mExpectedUserId;
        CountDownLatch mCountDownLatch;

        @Override
        public void onUsageEvent(int userId, UsageEvents.Event event) {
            mLastReceivedUserId = userId;
            mLastReceivedEvent = event;
            if (mCountDownLatch != null && userId == mExpectedUserId
                    && event.getEventType() == mExpectedEvent.getEventType()) {
                mCountDownLatch.countDown();
            }
        }

        private void setExpectation(int userId, UsageEvents.Event event) {
            mExpectedUserId = userId;
            mExpectedEvent = event;
            mCountDownLatch = new CountDownLatch(1);
        }

        private void reset() {
            mLastReceivedUserId = mExpectedUserId = -1;
            mLastReceivedEvent = mExpectedEvent = null;
            mCountDownLatch = null;
        }
    }

    /**
     * Sets up the mocking state for binder calls, including the calling UID, PID, user,
     * and package information.
     *
     * @param callingUid   The UID of the calling process.
     * @param userId       The user ID associated with the call.
     * @param callingPid   The PID of the calling process.
     * @param targetPkg    The package name being targeted by the call.
     * @param packageAppId The app ID of the target package.
     * @param name         The name of the method being tested, used to configure specific mock
     *                     behaviors.
     */
    private void setupCallingState(int callingUid, int userId, int callingPid, String targetPkg,
            int packageAppId, String name) throws Exception {
        mInjector.mCallingUid = callingUid;
        mInjector.mCallingPid = callingPid;

        IActivityManager activityManager = ActivityManager.getService();
        when(activityManager.handleIncomingUser(eq(callingPid), eq(callingUid), eq(userId),
                /* allowAll= */ eq(false), /* requireFull= */ anyBoolean(), eq(name),
                /* callerPackage= */ any())).thenReturn(userId);

        final int packageUid = packageAppId > 0 ? UserHandle.getUid(userId, packageAppId)
                : Process.INVALID_UID;
        when(mPackageManagerInternal.getPackageUid(targetPkg, /* flags= */ 0, userId))
                .thenReturn(packageUid);

        // We only want the function call outcome to be affected by isCallerFromSameUserAndApp in
        // the tests.
        if (IS_APP_INACTIVE.equals(name)) {
            when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                    .thenReturn(AppOpsManager.MODE_ALLOWED);
            when(mService.mAppStandby.isAppIdleFiltered(anyString(), anyInt(), anyLong(),
                    anyBoolean())).thenReturn(true);
        } else if (GET_APP_STANDBY_BUCKETS.equals(name)) {
            when(mContext.checkCallingPermission(Manifest.permission.PACKAGE_USAGE_STATS))
                    .thenReturn(PackageManager.PERMISSION_GRANTED);
            when(mPackageManagerInternal.isPackageEphemeral(userId, targetPkg))
                    .thenReturn(true);
            when(mPackageManagerInternal.canAccessInstantApps(callingUid,
                    userId)).thenReturn(false);
            AppStandbyInfo info = new AppStandbyInfo(targetPkg,
                    UsageStatsManager.STANDBY_BUCKET_ACTIVE);
            when(mService.mAppStandby.getAppStandbyBuckets(userId))
                    .thenReturn(new ArrayList<>(Collections.singletonList(info)));
        } else if (QUERY_APP_USAGE_DURATION.equals(name)) {
            when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                    .thenReturn(AppOpsManager.MODE_DEFAULT);
            when(mContext.checkCallingPermission(anyString()))
                    .thenReturn(PackageManager.PERMISSION_DENIED);
        } else {
            when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                    .thenReturn(AppOpsManager.MODE_ERRORED);
            when(mContext.checkCallingPermission(anyString()))
                    .thenReturn(PackageManager.PERMISSION_DENIED);
            when(mContext.checkCallingOrSelfPermission(anyString()))
                    .thenReturn(PackageManager.PERMISSION_DENIED);
        }
    }

    /**
     * Verifies that queryEvents logs accurate timespan even with Long.MAX_VALUE.
     * This covers the effectiveEndTime calculation logic in UsageStatsService
     */
    @Test
    public void testQueryEvents_clampedEndTime_logsAccurateTimespan() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID, "queryEvents");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        final long beginTime = System.currentTimeMillis() - 5000L;
        final long endTime = Long.MAX_VALUE;

        mService.new BinderService().queryEvents(beginTime, endTime, TEST_PKG);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                eq(TEST_UID),
                anyInt(),
                longThat(timeSpan -> timeSpan >= 5000L),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)
        ));
    }

    /**
     * Verifies that queryEventsWithFilter logs metrics correctly.
     */
    @Test
    public void testQueryEventsWithFilter_logsMetrics() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsWithFilter");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        UsageEventsQuery query = new UsageEventsQuery.Builder(1000L, 2000L)
                .setPackageNames(TEST_PKG)
                .build();

        mService.new BinderService().queryEventsWithFilter(query, TEST_PKG);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                eq(TEST_UID),
                anyInt(),
                eq(1000L),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)
        ));
    }

    /**
     * Verifies that queryEventsForPackage logs metrics correctly.
     */
    @Test
    public void testQueryEventsForPackage_logsMetrics() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsForPackage");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        mService.new BinderService().queryEventsForPackage(5000L, 8000L, TEST_PKG);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                eq(TEST_UID),
                anyInt(),
                eq(3000L),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)
        ));
    }

    @Test
    public void testQueryEvents_permissionDenied_doesNotLogMetrics() throws Exception {
        setupCallingState(OTHER_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID, "queryEvents");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ERRORED);

        final long beginTime = System.currentTimeMillis() - 5000L;
        final long endTime = System.currentTimeMillis();

        final UsageEvents result = mService.new BinderService().queryEvents(beginTime, endTime,
                TEST_PKG);
        assertNull(result);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                anyInt(),
                anyInt(),
                anyLong(),
                anyInt(),
                anyLong()
        ), never());
    }

    @Test
    public void testQueryEventsWithFilter_permissionDenied_doesNotLogMetrics() throws Exception {
        setupCallingState(OTHER_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsWithFilter");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ERRORED);

        UsageEventsQuery query = new UsageEventsQuery.Builder(1000L, 2000L)
                .build();

        final UsageEvents result = mService.new BinderService().queryEventsWithFilter(query,
                TEST_PKG);
        assertNull(result);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                anyInt(),
                anyInt(),
                anyLong(),
                anyInt(),
                anyLong()
        ), never());
    }

    @Test
    public void testQueryEventsForPackage_callerIsNotSameApp_doesNotLogMetrics() throws Exception {
        setupCallingState(OTHER_UID, TEST_USER_ID, TEST_PID, OTHER_PKG,
                OTHER_UID, "queryEventsForPackage");

        assertThrows(SecurityException.class,
                () -> mService.new BinderService().queryEventsForPackage(0, 1000, TEST_PKG));

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                anyInt(),
                anyInt(),
                anyLong(),
                anyInt(),
                anyLong()
        ), never());
    }

    /**
     * Verifies that queryEventsForUser logs metrics correctly.
     */
    @Test
    public void testQueryEventsForUser_logsMetrics() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsForUser");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        mService.new BinderService().queryEventsForUser(5000L, 8000L, TEST_USER_ID, TEST_PKG);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                eq(TEST_UID),
                anyInt(),
                eq(3000L),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)
        ));
    }

    /**
     * Verifies that queryEventsForPackageForUser logs metrics correctly.
     */
    @Test
    public void testQueryEventsForPackageForUser_logsMetrics() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsForPackageForUser");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        mService.new BinderService().queryEventsForPackageForUser(5000L, 8000L,
                TEST_USER_ID, TEST_PKG, TEST_PKG);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                eq(TEST_UID),
                anyInt(),
                eq(3000L),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)
        ));
    }

    @Test
    public void testQueryEventsForPackageForUser_permissionDenied_doesNotLogMetrics()
            throws Exception {
        setupCallingState(OTHER_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID,
                "queryEventsForPackageForUser");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ERRORED);

        final UsageEvents result = mService.new BinderService().queryEventsForPackageForUser(
                5000L, 8000L, TEST_USER_ID, TEST_PKG, TEST_PKG);
        assertNull(result);

        verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS),
                anyInt(),
                anyInt(),
                anyLong(),
                anyInt(),
                anyLong()
        ), never());
    }

    /**
     * Verifies that queryEvents logs time since last query correctly.
     */
    @Test
    public void testQueryEvents_logsTimeSinceLastQuery() throws Exception {
        setupCallingState(TEST_UID, TEST_USER_ID, TEST_PID, TEST_PKG, TEST_UID, "queryEvents");
        when(mAppOpsManager.noteOp(anyInt(), anyInt(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        mService.new BinderService().queryEvents(1000L, 2000L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__FIRST_QUERY),
                eq(0L)));

        mService.new BinderService().queryEvents(5000L, 8000L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__CONTINUOUS),
                eq(3000L)));

        mService.new BinderService().queryEvents(4000L, 6000L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__OVERLAP),
                eq(1000L))); // Accurate overlap duration: min(6000, 8000) - max(4000, 5000) = 1000

        mService.new BinderService().queryEvents(100L, 500L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__CONTINUOUS),
                eq(0L))); // Disjoint past query

        // Contained query
        mService.new BinderService().queryEvents(200L, 300L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__OVERLAP),
                eq(100L))); // Overlap duration: min(300, 500) - max(200, 100) = 100

        // Overlapping query with different magnitude
        mService.new BinderService().queryEvents(250L, 350L, TEST_PKG);
        verify(() -> FrameworkStatsLog.write(anyInt(), anyInt(), anyInt(),
                anyLong(),
                eq(FrameworkStatsLog.APP_USAGE_QUERY_EVENT_STATS__INTERVAL_TYPE__OVERLAP),
                eq(50L))); // Overlap duration: min(350, 300) - max(250, 200) = 50
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAppUsageLimitListener_RegisterAndUnregister() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        UsageStatsManagerInternal.AppUsageLimitListener listener =
                mock(UsageStatsManagerInternal.AppUsageLimitListener.class);
        usmi.registerAppUsageLimitListener(SYSTEM_ENTITY, listener);

        assertEquals(listener, mService.getAppUsageLimitListener(SYSTEM_ENTITY));

        usmi.unregisterAppUsageLimitListener(SYSTEM_ENTITY);
        assertNull(mService.getAppUsageLimitListener(SYSTEM_ENTITY));
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAppUsageLimitListener_Register_FlagDisabled() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        UsageStatsManagerInternal.AppUsageLimitListener listener =
                mock(UsageStatsManagerInternal.AppUsageLimitListener.class);
        usmi.registerAppUsageLimitListener(SYSTEM_ENTITY, listener);

        assertNull(mService.getAppUsageLimitListener(SYSTEM_ENTITY));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAppUsageLimitListener_UnregisterMissingListener() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        usmi.unregisterAppUsageLimitListener(SYSTEM_ENTITY);

        assertNull(mService.getAppUsageLimitListener(SYSTEM_ENTITY));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testGetDailyUsageMillis_FlagEnabled() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        List<AppUsageDuration> mockResults = new ArrayList<>();
        mockResults.add(
                new AppUsageDuration(
                        TEST_PKG,
                        /* totalUsageDurationMillis= */ 1000L,
                        /* startTimeMillis= */ 0L,
                        /* endTimeMillis= */ 1000L));
        doReturn(mockResults)
                .when(mService)
                .queryAppUsageDuration(
                        eq(TEST_USER_ID), any(AppUsageDurationQuery.class), anyBoolean());

        long dailyUsage = usmi.getDailyUsageMillis(TEST_USER_ID, TEST_PKG);
        assertEquals(1000L, dailyUsage);
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testGetDailyUsageMillis_FlagDisabled() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        long dailyUsage = usmi.getDailyUsageMillis(TEST_USER_ID, TEST_PKG);
        assertEquals(0L, dailyUsage);
    }

    @Test
    public void testGetDailyUsageMillis_InvalidPackageName_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () -> usmi.getDailyUsageMillis(TEST_USER_ID, ""));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAddAppUsageLimit_ValidParameters_Success() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        AppUsageLimitListener listener = mock(AppUsageLimitListener.class);
        usmi.registerAppUsageLimitListener(SYSTEM_ENTITY, listener);
        spyOn(mService.mAppTimeLimit);

        List<AppUsageDuration> mockResults = new ArrayList<>();
        mockResults.add(
                new AppUsageDuration(
                        TEST_PKG,
                        /* totalUsageDurationMillis= */ 300L,
                        /* startTimeMillis= */ 0L,
                        /* endTimeMillis= */ 300L));
        doReturn(mockResults)
                .when(mService)
                .queryAppUsageDuration(
                        eq(TEST_USER_ID), any(AppUsageDurationQuery.class), anyBoolean());

        // Valid parameters should not throw any exceptions
        long[] thresholds = new long[] {500L, 0L};
        usmi.addAppUsageLimit(TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, thresholds);

        verify(mService.mAppTimeLimit)
                .addAppUsageLimit(
                        TEST_USER_ID,
                        TEST_PKG,
                        /* timeLimitMs= */ 1000L,
                        /* timeUsedMs= */ 300L,
                        SYSTEM_ENTITY,
                        new long[] {0L, 500L});
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAddAppUsageLimit_FlagDisabled_ReturnsEarly() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        spyOn(mService.mAppTimeLimit);

        // Valid parameters should not throw when flag is disabled, but returns early
        usmi.addAppUsageLimit(TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, new long[] {500L});

        verify(mService.mAppTimeLimit, never())
                .addAppUsageLimit(anyInt(), anyString(), anyLong(), anyLong(), anyString(), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testAddAppUsageLimit_FlagDisabled_InvalidParameters_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                NullPointerException.class,
                () -> usmi.addAppUsageLimit(TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, null));
    }

    @Test
    public void testAddAppUsageLimit_InvalidPackageName_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, "", 1000L, SYSTEM_ENTITY, new long[] {500L}));
    }

    @Test
    public void testAddAppUsageLimit_NonPositiveTimeLimit_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, 0L, SYSTEM_ENTITY, new long[] {500L}));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, -500L, SYSTEM_ENTITY, new long[] {500L}));
    }

    @Test
    public void testAddAppUsageLimit_InvalidSystemEntity_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () -> usmi.addAppUsageLimit(TEST_USER_ID, TEST_PKG, 1000L, "", new long[] {500L}));
    }

    @Test
    public void testAddAppUsageLimit_NullThresholds_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                NullPointerException.class,
                () -> usmi.addAppUsageLimit(TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, null));
    }

    @Test
    public void testAddAppUsageLimit_EmptyThresholds_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, new long[] {}));
    }

    @Test
    public void testAddAppUsageLimit_NegativeThresholds_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, new long[] {-10L}));
    }

    @Test
    public void testAddAppUsageLimit_DuplicateThresholds_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID,
                                TEST_PKG,
                                1000L,
                                SYSTEM_ENTITY,
                                new long[] {500L, 500L}));
    }

    @Test
    public void testAddAppUsageLimit_ThresholdExceedsTimeLimit_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, new long[] {1500L}));
    }

    @Test
    public void testAddAppUsageLimit_ThresholdEqualToTimeLimit_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        usmi.addAppUsageLimit(
                                TEST_USER_ID, TEST_PKG, 1000L, SYSTEM_ENTITY, new long[] {1000L}));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testRemoveAppUsageLimit_ValidParameters_Success() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        spyOn(mService.mAppTimeLimit);

        // Valid parameters should not throw any exceptions
        usmi.removeAppUsageLimit(TEST_USER_ID, TEST_PKG, SYSTEM_ENTITY);
        verify(mService.mAppTimeLimit).removeAppUsageLimit(TEST_USER_ID, TEST_PKG, SYSTEM_ENTITY);
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testRemoveAppUsageLimit_FlagDisabled_ReturnsEarly() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        spyOn(mService.mAppTimeLimit);

        // Valid parameters should not throw when flag is disabled, but returns early
        usmi.removeAppUsageLimit(TEST_USER_ID, TEST_PKG, SYSTEM_ENTITY);
        verify(mService.mAppTimeLimit, never())
                .removeAppUsageLimit(anyInt(), anyString(), anyString());
    }

    @Test
    public void testRemoveAppUsageLimit_InvalidPackageName_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () -> usmi.removeAppUsageLimit(TEST_USER_ID, "", SYSTEM_ENTITY));
    }

    @Test
    public void testRemoveAppUsageLimit_InvalidSystemEntity_Throws() {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        assertThrows(
                IllegalArgumentException.class,
                () -> usmi.removeAppUsageLimit(TEST_USER_ID, TEST_PKG, ""));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testBootPhase_SchedulesMidnightAlarm() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                any(AlarmManager.OnAlarmListener.class),
                any(Handler.class)
        );
    }

    @Test
    @DisableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testBootPhase_FlagDisabled_DoesNotScheduleMidnightAlarm() {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        verify(mAlarmManager, never())
                .setExact(
                        eq(AlarmManager.RTC),
                        anyLong(),
                        eq("UsageStatsService.MidnightAlarm"),
                        any(AlarmManager.OnAlarmListener.class),
                        any(Handler.class));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testMidnightAlarm_ResetsUsageAndReschedules() throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        UsageStatsManagerInternal.AppUsageLimitListener listener =
                mock(UsageStatsManagerInternal.AppUsageLimitListener.class);
        usmi.registerAppUsageLimitListener(SYSTEM_ENTITY, listener);

        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<AlarmManager.OnAlarmListener> alarmListenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                alarmListenerCaptor.capture(),
                any(Handler.class)
        );

        spyOn(mService.mAppTimeLimit);

        alarmListenerCaptor.getValue().onAlarm();
        waitForBackgroundThread();

        verify(mService.mAppTimeLimit).onMidnightReset(anyLong());
        verify(listener).onDailyUsageReset();

        verify(mAlarmManager, times(2)).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                any(AlarmManager.OnAlarmListener.class),
                any(Handler.class)
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testTimeChangedReceiver_CancelsAndReschedulesAlarm() throws Exception {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        verify(mContext, atLeastOnce()).registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(UserHandle.ALL),
                filterCaptor.capture(),
                eq(null),
                any(Handler.class),
                eq(Context.RECEIVER_NOT_EXPORTED)
        );

        BroadcastReceiver receiver = null;
        List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        List<IntentFilter> filters = filterCaptor.getAllValues();
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).hasAction(Intent.ACTION_TIME_CHANGED)) {
                receiver = receivers.get(i);
                break;
            }
        }
        assertNotNull("TimeChangedReceiver not registered", receiver);

        ArgumentCaptor<AlarmManager.OnAlarmListener> alarmListenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                alarmListenerCaptor.capture(),
                any(Handler.class)
        );

        Intent intent = new Intent(Intent.ACTION_TIME_CHANGED);
        receiver.onReceive(mContext, intent);
        waitForIoHandler();

        verify(mAlarmManager).cancel(eq(alarmListenerCaptor.getValue()));

        verify(mAlarmManager, times(2)).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                any(AlarmManager.OnAlarmListener.class),
                any(Handler.class)
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testTimeChangedReceiver_MissedRollover_TriggersResetAndReschedules()
            throws Exception {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        verify(mContext, atLeastOnce()).registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(UserHandle.ALL),
                filterCaptor.capture(),
                eq(null),
                any(Handler.class),
                eq(Context.RECEIVER_NOT_EXPORTED)
        );

        BroadcastReceiver receiver = null;
        List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        List<IntentFilter> filters = filterCaptor.getAllValues();
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).hasAction(Intent.ACTION_TIME_CHANGED)) {
                receiver = receivers.get(i);
                break;
            }
        }
        assertNotNull("TimeChangedReceiver not registered", receiver);

        ArgumentCaptor<AlarmManager.OnAlarmListener> alarmListenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                alarmListenerCaptor.capture(),
                any(Handler.class)
        );

        // Simulate a time jump forward past the scheduled midnight alarm time.
        // Set the scheduled time in the past relative to the current time.
        mService.mMidnightAlarmScheduledTime = System.currentTimeMillis() - 1000;

        spyOn(mService.mAppTimeLimit);

        Intent intent = new Intent(Intent.ACTION_TIME_CHANGED);
        receiver.onReceive(mContext, intent);
        waitForIoHandler();

        verify(mService.mAppTimeLimit).onMidnightReset(anyLong());
        verify(mAlarmManager).cancel(eq(alarmListenerCaptor.getValue()));

        verify(mAlarmManager, times(2)).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                any(AlarmManager.OnAlarmListener.class),
                any(Handler.class)
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testTimeChangedReceiver_TimezoneShiftPastMidnight_TriggersResetAndReschedules()
            throws Exception {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        verify(mContext, atLeastOnce()).registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(UserHandle.ALL),
                filterCaptor.capture(),
                eq(null),
                any(Handler.class),
                eq(Context.RECEIVER_NOT_EXPORTED)
        );

        BroadcastReceiver receiver = null;
        List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        List<IntentFilter> filters = filterCaptor.getAllValues();
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).hasAction(Intent.ACTION_TIME_CHANGED)) {
                receiver = receivers.get(i);
                break;
            }
        }
        assertNotNull("TimeChangedReceiver not registered", receiver);

        ArgumentCaptor<AlarmManager.OnAlarmListener> alarmListenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                alarmListenerCaptor.capture(),
                any(Handler.class)
        );

        // Simulate timezone shift past midnight by setting the expected next reset date
        // in mNextResetLocalDate to today's local date.
        // This ensures the current system time (now) is at or after startOfDay(today),
        // triggering a daily reset.
        mService.mNextResetLocalDate = LocalDate.now(ZoneId.systemDefault());

        spyOn(mService.mAppTimeLimit);

        Intent intent = new Intent(Intent.ACTION_TIMEZONE_CHANGED);
        receiver.onReceive(mContext, intent);
        waitForIoHandler();

        verify(mService.mAppTimeLimit).onMidnightReset(anyLong());
        verify(mAlarmManager).cancel(eq(alarmListenerCaptor.getValue()));

        verify(mAlarmManager, times(2)).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                any(AlarmManager.OnAlarmListener.class),
                any(Handler.class)
        );
    }

    private void grantQueryAppUsagePermission() {
        when(mContext.checkCallingPermission(android.Manifest.permission.QUERY_APP_USAGE))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testTimeChangedReceiver_InvalidTimezoneExtra_FallsBackToSystemDefault()
            throws Exception {
        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> filterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        verify(mContext, atLeastOnce()).registerReceiverAsUser(
                receiverCaptor.capture(),
                eq(UserHandle.ALL),
                filterCaptor.capture(),
                eq(null),
                any(Handler.class),
                eq(Context.RECEIVER_NOT_EXPORTED)
        );

        BroadcastReceiver receiver = null;
        List<BroadcastReceiver> receivers = receiverCaptor.getAllValues();
        List<IntentFilter> filters = filterCaptor.getAllValues();
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).hasAction(Intent.ACTION_TIME_CHANGED)) {
                receiver = receivers.get(i);
                break;
            }
        }
        assertNotNull("TimeChangedReceiver not registered", receiver);

        Intent intent = new Intent(Intent.ACTION_TIMEZONE_CHANGED);
        intent.putExtra(Intent.EXTRA_TIMEZONE, "INVALID/TIMEZONE_NAME");

        // Should fall back to ZoneId.systemDefault() without crashing
        receiver.onReceive(mContext, intent);
        waitForIoHandler();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    public void testMidnightAlarm_ListenerThrowsException_ContinuesNotifyingRemainingListeners()
            throws Exception {
        UsageStatsManagerInternal usmi = LocalServices.getService(UsageStatsManagerInternal.class);
        UsageStatsManagerInternal.AppUsageLimitListener faultyListener =
                mock(UsageStatsManagerInternal.AppUsageLimitListener.class);
        UsageStatsManagerInternal.AppUsageLimitListener validListener =
                mock(UsageStatsManagerInternal.AppUsageLimitListener.class);

        org.mockito.Mockito.doThrow(new RuntimeException("Test Exception"))
                .when(faultyListener).onDailyUsageReset();

        usmi.registerAppUsageLimitListener("faulty_entity", faultyListener);
        usmi.registerAppUsageLimitListener("valid_entity", validListener);

        mService.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY);

        ArgumentCaptor<AlarmManager.OnAlarmListener> alarmListenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).setExact(
                eq(AlarmManager.RTC),
                anyLong(),
                eq("UsageStatsService.MidnightAlarm"),
                alarmListenerCaptor.capture(),
                any(Handler.class)
        );

        alarmListenerCaptor.getValue().onAlarm();
        waitForBackgroundThread();

        verify(faultyListener).onDailyUsageReset();
        verify(validListener).onDailyUsageReset();
    }

    private void waitForIoHandler() throws Exception {
        waitForHandler(IoThread.getHandler(), "mIoHandler");
    }

    private void waitForBackgroundThread() throws Exception {
        waitForHandler(BackgroundThread.getHandler(), "BackgroundThread");
    }

    private void waitForHandler(Handler handler, String name) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        handler.post(latch::countDown);
        if (!latch.await(TIMEOUT, TimeUnit.MILLISECONDS)) {
            fail("Timed out waiting for " + name);
        }
    }

    private UserUsageStatsService setupUserUsageStatsService(
            int userId, File testDir, long currentTimeMs) throws Exception {
        UserUsageStatsService userUsageStatsService =
                new UserUsageStatsService(mContext, userId, testDir, mService);
        userUsageStatsService.init(currentTimeMs, new HashMap<>(), true);
        mService.putUserUsageStatsServiceForTest(userId, userUsageStatsService);
        return userUsageStatsService;
    }

    @Test
    @EnableFlags(Flags.FLAG_OPTIMIZE_PENDING_EVENTS_WRITE)
    public void testPersistPendingEventsLocked_optimizeEnabled() throws Exception {
        ExtendedMockito.doReturn(mTemporaryFolder.getRoot())
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        final Object reportedEventsLock = getReportedEventsLock();
        final UsageEvents.Event concurrentEvent =
                createEvent(TEST_NEW_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 2000L);

        // Simulates a new event being reported concurrently while the disk write is in progress.
        ExtendedMockito.doAnswer(invocation -> {
            synchronized (reportedEventsLock) {
                LinkedList<UsageEvents.Event> reportedEventsList = getReportedEvents(TEST_USER_ID);
                reportedEventsList.add(concurrentEvent);
            }
            invocation.callRealMethod();
            return null;
        }).when(() -> UsageStatsProtoV2.writePendingEvents(any(), any()));

        LinkedList<UsageEvents.Event> events =
                createEvents(createEvent(TEST_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 1000L));

        setReportedEvents(TEST_USER_ID, events);

        mService.persistPendingEventsLocked(TEST_USER_ID);

        LinkedList<UsageEvents.Event> remaining = getReportedEvents(TEST_USER_ID);
        assertNotNull(remaining);
        assertEquals(1, remaining.size());
        assertEquals(TEST_NEW_APP_PKG, remaining.get(0).mPackage);
    }

    @Test
    @DisableFlags(Flags.FLAG_OPTIMIZE_PENDING_EVENTS_WRITE)
    public void testPersistPendingEventsLocked_optimizeDisabled() throws Exception {
        ExtendedMockito.doReturn(mTemporaryFolder.getRoot())
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        final Object reportedEventsLock = getReportedEventsLock();
        final UsageEvents.Event concurrentEvent =
                createEvent(TEST_NEW_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 2000L);

        // Simulates a new event being reported concurrently while the disk write is in progress.
        ExtendedMockito.doAnswer(invocation -> {
            synchronized (reportedEventsLock) {
                LinkedList<UsageEvents.Event> reportedEventsList = getReportedEvents(TEST_USER_ID);
                reportedEventsList.add(concurrentEvent);
            }
            invocation.callRealMethod();
            return null;
        }).when(() -> UsageStatsProtoV2.writePendingEvents(any(), any()));

        LinkedList<UsageEvents.Event> events =
                createEvents(createEvent(TEST_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 1000L));

        setReportedEvents(TEST_USER_ID, events);

        mService.persistPendingEventsLocked(TEST_USER_ID);

        LinkedList<UsageEvents.Event> remaining = getReportedEvents(TEST_USER_ID);
        assertTrue(remaining == null || remaining.isEmpty());
    }

    @Test
    @EnableFlags(Flags.FLAG_OPTIMIZE_PENDING_EVENTS_WRITE)
    public void testPersistPendingEventsLocked_writeFailure() throws Exception {
        ExtendedMockito.doReturn(mTemporaryFolder.getRoot())
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        // Stub writePendingEvents to throw an IOException, simulating write failure
        ExtendedMockito.doThrow(new IOException(SIMULATED_WRITE_FAILURE))
                .when(() -> UsageStatsProtoV2.writePendingEvents(any(), any()));

        LinkedList<UsageEvents.Event> events =
                createEvents(createEvent(TEST_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 1000L));

        setReportedEvents(TEST_USER_ID, events);

        // Verify that a retry flush message was scheduled on the handler
        final Field handlerField = UsageStatsService.class.getDeclaredField("mHandler");
        handlerField.setAccessible(true);
        final Handler handler = (Handler) handlerField.get(mService);
        handler.removeMessages(UsageStatsService.MSG_FLUSH_TO_DISK);

        mService.persistPendingEventsLocked(TEST_USER_ID);

        LinkedList<UsageEvents.Event> remaining = getReportedEvents(TEST_USER_ID);
        // Verify that the list was NOT cleared or trimmed, retaining the event
        assertNotNull(remaining);
        assertEquals(1, remaining.size());
        assertEquals(TEST_APP_PKG, remaining.get(0).mPackage);
        assertTrue(handler.hasMessages(UsageStatsService.MSG_FLUSH_TO_DISK));
    }

    @Test
    @EnableFlags(Flags.FLAG_OPTIMIZE_PENDING_EVENTS_WRITE)
    public void testPersistPendingEventsLocked_userAlreadyRemoved() throws Exception {
        // Return a directory that does not exist and whose subdirectory cannot be created without
        // mkdirs
        final File nonExistentDir = new File(mTemporaryFolder.getRoot(), "removed_user_dir");
        ExtendedMockito.doReturn(nonExistentDir)
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        LinkedList<UsageEvents.Event> events =
                createEvents(createEvent(TEST_APP_PKG, 0, 0L));

        setReportedEvents(TEST_USER_ID, events);

        mService.persistPendingEventsLocked(TEST_USER_ID);

        LinkedList<UsageEvents.Event> remaining = getReportedEvents(TEST_USER_ID);
        // Verify that the list was cleared because user was removed
        assertTrue(remaining == null || remaining.isEmpty());
    }

    @Test
    @EnableFlags(Flags.FLAG_OPTIMIZE_PENDING_EVENTS_WRITE)
    public void testPersistPendingEventsLocked_integrationWithFlushToDisk() throws Exception {
        ExtendedMockito.doReturn(mTemporaryFolder.getRoot())
                .when(() -> Environment.getDataSystemDeDirectory(anyInt()));

        // Stub writePendingEvents to throw an IOException, simulating write failure
        ExtendedMockito.doThrow(new IOException(SIMULATED_WRITE_FAILURE))
                .when(() -> UsageStatsProtoV2.writePendingEvents(any(), any()));

        LinkedList<UsageEvents.Event> events =
                createEvents(createEvent(TEST_APP_PKG, UsageEvents.Event.ACTIVITY_RESUMED, 1000L));

        registerLockedUserForTest(TEST_USER_ID);
        setReportedEvents(TEST_USER_ID, events);

        // Verify that a retry flush message was scheduled on the handler
        final Field handlerField = UsageStatsService.class.getDeclaredField("mHandler");
        handlerField.setAccessible(true);
        final Handler handler = (Handler) handlerField.get(mService);
        handler.removeMessages(UsageStatsService.MSG_FLUSH_TO_DISK);

        mService.flushToDisk();

        // Verify that the list was NOT cleared or trimmed, retaining the event.
        // Note: mService.flushToDisk() queues an internal FLUSH_TO_DISK event for all users,
        // so the list contains both the initial event and the FLUSH_TO_DISK event.
        LinkedList<UsageEvents.Event> remaining = getReportedEvents(TEST_USER_ID);
        assertNotNull(remaining);
        assertEquals(2, remaining.size());
        assertEquals(TEST_APP_PKG, remaining.get(0).mPackage);
        assertEquals(UsageEvents.Event.FLUSH_TO_DISK, remaining.get(1).mEventType);
        // Verify that the retry message remains in the queue after flushToDisk finishes
        assertTrue(handler.hasMessages(UsageStatsService.MSG_FLUSH_TO_DISK));
    }

    /**
     * Helper method to create a {@link UsageEvents.Event} with the specified parameters.
     *
     * @param pkg the package name for the event.
     * @param eventType the event type (e.g. {@link UsageEvents.Event#ACTIVITY_RESUMED}).
     * @param timestamp the timestamp of the event.
     * @return the constructed {@link UsageEvents.Event}.
     */
    private UsageEvents.Event createEvent(String pkg, int eventType, long timestamp) {
        UsageEvents.Event event = new UsageEvents.Event();
        event.mPackage = pkg;
        event.mEventType = eventType;
        event.mTimeStamp = timestamp;
        return event;
    }

    /**
     * Helper method to wrap one or more events into a {@link LinkedList}.
     *
     * @param events the events to add to the list.
     * @return a {@link LinkedList} containing the specified events.
     */
    private LinkedList<UsageEvents.Event> createEvents(UsageEvents.Event... events) {
        final LinkedList<UsageEvents.Event> eventsList = new LinkedList<>();
        for (UsageEvents.Event event : events) {
            eventsList.add(event);
        }
        return eventsList;
    }

    /**
     * Registers a user as locked and uninitialized for internal service state testing.
     * This uses reflection to fake the user state.
     *
     * @param userId the user ID to record as locked.
     * @throws Exception if reflection lookup or access fails.
     */
    private void registerLockedUserForTest(int userId) throws Exception {
        Field fUserState = UsageStatsService.class.getDeclaredField("mUserState");
        fUserState.setAccessible(true);
        SparseArray<UserUsageStatsService> userState =
                (SparseArray<UserUsageStatsService>) fUserState.get(mService);
        userState.put(userId, null);

        Field fUnlockedStates = UsageStatsService.class.getDeclaredField("mUserUnlockedStates");
        fUnlockedStates.setAccessible(true);
        CopyOnWriteArraySet<Integer> unlockedStates =
                (CopyOnWriteArraySet<Integer>) fUnlockedStates.get(mService);
        unlockedStates.remove(userId);
    }

    /**
     * Retrieves the private {@code mReportedEvents} field from the service via reflection.
     *
     * @return the {@link SparseArray} mapping user IDs to their list of reported events.
     * @throws Exception if reflection lookup or access fails.
     */
    private SparseArray<LinkedList<UsageEvents.Event>> getReportedEventsSparseArray()
            throws Exception {
        Field f = UsageStatsService.class.getDeclaredField("mReportedEvents");
        f.setAccessible(true);
        return (SparseArray<LinkedList<UsageEvents.Event>>) f.get(mService);
    }

    /**
     * Seed or override the list of reported events for a specific user.
     *
     * @param userId the user ID.
     * @param events the mock events list to inject.
     * @throws Exception if reflection lookup or access fails.
     */
    private void setReportedEvents(int userId, LinkedList<UsageEvents.Event> events)
            throws Exception {
        getReportedEventsSparseArray().put(userId, events);
    }

    /**
     * Retrieves the list of reported events for a specific user.
     *
     * @param userId the user ID.
     * @return the list of reported events.
     * @throws Exception if reflection lookup or access fails.
     */
    private LinkedList<UsageEvents.Event> getReportedEvents(int userId) throws Exception {
        return getReportedEventsSparseArray().get(userId);
    }

    /**
     * Gets the object instance used as the lock for synchronization on the reported events.
     * Under the hood, this is the {@code mReportedEvents} field instance itself.
     *
     * @return the lock object.
     * @throws Exception if reflection lookup or access fails.
     */
    private Object getReportedEventsLock() throws Exception {
        return getReportedEventsSparseArray();
    }
}
