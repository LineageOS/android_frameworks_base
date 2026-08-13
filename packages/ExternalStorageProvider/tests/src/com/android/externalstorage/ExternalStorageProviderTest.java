/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.externalstorage;

import static android.provider.DocumentsContract.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID;
import static android.provider.Flags.FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API;
import static android.provider.Flags.FLAG_ENABLE_DOCUMENTS_TRASH_API;
import static android.provider.Flags.FLAG_ENABLE_FLAG_UNMOUNTABLE;

import static com.android.externalstorage.ExternalStorageProvider.AUTHORITY;
import static com.android.externalstorage.ExternalStorageProvider.getPathFromDocId;
import static com.android.externalstorage.ExternalStorageProvider.normalizeAndFilterDefaultIgnorableCodepoints;
import static com.android.internal.content.storage.flags.Flags.FLAG_ENABLE_UNMOUNTABLE_USB;
import static com.android.providers.media.flags.Flags.FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.MatrixCursor.RowBuilder;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.os.TestLooperManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.storage.DiskInfo;
import android.os.storage.StorageManager;
import android.os.storage.VolumeInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.content.storage.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * These tests don't fake / mock StorageManager and thus can only test simpler functionality.
 */
@RunWith(AndroidJUnit4.class)
public class ExternalStorageProviderTest {
    private static final String TAG = "ExternalStorageProviderTest";

    // Redeclare constants locally to avoid cross-module visibility issues in tests
    private static final String QUERY_ARG_USE_ASYNC = "android:query-arg-use-async";
    private static final String QUERY_ARG_REQUERY_SEQUENCE = "android:query-arg-requery-sequence";
    private static final String UNMOUNTABLE_ROOT_ID = "unmountable-vol";
    private static final String UMOUNTABLE_ROOT_TITLE = "My Unmountable Drive";

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @NonNull
    private static final Instrumentation sInstrumentation =
            InstrumentationRegistry.getInstrumentation();
    @NonNull
    private static final Context sTargetContext = sInstrumentation.getTargetContext();

    private ExternalStorageProvider mExternalStorageProvider;

    @Before
    public void setUp() {
        mExternalStorageProvider = new ExternalStorageProvider();

        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;
        providerInfo.grantUriPermissions = true;
        providerInfo.exported = true;
        sInstrumentation.runOnMainSync(() ->
                mExternalStorageProvider.attachInfoForTesting(sTargetContext, providerInfo));
    }

    @Test
    public void onCreate_shouldUpdateVolumes() {
        final boolean[] updateVolumesCalled = {false};
        final ExternalStorageProvider provider =
                new ExternalStorageProvider() {
                    @Override
                    public void updateVolumes() {
                        updateVolumesCalled[0] = true;
                    }
                };
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;
        providerInfo.grantUriPermissions = true;
        providerInfo.exported = true;

        sInstrumentation.runOnMainSync(
                () -> provider.attachInfoForTesting(sTargetContext, providerInfo));

        assertTrue("updateVolumes() should be called during onCreate()", updateVolumesCalled[0]);
    }

    @Test
    public void test_getPathFromDocId() {
        final String root = "root";
        final String path = "abc/def/ghi";
        String docId = root + ":" + path;
        assertEquals(getPathFromDocId(docId), path);

        docId = root + ":" + path + "/";
        assertEquals(getPathFromDocId(docId), path);

        docId = root + ":";
        assertTrue(getPathFromDocId(docId).isEmpty());

        docId = root + ":./" + path;
        assertEquals(getPathFromDocId(docId), path);

        final String dotPath = "abc/./def/ghi";
        docId = root + ":" + dotPath;
        assertEquals(getPathFromDocId(docId), path);

        final String twoDotPath = "abc/../abc/def/ghi";
        docId = root + ":" + twoDotPath;
        assertEquals(getPathFromDocId(docId), path);
    }

