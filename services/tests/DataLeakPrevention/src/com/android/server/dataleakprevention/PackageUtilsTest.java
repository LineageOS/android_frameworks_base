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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Process;
import android.os.UserHandle;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

/** Unit tests for {@link PackageUtils}. */
@RunWith(AndroidJUnit4.class)
public class PackageUtilsTest {

    private static final int APP_UID = Process.FIRST_APPLICATION_UID + 100;

    @Mock private PackageManager mPackageManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testIsSystemUidOrSystemApp_systemUid_returnsTrue() throws NameNotFoundException {
        assertThat(PackageUtils.isSystemUidOrSystemApp(mPackageManager, Process.SYSTEM_UID, null))
                .isTrue();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_rootUid_returnsTrue() throws NameNotFoundException {
        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager, Process.ROOT_UID, new String[0]))
                .isTrue();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_shellUid_returnsTrue() throws NameNotFoundException {
        String[] packages = new String[] {"com.example.package"};
        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager, Process.SHELL_UID, packages))
                .isTrue();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_multiUserSystemUid_returnsTrue()
            throws NameNotFoundException {
        int multiUserSystemUid = UserHandle.getUid(10, Process.SYSTEM_UID);
        assertThat(PackageUtils.isSystemUidOrSystemApp(mPackageManager, multiUserSystemUid, null))
                .isTrue();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_nullPackages_returnsFalse()
            throws NameNotFoundException {
        assertThat(PackageUtils.isSystemUidOrSystemApp(mPackageManager, APP_UID, null)).isFalse();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_emptyPackages_returnsFalse()
            throws NameNotFoundException {
        assertThat(PackageUtils.isSystemUidOrSystemApp(mPackageManager, APP_UID, new String[0]))
                .isFalse();
        verify(mPackageManager, never()).getApplicationInfo(anyString(), anyInt());
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_systemApp_returnsTrue()
            throws NameNotFoundException {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        when(mPackageManager.getApplicationInfo(eq("com.example.system"), eq(0)))
                .thenReturn(appInfo);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager, APP_UID, new String[] {"com.example.system"}))
                .isTrue();
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_updatedSystemApp_returnsTrue()
            throws NameNotFoundException {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
        when(mPackageManager.getApplicationInfo(eq("com.example.updatedsystem"), eq(0)))
                .thenReturn(appInfo);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager,
                                APP_UID,
                                new String[] {"com.example.updatedsystem"}))
                .isTrue();
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_userApp_returnsFalse()
            throws NameNotFoundException {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = 0;
        when(mPackageManager.getApplicationInfo(eq("com.example.user"), eq(0))).thenReturn(appInfo);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager, APP_UID, new String[] {"com.example.user"}))
                .isFalse();
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_multiplePackagesOneSystemApp_returnsTrue()
            throws NameNotFoundException {
        ApplicationInfo userAppInfo = new ApplicationInfo();
        userAppInfo.flags = 0;
        ApplicationInfo systemAppInfo = new ApplicationInfo();
        systemAppInfo.flags = ApplicationInfo.FLAG_SYSTEM;

        when(mPackageManager.getApplicationInfo(eq("com.example.user"), eq(0)))
                .thenReturn(userAppInfo);
        when(mPackageManager.getApplicationInfo(eq("com.example.system"), eq(0)))
                .thenReturn(systemAppInfo);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager,
                                APP_UID,
                                new String[] {"com.example.user", "com.example.system"}))
                .isTrue();
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_nameNotFoundException_returnsFalse()
            throws NameNotFoundException {
        when(mPackageManager.getApplicationInfo(anyString(), eq(0)))
                .thenThrow(new NameNotFoundException());

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager,
                                APP_UID,
                                new String[] {"com.example.missing1", "com.example.missing2"}))
                .isFalse();
    }

    @Test
    public void testIsSystemUidOrSystemApp_notFoundThenSystemApp_returnsTrue()
            throws NameNotFoundException {
        ApplicationInfo systemAppInfo = new ApplicationInfo();
        systemAppInfo.flags = ApplicationInfo.FLAG_SYSTEM;

        when(mPackageManager.getApplicationInfo(eq("com.example.missing"), eq(0)))
                .thenThrow(new NameNotFoundException());
        when(mPackageManager.getApplicationInfo(eq("com.example.system"), eq(0)))
                .thenReturn(systemAppInfo);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager,
                                APP_UID,
                                new String[] {"com.example.missing", "com.example.system"}))
                .isTrue();
    }

    @Test
    public void testIsSystemUidOrSystemApp_appUid_nullApplicationInfo_returnsFalse()
            throws NameNotFoundException {
        when(mPackageManager.getApplicationInfo(eq("com.example.nullapp"), eq(0))).thenReturn(null);

        assertThat(
                        PackageUtils.isSystemUidOrSystemApp(
                                mPackageManager, APP_UID, new String[] {"com.example.nullapp"}))
                .isFalse();
    }

    @Test
    public void testGetPackagesForUids_nullUids_returnsEmptyList() {
        assertThat(PackageUtils.getPackagesForUids(mPackageManager, null)).isEmpty();
        verify(mPackageManager, never()).getPackagesForUid(anyInt());
    }

    @Test
    public void testGetPackagesForUids_emptyUids_returnsEmptyList() {
        assertThat(PackageUtils.getPackagesForUids(mPackageManager, List.of())).isEmpty();
        verify(mPackageManager, never()).getPackagesForUid(anyInt());
    }

    @Test
    public void testGetPackagesForUids_validUids_returnsPackages() {
        int uid1 = APP_UID;
        int uid2 = APP_UID + 1;
        when(mPackageManager.getPackagesForUid(uid1)).thenReturn(new String[] {"com.example.app1"});
        when(mPackageManager.getPackagesForUid(uid2))
                .thenReturn(new String[] {"com.example.app2", "com.example.app3"});

        assertThat(PackageUtils.getPackagesForUids(mPackageManager, List.of(uid1, uid2)))
                .containsExactly("com.example.app1", "com.example.app2", "com.example.app3")
                .inOrder();
    }

    @Test
    public void testGetPackagesForUids_packagesNullForSomeUid_skipsNullPackages() {
        int uid1 = APP_UID;
        int uid2 = APP_UID + 1;
        when(mPackageManager.getPackagesForUid(uid1)).thenReturn(new String[] {"com.example.app1"});
        when(mPackageManager.getPackagesForUid(uid2)).thenReturn(null);

        assertThat(PackageUtils.getPackagesForUids(mPackageManager, List.of(uid1, uid2)))
                .containsExactly("com.example.app1");
    }
}
