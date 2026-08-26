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

package com.android.server.job.controllers;

import static android.app.job.JobInfo.NETWORK_TYPE_ANY;
import static android.app.job.JobInfo.NETWORK_TYPE_NONE;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.server.job.controllers.FlexibilityController.FLEXIBLE_CONSTRAINTS;
import static com.android.server.job.controllers.FlexibilityController.SYSTEM_WIDE_FLEXIBLE_CONSTRAINTS;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_BATTERY_NOT_LOW;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_CHARGING;
import static com.android.server.job.controllers.JobStatus.CONSTRAINT_CONNECTIVITY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.AppGlobals;
import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.telephony.TelephonyManager;

import com.android.server.LocalServices;
import com.android.server.job.Flags;
import com.android.server.job.JobSchedulerInternal;
import com.android.server.job.JobSchedulerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import java.util.concurrent.Executor;

@SuppressWarnings("GuardedBy")
public class FlexibilityControllerFlagTest {
    private static final String SOURCE_PACKAGE = "com.android.frameworks.mockingservicestests";
    private static final int SOURCE_USER_ID = 0;

    private MockitoSession mMockingSession;
    private FlexibilityController mFlexibilityController;
    private DeviceConfig.Properties.Builder mDeviceConfigPropertiesBuilder;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private AlarmManager mAlarmManager;
    @Mock
    private Context mContext;
    @Mock
    private JobSchedulerService mJobSchedulerService;
    @Mock
    private PrefetchController mPrefetchController;
    @Mock
    private TelephonyManager mTelephonyManager;
    @Mock
    private IPackageManager mIPackageManager;
    @Mock
    private PackageManager mPackageManager;