    @Test
    public void testNormalizeAndFilterDefaultIgnorableCodepoints() {
        assertEquals("Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/data"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u200Bdata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u200Cdata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u200Ddata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u200Edata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u200Fdata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\u00ADdata"));
        assertEquals(
                "Android/data", normalizeAndFilterDefaultIgnorableCodepoints("Android/\uFEFFdata"));
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_PERFORMANCE_OPTIMIZATIONS)
    public void test_shouldHideRestrictedRootsDirectly() {
        assertTrue(mExternalStorageProvider.shouldHideDocument(buildDocId("Android/data")));
        assertTrue(mExternalStorageProvider.shouldHideDocument(buildDocId("Android/obb")));
        assertTrue(mExternalStorageProvider.shouldHideDocument(buildDocId("Android/sandbox")));
        assertTrue(mExternalStorageProvider.shouldHideDocument(buildDocId(".trash-storage")));
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_PERFORMANCE_OPTIMIZATIONS)
    public void test_shouldHideDocument() {
        // Should hide "Android/data", "Android/obb", "Android/sandbox", ".trash-storage"
        // and all their "subtrees".
        final String[] shouldHide = {
            // "Android/data" and all its subdirectories
            "Android/data",
            "Android/data/com.my.app",
            "Android/data/com.my.app/cache",
            "Android/data/com.my.app/cache/image.png",
            "Android/data/mydata",

            // "Android/obb" and all its subdirectories
            "Android/obb",
            "Android/obb/com.my.app",
            "Android/obb/com.my.app/file.blob",

            // "Android/sandbox" and all its subdirectories
            "Android/sandbox",
            "Android/sandbox/com.my.app",

            // ".trash-storage" and all its subdirectories
            ".trash-storage",
            ".trash-storage/Android",
            ".trash-storage/Android/data",
            ".trash-storage/Android/data/com.my.app",
            ".trash-storage/Pictures",
            ".trash-storage/Pictures/image.png",

            // Also make sure we are not allowing path traversals
            "Android/./data",
            "Android/Download/../data",

            // Check ignorable characters
            "Android/\u200Bdata",
            "Android/data\u200B/com.my.app",
            "Android\uFEFF/obb",

            // Check casefolding
            "android/data",
            "ANDROID/OBB",
            "Android/Sandbox",
        };
        for (String path : shouldHide) {
            final String docId = buildDocId(path);
            assertTrue("ExternalStorageProvider should hide \"" + docId + "\", but it didn't",
                    mExternalStorageProvider.shouldHideDocument(docId));
        }

        // Should NOT hide anything else.
        final String[] shouldNotHide = {
                "Android",
                "Android/datadir",
                "Documents",
                "Download",
                "Music",
                "Pictures",
        };
        for (String path : shouldNotHide) {
            final String docId = buildDocId(path);
            assertFalse("ExternalStorageProvider should NOT hide \"" + docId + "\", but it did",
                    mExternalStorageProvider.shouldHideDocument(docId));
        }
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_trashDocument() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File trashDir = Environment.getExternalStoragePublicDirectory("/.trash-storage");
        File targetFile = new File(downloadsDir, "example.txt");
        File volumePath = getPrimaryVolumePath();
        try {
            targetFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFile.getAbsolutePath()},
                    null, null);

            assertTrue("Original target file should exist after creation", targetFile.exists());

            String docId = targetFile.getPath().replace(volumePath.getPath() + File.separator,
                    "");

            // trash document
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));
            String trashedPath = ExternalStorageProvider.getPathFromDocId(trashedDocId);
            File trashedFile = new File(volumePath, trashedPath);
            assertFalse("Original target file should not exist after trashing",
                    targetFile.exists());
            assertTrue("Trashed file should exist after document is moved to trash",
                    trashedFile.exists());

            assertTrue("Trashed file should be a descendant of the trash directory",
                    trashedFile.getCanonicalPath().startsWith(trashDir.getCanonicalPath()));
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(trashDir);
        }
    }


    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_queryTrashDocument() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File trashDir = new File(
                Environment.getExternalStorageDirectory().getPath() + "/.trash-storage");
        File targetFile = new File(downloadsDir, "example.txt");
        File volumePath = getPrimaryVolumePath();
        try {
            targetFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFile.getAbsolutePath()},
                    null, null);

            assertTrue("Original target file should exist after creation", targetFile.exists());

            String docId = targetFile.getPath().replace(volumePath.getPath() + File.separator,
                    "");

            // trash document
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));
            String trashedPath = ExternalStorageProvider.getPathFromDocId(trashedDocId);
            File trashedFile = new File(volumePath, trashedPath);
            assertFalse("Original target file should not exist after trashing",
                    targetFile.exists());
            assertTrue("Trashed file should exist after document is moved to trash",
                    trashedFile.exists());

            assertTrue("Trashed file should be a descendant of the trash directory",
                    trashedFile.getCanonicalPath().startsWith(trashDir.getCanonicalPath()));

            // query trash documents
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, /* projection */
                    null, null, null)) {
                assertEquals("Querying trash documents should return exactly one item", 1,
                        c.getCount());
                assertTrue("Cursor should move to the first item in trash documents",
                        c.moveToFirst());
                String queryTrashedDocumentId = c.getString(
                        c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID));
                String queryTrashedDocumentPath = ExternalStorageProvider.getPathFromDocId(
                        queryTrashedDocumentId);
                File queryTrashedFile = new File(volumePath, queryTrashedDocumentPath);
                assertEquals(
                        "The queried trashed file should match the originally trashed file",
                        trashedFile, queryTrashedFile);
                String originalRelativePath = c.getString(
                        c.getColumnIndex(DocumentsContract.Document.COLUMN_ORIGINAL_RELATIVE_PATH));
                assertEquals(originalRelativePath, downloadsDir.getName());

                int flags = c.getInt(c.getColumnIndexOrThrow(Document.COLUMN_FLAGS));
                // Verify FLAG_SUPPORTS_DELETE is present
                assertTrue("Trashed file should support DELETE",
                        (flags & Document.FLAG_SUPPORTS_DELETE) != 0);

                // Verify FLAG_SUPPORTS_RESTORE is present
                assertTrue("Trashed file should support RESTORE",
                        (flags & Document.FLAG_SUPPORTS_RESTORE) != 0);

                // Verify FLAG_SUPPORTS_WRITE is NOT present
                assertEquals("Trashed file should NOT support WRITE",
                        0, flags & Document.FLAG_SUPPORTS_WRITE);

                // Verify FLAG_SUPPORTS_RENAME is NOT present
                assertEquals("Trashed file should NOT support RENAME",
                        0, flags & Document.FLAG_SUPPORTS_RENAME);
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(trashDir);
        }
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_queryTrashDocuments_folder() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File trashDir = new File(
                Environment.getExternalStorageDirectory().getPath() + "/.trash-storage");
        File targetFolder = new File(downloadsDir, "test_trash_folder");
        File volumePath = getPrimaryVolumePath();
        try {
            targetFolder.mkdir();
            File childFile = new File(targetFolder, "child.txt");
            childFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFolder.getAbsolutePath(), childFile.getAbsolutePath()},
                    null, null);

            assertTrue("Original target folder should exist after creation", targetFolder.exists());

            String docId = targetFolder.getPath().replace(volumePath.getPath() + File.separator,
                    "");

            // trash folder document
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));
            String trashedPath = ExternalStorageProvider.getPathFromDocId(trashedDocId);
            File trashedFolder = new File(volumePath, trashedPath);
            assertFalse("Original target folder should not exist after trashing",
                    targetFolder.exists());
            assertTrue("Trashed folder should exist after document is moved to trash",
                    trashedFolder.exists());
            assertTrue("Trashed folder should be a descendant of the trash directory",
                    trashedFolder.getCanonicalPath().startsWith(trashDir.getCanonicalPath()));

            // query trash documents
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, /* projection */
                    null, null, null)) {
                assertNotNull("Cursor should not be null", c);
                assertTrue("Cursor should move to the first item in trash documents",
                        c.moveToFirst());
                boolean found = false;
                do {
                    String queryTrashedDocumentId = c.getString(
                            c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID));
                    if (trashedDocId.equals(queryTrashedDocumentId)) {
                        found = true;
                        String originalRelativePath = c.getString(
                                c.getColumnIndexOrThrow(
                                        DocumentsContract.Document.COLUMN_ORIGINAL_RELATIVE_PATH));
                        assertEquals(originalRelativePath, downloadsDir.getName());

                        int flags = c.getInt(c.getColumnIndexOrThrow(Document.COLUMN_FLAGS));
                        // Verify FLAG_SUPPORTS_DELETE is present
                        assertTrue("Trashed folder should support DELETE",
                                (flags & Document.FLAG_SUPPORTS_DELETE) != 0);

                        // Verify FLAG_SUPPORTS_RESTORE is present
                        assertTrue("Trashed folder should support RESTORE",
                                (flags & Document.FLAG_SUPPORTS_RESTORE) != 0);

                        // Verify FLAG_DIR_SUPPORTS_CREATE is NOT present
                        assertEquals("Trashed folder should NOT support CREATE",
                                0, flags & Document.FLAG_DIR_SUPPORTS_CREATE);

                        // Verify FLAG_SUPPORTS_RENAME is NOT present
                        assertEquals("Trashed folder should NOT support RENAME",
                                0, flags & Document.FLAG_SUPPORTS_RENAME);
                        break;
                    }
                } while (c.moveToNext());
                assertTrue("Trashed folder not found in queryTrashDocuments result", found);
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(trashDir);
        }
    }


    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_restoreDocumentFromTrash() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File trashDir = new File(
                Environment.getExternalStorageDirectory().getPath() + "/.trash-storage");
        File volumePath = getPrimaryVolumePath();
        File targetFile = new File(downloadsDir, "example.txt");
        try {
            targetFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFile.getAbsolutePath()},
                    null, null);

            assertTrue("Original target file should exist after creation", targetFile.exists());

            String docId = targetFile.getPath().replace(volumePath.getPath() + File.separator,
                    "");

            // Trash document
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));

            String trashedPath = ExternalStorageProvider.getPathFromDocId(trashedDocId);
            File trashedFile = new File(volumePath, trashedPath);

            assertFalse("Original target file should not exist after trashing",
                    targetFile.exists());
            assertTrue("Trashed file should exist after document is moved to trash",
                    trashedFile.exists());
            assertTrue("Trashed file should be a descendant of the trash directory",
                    trashedFile.getCanonicalPath().startsWith(trashDir.getCanonicalPath()));

            // query trash items
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, /* projection */
                    null, null, null)) {
                assertEquals("Querying trash documents should return exactly one item", 1,
                        c.getCount());
            }

            // restoreDocumentFromTrash
            String restoredDocId = mExternalStorageProvider.restoreDocumentFromTrash(
                    trashedDocId, /* targetParentDocId */ null);

            String restoredPath = ExternalStorageProvider.getPathFromDocId(restoredDocId);
            File restoredFile = new File(volumePath, restoredPath);


            assertTrue("After restore, the target file should exist", targetFile.exists());
            assertFalse("After restore, the file should no longer be in the trash directory",
                    trashedFile.exists());
            assertEquals("Target file and restored file should be the same instance",
                    targetFile, restoredFile);

            // query trash items after restore
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, /* projection */
                    null, null, null)) {
                assertEquals("Querying trash documents should return 0 item", 0,
                        c.getCount());
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(trashDir);
        }
    }

    @Test
    public void test_shouldBlockDirectoryFromTree() throws Exception {
        final String[] shouldBlock = {
                "Android",
                "Download",
                "Android\u200B",
                "Download\u200B",
                "Android/\u200B",
                "android",
                "DOWNLOAD",
                ".trash-storage",
                ".trash-storage\u200B",
                ".trash-storage/\u200B",
                ".TRASH-STORAGE",
        };
        for (String path : shouldBlock) {
            final String docId = buildDocId(path);
            try {
                assertTrue("ExternalStorageProvider should block \"" + docId + "\", but it didn't",
                        mExternalStorageProvider.shouldBlockDirectoryFromTree(docId));
            } catch (FileNotFoundException ignored) {
                // If the file doesn't exist, ignored.
            }
        }

        final String[] shouldNotBlock = {
                "Android/datadir",
                "Download/my_file",
                "Documents",
        };
        for (String path : shouldNotBlock) {
            final String docId = buildDocId(path);
            try {
                assertFalse(
                        "ExternalStorageProvider should NOT block \"" + docId + "\", but it did",
                        mExternalStorageProvider.shouldBlockDirectoryFromTree(docId));
            } catch (FileNotFoundException ignored) {
                // If the file doesn't exist, ignored.
            }
        }
    }

    @NonNull
    private static String buildDocId(@NonNull String path) {
        return buildDocId(EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, path);
    }

    @NonNull
    private static String buildDocId(@NonNull String root, @NonNull String path) {
        // docId format: root:path/to/file
        return root + ':' + path;
    }

    @NonNull
    private static File getPrimaryVolumePath() {
        return sTargetContext.getSystemService(StorageManager.class)
                .getStorageVolume(MediaStore.Files.getContentUri(
                        MediaStore.VOLUME_EXTERNAL_PRIMARY)).getDirectory();
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void testIsTrashSupported() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File recordingsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_RECORDINGS);
        File trashDir = Environment.getExternalStoragePublicDirectory("/.trash-storage");
        File testFile = new File(downloadsDir, "example.txt");
        File volumePath = getPrimaryVolumePath();
        try {
            testFile.createNewFile();
            recordingsDir.mkdir();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{testFile.getAbsolutePath(), recordingsDir.getAbsolutePath()},
                    null, null);

            assertTrue("Trash should be supported for a regular file",
                    mExternalStorageProvider.isTrashSupported(testFile));
            assertFalse("Trash should not be supported for a top-level default directory",
                    mExternalStorageProvider.isTrashSupported(recordingsDir));

            String docId = testFile.getPath().replace(volumePath.getPath() + File.separator, "");
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));
            String trashedPath = ExternalStorageProvider.getPathFromDocId(trashedDocId);
            File trashedFile = new File(volumePath, trashedPath);

            assertFalse("Trash should not be supported for a file in trash",
                    mExternalStorageProvider.isTrashSupported(trashedFile));
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(recordingsDir);
            CleanupTemporaryFilesRule.removeFilesRecursively(trashDir);
        }
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_queryTrashDocuments_setsNotificationUri() throws Exception {
        // query trash documents
        try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, null, null, null)) {
            Uri expectedUri = DocumentsContract.buildTrashDocumentsUri(AUTHORITY,
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID);
            assertEquals("Cursor should have the trash notification URI set",
                    expectedUri, c.getNotificationUri());
        }
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_deleteDocument_notifiesTrashChange() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File targetFile = new File(downloadsDir, "test_delete.txt");
        File volumePath = getPrimaryVolumePath();
        try {
            targetFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFile.getAbsolutePath()},
                    null, null);
            String docId = targetFile.getPath().replace(volumePath.getPath() + File.separator, "");
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));

            // Call queryTrashDocuments to get the notification URI set by the provider
            Uri trashNotificationUri;
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, null, null, null)) {
                trashNotificationUri = c.getNotificationUri();
            }

            assertNotNull("Trash notification URI should not be null", trashNotificationUri);

            // Setup observer using the URI obtained from the cursor
            CountDownLatch latch = new CountDownLatch(1);
            ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    if (trashNotificationUri.equals(uri)) {
                        latch.countDown();
                    }
                }
            };
            sTargetContext.getContentResolver().registerContentObserver(
                    trashNotificationUri, false, observer);

            try {
                // Action: Delete the trashed document
                mExternalStorageProvider.deleteDocument(trashedDocId);

                // Verify: Notification was sent to the trash URI
                assertTrue("Notification should be sent when a trashed document is deleted",
                        latch.await(5, TimeUnit.SECONDS));
            } finally {
                sTargetContext.getContentResolver().unregisterContentObserver(observer);
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
        }
    }

    @Test
    @RequiresFlagsEnabled({FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API,
            FLAG_ENABLE_DOCUMENTS_TRASH_API})
    public void test_restoreDocumentFromTrash_notifiesTrashChange() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File targetFile = new File(downloadsDir, "test_restore.txt");
        File volumePath = getPrimaryVolumePath();
        try {
            targetFile.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{targetFile.getAbsolutePath()},
                    null, null);
            String docId = targetFile.getPath().replace(volumePath.getPath() + File.separator, "");
            String trashedDocId = mExternalStorageProvider.trashDocument(buildDocId(docId));

            // Call queryTrashDocuments to get the notification URI set by the provider
            Uri trashNotificationUri;
            try (Cursor c = mExternalStorageProvider.queryTrashDocuments(
                    EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID, null, null, null)) {
                trashNotificationUri = c.getNotificationUri();
            }

            assertNotNull("Trash notification URI should not be null", trashNotificationUri);

            // Setup observer using the URI obtained from the cursor
            CountDownLatch latch = new CountDownLatch(1);
            ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    if (trashNotificationUri.equals(uri)) {
                        latch.countDown();
                    }
                }
            };
            sTargetContext.getContentResolver().registerContentObserver(
                    trashNotificationUri, false, observer);

            try {
                // Action: Restore the document
                mExternalStorageProvider.restoreDocumentFromTrash(trashedDocId, null);

                // Verify: Notification was sent to the trash URI
                assertTrue("Notification should be sent when a trashed document is restored",
                        latch.await(5, TimeUnit.SECONDS));
            } finally {
                sTargetContext.getContentResolver().unregisterContentObserver(observer);
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_DOCUMENTSPROVIDER_SEARCH_BY_DOCUMENT_API)
    public void test_subtreeSearchFlag_onDirectory() throws Exception {
        File downloadsDir =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        try {
            downloadsDir.mkdirs();
            MediaScannerConnection.scanFile(
                    sTargetContext, new String[] {downloadsDir.getAbsolutePath()}, null, null);

            final String docId = buildDocId(Environment.DIRECTORY_DOWNLOADS);
            try (Cursor c = mExternalStorageProvider.queryDocument(docId, null)) {
                assertTrue(c.moveToFirst());
                final int flags =
                        c.getInt(c.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS));
                assertTrue(
                        "Directory should support subtree search",
                        (flags & DocumentsContract.Document.FLAG_SUPPORTS_SUBTREE_SEARCH) != 0);
            }
        } finally {
            CleanupTemporaryFilesRule.removeFilesRecursively(downloadsDir);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_ASYNC_LOADING_SEQUENCE)
    public void testQueryChildDocuments_Async() throws Exception {
        final TestExternalStorageProvider testProvider = new TestExternalStorageProvider();
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;

        sInstrumentation.runOnMainSync(
                () -> testProvider.attachInfoForTesting(sTargetContext, providerInfo));

        File testFile = new File(getPrimaryVolumePath(), "test_async.txt");
        String rootDocId = EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID + ":";

        try {
            testFile.createNewFile();

            Bundle queryArgs = new Bundle();
            queryArgs.putBoolean(QUERY_ARG_USE_ASYNC, true);

            // Initial async query (Task enters executor and freezes)
            Cursor loadingCursor = testProvider.queryChildDocuments(rootDocId, null, queryArgs);
            assertNotNull(loadingCursor);

            Bundle extras = loadingCursor.getExtras();
            assertTrue(
                    "Cursor should be loading", extras.getBoolean(DocumentsContract.EXTRA_LOADING));
            int sequence = extras.getInt(QUERY_ARG_REQUERY_SEQUENCE);
            assertTrue("Sequence should be valid", sequence > 0);

            // Wait to guarantee the background task is queued and frozen
            assertTrue("Background task did not start", testProvider.awaitTaskStarted(5));

            // Register observer to listen for load completion
            CompletableFuture<Void> loadComplete = new CompletableFuture<>();
            loadingCursor.registerContentObserver(
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override
                        public void onChange(boolean selfChange, Uri uri) {
                            loadComplete.complete(null);
                        }
                    });

            // Unfreeze the executor so the background listing can complete
            testProvider.unpauseExecutor();

            // Wait for the background thread to finish and trigger our observer
            loadComplete.get(5, TimeUnit.SECONDS);

            // Re-query with the sequence number to get the real data
            Bundle requeryArgs = new Bundle();
            requeryArgs.putInt(QUERY_ARG_REQUERY_SEQUENCE, sequence);
            Cursor resultCursor = testProvider.queryChildDocuments(rootDocId, null, requeryArgs);

            assertNotNull(resultCursor);
            assertFalse(
                    "Result cursor should not be loading",
                    resultCursor.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING));

            // Verify staged file
            boolean found = false;
            while (resultCursor.moveToNext()) {
                String name =
                        resultCursor.getString(
                                resultCursor.getColumnIndex(Document.COLUMN_DISPLAY_NAME));
                if ("test_async.txt".equals(name)) {
                    found = true;
                    break;
                }
            }
            assertTrue("Staged file not found in result cursor", found);

            loadingCursor.close();
            resultCursor.close();
        } finally {
            testFile.delete();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_ASYNC_LOADING_SEQUENCE)
    public void testDirectoryCursorClose_CancelsJob() throws Exception {
        final TestExternalStorageProvider testProvider = new TestExternalStorageProvider();
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;

        sInstrumentation.runOnMainSync(
                () -> testProvider.attachInfoForTesting(sTargetContext, providerInfo));

        Bundle queryArgs = new Bundle();
        queryArgs.putBoolean(QUERY_ARG_USE_ASYNC, true);

        // Initiate async load (Task enters executor and freezes)
        String rootDocId = EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID + ":";
        Cursor loadingCursor = testProvider.queryChildDocuments(rootDocId, null, queryArgs);

        // Wait for the background task to freeze
        assertTrue("Background task did not start", testProvider.awaitTaskStarted(5));

        // Close the cursor (This explicitly calls Future.cancel(true) in the provider)
        loadingCursor.close();

        // Release the freeze latch so the thread can process the interruption
        testProvider.unpauseExecutor();

        // Verify the executor caught the interruption
        assertTrue(
                "Job was not interrupted after cursor close", testProvider.awaitTaskInterrupted(5));
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_ASYNC_LOADING_SEQUENCE)
    public void testAsyncCursorCache_Cleanup() throws Exception {
        final TestExternalStorageProvider testProvider = new TestExternalStorageProvider();
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;

        sInstrumentation.runOnMainSync(
                () -> testProvider.attachInfoForTesting(sTargetContext, providerInfo));

        // Acquire LooperManager to control the main thread (where FileSystemProvider's
        // Handler runs).
        TestLooperManager looperManager =
                sInstrumentation.acquireLooperManager(Looper.getMainLooper());

        try {
            Bundle queryArgs = new Bundle();
            queryArgs.putBoolean(QUERY_ARG_USE_ASYNC, true);

            // Trigger an initial asynchronous load.
            String rootDocId = EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID + ":";
            Cursor loadingCursor = testProvider.queryChildDocuments(rootDocId, null, queryArgs);

            // Wait for the background fetch task to complete and populate the sequence cache.
            assertTrue("Task did not start", testProvider.awaitTaskStarted(5));
            testProvider.unpauseExecutor();
            assertTrue("Task did not finish", testProvider.awaitTaskFinished(5));

            // Extract the sequence number. We do NOT perform a re-query yet, as retrieving
            // the cursor from the cache would remove it and prevent us from testing the cleanup.
            int sequence = loadingCursor.getExtras().getInt(QUERY_ARG_REQUERY_SEQUENCE);
            Bundle requeryArgs = new Bundle();
            requeryArgs.putInt(QUERY_ARG_REQUERY_SEQUENCE, sequence);
            requeryArgs.putBoolean(QUERY_ARG_USE_ASYNC, true);

            // Trigger the cleanup task using TestLooperManager.
            testProvider.resetLatches();
            // Pumping the looper executes the cleanup task which was scheduled without delay.
            drainLooper(looperManager);

            // Wait for the cleanup task to actually START on the executor and hit our pause
            // latch.
            assertTrue("Cleanup task did not start", testProvider.awaitTaskStarted(5));

            // Unpause the executor to allow the cleanup task to remove the cursor and finish.
            testProvider.unpauseExecutor();
            assertTrue("Cleanup task did not finish", testProvider.awaitTaskFinished(5));

            // Verify a cache miss. Re-querying with the old sequence should now return a NEW
            // loading cursor because the previous result was cleaned up.
            Cursor missCursor = testProvider.queryChildDocuments(rootDocId, null, requeryArgs);
            assertTrue(
                    "Re-query after cleanup should return a NEW loading cursor (cache miss)",
                    missCursor.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING));

            int newSequence = missCursor.getExtras().getInt(QUERY_ARG_REQUERY_SEQUENCE);
            assertTrue(
                    "New sequence should be different from the cleaned-up one",
                    sequence != newSequence);
        } finally {
            looperManager.release();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_ASYNC_LOADING_SEQUENCE)
    public void testShutdown_ClearsPendingCleanup() throws Exception {
        final TestExternalStorageProvider testProvider = new TestExternalStorageProvider();
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;

        sInstrumentation.runOnMainSync(
                () -> testProvider.attachInfoForTesting(sTargetContext, providerInfo));

        TestLooperManager looperManager =
                sInstrumentation.acquireLooperManager(Looper.getMainLooper());

        try {
            Bundle queryArgs = new Bundle();
            queryArgs.putBoolean(QUERY_ARG_USE_ASYNC, true);

            String rootDocId = EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID + ":";
            testProvider.queryChildDocuments(rootDocId, null, queryArgs);

            // Wait for background task to finish and schedule cleanup
            assertTrue("Task did not start", testProvider.awaitTaskStarted(5));
            testProvider.unpauseExecutor();
            assertTrue("Task did not finish", testProvider.awaitTaskFinished(5));

            // Now there is a cleanup task scheduled in mHandler.
            // Call shutdown()
            testProvider.shutdown();

            // Pump the looper and ensure NO cleanup task is executed on the executor.
            testProvider.resetLatches();
            drainLooper(looperManager);

            // If cleanup task was cleared, it should NOT start.
            assertFalse(
                    "Cleanup task should have been cleared by shutdown",
                    testProvider.awaitTaskStarted(1));
        } finally {
            looperManager.release();
        }
    }

    private void drainLooper(TestLooperManager looperManager) {
        while (true) {
            Message msg = looperManager.poll();
            if (msg == null) {
                break;
            }
            looperManager.execute(msg);
            looperManager.recycle(msg);
        }
    }

    /**
     * An idiomatic test provider that uses dependency injection to control execution flow and spoof
     * the calling UID.
     */
    public static class TestExternalStorageProvider extends ExternalStorageProvider {
        private CountDownLatch mTaskStartedLatch = new CountDownLatch(1);
        private CountDownLatch mPauseLatch = new CountDownLatch(1);
        private CountDownLatch mInterruptedLatch = new CountDownLatch(1);
        private CountDownLatch mTaskFinishedLatch = new CountDownLatch(1);

        @Override
        protected boolean callingAppHasManageDocumentsPermissions() {
            return true;
        }

        @Override
        protected RowBuilder includeFile(MatrixCursor result, String docId, File file)
                throws FileNotFoundException {
            mTaskStartedLatch.countDown();
            try {
                mPauseLatch.await();
            } catch (InterruptedException e) {
                mInterruptedLatch.countDown();
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
            return super.includeFile(result, docId, file);
        }

        public TestExternalStorageProvider() {
            super();

            // Inject a custom executor that allows us to pause tasks and track their execution.
            mFetchExecutor =
                    new ThreadPoolExecutor(
                            /* corePoolSize= */ 1,
                            /* maximumPoolSize= */ 1,
                            /* keepAliveTime= */ 0L,
                            TimeUnit.MILLISECONDS,
                            new LinkedBlockingQueue<>()) {
                        @Override
                        public void execute(Runnable command) {
                            super.execute(() -> runAndMaybePause(command));
                        }

                        private void runAndMaybePause(Runnable command) {
                            // Halt execution if it is a cleanup task and the pause latch is
                            // interrupted.
                            if (isCleanupTask(command) && !awaitPause()) {
                                return;
                            }

                            try {
                                command.run();
                            } finally {
                                mTaskFinishedLatch.countDown();
                            }
                        }

                        private boolean isCleanupTask(Runnable command) {
                            // Framework loaders use submit(), wrapping the payload in a FutureTask.
                            // The cleanup mechanism uses execute(), passing a raw lambda/Runnable.
                            return !(command instanceof FutureTask);
                        }

                        private boolean awaitPause() {
                            mTaskStartedLatch.countDown();
                            try {
                                mPauseLatch.await();
                                return true;
                            } catch (InterruptedException e) {
                                mInterruptedLatch.countDown();
                                return false;
                            }
                        }
                    };
        }

        @Override
        public boolean onCreate() {
            boolean result = super.onCreate();
            // Inject a Handler that removes delays for deterministic testing via TestLooperManager.
            mHandler =
                    new Handler(Looper.getMainLooper()) {
                        @Override
                        public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
                            return super.sendMessageAtTime(msg, SystemClock.uptimeMillis());
                        }
                    };
            return result;
        }

        /** Resets all lifecycle latches. Useful for testing multi-step background operations. */
        public void resetLatches() {
            mTaskStartedLatch = new CountDownLatch(1);
            mPauseLatch = new CountDownLatch(1);
            mInterruptedLatch = new CountDownLatch(1);
            mTaskFinishedLatch = new CountDownLatch(1);
        }

        public void unpauseExecutor() {
            mPauseLatch.countDown();
        }

        /**
         * Waits for the background task to start and reach its first latches.
         *
         * @param timeoutSeconds The maximum time to wait in seconds.
         * @return true if the task started within the timeout, false otherwise.
         * @throws InterruptedException if the thread is interrupted while waiting.
         */
        public boolean awaitTaskStarted(long timeoutSeconds) throws InterruptedException {
            return mTaskStartedLatch.await(timeoutSeconds, TimeUnit.SECONDS);
        }

        /**
         * Waits for the background task to complete successfully.
         *
         * @param timeoutSeconds The maximum time to wait in seconds.
         * @return true if the task finished within the timeout, false otherwise.
         * @throws InterruptedException if the thread is interrupted while waiting.
         */
        public boolean awaitTaskFinished(long timeoutSeconds) throws InterruptedException {
            return mTaskFinishedLatch.await(timeoutSeconds, TimeUnit.SECONDS);
        }

        /**
         * Waits for the background task to be interrupted (e.g. via cancellation).
         *
         * @param timeoutSeconds The maximum time to wait in seconds.
         * @return true if the task was interrupted within the timeout, false otherwise.
         * @throws InterruptedException if the thread is interrupted while waiting.
         */
        public boolean awaitTaskInterrupted(long timeoutSeconds) throws InterruptedException {
            return mInterruptedLatch.await(timeoutSeconds, TimeUnit.SECONDS);
        }
    }

    /** Sets up a mocked ExternalStorageProvider with a single volume in the specified state. */
    private ExternalStorageProvider setupUnmountableVolumeProvider(int volumeState, boolean isUsb) {
        final String rootId = "unmountable-vol";

        final Context mockContext = mock(Context.class);
        final UserManager mockUserManager = mock(UserManager.class);
        final ContentResolver mockContentResolver = mock(ContentResolver.class);
        final StorageManager mockStorageManager = mock(StorageManager.class);

        when(mockContext.getSystemService(Context.STORAGE_SERVICE)).thenReturn(mockStorageManager);
        when(mockContext.getSystemService(Context.USER_SERVICE)).thenReturn(mockUserManager);
        when(mockContext.getContentResolver()).thenReturn(mockContentResolver);
        when(mockContext.getPackageName()).thenReturn(sTargetContext.getPackageName());

        // Use real resources instead of mocking getString
        when(mockContext.getResources()).thenReturn(sTargetContext.getResources());

        final DiskInfo disk = mock(DiskInfo.class);
        when(disk.isUsb()).thenReturn(isUsb);

        final VolumeInfo volume =
                new VolumeInfo(rootId, VolumeInfo.TYPE_PUBLIC, disk, /* partGuid= */ null);
        volume.fsUuid = rootId;
        volume.state = volumeState;
        volume.mountUserId = UserHandle.myUserId();

        final List<VolumeInfo> volumes = new ArrayList<>();
        volumes.add(volume);
        when(mockStorageManager.getVolumes()).thenReturn(volumes);
        when(mockStorageManager.getBestVolumeDescription(volume)).thenReturn(UMOUNTABLE_ROOT_TITLE);

        final ExternalStorageProvider provider = new ExternalStorageProvider();
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;
        sInstrumentation.runOnMainSync(
                () -> provider.attachInfoForTesting(mockContext, providerInfo));

        return provider;
    }

    @Test
    @EnableFlags(FLAG_ENABLE_FLAG_UNMOUNTABLE)
    @DisableFlags(FLAG_ENABLE_UNMOUNTABLE_USB)
    public void testUpdateVolumesLocked_enableFlagTrue() throws Exception {
        ExternalStorageProvider provider =
                setupUnmountableVolumeProvider(VolumeInfo.STATE_UNMOUNTABLE, /* isUsb= */ true);

        try (Cursor c = provider.queryRoots(/* projection= */ null)) {
            boolean found = false;
            while (c.moveToNext()) {
                if (UNMOUNTABLE_ROOT_ID.equals(
                        c.getString(c.getColumnIndex(Root.COLUMN_ROOT_ID)))) {
                    found = true;
                    assertEquals(
                            UMOUNTABLE_ROOT_TITLE,
                            c.getString(c.getColumnIndex(Root.COLUMN_TITLE)));
                    int flags = c.getInt(c.getColumnIndex(Root.COLUMN_FLAGS));
                    assertEquals(
                            Root.FLAG_REMOVABLE_USB
                                    | Root.FLAG_UNMOUNTABLE
                                    | Root.FLAG_HAS_SETTINGS,
                            flags);
                }
            }
            assertTrue("Unmountable root should be added when flag is enabled", found);
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_UNMOUNTABLE_USB)
    @DisableFlags(FLAG_ENABLE_FLAG_UNMOUNTABLE)
    public void testUpdateVolumesLocked_nonApiFlagTrue() throws Exception {
        ExternalStorageProvider provider =
                setupUnmountableVolumeProvider(VolumeInfo.STATE_UNMOUNTABLE, /* isUsb= */ true);

        try (Cursor c = provider.queryRoots(/* projection= */ null)) {
            boolean found = false;
            while (c.moveToNext()) {
                if (UNMOUNTABLE_ROOT_ID.equals(
                        c.getString(c.getColumnIndex(Root.COLUMN_ROOT_ID)))) {
                    found = true;
                    assertEquals(
                            UMOUNTABLE_ROOT_TITLE,
                            c.getString(c.getColumnIndex(Root.COLUMN_TITLE)));
                    int flags = c.getInt(c.getColumnIndex(Root.COLUMN_FLAGS));
                    assertEquals(
                            Root.FLAG_REMOVABLE_USB | (1 << 22) | Root.FLAG_HAS_SETTINGS, flags);
                }
            }
            assertTrue("Unmountable root should be added when non-API flag is enabled", found);
        }
    }

    @Test
    @EnableFlags({FLAG_ENABLE_FLAG_UNMOUNTABLE, FLAG_ENABLE_UNMOUNTABLE_USB})
    public void testUpdateVolumesLocked_bothFlagsTrue() throws Exception {
        ExternalStorageProvider provider =
                setupUnmountableVolumeProvider(VolumeInfo.STATE_UNMOUNTABLE, /* isUsb= */ true);

        try (Cursor c = provider.queryRoots(/* projection= */ null)) {
            boolean found = false;
            while (c.moveToNext()) {
                if (UNMOUNTABLE_ROOT_ID.equals(
                        c.getString(c.getColumnIndex(Root.COLUMN_ROOT_ID)))) {
                    found = true;
                    assertEquals(
                            UMOUNTABLE_ROOT_TITLE,
                            c.getString(c.getColumnIndex(Root.COLUMN_TITLE)));
                    int flags = c.getInt(c.getColumnIndex(Root.COLUMN_FLAGS));
                    assertEquals(
                            Root.FLAG_REMOVABLE_USB
                                    | Root.FLAG_UNMOUNTABLE
                                    | Root.FLAG_HAS_SETTINGS,
                            flags);
                }
            }
            assertTrue("Unmountable root should be added when both flags are enabled", found);
        }
    }

    @Test
    @DisableFlags({FLAG_ENABLE_FLAG_UNMOUNTABLE, FLAG_ENABLE_UNMOUNTABLE_USB})
    public void testUpdateVolumesLocked_enableFlagFalse() throws Exception {
        ExternalStorageProvider provider =
                setupUnmountableVolumeProvider(VolumeInfo.STATE_UNMOUNTABLE, /* isUsb= */ true);

        try (Cursor c = provider.queryRoots(/* projection= */ null)) {
            boolean found = false;
            while (c.moveToNext()) {
                if (UNMOUNTABLE_ROOT_ID.equals(
                        c.getString(c.getColumnIndex(Root.COLUMN_ROOT_ID)))) {
                    found = true;
                }
            }
            assertFalse("Unmountable root should NOT be added when flag is disabled", found);
        }
    }

    @Test
    @EnableFlags({FLAG_ENABLE_FLAG_UNMOUNTABLE, FLAG_ENABLE_UNMOUNTABLE_USB})
    public void testUpdateVolumesLocked_unmountableNotUsbOrSd_isSkipped() throws Exception {
        ExternalStorageProvider provider =
                setupUnmountableVolumeProvider(VolumeInfo.STATE_UNMOUNTABLE, /* isUsb= */ false);

        try (Cursor c = provider.queryRoots(/* projection= */ null)) {
            boolean found = false;
            while (c.moveToNext()) {
                if (UNMOUNTABLE_ROOT_ID.equals(
                        c.getString(c.getColumnIndex(Root.COLUMN_ROOT_ID)))) {
                    found = true;
                }
            }
            assertFalse("Unmountable root that is NOT USB or SD should NOT be added", found);
        }
    }
}
