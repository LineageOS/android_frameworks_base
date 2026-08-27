/*
 * Copyright (C) 2021 The Android Open Source Project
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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.internal.app.procstats.ProcessStats.ADJ_MEM_FACTOR_CRITICAL;
import static com.android.internal.app.procstats.ProcessStats.ADJ_MEM_FACTOR_LOW;
import static com.android.internal.app.procstats.ProcessStats.ADJ_MEM_FACTOR_MODERATE;
import static com.android.internal.app.procstats.ProcessStats.ADJ_MEM_FACTOR_NORMAL;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_BUT_DENIED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED;
import static com.android.server.am.Flags.FLAG_RANDOMIZE_AM_RESTART_DELAY;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.Manifest;
import android.app.ActivityManagerInternal;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal.ForegroundServiceStateListener;
import android.app.ActivityOptions;
import android.app.AnrTypes;
import android.app.IApplicationThread;
import android.app.IServiceConnection;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.PendingIntent;
import android.app.compat.CompatChanges;
import android.app.usage.UsageStatsManagerInternal;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.ondeviceintelligence.OnDeviceSandboxedInferenceService;
import android.service.voice.HotwordDetectionService;
import android.service.voice.VisualQueryDetectionService;
import android.service.wearable.WearableSensingService;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Pair;
import android.util.SparseArray;
import android.webkit.WebViewZygote;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.am.psc.ProcessStateController;
import com.android.server.am.psc.ServiceRecordInternal;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public final class ActiveServicesTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .setStrictness(Strictness.LENIENT)
            .mockStatic(CompatChanges.class)
            .mockStatic(WebViewZygote.class)
            .build();

    private static final String PACKAGE_NAME_1 = "com.foo";
    private static final String PACKAGE_NAME_2 = "com.bar";
    private static final String PACKAGE_NAME_PCC = "com.android.pcc";
    private static final String SERVICE_NAME = "barService";
    private static final String TEST_CHANNEL_ID = "test_channel";
    private static final String PROCESS_NAME_1 = PACKAGE_NAME_1;
    private static final String TRUSTED_ISOLATED_PROCESS_NAME_1 =
            PACKAGE_NAME_1 + ":trusted_isolated";
    private static final String ISOLATED_PROCESS_NAME_2 = PACKAGE_NAME_2 + ":isolated";
    private static final String ISOLATED_PROCESS_INSTANCE_NAME = "pool";
    private static final String SHARED_ISOLATED_PROCESS_NAME =
            PACKAGE_NAME_1 + ":ishared:" + ISOLATED_PROCESS_INSTANCE_NAME;

    private static final int TEST_SERVICE_RESTART_DURATION_JITTER = 10000;
    private static final long TEST_SERVICE_RESTART_DURATION = 1000L;

    private static final long DEFAULT_SERVICE_MIN_RESTART_TIME_BETWEEN = 10 * 1000;
    private static final long[] DEFAULT_EXTRA_SERVICE_RESTART_DELAY_ON_MEM_PRESSURE = {
        0,
        DEFAULT_SERVICE_MIN_RESTART_TIME_BETWEEN,
        DEFAULT_SERVICE_MIN_RESTART_TIME_BETWEEN * 2,
        DEFAULT_SERVICE_MIN_RESTART_TIME_BETWEEN * 3
    };

    private static final int TEST_UID = 10123;
    private static final int TEST_UID_PCC = 30001;
    private static final int TEST_USERID = 0;
    private static final int TEST_PID = 1234;

    private static final int ANR_ID = 1234;
    private static final long ELAPSED_TIME_MS = 2000L;

    private ActivityManagerService mService;
    private ActiveServices mActiveServices;
    private PackageManagerInternal mPackageManagerInternal;
    private Context mContext;

    @Before
    public void setUp() {
        // Most tests require a non-null ActivityManagerService.  Create one now.  If the test
        // requires a specialized mock, the test can replace this value.
        mService = mock(ActivityManagerService.class);
        setFieldValue(ActivityManagerService.class, mService, "mInjector",
                new ActivityManagerService.Injector(mock(Context.class)));
        setFieldValue(ActivityManagerService.class, mService, "mServices",
                mock(ActiveServices.class));
        setFieldValue(ActivityManagerService.class, mService, "mForegroundServiceStateListeners",
                new ArrayList<>());
    }

    @After
    public void tearDown() {
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void rescheduleServiceRestartsOnChanges() {
        prepareTestRescheduleServiceRestarts();
        final long now = SystemClock.uptimeMillis();
        final long btwn = mService.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN;
        final long rd0 = 0;
        final long rd1 = 1000;
        final long rd2 = rd1 + btwn;
        final long rd3 = rd2 + btwn;
        final long rd4 = rd3 + btwn * 10;
        final long rd5 = rd4 + btwn;
        int memFactor = ADJ_MEM_FACTOR_MODERATE;
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);
        fillInRestartingServices(now, new long[] {rd0, rd1, rd2, rd3, rd4, rd5});

        // Test enable/disable.
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(false, true, now);
        long extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        verifyDelays(
                now,
                new long[] {rd0, extra, btwn + extra * 2, btwn * 2 + extra * 3, rd4, rd5 + extra});
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(true, false, now);
        verifyDelays(now, new long[] {rd0, rd1, rd2, rd3, rd4, rd5});

        final long elapsed = 10;
        final long now2 = now + elapsed;
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(false, true, now2);
        verifyDelays(
                now2,
                new long[] {
                    rd0 - elapsed,
                    extra - elapsed,
                    btwn + extra * 2 - elapsed,
                    btwn * 2 + extra * 3 - elapsed,
                    rd4 - elapsed,
                    rd5 + extra - elapsed
                });

        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(true, false, now2);
        verifyDelays(
                now2,
                new long[] {
                    rd0 - elapsed,
                    rd1 - elapsed,
                    rd2 - elapsed,
                    rd3 - elapsed,
                    rd4 - elapsed,
                    rd5 - elapsed
                });

        // Test memory level changes.
        memFactor = ADJ_MEM_FACTOR_LOW;
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);
        extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        final long elapsed3 = elapsed * 2;
        final long now3 = now + elapsed3;
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(
                ADJ_MEM_FACTOR_MODERATE, memFactor, "test", now3);
        verifyDelays(
                now3,
                new long[] {
                    rd0 - elapsed3,
                    extra - elapsed3,
                    btwn + extra * 2 - elapsed3,
                    btwn * 2 + extra * 3 - elapsed3,
                    rd4 - elapsed3,
                    rd5 + extra - elapsed3
                });

        memFactor = ADJ_MEM_FACTOR_CRITICAL;
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);
        extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        mService.mAppProfiler = mock(AppProfiler.class);
        final long elapsed4 = elapsed * 3;
        final long now4 = now + elapsed4;
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(
                ADJ_MEM_FACTOR_LOW, memFactor, "test", now4);
        verifyDelays(
                now4,
                new long[] {
                    rd0 - elapsed4,
                    extra - elapsed4,
                    btwn + extra * 2 - elapsed4,
                    btwn * 2 + extra * 3 - elapsed4,
                    btwn * 3 + extra * 4 - elapsed4,
                    btwn * 4 + extra * 5 - elapsed4
                });

        memFactor = ADJ_MEM_FACTOR_MODERATE;
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);
        extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        final long elapsed5 = elapsed * 4;
        final long now5 = now + elapsed5;
        mActiveServices.rescheduleServiceRestartOnMemoryPressureIfNeededLocked(
                ADJ_MEM_FACTOR_CRITICAL, memFactor, "test", now5);
        verifyDelays(
                now5,
                new long[] {
                    rd0 - elapsed5,
                    extra - elapsed5,
                    btwn + extra * 2 - elapsed5,
                    btwn * 2 + extra * 3 - elapsed5,
                    rd4 - elapsed5,
                    rd5 + extra - elapsed5
                });
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void rescheduleServiceRestartsOnOtherChanges() {
        prepareTestRescheduleServiceRestarts();
        final long now = SystemClock.uptimeMillis();
        final long btwn = mService.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN;
        final long rd0 = 1000;
        final long rd1 = 2000;
        final long rd2 = btwn * 10;
        final long rd3 = 5000;
        final long rd4 = btwn * 11 + 5000;
        final long rd5 = 3000;
        int memFactor = ADJ_MEM_FACTOR_CRITICAL;
        long extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);

        fillInRestartingServices(now, new long[] {rd0, rd1, rd2, rd3, rd4, rd5});
        setNextRestarts(
                now,
                new long[] {
                    extra,
                    btwn + extra * 2,
                    btwn * 2 + extra * 3,
                    btwn * 3 + extra * 4,
                    btwn * 4 + extra * 5,
                    btwn * 5 + extra * 6
                });
        mActiveServices.mRestartingServices.remove(1);
        mActiveServices.rescheduleServiceRestartIfPossibleLocked(extra, btwn, "test", now);
        verifyDelays(
                now,
                new long[] {
                    extra,
                    rd2,
                    rd2 + btwn + extra,
                    rd2 + (btwn + extra) * 2,
                    rd2 + (btwn + extra) * 3
                });
        mActiveServices.mRestartingServices.remove(0);
        mActiveServices.rescheduleServiceRestartIfPossibleLocked(extra, btwn, "test", now);
        verifyDelays(now, new long[] {extra, rd2, rd2 + btwn + extra, rd2 + (btwn + extra) * 2});
        mActiveServices.mRestartingServices.remove(1);
        mActiveServices.rescheduleServiceRestartIfPossibleLocked(extra, btwn, "test", now);
        verifyDelays(now, new long[] {extra, btwn + extra * 2, rd4});

        fillInRestartingServices(now, new long[] {rd0, rd1, rd2, rd3, rd4, rd5});
        setNextRestarts(
                now,
                new long[] {
                    extra,
                    btwn + extra * 2,
                    btwn * 2 + extra * 3,
                    btwn * 3 + extra * 4,
                    btwn * 4 + extra * 5,
                    btwn * 5 + extra * 6
                });
        mActiveServices.mRestartingServices.remove(1);
        mActiveServices.rescheduleServiceRestartIfPossibleLocked(extra, btwn, "test", now);
        memFactor = ADJ_MEM_FACTOR_LOW;
        extra = mService.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        when(mService.mAppProfiler.getLastMemoryLevelLocked()).thenReturn(memFactor);
        mActiveServices.rescheduleServiceRestartIfPossibleLocked(extra, btwn, "test", now);
        verifyDelays(
                now,
                new long[] {
                    extra, btwn + extra * 2, rd2, rd2 + btwn + extra, rd2 + (btwn + extra) * 2
                });
    }

    @Test
    public void getProcessNameForService_regularService() {
        // Regular service
        final ServiceInfo regularService = createServiceInfo(PROCESS_NAME_1, 0);
        String processName =
                ActiveServices.getProcessNameForService(
                        regularService, null, null, null, false, false, false);
        assertThat(processName).isEqualTo(PROCESS_NAME_1);
    }

    @Test
    public void getProcessNameForService_isolatedService() {
        // Isolated service
        final ServiceInfo isolatedService =
                createServiceInfo(PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        final ComponentName component = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String processName =
                ActiveServices.getProcessNameForService(
                        isolatedService, component, null, null, false, false, false);
        assertThat(processName).isEqualTo(PROCESS_NAME_1 + ":" + SERVICE_NAME);
    }

    @Test
    public void getProcessNameForService_isolatedServiceInPackagePrivateProcess() {
        // Isolated Service in package private process.
        final ServiceInfo isolatedService =
                createServiceInfo(
                        TRUSTED_ISOLATED_PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        final ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String processName =
                ActiveServices.getProcessNameForService(
                        isolatedService, componentName, null, null, false, false, false);
        assertThat(processName).isEqualTo(TRUSTED_ISOLATED_PROCESS_NAME_1 + ":" + SERVICE_NAME);
    }

    @Test
    public void
            getProcessNameForService_isolatedServiceInPackagePrivateSharedProcess_mainProcess() {
        // Isolated service in package-private shared process (main process)
        final ServiceInfo isolatedPackageSharedService =
                createServiceInfo(PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        final ComponentName componentName1 = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String packageSharedIsolatedProcessName =
                ActiveServices.getProcessNameForService(
                        isolatedPackageSharedService,
                        componentName1,
                        null,
                        null,
                        false,
                        false,
                        true);
        assertThat(packageSharedIsolatedProcessName).isEqualTo(PROCESS_NAME_1 + ":" + SERVICE_NAME);
    }

    @Test
    public void getProcessNameForService_isolatedServiceInPackagePrivateSharedProcess() {
        // Isolated service in package-private shared process
        final ServiceInfo isolatedPackageSharedService =
                createServiceInfo(
                        TRUSTED_ISOLATED_PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        isolatedPackageSharedService.applicationInfo.processName = PACKAGE_NAME_1;
        final ComponentName componentName1 = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String packageSharedIsolatedProcessName =
                ActiveServices.getProcessNameForService(
                        isolatedPackageSharedService,
                        componentName1,
                        null,
                        null,
                        false,
                        false,
                        true);
        assertThat(packageSharedIsolatedProcessName).isEqualTo(TRUSTED_ISOLATED_PROCESS_NAME_1);
    }

    @Test
    public void
            getProcessNameForService_isolatedServiceInPackagePrivateSharedProcess_bindAnother() {
        // Isolated service in package-private shared process
        final ServiceInfo isolatedPackageSharedService1 =
                createServiceInfo(
                        TRUSTED_ISOLATED_PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        isolatedPackageSharedService1.applicationInfo.processName = PACKAGE_NAME_1;
        final ComponentName componentName1 = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);

        // Bind another one in the same isolated process
        final ServiceInfo isolatedPackageSharedService2 =
                new ServiceInfo(isolatedPackageSharedService1);
        String packageSharedIsolatedProcessName =
                ActiveServices.getProcessNameForService(
                        isolatedPackageSharedService2,
                        componentName1,
                        null,
                        null,
                        false,
                        false,
                        true);
        assertThat(packageSharedIsolatedProcessName).isEqualTo(TRUSTED_ISOLATED_PROCESS_NAME_1);
    }

    @Test
    public void
            getProcessNameForService_isolatedServiceInPackagePrivateSharedProcess_bindAnotherApp() {
        // Isolated service in package-private shared process
        final ServiceInfo isolatedPackageSharedService1 =
                createServiceInfo(
                        TRUSTED_ISOLATED_PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        isolatedPackageSharedService1.applicationInfo.processName = PACKAGE_NAME_1;
        final ComponentName componentName1 = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);

        // Simulate another app trying to do the bind.
        final ServiceInfo isolatedPackageSharedService2 =
                new ServiceInfo(isolatedPackageSharedService1);
        String packageSharedIsolatedProcessName =
                ActiveServices.getProcessNameForService(
                        isolatedPackageSharedService2,
                        componentName1,
                        PACKAGE_NAME_2,
                        null,
                        false,
                        false,
                        true);
        assertThat(packageSharedIsolatedProcessName).isEqualTo(TRUSTED_ISOLATED_PROCESS_NAME_1);
    }

    @Test
    public void
            getProcessNameForServiceIsolatedServiceInPackagePrivateSharedProcessAnotherAppOwner() {
        // Isolated service in package-private shared process
        final ServiceInfo isolatedPackageSharedService1 =
                createServiceInfo(
                        TRUSTED_ISOLATED_PROCESS_NAME_1, ServiceInfo.FLAG_ISOLATED_PROCESS);
        isolatedPackageSharedService1.applicationInfo.processName = PACKAGE_NAME_1;

        // Simulate another app owning the service
        final ServiceInfo isolatedOtherPackageSharedService =
                new ServiceInfo(isolatedPackageSharedService1);
        final ComponentName componentName2 = new ComponentName(PACKAGE_NAME_2, SERVICE_NAME);
        isolatedOtherPackageSharedService.processName = ISOLATED_PROCESS_NAME_2;
        isolatedPackageSharedService1.applicationInfo.processName = PACKAGE_NAME_2;
        String packageSharedIsolatedProcessName =
                ActiveServices.getProcessNameForService(
                        isolatedOtherPackageSharedService,
                        componentName2,
                        PACKAGE_NAME_1,
                        null,
                        false,
                        false,
                        true);
        assertThat(packageSharedIsolatedProcessName).isEqualTo(ISOLATED_PROCESS_NAME_2);
    }

    @Test
    public void getProcessNameForService_isolatedServiceInSharedIsolatedProcess() {
        // Isolated service in shared isolated process
        final ServiceInfo isolatedServiceShared1 = new ServiceInfo();
        isolatedServiceShared1.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        final String sharedIsolatedProcessName1 =
                ActiveServices.getProcessNameForService(
                        isolatedServiceShared1,
                        null,
                        PACKAGE_NAME_1,
                        ISOLATED_PROCESS_INSTANCE_NAME,
                        false,
                        true,
                        false);
        assertThat(sharedIsolatedProcessName1).isEqualTo(SHARED_ISOLATED_PROCESS_NAME);
    }

    @Test
    public void getProcessNameForService_isolatedServiceInSharedIsolatedProcess_bindAnother() {
        // Isolated service in shared isolated process
        final ServiceInfo isolatedServiceShared1 = new ServiceInfo();
        isolatedServiceShared1.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        final String instanceName = ISOLATED_PROCESS_INSTANCE_NAME;
        final String callingPackage = PACKAGE_NAME_1;
        final String sharedIsolatedProcessName1 =
                ActiveServices.getProcessNameForService(
                        isolatedServiceShared1,
                        null,
                        callingPackage,
                        instanceName,
                        false,
                        true,
                        false);

        // Bind another one in the same isolated process
        final ServiceInfo isolatedServiceShared2 = new ServiceInfo(isolatedServiceShared1);
        final String sharedIsolatedProcessName2 =
                ActiveServices.getProcessNameForService(
                        isolatedServiceShared2,
                        null,
                        callingPackage,
                        instanceName,
                        false,
                        true,
                        false);
        assertThat(sharedIsolatedProcessName2).isEqualTo(sharedIsolatedProcessName1);
    }

    @Test
    public void getProcessNameForService_isolatedServiceInSharedIsolatedProcess_bindAnotherApp() {
        // Isolated service in shared isolated process
        final ServiceInfo isolatedServiceShared1 = new ServiceInfo();
        isolatedServiceShared1.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        final String instanceName = ISOLATED_PROCESS_INSTANCE_NAME;
        final String sharedIsolatedProcessName1 =
                ActiveServices.getProcessNameForService(
                        isolatedServiceShared1,
                        null,
                        PACKAGE_NAME_1,
                        instanceName,
                        false,
                        true,
                        false);

        // Simulate another app trying to do the bind
        final ServiceInfo isolatedServiceShared2 = new ServiceInfo(isolatedServiceShared1);
        final String sharedIsolatedProcessName2 =
                ActiveServices.getProcessNameForService(
                        isolatedServiceShared2,
                        null,
                        PACKAGE_NAME_2,
                        instanceName,
                        false,
                        true,
                        false);
        assertThat(sharedIsolatedProcessName2).isNotEqualTo(sharedIsolatedProcessName1);
    }

    @Test
    @EnableFlags(
        com.android.server.am.Flags.FLAG_PREPEND_CLIENT_PACKAGE_TO_EXTERNAL_SERVICE_PROCESS_NAME)
    public void getProcessNameForService_externalService_prependClientPackage_enabled() {
        // External service
        final ServiceInfo externalService =
                createServiceInfo(
                        PROCESS_NAME_1,
                        ServiceInfo.FLAG_EXTERNAL_SERVICE | ServiceInfo.FLAG_ISOLATED_PROCESS);
        final ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String processName =
                ActiveServices.getProcessNameForService(
                        externalService,
                        componentName,
                        PACKAGE_NAME_2,
                        null,
                        false,
                        false,
                        false);
        assertThat(processName).isEqualTo(
                PACKAGE_NAME_2 + ":" + PROCESS_NAME_1 + ":" + SERVICE_NAME);
    }

    @Test
    @DisableFlags(
        com.android.server.am.Flags.FLAG_PREPEND_CLIENT_PACKAGE_TO_EXTERNAL_SERVICE_PROCESS_NAME)
    public void getProcessNameForService_externalService_prependClientPackage_disabled() {
        // External service
        final ServiceInfo externalService =
                createServiceInfo(
                        PROCESS_NAME_1,
                        ServiceInfo.FLAG_EXTERNAL_SERVICE | ServiceInfo.FLAG_ISOLATED_PROCESS);
        final ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String processName =
                ActiveServices.getProcessNameForService(
                        externalService,
                        componentName,
                        PACKAGE_NAME_2,
                        null,
                        false,
                        false,
                        false);
        assertThat(processName).isEqualTo(PROCESS_NAME_1 + ":" + SERVICE_NAME);
    }

    @Test
    @EnableFlags(
        com.android.server.am.Flags.FLAG_PREPEND_CLIENT_PACKAGE_TO_EXTERNAL_SERVICE_PROCESS_NAME)
    public void getProcessNameForService_regularService_prependClientPackage_enabled() {
        // Regular service
        final ServiceInfo regularService = createServiceInfo(PROCESS_NAME_1, 0);
        final ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        String processName =
                ActiveServices.getProcessNameForService(
                        regularService,
                        componentName,
                        PACKAGE_NAME_2,
                        null,
                        false,
                        false,
                        false);
        assertThat(processName).isEqualTo(PROCESS_NAME_1);
    }

    @Test
    public void bringUpServiceLocked_pcc() throws Exception {
        prepareTestRescheduleServiceRestarts();
        mService.mPackageManagerInt = mock(PackageManagerInternal.class);
        mService.mUsageStatsService = mock(UsageStatsManagerInternal.class);

        setFieldValue(
                ActivityManagerService.class,
                mService,
                "mUserController",
                mock(UserController.class));
        setFieldValue(
                ActivityManagerService.class, mService, "mProcessList", mock(ProcessList.class));
        setFieldValue(ActiveServices.class, mActiveServices, "mPendingServices", new ArrayList<>());

        final ServiceRecord r = createPccServiceRecord();
        final ProcessRecord proc = createPccProcessRecord(mService);

        // Simulate no existing process for this ServiceRecord
        when(mService.getProcessRecordLocked(anyString(), anyInt())).thenReturn(null);

        when(mService.mUserController.hasStartedUserState(anyInt())).thenReturn(true);
        when(mService.mProcessList.getAppStartInfoTracker())
                .thenReturn(mock(AppStartInfoTracker.class));
        when(mService.startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        any(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean()))
                .thenReturn(proc);

        doCallRealMethod()
                .when(mActiveServices)
                .bringUpServiceLocked(
                        any(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean(),
                        anyBoolean(),
                        anyBoolean(),
                        anyBoolean(),
                        anyInt());

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ false,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        verify(mService).getProcessRecordLocked(r.processName, r.appInfo.pccUid);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        eq(r.processName),
                        eq(r.appInfo),
                        eq(true),
                        anyInt(),
                        hostingRecord.capture(),
                        eq(Process.ZYGOTE_POLICY_FLAG_EMPTY),
                        eq(false),
                        eq(false));
        assertThat(hostingRecord.getValue().isPcc()).isTrue();
    }

    @Test
    public void testBringUpServiceLocked_startedService() throws Exception {
        prepareTestRescheduleServiceRestarts();
        setupBringUpServiceLocked();

        final ServiceRecord r = createServiceRecord();
        when(r.isStartRequested()).thenReturn(true);
        r.pendingStarts.add(
                new ServiceRecord.StartItem(r, false, 1, null, null, 0, 0, null, null, 0));

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ false,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        hostingRecord.capture(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean());
        assertThat(hostingRecord.getValue().getType())
                .isEqualTo(HostingRecord.HOSTING_TYPE_STARTED_SERVICE);
    }

    @Test
    public void testBringUpServiceLocked_boundService() throws Exception {
        prepareTestRescheduleServiceRestarts();
        setupBringUpServiceLocked();

        final ServiceRecord r = createServiceRecord();
        when(r.isStartRequested()).thenReturn(false);

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ false,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        hostingRecord.capture(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean());
        assertThat(hostingRecord.getValue().getType())
                .isEqualTo(HostingRecord.HOSTING_TYPE_BOUND_SERVICE);
    }

    @Test
    public void testBringUpServiceLocked_reusedStartedService() throws Exception {
        prepareTestRescheduleServiceRestarts();
        setupBringUpServiceLocked();

        final ServiceRecord r = createServiceRecord();
        when(r.isStartRequested()).thenReturn(true);

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ false,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        hostingRecord.capture(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean());
        assertThat(hostingRecord.getValue().getType())
                .isEqualTo(HostingRecord.HOSTING_TYPE_BOUND_SERVICE);
    }

    private ServiceRecord setupServiceRecordForRestart() {
        mService.mConstants.SERVICE_RESTART_DURATION_JITTER = TEST_SERVICE_RESTART_DURATION_JITTER;
        mService.mConstants.SERVICE_RESTART_DURATION = TEST_SERVICE_RESTART_DURATION;
        mService.mConstants.SERVICE_RESTART_DURATION_FACTOR = 4;

        mService.mAtmInternal = mock(com.android.server.wm.ActivityTaskManagerInternal.class);
        when(mService.mAtmInternal.isShuttingDown()).thenReturn(false);

        final ServiceRecord r = createServiceRecord();

        when(r.isStartRequested()).thenReturn(true);
        when(r.canStopIfKilled(anyBoolean())).thenReturn(false);
        r.restartCount = 0;
        r.restartDelay = 0;

        mActiveServices.mRandom = mock(java.util.Random.class);

        SparseArray<ActiveServices.ServiceMap> mServiceMap = new SparseArray<>();

        setMockHandlerOnAms();

        ActiveServices.ServiceMap smap =
                mActiveServices.new ServiceMap(mService.mHandler.getLooper(), r.userId);
        smap.mServicesByInstanceName.put(r.instanceName, r);
        mServiceMap.put(r.userId, smap);
        setFieldValue(ActiveServices.class, mActiveServices, "mServiceMap", mServiceMap);

        ProcessStatsService processStats = mock(ProcessStatsService.class);
        setFieldValue(ProcessStatsService.class, processStats, "mLock", new Object());
        setFieldValue(ActivityManagerService.class, mService, "mProcessStats", processStats);

        return r;
    }

    // We suppress DirectInvocationOnMock because scheduleServiceRestartLocked is explicitly
    // configured to call the real method via doCallRealMethod() in the test setup.
    @SuppressWarnings({"GuardedBy", "DirectInvocationOnMock"})
    @Test
    @EnableFlags(FLAG_RANDOMIZE_AM_RESTART_DELAY)
    public void testScheduleServiceRestart_randomizeDelay_minOffset() throws Exception {
        prepareTestRescheduleServiceRestarts();
        final ServiceRecord r = setupServiceRecordForRestart();

        // Test minimum offset: nextInt returns 0
        when(mActiveServices.mRandom.nextInt(anyInt())).thenReturn(0);
        mActiveServices.scheduleServiceRestartLocked(r, false);

        // actualDelay = restartDelay (1000) + 0 = 1000
        assertThat(r.restartDelay).isEqualTo(TEST_SERVICE_RESTART_DURATION);
    }

    // We suppress DirectInvocationOnMock because scheduleServiceRestartLocked is explicitly
    // configured to call the real method via doCallRealMethod() in the test setup.
    @SuppressWarnings({"GuardedBy", "DirectInvocationOnMock"})
    @Test
    @EnableFlags(FLAG_RANDOMIZE_AM_RESTART_DELAY)
    public void testScheduleServiceRestart_randomizeDelay_maxOffset() throws Exception {
        prepareTestRescheduleServiceRestarts();
        final ServiceRecord r = setupServiceRecordForRestart();

        // Test maximum offset: nextInt returns jitter (10000)
        when(mActiveServices.mRandom.nextInt(anyInt()))
                .thenReturn(TEST_SERVICE_RESTART_DURATION_JITTER);
        mActiveServices.scheduleServiceRestartLocked(r, false);

        // actualDelay = restartDelay (1000) + 10000 = 11000
        assertThat(r.restartDelay).isEqualTo(TEST_SERVICE_RESTART_DURATION
                + TEST_SERVICE_RESTART_DURATION_JITTER);
    }

    @Test
    public void testBringUpServiceLocked_restartedService() throws Exception {
        prepareTestRescheduleServiceRestarts();
        setupBringUpServiceLocked();

        final ServiceRecord r = createServiceRecord();
        when(r.isStartRequested()).thenReturn(true);

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ true,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        hostingRecord.capture(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean());
        assertThat(hostingRecord.getValue().getType())
                .isEqualTo(HostingRecord.HOSTING_TYPE_STARTED_SERVICE);
    }

    private void setupBringUpServiceLocked() {
        mService.mPackageManagerInt = mock(PackageManagerInternal.class);
        mService.mUsageStatsService = mock(UsageStatsManagerInternal.class);
        setFieldValue(
                ActivityManagerService.class,
                mService,
                "mUserController",
                mock(UserController.class));
        setFieldValue(
                ActivityManagerService.class, mService, "mProcessList", mock(ProcessList.class));
        setFieldValue(ActiveServices.class, mActiveServices, "mPendingServices", new ArrayList<>());

        when(mService.mUserController.hasStartedUserState(anyInt())).thenReturn(true);
        when(mService.mProcessList.getAppStartInfoTracker())
                .thenReturn(mock(AppStartInfoTracker.class));
        when(mService.startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        any(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean()))
                .thenReturn(mock(ProcessRecord.class));
        when(mService.getProcessRecordLocked(anyString(), anyInt())).thenReturn(null);

        try {
            doCallRealMethod()
                    .when(mActiveServices)
                    .bringUpServiceLocked(
                            any(),
                            anyInt(),
                            anyBoolean(),
                            anyBoolean(),
                            anyBoolean(),
                            anyBoolean(),
                            anyBoolean(),
                            anyInt());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void attachApplicationLocked_pcc() throws Exception {
        prepareTestRescheduleServiceRestarts();
        mService.mProcessStateController = mock(ProcessStateController.class);
        mService.mAppProfiler = mock(AppProfiler.class);
        mService.mActivityTaskManager = mock(ActivityTaskManagerService.class);
        mService.mPackageManagerInt = mock(PackageManagerInternal.class);
        mService.mProcessStateController = mock(ProcessStateController.class);

        setFieldValue(ActiveServices.class, mActiveServices, "mAm", mService);

        final ServiceRecord r = createPccServiceRecord();
        final ProcessRecord proc = createPccProcessRecord(mService);

        // Make sure we call the real attachApplicationLocked, and mock out the stuff it calls
        doCallRealMethod().when(mActiveServices).attachApplicationLocked(any(), anyString());
        when(mService.mProcessStateController.startServiceBatchSession(anyInt())).thenReturn(null);
        when(mService.mProcessStateController.getOomConstants()).thenReturn(null);
        doNothing()
                .when(mActiveServices)
                .realStartServiceLocked(
                        any(ServiceRecord.class),
                        any(ProcessRecord.class),
                        any(IApplicationThread.class),
                        anyInt(),
                        any(UidRecord.class),
                        anyBoolean(),
                        anyBoolean(),
                        anyInt());
        when(r.isNeededLocked(anyBoolean(), anyBoolean())).thenReturn(true);

        setFieldValue(ActiveServices.class, mActiveServices, "mPendingServices", new ArrayList<>());
        mActiveServices.mPendingServices.add(r);

        mActiveServices.attachApplicationLocked(proc, r.processName);

        assertThat(mActiveServices.mPendingServices).isEmpty();
    }

    @Test
    public void testPostNotification_usesPccUid() {
        setMockHandlerOnAms();
        mContext = mock(Context.class);
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);
        setFieldValue(ActivityManagerService.class, mService, "mContext", mContext);

        List<ForegroundServiceStateListener> fsslList = new ArrayList<>();
        ForegroundServiceStateListener listener = mock(ForegroundServiceStateListener.class);
        fsslList.add(listener);
        setFieldValue(
                ActivityManagerService.class,
                mService,
                "mForegroundServiceStateListeners",
                fsslList);

        NotificationManagerInternal nmi = mock(NotificationManagerInternal.class);
        NotificationChannel nc = mock(NotificationChannel.class);
        when(nmi.getNotificationChannel(
                        eq(PACKAGE_NAME_PCC),
                        eq(TEST_UID_PCC),
                        eq("testPostNotification_usesPccUid")))
                .thenReturn(nc);
        when(nmi.areNotificationsEnabledForPackage(eq(PACKAGE_NAME_PCC), eq(TEST_UID_PCC)))
                .thenReturn(true);
        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, nmi);

        try {
            final ServiceRecord r = createPccServiceRecord();
            when(r.isForeground()).thenReturn(true);
            Notification notification = mock(Notification.class);
            when(notification.getSmallIcon()).thenReturn(mock(Icon.class));
            when(notification.getChannelId()).thenReturn("testPostNotification_usesPccUid");
            r.foregroundNoti = notification;
            r.foregroundId = 42;

            final ProcessRecord pr = mock(ProcessRecord.class);
            when(pr.getPid()).thenReturn(1234);
            when(r.getHostProcess()).thenReturn(pr);

            // Allow calling real postNotification
            doCallRealMethod().when(r).postNotification(anyBoolean());

            r.postNotification(true);

            // Verify enqueueNotification is called with the PCC UID (30001)
            verify(nmi)
                    .enqueueNotification(
                            eq(PACKAGE_NAME_PCC),
                            eq(PACKAGE_NAME_PCC),
                            eq(TEST_UID_PCC),
                            eq(1234),
                            any(),
                            eq(42),
                            eq(r.foregroundNoti),
                            eq(TEST_USERID),
                            anyBoolean());

            // Verify listener is called with PCC UID
            verify(listener)
                    .onForegroundServiceNotificationUpdated(
                            eq(PACKAGE_NAME_PCC), eq(TEST_UID_PCC), eq(42), eq(false));

        } finally {
            LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        }
    }

    @Test
    public void testPostNotification_missingSmallIcon_setsBalDeniedOnPendingIntent()
            throws Exception {
        setMockHandlerOnAms();
        mContext = mock(Context.class);
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);
        setFieldValue(ActivityManagerService.class, mService, "mContext", mContext);
        ActivityManagerInternal ami = mock(ActivityManagerInternal.class);
        setFieldValue(ActivityManagerService.class, mService, "mInternal", ami);
        when(mContext.getPackageName()).thenReturn("android");
        when(mContext.createPackageContextAsUser(anyString(), anyInt(), any(UserHandle.class)))
                .thenReturn(mContext);
        when(mContext.getPackageManager()).thenReturn(mock(PackageManager.class));
        when(mContext.getResources()).thenReturn(mock(Resources.class));
        ApplicationInfo testAppInfo = new ApplicationInfo();
        testAppInfo.targetSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        testAppInfo.icon = 12345;
        testAppInfo.packageName = PACKAGE_NAME_PCC;
        testAppInfo.uid = TEST_UID_PCC;
        testAppInfo.pccUid = TEST_UID_PCC;
        when(mContext.getApplicationInfo()).thenReturn(testAppInfo);
        when(mContext.getColor(anyInt())).thenReturn(0);
        when(mContext.getString(anyInt(), any())).thenReturn("Test App");

        PendingIntent mockPendingIntent = mock(PendingIntent.class);
        when(ami.getPendingIntentActivityAsApp(
                        anyInt(),
                        any(Intent.class),
                        anyInt(),
                        any(),
                        eq(PACKAGE_NAME_PCC),
                        eq(TEST_UID_PCC)))
                .thenReturn(mockPendingIntent);

        NotificationManagerInternal nmi = mock(NotificationManagerInternal.class);
        NotificationChannel nc = mock(NotificationChannel.class);
        when(nmi.getNotificationChannel(
                        eq(PACKAGE_NAME_PCC),
                        eq(TEST_UID_PCC),
                        eq(TEST_CHANNEL_ID)))
                .thenReturn(nc);
        when(nmi.areNotificationsEnabledForPackage(eq(PACKAGE_NAME_PCC), eq(TEST_UID_PCC)))
                .thenReturn(true);
        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, nmi);

        try {
            final ServiceRecord r = createPccServiceRecord();
            r.appInfo = testAppInfo;
            r.serviceInfo.applicationInfo = testAppInfo;
            when(r.isForeground()).thenReturn(true);
            Notification notification = mock(Notification.class);
            when(notification.getSmallIcon()).thenReturn(null);
            when(notification.getChannelId()).thenReturn(TEST_CHANNEL_ID);
            r.foregroundNoti = notification;
            r.foregroundId = 42;

            final ProcessRecord pr = mock(ProcessRecord.class);
            when(pr.getPid()).thenReturn(1234);
            when(r.getHostProcess()).thenReturn(pr);

            doCallRealMethod().when(r).postNotification(anyBoolean());

            r.postNotification(true);

            ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
            ArgumentCaptor<Integer> flagsCaptor = ArgumentCaptor.forClass(Integer.class);
            ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);
            verify(ami).getPendingIntentActivityAsApp(
                    eq(0),
                    intentCaptor.capture(),
                    flagsCaptor.capture(),
                    optionsCaptor.capture(),
                    eq(PACKAGE_NAME_PCC),
                    eq(TEST_UID_PCC));

            Intent capturedIntent = intentCaptor.getValue();
            assertThat(capturedIntent).isNotNull();
            assertThat(capturedIntent.getAction())
                    .isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            assertThat(capturedIntent.getData())
                    .isEqualTo(Uri.fromParts("package", PACKAGE_NAME_PCC, null));

            assertThat(flagsCaptor.getValue())
                    .isEqualTo(PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Bundle capturedOptions = optionsCaptor.getValue();
            assertThat(capturedOptions).isNotNull();
            ActivityOptions options = ActivityOptions.fromBundle(capturedOptions);
            assertThat(options.getPendingIntentCreatorBackgroundActivityStartMode())
                    .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_DENIED);
        } finally {
            LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        }
    }

    @Test
    public void testCancelNotification_usesPccUid() {
        setMockHandlerOnAms();
        List<ForegroundServiceStateListener> fsslList = new ArrayList<>();
        ForegroundServiceStateListener listener = mock(ForegroundServiceStateListener.class);
        fsslList.add(listener);
        setFieldValue(
                ActivityManagerService.class,
                mService,
                "mForegroundServiceStateListeners",
                fsslList);

        NotificationManagerInternal nmi = mock(NotificationManagerInternal.class);
        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, nmi);

        try {
            final ServiceRecord r = createPccServiceRecord();
            r.foregroundId = 42;

            final ProcessRecord pr = mock(ProcessRecord.class);
            when(pr.getPid()).thenReturn(1234);
            when(r.getHostProcess()).thenReturn(pr);

            doCallRealMethod().when(r).cancelNotification();

            r.cancelNotification();

            // Verify cancelNotification is called with the PCC UID (30001)
            verify(nmi)
                    .cancelNotification(
                            eq(PACKAGE_NAME_PCC),
                            eq(PACKAGE_NAME_PCC),
                            eq(TEST_UID_PCC),
                            eq(1234),
                            any(),
                            eq(42),
                            eq(TEST_USERID));

            // Verify listener is called with PCC UID
            verify(listener)
                    .onForegroundServiceNotificationUpdated(
                            eq(PACKAGE_NAME_PCC), eq(TEST_UID_PCC), eq(42), eq(true));

        } finally {
            LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        }
    }

    private void setMockHandlerOnAms() {
        ActivityManagerService.MainHandler mockHandler =
                mock(ActivityManagerService.MainHandler.class);
        when(mockHandler.post(any(Runnable.class)))
                .thenAnswer(
                        invocation -> {
                            ((Runnable) invocation.getArgument(0)).run();
                            return true;
                        });
        when(mockHandler.getLooper()).thenReturn(Looper.getMainLooper());

        setFieldValue(ActivityManagerService.class, mService, "mHandler", mockHandler);
    }

    @SuppressWarnings("GuardedBy")
    private void prepareTestRescheduleServiceRestarts() {
        mService.mConstants = mock(ActivityManagerConstants.class);
        mService.mConstants.mEnableExtraServiceRestartDelayOnMemPressure = true;
        mService.mConstants.mExtraServiceRestartDelayOnMemPressure =
                DEFAULT_EXTRA_SERVICE_RESTART_DELAY_ON_MEM_PRESSURE;
        mService.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN =
                DEFAULT_SERVICE_MIN_RESTART_TIME_BETWEEN;
        AppProfiler profiler = mock(AppProfiler.class);
        setFieldValue(ActivityManagerService.class, mService, "mAppProfiler", profiler);
        when(profiler.getLastMemoryLevelLocked()).thenReturn(ADJ_MEM_FACTOR_NORMAL);
        ProcessStatsService processStats = mock(ProcessStatsService.class);
        setFieldValue(ProcessStatsService.class, processStats, "mLock", new Object());
        setFieldValue(ActivityManagerService.class, mService, "mProcessStats", processStats);
        ProcessList processList = mock(ProcessList.class);
        when(processList.getNumForegroundServices()).thenReturn(new Pair<>(0, 0));
        setFieldValue(ActivityManagerService.class, mService, "mProcessList", processList);
        mActiveServices = mock(ActiveServices.class);
        setFieldValue(ActiveServices.class, mActiveServices, "mAm", mService);
        setFieldValue(
                ActiveServices.class, mActiveServices, "mRestartingServices", new ArrayList<>());
        setFieldValue(
                ActiveServices.class, mActiveServices, "mPendingServices", new ArrayList<>());
        setFieldValue(
                ActiveServices.class, mActiveServices, "mDestroyingServices", new ArrayList<>());
        setFieldValue(
                ActiveServices.class, mActiveServices, "mPendingBringups", new ArrayMap<>());
        setFieldValue(
                ActiveServices.class,
                mActiveServices,
                "mRestartBackoffDisabledPackages",
                new ArraySet<>());
        doNothing()
                .when(mActiveServices)
                .performScheduleRestartLocked(
                        any(ServiceRecord.class), any(String.class), any(String.class), anyLong());
        doCallRealMethod()
                .when(mActiveServices)
                .rescheduleServiceRestartOnMemoryPressureIfNeededLocked(
                        anyBoolean(), anyBoolean(), anyLong());
        doCallRealMethod()
                .when(mActiveServices)
                .rescheduleServiceRestartOnMemoryPressureIfNeededLocked(
                        anyInt(), anyInt(), any(String.class), anyLong());
        doCallRealMethod()
                .when(mActiveServices)
                .rescheduleServiceRestartIfPossibleLocked(
                        anyLong(), anyLong(), any(String.class), anyLong());
        doCallRealMethod()
                .when(mActiveServices)
                .isServiceRestartBackoffEnabledLocked(anyString());
        doCallRealMethod()
                .when(mActiveServices)
                .scheduleServiceRestartLocked(any(), anyBoolean());
        doCallRealMethod()
                .when(mActiveServices)
                .performRescheduleServiceRestartOnMemoryPressureLocked(
                        anyLong(), anyLong(), any(String.class), anyLong());
        doCallRealMethod().when(mActiveServices).getExtraRestartTimeInBetweenLocked();
        doCallRealMethod()
                .when(mActiveServices)
                .isServiceRestartBackoffEnabledLocked(any(String.class));
    }

    /**
     * Sets the value of a field in an object using reflection. This is useful for setting private
     * or final fields in tests.
     *
     * @param clazz The class of the object.
     * @param obj The object whose field to set.
     * @param fieldName The name of the field to set.
     * @param val The new value for the field.
     * @param <T> The type of the field value.
     * @throws RuntimeException if the field does not exist or cannot be accessed.
     */
    private static <T> void setFieldValue(Class<?> clazz, Object obj, String fieldName, T val) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            // Remove the 'final' modifier to allow re-assignment.
            Field mfield = Field.class.getDeclaredField("accessFlags");
            mfield.setAccessible(true);
            mfield.setInt(field, mfield.getInt(field) & ~(Modifier.FINAL | Modifier.PRIVATE));
            field.set(obj, val);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }

    private void fillInRestartingServices(long now, long[] delays) {
        mActiveServices.mRestartingServices.clear();
        for (int i = 0; i < delays.length; i++) {
            mActiveServices.mRestartingServices.add(
                    createRestartingService("testpackage" + i, now, delays[i]));
        }
    }

    private void setNextRestarts(long now, long[] nextRestartDelays) {
        for (int i = 0; i < nextRestartDelays.length; i++) {
            final ServiceRecord r = mActiveServices.mRestartingServices.get(i);
            r.restartDelay = nextRestartDelays[i];
            r.nextRestartTime = now + r.restartDelay;
        }
    }

    private ServiceRecord createRestartingService(String packageName, long now, long delay) {
        final ServiceRecord r = mock(ServiceRecord.class);
        r.appInfo = new ApplicationInfo();
        r.appInfo.flags = delay == 0 ? ApplicationInfo.FLAG_PERSISTENT : 0;
        final ServiceInfo si = new ServiceInfo();
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", packageName);
        si.applicationInfo = r.appInfo;
        r.nextRestartTime = r.mEarliestRestartTime = now + delay;
        r.mRestartSchedulingTime = now;
        r.restartDelay = delay;
        return r;
    }

    private void verifyDelays(long now, long[] delays) {
        for (int i = 0; i < delays.length; i++) {
            final ServiceRecord r = mActiveServices.mRestartingServices.get(i);
            assertWithMessage("Expected restart delay=" + delays[i]).that(r.restartDelay).isEqualTo(
                    Math.max(0, delays[i]));
            assertWithMessage("Expected next restart time=" + now + delays[i]).that(
                    r.nextRestartTime).isEqualTo(now + delays[i]);
        }
    }

    private ServiceInfo createServiceInfo(String processName, int flags) {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.processName = processName;
        serviceInfo.flags = flags;
        serviceInfo.applicationInfo = new ApplicationInfo();
        serviceInfo.applicationInfo.processName = processName;
        return serviceInfo;
    }

    private ProcessRecord createPccProcessRecord(ActivityManagerService ams) {
        final ProcessRecord proc = mock(ProcessRecord.class);

        proc.info = new ApplicationInfo();
        proc.info.uid = 20001;
        proc.info.pccUid = TEST_UID_PCC;
        proc.info.packageName = PACKAGE_NAME_PCC;
        setFieldValue(ProcessRecord.class, proc, "mService", ams);
        setFieldValue(ProcessRecordInternal.class, proc, "uid", TEST_UID_PCC);

        return proc;
    }

    private ServiceRecord createPccServiceRecord() {
        final ServiceRecord r = mock(ServiceRecord.class);
        r.appInfo = new ApplicationInfo();
        r.appInfo.uid = TEST_UID_PCC;
        r.appInfo.pccUid = TEST_UID_PCC;
        r.appInfo.packageName = PACKAGE_NAME_PCC;
        final ServiceInfo si = new ServiceInfo();
        si.applicationInfo = r.appInfo;
        si.flags = ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX;
        setFieldValue(ServiceRecord.class, r, "ams", mService);
        setFieldValue(ServiceRecord.class, r, "userId", TEST_USERID);
        setFieldValue(ServiceRecord.class, r, "packageName", PACKAGE_NAME_PCC);
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "processName", "test");
        setFieldValue(ServiceRecord.class, r, "intent", new Intent.FilterComparison(new Intent()));
        setFieldValue(
                ServiceRecordInternal.class, r, "instanceName", new ComponentName("pkg", "class"));
        return r;
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_hds_returnsIsolatedComputeApp() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_vqds_returnsIsolatedComputeApp() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(VisualQueryDetectionService.SERVICE_INTERFACE);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_sandboxService_returnsIsolatedComputeApp() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(OnDeviceSandboxedInferenceService.SERVICE_INTERFACE);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_wearableServiceNoRestriction_returnsICA() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(WearableSensingService.SERVICE_INTERFACE);
        when(mService.hasRestrictedAssociations(r.packageName)).thenReturn(false);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void
            testGenerateAdditionalSeInfoFromService_wearableServiceWithRestriction_returnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(WearableSensingService.SERVICE_INTERFACE);
        when(mService.hasRestrictedAssociations(r.packageName)).thenReturn(true);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_notIsolatedProcess_returnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = 0;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_PccService_ReturnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        ServiceRecord r = createPccServiceRecord();
        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_NormalService_ReturnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = 0;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent("com.foo.bar.MY_SERVICE");
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_NullIntentAction_ReturnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = 0;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        Intent intent = new Intent();
        String seInfo = activeServices.generateAdditionalSeInfoFromService(intent, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testGenerateAdditionalSeInfoFromService_NullIntent_ReturnsEmpty() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = 0;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        String seInfo = activeServices.generateAdditionalSeInfoFromService(null, r);
        assertThat(seInfo).isEmpty();
    }

    @Test
    public void testUpdateServiceAdditionalSeInfo_whenSeInfoIsNull_setsSeInfo() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        r.appInfo = new ApplicationInfo();
        r.appInfo.seInfo = null;

        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(intent, r);

        assertThat(r.appInfo.seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void testUpdateServiceAdditionalSeInfo_whenSeInfoIsEmpty_setsSeInfo() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        r.appInfo = new ApplicationInfo();
        r.appInfo.seInfo = "";

        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(intent, r);

        assertThat(r.appInfo.seInfo).isEqualTo(":isolatedComputeApp");
    }

    @Test
    public void testUpdateServiceAdditionalSeInfo_whenSeInfoAlreadyExists_appendsSeInfo() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        r.appInfo = new ApplicationInfo();
        r.appInfo.seInfo = "defaultSeInfo";

        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(intent, r);

        assertThat(r.appInfo.seInfo).isEqualTo("defaultSeInfo:isolatedComputeApp");
    }


    @Test
    public void
            testUpdateServiceAdditionalSeInfo_whenSeInfoAlreadyContainsAddition_doesNotAppend() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");
        r.appInfo = new ApplicationInfo();
        r.appInfo.seInfo = "defaultSeInfo:isolatedComputeApp";

        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(intent, r);

        assertThat(r.appInfo.seInfo).isEqualTo("defaultSeInfo:isolatedComputeApp");
    }

    /**
     * Verifies that updateServiceAdditionalSeInfo defensively creates a copy of the
     * ServiceRecord's ApplicationInfo before decorating its seInfo.
     */
    @Test
    public void testUpdateServiceAdditionalSeInfo_doesNotMutateSharedApplicationInfo() {
        ActiveServices activeServices = new ActiveServices(mService);
        final ServiceRecord r = mock(ServiceRecord.class);
        final ServiceInfo si = new ServiceInfo();
        si.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "packageName", "com.foo");

        // Simulate a shared ApplicationInfo instance across the package
        final ApplicationInfo originalAppInfo = new ApplicationInfo();
        originalAppInfo.seInfo = "defaultSeInfo";
        r.appInfo = originalAppInfo;
        si.applicationInfo = originalAppInfo;

        Intent intent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(intent, r);

        // 1. r.appInfo should be cloned and decorated with the additional seInfo
        assertThat(r.appInfo.seInfo).isEqualTo("defaultSeInfo:isolatedComputeApp");
        // 2. ServiceInfo.applicationInfo must point to the cloned ApplicationInfo
        assertThat(r.serviceInfo.applicationInfo).isSameInstanceAs(r.appInfo);
        // 3. The original shared ApplicationInfo instance must remain unchanged
        assertThat(originalAppInfo.seInfo).isEqualTo("defaultSeInfo");
        // 4. Ensure r.appInfo is a distinct cloned instance, not the original shared object
        assertThat(r.appInfo).isNotSameInstanceAs(originalAppInfo);
    }

    /**
     * Verifies that when package replacement updates ApplicationInfo for all services in a
     * package via {@link ActiveServices#updateServiceApplicationInfoLocked}, a subsequent call
     * to {@link ActiveServices#updateServiceAdditionalSeInfo} for an isolated service does not
     * pollute the shared ApplicationInfo instance of non-isolated services in the same package.
     */
    @Test
    public void testUpdateServiceApplicationInfoLocked_isolatedServiceDoesNotPolluteMainService() {
        ActiveServices activeServices = new ActiveServices(mService);

        // 1. Create a main (non-isolated) service record
        final ServiceRecord mainService = mock(ServiceRecord.class);
        final ServiceInfo mainSi = new ServiceInfo();
        mainSi.flags = 0;
        final ComponentName mainCn = new ComponentName(PACKAGE_NAME_1, "MainService");
        setFieldValue(ServiceRecord.class, mainService, "serviceInfo", mainSi);
        setFieldValue(ServiceRecord.class, mainService, "packageName", PACKAGE_NAME_1);
        setFieldValue(ServiceRecordInternal.class, mainService, "instanceName", mainCn);
        mainService.appInfo = new ApplicationInfo();
        mainService.appInfo.packageName = PACKAGE_NAME_1;

        // 2. Create an isolated compute service record
        final ServiceRecord isolatedService = mock(ServiceRecord.class);
        final ServiceInfo isolatedSi = new ServiceInfo();
        isolatedSi.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        final ComponentName isolatedCn =
                new ComponentName(PACKAGE_NAME_1, "IsolatedComputeService");
        setFieldValue(ServiceRecord.class, isolatedService, "serviceInfo", isolatedSi);
        setFieldValue(ServiceRecord.class, isolatedService, "packageName", PACKAGE_NAME_1);
        setFieldValue(ServiceRecordInternal.class, isolatedService, "instanceName", isolatedCn);
        isolatedService.appInfo = new ApplicationInfo();
        isolatedService.appInfo.packageName = PACKAGE_NAME_1;

        // 3. Register both services in ActiveServices.ServiceMap
        SparseArray<ActiveServices.ServiceMap> serviceMapArray = new SparseArray<>();
        ActiveServices.ServiceMap smap =
                activeServices.new ServiceMap(Looper.getMainLooper(), TEST_USERID);
        smap.mServicesByInstanceName.put(mainCn, mainService);
        smap.mServicesByInstanceName.put(isolatedCn, isolatedService);
        serviceMapArray.put(TEST_USERID, smap);
        setFieldValue(ActiveServices.class, activeServices, "mServiceMap", serviceMapArray);

        // 4. Simulate package update assigning the shared ApplicationInfo to all services
        final ApplicationInfo sharedAppInfo = new ApplicationInfo();
        sharedAppInfo.packageName = PACKAGE_NAME_1;
        sharedAppInfo.uid = UserHandle.getUid(TEST_USERID, 10001);
        sharedAppInfo.seInfo = "defaultSeInfo";

        synchronized (activeServices.mAm) {
            activeServices.updateServiceApplicationInfoLocked(sharedAppInfo);
        }

        // Confirm both service records now share the identical ApplicationInfo instance
        assertThat(mainService.appInfo).isSameInstanceAs(sharedAppInfo);
        assertThat(isolatedService.appInfo).isSameInstanceAs(sharedAppInfo);

        // 5. Update additional seInfo for the isolated compute service
        Intent isolatedIntent = new Intent(HotwordDetectionService.SERVICE_INTERFACE);
        activeServices.updateServiceAdditionalSeInfo(isolatedIntent, isolatedService);

        // 6. Assert isolated service received the tag and cloned its ApplicationInfo
        assertThat(isolatedService.appInfo.seInfo).isEqualTo("defaultSeInfo:isolatedComputeApp");
        assertThat(isolatedService.serviceInfo.applicationInfo)
                .isSameInstanceAs(isolatedService.appInfo);
        assertThat(isolatedService.appInfo).isNotSameInstanceAs(sharedAppInfo);

        // 7. Assert main service's ApplicationInfo was NOT polluted and remains clean
        assertThat(mainService.appInfo.seInfo).isEqualTo("defaultSeInfo");
        assertThat(mainService.serviceInfo.applicationInfo.seInfo).isEqualTo("defaultSeInfo");
        assertThat(mainService.appInfo).isSameInstanceAs(sharedAppInfo);
    }

    @Test
    public void testGetNotificationPermissionState_notificationPermissionNotDeclared() {
        mActiveServices = new ActiveServices(mService);
        mPackageManagerInternal = mock(PackageManagerInternal.class);

        ServiceRecord r = createServiceRecord();
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);

        PackageInfo packageInfo = setupPackageInfo(false);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);

        int result = mActiveServices.getNotificationPermissionState(r);
        assertThat(result)
                .isEqualTo(
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED);
        assertThat(mActiveServices.mNotificationPermCache.get(TEST_UID)).isFalse();
    }

    @Test
    public void testGetNotificationPermissionState_notificationPermissionDeclaredAndGranted() {
        mActiveServices = new ActiveServices(mService);
        mPackageManagerInternal = mock(PackageManagerInternal.class);
        mContext = mock(Context.class);

        ServiceRecord r = createServiceRecord();
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);

        PackageInfo packageInfo = setupPackageInfo(true);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);

        setFieldValue(ActivityManagerService.class, mService, "mContext", mContext);
        when(mContext.checkPermission(eq(Manifest.permission.POST_NOTIFICATIONS), eq(TEST_PID),
                eq(TEST_UID)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        int result = mActiveServices.getNotificationPermissionState(r);

        assertThat(result)
                .isEqualTo(
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED);
        assertThat(mActiveServices.mNotificationPermCache.get(TEST_UID)).isTrue();
    }

    @Test
    public void testGetNotificationPermissionState_notificationPermissionDeclaredAndDenied() {
        mActiveServices = new ActiveServices(mService);
        mPackageManagerInternal = mock(PackageManagerInternal.class);
        mContext = mock(Context.class);

        ServiceRecord r = createServiceRecord();
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);

        PackageInfo packageInfo = setupPackageInfo(true);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);

        setFieldValue(ActivityManagerService.class, mService, "mContext", mContext);
        when(mContext.checkPermission(eq(Manifest.permission.POST_NOTIFICATIONS), eq(TEST_PID),
                eq(TEST_UID)))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        int result = mActiveServices.getNotificationPermissionState(r);

        assertThat(result)
                .isEqualTo(
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_BUT_DENIED);
        assertThat(mActiveServices.mNotificationPermCache.get(TEST_UID)).isTrue();
    }

    @Test
    public void testGetNotificationPermissionState_notificationPermissionCacheHit() {
        mActiveServices = new ActiveServices(mService);
        mPackageManagerInternal = mock(PackageManagerInternal.class);

        ServiceRecord r = createServiceRecord();
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);

        PackageInfo packageInfo = setupPackageInfo(false);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);


        // Populates cache on first call
        mActiveServices.getNotificationPermissionState(r);
        verify(mPackageManagerInternal, times(1)).getPackageInfo(eq(PACKAGE_NAME_1), anyLong(),
                eq(TEST_UID), eq(TEST_USERID));

        // Gets the permission state from cache on second call
        int result = mActiveServices.getNotificationPermissionState(r);
        assertThat(result)
                .isEqualTo(
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED);
        verify(mPackageManagerInternal, times(1)).getPackageInfo(eq(PACKAGE_NAME_1), anyLong(),
                eq(TEST_UID), eq(TEST_USERID));
    }


    @Test
    public void testGetNotificationPermissionState_cacheInvalidationOnPackageUpdate() {
        mActiveServices = new ActiveServices(mService);
        mPackageManagerInternal = mock(PackageManagerInternal.class);
        mContext = mock(Context.class);

        ServiceRecord r = createServiceRecord();
        when(mService.getPackageManagerInternal()).thenReturn(mPackageManagerInternal);

        PackageInfo packageInfo = setupPackageInfo(false);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);

        // Populates cache with false
        mActiveServices.getNotificationPermissionState(r);
        assertThat(mActiveServices.mNotificationPermCache.get(TEST_UID)).isFalse();

        // Triggering package update
        mActiveServices.mPackageMonitor.onPackageUpdateFinished(PACKAGE_NAME_1, TEST_UID);

        packageInfo = setupPackageInfo(true);
        when(mPackageManagerInternal.getPackageInfo(eq(PACKAGE_NAME_1), anyLong(), eq(TEST_UID),
                eq(TEST_USERID)))
                .thenReturn(packageInfo);


        setFieldValue(ActivityManagerService.class, mService, "mContext", mContext);
        when(mContext.checkPermission(eq(Manifest.permission.POST_NOTIFICATIONS), eq(TEST_PID),
                eq(TEST_UID)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        int result = mActiveServices.getNotificationPermissionState(r);
        assertThat(result)
                .isEqualTo(
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED);
    }

    private ServiceRecord createServiceRecord() {
        ServiceRecord r = mock(ServiceRecord.class);
        setFieldValue(ServiceRecord.class, r, "packageName", PACKAGE_NAME_1);
        r.appInfo = new ApplicationInfo();
        r.appInfo.uid = TEST_UID;
        r.appInfo.packageName = PACKAGE_NAME_1;
        r.appInfo.seInfo = "";
        setFieldValue(ServiceRecord.class, r, "userId", TEST_USERID);
        ProcessRecord processRecord = mock(ProcessRecord.class);
        when(processRecord.getPid()).thenReturn(TEST_PID);
        when(r.getHostProcess()).thenReturn(processRecord);
        ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        when(r.getComponentName()).thenReturn(componentName);
        setFieldValue(ServiceRecordInternal.class, r, "instanceName", componentName);
        setFieldValue(ServiceRecord.class, r, "processName", PROCESS_NAME_1);
        setFieldValue(ServiceRecord.class, r, "intent", new Intent.FilterComparison(new Intent()));
        setFieldValue(ServiceRecord.class, r, "mRecentCallingPackage", PACKAGE_NAME_1);
        setFieldValue(ServiceRecord.class, r, "pendingStarts",
                new ArrayList<ServiceRecord.StartItem>());
        setFieldValue(ServiceRecord.class, r, "deliveredStarts",
                new ArrayList<ServiceRecord.StartItem>());

        ServiceInfo si = new ServiceInfo();
        si.applicationInfo = r.appInfo;
        si.processName = PROCESS_NAME_1;
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);

        return r;
    }

    private PackageInfo setupPackageInfo(boolean declarePermission) {
        PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = PACKAGE_NAME_1;
        if (declarePermission) {
            packageInfo.requestedPermissions = new String[]{Manifest.permission.POST_NOTIFICATIONS};
        } else {
            packageInfo.requestedPermissions = new String[]{};
        }
        return packageInfo;
    }

    @Test
    public void testServiceForegroundAnrWarning() {
        ActiveServices activeServices = new ActiveServices(mService);
        mService.mConstants = mock(ActivityManagerConstants.class);
        mService.mConstants.mServiceStartForegroundTimeoutMs = 10000;

        ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        ServiceRecord serviceRecord = createServiceRecord();

        activeServices.serviceForegroundAnrWarning(serviceRecord, ANR_ID, ELAPSED_TIME_MS);

        verify(mService)
                .notifyAnrWarning(
                        eq(TEST_UID),
                        eq(ANR_ID),
                        eq(AnrTypes.ANR_TYPE_START_FOREGROUND_SERVICE),
                        eq(ELAPSED_TIME_MS),
                        eq((long) mService.mConstants.mServiceStartForegroundTimeoutMs),
                        eq("Foreground Service: " + componentName));
    }

    @Test
    public void testOnShortFgsAnrTimeoutWarning() {
        ActiveServices activeServices = new ActiveServices(mService);

        ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        ServiceRecord serviceRecord = createServiceRecord();
        ServiceRecord.ShortFgsInfo shortFgsInfo = mock(ServiceRecord.ShortFgsInfo.class);
        when(serviceRecord.getShortFgsInfo()).thenReturn(shortFgsInfo);

        long anrTime = 20000L;
        long startTime = 5000L;
        long expectedTimeoutMs = anrTime - startTime;
        when(shortFgsInfo.getAnrTime()).thenReturn(anrTime);
        when(shortFgsInfo.getStartTime()).thenReturn(startTime);

        activeServices.onShortFgsAnrTimeoutWarning(serviceRecord, ANR_ID, ELAPSED_TIME_MS);

        verify(mService)
                .notifyAnrWarning(
                        eq(TEST_UID),
                        eq(ANR_ID),
                        eq(AnrTypes.ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT),
                        eq(ELAPSED_TIME_MS),
                        eq(expectedTimeoutMs),
                        eq("Short Foreground Service: " + componentName));
    }

    @Test
    public void testOnShortFgsAnrTimeoutWarning_nullShortFgsInfo() {
        ActiveServices activeServices = new ActiveServices(mService);

        ServiceRecord serviceRecord = createServiceRecord();
        when(serviceRecord.getShortFgsInfo()).thenReturn(null);

        activeServices.onShortFgsAnrTimeoutWarning(serviceRecord, ANR_ID, ELAPSED_TIME_MS);

        verify(mService, never())
                .notifyAnrWarning(anyInt(), anyInt(), anyInt(), anyLong(), anyLong(), anyString());
    }

    @Test
    public void testServiceTimeoutAnrWarning() {
        ActiveServices activeServices = new ActiveServices(mService);
        mService.mConstants = mock(ActivityManagerConstants.class);
        mService.mConstants.SERVICE_TIMEOUT = 20000L;

        ProcessRecord proc = mock(ProcessRecord.class);
        setFieldValue(ProcessRecordInternal.class, proc, "uid", TEST_UID);
        proc.info = new ApplicationInfo();
        proc.info.uid = TEST_UID;

        when(proc.getThread()).thenReturn(mock(android.app.IApplicationThread.class));
        when(proc.isKilled()).thenReturn(false);

        ProcessList processList = mock(ProcessList.class);
        setFieldValue(ActivityManagerService.class, mService, "mProcessList", processList);
        when(processList.isInLruListLOSP(proc)).thenReturn(true);

        ProcessServiceRecord psr = mock(ProcessServiceRecord.class);
        setFieldValue(ProcessRecord.class, proc, "mServices", psr);

        ServiceRecord serviceRecord = createServiceRecord();

        // Set executingStart to 30s ago (timeout is 20s)
        long now = SystemClock.uptimeMillis();
        long elapsedTimeMs = 30000L;
        serviceRecord.executingStart = now - elapsedTimeMs;

        // Setup PSR to return 1 executing service that is timeout
        when(psr.numberOfExecutingServices()).thenReturn(1);
        when(psr.getExecutingServiceAt(0)).thenReturn(serviceRecord);
        when(psr.isExecServicesFg()).thenReturn(true);
        when(psr.getServiceTimeoutMs()).thenReturn(mService.mConstants.SERVICE_TIMEOUT);

        activeServices.serviceTimeoutAnrWarning(proc, ANR_ID, elapsedTimeMs);

        verify(mService)
                .notifyAnrWarning(
                        eq(TEST_UID),
                        eq(ANR_ID),
                        eq(AnrTypes.ANR_TYPE_EXECUTE_SERVICE),
                        eq(elapsedTimeMs),
                        eq(mService.mConstants.SERVICE_TIMEOUT),
                        contains("Executing Service:"));
    }

    @Test
    public void testServiceRecordGetUid_PccService() {
        // This test verifies that ServiceRecord.getUid() returns the PCC UID
        // when the service is configured to run in the PCC sandbox.
        // This indirectly tests the change in ServiceRecord.java where
        // serviceInfo.getUid() is used instead of serviceInfo.applicationInfo.uid.

        // Create a PCC ServiceRecord
        ServiceRecord r = createPccServiceRecord();

        // Verify that getUid() returns the PCC UID (30001)
        // createPccServiceRecord sets pccUid to 30001 and flag FLAG_RUN_IN_PCC_SANDBOX
        assertThat(r.serviceInfo.getUid()).isEqualTo(TEST_UID_PCC);
    }

    @Test
    public void testServiceRecordGetUid_NormalService() {
        // This test verifies that ServiceRecord.getUid() returns the App UID
        // when the service is NOT configured to run in the PCC sandbox.

        // Create a normal ServiceRecord
        ServiceRecord r = createServiceRecord();

        // Verify that getUid() returns the App UID (TEST_UID = 10123)
        assertThat(r.serviceInfo.getUid()).isEqualTo(TEST_UID);
    }

    /**
     * Verify that {@link ActiveServices#rebindServiceConnectionsLocked} correctly handles
     * successful flag updates, ensuring LRU and OOM adj are updated for the host process.
     */
    @Test
    public void testRebindServiceConnectionsLocked_Success() {
        prepareTestRebindServiceConnections();
        final IBinder binder = mock(IBinder.class);
        final ProcessRecord host = mock(ProcessRecord.class);
        final ConnectionRecord r = createConnectionRecord(host, Context.BIND_IMPORTANT);
        final ArrayList<ConnectionRecord> clist = new ArrayList<>();
        clist.add(r);

        final long flags = Context.BIND_IMPORTANT | Context.BIND_NOT_FOREGROUND;
        when(mService.mProcessStateController.updateConnectionFlags(r, flags)).thenReturn(true);

        boolean needOomAdj = mActiveServices.rebindServiceConnectionsLocked(binder, clist, flags);

        assertThat(needOomAdj).isTrue();
        verify(mService).updateLruProcessLocked(eq(host), eq(true), any());
        verify(mService).enqueueOomAdjTargetLocked(eq(host));
    }

    /**
     * Verify that {@link ActiveServices#rebindServiceConnectionsLocked} correctly handles
     * cases where no OOM adjustment is needed because the flags update didn't change the
     * process state.
     */
    @Test
    public void testRebindServiceConnectionsLocked_NoOomAdjNeeded() {
        prepareTestRebindServiceConnections();
        final IBinder binder = mock(IBinder.class);
        final ProcessRecord host = mock(ProcessRecord.class);
        final ConnectionRecord r = createConnectionRecord(host, Context.BIND_IMPORTANT);
        final ArrayList<ConnectionRecord> clist = new ArrayList<>();
        clist.add(r);

        final long flags = Context.BIND_IMPORTANT | Context.BIND_NOT_FOREGROUND;
        when(mService.mProcessStateController.updateConnectionFlags(r, flags)).thenReturn(false);

        boolean needOomAdj = mActiveServices.rebindServiceConnectionsLocked(binder, clist, flags);

        assertThat(needOomAdj).isFalse();
        verify(mService, never()).updateLruProcessLocked(any(), anyBoolean(), any());
        verify(mService, never()).enqueueOomAdjTargetLocked(any());
    }

    /**
     * Verify that {@link ActiveServices#rebindServiceConnectionsLocked} throws
     * {@link IllegalArgumentException} when attempting to update non-updateable flags.
     */
    @Test
    public void testRebindServiceConnectionsLocked_InvalidFlags() {
        prepareTestRebindServiceConnections();
        final IBinder binder = mock(IBinder.class);
        final ProcessRecord host = mock(ProcessRecord.class);
        final ConnectionRecord r = createConnectionRecord(host, Context.BIND_IMPORTANT);
        final ArrayList<ConnectionRecord> clist = new ArrayList<>();
        clist.add(r);

        // BIND_DEBUG_UNBIND is not in BIND_UPDATEABLE_FLAGS
        final long flags = Context.BIND_IMPORTANT | Context.BIND_DEBUG_UNBIND;

        try {
            mActiveServices.rebindServiceConnectionsLocked(binder, clist, flags);
            assertWithMessage("Should throw IllegalArgumentException").fail();
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }

    /**
     * Verify that {@link ActiveServices#rebindServiceConnectionsLocked} correctly handles
     * multiple connections, ensuring LRU and OOM adj are updated only for the processes
     * that had their connection flags successfully updated.
     */
    @Test
    public void testRebindServiceConnectionsLocked_MultipleConnections() {
        prepareTestRebindServiceConnections();
        final IBinder binder = mock(IBinder.class);
        final ProcessRecord host1 = mock(ProcessRecord.class);
        final ProcessRecord host2 = mock(ProcessRecord.class);
        final ConnectionRecord r1 = createConnectionRecord(host1, Context.BIND_IMPORTANT);
        final ConnectionRecord r2 = createConnectionRecord(host2, Context.BIND_IMPORTANT);
        final ArrayList<ConnectionRecord> clist = new ArrayList<>();
        clist.add(r1);
        clist.add(r2);

        final long flags = Context.BIND_IMPORTANT | Context.BIND_NOT_FOREGROUND;
        when(mService.mProcessStateController.updateConnectionFlags(r1, flags)).thenReturn(true);
        when(mService.mProcessStateController.updateConnectionFlags(r2, flags)).thenReturn(false);

        boolean needOomAdj = mActiveServices.rebindServiceConnectionsLocked(binder, clist, flags);

        assertThat(needOomAdj).isTrue();
        verify(mService).updateLruProcessLocked(eq(host1), eq(true), any());
        verify(mService).enqueueOomAdjTargetLocked(eq(host1));
        verify(mService, never()).updateLruProcessLocked(eq(host2), anyBoolean(), any());
        verify(mService, never()).enqueueOomAdjTargetLocked(eq(host2));
    }

    /**
     * Verify that {@link ActiveServices#rebindServiceConnectionsLocked} correctly handles
     * normalization of BIND_EXTERNAL_SERVICE flags, treating BIND_EXTERNAL_SERVICE and
     * BIND_EXTERNAL_SERVICE_LONG as equivalent.
     */
    @Test
    public void testRebindServiceConnectionsLocked_normalizeExternalServiceFlags() {
        prepareTestRebindServiceConnections();
        final IBinder binder = mock(IBinder.class);
        final ProcessRecord host = mock(ProcessRecord.class);

        // Case 1: Existing has BIND_EXTERNAL_SERVICE
        final long legacyFlags =
                Context.BIND_IMPORTANT | Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE);
        final ConnectionRecord r1 = createConnectionRecord(host, legacyFlags);
        final ArrayList<ConnectionRecord> clist1 = new ArrayList<>();
        clist1.add(r1);

        when(mService.mProcessStateController.updateConnectionFlags(eq(r1), anyLong()))
                .thenReturn(false);

        // rebind with BIND_EXTERNAL_SERVICE_LONG is normalized to BIND_EXTERNAL_SERVICE.
        final long flags1 = Context.BIND_IMPORTANT | Context.BIND_EXTERNAL_SERVICE_LONG;
        mActiveServices.rebindServiceConnectionsLocked(binder, clist1, flags1);

        verify(mService.mProcessStateController)
                .updateConnectionFlags(r1, legacyFlags);

        final long flags2 = Context.BIND_WAIVE_PRIORITY | Context.BIND_EXTERNAL_SERVICE_LONG;
        mActiveServices.rebindServiceConnectionsLocked(binder, clist1, flags2);

        verify(mService.mProcessStateController)
                .updateConnectionFlags(
                        r1,
                        Context.BIND_WAIVE_PRIORITY
                                | Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE));

        // Case 2: Existing has BIND_EXTERNAL_SERVICE_LONG
        final long newFlags = Context.BIND_IMPORTANT | Context.BIND_EXTERNAL_SERVICE_LONG;
        final ConnectionRecord r2 = createConnectionRecord(host, newFlags);
        final ArrayList<ConnectionRecord> clist2 = new ArrayList<>();
        clist2.add(r2);

        when(mService.mProcessStateController.updateConnectionFlags(eq(r2), anyLong()))
                .thenReturn(false);

        // rebind with the same flag should not trigger update.
        mActiveServices.rebindServiceConnectionsLocked(binder, clist2, newFlags);

        verify(mService.mProcessStateController)
                .updateConnectionFlags(r2, newFlags);

        // Existing has BIND_EXTERNAL_SERVICE_LONG, rebind with BIND_EXTERNAL_SERVICE
        final long flags3 = Context.BIND_IMPORTANT
                | Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE);
        mActiveServices.rebindServiceConnectionsLocked(binder, clist2, flags3);

        verify(mService.mProcessStateController, times(2))
                .updateConnectionFlags(r2, newFlags);

        // Case 3: Existing has both, rebind with BIND_EXTERNAL_SERVICE_LONG
        final long bothFlags = Context.BIND_IMPORTANT
                | Context.BIND_EXTERNAL_SERVICE_LONG
                | Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE);
        final ConnectionRecord r3 = createConnectionRecord(host, bothFlags);
        final ArrayList<ConnectionRecord> clist3 = new ArrayList<>();
        clist3.add(r3);

        when(mService.mProcessStateController.updateConnectionFlags(eq(r3), anyLong()))
                .thenReturn(false);

        final long flags4 = Context.BIND_IMPORTANT | Context.BIND_EXTERNAL_SERVICE_LONG;
        mActiveServices.rebindServiceConnectionsLocked(binder, clist3, flags4);

        verify(mService.mProcessStateController)
                .updateConnectionFlags(r3, bothFlags);
    }

    @Test
    public void testRemoveConnectionLocked_UpdatesAutoCreateCount() {
        prepareTestRebindServiceConnections();
        final ProcessRecord client = mock(ProcessRecord.class);
        final ProcessServiceRecord clientPsr = mock(ProcessServiceRecord.class);
        setFieldValue(ProcessRecord.class, client, "mServices", clientPsr);
        final ProcessRecord host = null;

        final ConnectionRecord cr = createConnectionRecord(host, Context.BIND_AUTO_CREATE);
        setFieldValue(AppBindRecord.class, cr.binding, "client", client);
        when(cr.binding.service.getConnections()).thenReturn(new ArrayMap<>());

        cr.binding.connections.add(cr);
        cr.binding.intent.mAutoCreateCount.set(1);

        mActiveServices.removeConnectionLocked(cr, /* skipApp= */ null, /* skipAct= */ null,
                /* enqueueOomAdj= */ false, /* callingUid= */ TEST_UID, /* callingPid= */ TEST_PID);

        assertThat(cr.binding.intent.mAutoCreateCount.get()).isEqualTo(0);
        assertThat(cr.binding.connections.contains(cr)).isFalse();
    }

    /**
     * Helper to prepare {@code mActiveServices} as a real object and mock
     * {@code mService.mProcessStateController}.
     */
    private void prepareTestRebindServiceConnections() {
        setMockHandlerOnAms();
        setFieldValue(ActivityManagerService.class, mService, "mBatteryStatsService",
                mock(BatteryStatsService.class));
        ProcessStatsService processStats = mock(ProcessStatsService.class);
        setFieldValue(ProcessStatsService.class, processStats, "mLock", new Object());
        setFieldValue(ActivityManagerService.class, mService, "mProcessStats", processStats);
        setFieldValue(ActivityManagerService.class, mService, "mProcessList",
                mock(ProcessList.class));
        mActiveServices = new ActiveServices(mService);
        mService.mProcessStateController = mock(ProcessStateController.class);
    }

    /**
     * Helper to create a {@link ConnectionRecord} with a mocked host process.
     */
    private ConnectionRecord createConnectionRecord(ProcessRecord host, long flags) {
        final ServiceRecord sr = mock(ServiceRecord.class);
        when(sr.getHostProcess()).thenReturn(host);
        ComponentName componentName = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        when(sr.getComponentName()).thenReturn(componentName);
        setFieldValue(ServiceRecord.class, sr, "name", componentName);
        setFieldValue(ServiceRecord.class, sr, "packageName", PACKAGE_NAME_1);
        sr.appInfo = new ApplicationInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.applicationInfo = sr.appInfo;
        setFieldValue(ServiceRecord.class, sr, "serviceInfo", serviceInfo);
        setFieldValue(ServiceRecord.class, sr, "pendingStarts",
                new ArrayList<ServiceRecord.StartItem>());
        setFieldValue(ServiceRecord.class, sr, "deliveredStarts",
                new ArrayList<ServiceRecord.StartItem>());
        setFieldValue(ServiceRecord.class, sr, "bindings",
                new ArrayMap<Intent.FilterComparison, IntentBindRecord>());

        final IntentBindRecord ibr = new IntentBindRecord(sr,
                new Intent.FilterComparison(new Intent()));

        final AppBindRecord abr = new AppBindRecord(sr, ibr,
                mock(ProcessRecord.class), mock(ProcessRecord.class));

        IServiceConnection conn = mock(IServiceConnection.class);
        when(conn.asBinder()).thenReturn(mock(IBinder.class));

        return new ConnectionRecord(abr, /* activity= */ null, conn, flags,
                /* clientLabel= */ 0, /* clientIntent= */ null, /* clientUid= */ 0,
                /* clientProcessName= */ null, /* clientPackageName= */ null,
                /* aliasComponent= */ null);
    }

    @Test
    public void testBringUpServiceLocked_NativeWebViewZygote_NativeService() throws Exception {
        verifyWebViewZygoteRouting(/* isNativeWebViewZygoteEnabled */ true,
                /* isNativeService */ true, HostingRecord.ZYGOTE_TYPE_WEBVIEW);
    }

    @Test
    public void testBringUpServiceLocked_NativeWebViewZygote_JavaService() throws Exception {
        verifyWebViewZygoteRouting(/* isNativeWebViewZygoteEnabled */ true,
                /* isNativeService */ false, HostingRecord.ZYGOTE_TYPE_REGULAR);
    }

    @Test
    public void testBringUpServiceLocked_JavaWebViewZygote_JavaService() throws Exception {
        verifyWebViewZygoteRouting(/* isNativeWebViewZygoteEnabled */ false,
                /* isNativeService */ false, HostingRecord.ZYGOTE_TYPE_WEBVIEW);
    }

    @Test
    public void testBringUpServiceLocked_JavaWebViewZygote_NativeService() throws Exception {
        verifyWebViewZygoteRouting(/* isNativeWebViewZygoteEnabled */ false,
                /* isNativeService */ true, HostingRecord.ZYGOTE_TYPE_REGULAR);
    }

    @SuppressWarnings("GuardedBy")
    private void verifyWebViewZygoteRouting(boolean isNativeWebViewZygoteEnabled,
            boolean isNativeService, int expectedHostingZygoteType) throws Exception {
        prepareTestRescheduleServiceRestarts();
        setupBringUpServiceLocked();

        when(WebViewZygote.isMultiprocessEnabled()).thenReturn(true);
        when(WebViewZygote.getPackageName()).thenReturn(PACKAGE_NAME_1);
        when(WebViewZygote.isNativeWebViewZygoteEnabled()).thenReturn(isNativeWebViewZygoteEnabled);

        final ServiceRecord r = createServiceRecord();
        r.serviceInfo.flags |= ServiceInfo.FLAG_ISOLATED_PROCESS;
        r.serviceInfo.packageName = PACKAGE_NAME_1;
        setFieldValue(ServiceRecord.class, r, "mIsNativeIsolated", isNativeService);

        mActiveServices.bringUpServiceLocked(
                r, r.serviceInfo.flags, /* execInFg */ false, /* whileRestarting */ false,
                /* permissionsReviewRequired */ false, /* packageFrozen */ false,
                /* enqueueOomAdj */ false, /* serviceBindingOomAdjPolicy */ 0);

        final ArgumentCaptor<HostingRecord> hostingRecord =
                ArgumentCaptor.forClass(HostingRecord.class);
        verify(mService)
                .startProcessLocked(
                        anyString(),
                        any(),
                        anyBoolean(),
                        anyInt(),
                        hostingRecord.capture(),
                        anyInt(),
                        anyBoolean(),
                        anyBoolean());

        assertThat(hostingRecord.getValue().getHostingZygote())
                .isEqualTo(expectedHostingZygoteType);
        assertThat(hostingRecord.getValue().isNativeService())
                .isEqualTo(isNativeService);
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    public void testStopServiceTokenLocked_withCallerUidAndPid() {
        prepareTestRebindServiceConnections();
        ComponentName cn = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        IBinder token = mock(IBinder.class);
        boolean result;
        synchronized (mService) {
            result = mActiveServices.stopServiceTokenLocked(cn, token, 1, TEST_UID, TEST_PID);
        }
        assertThat(result).isFalse();
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    public void testUnbindServiceLocked_withCallerUidAndPid() {
        prepareTestRebindServiceConnections();
        IServiceConnection conn = mock(IServiceConnection.class);
        when(conn.asBinder()).thenReturn(mock(IBinder.class));
        boolean result;
        synchronized (mService) {
            result = mActiveServices.unbindServiceLocked(conn, TEST_UID, TEST_PID);
        }
        assertThat(result).isFalse();
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    public void testSetServiceForegroundLocked_withCallerUidAndPid() {
        prepareTestRebindServiceConnections();
        ComponentName cn = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        IBinder token = mock(IBinder.class);
        synchronized (mService) {
            mActiveServices.setServiceForegroundLocked(cn, token, 1, mock(Notification.class), 0, 0,
                    TEST_UID, TEST_PID);
        }
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @EnableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testStopInBackgroundLocked_doesNotStopRestartingService() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();

        synchronized (mService) {
            mActiveServices.stopInBackgroundLocked(TEST_UID);
        }

        // Verify that the restarting service was NOT removed from mRestartingServices
        assertThat(mActiveServices.mRestartingServices).contains(r);
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @DisableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testStopInBackgroundLocked_stopsRestartingService_whenFlagDisabled() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();

        synchronized (mService) {
            mActiveServices.stopInBackgroundLocked(TEST_UID);
        }

        // Verify that the restarting service WAS removed from mRestartingServices when flag is
        // disabled
        assertThat(mActiveServices.mRestartingServices).doesNotContain(r);
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @EnableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testPerformServiceRestartLocked_cancelsRestart_whenAppStartModeRestricted() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();
        doCallRealMethod().when(mActiveServices).performServiceRestartLocked(any());

        synchronized (mService) {
            mActiveServices.performServiceRestartLocked(r);
        }

        // Verify that restarting service WAS removed because app start mode is restricted
        assertThat(mActiveServices.mRestartingServices).doesNotContain(r);
        verify(mService.mProcessStateController).setStartRequested(r, false);
        assertThat(mActiveServices.mServiceMap.get(TEST_USERID).mServicesByInstanceName
                .containsKey(r.instanceName)).isFalse();
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @EnableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testPerformServiceRestartLocked_proceedsWithRestart_whenAppStartModeNormal() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();
        when(mService.getAppStartModeLOSP(
                anyInt(), anyString(), anyInt(), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean()))
                .thenReturn(ActivityManager.APP_START_MODE_NORMAL);
        doCallRealMethod().when(mActiveServices).performServiceRestartLocked(any());

        synchronized (mService) {
            mActiveServices.performServiceRestartLocked(r);
        }

        // Verify that start requested was NOT cancelled when app start mode is normal
        verify(mService.mProcessStateController, never()).setStartRequested(r, false);
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @DisableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testPerformServiceRestartLocked_doesNotCheckAppStartMode_whenFlagDisabled() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();
        doCallRealMethod().when(mActiveServices).performServiceRestartLocked(any());

        synchronized (mService) {
            mActiveServices.performServiceRestartLocked(r);
        }

        // Verify getAppStartModeLOSP is not called during performServiceRestartLocked when flag
        // is disabled
        verify(mService, never()).getAppStartModeLOSP(
                anyInt(), anyString(), anyInt(), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean());
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @EnableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testPerformServiceRestartLocked_doesNotCheckAppStartMode_forBoundService() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();
        when(r.isStartRequested()).thenReturn(false);
        doCallRealMethod().when(mActiveServices).performServiceRestartLocked(any());

        synchronized (mService) {
            mActiveServices.performServiceRestartLocked(r);
        }

        // Verify getAppStartModeLOSP and setStartRequested are not called for purely bound services
        verify(mService, never()).getAppStartModeLOSP(
                anyInt(), anyString(), anyInt(), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean());
        verify(mService.mProcessStateController, never()).setStartRequested(r, false);
    }

    @SuppressWarnings({"DirectInvocationOnMock", "GuardedBy"})
    @Test
    @EnableFlags(Flags.FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE)
    public void testPerformServiceRestartLocked_keepsRestartingService_whenHasBindings() {
        final ServiceRecord r = setupStopInBackgroundRestartingServiceTest();
        when(r.isNeededLocked(anyBoolean(), anyBoolean())).thenReturn(true);
        doCallRealMethod().when(mActiveServices).performServiceRestartLocked(any());

        synchronized (mService) {
            mActiveServices.performServiceRestartLocked(r);
        }

        // Verify that startRequested is cleared, but the service remains in mRestartingServices
        verify(mService.mProcessStateController).setStartRequested(r, false);
        assertThat(mActiveServices.mRestartingServices).contains(r);
    }

    /**
     * Helper to set up test environment and create a mocked {@link ServiceRecord} registered
     * in {@link ActiveServices#mRestartingServices} for testing {@code stopInBackgroundLocked}.
     *
     * @return the created {@link ServiceRecord} registered on the restarting services list.
     */
    @SuppressWarnings("GuardedBy")
    private ServiceRecord setupStopInBackgroundRestartingServiceTest() {
        prepareTestRescheduleServiceRestarts();
        setMockHandlerOnAms();
        mService.mProcessStateController = mock(ProcessStateController.class);
        when(mService.mProcessStateController.startServiceBatchSession(anyInt())).thenReturn(null);
        setFieldValue(ActivityManagerService.class, mService, "mBatteryStatsService",
                mock(BatteryStatsService.class));
        doCallRealMethod().when(mActiveServices).stopInBackgroundLocked(anyInt());
        doCallRealMethod()
                .when(mActiveServices)
                .unscheduleServiceRestartLocked(any(), anyInt(), anyBoolean());

        ActiveServices.ServiceMap smap =
                mActiveServices.new ServiceMap(Looper.getMainLooper(), TEST_USERID);
        SparseArray<ActiveServices.ServiceMap> serviceMap = new SparseArray<>();
        serviceMap.put(TEST_USERID, smap);
        setFieldValue(ActiveServices.class, mActiveServices, "mServiceMap", serviceMap);

        final ServiceRecord r = mock(ServiceRecord.class);
        r.appInfo = new ApplicationInfo();
        r.appInfo.uid = TEST_UID;
        r.appInfo.packageName = PACKAGE_NAME_1;
        r.appInfo.targetSdkVersion = 30;
        final ServiceInfo si = new ServiceInfo();
        si.applicationInfo = r.appInfo;
        final ComponentName cn = new ComponentName(PACKAGE_NAME_1, SERVICE_NAME);
        setFieldValue(ServiceRecord.class, r, "ams", mService);
        setFieldValue(ServiceRecord.class, r, "userId", TEST_USERID);
        setFieldValue(ServiceRecord.class, r, "packageName", PACKAGE_NAME_1);
        setFieldValue(ServiceRecord.class, r, "serviceInfo", si);
        setFieldValue(ServiceRecord.class, r, "shortInstanceName", SERVICE_NAME);
        setFieldValue(ServiceRecord.class, r, "name", cn);
        setFieldValue(ServiceRecordInternal.class, r, "instanceName", cn);
        setFieldValue(ServiceRecord.class, r, "pendingStarts", new ArrayList<>());
        setFieldValue(ServiceRecord.class, r, "bindings", new ArrayMap<>());

        when(r.isStartRequested()).thenReturn(true);
        doReturn(new ArrayMap<>()).when(r).getConnections();
        when(mService.getAppStartModeLOSP(
                anyInt(), anyString(), anyInt(), anyInt(),
                anyBoolean(), anyBoolean(), anyBoolean()))
                .thenReturn(ActivityManager.APP_START_MODE_DELAYED_RIGID);

        smap.mServicesByInstanceName.put(r.instanceName, r);
        mActiveServices.mRestartingServices.add(r);

        return r;
    }
}
