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

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.AuditLogDataQuery;
import android.content.Context;
import android.os.Environment;
import android.os.PersistableBundle;
import android.sysprop.PccProperties;
import android.util.Log;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe, lazy manager for per-user SQLite audit log databases.
 *
 * <p>Ensures a single database instance and serialized execution queue per user directory,
 * preventing race conditions between background cleanup/vacuum tasks and active writes.
 */
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
class AuditLogDatabaseManager implements AutoCloseable {
    private static final String TAG = "AuditLogDatabaseManager";
    private static final int MAX_SIZE_KILOBYTES = 10 * 1024; // 10 MB

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    static class Injector {
        int auditModeLogFileMaxSizeKb() {
            int maxSizeKB =
                    PccProperties.audit_mode_log_file_max_size_kb().orElse(MAX_SIZE_KILOBYTES);
            if (maxSizeKB <= 0) {
                return MAX_SIZE_KILOBYTES;
            }
            return maxSizeKB;
        }

        File getAuditLogFilesDirectory(@UserIdInt int userId) {
            return new File(
                    Environment.getDataMiscCeDirectory(userId),
                    AuditModeContext.AUDIT_LOG_FILES_DIRNAME);
        }

        ExecutorService createExecutor() {
            return Executors.newSingleThreadExecutor();
        }
    }

    private final Context mContext;
    private final Injector mInjector;
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<UserDatabaseHandler> mUserHandlers = new SparseArray<>();

    AuditLogDatabaseManager(Context context) {
        this(context, new Injector());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    AuditLogDatabaseManager(Context context, Injector injector) {
        mContext = context;
        mInjector = injector;
    }

    UserDatabaseHandler getUserDatabaseHandler(@UserIdInt int userId) {
        synchronized (mLock) {
            UserDatabaseHandler handler = mUserHandlers.get(userId);
            if (handler == null) {
                File folder = mInjector.getAuditLogFilesDirectory(userId);
                handler = new UserDatabaseHandler(userId, folder);
                mUserHandlers.put(userId, handler);
            }
            return handler;
        }
    }

    /** Asynchronously writes an entry. Lazily creates the database file only when called. */
    void writeAsync(
            @UserIdInt int userId,
            long realTimeNanos,
            long currentTimeMillis,
            int callingUid,
            String callingPackage,
            PersistableBundle bundle,
            byte[] dataBundle,
            @Nullable String gatewayPackageName) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        handler.execute(() -> {
            if (handler.mClosed) {
                Log.w(TAG, "Handler is closed, dropping write task");
                return;
            }
            try {
                handler.getOrCreateDatabase().write(
                        realTimeNanos,
                        currentTimeMillis,
                        callingUid,
                        callingPackage,
                        bundle,
                        dataBundle,
                        gatewayPackageName);
            } catch (IllegalStateException e) {
                Log.w(TAG, "Handler is closed, dropping write task", e);
            }
        });
    }

