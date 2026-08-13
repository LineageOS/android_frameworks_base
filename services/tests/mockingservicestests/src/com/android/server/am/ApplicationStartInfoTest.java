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

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.server.am.ActivityManagerService.Injector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;

import android.app.ApplicationStartInfo;
import android.app.Flags;
import android.app.IApplicationStartInfoCompleteListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.icu.text.SimpleDateFormat;
import android.os.FileUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.text.TextUtils;

import com.android.internal.os.Clock;
import com.android.internal.os.MonotonicClock;
import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;

/**
 * Test class for {@link android.app.ApplicationStartInfo}.
 *
 * Build/Install/Run:
 * atest ApplicationStartInfoTest
 */
@Presubmit
public class ApplicationStartInfoTest {

    private static final String TAG = ApplicationStartInfoTest.class.getSimpleName();
    private static final ComponentName COMPONENT =
            new ComponentName("com.android.test", "com.android.test.Foo");

    private static final int APP_1_UID = 10123;
    private static final int APP_1_PID_1 = 12345;
    private static final int APP_1_PID_2 = 12346;
    private static final int APP_1_DEFINING_UID = 23456;
    private static final int APP_1_UID_USER_2 = 1010123;
    private static final int APP_1_PID_USER_2 = 12347;
    private static final String APP_1_PROCESS_NAME = "com.android.test.stub1:process";
    private static final String APP_1_PACKAGE_NAME = "com.android.test.stub1";

    private static long sStartSeqCounter = 1;

    @Rule public ServiceThreadRule mServiceThreadRule = new ServiceThreadRule();
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock private AppOpsService mAppOpsService;
    @Mock private PackageManagerInternal mPackageManagerInt;

