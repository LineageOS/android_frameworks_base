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

package com.android.server.wm;

import static com.android.window.flags.Flags.FLAG_DIFFERENT_DISPLAY_LAUNCH_FOCUS_RESTRICTION;
import static com.android.server.wm.BackgroundActivityStartController.BAL_ALLOW_COMPANION_APP;
import static com.android.server.wm.BackgroundActivityStartController.BAL_ALLOW_PCC_DEFINING_APP_HAS_VISIBLE_WINDOW;
import static com.android.server.wm.BackgroundActivityStartController.BAL_ALLOW_PERMISSION;
import static com.android.server.wm.BackgroundActivityStartController.BAL_ALLOW_SDK_SANDBOX;
import static com.android.server.wm.BackgroundActivityStartController.BAL_ALLOW_VISIBLE_WINDOW;
import static com.android.server.wm.BackgroundActivityStartController.BAL_BLOCK;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import android.app.ActivityOptions;
import android.app.AppOpsManager;
import android.app.BackgroundStartPrivileges;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.res.Resources;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.provider.DeviceConfig;

import androidx.test.filters.SmallTest;

import com.android.compatibility.common.util.DeviceConfigStateHelper;
import com.android.server.am.PendingIntentRecord;
import com.android.server.wm.BackgroundActivityStartController.BalVerdict;
import com.android.server.wm.BackgroundLaunchProcessController.BalCheckConfiguration;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tests for the {@link BackgroundActivityStartController} class.
 *
 * Build/Install/Run:
 * atest WmTests:BackgroundActivityStartControllerTests
 */
@SmallTest
@Presubmit
@RunWith(JUnit4.class)
public class BackgroundActivityStartControllerTests {

    private static final int REGULAR_UID_1 = 10001;
    private static final int REGULAR_UID_2 = 10002;
    private static final int NO_UID = 01;
    private static final int REGULAR_PID_1 = 11001;
    private static final int REGULAR_PID_2 = 11002;
    private static final int NO_PID = 01;
    private static final String REGULAR_PACKAGE_1 = "package.app1";
    private static final String REGULAR_PACKAGE_2 = "package.app2";

    private static final Intent TEST_INTENT = new Intent()
            .setComponent(new ComponentName("package.app3", "someClass"));

    public @Rule MockitoRule mMockitoRule = MockitoJUnit.rule().strictness(Strictness.LENIENT);

    TestableBackgroundActivityStartController mController;
    @Mock
    ActivityMetricsLogger mActivityMetricsLogger;
    @Mock
    WindowProcessController mCallerApp;
    DeviceConfigStateHelper mDeviceConfig = new DeviceConfigStateHelper(
            DeviceConfig.NAMESPACE_WINDOW_MANAGER);
    @Mock
    ActivityRecord mResultRecord;

    @Mock
    ActivityTaskManagerService mService;
    @Mock
    Context /* mService. */ mContext;
    @Mock
    PackageManagerInternal /* mService. */ mPackageManagerInternal;
    @Mock
    RootWindowContainer /* mService. */ mRootWindowContainer;
    @Mock
    AppOpsManager mAppOpsManager;
    MirrorActiveUids mActiveUids = new MirrorActiveUids();
    @Mock
    VisibleActivityProcessTracker mVisibleActivityProcessTracker;
    @Mock
    PackageManager mPackageManager;

    WindowProcessControllerMap mProcessMap = new WindowProcessControllerMap();

    @Mock
    ActivityTaskSupervisor mSupervisor;
    @Mock
    ActivityLaunchStrictModeController mActivityLaunchStrictModeController;
    @Mock
    RecentTasks /* mSupervisor. */ mRecentTasks;

    @Mock
    PendingIntentRecord mPendingIntentRecord; // just so we can pass a non-null instance

    record BalAllowedLog(String packageName, int code) {
    }

    List<String> mShownToasts = new ArrayList<>();
    List<BalAllowedLog> mBalAllowedLogs = new ArrayList<>();

    class TestableBackgroundActivityStartController extends BackgroundActivityStartController {
        Optional<BalVerdict> mCallerVerdict = Optional.empty();
        Optional<BalVerdict> mRealCallerVerdict = Optional.empty();
        Map<WindowProcessController, BalVerdict> mProcessVerdicts = new HashMap<>();

        TestableBackgroundActivityStartController(ActivityTaskManagerService service,
                ActivityTaskSupervisor supervisor) {
            super(service, supervisor);
        }

        TestableBackgroundActivityStartController(ActivityTaskManagerService service,
                ActivityTaskSupervisor supervisor, DifferentDisplayLaunchCheck check) {
            super(service, supervisor, check);
        }

