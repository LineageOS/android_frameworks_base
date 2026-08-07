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

package com.android.server.privatecompute;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.PersistableBundle;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class AuditLogDatabaseManagerTest {
    @Rule public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    @Mock private AuditLogDatabaseManager.Injector mInjector;

    private Context mContext;
    private AuditLogDatabaseManager mManager;
    private File mUserFolder;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mContext = ApplicationProvider.getApplicationContext();
        mUserFolder = mTemporaryFolder.newFolder("auditlogs_0");

        when(mInjector.getAuditLogFilesDirectory(anyInt())).thenReturn(mUserFolder);
        when(mInjector.auditModeLogFileMaxSizeKb()).thenReturn(10 * 1024);
        when(mInjector.createExecutor()).thenAnswer(inv -> Executors.newSingleThreadExecutor());

        mManager = new AuditLogDatabaseManager(mContext, mInjector);
    }

    @After
    public void tearDown() {
        if (mManager != null) {
            mManager.close();
        }
    }

    @Test
    public void testReadLogs_whenNoFileExists_doesNotCreateDatabaseFile() {
        File dbFile = new File(mUserFolder, SqliteAuditLogSchema.DATABASE_NAME);
        assertThat(dbFile.exists()).isFalse();

        List<AuditLogEntry> entries = mManager.readLogs(0);
        assertThat(entries).isEmpty();

        // Verify lazy check: DB file is NOT created when reading from non-existent storage
        assertThat(dbFile.exists()).isFalse();
    }

    @Test
    public void testWriteAsync_lazilyCreatesDatabaseFileAndWritesEntry() throws Exception {
        File dbFile = new File(mUserFolder, SqliteAuditLogSchema.DATABASE_NAME);
        assertThat(dbFile.exists()).isFalse();

        CountDownLatch latch = new CountDownLatch(1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean("is_limited_data", false);

        mManager.writeAsync(
                0, 1000L, System.currentTimeMillis(), 123, "com.test", bundle, new byte[0], null);
        mManager.getUserDatabaseHandler(0).execute(latch::countDown);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(dbFile.exists()).isTrue();

        List<AuditLogEntry> entries = mManager.readLogs(0);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).mRealTimeNanos).isEqualTo(1000L);
    }

    @Test
    public void testClearAndVacuumAsync_clearsLogs() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean("is_limited_data", false);

        mManager.writeAsync(
                0, 1000L, System.currentTimeMillis(), 123, "com.test", bundle, new byte[0], null);
        mManager.clearAndVacuumAsync(0);
        mManager.getUserDatabaseHandler(0).execute(latch::countDown);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();

        List<AuditLogEntry> entries = mManager.readLogs(0);
        assertThat(entries).isEmpty();
    }

    @Test
    public void testDeleteNonLimitedDataAndVacuumAsync_deletesNonLimitedData() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean("is_limited_data", false);

        mManager.writeAsync(
                0, 1000L, System.currentTimeMillis(), 123, "com.test", bundle, new byte[0], null);
        mManager.deleteNonLimitedDataAndVacuumAsync(0);
        mManager.getUserDatabaseHandler(0).execute(latch::countDown);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();

        List<AuditLogEntry> entries = mManager.readLogs(0);
        assertThat(entries).isEmpty();
    }

    @Test
    public void testRemoveUser_removesHandler() {
        AuditLogDatabaseManager.UserDatabaseHandler handler = mManager.getUserDatabaseHandler(0);
        mManager.removeUser(0);
        AuditLogDatabaseManager.UserDatabaseHandler newHandler = mManager.getUserDatabaseHandler(0);

        assertThat(newHandler).isNotSameInstanceAs(handler);
    }

    @Test
    public void testWhenHandlerClosed_tasksAreDroppedSafely() throws Exception {
        AuditLogDatabaseManager.UserDatabaseHandler handler = mManager.getUserDatabaseHandler(0);

        // Write one entry to ensure database is created
        CountDownLatch writeLatch = new CountDownLatch(1);
        mManager.writeAsync(
                0,
                1000L,
                System.currentTimeMillis(),
                123,
                "com.test",
                new PersistableBundle(),
                new byte[0],
                null);
        handler.execute(writeLatch::countDown);
        assertThat(writeLatch.await(5, TimeUnit.SECONDS)).isTrue();

        // Close the handler (removes it from manager and shuts down executor)
        mManager.removeUser(0);

        // Try to execute a task on the CLOSED handler directly
        CountDownLatch taskLatch = new CountDownLatch(1);
        handler.execute(taskLatch::countDown);

        // The task should be dropped safely, so latch should NOT count down
        assertThat(taskLatch.await(1, TimeUnit.SECONDS)).isFalse();
    }

    @Test
    public void testWhenHandlerClosed_getOrCreateDatabaseThrows() {
        AuditLogDatabaseManager.UserDatabaseHandler handler = mManager.getUserDatabaseHandler(0);
        mManager.removeUser(0);

        assertThrows(IllegalStateException.class, () -> handler.getOrCreateDatabase());
    }

    @Test
    public void testDeleteNonLimitedDataAndVacuumAsync_noDatabaseFile_doesNothing()
            throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        mManager.deleteNonLimitedDataAndVacuumAsync(0);
        mManager.getUserDatabaseHandler(0).execute(latch::countDown);
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(mManager.readLogs(0)).isEmpty();
    }

    @Test
    public void testDeleteNonLimitedDataAndVacuumAsync_whenHandlerClosed_dropsTaskSafely()
            throws Exception {
        mManager.getUserDatabaseHandler(0);
        mManager.removeUser(0);
        mManager.deleteNonLimitedDataAndVacuumAsync(0);
    }
}
