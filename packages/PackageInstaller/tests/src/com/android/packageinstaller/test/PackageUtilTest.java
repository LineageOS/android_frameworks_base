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

package com.android.packageinstaller.test;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

import com.android.packageinstaller.v2.model.PackageUtil;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class PackageUtilTest {

    private static final int CALLING_UID = 10001;
    private static final String CALLING_PACKAGE_NAME = "com.example.store";

    private Context mContext;
    private PackageManager mPackageManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mPackageManager = mock(PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
    }

    @Test
    public void isInstallPermissionGrantedOrRequested_trustedSource_returnsTrue() {
        // When source is trusted (e.g. Registered App Store or privileged app),
        // it should immediately return true without checking package manager.
        boolean result = PackageUtil.isInstallPermissionGrantedOrRequested(
                mContext, CALLING_UID, /* isTrustedSource= */ true);

        assertThat(result).isTrue();
        verify(mPackageManager, never()).getPackagesForUid(anyInt());
    }

    @Test
    public void isInstallPermissionGrantedOrRequested_notTrustedSource_invalidUid_returnsFalse() {
        when(mPackageManager.getPackagesForUid(Process.INVALID_UID)).thenReturn(null);

        boolean result = PackageUtil.isInstallPermissionGrantedOrRequested(
                mContext, Process.INVALID_UID, /* isTrustedSource= */ false);

        assertThat(result).isFalse();
    }

    @Test
    public void isInstallPermissionGrantedOrRequested_notTrusted_hasPermission_returnsTrue()
            throws Exception {
        when(mPackageManager.getPackagesForUid(CALLING_UID))
                .thenReturn(new String[]{CALLING_PACKAGE_NAME});

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.targetSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        when(mPackageManager.getApplicationInfo(eq(CALLING_PACKAGE_NAME), anyInt()))
                .thenReturn(appInfo);

        PackageInfo packageInfo = new PackageInfo();
        packageInfo.requestedPermissions = new String[]{
                Manifest.permission.REQUEST_INSTALL_PACKAGES
        };
        when(mPackageManager.getPackageInfo(
                eq(CALLING_PACKAGE_NAME), eq(PackageManager.GET_PERMISSIONS)))
                .thenReturn(packageInfo);

        boolean result = PackageUtil.isInstallPermissionGrantedOrRequested(
                mContext, CALLING_UID, /* isTrustedSource= */ false);

        assertThat(result).isTrue();
    }

    @Test
    public void isInstallPermissionGrantedOrRequested_notTrusted_noPermission_returnsFalse()
            throws Exception {
        when(mPackageManager.getPackagesForUid(CALLING_UID))
                .thenReturn(new String[]{CALLING_PACKAGE_NAME});

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.targetSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        when(mPackageManager.getApplicationInfo(eq(CALLING_PACKAGE_NAME), anyInt()))
                .thenReturn(appInfo);

        PackageInfo packageInfo = new PackageInfo();
        packageInfo.requestedPermissions = new String[]{Manifest.permission.INTERNET};
        when(mPackageManager.getPackageInfo(
                eq(CALLING_PACKAGE_NAME), eq(PackageManager.GET_PERMISSIONS)))
                .thenReturn(packageInfo);

        boolean result = PackageUtil.isInstallPermissionGrantedOrRequested(
                mContext, CALLING_UID, /* isTrustedSource= */ false);

        assertThat(result).isFalse();
    }
}
