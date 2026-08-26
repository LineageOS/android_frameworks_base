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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.platform.test.annotations.Presubmit;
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

import java.io.File;

/** Tests for {@link ContentUriUtils}. */
@RunWith(AndroidJUnit4.class)
@Presubmit
public class ContentUriUtilsTest {

    private static final String TEST_APP_PACKAGE = "com.example.app";
    private static final String TEST_AUTHORITY = "com.example.app.provider";
    private static final StorageVolume TEST_PRIMARY_STORAGE_VOLUME = mock(StorageVolume.class);

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private StorageManager mStorageManager;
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
                        .mockStatic(MediaStore.Files.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
        when(mContext.getSystemService(StorageManager.class)).thenReturn(mStorageManager);
        when(mStorageManager.getPrimaryStorageVolume()).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testResolveOwnerPackageName_nullUri_returnsNull() {
        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, null)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_nullAuthority_returnsNull() {
        Uri uri = Uri.parse("file:///sdcard/test.txt");
        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_emptyAuthority_returnsNull() {
        Uri uri = Uri.parse("content:///path/without/authority");
        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_authorityWithUserId_stripsUserIdAndResolves() {
        Uri uri = Uri.parse("content://10@com.example.provider/path");
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.example.owner";
        when(mPackageManager.resolveContentProvider(eq("com.example.provider"), eq(0)))
                .thenReturn(providerInfo);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.owner");
    }

    @Test
    public void testResolveOwnerPackageName_normalContentProvider_resolved_returnsPackageName() {
        Uri uri = Uri.parse("content://" + TEST_AUTHORITY + "/path");
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = TEST_APP_PACKAGE;
        when(mPackageManager.resolveContentProvider(eq(TEST_AUTHORITY), eq(0)))
                .thenReturn(providerInfo);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo(TEST_APP_PACKAGE);
    }

    @Test
    public void testResolveOwnerPackageName_normalContentProvider_unresolved_returnsNull() {
        Uri uri = Uri.parse("content://unknown.authority/path");
        when(mPackageManager.resolveContentProvider(eq("unknown.authority"), eq(0)))
                .thenReturn(null);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_querySuccess_returnsOwnerPackage() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.mediaowner");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryNullCursor_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(null);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryEmptyCursor_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(false);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryEmptyOwnerName_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaAuthority_queryThrowsException_returnsNull() {
        Uri uri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(uri), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Query failed"));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void
            testResolveOwnerPackageName_mediaAuthority_withQueryParams_stripsQueryAndReturnsOwner() {
        Uri uri =
                Uri.parse(
                        "content://" + MediaStore.AUTHORITY + "/external/images/media/123?limit=0");
        Uri strippedUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        when(mContentResolver.query(eq(strippedUri), any(), any(), any(), any()))
                .thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.mediaowner");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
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

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
    }

    @Test
    public void testResolveOwnerPackageName_mediaDocProvider_getMediaUriNull_returnsNull() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:123");
        ExtendedMockito.doReturn(null).when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_mediaDocProvider_getMediaUriThrows_returnsNull() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:123");
        ExtendedMockito.doThrow(new RuntimeException("getMediaUri failed"))
                .when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void
            testResolveOwnerPackageName_mediaDocProvider_withQueryParams_stripsQueryAndReturnsOwner() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.media.documents/document/image:123?limit=0#frag");
        Uri strippedUri =
                Uri.parse("content://com.android.providers.media.documents/document/image:123");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/123");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.getMediaUri(any(), eq(strippedUri)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.mediaowner");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.mediaowner");
    }

    @Test
    public void
            testResolveOwnerPackageName_externalStorageDocProvider_withQueryParams_stripsQueryAndReturnsOwner() {
        Uri uri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/primary:DCIM/Camera/IMG_001.jpg?limit=0#frag");
        Uri strippedUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/primary:DCIM/Camera/IMG_001.jpg");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/456");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.getMediaUri(any(), eq(strippedUri)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.camera");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.camera");
    }

    @Test
    public void testResolveOwnerPackageName_externalStorageDocProvider_getMediaUriSuccess() {
        Uri uri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/primary:DCIM/Camera/IMG_001.jpg");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(uri)));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.camera");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.camera");
    }