        @Override
        boolean showToast(String toastText) {
            mShownToasts.add(toastText);
            return true;
        }

        @Override
        protected void writeBalAllowedLog(String activityName, int code,
                BackgroundActivityStartController.BalState state) {
            mBalAllowedLogs.add(new BalAllowedLog(activityName, code));
        }

        @Override
        boolean shouldLogStats(BalVerdict finalVerdict, BalState state) {
            return true;
        }

        @Override
        boolean shouldLogIntentActivity(BalVerdict finalVerdict, BalState state) {
            return true;
        }

        @Override
        BalVerdict checkBackgroundActivityStartAllowedByCaller(BalState state) {
            return mCallerVerdict.orElseGet(
                    () -> super.checkBackgroundActivityStartAllowedByCaller(state));
        }

        public void setCallerVerdict(BalVerdict verdict) {
            this.mCallerVerdict = Optional.of(verdict);
        }

        @Override
        BalVerdict checkBackgroundActivityStartAllowedByRealCaller(BalState state) {
            return mRealCallerVerdict.orElseGet(
                    () -> super.checkBackgroundActivityStartAllowedByRealCaller(state));
        }

        public void setRealCallerVerdict(BalVerdict verdict) {
            if (verdict == null) {
                this.mRealCallerVerdict = Optional.empty();
            } else if (verdict.isImmutable()) {
                this.mRealCallerVerdict = Optional.of(verdict);
            } else {
                this.mRealCallerVerdict = Optional.of(verdict.setBasedOnRealCaller());
            }
        }

        @Override
        BalVerdict checkProcessAllowsBal(WindowProcessController app, BalState state,
                BalCheckConfiguration checkConfiguration) {
            if (mProcessVerdicts.containsKey(app)) {
                return mProcessVerdicts.get(app);
            }
            return super.checkProcessAllowsBal(app, state, checkConfiguration);
        }
    }

    @Before
    public void setUp() throws Exception {
        // wire objects
        mService.mTaskSupervisor = mSupervisor;
        mService.mContext = mContext;
        setViaReflection(mService, "mActiveUids", mActiveUids);
        setViaReflection(mService, "mGlobalLock", new WindowManagerGlobalLock());
        Mockito.when(mService.getPackageManagerInternalLocked()).thenReturn(
                mPackageManagerInternal);
        mService.mRootWindowContainer = mRootWindowContainer;
        Mockito.when(mService.getAppOpsManager()).thenReturn(mAppOpsManager);
        setViaReflection(mService, "mProcessMap", mProcessMap);
        setViaReflection(mService, "mVisibleActivityProcessTracker",
                mVisibleActivityProcessTracker);

        //Mockito.when(mSupervisor.getBackgroundActivityLaunchController()).thenReturn(mController);
        setViaReflection(mSupervisor, "mRecentTasks", mRecentTasks);
        Mockito.when(mSupervisor.getActivityLaunchStrictModeController())
                .thenReturn(mActivityLaunchStrictModeController);

        mController = new TestableBackgroundActivityStartController(mService, mSupervisor);

        // nicer toString
        Mockito.when(mPendingIntentRecord.toString()).thenReturn("PendingIntentRecord");

        // safe defaults
        Mockito.when(mAppOpsManager.checkOpNoThrow(
                eq(AppOpsManager.OP_SYSTEM_EXEMPT_FROM_ACTIVITY_BG_START_RESTRICTION),
                anyInt(), anyString())).thenReturn(AppOpsManager.MODE_DEFAULT);
        Mockito.when(mCallerApp.areBackgroundActivityStartsAllowed(anyInt(), any())).thenReturn(
                BalVerdict.BLOCK);
        Mockito.when(mContext.getResources()).thenReturn(Mockito.mock(Resources.class));
        Mockito.when(mContext.getPackageName()).thenReturn("android");
        Mockito.when(mContext.getOpPackageName()).thenReturn("android");
    }

    static final void setViaReflection(Object o, String property, Object value) {
        try {
            Field field = o.getClass().getDeclaredField(property);
            field.setAccessible(true);
            field.set(o, value);
        } catch (IllegalAccessException | NoSuchFieldException e) {
            throw new IllegalArgumentException("Cannot set " + property + " of " + o.getClass(), e);
        }
    }

    @After
    public void tearDown() throws Exception {
    }

