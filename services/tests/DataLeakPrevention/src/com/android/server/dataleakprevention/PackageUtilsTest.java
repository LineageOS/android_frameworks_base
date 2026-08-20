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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.List;

/** Unit tests for {@link PackageUtils}. */
@RunWith(AndroidJUnit4.class)
public class PackageUtilsTest {

    private static final int APP_UID = Process.FIRST_APPLICATION_UID + 100;

    @Mock private PackageManager mPackageManager;
    @Mock private Context mContext;
    @Mock private ContentResolver mContentResolver;
    @Mock private Cursor mCursor;

    private MockitoSession mMockitoSession;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mMockitoSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(MediaStore.class)
                        .mockStatic(MediaStore.Downloads.class)
                        .mockStatic(DocumentsContract.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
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
    public void testResolveOwnerPackageName_nullUri_returnsNull() {
        assertThat(PackageUtils.resolveOwnerPackageName(mContext, null)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_nullAuthority_returnsNull() {
        Uri uri = Uri.parse("file:///sdcard/test.txt");
        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_authorityWithUserId_stripsUserIdAndResolves() {
        Uri uri = Uri.parse("content://10@com.example.provider/path");
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.example.owner";
        when(mPackageManager.resolveContentProvider(eq("com.example.provider"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.owner");
    }

    @Test
    public void testResolveOwnerPackageName_normalContentProvider_resolved_returnsPackageName() {
        Uri uri = Uri.parse("content://com.example.provider/path");
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.example.owner";
        when(mPackageManager.resolveContentProvider(eq("com.example.provider"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.owner");
    }

    @Test
    public void testResolveOwnerPackageName_normalContentProvider_unresolved_returnsNull() {
        Uri uri = Uri.parse("content://com.example.provider/path");
        when(mPackageManager.resolveContentProvider(eq("com.example.provider"), eq(0)))
                .thenReturn(null);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_querySuccess_returnsOwnerPackage() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.mediaowner");

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryEmptyCursor_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(false);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryThrowsException_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Query failed"));

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaDocProvider_getMediaUriSuccess() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:123");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(uri)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.mediaowner");

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
    }

    @Test
    public void testResolveOwnerPackageName_mediaDocProvider_getMediaUriThrows_fallsBack() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:123");
        ExtendedMockito.doThrow(new RuntimeException("getMediaUri failed"))
                .when(() -> MediaStore.getMediaUri(any(), eq(uri)));
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.android.providers.media";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.media.documents"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.android.providers.media");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_msfDocId_returnsOwner() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msf:100");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/100");
        ExtendedMockito.doReturn("msf:100").when(() -> DocumentsContract.getDocumentId(eq(uri)));
        ExtendedMockito.doReturn(mediaUri)
                .when(
                        () ->
                                MediaStore.Downloads.getContentUri(
                                        eq(MediaStore.VOLUME_EXTERNAL), eq(100L)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_msdDocId_returnsOwner() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msd:200");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/200");
        ExtendedMockito.doReturn("msd:200").when(() -> DocumentsContract.getDocumentId(eq(uri)));
        ExtendedMockito.doReturn(mediaUri)
                .when(
                        () ->
                                MediaStore.Downloads.getContentUri(
                                        eq(MediaStore.VOLUME_EXTERNAL), eq(200L)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_otherDocId_fallsBack() {
        Uri uri =
                Uri.parse("content://com.android.providers.downloads.documents/document/other:300");
        ExtendedMockito.doReturn("other:300").when(() -> DocumentsContract.getDocumentId(eq(uri)));
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.android.providers.downloads";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.downloads.documents"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.android.providers.downloads");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_getDocIdThrows_fallsBack() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msf:100");
        ExtendedMockito.doThrow(new RuntimeException("getDocumentId failed"))
                .when(() -> DocumentsContract.getDocumentId(eq(uri)));
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.android.providers.downloads";
        when(mPackageManager.resolveContentProvider(
                        eq("com.android.providers.downloads.documents"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(PackageUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.android.providers.downloads");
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
