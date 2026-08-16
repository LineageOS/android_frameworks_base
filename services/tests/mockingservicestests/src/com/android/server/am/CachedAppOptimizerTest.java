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

import static com.android.server.am.ActivityManagerService.Injector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.util.concurrent.MoreExecutors.directExecutor;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.app.ActivityManagerInternal.FrozenProcessListener;
import android.app.AlarmManager;
import android.app.ApplicationExitInfo;
import android.app.IApplicationThread;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IMmd;
import android.os.IMmdProcessWritebackCallback;
import android.os.MessageQueue;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.text.TextUtils;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.os.KernelAllocationStats;
import com.android.internal.util.FrameworkStatsLog;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.modules.utils.testing.TestableDeviceConfig;
import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.am.psc.MockUtils;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tests for {@link CachedAppOptimizer}.
 *
 * Build/Install/Run:
 * atest FrameworksMockingServicesTests:CachedAppOptimizerTest
 */
@Presubmit
public final class CachedAppOptimizerTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private ServiceThread mThread;

    @Mock
    private AppOpsService mAppOpsService;
    private CachedAppOptimizer mCachedAppOptimizerUnderTest;
    private HandlerThread mHandlerThread;
    private Handler mHandler;
    private CountDownLatch mCountDown;
    private ActivityManagerService mAms;
    private Context mContext;
    private TestFreezer mFreezer;
    private CountDownLatch mFreezeCounter;
    private TestInjector mInjector;
    private TestProcessDependencies mProcessDependencies;

    @Mock
    private PackageManagerInternal mPackageManagerInt;

    @Mock
    private IMmd mIMmd;

    @Mock
    private CachedAppOptimizer.KernelAllocationStatsProvider mKernelAllocProvider;

    // Control whether the freezer mock reports that freezing is enabled or not.
    private boolean mUseFreezer;

    @Rule
    public final ApplicationExitInfoTest.ServiceThreadRule
            mServiceThreadRule = new ApplicationExitInfoTest.ServiceThreadRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .addStaticMockFixtures(TestableDeviceConfig::new)
            .spyStatic(FrameworkStatsLog.class)
            .build();

    @Before
    public void setUp() {
        mSetFlagsRule.enableFlags(
                com.android.server.am.Flags.FLAG_ZRAM_WRITEBACK_USE_ALARM_MANAGER);
        System.loadLibrary("mockingservicestestjni");
        mHandlerThread = new HandlerThread("");
        mHandlerThread.start();
        mHandler = new Handler(mHandlerThread.getLooper());
        mThread = new ServiceThread("TestServiceThread", Process.THREAD_PRIORITY_DEFAULT,
                true /* allowIo */);
        mThread.start();
        mContext = spy(InstrumentationRegistry.getInstrumentation().getContext());
        AlarmManager alarmManager = mock(AlarmManager.class);
        doReturn(alarmManager).when(mContext).getSystemService(AlarmManager.class);
        doReturn(alarmManager).when(mContext).getSystemService(Context.ALARM_SERVICE);
        doAnswer(invocation -> {
            AlarmManager.OnAlarmListener listener = invocation.getArgument(4);
            Handler handler = invocation.getArgument(5);
            if (handler != null) {
                handler.post(() -> listener.onAlarm());
            } else {
                listener.onAlarm();
            }
            return null;
        }).when(alarmManager).setWindow(anyInt(), anyLong(), anyLong(), anyString(),
                any(AlarmManager.OnAlarmListener.class), any(Handler.class));

        mUseFreezer = false;
        mFreezer = new TestFreezer();

        mInjector = new TestInjector(mContext);
        mAms = new ActivityManagerService(mInjector, mServiceThreadRule.getThread());
        doReturn(new ComponentName("", "")).when(mPackageManagerInt).getSystemUiServiceComponent();
        mProcessDependencies = new TestProcessDependencies();
        mCachedAppOptimizerUnderTest = new CachedAppOptimizer(mAms,
                new CachedAppOptimizer.PropertyChangedCallbackForTest() {
                    @Override
                    public void onPropertyChanged() {
                        if (mCountDown != null) {
                            mCountDown.countDown();
                        }
                    }
                }, mProcessDependencies);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInt);
        mCachedAppOptimizerUnderTest.setMmd(mIMmd);
        mCachedAppOptimizerUnderTest.setKernelAllocationStatsForTest(
                mKernelAllocProvider);

        mCachedAppOptimizerUnderTest.init();
        mCachedAppOptimizerUnderTest.mCompactStatsManager.reinit();
    }

    @After
    public void tearDown() {
        if (mHandlerThread != null) {
            mHandlerThread.quit();
        }
        if (mThread != null) {
            mThread.quit();
        }
        mCountDown = null;
        mFreezeCounter = null;
    }

    private ProcessRecord makeProcessRecord(int pid, int uid, int packageUid, String processName,
            String packageName) {
        ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = packageName;
        ProcessRecord app = new ProcessRecord(mAms, ai, processName, uid);
        app.setPid(pid);
        app.info.uid = packageUid;
        // Exact value does not mater, it can be any state for which compaction is allowed.
        MockUtils.setSetProcState(app, PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
        MockUtils.setSetAdj(app, 940);
        MockUtils.setCurAdj(app, 940);

        // Mock the thread to be non-null by default to satisfy alive checks in freezer
        try {
            Field threadField = ProcessRecord.class.getDeclaredField("mThread");
            threadField.setAccessible(true);
            IApplicationThread mockBaseThread = mock(IApplicationThread.class);
            ApplicationThreadDeferred realThread = new ApplicationThreadDeferred(mockBaseThread);
            threadField.set(app, realThread);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        return app;
    }

    @Test
    public void init_setsDefaults() {
        synchronized (mCachedAppOptimizerUnderTest.mPhenotypeFlagLock) {
            assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isEqualTo(
                    CachedAppOptimizer.DEFAULT_USE_COMPACTION);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);
            assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(
                    CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE);
            assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(
                    CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE);
            assertThat(mCachedAppOptimizerUnderTest.mFullAnonRssThrottleKb).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB);
            assertThat(mCachedAppOptimizerUnderTest.mFullDeltaRssThrottleKb).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMinOomAdj).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ);
            assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMaxOomAdj).isEqualTo(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ);
            assertThat(mCachedAppOptimizerUnderTest.mZramWritebackEnabled).isEqualTo(
                    CachedAppOptimizer.DEFAULT_ZRAM_WRITEBACK_ENABLED);
            assertThat(mCachedAppOptimizerUnderTest.mZramWritebackPerProcessForceEnabled).isFalse();
        }


        Set<Integer> expected = new HashSet<>();
        for (String s : TextUtils.split(
                CachedAppOptimizer.DEFAULT_COMPACT_PROC_STATE_THROTTLE, ",")) {
            expected.add(Integer.parseInt(s));
        }
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);

        Assume.assumeTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isEqualTo(
                CachedAppOptimizer.DEFAULT_USE_FREEZER);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void init_withDeviceConfigSetsParameters() {
        // When the DeviceConfig already has a flag value stored (note this test will need to
        // change if the default value changes from false).
        assertThat(CachedAppOptimizer.DEFAULT_USE_COMPACTION).isTrue();
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_USE_COMPACTION, "true", false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_1,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_2,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_3,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_4,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_5,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_5 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_6,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_6 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_STATSD_SAMPLE_RATE,
                Float.toString(CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_FREEZER_STATSD_SAMPLE_RATE,
                Float.toString(CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_RSS_THROTTLE_KB,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB,
                Long.toString(
                        CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_MIN_OOM_ADJ,
                Long.toString(
                        CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ + 10), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_MAX_OOM_ADJ,
                Long.toString(
                    CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ - 10), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "1,2,3", false);
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, CachedAppOptimizer.DEFAULT_USE_FREEZER
                        ? "false" : "true", false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", false);

        // Then calling init will read and set that flag.
        mCachedAppOptimizerUnderTest.init();
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCachedAppOptimizerThread.isAlive()).isTrue();

        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mFullDeltaRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMinOomAdj).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ + 10);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMaxOomAdj).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ - 10);
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f);
        assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f);
        assertThat(mCachedAppOptimizerUnderTest.mFullAnonRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB + 1);
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle).containsExactly(1, 2, 3);
        assertThat(mCachedAppOptimizerUnderTest.mZramWritebackEnabled).isTrue();

        Assume.assumeTrue(mAms.isAppFreezerSupported());
        if (mAms.isAppFreezerSupported()) {
            if (CachedAppOptimizer.DEFAULT_USE_FREEZER) {
                assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();
            } else {
                assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();
            }
        }
    }

    @Test
    public void useCompaction_listensToDeviceConfigChanges() throws InterruptedException {
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isEqualTo(
                CachedAppOptimizer.DEFAULT_USE_COMPACTION);
        // When we call init and change some the flag value...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_USE_COMPACTION, "true", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that new flag value is updated in the implementation.
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCachedAppOptimizerThread.isAlive()).isTrue();

        // And again, setting the flag the other way.
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_USE_COMPACTION, "false", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isFalse();
    }

    @Test
    public void useFreeze_doesNotListenToDeviceConfigChanges() throws InterruptedException {
        Assume.assumeTrue(mAms.isAppFreezerSupported());

        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();

        // The freezer DeviceConfig property is read at boot only
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();
        mCountDown = new CountDownLatch(1);

        // No notifications should get to the cached app optimizer.
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isFalse();

        // The flag value has to be set correctly.
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();
        // The cached app optimizer thread must be running.
        assertThat(mCachedAppOptimizerUnderTest.mCachedAppOptimizerThread.isAlive()).isTrue();

        // Set the flag the other way without rebooting. It shall not change.
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "false", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();

        // Now, set the flag to false and restart the cached app optimizer
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "false", false);
        mCachedAppOptimizerUnderTest.init();

        // The flag value has to be set correctly.
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();
    }

    @Test
    public void useCompaction_listensToDeviceConfigChangesBadValues() throws InterruptedException {
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isEqualTo(
                CachedAppOptimizer.DEFAULT_USE_COMPACTION);

        // When we push an invalid flag value...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_USE_COMPACTION, "foobar", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Invalid value is mapped to false
        assertThat(mCachedAppOptimizerUnderTest.useCompaction()).isEqualTo(false);
    }

    @Test
    public void useFreeze_listensToDeviceConfigChangesBadValues() throws InterruptedException {
        Assume.assumeTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();

        // When we push an invalid flag value...
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "foobar", false);

        mCachedAppOptimizerUnderTest.init();

        // DeviceConfig treats invalid value as false
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isFalse();
    }

    @Test
    public void compactThrottle_listensToDeviceConfigChanges() throws InterruptedException {
        // When we override new reasonable throttle values after init...
        mCountDown = new CountDownLatch(8);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_MIN_OOM_ADJ,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_MAX_OOM_ADJ,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ - 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_1,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_2,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_3,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_4,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_5,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_5 + 1), false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_6,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_6 + 1), false);
        assertThat(mCountDown.await(7, TimeUnit.SECONDS)).isTrue();

        // Then those flags values are reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4 + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMinOomAdj).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MIN_OOM_ADJ + 1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleMaxOomAdj).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_MAX_OOM_ADJ - 1);
    }

    @Test
    public void compactThrottle_listensToDeviceConfigChangesBadValues()
            throws InterruptedException {
        // When one of the throttles is overridden with a bad value...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_1, "foo", false);
        // Then all the throttles have the defaults set.
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);

        // Repeat for each of the throttle keys.
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_2, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_3, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_4, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_5, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_THROTTLE_6, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_1);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleSomeFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_2);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullSome).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_3);
        assertThat(mCachedAppOptimizerUnderTest.mCompactThrottleFullFull).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_THROTTLE_4);
    }

    @Test
    public void statsdSampleRate_listensToDeviceConfigChanges() throws InterruptedException {
        // When we override mCompactStatsdSampleRate with a reasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_STATSD_SAMPLE_RATE,
                Float.toString(CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f);

        // When we override mFreezerStatsdSampleRate with a reasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_FREEZER_STATSD_SAMPLE_RATE,
                Float.toString(CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE + 0.1f);
    }

    @Test
    public void statsdSampleRate_listensToDeviceConfigChangesBadValues()
            throws InterruptedException {
        // When we override mCompactStatsdSampleRate with an unreasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_STATSD_SAMPLE_RATE, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE);

        // When we override mFreezerStatsdSampleRate with an unreasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_FREEZER_STATSD_SAMPLE_RATE, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the freezer.
        assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(
                CachedAppOptimizer.DEFAULT_STATSD_SAMPLE_RATE);
    }

    @Test
    public void statsdSampleRate_listensToDeviceConfigChangesOutOfRangeValues()
            throws InterruptedException {
        // When we override mCompactStatsdSampleRate with an value outside of [0..1]...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_STATSD_SAMPLE_RATE,
                Float.toString(-1.0f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then the values is capped in the range.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(0.0f);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_STATSD_SAMPLE_RATE,
                Float.toString(1.01f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then the values is capped in the range.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsdSampleRate).isEqualTo(1.0f);

        // When we override mFreezerStatsdSampleRate with an value outside of [0..1]...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_FREEZER_STATSD_SAMPLE_RATE,
                Float.toString(-1.0f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then the values is capped in the range.
        assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(0.0f);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_FREEZER_STATSD_SAMPLE_RATE,
                Float.toString(1.01f), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then the values is capped in the range.
        assertThat(mCachedAppOptimizerUnderTest.mFreezerStatsdSampleRate).isEqualTo(1.0f);
    }

    @Test
    public void fullCompactionRssThrottleKb_listensToDeviceConfigChanges()
            throws InterruptedException {
        // When we override mStatsdSampleRate with a reasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_RSS_THROTTLE_KB,
                Long.toString(CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB + 1), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullAnonRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB + 1);
    }

    @Test
    public void fullCompactionRssThrottleKb_listensToDeviceConfigChangesBadValues()
            throws InterruptedException {
        // When we override mStatsdSampleRate with an unreasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_RSS_THROTTLE_KB, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullAnonRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_RSS_THROTTLE_KB, "-100", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullAnonRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_RSS_THROTTLE_KB);
    }

    @Test
    public void fullCompactionDeltaRssThrottleKb_listensToDeviceConfigChanges()
            throws InterruptedException {
        // When we override mStatsdSampleRate with a reasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB,
                Long.toString(
                        CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB + 1), false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullDeltaRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB + 1);
    }

    @Test
    public void fullCompactionDeltaRssThrottleKb_listensToDeviceConfigChangesBadValues()
            throws InterruptedException {
        // When we override mStatsdSampleRate with an unreasonable value ...
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullDeltaRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB, "-100", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();

        // Then that override is reflected in the compactor.
        assertThat(mCachedAppOptimizerUnderTest.mFullDeltaRssThrottleKb).isEqualTo(
                CachedAppOptimizer.DEFAULT_COMPACT_FULL_DELTA_RSS_THROTTLE_KB);
    }

    @Test
    public void procStateThrottle_listensToDeviceConfigChanges()
            throws InterruptedException {
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "1,2,3", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle).containsExactly(1, 2, 3);

        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle).isEmpty();
    }

    @Test
    public void procStateThrottle_listensToDeviceConfigChangesBadValues()
            throws InterruptedException {

        Set<Integer> expected = new HashSet<>();
        for (String s : TextUtils.split(
                CachedAppOptimizer.DEFAULT_COMPACT_PROC_STATE_THROTTLE, ",")) {
            expected.add(Integer.parseInt(s));
        }

        // Not numbers
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "1,foo", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);

        // Empty splits
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, ",", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, ",,3", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER,
                CachedAppOptimizer.KEY_COMPACT_PROC_STATE_THROTTLE, "1,,3", false);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mCachedAppOptimizerUnderTest.mProcStateThrottle)
                .containsExactlyElementsIn(expected);
    }

    @EnableFlags({
            com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK,
            com.android.server.am.Flags.FLAG_CANCEL_ZRAM_WRITEBACK_ON_UNFREEZE
    })
    @Test
    public void zramWritebackInitiated() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ true);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackNotInitiatedDueToSwapSize() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        // 200MB swap size
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/
                        204800};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackNotInitiatedDueToGpuMemory() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        final int pid = 1;
        final int gpuMemThreshold =
                CachedAppOptimizer.DEFAULT_ZRAM_WRITEBACK_GPU_MEM_THRESHOLD_KB;
        KernelAllocationStats.ProcessGpuMem[] gpuAllocations =
                new KernelAllocationStats.ProcessGpuMem[1];
        gpuAllocations[0] = new KernelAllocationStats.ProcessGpuMem(
                pid, gpuMemThreshold + 1);
        doReturn(gpuAllocations).when(mKernelAllocProvider).getGpuAllocations();

        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackNotInitiatedDueToDmaBuf() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        final int pid = 1;
        doReturn(CachedAppOptimizer.DEFAULT_ZRAM_WRITEBACK_DMABUF_MEM_THRESHOLD_KB + 1L)
                .when(mKernelAllocProvider)
                .getDmabufSizeForProcessKb(pid);

        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackNotInitiatedNoActivities() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ false, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackNotInitiatedNoZramOpsSupport() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ false,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void zramWritebackDisabledByDeviceConfig() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "false", true);
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ false);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_CANCEL_ZRAM_WRITEBACK_ON_UNFREEZE)
    @Test
    public void zramWritebackEnabledByForceConfig() throws Exception {
        initActivityManagerService();

        // Use reflection to set the final private field for testing
        Field field = CachedAppOptimizer.class.getDeclaredField(
                "mZramWritebackPerProcessForceEnabled");
        field.setAccessible(true);
        field.set(mCachedAppOptimizerUnderTest, true);

        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "false", true);
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        verifyZramWriteback(rssAfter, /*hasActivities*/ true, /*supportsZramOps*/ true,
                /*shouldBeCalled*/ true);
    }

    @EnableFlags({
            com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK,
            com.android.server.am.Flags.FLAG_CANCEL_ZRAM_WRITEBACK_ON_UNFREEZE
    })
    @Test
    @SuppressWarnings("GuardedBy")
    public void zramWritebackCancelledOnUnfreeze() throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_WAIT_SECONDS, "600", false);

        AlarmManager alarmManager = mContext.getSystemService(AlarmManager.class);
        ArgumentCaptor<AlarmManager.OnAlarmListener> listenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        doNothing().when(alarmManager).setWindow(anyInt(), anyLong(), anyLong(), anyString(),
                listenerCaptor.capture(), any(Handler.class));

        long[] rssBefore =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 10000, /*anonRSS*/ 12000, /*swap*/
                        10000};
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        int pid = 1;
        ProcessRecord processRecord = spy(makeProcessRecord(pid, 2, 3, "p1", "app1"));
        doReturn(true).when(processRecord).hasActivities();
        doReturn(true).when(mIMmd).supportsProcessMemoryZramOps();

        mProcessDependencies.setRss(rssBefore);
        mProcessDependencies.setRssAfterCompaction(rssAfter);

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                processRecord.mOptRecord.setFrozen(true);
            }
        }

        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();

        verify(alarmManager).setWindow(anyInt(), anyLong(), anyLong(), anyString(),
                any(AlarmManager.OnAlarmListener.class), any(Handler.class));

        AlarmManager.OnAlarmListener listener = listenerCaptor.getValue();
        assertThat(listener).isNotNull();
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT),
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__QUEUED),
                anyInt(), anyString(), anyBoolean(), anyLong(), anyLong(),
                anyBoolean(), anyBoolean(), anyLong(), anyLong(), anyLong(), anyInt()
        ));

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                mCachedAppOptimizerUnderTest.unfreezeAppLSP(processRecord,
                        CachedAppOptimizer.UNFREEZE_REASON_NONE);
            }
        }

        waitForHandler();

        verify(alarmManager).cancel(eq(listener));

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                assertThat(processRecord.mOptRecord.getPendingWritebackToken()).isNull();
            }
        }

        listener.onAlarm();
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT),
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__CANCELED_UNFROZEN),
                anyInt(), anyString(), anyBoolean(), anyLong(), anyLong(),
                anyBoolean(), anyBoolean(), anyLong(), anyLong(), anyLong(), anyInt()
        ));
        verify(mIMmd, never()).asyncWritebackProcessZramMemory(any(), any());
    }
    @Test
    @SuppressWarnings("GuardedBy")
    public void zramWritebackSkippedOnSchedule_swapTooHigh() throws Exception {
        mSetFlagsRule.enableFlags(
                com.android.server.am.Flags.FLAG_CANCEL_ZRAM_WRITEBACK_ON_UNFREEZE);
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", true);
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_WAIT_SECONDS, "600", false);

        AlarmManager alarmManager = mContext.getSystemService(AlarmManager.class);

        long[] rssBefore =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 10000, /*anonRSS*/ 12000, /*swap*/
                        10000};
        // Swap is 160000, which is >= default threshold 153600
        long[] rssAfter =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000,
                        /*swap*/ 160000};
        int pid = 1;
        ProcessRecord processRecord = spy(makeProcessRecord(pid, 2, 3, "p1", "app1"));
        doReturn(true).when(processRecord).hasActivities();
        doReturn(true).when(mIMmd).supportsProcessMemoryZramOps();

        mProcessDependencies.setRss(rssBefore);
        mProcessDependencies.setRssAfterCompaction(rssAfter);

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                processRecord.mOptRecord.setFrozen(true);
            }
        }

        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();

        // Verify alarm was NEVER scheduled
        verify(alarmManager, never()).setWindow(anyInt(), anyLong(), anyLong(), anyString(),
                any(AlarmManager.OnAlarmListener.class), any(Handler.class));

        // Verify we logged SKIPPED_RSS_SWAP_TOO_HIGH
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT),
                eq(FrameworkStatsLog.ZRAM_WRITEBACK_EVENT__EVENT_TYPE__SKIPPED_RSS_SWAP_TOO_HIGH),
                anyInt(), anyString(), anyBoolean(), anyLong(), anyLong(),
                anyBoolean(), anyBoolean(), anyLong(), anyLong(), anyLong(), anyInt()
        ));
    }


    @SuppressWarnings("GuardedBy")
    private void verifyZramWriteback(long[] rssAfter, boolean hasActivities,
            boolean supportsZramOps, boolean shouldBeCalled) throws Exception {
        initActivityManagerService();
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB, "12000", false);
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_WAIT_SECONDS, "0", false);
        long[] rssBefore =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 10000, /*anonRSS*/ 12000, /*swap*/
                        10000};
        int pid = 1;
        ProcessRecord processRecord = spy(makeProcessRecord(pid, 2, 3, "p1", "app1"));
        doReturn(hasActivities).when(processRecord).hasActivities();
        doReturn(supportsZramOps).when(mIMmd).supportsProcessMemoryZramOps();

        final ActivityManagerService ams = mAms;
        synchronized (ams) {
            synchronized (ams.mProcLock) {
                processRecord.mOptRecord.setFrozen(true);
            }
        }

        mProcessDependencies.setRss(rssBefore);
        mProcessDependencies.setRssAfterCompaction(rssAfter);
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        if (shouldBeCalled) {
            ArgumentCaptor<IMmdProcessWritebackCallback> callbackCaptor =
                    ArgumentCaptor.forClass(IMmdProcessWritebackCallback.class);
            verify(mIMmd).asyncWritebackProcessZramMemory(any(), callbackCaptor.capture());

            // Simulate a successful writeback.
            IMmdProcessWritebackCallback callback = callbackCaptor.getValue();
            callback.onProcessMemoryWritebackComplete(
                    IMmdProcessWritebackCallback.WritebackStatus.SUCCESS, 1234L);

            verify(mAms.mProcessStateController).setIsZramWrittenBack(processRecord, true);
        } else {
            verify(mIMmd, never()).asyncWritebackProcessZramMemory(any(), any());
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void processWithDeltaRSSTooSmall_notFullCompacted() throws Exception {
        // Initialize CachedAppOptimizer and set flags to (1) enable compaction, (2) set RSS
        // throttle to 12000.
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_FULL_DELTA_RSS_THROTTLE_KB, "12000", false);
        initActivityManagerService();

        // Simulate RSS anon memory larger than throttle.
        long[] rssBefore1 =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 10000, /*anonRSS*/ 12000, /*swap*/
                        10000};
        long[] rssAfter1 =
                new long[]{/*totalRSS*/ 9000, /*fileRSS*/ 9000, /*anonRSS*/ 11000, /*swap*/9000};
        // Delta between rssAfter1 and rssBefore2 is below threshold (500).
        long[] rssBefore2 =
                new long[]{/*totalRSS*/ 9500, /*fileRSS*/ 9500, /*anonRSS*/ 11500, /*swap*/9500};
        long[] rssAfter2 =
                new long[]{/*totalRSS*/ 8000, /*fileRSS*/ 8000, /*anonRSS*/ 9000, /*swap*/8000};
        // Delta between rssAfter1 and rssBefore3 is above threshold (13000).
        long[] rssBefore3 =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 18000, /*anonRSS*/ 13000, /*swap*/ 7000};
        long[] rssAfter3 =
                new long[]{/*totalRSS*/ 10000, /*fileRSS*/ 11000, /*anonRSS*/ 10000, /*swap*/ 6000};
        long[] valuesAfter = {};
        // Process that passes properties.
        int pid = 1;
        ProcessRecord processRecord = makeProcessRecord(pid, 2, 3, "p1", "app1");

        // GIVEN we simulate RSS memory before above thresholds and it is the first time 'p1' is
        // compacted.
        mProcessDependencies.setRss(rssBefore1);
        mProcessDependencies.setRssAfterCompaction(rssAfter1); //
        // WHEN we try to run compaction
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // THEN process IS compacted.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsManager.getLastCompactionStats(pid))
                .isNotNull();
        valuesAfter = mCachedAppOptimizerUnderTest.mCompactStatsManager.getLastCompactionStats(pid)
                .getRssAfterCompaction();
        assertThat(valuesAfter).isEqualTo(rssAfter1);

        // WHEN delta is below threshold (500).
        mProcessDependencies.setRss(rssBefore2);
        mProcessDependencies.setRssAfterCompaction(rssAfter2);
        // This is to avoid throttle of compacting too soon.
        processRecord.mOptRecord.setLastCompactTime(
                processRecord.mOptRecord.getLastCompactTime() - 10_000);
        // WHEN we try to run compaction.
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // THEN process IS NOT compacted - values after compaction for process 1 should remain the
        // same as from the last compaction.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsManager.
                getLastCompactionStats(pid)).isNotNull();
        valuesAfter = mCachedAppOptimizerUnderTest.mCompactStatsManager.
                getLastCompactionStats(pid).getRssAfterCompaction();
        assertThat(valuesAfter).isEqualTo(rssAfter1);

        // WHEN delta is above threshold (13000).
        mProcessDependencies.setRss(rssBefore3);
        mProcessDependencies.setRssAfterCompaction(rssAfter3);
        // This is to avoid throttle of compacting too soon.
        processRecord.mOptRecord.setLastCompactTime(
                processRecord.mOptRecord.getLastCompactTime() - 10_000);
        // WHEN we try to run compaction
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // THEN process IS compacted - values after compaction for process 1 should be updated.
        assertThat(mCachedAppOptimizerUnderTest.
                mCompactStatsManager.getLastCompactionStats(pid)).isNotNull();
        valuesAfter = mCachedAppOptimizerUnderTest.
                mCompactStatsManager.getLastCompactionStats(pid).getRssAfterCompaction();
        assertThat(valuesAfter).isEqualTo(rssAfter3);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void processWithAnonRSSTooSmall_notFullCompacted() throws Exception {
        // Initialize CachedAppOptimizer and set flags to (1) enable compaction, (2) set RSS
        // throttle to 8000.

        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_FULL_RSS_THROTTLE_KB, "8000", false);
        initActivityManagerService();

        // Simulate RSS anon memory larger than throttle.
        long[] rssBelowThreshold =
                new long[]{/*Total RSS*/ 10000, /*File RSS*/ 10000, /*Anon RSS*/ 7000, /*Swap*/
                        10000};
        long[] rssBelowThresholdAfter =
                new long[]{/*Total RSS*/ 9000, /*File RSS*/ 7000, /*Anon RSS*/ 4000, /*Swap*/
                        8000};
        long[] rssAboveThreshold =
                new long[]{/*Total RSS*/ 10000, /*File RSS*/ 10000, /*Anon RSS*/ 9000, /*Swap*/
                        10000};
        long[] rssAboveThresholdAfter =
                new long[]{/*Total RSS*/ 8000, /*File RSS*/ 9000, /*Anon RSS*/ 6000, /*Swap*/5000};
        // Process that passes properties.
        int pid = 1;
        ProcessRecord processRecord =
                makeProcessRecord(pid, 2, 3, "p1",
                        "app1");

        // GIVEN we simulate RSS memory before below threshold.
        mProcessDependencies.setRss(rssBelowThreshold);
        mProcessDependencies.setRssAfterCompaction(rssBelowThresholdAfter);
        // WHEN we try to run compaction
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // THEN process IS NOT compacted.
        assertThat(mCachedAppOptimizerUnderTest.
                mCompactStatsManager.getLastCompactionStats(pid)).isNull();

        // GIVEN we simulate RSS memory before above threshold.
        mProcessDependencies.setRss(rssAboveThreshold);
        mProcessDependencies.setRssAfterCompaction(rssAboveThresholdAfter);
        // WHEN we try to run compaction
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // THEN process IS compacted.
        assertThat(mCachedAppOptimizerUnderTest.
                mCompactStatsManager.getLastCompactionStats(pid)).isNotNull();
        long[] valuesAfter = mCachedAppOptimizerUnderTest.mCompactStatsManager.
                getLastCompactionStats(pid).getRssAfterCompaction();
        assertThat(valuesAfter).isEqualTo(rssAboveThresholdAfter);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void processWithOomAdjTooSmall_notFullCompacted() throws Exception {
        // Initialize CachedAppOptimizer and set flags to (1) enable compaction, (2) set Min and
        // Max OOM_Adj throttles.
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_THROTTLE_MIN_OOM_ADJ, Long.toString(920), true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_THROTTLE_MAX_OOM_ADJ, Long.toString(950), true);
        initActivityManagerService();

        // Simulate RSS memory for which compaction should occur.
        long[] rssBefore =
                new long[]{/*Total RSS*/ 15000, /*File RSS*/ 15000, /*Anon RSS*/ 15000,
                        /*Swap*/ 10000};
        long[] rssAfter =
                new long[]{/*Total RSS*/ 8000, /*File RSS*/ 9000, /*Anon RSS*/ 6000, /*Swap*/
                        5000};
        // Process that passes properties.
        int pid = 1;
        ProcessRecord processRecord =
                makeProcessRecord(pid, 2, 3, "p1", "app1");
        mProcessDependencies.setRss(rssBefore);
        mProcessDependencies.setRssAfterCompaction(rssAfter);

        // When moving within cached state
        mCachedAppOptimizerUnderTest.onProcessFrozen(processRecord);
        waitForHandler();
        // THEN process IS compacted.
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsManager
                .getLastCompactionStats(pid)).isNotNull();
        long[] valuesAfter = mCachedAppOptimizerUnderTest.mCompactStatsManager
                .getLastCompactionStats(pid)
                .getRssAfterCompaction();
        assertThat(valuesAfter).isEqualTo(rssAfter);
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void process_forceCompacted() throws Exception {

        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_THROTTLE_MIN_OOM_ADJ, Long.toString(920), true);
        setFlag(CachedAppOptimizer.KEY_COMPACT_THROTTLE_MAX_OOM_ADJ, Long.toString(950), true);
        initActivityManagerService();

        long[] rssBefore = new long[] {/*Total RSS*/ 15000, /*File RSS*/ 15000, /*Anon RSS*/ 15000,
                /*Swap*/ 10000};
        long[] rssAfter = new long[] {
                /*Total RSS*/ 8000, /*File RSS*/ 9000, /*Anon RSS*/ 6000, /*Swap*/ 5000};
        // Process that passes properties.
        int pid = 1;
        ProcessRecord processRecord = makeProcessRecord(pid, 2, 3, "p1", "app1");
        mProcessDependencies.setRss(rssBefore);
        mProcessDependencies.setRssAfterCompaction(rssAfter);

        // Use an OOM Adjust value that usually avoids compaction
        MockUtils.setSetAdj(processRecord, 100);
        MockUtils.setCurAdj(processRecord, 100);

        // Compact process full
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // the process is not compacted
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsManager.
                getLastCompactionStats(pid)).isNull();

        // Compact process some
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_SOME,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                false);
        waitForHandler();
        // the process is not compacted
        assertThat(mCachedAppOptimizerUnderTest.mCompactStatsManager
                .getLastCompactionStats(pid)).isNull();

        MockUtils.setSetAdj(processRecord, 100);
        MockUtils.setCurAdj(processRecord, 100);

        // We force a full compaction
        mCachedAppOptimizerUnderTest.compactApp(processRecord,
                CachedAppOptimizer.COMPACT_PROFILE_FULL,
                CachedAppOptimizer.COMPACT_SOURCE_APP,
                true);
        waitForHandler();
        // then process is compacted.
        assertThat(mCachedAppOptimizerUnderTest
                .mCompactStatsManager.getLastCompactionStats(pid)).isNotNull();

        mCachedAppOptimizerUnderTest.mCompactStatsManager.getLastCompactionStats().clear();

        if (CachedAppOptimizer.ENABLE_SHARED_AND_CODE_COMPACT) {
            // We force a some compaction
            mCachedAppOptimizerUnderTest.compactApp(processRecord,
                    CachedAppOptimizer.COMPACT_PROFILE_SOME,
                    CachedAppOptimizer.COMPACT_SOURCE_APP,
                    true);
            waitForHandler();
            // then process is compacted.
            @CachedAppOptimizer.CompactProfile int executedCompactProfile =
                    processRecord.mOptRecord.getLastCompactProfile();
            assertThat(executedCompactProfile).isEqualTo(CachedAppOptimizer.COMPACT_PROFILE_SOME);
        }
    }

    @Test
    public void testFreezerDelegator() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {
                    0 /*total_rss*/,
                    0 /*file*/,
                    0 /*anon*/,
                    0 /*swap*/,
                    0 /*shmem*/
                });

        // Force the system to use the freezer
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));

        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testPendingUnfreezeDuringFreeze() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        CountDownLatch enterLatch = new CountDownLatch(1);
        CountDownLatch blockLatch = new CountDownLatch(1);
        mFreezer.setLatches(enterLatch, blockLatch);

        mFreezeCounter = new CountDownLatch(1);

        // Trigger freeze asynchronously
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);

        // Wait until the freezer thread is in JNI call (blocked in setProcessFrozen)
        assertTrue(enterLatch.await(5, TimeUnit.SECONDS));

        // Try to unfreeze. This should NOT block and should set pendingUnfreeze.
        mFreezeCounter = new CountDownLatch(2);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false);

        // Verify it is not blocked and pendingUnfreeze is set
        synchronized (mAms.mProcLock) {
            assertTrue(app.mOptRecord.isPendingUnfreeze());
        }
        assertThat(mFreezer.mLastFrozenState).isFalse();

        // Now unblock the freeze
        blockLatch.countDown();

        // Wait for both freeze and unfreeze to complete
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Sync with handler to ensure freezeProcess has finished executing all post-JNI work
        CountDownLatch handlerLatch = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.mFreezeHandler.post(handlerLatch::countDown);
        assertTrue(handlerLatch.await(5, TimeUnit.SECONDS));

        // Verify final state is unfrozen
        synchronized (mAms.mProcLock) {
            assertFalse(app.mOptRecord.isFrozen());
        }
        assertThat(mFreezer.mLastFrozenState).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_processDiedDuringFreeze() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = spy(makeProcessRecord(pid, uid, pkgUid, "p1", "app1"));

        // Ensure it starts alive
        IApplicationThread thread = mock(IApplicationThread.class);
        doReturn(thread).when(app).getThread();
        doReturn(false).when(app).isKilled();

        CountDownLatch enterLatch = new CountDownLatch(1);
        CountDownLatch blockLatch = new CountDownLatch(1);
        mFreezer.setLatches(enterLatch, blockLatch);

        mFreezeCounter = new CountDownLatch(1);

        // Trigger freeze asynchronously
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);

        // Wait until the freezer thread is in JNI call (blocked in setProcessFrozen)
        assertTrue(enterLatch.await(5, TimeUnit.SECONDS));

        // Simulate process death during JNI call
        doReturn(null).when(app).getThread();

        // Now unblock the freeze
        blockLatch.countDown();

        // Wait for JNI call to complete
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));

        // Sync with handler to ensure freezeProcess has finished executing step 3
        CountDownLatch handlerLatch = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.mFreezeHandler.post(handlerLatch::countDown);
        assertTrue(handlerLatch.await(5, TimeUnit.SECONDS));

        // Verify final state is NOT frozen
        synchronized (mAms.mProcLock) {
            assertFalse(app.mOptRecord.isFrozen());
        }
        assertFalse(mCachedAppOptimizerUnderTest.isProcessFrozen(pid));
    }

    @Test
    @DisableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_flagDisabled() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Sync with handler to ensure freezeProcess has finished executing post-JNI work
        CountDownLatch handlerLatch = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.mFreezeHandler.post(handlerLatch::countDown);
        assertTrue(handlerLatch.await(5, TimeUnit.SECONDS));
        synchronized (mAms.mProcLock) {
            assertTrue(app.mOptRecord.isFrozen());
        }

        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        synchronized (mAms.mProcLock) {
            assertFalse(app.mOptRecord.isFrozen());
        }
    }

    /**
     * Verify that when isolated_process_accounting flag is ENABLED, both
     * compaction and freezing of isolated processes (e.g. webview renderers)
     * will correctly target and use the parent package UID instead of the process's own UID.
     * This ensures they are accounted under the parent app package.
     */
    @Test
    @EnableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    @SuppressWarnings("GuardedBy")
    public void testIsolatedProcessAccounting_enabled() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {20000, 20000, 20000, 20000, 20000});
        mProcessDependencies.setRssAfterCompaction(new long[] {10000, 10000, 10000, 10000, 10000});
        mProcessDependencies.reset();
        mFreezer.reset();

        // Workaround for JNI permission check in test
        Object handler = mCachedAppOptimizerUnderTest.mCompactionHandler;
        Field mapField = handler.getClass()
                .getDeclaredField("mProfileValidForMemcgMap");
        mapField.setAccessible(true);
        Boolean[] map = (Boolean[]) mapField.get(handler);
        map[CachedAppOptimizer.COMPACT_PROFILE_FULL] = true;
        map[CachedAppOptimizer.COMPACT_PROFILE_ANON] = true;
        map[CachedAppOptimizer.COMPACT_PROFILE_SOME] = true;

        // Force the system to use the freezer
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();

        // Isolated UID (e.g., 99001), Parent package UID (e.g., 10001)
        int pid = 12345;
        int isolatedUid = 99001;
        int parentUid = 10001;
        ProcessRecord app = makeProcessRecord(pid, isolatedUid, parentUid, "isolated_proc", "app1");

        // Verify freezing uses parent package UID
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        assertThat(mFreezer.mLastFrozenUid).isEqualTo(parentUid);
        assertThat(mFreezer.mLastFrozenPid).isEqualTo(pid);
        assertThat(mFreezer.mLastFrozenState).isTrue();

        // Verify compaction uses parent package UID
        mCachedAppOptimizerUnderTest.compactApp(app,
                CachedAppOptimizer.COMPACT_PROFILE_FULL, CachedAppOptimizer.COMPACT_SOURCE_APP,
                true);
        waitForHandler();
        assertThat(mProcessDependencies.mLastCompactedUid).isEqualTo(parentUid);
        assertThat(mProcessDependencies.mLastCompactedPid).isEqualTo(pid);
    }

    /**
     * Verify that when isolated_process_accounting flag is DISABLED, compaction
     * and freezing of isolated processes uses the process's own isolated UID.
     * No nesting under the parent package UID occurs.
     */
    @Test
    @DisableFlags(com.android.server.am.Flags.FLAG_ISOLATED_PROCESS_ACCOUNTING)
    @SuppressWarnings("GuardedBy")
    public void testIsolatedProcessAccounting_disabled() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {20000, 20000, 20000, 20000, 20000});
        mProcessDependencies.setRssAfterCompaction(new long[] {10000, 10000, 10000, 10000, 10000});
        mProcessDependencies.reset();
        mFreezer.reset();

        // Workaround for JNI permission check in test
        Object handler = mCachedAppOptimizerUnderTest.mCompactionHandler;
        Field mapField = handler.getClass()
                .getDeclaredField("mProfileValidForMemcgMap");
        mapField.setAccessible(true);
        Boolean[] map = (Boolean[]) mapField.get(handler);
        map[CachedAppOptimizer.COMPACT_PROFILE_FULL] = true;
        map[CachedAppOptimizer.COMPACT_PROFILE_ANON] = true;
        map[CachedAppOptimizer.COMPACT_PROFILE_SOME] = true;

        // Force the system to use the freezer
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();

        // Isolated UID (e.g., 99001), Parent package UID (e.g., 10001)
        int pid = 12345;
        int isolatedUid = 99001;
        int parentUid = 10001;
        ProcessRecord app = makeProcessRecord(pid, isolatedUid, parentUid, "isolated_proc", "app1");

        // Verify freezing uses process's own isolated UID
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        assertThat(mFreezer.mLastFrozenUid).isEqualTo(isolatedUid);
        assertThat(mFreezer.mLastFrozenPid).isEqualTo(pid);
        assertThat(mFreezer.mLastFrozenState).isTrue();

        // Verify compaction uses process's own isolated UID
        mCachedAppOptimizerUnderTest.compactApp(app,
                CachedAppOptimizer.COMPACT_PROFILE_FULL, CachedAppOptimizer.COMPACT_SOURCE_APP,
                true);
        waitForHandler();
        assertThat(mProcessDependencies.mLastCompactedUid).isEqualTo(isolatedUid);
        assertThat(mProcessDependencies.mLastCompactedPid).isEqualTo(pid);
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void unfreezeWrittenBackProcess_prefetchCalled() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[]{
                0 /*total_rss*/, 0 /*file*/, 0 /*anon*/, 0 /*swap*/, 0 /*shmem*/
        });
        mProcessDependencies.setRssAfterCompaction(new long[]{
                0 /*total_rss*/, 0 /*file*/, 0 /*anon*/, 0 /*swap*/, 0 /*shmem*/
        });
        // Force the system to use the freezer
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();
        doReturn(true).when(mIMmd).supportsProcessMemoryZramOps();
        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();
        int pid = 1;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");
        // Freeze the app
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Mark as written back
        mAms.mProcessStateController.setIsZramWrittenBack(app, true);
        assertTrue(app.isZramWrittenBack());
        // Unfreeze the app
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false,
                CachedAppOptimizer.UNFREEZE_REASON_ACTIVITY);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Verify onZramWritebackStateChanged call
        verify(mAms.mProcessStateController).setIsZramWrittenBack(app, false);
        assertFalse(app.isZramWrittenBack());
        // Verify prefetch was called
        verify(mIMmd).asyncPrefetchProcessZramMemory(any());
    }

    @EnableFlags(com.android.server.am.Flags.FLAG_ENABLE_ZRAM_WRITEBACK)
    @Test
    public void unfreezeWrittenBackProcess_prefetchNotCalledForWrongReason() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[]{
                0 /*total_rss*/, 0 /*file*/, 0 /*anon*/, 0 /*swap*/, 0 /*shmem*/
        });
        mProcessDependencies.setRssAfterCompaction(new long[]{
                0 /*total_rss*/, 0 /*file*/, 0 /*anon*/, 0 /*swap*/, 0 /*shmem*/
        });
        // Force the system to use the freezer
        setFlag(CachedAppOptimizer.KEY_ZRAM_WRITEBACK_ENABLED, "true", false);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();
        doReturn(true).when(mIMmd).supportsProcessMemoryZramOps();
        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();
        int pid = 1;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");
        // Freeze the app
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Mark as written back
        mAms.mProcessStateController.setIsZramWrittenBack(app, true);
        assertTrue(app.isZramWrittenBack());
        // Unfreeze the app with a different reason
        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false,
                CachedAppOptimizer.UNFREEZE_REASON_BIND_SERVICE);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Verify onZramWritebackStateChanged call
        verify(mAms.mProcessStateController).setIsZramWrittenBack(app, false);
        assertFalse(app.isZramWrittenBack());
        // Verify prefetch was NOT called
        verify(mIMmd, never()).asyncPrefetchProcessZramMemory(any());
    }

    @Test
    public void testFrozenNotifier() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {
                    0 /*total_rss*/,
                    0 /*file*/,
                    0 /*anon*/,
                    0 /*swap*/,
                    0 /*shmem*/
                });

        // Force the system to use the freezer
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        assertTrue(mAms.isAppFreezerSupported());
        assertThat(mCachedAppOptimizerUnderTest.useFreezer()).isTrue();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");
        assertNotNull(app.mOptRecord);

        FrozenProcessListener listener = new FrozenProcessListener() {
                @Override
                public void onProcessFrozen(int pid) {
                    mFreezeCounter.countDown();
                }
                @Override
                public void onProcessUnfrozen(int pid) {
                    mFreezeCounter.countDown();
                }
            };
        mCachedAppOptimizerUnderTest.addFrozenProcessListener(app, directExecutor(), listener);

        mFreezeCounter = new CountDownLatch(2);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));

        mFreezeCounter = new CountDownLatch(2);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, false);
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
    }

    private void setFlag(String key, String value, boolean defaultValue) throws Exception {
        mCountDown = new CountDownLatch(1);
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER, key, value, defaultValue);
        assertThat(mCountDown.await(5, TimeUnit.SECONDS)).isTrue();
    }

    private void waitForHandler() {
        Idle idle = new Idle();
        mCachedAppOptimizerUnderTest.mCompactionHandler.getLooper().getQueue().addIdleHandler(idle);
        mCachedAppOptimizerUnderTest.mCompactionHandler.post(() -> { });
        idle.waitForIdle();
    }

    private void initActivityManagerService() {
        mAms.mActivityTaskManager = new ActivityTaskManagerService(mContext);
        mAms.mActivityTaskManager.initialize(null, null, mAms.mProcessStateController,
                mContext.getMainLooper());
        mAms.mProcessStateController = spy(mAms.mProcessStateController);
        mAms.mAtmInternal = spy(mAms.mActivityTaskManager.getAtmInternal());
        mAms.mPackageManagerInt = mPackageManagerInt;
    }

    private static final class Idle implements MessageQueue.IdleHandler {
        private boolean mIdle;

        @Override
        public boolean queueIdle() {
            synchronized (this) {
                mIdle = true;
                notifyAll();
            }
            return false;
        }

        public synchronized void waitForIdle() {
            while (!mIdle) {
                try {
                    // Wait with a timeout of 10s.
                    wait(10000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testCompactionFlagsValidForMemcg_fullCompaction() throws Exception {
        // Configure CAO
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        // Create a dummy app record
        int pid = 9999;
        int uid = 10001;
        ProcessRecord app = makeProcessRecord(pid, uid, uid, "test_proc", "pkg1");

        // This should call compactionFlagsValidForMemcg(3) internally.
        // With the bug fixed, it should run fine. If JNI fails, it will throw
        // IllegalArgumentException.
        synchronized (mAms.mProcLock) {
            mCachedAppOptimizerUnderTest.compactApp(app,
                    CachedAppOptimizer.COMPACT_PROFILE_FULL,
                    CachedAppOptimizer.COMPACT_SOURCE_APP,
                    true);
        }
        waitForHandler();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testCompactionFlagsValidForMemcg_allProfiles() throws Exception {
        // Configure CAO
        setFlag(CachedAppOptimizer.KEY_USE_COMPACTION, "true", true);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        // Call compactionFlagsValidForMemcg for all defined CompactProfile values
        // and ensure no native out-of-bounds exception is thrown.
        int[] profiles = {
            CachedAppOptimizer.COMPACT_PROFILE_NONE,
            CachedAppOptimizer.COMPACT_PROFILE_SOME,
            CachedAppOptimizer.COMPACT_PROFILE_ANON,
            CachedAppOptimizer.COMPACT_PROFILE_FULL
        };
        for (int profile : profiles) {
            int pid = 9999;
            int uid = 10001;
            ProcessRecord app = makeProcessRecord(pid, uid, uid,
                    "test_proc_" + CachedAppOptimizer.compactProfileToString(profile), "pkg1");

            synchronized (mAms.mProcLock) {
                mCachedAppOptimizerUnderTest.compactApp(app,
                        profile, CachedAppOptimizer.COMPACT_SOURCE_APP,
                        true);
            }
            waitForHandler();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_binderRollbackOnProcessFreezeFailure() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);
        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        mFreezer.mThrowOnProcessFreeze = true;
        CountDownLatch rollbackLatch = new CountDownLatch(1);
        mFreezer.mRollbackLatch = rollbackLatch;

        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);

        // Wait for rollback to complete
        assertTrue(rollbackLatch.await(5, TimeUnit.SECONDS));

        // Verify binder was frozen and then rolled back (unfrozen)
        assertThat(mFreezer.mFreezeBinderCallCount).isEqualTo(1);
        assertThat(mFreezer.mUnfreezeBinderCallCount).isEqualTo(1);
        assertFalse(app.mOptRecord.isFrozen());
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_rescheduleOnBinderPendingTransactions() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);

        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        // Configure fast timeouts AFTER init
        mCachedAppOptimizerUnderTest.mFreezerDebounceTimeout = 10;
        mCachedAppOptimizerUnderTest.mFreezerBinderThreshold = 2;
        mCachedAppOptimizerUnderTest.mFreezerBinderDivisor = 2;
        mCachedAppOptimizerUnderTest.mFreezerBinderOffset = 0;
        mCachedAppOptimizerUnderTest.mFreezerBinderEnabled = true;

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        mFreezer.mFreezeBinderReturnEagainCount = 1;
        mFreezeCounter = new CountDownLatch(1); // Wait for successful freeze

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                mCachedAppOptimizerUnderTest.freezeAppAsyncLSP(app);
            }
        }

        // Wait for freeze to succeed (should happen on second attempt)
        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        // Sync with handler to ensure freezeProcess has finished executing all post-JNI work
        CountDownLatch handlerLatch = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.mFreezeHandler.post(handlerLatch::countDown);
        assertTrue(handlerLatch.await(5, TimeUnit.SECONDS));

        // Verify we had 2 freeze attempts
        assertThat(mFreezer.mFreezeBinderCallCount).isEqualTo(2);
        assertTrue(app.mOptRecord.isFrozen());
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_killOnBinderPendingTransactionsExceeded() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);

        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        // Configure fast timeouts AFTER init
        mCachedAppOptimizerUnderTest.mFreezerDebounceTimeout = 10;
        mCachedAppOptimizerUnderTest.mFreezerBinderThreshold = 2;
        mCachedAppOptimizerUnderTest.mFreezerBinderDivisor = 2;
        mCachedAppOptimizerUnderTest.mFreezerBinderOffset = 0;
        mCachedAppOptimizerUnderTest.mFreezerBinderEnabled = true;

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = spy(makeProcessRecord(pid, uid, pkgUid, "p1", "app1"));
        IApplicationThread thread = mock(IApplicationThread.class);
        doReturn(thread).when(app).getThread();

        // Return EAGAIN indefinitely
        mFreezer.mFreezeBinderReturnEagainCount = 10;

        CountDownLatch killLatch = new CountDownLatch(1);
        doAnswer(invocation -> {
            killLatch.countDown();
            return null;
        }).when(app).killLocked(anyString(), anyInt(), anyInt(), anyBoolean());

        synchronized (mAms) {
            synchronized (mAms.mProcLock) {
                mCachedAppOptimizerUnderTest.freezeAppAsyncLSP(app);
            }
        }

        // Wait for kill to happen
        assertTrue(killLatch.await(5, TimeUnit.SECONDS));

        // Verify we had 3 freeze attempts (10 -> 5 -> 2 <= 2 threshold)
        assertThat(mFreezer.mFreezeBinderCallCount).isEqualTo(3);
        verify(app).killLocked(
                eq("excessive binder traffic during cached"),
                eq(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE),
                eq(ApplicationExitInfo.SUBREASON_EXCESSIVE_CPU),
                eq(true)
        );
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEZER_RELEASE_LOCK_DURING_JNI)
    public void testFreezer_forcedFreezeOnNonCachedProcess() throws Exception {
        mUseFreezer = true;
        mProcessDependencies.setRss(new long[] {0, 0, 0, 0, 0});
        DeviceConfig.setProperty(DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
                CachedAppOptimizer.KEY_USE_FREEZER, "true", false);

        mCachedAppOptimizerUnderTest.init();
        initActivityManagerService();

        int pid = 10000;
        int uid = 2;
        int pkgUid = 3;
        ProcessRecord app = makeProcessRecord(pid, uid, pkgUid, "p1", "app1");

        // Set process OOM adj to foreground (non-cached)
        MockUtils.setSetAdj(app, 0);
        MockUtils.setCurAdj(app, 0);

        mFreezeCounter = new CountDownLatch(1);
        mCachedAppOptimizerUnderTest.forceFreezeForTest(app, true);

        assertTrue(mFreezeCounter.await(5, TimeUnit.SECONDS));
        assertTrue(app.mOptRecord.isFrozen());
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
        public Freezer getFreezer() {
            return mFreezer;
        }

        @Override
        public BatteryStatsService getBatteryStatsService() {
            return mock(BatteryStatsService.class);
        }
    }

    // Test implementation for ProcessDependencies.
    private static final class TestProcessDependencies
            implements CachedAppOptimizer.ProcessDependencies {
        private long[] mRss;
        private long[] mRssAfterCompaction;
        private int mLastCompactedUid = -1;
        private int mLastCompactedPid = -1;

        @Override
        public long[] getRss(int pid) {
            return mRss;
        }

        @Override
        public void performCompaction(@CachedAppOptimizer.CompactProfile int profile, int pid)
                throws IOException {
            mRss = mRssAfterCompaction;
        }

        @Override
        public void performMemcgCompaction(
                @CachedAppOptimizer.CompactProfile int profile, int uid, int pid
        ) throws IOException {
            mLastCompactedUid = uid;
            mLastCompactedPid = pid;
            mRss = mRssAfterCompaction;
        }

        @Override
        public void performNativeCompaction(@CachedAppOptimizer.CompactProfile int profile, int pid)
                throws IOException {
            mRss = mRssAfterCompaction;
        }

        public void setRss(long[] newValues) {
            mRss = newValues;
        }

        public void setRssAfterCompaction(long[] newValues) {
            mRssAfterCompaction = newValues;
        }

        void reset() {
            mLastCompactedUid = -1;
            mLastCompactedPid = -1;
        }
    }

    // Intercept Freezer calls.
    private class TestFreezer extends Freezer {
        private int mLastFrozenPid = -1;
        private int mLastFrozenUid = -1;
        private boolean mLastFrozenState = false;
        private CountDownLatch mEnterLatch = null;
        private CountDownLatch mBlockLatch = null;

        int mFreezeBinderCallCount = 0;
        int mUnfreezeBinderCallCount = 0;
        boolean mThrowOnProcessFreeze = false;
        CountDownLatch mRollbackLatch = null;
        int mFreezeBinderReturnEagainCount = 0;

        void setLatches(CountDownLatch enterLatch, CountDownLatch blockLatch) {
            mEnterLatch = enterLatch;
            mBlockLatch = blockLatch;
        }

        @Override
        public void setProcessFrozen(int pid, int uid, boolean frozen) {
            if (mEnterLatch != null && frozen) {
                mEnterLatch.countDown();
            }
            if (mBlockLatch != null && frozen) {
                try {
                    mBlockLatch.await();
                } catch (InterruptedException e) {
                    // ignore
                }
            }
            mLastFrozenPid = pid;
            mLastFrozenUid = uid;
            mLastFrozenState = frozen;
            mFreezeCounter.countDown();
            if (mThrowOnProcessFreeze && frozen) {
                throw new RuntimeException("Simulated process freeze JNI failure");
            }
        }

        @Override
        public int freezeBinder(int pid, boolean freeze, int timeoutMs) {
            if (freeze) {
                mFreezeBinderCallCount++;
                if (mFreezeBinderReturnEagainCount > 0) {
                    mFreezeBinderReturnEagainCount--;
                    return -11; // -EAGAIN
                }
            } else {
                mUnfreezeBinderCallCount++;
                if (mRollbackLatch != null) {
                    mRollbackLatch.countDown();
                }
            }
            return 0;
        }

        @Override
        public int getBinderFreezeInfo(int pid) {
            return 0;
        }

        @Override
        public boolean isFreezerSupported() {
            return mUseFreezer;
        }

        void reset() {
            mLastFrozenPid = -1;
            mLastFrozenUid = -1;
            mLastFrozenState = false;
            mEnterLatch = null;
            mBlockLatch = null;
            mFreezeBinderCallCount = 0;
            mUnfreezeBinderCallCount = 0;
            mThrowOnProcessFreeze = false;
            mRollbackLatch = null;
            mFreezeBinderReturnEagainCount = 0;
        }
    }
}