    @Test
    public void testRegularActivityStart_noExemption_isBlocked() {
        // setup state

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict.getCode()).isEqualTo(BackgroundActivityStartController.BAL_BLOCK);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_BLOCK));
    }

    // Tests for BackgroundActivityStartController.checkBackgroundActivityStart

    @Test
    public void testRegularActivityStart_notAllowed_isBlocked() {
        // setup state
        mController.setCallerVerdict(BalVerdict.BLOCK);
        mController.setRealCallerVerdict(BalVerdict.BLOCK);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(BalVerdict.BLOCK);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_BLOCK));
    }

    @Test
    public void testPccActivityStart_parentVisible_isAllowed() {
        int parentAppUid = REGULAR_UID_1;
        // PCC UIDS are currently at a fixed offset from refular app uids
        int pccUid = REGULAR_UID_1 + Process.FIRST_PCC_UID - Process.FIRST_APPLICATION_UID;
        Mockito.when(mContext.getPackageManager()).thenReturn(mPackageManager);
        Mockito.when(mPackageManager.getAppUidForPrivateComputeCoreUid(pccUid))
                .thenReturn(parentAppUid);
        Mockito.when(mService.hasActiveVisibleNotPinnedWindow(parentAppUid)).thenReturn(true);

        int callingPid = REGULAR_PID_1;
        String callingPackage = "com.android.pcc";
        PendingIntentRecord originatingPendingIntent = null;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        BalVerdict verdict = mController.checkBackgroundActivityStart(
                pccUid,
                callingPid,
                callingPackage,
                pccUid, // realCallingUid
                callingPid, // realCallingPid
                mCallerApp,
                originatingPendingIntent,
                false, // allowBalExemptionForSystemProcess
                mResultRecord,
                intent,
                checkedOptions);

        assertThat(verdict.getCode()).isEqualTo(BAL_ALLOW_PCC_DEFINING_APP_HAS_VISIBLE_WINDOW);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass",
                        BAL_ALLOW_PCC_DEFINING_APP_HAS_VISIBLE_WINDOW));
    }

    @Test
    public void testPccActivityStart_parentPinnedOnly_isBlocked() {
        int parentAppUid = REGULAR_UID_1;
        int pccUid = REGULAR_UID_1 + Process.FIRST_PCC_UID - Process.FIRST_APPLICATION_UID;
        Mockito.when(mContext.getPackageManager()).thenReturn(mPackageManager);
        Mockito.when(mPackageManager.getAppUidForPrivateComputeCoreUid(pccUid))
                .thenReturn(parentAppUid);
        Mockito.when(mService.hasActiveVisibleWindow(parentAppUid)).thenReturn(true);
        Mockito.when(mService.hasActiveVisibleNotPinnedWindow(parentAppUid)).thenReturn(false);

        int callingPid = REGULAR_PID_1;
        String callingPackage = "com.android.pcc";
        PendingIntentRecord originatingPendingIntent = null;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        BalVerdict verdict = mController.checkBackgroundActivityStart(
                pccUid,
                callingPid,
                callingPackage,
                pccUid, // realCallingUid
                callingPid, // realCallingPid
                mCallerApp,
                originatingPendingIntent,
                false, // allowBalExemptionForSystemProcess
                mResultRecord,
                intent,
                checkedOptions);

        assertThat(verdict.getCode()).isEqualTo(BAL_BLOCK);
    }

    @Test
    public void testSdkSandboxActivityStart_appVisibleNotPinned_isAllowed() {
        int parentAppUid = REGULAR_UID_1;
        int sdkSandboxUid = Process.toSdkSandboxUid(parentAppUid);
        Mockito.when(mService.hasActiveVisibleNotPinnedWindow(parentAppUid)).thenReturn(true);

        int callingPid = REGULAR_PID_1;
        String callingPackage = "com.android.sdksandbox";
        PendingIntentRecord originatingPendingIntent = null;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        BalVerdict verdict = mController.checkBackgroundActivityStart(
                sdkSandboxUid,
                callingPid,
                callingPackage,
                sdkSandboxUid, // realCallingUid
                callingPid, // realCallingPid
                mCallerApp,
                originatingPendingIntent,
                false, // allowBalExemptionForSystemProcess
                mResultRecord,
                intent,
                checkedOptions);

        assertThat(verdict.getCode()).isEqualTo(BAL_ALLOW_SDK_SANDBOX);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_ALLOW_SDK_SANDBOX));
    }

    @Test
    public void testSdkSandboxActivityStart_appPinnedOnly_isBlocked() {
        int parentAppUid = REGULAR_UID_1;
        int sdkSandboxUid = Process.toSdkSandboxUid(parentAppUid);
        Mockito.when(mService.hasActiveVisibleWindow(parentAppUid)).thenReturn(true);
        Mockito.when(mService.hasActiveVisibleNotPinnedWindow(parentAppUid)).thenReturn(false);

        int callingPid = REGULAR_PID_1;
        String callingPackage = "com.android.sdksandbox";
        PendingIntentRecord originatingPendingIntent = null;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        BalVerdict verdict = mController.checkBackgroundActivityStart(
                sdkSandboxUid,
                callingPid,
                callingPackage,
                sdkSandboxUid, // realCallingUid
                callingPid, // realCallingPid
                mCallerApp,
                originatingPendingIntent,
                false, // allowBalExemptionForSystemProcess
                mResultRecord,
                intent,
                checkedOptions);

        assertThat(verdict.getCode()).isEqualTo(BAL_BLOCK);
    }

    @Test
    public void testRegularActivityStart_allowedByCaller_isAllowed() {
        // setup state
        BalVerdict callerVerdict = new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW,
                "CallerIsVisible");
        mController.setCallerVerdict(callerVerdict);
        mController.setRealCallerVerdict(BalVerdict.BLOCK);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(callerVerdict);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", callerVerdict.getCode()));
    }

    @Test
    public void testRegularActivityStart_allowedByRealCaller_isAllowed() {
        // setup state
        BalVerdict realCallerVerdict = new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW,
                "RealCallerIsVisible");
        mController.setCallerVerdict(BalVerdict.BLOCK);
        mController.setRealCallerVerdict(realCallerVerdict);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(realCallerVerdict);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", realCallerVerdict.getCode()));
        // TODO questionable log (should we only log PIs?)
    }

    @Test
    public void testRegularActivityStart_allowedByCallerAndRealCaller_returnsCallerVerdict() {
        // setup state
        BalVerdict callerVerdict =
                new BalVerdict(BAL_ALLOW_PERMISSION, "CallerHasPermission");
        BalVerdict realCallerVerdict =
                new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW, "RealCallerIsVisible");
        mController.setCallerVerdict(callerVerdict);
        mController.setRealCallerVerdict(realCallerVerdict);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(callerVerdict);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", callerVerdict.getCode()));
    }

    @Test
    public void testPendingIntent_allowedByCallerAndRealCallerButOptOut_isBlocked() {
        // setup state
        BalVerdict callerVerdict =
                new BalVerdict(BAL_ALLOW_PERMISSION, "CallerhasPermission");
        BalVerdict realCallerVerdict =
                new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW, "RealCallerIsVisible");
        mController.setCallerVerdict(callerVerdict);
        mController.setRealCallerVerdict(realCallerVerdict);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED)
                .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED);

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(BalVerdict.BLOCK);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_BLOCK));
    }

    @Test
    public void testPendingIntent_allowedByCallerAndOptIn_isAllowed() {
        // setup state
        BalVerdict callerVerdict =
                new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW, "CallerIsVisible");
        mController.setCallerVerdict(callerVerdict);
        mController.setRealCallerVerdict(BalVerdict.BLOCK);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(callerVerdict);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", callerVerdict.getCode()));
    }

    @Test
    public void testPendingIntent_allowedByRealCallerAndOptIn_isAllowed() {
        // setup state
        BalVerdict realCallerVerdict =
                new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW, "RealCallerIsVisible");
        mController.setCallerVerdict(BalVerdict.BLOCK);
        mController.setRealCallerVerdict(realCallerVerdict);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict).isEqualTo(realCallerVerdict);
        assertThat(verdict.isBasedOnRealCaller()).isTrue();
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_ALLOW_VISIBLE_WINDOW));

    }

    // Tests for BackgroundActivityStartController.checkBackgroundActivityStartAllowedByCaller

    // Tests for BackgroundActivityStartController.checkBackgroundActivityStartAllowedBySender

    // Tests for BalState

    @Test
    public void testBalState_regularStart_isAutoOptIn() {
        // setup state

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();
        WindowProcessController callerApp = mCallerApp;
        ActivityRecord resultRecord = null;

        // call
        BackgroundActivityStartController.BalState balState = mController
                .new BalState(callingUid, callingPid, callingPackage, realCallingUid,
                realCallingPid, callerApp, originatingPendingIntent,
                allowBalExemptionForSystemProcess, resultRecord, intent, checkedOptions);

        // assertions
        assertThat(balState.mAutoOptInReason).isEqualTo("notPendingIntent");
        assertThat(balState.mBalAllowedByPiCreator).isEqualTo(BackgroundStartPrivileges.ALLOW_BAL);
        assertThat(balState.mBalAllowedByPiSender).isEqualTo(BackgroundStartPrivileges.ALLOW_BAL);
        assertThat(balState.callerExplicitOptInOrAutoOptIn()).isTrue();
        assertThat(balState.callerExplicitOptInOrOut()).isFalse();
        assertThat(balState.realCallerExplicitOptInOrAutoOptIn()).isTrue();
        assertThat(balState.realCallerExplicitOptInOrOut()).isFalse();
        assertThat(balState.toString()).isEqualTo(
                "[callingPackage: package.app1; "
                        + "callingPackageTargetSdk: -1; "
                        + "callingUid: 10001; "
                        + "callingPid: 11001; "
                        + "appSwitchState: 0; "
                        + "callingUidHasVisibleActivity: false; "
                        + "callingUidHasVisibleNotPinnedActivity: false; "
                        + "callingUidHasNonAppVisibleWindow: false; "
                        + "callingUidProcState: NONEXISTENT; "
                        + "isCallingUidPersistentSystemProcess: false; "
                        + "allowBalExemptionForSystemProcess: false; "
                        + "intent: Intent { cmp=package.app3/someClass }; "
                        + "callerApp: mCallerApp; "
                        + "inVisibleTask: false; "
                        + "balAllowedByPiCreator: BSP.ALLOW_BAL; "
                        + "callerStartMode: MODE_BACKGROUND_ACTIVITY_START_SYSTEM_DEFINED; "
                        + "hasRealCaller: true; "
                        + "isCallForResult: false; "
                        + "isPendingIntent: false; "
                        + "autoOptInReason: notPendingIntent; "
                        + "realCallingPackage: uid=1; "
                        + "realCallingPackageTargetSdk: -1; "
                        + "realCallingUid: 1; "
                        + "realCallingPid: 1; "
                        + "realCallingUidHasVisibleActivity: false; "
                        + "realCallingUidHasVisibleNotPinnedActivity: false; "
                        + "realCallingUidHasNonAppVisibleWindow: false; "
                        + "realCallingUidProcState: NONEXISTENT; "
                        + "isRealCallingUidPersistentSystemProcess: false; "
                        + "originatingPendingIntent: null; "
                        + "realCallerApp: null; "
                        + "balAllowedByPiSender: BSP.ALLOW_BAL; "
                        + "realCallerStartMode: MODE_BACKGROUND_ACTIVITY_START_SYSTEM_DEFINED]");
    }

    @Test
    public void testBalState_pendingIntentForResult_isOptedInForSenderOnly() {
        // setup state
        Mockito.when(mPendingIntentRecord.toString()).thenReturn("PendingIntentRecord");

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();
        WindowProcessController callerApp = mCallerApp;
        ActivityRecord resultRecord = mResultRecord;

        // call
        BackgroundActivityStartController.BalState balState = mController
                .new BalState(callingUid, callingPid, callingPackage, realCallingUid,
                realCallingPid, callerApp, originatingPendingIntent,
                allowBalExemptionForSystemProcess, resultRecord, intent, checkedOptions);

        // assertions
        assertThat(balState.mAutoOptInReason).isEqualTo("callForResult");
        assertThat(balState.mBalAllowedByPiCreator).isEqualTo(BackgroundStartPrivileges.NONE);
        assertThat(balState.mBalAllowedByPiSender).isEqualTo(BackgroundStartPrivileges.ALLOW_BAL);
        assertThat(balState.callerExplicitOptInOrAutoOptIn()).isFalse();
        assertThat(balState.callerExplicitOptInOrOut()).isFalse();
        assertThat(balState.realCallerExplicitOptInOrAutoOptIn()).isTrue();
        assertThat(balState.realCallerExplicitOptInOrOut()).isFalse();
    }

    @Test
    public void testBalState_pendingIntentWithDefaults_isOptedOut() {
        // setup state

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();
        WindowProcessController callerApp = mCallerApp;
        ActivityRecord resultRecord = null;

        // call
        BackgroundActivityStartController.BalState balState = mController
                .new BalState(callingUid, callingPid, callingPackage, realCallingUid,
                realCallingPid, callerApp, originatingPendingIntent,
                allowBalExemptionForSystemProcess, resultRecord, intent, checkedOptions);

        // assertions
        assertThat(balState.mAutoOptInReason).isNull();
        assertThat(balState.mBalAllowedByPiCreator).isEqualTo(BackgroundStartPrivileges.NONE);
        assertThat(balState.mBalAllowedByPiSender).isEqualTo(BackgroundStartPrivileges.ALLOW_FGS);
        assertThat(balState.isPendingIntent()).isTrue();
        assertThat(balState.callerExplicitOptInOrAutoOptIn()).isFalse();
        assertThat(balState.callerExplicitOptInOrOut()).isFalse();
        assertThat(balState.realCallerExplicitOptInOrAutoOptIn()).isFalse();
        assertThat(balState.realCallerExplicitOptInOrOut()).isFalse();
        assertThat(balState.toString()).isEqualTo(
                "[callingPackage: package.app1; "
                        + "callingPackageTargetSdk: -1; "
                        + "callingUid: 10001; "
                        + "callingPid: 11001; "
                        + "appSwitchState: 0; "
                        + "callingUidHasVisibleActivity: false; "
                        + "callingUidHasVisibleNotPinnedActivity: false; "
                        + "callingUidHasNonAppVisibleWindow: false; "
                        + "callingUidProcState: NONEXISTENT; "
                        + "isCallingUidPersistentSystemProcess: false; "
                        + "allowBalExemptionForSystemProcess: false; "
                        + "intent: Intent { cmp=package.app3/someClass }; "
                        + "callerApp: mCallerApp; "
                        + "inVisibleTask: false; "
                        + "balAllowedByPiCreator: BSP.NONE; "
                        + "callerStartMode: MODE_BACKGROUND_ACTIVITY_START_SYSTEM_DEFINED; "
                        + "hasRealCaller: true; "
                        + "isCallForResult: false; "
                        + "isPendingIntent: true; "
                        + "autoOptInReason: null; "
                        + "realCallingPackage: uid=1; "
                        + "realCallingPackageTargetSdk: -1; "
                        + "realCallingUid: 1; "
                        + "realCallingPid: 1; "
                        + "realCallingUidHasVisibleActivity: false; "
                        + "realCallingUidHasVisibleNotPinnedActivity: false; "
                        + "realCallingUidHasNonAppVisibleWindow: false; "
                        + "realCallingUidProcState: NONEXISTENT; "
                        + "isRealCallingUidPersistentSystemProcess: false; "
                        + "originatingPendingIntent: PendingIntentRecord; "
                        + "realCallerApp: null; "
                        + "balAllowedByPiSender: BSP.ALLOW_FGS; "
                        + "realCallerStartMode: MODE_BACKGROUND_ACTIVITY_START_SYSTEM_DEFINED]");
    }

    @Test
    public void testAbortLaunch_noRealCaller_doesNotCrash() {
        // This test verifies the fix for a potential NPE in abortLaunch.
        // GIVEN a blocked activity start with no real caller (not a PendingIntent).
        // In this case, mResultForRealCaller will be null inside abortLaunch.
        mController.setCallerVerdict(BalVerdict.BLOCK);

        // WHEN checking the background activity start for a non-PendingIntent
        BalVerdict verdict = mController.checkBackgroundActivityStart(
                REGULAR_UID_1, REGULAR_PID_1, REGULAR_PACKAGE_1,
                -1 /* realCallingUid */, -1 /* realCallingPid */,
                mCallerApp, null /* originatingPendingIntent */,
                false /* allowBalExemptionForSystemProcess */,
                null /* resultRecord */, TEST_INTENT, ActivityOptions.makeBasic());

        // THEN the launch is blocked and no crash occurs.
        assertThat(verdict.getCode()).isEqualTo(BAL_BLOCK);
        // AND no toast is shown because mResultForCaller does not allow the start.
        assertThat(mShownToasts).isEmpty();
    }

    private void checkAndAssertLoggedActivityName(Intent intent, String expectedActivityName) {
        mController.checkBackgroundActivityStart(
                REGULAR_UID_1,
                REGULAR_PID_1,
                REGULAR_PACKAGE_1,
                -1, // realCallingUid
                -1, // realCallingPid
                mCallerApp,
                null, // originatingPendingIntent
                false, // allowBalExemptionForSystemProcess
                null, // resultRecord
                intent,
                ActivityOptions.makeBasic());

        assertThat(mBalAllowedLogs).hasSize(1);
        assertThat(mBalAllowedLogs.get(0).packageName()).isEqualTo(expectedActivityName);
    }

    @Test
    public void testGetComponent_withNullIntent_returnsNoIntent() {
        // GIVEN a background activity start check with a null intent
        // WHEN checking the background activity start
        // THEN the logged activity name should be "noIntent"
        checkAndAssertLoggedActivityName(null /* intent */, "noIntent");
    }

    @Test
    public void testGetComponent_withIntentNoComponent_returnsNoComponent() {
        // GIVEN a background activity start check with an intent that has no component
        Intent intent = new Intent("some.action");

        // WHEN checking the background activity start
        // THEN the logged activity name should be "noComponent"
        checkAndAssertLoggedActivityName(intent, "noComponent");
    }

    @Test
    @EnableFlags(FLAG_DIFFERENT_DISPLAY_LAUNCH_FOCUS_RESTRICTION)
    public void testPendingIntent_creatorBlockedByDifferentDisplay_senderAllowed_isAllowed() {
        DifferentDisplayLaunchCheck mockCheck = Mockito.mock(DifferentDisplayLaunchCheck.class);
        mController = new TestableBackgroundActivityStartController(
                mService, mSupervisor, mockCheck);

        BalVerdict realCallerVerdict = new BalVerdict(
                BAL_ALLOW_VISIBLE_WINDOW, "RealCallerIsVisible");
        mController.setRealCallerVerdict(realCallerVerdict);

        // Mock DifferentDisplayLaunchCheck to block for creator
        Mockito.when(mockCheck.shouldBeBlocked(any(), eq(REGULAR_UID_1), any(), any()))
                .thenReturn(true);

        int callingUid = REGULAR_UID_1; // Creator
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = REGULAR_UID_2; // Sender
        int realCallingPid = REGULAR_PID_2;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);

        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        assertThat(verdict).isEqualTo(realCallerVerdict);
        assertThat(verdict.isBasedOnRealCaller()).isTrue();
    }

    @Test
    @EnableFlags(FLAG_DIFFERENT_DISPLAY_LAUNCH_FOCUS_RESTRICTION)
    public void testPendingIntent_creatorAllowed_senderBlockedByDifferentDisplay_isAllowed() {
        DifferentDisplayLaunchCheck mockCheck = Mockito.mock(DifferentDisplayLaunchCheck.class);
        mController = new TestableBackgroundActivityStartController(
                mService, mSupervisor, mockCheck);

        BalVerdict callerVerdict = new BalVerdict(
                BAL_ALLOW_VISIBLE_WINDOW, "CallerIsVisible");
        mController.setCallerVerdict(callerVerdict);

        // Mock DifferentDisplayLaunchCheck to block for sender
        Mockito.when(mockCheck.shouldBeBlocked(any(), eq(REGULAR_UID_2), any(), any()))
                .thenReturn(true);

        int callingUid = REGULAR_UID_1; // Creator
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = REGULAR_UID_2; // Sender
        int realCallingPid = REGULAR_PID_2;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentCreatorBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);

        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        assertThat(verdict).isEqualTo(callerVerdict);
    }

    @Test
    public void testCheckActivityAllowedToStart_balVerdictAllowsNewTask_returnsTrue() {
        // GIVEN a BAL verdict that explicitly allows a new task
        ActivityRecord sourceRecord = Mockito.mock(ActivityRecord.class);
        ActivityRecord targetRecord = Mockito.mock(ActivityRecord.class);
        Task targetTask = Mockito.mock(Task.class);
        BalVerdict verdict = new BalVerdict(BAL_ALLOW_VISIBLE_WINDOW, "visible").allowNewTask();

        // WHEN checking if the activity is allowed to start
        boolean allowed = mController.checkActivityAllowedToStart(
                sourceRecord, targetRecord, true /* newTask */, false, targetTask,
                Intent.FLAG_ACTIVITY_NEW_TASK, verdict, REGULAR_UID_1, NO_UID, null);

        // THEN the start is allowed
        assertThat(allowed).isTrue();
    }

    @Test
    public void testCheckActivityAllowedToStart_realCaller_returnsTrue() {
        // GIVEN a BAL verdict based on a real caller (PendingIntent)
        ActivityRecord sourceRecord = Mockito.mock(ActivityRecord.class);
        ActivityRecord targetRecord = Mockito.mock(ActivityRecord.class);
        Task targetTask = Mockito.mock(Task.class);
        BalVerdict verdict = new BalVerdict(
                BackgroundActivityStartController.BAL_ALLOW_PENDING_INTENT, "pending intent")
                .setBasedOnRealCaller();

        // WHEN checking if the activity is allowed to start as a new task
        boolean allowed = mController.checkActivityAllowedToStart(
                sourceRecord, targetRecord, true /* newTask */, false, targetTask,
                Intent.FLAG_ACTIVITY_NEW_TASK, verdict, REGULAR_UID_1, NO_UID, null);

        // THEN the start is allowed
        assertThat(allowed).isTrue();
    }

    @Test
    public void testClearTopIfNeeded_notNewTask_doesNotClear() {
        // GIVEN a target task and a block verdict
        Task targetTask = Mockito.mock(Task.class);
        ActivityRecord sourceRecord = Mockito.mock(ActivityRecord.class);
        ActivityRecord targetRecord = Mockito.mock(ActivityRecord.class);
        BalVerdict verdict = new BalVerdict(BAL_BLOCK, "block");

        // WHEN clearTopIfNeeded is called without FLAG_ACTIVITY_NEW_TASK
        mController.clearTopIfNeeded(targetTask, sourceRecord, targetRecord, REGULAR_UID_1, NO_UID,
                0 /* launchFlags */, verdict);

        // THEN performClearTop is never called
        Mockito.verify(targetTask, Mockito.never()).performClearTop(any(), anyInt(), any());
    }

    @Test
    public void testClearTopIfNeeded_isAllowlistedUid_doesNotClear() {
        // GIVEN a target task and an allowlisted UID verdict
        Task targetTask = Mockito.mock(Task.class);
        ActivityRecord sourceRecord = Mockito.mock(ActivityRecord.class);
        ActivityRecord targetRecord = Mockito.mock(ActivityRecord.class);
        BalVerdict verdict = new BalVerdict(
                BackgroundActivityStartController.BAL_ALLOW_ALLOWLISTED_UID, "allowlisted");

        // WHEN clearTopIfNeeded is called with FLAG_ACTIVITY_NEW_TASK
        mController.clearTopIfNeeded(targetTask, sourceRecord, targetRecord, REGULAR_UID_1, NO_UID,
                Intent.FLAG_ACTIVITY_NEW_TASK, verdict);

        // THEN performClearTop is never called
        Mockito.verify(targetTask, Mockito.never()).performClearTop(any(), anyInt(), any());
    }

    @DisableFlags(com.android.window.flags.Flags.FLAG_BAL_RESTRICT_COMPANION_BAL)
    public void testCompanionApp_flagDisabled_isAllowed() {
        // setup state
        Mockito.when(mService.isAssociatedCompanionApp(anyInt(), eq(REGULAR_UID_1)))
                .thenReturn(true);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = NO_UID;
        int realCallingPid = NO_PID;
        PendingIntentRecord originatingPendingIntent = null;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic();

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict.getCode()).isEqualTo(BAL_ALLOW_COMPANION_APP);
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_ALLOW_COMPANION_APP));
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_BAL_RESTRICT_COMPANION_BAL)
    public void testRealCallerCompanionApp_flagDisabled_isAllowed() {
        // setup state
        Mockito.when(mService.isAssociatedCompanionApp(anyInt(), eq(REGULAR_UID_2)))
                .thenReturn(true);

        // prepare call
        int callingUid = REGULAR_UID_1;
        int callingPid = REGULAR_PID_1;
        final String callingPackage = REGULAR_PACKAGE_1;
        int realCallingUid = REGULAR_UID_2;
        int realCallingPid = REGULAR_PID_2;
        PendingIntentRecord originatingPendingIntent = mPendingIntentRecord;
        boolean allowBalExemptionForSystemProcess = false;
        Intent intent = TEST_INTENT;
        ActivityOptions checkedOptions = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);

        // call
        BalVerdict verdict = mController.checkBackgroundActivityStart(callingUid, callingPid,
                callingPackage, realCallingUid, realCallingPid, mCallerApp,
                originatingPendingIntent, allowBalExemptionForSystemProcess, mResultRecord, intent,
                checkedOptions);

        // assertions
        assertThat(verdict.getCode()).isEqualTo(BAL_ALLOW_COMPANION_APP);
        assertThat(verdict.isBasedOnRealCaller()).isTrue();
        assertThat(mBalAllowedLogs).containsExactly(
                new BalAllowedLog("package.app3/someClass", BAL_ALLOW_COMPANION_APP));
    }

    @Test
    public void testShowToast_suppressedWhenInstrumentationActive() {
        WindowProcessController mockInstrumentingApp = Mockito.mock(WindowProcessController.class);
        Mockito.when(mockInstrumentingApp.isInstrumenting()).thenReturn(true);
        mProcessMap.put(REGULAR_PID_1, mockInstrumentingApp);

        BackgroundActivityStartController realController =
                new BackgroundActivityStartController(mService, mSupervisor);

        assertThat(realController.hasActiveInstrumentation()).isTrue();
        assertThat(realController.showToast("Test Toast")).isFalse();
    }

    @Test
    public void testHasActiveInstrumentation_falseWhenNoProcessInstrumenting() {
        WindowProcessController mockNonInstrumentingApp =
                Mockito.mock(WindowProcessController.class);
        Mockito.when(mockNonInstrumentingApp.isInstrumenting()).thenReturn(false);
        mProcessMap.put(REGULAR_PID_1, mockNonInstrumentingApp);

        BackgroundActivityStartController realController =
                new BackgroundActivityStartController(mService, mSupervisor);

        assertThat(realController.hasActiveInstrumentation()).isFalse();
    }
}