    @Before
    public void setup() throws Exception {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .spyStatic(DeviceConfig.class)
                .mockStatic(AppGlobals.class)
                .startMocking();
        // Called in StateController constructor.
        when(mJobSchedulerService.getTestableContext()).thenReturn(mContext);
        when(mJobSchedulerService.getLock()).thenReturn(mJobSchedulerService);
        when(mJobSchedulerService.getConstants()).thenReturn(
                mock(JobSchedulerService.Constants.class));
        // Called in FlexibilityController constructor.
        when(mContext.getMainLooper()).thenReturn(Looper.getMainLooper());
        when(mContext.getSystemService(Context.ALARM_SERVICE)).thenReturn(mAlarmManager);
        doNothing().when(mAlarmManager).setExact(anyInt(), anyLong(), anyString(), any(), any());
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.hasSystemFeature(
                PackageManager.FEATURE_AUTOMOTIVE)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_EMBEDDED)).thenReturn(false);

        // Used in FlexibilityController.FcConstants.
        doAnswer((Answer<Void>) invocationOnMock -> null)
                .when(() -> DeviceConfig.addOnPropertiesChangedListener(
                        anyString(), any(Executor.class),
                        any(DeviceConfig.OnPropertiesChangedListener.class)));
        mDeviceConfigPropertiesBuilder =
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_JOB_SCHEDULER);
        doAnswer(
                (Answer<DeviceConfig.Properties>) invocationOnMock
                        -> mDeviceConfigPropertiesBuilder.build())
                .when(() -> DeviceConfig.getProperties(
                        eq(DeviceConfig.NAMESPACE_JOB_SCHEDULER), ArgumentMatchers.<String>any()));
        // Used in FlexibilityController.SpecialAppTracker.
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(mTelephonyManager);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION))
                .thenReturn(true);
        // Used in JobStatus.
        doReturn(mIPackageManager).when(AppGlobals::getPackageManager);
        // Used in JobStatus.
        LocalServices.removeServiceForTest(JobSchedulerInternal.class);
        LocalServices.addService(JobSchedulerInternal.class, mock(JobSchedulerInternal.class));

        // Initialize real objects.
        mFlexibilityController = new FlexibilityController(mJobSchedulerService,
                mPrefetchController);
        mFlexibilityController.startTrackingLocked();
    }

    @After
    public void teardown() {
        LocalServices.removeServiceForTest(JobSchedulerInternal.class);
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    private static JobInfo.Builder createJob(int id) {
        return new JobInfo.Builder(id, new ComponentName("foo", "bar"));
    }

    private JobStatus createJobStatus(String testTag, JobInfo.Builder job) {
        JobInfo jobInfo = job.build();
        JobStatus js = JobStatus.createFromJobInfo(
                jobInfo, 1000, SOURCE_PACKAGE, SOURCE_USER_ID, "FCTest", testTag);
        if (js.hasFlexibilityConstraint()) {
            synchronized (mFlexibilityController.mLock) {
                js.setNumAppliedFlexibleConstraints(Integer.bitCount(
                        mFlexibilityController.getRelevantAppliedConstraintsLocked(js)));
            }
        }
        return js;
    }

    @Test
    @DisableFlags({
        Flags.FLAG_FLEX_EVERYTHING,
        Flags.FLAG_FLEX_PREFERRED_CONNECTIVITY_ORIENTED
    })
    @EnableFlags(Flags.FLAG_FLEX_CHARGING_ORIENTED)
    public void testFlags_chargingOriented() {
        assertTrue(mFlexibilityController.isEnabled());

        JobStatus connJs = createJobStatus("testFlags_chargingOriented",
                createJob(0).setRequiredNetworkType(NETWORK_TYPE_ANY));
        JobStatus nonConnJs = createJobStatus("testFlags_chargingOriented",
                createJob(1).setRequiredNetworkType(NETWORK_TYPE_NONE));

        assertEquals(2, connJs.getNumAppliedFlexibleConstraints());
        assertEquals(2, nonConnJs.getNumAppliedFlexibleConstraints());

        synchronized (mFlexibilityController.mLock) {
            assertEquals(CONSTRAINT_CHARGING | CONSTRAINT_BATTERY_NOT_LOW,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(connJs));
            assertEquals(CONSTRAINT_CHARGING | CONSTRAINT_BATTERY_NOT_LOW,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(nonConnJs));
        }
    }

    @Test
    @DisableFlags({
        Flags.FLAG_FLEX_EVERYTHING,
        Flags.FLAG_FLEX_CHARGING_ORIENTED
    })
    @EnableFlags(Flags.FLAG_FLEX_PREFERRED_CONNECTIVITY_ORIENTED)
    public void testFlags_preferredConnectivityOriented() {
        assertTrue(mFlexibilityController.isEnabled());

        JobStatus connJs = createJobStatus("testFlags_preferredConnectivityOriented",
                createJob(0).setRequiredNetworkType(NETWORK_TYPE_ANY));
        JobStatus nonConnJs = createJobStatus("testFlags_preferredConnectivityOriented",
                createJob(1).setRequiredNetworkType(NETWORK_TYPE_NONE));

        assertEquals(2, connJs.getNumAppliedFlexibleConstraints());
        assertEquals(1, nonConnJs.getNumAppliedFlexibleConstraints());

        synchronized (mFlexibilityController.mLock) {
            assertEquals(CONSTRAINT_CONNECTIVITY | CONSTRAINT_BATTERY_NOT_LOW,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(connJs));
            assertEquals(CONSTRAINT_BATTERY_NOT_LOW,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(nonConnJs));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_FLEX_EVERYTHING)
    public void testFlags_everything() {
        assertTrue(mFlexibilityController.isEnabled());

        JobStatus connJs = createJobStatus("testFlags_everything",
                createJob(0).setRequiredNetworkType(NETWORK_TYPE_ANY));
        JobStatus nonConnJs = createJobStatus("testFlags_everything",
                createJob(1).setRequiredNetworkType(NETWORK_TYPE_NONE));

        assertEquals(4, connJs.getNumAppliedFlexibleConstraints());
        assertEquals(3, nonConnJs.getNumAppliedFlexibleConstraints());

        synchronized (mFlexibilityController.mLock) {
            assertEquals(FLEXIBLE_CONSTRAINTS,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(connJs));
            assertEquals(SYSTEM_WIDE_FLEXIBLE_CONSTRAINTS,
                    mFlexibilityController.getRelevantAppliedConstraintsLocked(nonConnJs));
        }
    }

    @Test
    @DisableFlags({
        Flags.FLAG_FLEX_EVERYTHING,
        Flags.FLAG_FLEX_CHARGING_ORIENTED,
        Flags.FLAG_FLEX_PREFERRED_CONNECTIVITY_ORIENTED
    })
    public void testFlags_control() {
        assertFalse(mFlexibilityController.isEnabled());

        JobStatus connJs = createJobStatus("testFlags_control",
                createJob(0).setRequiredNetworkType(NETWORK_TYPE_ANY));
        JobStatus nonConnJs = createJobStatus("testFlags_control",
                createJob(1).setRequiredNetworkType(NETWORK_TYPE_NONE));

        assertEquals(0, connJs.getNumAppliedFlexibleConstraints());
        assertEquals(0, nonConnJs.getNumAppliedFlexibleConstraints());
    }

    @Test
    @EnableFlags(Flags.FLAG_FLEX_EVERYTHING)
    public void testEmergencyKillSwitch() {
        assertTrue(mFlexibilityController.isEnabled());

        // Simulate Emergency Kill Switch push via DeviceConfig setting fc_applied_constraints = 0
        synchronized (mFlexibilityController.mLock) {
            mFlexibilityController.prepareForUpdatedConstantsLocked();
            mDeviceConfigPropertiesBuilder.setInt(
                    FlexibilityController.FcConfig.KEY_APPLIED_CONSTRAINTS, 0);
            mFlexibilityController.processConstantLocked(
                    mDeviceConfigPropertiesBuilder.build(),
                    FlexibilityController.FcConfig.KEY_APPLIED_CONSTRAINTS);
            mFlexibilityController.onConstantsUpdatedLocked();
        }

        // FlexibilityController should now be disabled dynamically without a reboot
        assertFalse(mFlexibilityController.isEnabled());

        // Restore fc_applied_constraints back to default
        synchronized (mFlexibilityController.mLock) {
            mFlexibilityController.prepareForUpdatedConstantsLocked();
            mDeviceConfigPropertiesBuilder.setInt(
                    FlexibilityController.FcConfig.KEY_APPLIED_CONSTRAINTS,
                    FlexibilityController.FcConfig.DEFAULT_APPLIED_CONSTRAINTS);
            mFlexibilityController.processConstantLocked(
                    mDeviceConfigPropertiesBuilder.build(),
                    FlexibilityController.FcConfig.KEY_APPLIED_CONSTRAINTS);
            mFlexibilityController.onConstantsUpdatedLocked();
        }

        assertTrue(mFlexibilityController.isEnabled());
    }
}
