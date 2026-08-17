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

package com.android.server.tv;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Tests for {@link TvInputManagerService}.
 */
@SmallTest
@RunWith(JUnit4.class)
public class TvInputManagerServiceTest {

    @Mock
    private Context mContext;

    @Mock
    private PackageManager mPackageManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
    }

    @Test
    public void testIsServiceSingleUser_returnsFalseWhenFlagNotSet() throws Exception {
        ComponentName component = new ComponentName("com.example", "Service");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.flags = 0;
        when(mPackageManager.getServiceInfo(eq(component), anyInt())).thenReturn(serviceInfo);

        assertThat(TvInputManagerService.isServiceSingleUser(mContext, component)).isFalse();
    }

    @Test
    public void testIsServiceSingleUser_returnsFalseWhenPermissionNotGranted() throws Exception {
        ComponentName component = new ComponentName("com.example", "Service");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.flags = ServiceInfo.FLAG_SINGLE_USER;
        when(mPackageManager.getServiceInfo(eq(component), anyInt())).thenReturn(serviceInfo);
        when(mPackageManager.checkPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                eq(component.getPackageName())))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThat(TvInputManagerService.isServiceSingleUser(mContext, component)).isFalse();
    }

    @Test
    public void testIsServiceSingleUser_returnsTrueWhenFlagAndPermissionSet() throws Exception {
        ComponentName component = new ComponentName("com.example", "Service");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.flags = ServiceInfo.FLAG_SINGLE_USER;
        when(mPackageManager.getServiceInfo(eq(component), anyInt())).thenReturn(serviceInfo);
        when(mPackageManager.checkPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS),
                eq(component.getPackageName())))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        assertThat(TvInputManagerService.isServiceSingleUser(mContext, component)).isTrue();
    }
}