    @Test
    public void
            testResolveOwnerPackageName_externalStorageDocProvider_getMediaUriNull_returnsNull() {
        Uri uri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/primary:Documents/doc.pdf");
        ExtendedMockito.doReturn(null).when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void
            testResolveOwnerPackageName_externalStorageDocProvider_getMediaUriThrows_returnsNull() {
        Uri uri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/primary:Documents/doc.pdf");
        ExtendedMockito.doThrow(new RuntimeException("getMediaUri failed"))
                .when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_msfDocId_returnsOwner() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msf:100");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/100");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 100L));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_msdDocId_returnsOwner() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msd:200");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/200");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 200L));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_treeDocumentMsf_returnsOwner() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.downloads.documents/tree/msd:200/"
                                + "document/msf:100");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/100");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 100L));
        when(mContentResolver.query(eq(mediaUri), any(), any(), any(), any())).thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_rawDocId_returnsOwner() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/file.pdf");
        Uri filesUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/file");
        ExtendedMockito.doReturn(filesUri)
                .when(() -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL));
        when(mContentResolver.query(
                        eq(filesUri), any(), eq(MediaStore.MediaColumns.DATA + "=?"), any(), any()))
                .thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void
            testResolveOwnerPackageName_downloadsDocProvider_rawDocId_dotPath_normalizesAndQueries()
                    throws Exception {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/./file.pdf");
        String canonicalPath =
                new File("/storage/emulated/0/Download/./file.pdf").getCanonicalPath();
        Uri filesUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/file");
        ExtendedMockito.doReturn(filesUri)
                .when(() -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL));
        when(mContentResolver.query(
                        eq(filesUri),
                        any(),
                        eq(MediaStore.MediaColumns.DATA + "=?"),
                        eq(new String[] {canonicalPath}),
                        any()))
                .thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("com.example.downloader");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri))
                .isEqualTo("com.example.downloader");
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_rawDocId_nullCursor_returnsNull() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/file.pdf");
        Uri filesUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/file");
        ExtendedMockito.doReturn(filesUri)
                .when(() -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL));
        when(mContentResolver.query(
                        eq(filesUri), any(), eq(MediaStore.MediaColumns.DATA + "=?"), any(), any()))
                .thenReturn(null);

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_rawDocId_emptyOwner_returnsNull() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/file.pdf");
        Uri filesUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/file");
        ExtendedMockito.doReturn(filesUri)
                .when(() -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL));
        when(mContentResolver.query(
                        eq(filesUri), any(), eq(MediaStore.MediaColumns.DATA + "=?"), any(), any()))
                .thenReturn(mCursor);
        when(mCursor.moveToFirst()).thenReturn(true);
        when(mCursor.getString(0)).thenReturn("");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_rawDocId_throws_returnsNull() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/file.pdf");
        Uri filesUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/file");
        ExtendedMockito.doReturn(filesUri)
                .when(() -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL));
        when(mContentResolver.query(
                        eq(filesUri), any(), eq(MediaStore.MediaColumns.DATA + "=?"), any(), any()))
                .thenThrow(new RuntimeException("Query failed"));

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_rawDocId_emptyPath_returnsNull() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/raw:");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_unsupportedDocId_returnsNull() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.downloads.documents/document/"
                                + "unsupported:123");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_invalidNumberFormat_returnsNull() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.downloads.documents/document/"
                                + "msf:notanumber");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveOwnerPackageName_downloadsDocProvider_getDocIdThrows_returnsNull() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/invalid/msf:100");

        assertThat(ContentUriUtils.resolveOwnerPackageName(mContext, uri)).isNull();
        verify(mPackageManager, never()).resolveContentProvider(anyString(), anyInt());
    }

    @Test
    public void testResolveDestinationType_nullContext_throwsNullPointerException() {
        Uri uri = Uri.parse("content://com.example.app/file");
        assertThrows(
                NullPointerException.class,
                () -> ContentUriUtils.resolveDestinationType(null, uri));
    }

    @Test
    public void testResolveDestinationType_nullUri_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () -> ContentUriUtils.resolveDestinationType(mContext, null));
    }

    @Test
    public void testResolveDestinationType_nullAuthority_throwsIllegalArgumentException() {
        Uri uri = Uri.parse("file:///sdcard/test.txt");
        assertThrows(
                IllegalArgumentException.class,
                () -> ContentUriUtils.resolveDestinationType(mContext, uri));
    }

    @Test
    public void testResolveDestinationType_emptyAuthority_throwsIllegalArgumentException() {
        Uri uri = Uri.parse("content:///path/without/authority");
        assertThrows(
                IllegalArgumentException.class,
                () -> ContentUriUtils.resolveDestinationType(mContext, uri));
    }

    @Test
    public void testResolveDestinationType_withUserId_downloads_returnsSharedStorage() {
        Uri uri =
                Uri.parse(
                        "content://10@com.android.providers.downloads.documents/document/msf:123");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/123");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 123L));
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_withUserId_downloads_returnsPortableStorage() {
        Uri uri =
                Uri.parse(
                        "content://10@com.android.providers.downloads.documents/document/msf:123");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/123");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 123L));
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_withUserId_externalPrimary_returnsSharedStorage() {
        Uri docUri =
                Uri.parse(
                        "content://10@"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
                                + ":Documents/report.pdf");

        int type = ContentUriUtils.resolveDestinationType(mContext, docUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_withUserId_externalPortable_returnsPortableStorage() {
        Uri docUri =
                Uri.parse(
                        "content://10@"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/ABCD-1234:Photos/vacation.jpg");

        int type = ContentUriUtils.resolveDestinationType(mContext, docUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_withUserId_appAuthority_returnsAppDestination() {
        Uri uri = Uri.parse("content://10@" + TEST_AUTHORITY + "/data/1");
        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_APP);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_msf_sharedStorage_returnsSharedStorage() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msf:100");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/100");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 100L));
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_msf_portableStorage_returnsPortableStorage() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msf:100");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/100");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 100L));
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_msd_sharedStorage_returnsSharedStorage() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msd:200");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/200");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 200L));
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_msd_portableStorage_returnsPortableStorage() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/msd:200");
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/downloads/200");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL, 200L));
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_raw_sharedStorage_returnsSharedStorage() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/file.pdf");
        when(mStorageManager.getStorageVolume(new File("/storage/emulated/0/Download/file.pdf")))
                .thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_raw_portableStorage_returnsPortableStorage() {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/ABCD-1234/Download/file.pdf");
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(new File("/storage/ABCD-1234/Download/file.pdf")))
                .thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_downloadsProvider_raw_dotPath_normalizesAndResolves()
            throws Exception {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/emulated/0/Download/./file.pdf");
        String canonicalPath =
                new File("/storage/emulated/0/Download/./file.pdf").getCanonicalPath();
        when(mStorageManager.getStorageVolume(new File(canonicalPath)))
                .thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_downloadsProvider_raw_portableStorage_dotPath_normalizesAndResolves()
                    throws Exception {
        Uri uri =
                DocumentsContract.buildDocumentUri(
                        "com.android.providers.downloads.documents",
                        "raw:/storage/ABCD-1234/Download/../Download/./file.pdf");
        String canonicalPath =
                new File("/storage/ABCD-1234/Download/../Download/./file.pdf").getCanonicalPath();
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(new File(canonicalPath))).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_downloadsProvider_raw_emptyPath_returnsUnknown() {
        Uri uri = Uri.parse("content://com.android.providers.downloads.documents/document/raw:");

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_UNKNOWN);
    }

    @Test
    public void testResolveDestinationType_downloadsProvider_unsupportedDocId_returnsUnknown() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.downloads.documents/document/"
                                + "unsupported:123");

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_UNKNOWN);
    }

    @Test
    public void testResolveDestinationType_downloadsProvider_invalidNumber_returnsUnknown() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.downloads.documents/document/"
                                + "msf:notanumber");

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_UNKNOWN);
    }

    @Test
    public void
            testResolveDestinationType_mediaDocumentsProvider_sharedStorage_returnsSharedStorage() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:456");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(uri)));
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_mediaDocumentsProvider_withQueryParams_stripsQueryAndResolves() {
        Uri uri =
                Uri.parse(
                        "content://com.android.providers.media.documents/document/image:456?limit=0#frag");
        Uri strippedUri =
                Uri.parse("content://com.android.providers.media.documents/document/image:456");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/456");
        ExtendedMockito.doReturn(mediaUri)
                .when(() -> MediaStore.getMediaUri(any(), eq(strippedUri)));
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(TEST_PRIMARY_STORAGE_VOLUME);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_mediaDocumentsProvider_portableStorage_returnsPortableStorage() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:456");
        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/456");
        ExtendedMockito.doReturn(mediaUri).when(() -> MediaStore.getMediaUri(any(), eq(uri)));
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_mediaDocumentsProvider_getMediaUriNull_returnsUnknown() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:456");
        ExtendedMockito.doReturn(null).when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_UNKNOWN);
    }

    @Test
    public void
            testResolveDestinationType_mediaDocumentsProvider_getMediaUriThrows_returnsUnknown() {
        Uri uri = Uri.parse("content://com.android.providers.media.documents/document/image:456");
        ExtendedMockito.doThrow(new RuntimeException("getMediaUri failed"))
                .when(() -> MediaStore.getMediaUri(any(), eq(uri)));

        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_UNKNOWN);
    }

    @Test
    public void testResolveDestinationType_externalStoragePrimaryRoot_returnsSharedStorage() {
        Uri rootUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/root/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID);

        int type = ContentUriUtils.resolveDestinationType(mContext, rootUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStoragePrimaryDocument_returnsSharedStorage() {
        Uri docUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
                                + ":Documents/report.pdf");

        int type = ContentUriUtils.resolveDestinationType(mContext, docUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStoragePrimaryTree_returnsSharedStorage() {
        Uri treeUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/tree/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
                                + ":Download");

        int type = ContentUriUtils.resolveDestinationType(mContext, treeUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_externalStoragePrimaryTreeDocument_returnsSharedStorage() {
        Uri treeDocUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/tree/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
                                + ":Download/document/"
                                + DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
                                + ":Download/report.pdf");

        int type = ContentUriUtils.resolveDestinationType(mContext, treeDocUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStoragePortableRoot_returnsPortableStorage() {
        Uri rootUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/root/ABCD-1234");

        int type = ContentUriUtils.resolveDestinationType(mContext, rootUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_externalStoragePortableDocument_returnsPortableStorage() {
        Uri docUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/ABCD-1234:Photos/vacation.jpg");

        int type = ContentUriUtils.resolveDestinationType(mContext, docUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStoragePortableTree_returnsPortableStorage() {
        Uri treeUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/tree/ABCD-1234:Backup");

        int type = ContentUriUtils.resolveDestinationType(mContext, treeUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStoragePortableTreeDoc_returnsPortableStorage() {
        Uri treeDocUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/tree/ABCD-1234:Backup/document/ABCD-1234:Backup/file.txt");

        int type = ContentUriUtils.resolveDestinationType(mContext, treeDocUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStorageMalformedDoc_returnsPortableStorage() {
        Uri docUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/document/malformed_no_colon");

        int type = ContentUriUtils.resolveDestinationType(mContext, docUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_externalStorageUnsupportedUri_returnsPortableStorage() {
        Uri unsupportedUri =
                Uri.parse(
                        "content://"
                                + DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY
                                + "/unsupported/path");

        int type = ContentUriUtils.resolveDestinationType(mContext, unsupportedUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void testResolveDestinationType_mediaStoreEmulated_returnsSharedStorage() {
        StorageVolume emulatedVol = mock(StorageVolume.class);
        when(emulatedVol.isEmulated()).thenReturn(true);
        when(emulatedVol.isRemovable()).thenReturn(false);
        when(mStorageManager.getPrimaryStorageVolume()).thenReturn(emulatedVol);

        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/1");
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(emulatedVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, mediaUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_mediaStore_withQueryParams_stripsQueryAndResolves() {
        StorageVolume emulatedVol = mock(StorageVolume.class);
        when(emulatedVol.isEmulated()).thenReturn(true);
        when(emulatedVol.isRemovable()).thenReturn(false);
        when(mStorageManager.getPrimaryStorageVolume()).thenReturn(emulatedVol);

        Uri mediaUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/1?limit=0");
        Uri strippedUri =
                Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/1");
        when(mStorageManager.getStorageVolume(strippedUri)).thenReturn(emulatedVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, mediaUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_SHARED_STORAGE);
    }

    @Test
    public void testResolveDestinationType_mediaStorePortable_returnsPortableStorage() {
        StorageVolume portableVol = mock(StorageVolume.class);
        when(portableVol.isEmulated()).thenReturn(false);
        when(portableVol.isRemovable()).thenReturn(true);

        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/2");
        when(mStorageManager.getStorageVolume(mediaUri)).thenReturn(portableVol);

        int type = ContentUriUtils.resolveDestinationType(mContext, mediaUri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_PORTABLE_STORAGE);
    }

    @Test
    public void
            testResolveDestinationType_mediaStoreStorageManagerNull_throwsIllegalStateException() {
        when(mContext.getSystemService(StorageManager.class)).thenReturn(null);

        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/3");

        assertThrows(
                IllegalStateException.class,
                () -> ContentUriUtils.resolveDestinationType(mContext, mediaUri));
    }

    @Test
    public void testResolveDestinationType_mediaStoreStorageVolumeThrows_throws() {
        Uri mediaUri = Uri.parse("content://" + MediaStore.AUTHORITY + "/external/images/media/5");
        when(mStorageManager.getStorageVolume(mediaUri))
                .thenThrow(new IllegalStateException("Unknown volume for " + mediaUri));

        assertThrows(
                IllegalStateException.class,
                () -> ContentUriUtils.resolveDestinationType(mContext, mediaUri));
    }

    @Test
    public void testResolveDestinationType_appAuthority_returnsAppDestination() {
        Uri uri = Uri.parse("content://" + TEST_AUTHORITY + "/data/1");
        int type = ContentUriUtils.resolveDestinationType(mContext, uri);

        assertThat(type).isEqualTo(ContentUriUtils.DESTINATION_APP);
    }

    // =========================================================================================
    // Tests for isPortableStorageVolume
    // =========================================================================================

    @Test
    public void testIsPortableStorageVolume_emulatedVolume_returnsFalse() {
        StorageVolume vol = mock(StorageVolume.class);
        when(vol.isEmulated()).thenReturn(true);
        when(vol.isRemovable()).thenReturn(false);

        assertThat(ContentUriUtils.isPortableStorageVolume(vol)).isFalse();
    }

    @Test
    public void testIsPortableStorageVolume_emulatedRemovableVolume_returnsFalse() {
        StorageVolume vol = mock(StorageVolume.class);
        when(vol.isEmulated()).thenReturn(true);
        when(vol.isRemovable()).thenReturn(true);

        assertThat(ContentUriUtils.isPortableStorageVolume(vol)).isFalse();
    }

    @Test
    public void testIsPortableStorageVolume_nonEmulatedRemovable_returnsTrue() {
        StorageVolume vol = mock(StorageVolume.class);
        when(vol.isEmulated()).thenReturn(false);
        when(vol.isRemovable()).thenReturn(true);

        assertThat(ContentUriUtils.isPortableStorageVolume(vol)).isTrue();
    }

    @Test
    public void testIsPortableStorageVolume_nonEmulatedNonRemovable_returnsFalse() {
        StorageVolume vol = mock(StorageVolume.class);
        when(vol.isEmulated()).thenReturn(false);
        when(vol.isRemovable()).thenReturn(false);

        assertThat(ContentUriUtils.isPortableStorageVolume(vol)).isFalse();
    }
}
