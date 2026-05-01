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

import static com.android.externalstorage.ExternalStorageProvider.AUTHORITY;
import static com.android.externalstorage.ExternalStorageProvider.getPathFromDocId;
import static com.android.externalstorage.ExternalStorageProvider.normalizeAndFilterDefaultIgnorableCodepoints;
import static com.android.providers.media.flags.Flags.FLAG_ENABLE_TRASH_AND_RESTORE_BY_FILE_PATH_API;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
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
        final ExternalStorageProvider spyProvider = spy(new ExternalStorageProvider());
        final ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.authority = AUTHORITY;
        providerInfo.grantUriPermissions = true;
        providerInfo.exported = true;

        sInstrumentation.runOnMainSync(() ->
                spyProvider.attachInfoForTesting(sTargetContext, providerInfo));

        verify(spyProvider, atLeast(1)).updateVolumes();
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
    }

    @Test
    @EnableFlags(Flags.FLAG_ESP_PERFORMANCE_OPTIMIZATIONS)
    public void test_shouldHideDocument() {
        // Should hide "Android/data", "Android/obb", "Android/sandbox" and all their
        // "subtrees".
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
    public void testIsTrashSupported() throws Exception {
        File downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        File recordingsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_RECORDINGS);
        File trashDir = Environment.getExternalStoragePublicDirectory("/.trash-storage");
        File testFile = new File(downloadsDir, "example.txt");
        File testFileInTrash = new File(trashDir, "example.txt");
        try {
            testFile.createNewFile();
            recordingsDir.mkdir();
            trashDir.mkdir();
            testFileInTrash.createNewFile();
            MediaScannerConnection.scanFile(sTargetContext,
                    new String[]{testFile.getAbsolutePath(), recordingsDir.getAbsolutePath(),
                            testFileInTrash.getAbsolutePath()},
                    null, null);

            assertTrue("Trash should be supported for a regular file",
                    mExternalStorageProvider.isTrashSupported(testFile));
            assertFalse("Trash should not be supported for a top-level default directory",
                    mExternalStorageProvider.isTrashSupported(recordingsDir));
            assertFalse("Trash should not be supported for a file in trash",
                    mExternalStorageProvider.isTrashSupported(testFileInTrash));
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

    /**
     * An idiomatic test provider that uses dependency injection to control execution flow and spoof
     * the calling UID.
     */
    public static class TestExternalStorageProvider extends ExternalStorageProvider {
        private final CountDownLatch mTaskStartedLatch = new CountDownLatch(1);
        private final CountDownLatch mPauseLatch = new CountDownLatch(1);
        private final CountDownLatch mInterruptedLatch = new CountDownLatch(1);

        public TestExternalStorageProvider() {
            super();

            // Inject the deterministically paused executor
            mFetchExecutor =
                    new ThreadPoolExecutor(
                            /* corePoolSize= */ 1,
                            /* maximumPoolSize= */ 1,
                            /* keepAliveTime= */ 0L,
                            TimeUnit.MILLISECONDS,
                            new LinkedBlockingQueue<>()) {
                        @Override
                        public Future<?> submit(Runnable task) {
                            return super.submit(
                                    () -> {
                                        mTaskStartedLatch
                                                .countDown(); // Signal main thread that we are
                                        // running
                                        try {
                                            mPauseLatch.await(); // Freeze execution unconditionally
                                        } catch (InterruptedException e) {
                                            mInterruptedLatch
                                                    .countDown(); // Signal main thread that
                                            // cancel() worked
                                            return;
                                        }
                                        task.run();
                                    });
                        }
                    };
        }

        /** Waits for the background task to start and freeze. */
        public boolean awaitTaskStarted(int timeoutSeconds) throws InterruptedException {
            return mTaskStartedLatch.await(timeoutSeconds, TimeUnit.SECONDS);
        }

        /** Unpauses the executor. */
        public void unpauseExecutor() {
            mPauseLatch.countDown();
        }

        /** Waits for the background task to be interrupted. */
        public boolean awaitTaskInterrupted(int timeoutSeconds) throws InterruptedException {
            return mInterruptedLatch.await(timeoutSeconds, TimeUnit.SECONDS);
        }

        @Override
        protected boolean callingAppHasManageDocumentsPermissions() {
            return true;
        }
    }
}