    private Context mContext = getInstrumentation().getTargetContext();
    private TestInjector mInjector;
    private ActivityManagerService mAms;
    private ProcessList mProcessList;
    private AppStartInfoTracker mAppStartInfoTracker;
    private Handler mHandler;
    private HandlerThread mHandlerThread;


    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mHandlerThread = new HandlerThread(TAG);
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
        mProcessList = spy(new ProcessList());
        mAppStartInfoTracker = spy(new AppStartInfoTracker());
        setFieldValue(ProcessList.class, mProcessList, "mAppStartInfoTracker",
                mAppStartInfoTracker);
        mInjector = new TestInjector(mContext);
        mAms = new ActivityManagerService(mInjector, mServiceThreadRule.getThread());
        mAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mAms.mActivityTaskManager.initialize(null, null, mAms.mProcessStateController,
                mContext.getMainLooper());
        mAms.mAtmInternal = spy(mAms.mActivityTaskManager.getAtmInternal());
        mAms.mPackageManagerInt = mPackageManagerInt;
        mAppStartInfoTracker.init(mAms);
        doReturn(new ComponentName("", "")).when(mPackageManagerInt).getSystemUiServiceComponent();
        doReturn("com.android.test").when(mPackageManagerInt).getNameForUid(anyInt());
        // Remove stale instance of PackageManagerInternal if there is any
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInt);

        mAppStartInfoTracker.mMonotonicClock = new MonotonicClock(
                Clock.SYSTEM_CLOCK.elapsedRealtime(), Clock.SYSTEM_CLOCK);
        mAppStartInfoTracker.clearProcessStartInfo(true);
        mAppStartInfoTracker.mAppStartInfoLoaded.set(true);
        doNothing().when(mAppStartInfoTracker).schedulePersistProcessStartInfo(anyBoolean());

        mAppStartInfoTracker.mProcStartStoreDir = new File(mContext.getFilesDir(),
                AppStartInfoTracker.APP_START_STORE_DIR);
        mAppStartInfoTracker.mProcStartInfoFile = new File(mAppStartInfoTracker.mProcStartStoreDir,
                AppStartInfoTracker.APP_START_INFO_FILE);
    }

    @After
    public void tearDown() {
        mHandlerThread.quit();
    }

    @Test
    public void testApplicationStartInfo() throws Exception {
        testApplicationStartInfoVariant(/*isNativeService=*/ false);
    }

    @Test
    public void testApplicationStartInfoNative() throws Exception {
        testApplicationStartInfoVariant(/*isNativeService=*/ true);
    }

    private void testApplicationStartInfoVariant(boolean isNativeService) throws Exception {
        // Make sure we can write to the file.
        assertTrue(FileUtils.createDir(mAppStartInfoTracker.mProcStartStoreDir));

        final long appStartTimestampIntentStarted = 1000000;
        final long appStartTimestampActivityLaunchFinished = 2000000;
        final long appStartTimestampFirstFrameDrawn = 2500000;
        final long appStartTimestampReportFullyDrawn = 3000000;
        final long appStartTimestampService = 4000000;
        final long appStartTimestampBroadcast = 5000000;
        final long appStartTimestampRContentProvider = 6000000;
        final long appStartTimestampSourceEvent = 123;

        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                isNativeService);

        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();

        // Case 1: Activity start intent failed
        mAppStartInfoTracker.onActivityIntentStarted(buildIntent(COMPONENT),
                appStartTimestampIntentStarted);
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 0);

        verifyInProgressApplicationStartInfo(
                0,                                                    // index
                0,                                                    // pid
                0,                                                    // uid
                0,                                                    // packageUid
                null,                                                 // definingUid
                null,                                                 // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_UNSET,                // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD);           // launch mode

        mAppStartInfoTracker.onActivityIntentFailed(appStartTimestampIntentStarted);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(0);
        assertEquals(list.size(), 0);

        mAppStartInfoTracker.clearProcessStartInfo(true);

        // Case 2: Activity start launch cancelled
        mAppStartInfoTracker.onActivityIntentStarted(buildIntent(COMPONENT),
                appStartTimestampIntentStarted);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 0);

        mAppStartInfoTracker.onActivityLaunched(appStartTimestampIntentStarted, COMPONENT,
                ApplicationStartInfo.START_TYPE_COLD, app, 0, appStartTimestampSourceEvent);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 1);

        verifyInProgressApplicationStartInfo(
                0,                                                    // index
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD);           // launch mode

        mAppStartInfoTracker.onActivityLaunchCancelled(appStartTimestampIntentStarted);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(0);
        assertEquals(list.size(), 1);

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_ERROR,             // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_ACTIVITY,        // start component
                appStartTimestampSourceEvent);                        // source event timestamp

        mAppStartInfoTracker.clearProcessStartInfo(true);

        // Case 3: Activity start success
        mAppStartInfoTracker.onActivityIntentStarted(buildIntent(COMPONENT),
                appStartTimestampIntentStarted);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 0);

        mAppStartInfoTracker.onActivityLaunched(appStartTimestampIntentStarted, COMPONENT,
                ApplicationStartInfo.START_TYPE_COLD, app, 0, appStartTimestampSourceEvent);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 1);

        // The records will now be in both backing data structures, so verify in each.
        verifyInProgressApplicationStartInfo(
                0,                                                    // index
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD);           // launch mode

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_ACTIVITY,        // start component
                appStartTimestampSourceEvent);                        // source event timestamp

        mAppStartInfoTracker.onActivityLaunchFinished(appStartTimestampIntentStarted, COMPONENT,
                appStartTimestampActivityLaunchFinished, ApplicationStartInfo.LAUNCH_MODE_STANDARD);
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                appStartTimestampFirstFrameDrawn,
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(1);
        assertEquals(list.size(), 1);

        verifyInProgressApplicationStartInfo(
                0,                                                    // index
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN, // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD);           // launch mode

        mAppStartInfoTracker.onActivityReportFullyDrawn(appStartTimestampIntentStarted,
                appStartTimestampReportFullyDrawn);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        verifyInProgressRecordsSize(0);
        assertEquals(list.size(), 1);

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                APP_1_PID_1,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_START_ACTIVITY,     // reason
                ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN, // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_ACTIVITY,        // start component
                null);                                                // source event timestamp

        // Don't clear records for use in subsequent cases.

        // Case 4: Create an other app1 record with different pid started for a service
        sleep(1);
        app = makeProcessRecord(
                APP_1_PID_2,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                APP_1_DEFINING_UID,          // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                isNativeService);
        ServiceRecord service = ServiceRecord.newEmptyInstanceForTest(mAms);

        mAppStartInfoTracker.handleProcessServiceStart(appStartTimestampService, app, service);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(list.size(), 2);

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                APP_1_PID_2,                                          // pid
                APP_1_UID,                                            // uid
                APP_1_UID,                                            // packageUid
                APP_1_DEFINING_UID,                                   // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_SERVICE,            // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_SERVICE,         // start component
                null);                                                // source event timestamp

        // Case 5: Create an instance of app1 with a different user started for a broadcast
        sleep(1);
        app = makeProcessRecord(
                APP_1_PID_USER_2,                // pid
                APP_1_UID_USER_2,                // uid
                APP_1_UID_USER_2,                // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                isNativeService);

        mAppStartInfoTracker.handleProcessBroadcastStart(appStartTimestampBroadcast, app,
                buildIntent(COMPONENT), false /* isAlarm */);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID_USER_2, APP_1_PID_USER_2, 0,
                list);
        assertEquals(list.size(), 1);

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                APP_1_PID_USER_2,                                     // pid
                APP_1_UID_USER_2,                                     // uid
                APP_1_UID_USER_2,                                     // packageUid
                null,                                                 // definingUid
                APP_1_PROCESS_NAME,                                   // processName
                ApplicationStartInfo.START_REASON_BROADCAST,          // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_BROADCAST,       // start component
                null);                                                // source event timestamp

        // Case 6: User 2 gets removed
        mAppStartInfoTracker.onPackageRemoved(APP_1_PACKAGE_NAME, APP_1_UID_USER_2, false);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID_USER_2, APP_1_PID_USER_2, 0,
                list);
        assertEquals(list.size(), 0);

        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(list.size(), 2);


        // Case 7: Create a process from another package started for a content provider
        final int app2UidUser2 = 1010234;
        final int app2PidUser2 = 12348;
        final String app2ProcessName = "com.android.test.stub2:process";
        final String app2PackageName = "com.android.test.stub2";

        sleep(1);

        app = makeProcessRecord(
                app2PidUser2,                    // pid
                app2UidUser2,                    // uid
                app2UidUser2,                    // packageUid
                null,                            // definingUid
                app2ProcessName,                 // processName
                app2PackageName,                 // packageName
                isNativeService);

        mAppStartInfoTracker.handleProcessContentProviderStart(appStartTimestampRContentProvider,
                app);
        list.clear();
        mAppStartInfoTracker.getStartInfo(app2PackageName, app2UidUser2, app2PidUser2, 0, list);
        assertEquals(list.size(), 1);

        verifyApplicationStartInfo(
                list.get(0),                                          // info
                app2PidUser2,                                         // pid
                app2UidUser2,                                         // uid
                app2UidUser2,                                         // packageUid
                null,                                                 // definingUid
                app2ProcessName,                                      // processName
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,   // reason
                ApplicationStartInfo.STARTUP_STATE_STARTED,           // startup state
                ApplicationStartInfo.START_TYPE_COLD,                 // state type
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,            // launch mode
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, // start component
                null                                                  // source event timestamp
        );

        // Case 8: Save and load again
        ArrayList<ApplicationStartInfo> original = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, original);
        assertTrue(original.size() > 0);

        mAppStartInfoTracker.persistProcessStartInfo();
        assertTrue(mAppStartInfoTracker.mProcStartInfoFile.exists());

        mAppStartInfoTracker.clearProcessStartInfo(false);
        list.clear();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(0, list.size());

        mAppStartInfoTracker.loadExistingProcessStartInfo();
        list.clear();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(original.size(), list.size());

        for (int i = list.size() - 1; i >= 0; i--) {
            assertTrue(list.get(i).equals(original.get(i)));
        }
    }

    /**
     * Test to make sure that in progress records stay within their size limits and discard the
     * correct records.
     */
    @SuppressWarnings("GuardedBy")
    @Test
    public void testInProgressRecordsLimit() throws Exception {
        testInProgressRecordsLimitVariant(/*isNativeService=*/ false);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testInProgressRecordsLimitNative() throws Exception {
        testInProgressRecordsLimitVariant(/*isNativeService=*/ true);
    }

    private void testInProgressRecordsLimitVariant(boolean isNativeService) throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                isNativeService);

        // Mock performing 2 x MAX_IN_PROGRESS_RECORDS successful starts and ensure that the list
        // never exceeds the expected size of MAX_IN_PROGRESS_RECORDS.
        for (int i = 0; i < AppStartInfoTracker.MAX_IN_PROGRESS_RECORDS * 2; i++) {
            Long startTime = Long.valueOf(i);
            mAppStartInfoTracker.onActivityIntentStarted(buildIntent(COMPONENT), startTime);
            verifyInProgressRecordsSize(
                    Math.min(i + 1, AppStartInfoTracker.MAX_IN_PROGRESS_RECORDS));

            mAppStartInfoTracker.onActivityLaunched(startTime, COMPONENT,
                    ApplicationStartInfo.START_TYPE_COLD, app, 0, 0L);
            verifyInProgressRecordsSize(
                    Math.min(i + 1, AppStartInfoTracker.MAX_IN_PROGRESS_RECORDS));

            mAppStartInfoTracker.onActivityLaunchFinished(startTime, COMPONENT,
                    startTime + 100, ApplicationStartInfo.LAUNCH_MODE_STANDARD);
            verifyInProgressRecordsSize(
                    Math.min(i + 1, AppStartInfoTracker.MAX_IN_PROGRESS_RECORDS));

            // Make sure that the record added in this iteration is still present.
            assertTrue(mAppStartInfoTracker.mInProgressRecords.containsKey(startTime));
        }

        // Confirm that after 2 x MAX_IN_PROGRESS_RECORDS starts only MAX_IN_PROGRESS_RECORDS are
        // present.
        verifyInProgressRecordsSize(AppStartInfoTracker.MAX_IN_PROGRESS_RECORDS);
    }

    /**
     * Test to make sure that records are returned in correct order, from most recently added at
     * index 0 to least recently added at index size - 1.
     */
    @Test
    public void testHistoricalRecordsOrdering() throws Exception {
        testHistoricalRecordsOrderingVariant(/*isNativeService=*/ false);
    }

    @Test
    public void testHistoricalRecordsOrderingNative() throws Exception {
        testHistoricalRecordsOrderingVariant(/*isNativeService=*/ true);
    }

    private void testHistoricalRecordsOrderingVariant(boolean isNativeService) throws Exception {
        // Clear old records
        mAppStartInfoTracker.clearProcessStartInfo(false);

        // Add some records with timestamps 0 decreasing as clock increases.
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                     // pid
                APP_1_UID,                       // uid
                APP_1_UID,                       // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                isNativeService);

        mAppStartInfoTracker.handleProcessBroadcastStart(3, app, buildIntent(COMPONENT),
                false /* isAlarm */);
        // Add a brief delay between timestamps to make sure the clock, which is in milliseconds has
        // actually incremented.
        sleep(1);
        mAppStartInfoTracker.handleProcessBroadcastStart(2, app, buildIntent(COMPONENT),
                false /* isAlarm */);
        sleep(1);
        mAppStartInfoTracker.handleProcessBroadcastStart(1, app, buildIntent(COMPONENT),
                false /* isAlarm */);

        // Get records
        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);

        // Confirm that records are in correct order, with index 0 representing the most recently
        // added record and index size - 1 representing the least recently added one.
        assertEquals(3, list.size());
        assertEquals(1L, list.get(0).getStartupTimestamps().get(0).longValue());
        assertEquals(2L, list.get(1).getStartupTimestamps().get(0).longValue());
        assertEquals(3L, list.get(2).getStartupTimestamps().get(0).longValue());
    }

    /**
     * Test to make sure that persist and restore correctly maintains the state of the monotonic
     * clock.
     */
    @Test
    public void testPersistAndRestoreMonotonicClock() {
        // Make sure we can write to the file.
        assertTrue(FileUtils.createDir(mAppStartInfoTracker.mProcStartStoreDir));

        // No need to persist records for this test, clear any that may be there.
        mAppStartInfoTracker.clearProcessStartInfo(false);

        // Set clock with an arbitrary 5 minute offset, just needs to be longer than it would take
        // for code to run.
        mAppStartInfoTracker.mMonotonicClock = new MonotonicClock(5 * 60 * 1000,
                Clock.SYSTEM_CLOCK);

        // Record the current time.
        long originalMonotonicTime = mAppStartInfoTracker.mMonotonicClock.monotonicTime();

        // Now persist the process start info. Records were cleared above so this should just
        // persist the monotonic time.
        mAppStartInfoTracker.persistProcessStartInfo();

        // Null out the clock to make sure its set on load.
        mAppStartInfoTracker.mMonotonicClock = null;
        assertNull(mAppStartInfoTracker.mMonotonicClock);

        // Now load from disk.
        mAppStartInfoTracker.loadExistingProcessStartInfo();

        // Confirm clock has been set and that its current time is greater than or equal to the
        // previous one, thereby ensuring it was loaded from disk.
        assertNotNull(mAppStartInfoTracker.mMonotonicClock);
        assertTrue(mAppStartInfoTracker.mMonotonicClock.monotonicTime() >= originalMonotonicTime);
    }

    /**
     * Test to confirm that parcel read and write implementations match, correctly loading records
     * with the same values and leaving no data unread.
     */
    @Test
    public void testParcelReadWriteMatch() throws Exception {
        // Create a start info records with all fields set.
        ApplicationStartInfo startInfo = new ApplicationStartInfo(1234L);
        startInfo.setPid(123);
        startInfo.setRealUid(987);
        startInfo.setPackageUid(654);
        startInfo.setDefiningUid(321);
        startInfo.setReason(ApplicationStartInfo.START_REASON_LAUNCHER);
        startInfo.setStartupState(ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN);
        startInfo.setStartType(ApplicationStartInfo.START_TYPE_WARM);
        startInfo.setLaunchMode(ApplicationStartInfo.LAUNCH_MODE_SINGLE_TOP);
        startInfo.setPackageName(APP_1_PACKAGE_NAME);
        startInfo.setProcessName(APP_1_PROCESS_NAME);
        startInfo.addStartupTimestamp(ApplicationStartInfo.START_TIMESTAMP_LAUNCH, 999L);
        startInfo.addStartupTimestamp(ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, 888L);
        startInfo.setForceStopped(true);
        startInfo.setStartComponent(ApplicationStartInfo.START_COMPONENT_OTHER);
        startInfo.setIntent(buildIntent(COMPONENT));

        // Write the start info to a parcel.
        Parcel parcel = Parcel.obtain();
        startInfo.writeToParcel(parcel, 0 /* flags */);

        // Set the data position back to 0 so it's ready to be read.
        parcel.setDataPosition(0);

        // Now load the record from the parcel.
        ApplicationStartInfo startInfoFromParcel = new ApplicationStartInfo(parcel);

        // Make sure there is no unread data remaining in the parcel, and confirm that the loaded
        // start info object is equal to the one it was written from. Check dataAvail first as if
        // that check fails then the next check will fail too, but knowing the status of this check
        // will tell us that we're missing a read or write. Check the objects are equals second as
        // if the avail check passes and equals fails, then we know we're reading all the data just
        // not to the correct fields.
        assertEquals(0, parcel.dataAvail());
        assertTrue(startInfo.equals(startInfoFromParcel));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_TRUNCATE_AFTER_READ)
    public void testTruncateAfterRead() throws Exception {
        // Make sure we can write to the file.
        assertTrue(FileUtils.createDir(mAppStartInfoTracker.mProcStartStoreDir));

        // 1. Set history list size to 5 to allow adding multiple records in memory.
        mAppStartInfoTracker.mAppStartInfoHistoryListSize = 5;

        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,
                APP_1_UID,
                APP_1_UID,
                null,
                APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME,
                false);

        // 2. Add 3 records.
        mAppStartInfoTracker.handleProcessBroadcastStart(100L, app, buildIntent(COMPONENT), false);
        mAppStartInfoTracker.handleProcessBroadcastStart(200L, app, buildIntent(COMPONENT), false);
        mAppStartInfoTracker.handleProcessBroadcastStart(300L, app, buildIntent(COMPONENT), false);

        // 3. Verify 3 records added in memory.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(3, list.size());

        // 4. Persist the records to storage.
        mAppStartInfoTracker.persistProcessStartInfo();
        assertTrue(mAppStartInfoTracker.mProcStartInfoFile.exists());

        // 5. Clear memory datastore.
        mAppStartInfoTracker.clearProcessStartInfo(false);
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(0, list.size());

        // 6. Set history list size to 2.
        mAppStartInfoTracker.mAppStartInfoHistoryListSize = 2;

        // 7. Load existing process start info.
        mAppStartInfoTracker.loadExistingProcessStartInfo();

        // 8. Verify that the number of items in mInfos was reduced to respect getMaxCapacity.
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(2, list.size());

        // The newest records are kept (timestamps 300 and 200), the oldest (100) is removed.
        assertEquals(300L, list.get(0).getStartupTimestamps().get(0).longValue());
        assertEquals(200L, list.get(1).getStartupTimestamps().get(0).longValue());
    }

    /** Test that new timestamps are added to the correct record (the most recently created one). */
    @Test
    public void testTimestampAddedToCorrectRecord() throws Exception {
        testTimestampAddedToCorrectRecordVariant(/*isNativeService=*/ false);
    }

    @Test
    public void testTimestampAddedToCorrectRecordNative() throws Exception {
        testTimestampAddedToCorrectRecordVariant(/*isNativeService=*/ true);
    }

    private void testTimestampAddedToCorrectRecordVariant(boolean isNativeService)
                throws Exception {
        // Use a different start timestamp for each record so we can identify which was added to.
        final long startTimeRecord1 = 123L;
        final long startTimeRecord2 = 456L;

        final long forkTime = 789L;

        // Create a process record to use with all starts.
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                     // pid
                APP_1_UID,                       // uid
                APP_1_UID,                       // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                isNativeService);

        // Trigger a start info record.
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord1, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Wait at least 1 ms for monotonic time to increase.
        sleep(1);

        // Verify the record was added successfully.
        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(startTimeRecord1, list.get(0).getStartupTimestamps().get(0).longValue());

        // Now trigger another start info record.
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord2, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Add a timestamp to the most recent record.
        mAppStartInfoTracker.addTimestampToStart(
                app, forkTime, ApplicationStartInfo.START_TIMESTAMP_FORK);

        // Verify the record was added successfully.
        list.clear();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(2, list.size());
        assertEquals(startTimeRecord2, list.get(0).getStartupTimestamps().get(0).longValue());
        assertEquals(startTimeRecord1, list.get(1).getStartupTimestamps().get(0).longValue());

        // Verify that the new timestamp is set correctly on the 2nd record that was added and not
        // on the first.
        assertEquals(forkTime, list.get(0).getStartupTimestamps()
                .get(ApplicationStartInfo.START_TIMESTAMP_FORK).longValue());
        assertFalse(list.get(1).getStartupTimestamps().containsKey(
                ApplicationStartInfo.START_TIMESTAMP_FORK));
    }

    @Test
    public void testPidRecycleWithinHistoryWindow() throws Exception {
        // Use a different start timestamp for each record so we can identify which was added to.
        final long startTimeRecord1 = 123L;
        final long startTimeRecord2 = 456L;
        final long forkTime = 789L;

        // Create a process record to use with the first start.
        ProcessRecord app1 = makeProcessRecord(
                APP_1_PID_1,                     // pid
                APP_1_UID,                       // uid
                APP_1_UID,                       // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                /* isNativeService = */ false);

        // Trigger a start info record.
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord1, app1,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Complete the first start record (transition state to FIRST_FRAME_DRAWN)
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                startTimeRecord1 + 1000, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME,
                APP_1_PID_1);

        // Verify the record was added and completed.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertEquals(ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN,
                list.get(0).getStartupState());

        // Now simulate PID recycling: create a new process record with the same PID and same UID,
        // but representing a new process instance.
        ProcessRecord app2 = makeProcessRecord(
                APP_1_PID_1,                     // pid (recycled)
                APP_1_UID,                       // uid
                APP_1_UID,                       // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                /* isNativeService = */ false);

        // Wait at least 1 ms for monotonic time to increase.
        sleep(1);

        // Trigger another start info record for the recycled PID.
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord2, app2,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Add a timestamp to the new process start.
        mAppStartInfoTracker.addTimestampToStart(
                app2, forkTime, ApplicationStartInfo.START_TIMESTAMP_FORK);

        // Verify that we have 2 records now.
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(2, list.size());

        // Verify that list is sorted newest to oldest.
        // Index 0 should be the newest record (recycled PID start).
        // Index 1 should be the oldest record.
        assertEquals(startTimeRecord2, list.get(0).getStartupTimestamps().get(0).longValue());
        assertEquals(startTimeRecord1, list.get(1).getStartupTimestamps().get(0).longValue());

        // Verify that the new timestamp is set correctly on the newest record (index 0)
        // and not on the oldest (index 1).
        assertEquals(forkTime, list.get(0).getStartupTimestamps()
                .get(ApplicationStartInfo.START_TIMESTAMP_FORK).longValue());
        assertFalse(list.get(1).getStartupTimestamps().containsKey(
                ApplicationStartInfo.START_TIMESTAMP_FORK));
    }



    /**
     * Test that cleanup old records works as expected, removing records that are older than the max
     * retention length.
     */
    @Test
    public void testOldRecordsCleanup() throws Exception {
        testOldRecordsCleanupVariant(/*isNativeService=*/ false);
    }

    @Test
    public void testOldRecordsCleanupNative() throws Exception {
        testOldRecordsCleanupVariant(/*isNativeService=*/ true);
    }

    private void testOldRecordsCleanupVariant(boolean isNativeService) throws Exception {
        // Use a different start timestamp for each record so we can identify which was removed.
        // This timestamp is not used for ordering and has no impact on removal.
        final long startTimeRecord1 = 123L;
        final long startTimeRecord2 = 456L;
        final long startTimeRecord3 = 789L;

        // Create a process record to use with all starts.
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                     // pid
                APP_1_UID,                       // uid
                APP_1_UID,                       // packageUid
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                isNativeService);

        // Set monotonic time to 1, and then trigger a start info record.
        doReturn(1L).when(mAppStartInfoTracker).getMonotonicTimeMs();
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord1, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Set monotonic time to 2, and then trigger another start info record.
        doReturn(2L).when(mAppStartInfoTracker).getMonotonicTimeMs();
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord2, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Set monotonic time to 3, then trigger another start info record.
        doReturn(3L).when(mAppStartInfoTracker).getMonotonicTimeMs();
        mAppStartInfoTracker.handleProcessBroadcastStart(startTimeRecord3, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        // Verify that all 3 records were added successfully.
        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(3, list.size());
        assertEquals(startTimeRecord3, list.get(0).getStartupTimestamps().get(0).longValue());
        assertEquals(startTimeRecord2, list.get(1).getStartupTimestamps().get(0).longValue());
        assertEquals(startTimeRecord1, list.get(2).getStartupTimestamps().get(0).longValue());

        // Set monotonic time to max history length + 3 so that the older 2 records will be removed
        // but that newest 1 will remain.
        doReturn(AppStartInfoTracker.APP_START_INFO_HISTORY_LENGTH_MS + 3L)
                .when(mAppStartInfoTracker).getMonotonicTimeMs();

        // Trigger a persist which will trigger the cleanup of old records.
        mAppStartInfoTracker.persistProcessStartInfo();

        // Now verify that the records older than max were removed, and that the records not older
        // remain.
        list.clear();
        mAppStartInfoTracker.getStartInfo(null, APP_1_UID, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(startTimeRecord3, list.get(0).getStartupTimestamps().get(0).longValue());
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

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
        }
    }

    private ProcessRecord makeProcessRecord(int pid, int uid, int packageUid, Integer definingUid,
            String processName, String packageName, boolean isNativeService) {
        return makeProcessRecord(pid, uid, packageUid, definingUid, processName, packageName, mAms,
                                 isNativeService);
    }

    @SuppressWarnings("GuardedBy")
    static ProcessRecord makeProcessRecord(int pid, int uid, int packageUid, Integer definingUid,
            String processName, String packageName, ActivityManagerService ams,
            boolean isNativeService) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = packageName;
        ProcessRecord app;
        if (Process.isSdkSandboxUid(uid)) {
            app = new ProcessRecord(ams, ai, processName, uid, packageName,
                    definingUid != null ? definingUid : 0, null);
        } else {
            app = new ProcessRecord(ams, ai, processName, uid);
        }
        app.setPid(pid);
        app.info.uid = packageUid;
        app.setStartSeq(sStartSeqCounter++);
        if (definingUid != null) {
            app.setHostingRecord(HostingRecord.byAppZygote(
                    HostingRecord.HOSTING_TYPE_BOUND_SERVICE,
                    COMPONENT, "", definingUid, "", isNativeService,
                    Process.INVALID_UID /* callerUid */, null /* callerProcessName */));
        }
        return app;
    }

    private static Intent buildIntent(ComponentName componentName) throws Exception {
        Intent intent = new Intent();
        intent.setComponent(componentName);
        intent.setPackage(componentName.getPackageName());
        return intent;
    }

    private void verifyInProgressRecordsSize(int expectedSize) {
        synchronized (mAppStartInfoTracker.mLock) {
            assertEquals(mAppStartInfoTracker.mInProgressRecords.size(), expectedSize);
        }
    }

    /**
     * Convenience helper to access the record from the in progress data structure. Only applies for
     * activity starts.
     */
    private void verifyInProgressApplicationStartInfo(int index,
            Integer pid, Integer uid, Integer packageUid,
            Integer definingUid, String processName,
            Integer reason, Integer startupState, Integer startType, Integer launchMode) {
        synchronized (mAppStartInfoTracker.mLock) {
            verifyApplicationStartInfo(mAppStartInfoTracker.mInProgressRecords.valueAt(index),
                    pid, uid, packageUid, definingUid, processName, reason, startupState,
                    startType, launchMode, ApplicationStartInfo.START_COMPONENT_ACTIVITY, null);
        }
    }

    private void verifyApplicationStartInfo(ApplicationStartInfo info,
            Integer pid, Integer uid, Integer packageUid,
            Integer definingUid, String processName,
            Integer reason, Integer startupState, Integer startType, Integer launchMode,
            Integer startComponent, Long sourceTimestamp) {
        assertNotNull(info);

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
        if (reason != null) {
            assertEquals(reason.intValue(), info.getReason());
        }
        if (startupState != null) {
            assertEquals(startupState.intValue(), info.getStartupState());
        }
        if (startType != null) {
            assertEquals(startType.intValue(), info.getStartType());
        }
        if (launchMode != null) {
            assertEquals(launchMode.intValue(), info.getLaunchMode());
        }
        if (startComponent != null) {
            assertEquals(startComponent.intValue(), info.getStartComponent());
        }
        if (android.app.Flags.appStartInfoSourceTimestamp() && sourceTimestamp != null) {
            assertEquals(sourceTimestamp.longValue(), info.getStartupTimestamps().get(
                    ApplicationStartInfo.START_TIMESTAMP_SOURCE_EVENT).longValue());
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

    @Test
    public void testAddStartInfoCompleteListener_IncompleteNotImmediatelyTriggered()
            throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                false);                      // isNativeService

        // Register listener when startup state is NOT STARTUP_STATE_FIRST_FRAME_DRAWN
        mAppStartInfoTracker.handleProcessBroadcastStart(10000L, app,
                buildIntent(COMPONENT), false /* isAlarm */);

        IApplicationStartInfoCompleteListener listener =
                mock(IApplicationStartInfoCompleteListener.class);
        IBinder binder = mock(IBinder.class);
        doReturn(binder).when(listener).asBinder();

        try {
            mAppStartInfoTracker.addStartInfoCompleteListener(
                    listener, APP_1_UID, APP_1_PACKAGE_NAME);

            // Verify listener was NOT invoked immediately
            verify(listener, never()).onApplicationStartInfoComplete(any());
        } finally {
            // Clean up listener
            mAppStartInfoTracker.removeStartInfoCompleteListener(listener, APP_1_UID, true);
        }
    }

    @Test
    public void testAddStartInfoCompleteListener_CompleteImmediatelyTriggered() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                false);                      // isNativeService

        // Register listener when startup state IS STARTUP_STATE_FIRST_FRAME_DRAWN
        // Add first frame timestamp to transition state to STARTUP_STATE_FIRST_FRAME_DRAWN
        mAppStartInfoTracker.handleProcessBroadcastStart(10000L, app,
                buildIntent(COMPONENT), false /* isAlarm */);
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertEquals(ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN,
                list.get(0).getStartupState());

        IApplicationStartInfoCompleteListener listener =
                mock(IApplicationStartInfoCompleteListener.class);
        IBinder binder = mock(IBinder.class);
        doReturn(binder).when(listener).asBinder();

        mAppStartInfoTracker.addStartInfoCompleteListener(listener, APP_1_UID, APP_1_PACKAGE_NAME);

        // Verify callback was invoked
        verify(listener).onApplicationStartInfoComplete(list.get(0));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testAddTimestampBeforeFirstFrame() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Add a developer-defined custom timestamp (key 21) before the first frame is drawn.
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, 21, APP_1_PID_1);

        // Retrieve the start record and verify the custom timestamp was successfully added.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertTrue(list.get(0).getStartupTimestamps().containsKey(21));
        assertEquals(20000L, list.get(0).getStartupTimestamps().get(21).longValue());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testAddTimestampAfterFirstFrameWithinCutoff() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Add first frame drawn timestamp to transition startup state to FIRST_FRAME_DRAWN.
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        // Add a developer custom timestamp at a point exactly halfway through the allowed window.
        long timestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS / 2;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                timestampNs, 21, APP_1_PID_1);

        // Verify that the custom timestamp was successfully accepted and recorded.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertTrue(list.get(0).getStartupTimestamps().containsKey(21));
        assertEquals(timestampNs, list.get(0).getStartupTimestamps().get(21).longValue());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testAddTimestampAfterFullyDrawnRejected() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Transition startup state to FIRST_FRAME_DRAWN.
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        // Record fully drawn at 1/3rd of the allowed window.
        long fullyDrawnTimestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS / 3;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                fullyDrawnTimestampNs,
                ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN, APP_1_PID_1);

        // Attempt to add a custom timestamp at 2/3rds of the allowed window (after fully drawn).
        long timestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS * 2 / 3;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                timestampNs, 21, APP_1_PID_1);

        // Verify that the custom timestamp added after fully drawn was rejected.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertFalse(list.get(0).getStartupTimestamps().containsKey(21));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testAddTimestampAfterCutoffRejected() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Attempt to add a custom timestamp exactly 10 microseconds past the allowed window cutoff.
        long timestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS + 10000L;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                timestampNs, 21, APP_1_PID_1);

        // Verify that the timestamp was rejected because it exceeded the cutoff window.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertFalse(list.get(0).getStartupTimestamps().containsKey(21));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testFullyDrawnWithinCutoff() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Transition startup state to FIRST_FRAME_DRAWN.
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        // Record fully drawn exactly 10 microseconds before the allowed window cutoff.
        long timestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS - 10000L;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                timestampNs, ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN, APP_1_PID_1);

        // Verify that the fully drawn timestamp was successfully accepted.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertTrue(list.get(0).getStartupTimestamps()
                .containsKey(ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN));
        assertEquals(timestampNs, list.get(0).getStartupTimestamps()
                .get(ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN).longValue());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_APP_START_INFO_26Q4)
    public void testFullyDrawnAfterCutoffRejected() throws Exception {
        ProcessRecord app = makeProcessRecord(
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);

        // Start the application process (Launch timestamp at 10000L).
        mAppStartInfoTracker.handleProcessBroadcastStart(
                10000L, app, buildIntent(COMPONENT), false);

        // Transition startup state to FIRST_FRAME_DRAWN.
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                20000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        // Attempt to record fully drawn exactly 10 microseconds after the allowed window cutoff.
        long timestampNs = 10000L
                + AppStartInfoTracker.START_INFO_TIMESTAMP_ALLOWED_WINDOW_NANOS + 10000L;
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                timestampNs, ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN, APP_1_PID_1);

        // Verify that the fully drawn timestamp was rejected.
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(
                APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertFalse(list.get(0).getStartupTimestamps()
                .containsKey(ApplicationStartInfo.START_TIMESTAMP_FULLY_DRAWN));
    }

    @Test
    public void testConcurrentStartsPidMatching() throws Exception {
        // Create two process records with same UID but different PIDs
        ProcessRecord app1 = makeProcessRecord(
                APP_1_PID_1,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                false);                      // isNativeService

        ProcessRecord app2 = makeProcessRecord(
                APP_1_PID_2,                 // pid
                APP_1_UID,                   // uid
                APP_1_UID,                   // packageUid
                null,                        // definingUid
                APP_1_PROCESS_NAME,          // processName
                APP_1_PACKAGE_NAME,          // packageName
                false);                      // isNativeService

        // Start app1 (content provider start)
        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, app1);

        // Start app2 (content provider start)
        mAppStartInfoTracker.handleProcessContentProviderStart(20000L, app2);

        // Add timestamp to app1 using its PID (12345)
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                15000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_1);

        // Add timestamp to app2 using its PID (12346)
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, APP_1_UID,
                25000L, ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, APP_1_PID_2);

        ArrayList<ApplicationStartInfo> list = new ArrayList<>();

        // Verify returning both records
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(2, list.size());

        // app2 is most recent, so it is at index 0
        verifyApplicationStartInfo(list.get(0),
                APP_1_PID_2, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,
                ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN,
                ApplicationStartInfo.START_TYPE_COLD,
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, null);
        assertEquals(25000L, list.get(0).getStartupTimestamps().get(
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME).longValue());

        // app1 is older, so it is at index 1
        verifyApplicationStartInfo(list.get(1),
                APP_1_PID_1, APP_1_UID, APP_1_UID, null, APP_1_PROCESS_NAME,
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,
                ApplicationStartInfo.STARTUP_STATE_FIRST_FRAME_DRAWN,
                ApplicationStartInfo.START_TYPE_COLD,
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, null);
        assertEquals(15000L, list.get(1).getStartupTimestamps().get(
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME).longValue());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testColdStartPidBinding() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(false);

        // 1. Create process record with pid = 0 (simulating pre-fork cold start)
        ProcessRecord app = makeProcessRecord(
                0,                          // pid == 0
                APP_1_UID,                  // uid
                APP_1_UID,                  // packageUid
                null,                       // definingUid
                APP_1_PROCESS_NAME,         // processName
                APP_1_PACKAGE_NAME,         // packageName
                false);                     // isNativeService

        // 2. Trigger process start
        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, app);

        // 3. Verify record created with pid == 0
        ArrayList<ApplicationStartInfo> list = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(0, list.get(0).getPid());

        // 4. Zygote forks and returns PID
        app.setPid(APP_1_PID_1);
        mAppStartInfoTracker.onProcessStarted(app, APP_1_PID_1);

        // 5. Verify PID updated to APP_1_PID_1
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, APP_1_UID, APP_1_PID_1, 0, list);
        assertEquals(1, list.size());
        assertEquals(APP_1_PID_1, list.get(0).getPid());
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_START_INFO_ISOLATED_PROCESS)
    @SuppressWarnings("GuardedBy")
    public void testIsolatedProcessStartInfo() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(false);

        final int isolatedPid = 12345;
        final int isolatedUid = 99001;
        final int parentUid = APP_1_UID;

        // Start isolated process
        ProcessRecord app = makeProcessRecord(
                isolatedPid,                    // pid
                isolatedUid,                    // uid
                parentUid,                      // packageUid (parent UID)
                null,                            // definingUid
                APP_1_PROCESS_NAME,              // processName
                APP_1_PACKAGE_NAME,              // packageName
                false);                          // isNativeService

        mAms.mProcessList.mIsolatedProcesses.put(isolatedUid, app);

        // Trigger process start
        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, app);

        // Verify it is stored under parent UID
        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, parentUid, 0, 0, list);
        assertEquals(1, list.size());
        verifyApplicationStartInfo(list.get(0),
                isolatedPid, isolatedUid, parentUid, null, APP_1_PROCESS_NAME,
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,
                ApplicationStartInfo.STARTUP_STATE_STARTED,
                ApplicationStartInfo.START_TYPE_COLD,
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, null);

        // Add timestamp using isolated UID
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, isolatedUid, 15000L,
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, isolatedPid);

        // Verify timestamp was added
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, parentUid, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(15000L, list.get(0).getStartupTimestamps().get(
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME).longValue());
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_START_INFO_ISOLATED_PROCESS)
    @SuppressWarnings("GuardedBy")
    public void testSdkSandboxProcessStartInfo() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(false);

        final int parentUid = APP_1_UID;
        final int sdkSandboxUid = Process.toSdkSandboxUid(parentUid);
        final int sdkSandboxPid = 12346;

        // Start SDK sandbox process
        ProcessRecord app = makeProcessRecord(
                sdkSandboxPid,                  // pid
                sdkSandboxUid,                  // uid
                parentUid,                      // packageUid (parent UID)
                null,                           // definingUid
                APP_1_PROCESS_NAME,             // processName
                APP_1_PACKAGE_NAME,             // packageName
                false);                         // isNativeService

        // Trigger process start
        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, app);

        // Verify it is stored under parent UID
        ArrayList<ApplicationStartInfo> list = new ArrayList<ApplicationStartInfo>();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, parentUid, 0, 0, list);
        assertEquals(1, list.size());
        verifyApplicationStartInfo(list.get(0),
                sdkSandboxPid, sdkSandboxUid, parentUid, null, APP_1_PROCESS_NAME,
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,
                ApplicationStartInfo.STARTUP_STATE_STARTED,
                ApplicationStartInfo.START_TYPE_COLD,
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, null);

        // Verify it is also stored under sdkSandboxUid
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, sdkSandboxUid, 0, 0, list);
        assertEquals(1, list.size());
        verifyApplicationStartInfo(list.get(0),
                sdkSandboxPid, sdkSandboxUid, parentUid, null, APP_1_PROCESS_NAME,
                ApplicationStartInfo.START_REASON_CONTENT_PROVIDER,
                ApplicationStartInfo.STARTUP_STATE_STARTED,
                ApplicationStartInfo.START_TYPE_COLD,
                ApplicationStartInfo.LAUNCH_MODE_STANDARD,
                ApplicationStartInfo.START_COMPONENT_CONTENT_PROVIDER, null);

        // Add timestamp using SDK sandbox UID
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, sdkSandboxUid, 15000L,
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, sdkSandboxPid);

        // Verify timestamp was added to parent container
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, parentUid, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(15000L, list.get(0).getStartupTimestamps().get(
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME).longValue());

        // Verify timestamp was added to sandbox container
        list.clear();
        mAppStartInfoTracker.getStartInfo(APP_1_PACKAGE_NAME, sdkSandboxUid, 0, 0, list);
        assertEquals(1, list.size());
        assertEquals(15000L, list.get(0).getStartupTimestamps().get(
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME).longValue());
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_START_INFO_ISOLATED_PROCESS)
    @SuppressWarnings("GuardedBy")
    public void testSdkSandboxProcess_isolationFromParent() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(false);

        final int parentUid = APP_1_UID;
        final int parentPid = 12345;
        final int sdkSandboxUid = Process.toSdkSandboxUid(parentUid);
        final int sdkSandboxPid = 12346;

        // 1. Start regular parent process
        ProcessRecord parentApp = makeProcessRecord(
                parentPid, parentUid, parentUid, null,
                APP_1_PROCESS_NAME, APP_1_PACKAGE_NAME, false);
        mAppStartInfoTracker.handleProcessContentProviderStart(5000L, parentApp);

        // 2. Start SDK sandbox process
        ProcessRecord sandboxApp = makeProcessRecord(
                sdkSandboxPid, sdkSandboxUid, parentUid, null,
                APP_1_PROCESS_NAME, APP_1_PACKAGE_NAME, false);
        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, sandboxApp);

        // 3. Parent queries without package name (null) -> should see both records
        ArrayList<ApplicationStartInfo> parentList = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(null, parentUid, 0, 0, parentList);
        assertEquals(2, parentList.size());

        // 4. Sandbox queries without package name (null) -> should ONLY see its own sandbox start
        ArrayList<ApplicationStartInfo> sandboxList = new ArrayList<>();
        mAppStartInfoTracker.getStartInfo(null, sdkSandboxUid, 0, 0, sandboxList);
        assertEquals(1, sandboxList.size());
        assertEquals(sdkSandboxPid, sandboxList.get(0).getPid());
        assertEquals(sdkSandboxUid, sandboxList.get(0).getRealUid());
    }


    @Test
    @EnableFlags(Flags.FLAG_APP_START_INFO_ISOLATED_PROCESS)
    @SuppressWarnings("GuardedBy")
    public void testIsolatedProcessCompletionCallbackBypassed() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(false);

        final int isolatedPid = 12345;
        final int isolatedUid = 99001;
        final int parentUid = APP_1_UID;

        IApplicationStartInfoCompleteListener listener =
                mock(IApplicationStartInfoCompleteListener.class);
        IBinder binder = mock(IBinder.class);
        doReturn(binder).when(listener).asBinder();
        mAppStartInfoTracker.addStartInfoCompleteListener(listener, parentUid, APP_1_PACKAGE_NAME);

        ProcessRecord app = makeProcessRecord(
                isolatedPid, isolatedUid, parentUid, null, APP_1_PROCESS_NAME,
                APP_1_PACKAGE_NAME, false);
        mAms.mProcessList.mIsolatedProcesses.put(isolatedUid, app);

        mAppStartInfoTracker.handleProcessContentProviderStart(10000L, app);
        mAppStartInfoTracker.addTimestampToStart(APP_1_PACKAGE_NAME, isolatedUid, 15000L,
                ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME, isolatedPid);

        verify(listener, never()).onApplicationStartInfoComplete(any());
        mAppStartInfoTracker.removeStartInfoCompleteListener(listener, parentUid, true);
    }

    @Test
    public void testDumpsys() throws Exception {
        mAppStartInfoTracker.clearProcessStartInfo(true);
        ProcessRecord app = makeProcessRecord(APP_1_PID_1, APP_1_UID, APP_1_UID, null,
                APP_1_PROCESS_NAME, APP_1_PACKAGE_NAME, false);
        mAppStartInfoTracker.handleProcessBroadcastStart(1000L, app, null, false);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        // Call AppStartInfoTracker dumpsys method.
        mAppStartInfoTracker.dumpHistoryProcessStartInfo(pw, APP_1_PACKAGE_NAME);
        pw.flush();
        String dump = sw.toString();
        assertTrue("Dump should contain package name", dump.contains(APP_1_PACKAGE_NAME));
    }

    @Test
    public void testApplicationStartInfo_equalsAndHashCode() throws Exception {
        ApplicationStartInfo info = new ApplicationStartInfo(1000L);
        info.setPid(1234);

        ApplicationStartInfo info2 = new ApplicationStartInfo(1000L);
        info2.setPid(1234);

        assertEquals(0, info.describeContents());
        assertTrue(info.equals(info2));
        assertEquals(info.hashCode(), info2.hashCode());
        assertFalse(info.equals(null));
        assertFalse(info.equals(new Object()));

        ApplicationStartInfo infoDiff = new ApplicationStartInfo(1000L);
        infoDiff.setPid(5678);
        assertFalse(info.equals(infoDiff));
    }

    @Test
    public void testApplicationStartInfo_dump() throws Exception {
        ApplicationStartInfo info = new ApplicationStartInfo(1000L);
        info.setPid(1234);

        StringWriter sw = new StringWriter();
        info.dump(new PrintWriter(sw), "  ", "#0", new SimpleDateFormat());
        String dump = sw.toString();
        assertTrue(dump.contains("1234"));
    }

    // TODO: [b/302724778] Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