    /** Asynchronously clears all database rows and vacuums. */
    void clearAndVacuumAsync(@UserIdInt int userId) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        handler.execute(() -> {
            if (handler.mClosed) {
                Log.w(TAG, "Handler is closed, dropping clearAndVacuum task");
                return;
            }
            if (handler.hasDatabaseFileOnDisk()) {
                try {
                    handler.getOrCreateDatabase().clear();
                } catch (IllegalStateException e) {
                    Log.w(TAG, "Handler is closed, dropping clearAndVacuum task", e);
                }
            }
        });
    }

    /** Synchronously exports all audit logs for a user as JSON. */
    void exportToJson(@UserIdInt int userId, Writer writer) throws IOException {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        if (!handler.hasDatabaseFileOnDisk()) {
            writer.write("{\"version\":" + SqliteAuditLogDatabase.JSON_EXPORT_VERSION
                    + ",\"entries\":[]}");
            writer.flush();
            return;
        }
        try {
            handler.getOrCreateDatabase().exportToJson(writer);
        } catch (IllegalStateException e) {
            Log.w(TAG, "Handler is closed, skipping exportToJson", e);
        }
    }

    /** Asynchronously deletes all non-limited audit data and vacuums if any rows were deleted. */
    void deleteNonLimitedDataAndVacuumAsync(@UserIdInt int userId) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        handler.execute(() -> {
            if (handler.mClosed) {
                Log.w(TAG, "Handler is closed, dropping deleteNonLimitedDataAndVacuum task");
                return;
            }
            if (handler.hasDatabaseFileOnDisk()) {
                try {
                    handler.getOrCreateDatabase().deleteNonLimitedDataAndVacuum();
                } catch (IllegalStateException e) {
                    Log.w(
                            TAG,
                            "Handler closed while getting DB in deleteNonLimitedDataAndVacuum task",
                            e);
                }
            }
        });
    }

    /** Synchronously reads all audit logs for a user. */
    List<AuditLogEntry> readLogs(@UserIdInt int userId) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        if (!handler.hasDatabaseFileOnDisk()) {
            return Collections.emptyList();
        }
        try {
            return handler.getOrCreateDatabase().read();
        } catch (IllegalStateException e) {
            Log.w(TAG, "Handler is closed, returning empty logs", e);
            return Collections.emptyList();
        }
    }

    /** Synchronously reads filtered data entries for a user. */
    List<AuditLogDataEntry> readDataEntries(@UserIdInt int userId, AuditLogDataQuery query) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        if (!handler.hasDatabaseFileOnDisk()) {
            return Collections.emptyList();
        }
        try {
            return handler.getOrCreateDatabase().readDataEntries(query);
        } catch (IllegalStateException e) {
            Log.w(TAG, "Handler is closed, returning empty data entries", e);
            return Collections.emptyList();
        }
    }

    /** Synchronously gets the database size in bytes for a user. */
    long getDatabaseSizeBytes(@UserIdInt int userId) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        if (!handler.hasDatabaseFileOnDisk()) {
            return 0L;
        }
        try {
            return handler.getOrCreateDatabase().getLogicalSizeBytes();
        } catch (IllegalStateException e) {
            Log.w(TAG, "Handler is closed, returning 0 database size", e);
            return 0L;
        }
    }

    /** Synchronously gets the timestamp of the last audit log entry for a user. */
    long getLastEntryTimestamp(@UserIdInt int userId) {
        UserDatabaseHandler handler = getUserDatabaseHandler(userId);
        if (!handler.hasDatabaseFileOnDisk()) {
            return 0L;
        }
        try {
            return handler.getOrCreateDatabase().getLastEntryTimestamp();
        } catch (IllegalStateException e) {
            Log.w(TAG, "Handler is closed, returning 0 last entry timestamp", e);
            return 0L;
        }
    }

    void removeUser(@UserIdInt int userId) {
        synchronized (mLock) {
            UserDatabaseHandler handler = mUserHandlers.get(userId);
            if (handler != null) {
                handler.close();
                mUserHandlers.remove(userId);
            }
        }
    }

    @Override
    public void close() {
        synchronized (mLock) {
            for (int i = 0; i < mUserHandlers.size(); i++) {
                mUserHandlers.valueAt(i).close();
            }
            mUserHandlers.clear();
        }
    }

    class UserDatabaseHandler implements AutoCloseable {
        private volatile boolean mClosed = false;
        final @UserIdInt int mUserId;
        final File mFolder;
        private final ExecutorService mExecutor;
        private SqliteAuditLogDatabase mDatabase;

        UserDatabaseHandler(@UserIdInt int userId, File folder) {
            mUserId = userId;
            mFolder = folder;
            mExecutor = mInjector.createExecutor();
        }

        void execute(Runnable runnable) {
            if (mClosed) {
                Log.w(TAG, "Executor is shut down, dropping task");
                return;
            }
            try {
                mExecutor.execute(runnable);
            } catch (RejectedExecutionException e) {
                Log.w(TAG, "Executor rejected task", e);
            }
        }

        boolean hasDatabaseFileOnDisk() {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            return dbFile.exists();
        }

        /**
         * Returns the database instance, opening it if necessary.
         *
         * @throws IllegalStateException if the database handler is closed.
         */
        synchronized SqliteAuditLogDatabase getOrCreateDatabase() {
            if (mClosed) {
                throw new IllegalStateException("Database handler is closed");
            }
            if (mDatabase == null) {
                long maxSize = (long) mInjector.auditModeLogFileMaxSizeKb() * 1024L;
                mDatabase = new SqliteAuditLogDatabase(mContext, mFolder, maxSize);
            }
            return mDatabase;
        }

        @Override
        public void close() {
            synchronized (this) {
                if (mClosed) {
                    return;
                }
                mClosed = true;
            }
            mExecutor.shutdown();
            try {
                if (!mExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    mExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                mExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
            synchronized (this) {
                if (mDatabase != null) {
                    mDatabase.close();
                    mDatabase = null;
                }
            }
        }
    }
}
