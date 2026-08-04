/**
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

package com.android.server.profcollect;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.DeviceConfig;
import android.provider.Settings;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class ProfcollectForwardingServiceTest {

    @Mock
    private Context mContext;
    @Mock
    private ContentResolver mContentResolver;

    private MockitoSession mMockitoSession;

    @Before
    public void setUp() {
        mMockitoSession = mockitoSession()
                .initMocks(this)
                .spyStatic(ProfcollectForwardingService.class)
                .mockStatic(DeviceConfig.class)
                .mockStatic(Settings.Global.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testShouldStartService_disabled() {
        doReturn(false).when(() -> DeviceConfig.getBoolean(
                eq(DeviceConfig.NAMESPACE_PROFCOLLECT_NATIVE_BOOT), eq("enabled"), anyBoolean()));

        assertThat(ProfcollectForwardingService.shouldStartService(mContext)).isFalse();
    }

    @Test
    public void testShouldStartService_enabled_optedIn() {
        doReturn(true).when(() -> DeviceConfig.getBoolean(
                eq(DeviceConfig.NAMESPACE_PROFCOLLECT_NATIVE_BOOT), eq("enabled"), anyBoolean()));
        doReturn(1).when(() -> Settings.Global.getInt(
                eq(mContentResolver),
                eq(Settings.Global.USAGE_AND_DIAGNOSTICS_ENABLED),
                anyInt()));
        doReturn(false).when(ProfcollectForwardingService::isDebuggableBuild);

        assertThat(ProfcollectForwardingService.shouldStartService(mContext)).isTrue();
    }

    @Test
    public void testShouldStartService_enabled_debuggable_notOptedIn() {
        doReturn(true).when(() -> DeviceConfig.getBoolean(
                eq(DeviceConfig.NAMESPACE_PROFCOLLECT_NATIVE_BOOT), eq("enabled"), anyBoolean()));
        doReturn(0).when(() -> Settings.Global.getInt(
                eq(mContentResolver),
                eq(Settings.Global.USAGE_AND_DIAGNOSTICS_ENABLED),
                anyInt()));
        doReturn(true).when(ProfcollectForwardingService::isDebuggableBuild);

        assertThat(ProfcollectForwardingService.shouldStartService(mContext)).isTrue();
    }

    @Test
    public void testShouldStartService_enabled_nonDebuggable_notOptedIn() {
        doReturn(true).when(() -> DeviceConfig.getBoolean(
                eq(DeviceConfig.NAMESPACE_PROFCOLLECT_NATIVE_BOOT), eq("enabled"), anyBoolean()));
        doReturn(0).when(() -> Settings.Global.getInt(
                eq(mContentResolver),
                eq(Settings.Global.USAGE_AND_DIAGNOSTICS_ENABLED),
                anyInt()));
        doReturn(false).when(ProfcollectForwardingService::isDebuggableBuild);

        assertThat(ProfcollectForwardingService.shouldStartService(mContext)).isFalse();
    }

}
