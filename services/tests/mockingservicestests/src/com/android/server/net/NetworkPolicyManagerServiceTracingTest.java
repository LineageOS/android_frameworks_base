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

package com.android.server.net;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.AppOpsManager;
import android.app.IActivityManager;
import android.app.usage.NetworkStatsManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.IPackageManager;
import android.os.INetworkManagementService;
import android.os.PerfettoCategories;
import android.os.PowerExemptionManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.telephony.CarrierConfigManager;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.internal.dev.perfetto.sdk.PerfettoTrackEventBuilder;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.io.File;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

public class NetworkPolicyManagerServiceTracingTest {
    private MockitoSession mMockingSession;

    @Mock private Context mMockContext;
    @Mock private Context mMockUserAllContext;
    @Mock private ContentResolver mMockContentResolver;
    @Mock private IActivityManager mMockActivityManager;
    @Mock private INetworkManagementService mMockNetworkManager;
    @Mock private IPackageManager mMockIPm;
    @Mock private PowerExemptionManager mMockPowerExemptionManager;
    @Mock private AppOpsManager mMockAppOps;
    @Mock private NetworkStatsManager mMockNetworkStats;
    @Mock private UserManager mMockUserManager;
    @Mock private CarrierConfigManager mMockCarrierConfigManager;
    @Mock private NetworkPolicyManagerService.Dependencies mMockDeps;

    private NetworkPolicyManagerService mService;
    private File mTestDir;

    @Rule public TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    @Before
    public void setUp() throws Exception {
        mMockingSession =
                mockitoSession()
                        .initMocks(this)
                        .mockStatic(PerfettoTrace.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();

        // Context mocks setup
        doReturn(mMockPowerExemptionManager)
                .when(mMockContext)
                .getSystemService(PowerExemptionManager.class);
        doReturn(new int[0]).when(mMockPowerExemptionManager).getAllowListedAppIds(anyBoolean());
        doReturn(mMockUserAllContext)
                .when(mMockContext)
                .createContextAsUser(any(UserHandle.class), anyInt());
        doReturn(mMockContentResolver).when(mMockContext).getContentResolver();
        doReturn(mMockAppOps).when(mMockContext).getSystemService(AppOpsManager.class);
        doReturn(mMockNetworkStats).when(mMockContext).getSystemService(NetworkStatsManager.class);
        doReturn(mMockUserManager).when(mMockContext).getSystemService(Context.USER_SERVICE);
        doReturn(mMockCarrierConfigManager)
                .when(mMockContext)
                .getSystemService(CarrierConfigManager.class);

        mTestDir = mTemporaryFolder.newFolder();

        Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

        mService =
                new NetworkPolicyManagerService(
                        mMockContext,
                        mMockActivityManager,
                        mMockNetworkManager,
                        mMockIPm,
                        clock,
                        mTestDir,
                        false,
                        mMockDeps);
        mService = Mockito.spy(mService);
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    @Test
    public void testUpdateNetworkEnabledNL_Logging() throws Exception {
        final PerfettoTrackEventBuilder mockBuilder =
                mock(PerfettoTrackEventBuilder.class, Mockito.RETURNS_SELF);

        // Enable tracing via helper spy
        doReturn(true).when(mService).isPerfettoTracingEnabled();

        // Mock PerfettoTrace.begin
        ExtendedMockito.doReturn(mockBuilder)
                .when(
                        () ->
                                PerfettoTrace.begin(
                                        eq(PerfettoCategories.NET_POLICY_CATEGORY),
                                        eq("updateNetworkEnabledNL")));

        // Mock PerfettoTrace.end
        ExtendedMockito.doReturn(mockBuilder)
                .when(() -> PerfettoTrace.end(eq(PerfettoCategories.NET_POLICY_CATEGORY)));

        // Call the method. We need to acquire the lock.
        synchronized (mService.mNetworkPoliciesSecondLock) {
            mService.updateNetworkEnabledNL("test_source");
        }

        // Verify that PerfettoTrace.begin was called with correct args
        ExtendedMockito.verify(
                () ->
                        PerfettoTrace.begin(
                                eq(PerfettoCategories.NET_POLICY_CATEGORY),
                                eq("updateNetworkEnabledNL")));

        // Verify that addArg("src", "test_source") was called on the builder
        verify(mockBuilder).addArg("src", "test_source");

        // Verify emit() was called (for begin and end)
        verify(mockBuilder, times(2)).emit();

        // Verify PerfettoTrace.end was called
        ExtendedMockito.verify(() -> PerfettoTrace.end(eq(PerfettoCategories.NET_POLICY_CATEGORY)));
    }
}
