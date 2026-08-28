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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.AuditLogDataQuery;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.PersistableBundle;
import android.os.Process;
import android.util.Base64;
import android.util.JsonWriter;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Manages the SQLite database operations for PCC audit logs, including table creation, database
 * setup, raw synchronous insertions where when full, 10% of the oldest data is evicted, simple
 * chronological reading, and cleanup.
 *
 * <p>This class is thread-safe; all database operations and capacity caching are synchronized
 * internally using an instance lock.
 */
class SqliteAuditLogDatabase implements AutoCloseable {
    private static final String TAG = "SqliteAuditLogDatabase";

    private final Context mContext;
    private final File mFolder;
    private final long mMaxSize;
    private final SqliteAuditLogHelper mSqliteHelper;
    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private long mCachedPageSize = -1;
    @GuardedBy("mLock")
    private long mCachedDbSize = -1;
    @GuardedBy("mLock")
    private int mInsertCountSinceLastCheck = 0;
    private static final int DB_SIZE_CHECK_INTERVAL = 10;
    private static final double DB_EVICTION_PERCENTAGE = 0.10;

    static final int JSON_EXPORT_VERSION = 1;

    @VisibleForTesting
    static final long RETENTION_MODE_ALL_MILLIS = TimeUnit.HOURS.toMillis(12);
    @VisibleForTesting
    static final long RETENTION_MODE_LIMITED_MILLIS = TimeUnit.HOURS.toMillis(72);

    static final String KEY_IS_LIMITED_DATA = "is_limited_data";
    static final String KEY_DATA_BUNDLE = "data_bundle";
    private static final String KEY_FEATURE = AuditLogBundleKeys.FEATURE;
    private static final String KEY_ENTRY_TYPE = AuditLogBundleKeys.ENTRY_TYPE;
    private static final String KEY_TRIGGER = AuditLogBundleKeys.TRIGGER;
    private static final String KEY_EGRESS_PACKAGE_NAME = AuditLogBundleKeys.EGRESS_PACKAGE_NAME;
    private static final String KEY_DESTINATION_UID = AuditLogBundleKeys.DESTINATION_UID;
    private static final String KEY_QUERY = AuditLogBundleKeys.QUERY;
    private static final String KEY_RESPONSE = AuditLogBundleKeys.RESPONSE;

    SqliteAuditLogDatabase(Context context, File folder, long maxSize) {
        mContext = context;
        mFolder = folder;
        mMaxSize = maxSize;
        mSqliteHelper = new SqliteAuditLogHelper(context, folder);
    }

    /**
     * Inserts an audit log record into the database synchronously, evicting rows if at capacity.
     */
    void write(
            long realTimeNanos,
            long currentTimeMillis,
            int callingUid,
            @NonNull String callingPackage,
            @NonNull PersistableBundle bundle) {
        write(
                realTimeNanos,
                currentTimeMillis,
                callingUid,
                callingPackage,
                bundle,
                null);
    }

    void write(
            long realTimeNanos,
            long currentTimeMillis,
            int callingUid,
            @NonNull String callingPackage,
            @NonNull PersistableBundle bundle,
            @Nullable String gatewayPackageName) {
        String egressPackageName = bundle.getString(KEY_EGRESS_PACKAGE_NAME);
        int destinationUid = bundle.getInt(KEY_DESTINATION_UID, Process.INVALID_UID);
        if (egressPackageName == null
                && destinationUid != Process.INVALID_UID
                && mContext != null) {
            egressPackageName = mContext.getPackageManager().getNameForUid(destinationUid);
        }

        synchronized (mLock) {
            try {
                SQLiteDatabase db = mSqliteHelper.getWritableDatabase();

                if (shouldTrim(db)) {
                    trim(db);
                }

                insertEntry(
                        db,
                        realTimeNanos,
                        currentTimeMillis,
                        callingUid,
                        callingPackage,
                        bundle,
                        gatewayPackageName,
                        egressPackageName,
                        destinationUid);
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error writing audit log to database", e);
            } catch (RuntimeException e) {
                Log.e(TAG, "Runtime error writing audit log to database", e);
            }
        }
    }

    /**
     * Estimate the size on disk using page size and count.
     *
     * @return true if the size is larger than {@link #mMaxSize}
     */
    @GuardedBy("mLock")
    private boolean shouldTrim(SQLiteDatabase db) {
        if (mCachedDbSize == -1 || mInsertCountSinceLastCheck >= DB_SIZE_CHECK_INTERVAL) {
            mCachedDbSize = estimateDbSizeOnDisk(db);
            mInsertCountSinceLastCheck = 0;
        }
        return mCachedDbSize >= mMaxSize;
    }

    /**
     * Purge obsolete data based on retention policy and then, if still over capacity, delete the
     * {@link DB_EVICTION_PERCENTAGE} oldest entries.
     */
    @GuardedBy("mLock")
    private void trim(SQLiteDatabase db) {
        deleteObsoleteData(db);
        if (!shouldTrim(db)) {
            return;
        }

        long totalRows = DatabaseUtils.queryNumEntries(db, SqliteAuditLogSchema.TABLE_NAME);
        int rowsToDelete = (int) Math.ceil(totalRows * DB_EVICTION_PERCENTAGE);
        if (rowsToDelete > 0) {
            long deleteStartTime = System.currentTimeMillis();
            db.execSQL(
                    "DELETE FROM "
                            + SqliteAuditLogSchema.TABLE_NAME
                            + " WHERE id IN ("
                            + "SELECT id FROM "
                            + SqliteAuditLogSchema.TABLE_NAME
                            + " ORDER BY id ASC LIMIT "
                            + rowsToDelete
                            + ");");
            long deleteElapsed = System.currentTimeMillis() - deleteStartTime;
            Log.i(
                    TAG,
                    "Database capacity limit reached ("
                            + mCachedDbSize
                            + " bytes). "
                            + "Evicted oldest "
                            + rowsToDelete
                            + " rows (10% of "
                            + totalRows
                            + ") in "
                            + deleteElapsed
                            + "ms.");
            mCachedDbSize = -1;
        }
    }

    @GuardedBy("mLock")
    private void insertEntry(
            SQLiteDatabase db,
            long realTimeNanos,
            long currentTimeMillis,
            int callingUid,
            @NonNull String callingPackage,
            @NonNull PersistableBundle bundle,
            @Nullable String gatewayPackageName,
            @Nullable String egressPackageName,
            int destinationUid) {
        ContentValues values = new ContentValues();
        values.put(SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS, realTimeNanos);
        values.put(SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS, currentTimeMillis);
        values.put(SqliteAuditLogSchema.COLUMN_AUDITED_UID, callingUid);
        values.put(SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME, callingPackage);
        values.put(SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME, gatewayPackageName);

        int isLimitedData = bundle.getBoolean(KEY_IS_LIMITED_DATA, false) ? 1 : 0;
        @AuditLogDataEntry.AuditFeature int feature = bundle.getInt(KEY_FEATURE, 0);
        @AuditLogDataEntry.EntryType int entryType = bundle.getInt(KEY_ENTRY_TYPE, 0);
        String trigger = bundle.getString(KEY_TRIGGER);
        String query = bundle.getString(KEY_QUERY);
        String response = bundle.getString(KEY_RESPONSE);

        PersistableBundle clientBundle =
                bundle.getPersistableBundle(KEY_DATA_BUNDLE);
        byte[] dataBundle =
                serializeBundle(clientBundle != null ? clientBundle : bundle);

        values.put(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA, isLimitedData);
        values.put(SqliteAuditLogSchema.COLUMN_FEATURE, feature);
        values.put(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE, entryType);
        values.put(SqliteAuditLogSchema.COLUMN_TRIGGER, trigger);
        values.put(SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME, egressPackageName);
        values.put(SqliteAuditLogSchema.COLUMN_DESTINATION_UID, destinationUid);
        values.put(SqliteAuditLogSchema.COLUMN_QUERY, query);
        values.put(SqliteAuditLogSchema.COLUMN_RESPONSE, response);

        values.put(SqliteAuditLogSchema.COLUMN_DATA_BUNDLE, dataBundle);

        long rowId = db.insert(SqliteAuditLogSchema.TABLE_NAME, null, values);
        if (rowId != -1) {
            if (mCachedDbSize != -1) {
                mCachedDbSize += dataBundle.length;
            }
            mInsertCountSinceLastCheck++;
            PrivateComputeStatsLogUtil.logPccAuditLogRecordInserted(
                    entryType,
                    dataBundle != null ? dataBundle.length : 0);
        } else {
            Log.e(TAG, "Failed to insert audit log entry into SQLite database");
        }
    }

    /** Reads all chronological audit log entries from the database. */
    List<AuditLogEntry> read() {
        List<AuditLogEntry> entries = new ArrayList<>();
        synchronized (mLock) {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            if (!dbFile.exists()) {
                return entries;
            }

            SQLiteDatabase db = mSqliteHelper.getReadableDatabase();
            List<String> selectionArgs = new ArrayList<>();
            String selection = getRetentionSelection(System.currentTimeMillis(), selectionArgs);
            try (Cursor cursor =
                    db.query(
                            SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {
                                SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS,
                                SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS,
                                SqliteAuditLogSchema.COLUMN_AUDITED_UID,
                                SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME,
                                SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA,
                                SqliteAuditLogSchema.COLUMN_ENTRY_TYPE,
                                SqliteAuditLogSchema.COLUMN_FEATURE,
                                SqliteAuditLogSchema.COLUMN_TRIGGER,
                                SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME,
                                SqliteAuditLogSchema.COLUMN_DESTINATION_UID,
                                SqliteAuditLogSchema.COLUMN_QUERY,
                                SqliteAuditLogSchema.COLUMN_RESPONSE,
                                SqliteAuditLogSchema.COLUMN_DATA_BUNDLE
                            },
                            selection,
                            selectionArgs.toArray(new String[0]),
                            null,
                            null,
                            SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS + " ASC")) {
                int realTimeNanosIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS);
                int currentTimeMillisIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS);
                int callingUidIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_AUDITED_UID);
                int callingPackageIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME);
                int isLimitedDataIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA);
                int entryTypeIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE);
                int featureIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_FEATURE);
                int triggerIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_TRIGGER);
                int egressPkgIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME);
                int destUidIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_DESTINATION_UID);
                int queryIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_QUERY);
                int responseIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_RESPONSE);
                int dataBundleIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_DATA_BUNDLE);

                while (cursor.moveToNext()) {
                    long realTimeNanos = cursor.getLong(realTimeNanosIdx);
                    long currentTimeMillis = cursor.getLong(currentTimeMillisIdx);
                    int callingUid = cursor.getInt(callingUidIdx);
                    String callingPackage = cursor.getString(callingPackageIdx);
                    boolean isLimitedData = cursor.getInt(isLimitedDataIdx) != 0;
                    int entryType = cursor.getInt(entryTypeIdx);
                    int feature = cursor.getInt(featureIdx);
                    String trigger = cursor.getString(triggerIdx);
                    String egressPackageName = cursor.getString(egressPkgIdx);
                    int destinationUid = cursor.getInt(destUidIdx);
                    String query = cursor.getString(queryIdx);
                    String response = cursor.getString(responseIdx);
                    byte[] bundleBytes = cursor.getBlob(dataBundleIdx);

                    try {
                        PersistableBundle bundle =
                                PersistableBundle.readFromStream(
                                        new ByteArrayInputStream(bundleBytes));
                        bundle.putBoolean(KEY_IS_LIMITED_DATA, isLimitedData);
                        if (entryType != 0) {
                            bundle.putInt(KEY_ENTRY_TYPE, entryType);
                        }
                        if (feature != 0) {
                            bundle.putInt(KEY_FEATURE, feature);
                        }
                        if (trigger != null) {
                            bundle.putString(KEY_TRIGGER, trigger);
                        }
                        if (egressPackageName != null) {
                            bundle.putString(KEY_EGRESS_PACKAGE_NAME, egressPackageName);
                        }
                        if (destinationUid != -1) {
                            bundle.putInt(KEY_DESTINATION_UID, destinationUid);
                        }
                        if (query != null) {
                            bundle.putString(KEY_QUERY, query);
                        }
                        if (response != null) {
                            bundle.putString(KEY_RESPONSE, response);
                        }
                        entries.add(
                                new AuditLogEntry(
                                        bundle,
                                        realTimeNanos,
                                        currentTimeMillis,
                                        callingPackage,
                                        callingUid));
                    } catch (IOException e) {
                        Log.e(TAG, "Failed to deserialize bundle from DB", e);
                    }
                }
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error reading audit logs from database", e);
            } catch (RuntimeException e) {
                Log.e(TAG, "Runtime error reading audit logs from database", e);
            }
        }
        return entries;
    }

    /** Reads structured audit log entries matching the query criteria. */
    List<AuditLogDataEntry> readDataEntries(AuditLogDataQuery query) {
        List<AuditLogDataEntry> entries = new ArrayList<>();
        synchronized (mLock) {
            if (query.getPaginationToken() != null) {
                try {
                    Long.parseLong(query.getPaginationToken());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "Invalid pagination token: " + query.getPaginationToken(), e);
                }
            }

            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            if (!dbFile.exists()) {
                return entries;
            }

            SQLiteDatabase db = mSqliteHelper.getReadableDatabase();

            List<String> clauses = new ArrayList<>();
            List<String> selectionArgs = new ArrayList<>();

            clauses.add(getRetentionSelection(System.currentTimeMillis(), selectionArgs));

            if (query.getAuditedPackageName() != null) {
                clauses.add(SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME + " = ?");
                selectionArgs.add(query.getAuditedPackageName());
            }

            if (query.hasFeature()) {
                clauses.add(SqliteAuditLogSchema.COLUMN_FEATURE + " = ?");
                selectionArgs.add(String.valueOf(query.getFeature()));
            }

            if (query.getPaginationToken() != null) {
                long lastId = Long.parseLong(query.getPaginationToken());
                clauses.add(SqliteAuditLogSchema.COLUMN_ID + " > ?");
                selectionArgs.add(String.valueOf(lastId));
            }

            String selectionStr = String.join(" AND ", clauses);
            String[] selectionArgsArr = selectionArgs.toArray(new String[0]);

            String limit = null;
            if (query.getMaxNumberOfEntries() != Integer.MAX_VALUE) {
                limit = String.valueOf(query.getMaxNumberOfEntries());
            }

            try (Cursor cursor =
                    db.query(
                            SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {
                                SqliteAuditLogSchema.COLUMN_ID,
                                SqliteAuditLogSchema.COLUMN_ENTRY_TYPE,
                                SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS,
                                SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME,
                                SqliteAuditLogSchema.COLUMN_FEATURE,
                                SqliteAuditLogSchema.COLUMN_TRIGGER,
                                SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME,
                                SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME,
                                SqliteAuditLogSchema.COLUMN_QUERY,
                                SqliteAuditLogSchema.COLUMN_RESPONSE
                            },
                            selectionStr,
                            selectionArgsArr,
                            null,
                            null,
                            SqliteAuditLogSchema.COLUMN_ID + " ASC",
                            limit)) {

                int idIdx = cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_ID);
                int entryTypeIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE);
                int timestampIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS);
                int auditedPkgIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME);
                int featureIdx = cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_FEATURE);
                int triggerIdx = cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_TRIGGER);
                int egressPackageNameIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME);
                int gatewayPackageNameIdx =
                        cursor.getColumnIndexOrThrow(
                                SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME);
                int queryIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_QUERY);
                int responseIdx =
                        cursor.getColumnIndexOrThrow(SqliteAuditLogSchema.COLUMN_RESPONSE);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idIdx);
                    @AuditLogDataEntry.EntryType int entryType = cursor.getInt(entryTypeIdx);
                    long timestamp = cursor.getLong(timestampIdx);
                    String auditedPkg = cursor.getString(auditedPkgIdx);
                    @AuditLogDataEntry.AuditFeature int feature = cursor.getInt(featureIdx);
                    String trigger = cursor.getString(triggerIdx);
                    String egressPackageName = cursor.getString(egressPackageNameIdx);
                    String gatewayPackageName = cursor.getString(gatewayPackageNameIdx);
                    String egressedQuery = cursor.getString(queryIdx);
                    String response = cursor.getString(responseIdx);

                    AuditLogDataEntry entry =
                            new AuditLogDataEntry.Builder()
                                    .setEntryType(entryType)
                                    .setAuditTimestampMillis(timestamp)
                                    .setAuditedPackageName(auditedPkg)
                                    .setFeature(feature)
                                    .setProactiveAssistanceQueryTriggerPackageName(trigger)
                                    .setGatewayPackageName(gatewayPackageName)
                                    .setEgressPackageName(egressPackageName)
                                    .setEgressedQuery(egressedQuery)
                                    .setResponse(response)
                                    .setPaginationToken(String.valueOf(id))
                                    .build();
                    entries.add(entry);
                }
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error reading audit log data entries", e);
            } catch (RuntimeException e) {
                Log.e(TAG, "Runtime error reading audit log data entries", e);
            }
        }
        return entries;
    }

    /**
     * Streams all audit log database entries as a JSON array to the provided {@link Writer}.
     */
    @SuppressWarnings("Recycle")
    void exportToJson(Writer writer) throws IOException {
        Cursor cursor;
        synchronized (mLock) {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            if (!dbFile.exists()) {
                writer.write("{\"version\":" + JSON_EXPORT_VERSION + ",\"entries\":[]}");
                writer.flush();
                return;
            }

            SQLiteDatabase db = mSqliteHelper.getReadableDatabase();
            List<String> selectionArgs = new ArrayList<>();
            String selection = getRetentionSelection(System.currentTimeMillis(), selectionArgs);
            try {
                cursor =
                        db.query(
                                SqliteAuditLogSchema.TABLE_NAME,
                                /* columns= */ null,
                                /* selection= */ selection,
                                /* selectionArgs= */ selectionArgs.toArray(new String[0]),
                                /* groupBy= */ null,
                                /* having= */ null,
                                SqliteAuditLogSchema.COLUMN_ID + " ASC");
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error querying audit log database for JSON export", e);
                throw new IOException(
                        "SQLite error querying audit log database for JSON export", e);
            }
        }

        try (Cursor finalCursor = cursor;
                JsonWriter jsonWriter = new JsonWriter(writer)) {

            writeCursorToJson(jsonWriter, finalCursor);
            jsonWriter.flush();
        } catch (SQLiteException e) {
            Log.e(TAG, "SQLite error during JSON export iteration", e);
            throw new IOException("SQLite error during JSON export iteration", e);
        }
    }

    private static void writeCursorToJson(JsonWriter jsonWriter, Cursor cursor)
            throws IOException {
        jsonWriter.beginObject();
        jsonWriter.name("version").value(JSON_EXPORT_VERSION);
        jsonWriter.name("entries");
        jsonWriter.beginArray();
        while (cursor.moveToNext()) {
            jsonWriter.beginObject();
            for (int i = 0; i < cursor.getColumnCount(); i++) {
                String columnName = cursor.getColumnName(i);
                int columnType = cursor.getType(i);

                if (columnName.equals(SqliteAuditLogSchema.COLUMN_DATA_BUNDLE)) {
                    byte[] bundleBytes = cursor.getBlob(i);
                    if (bundleBytes != null && bundleBytes.length > 0) {
                        PersistableBundle bundle = null;
                        try {
                            bundle = PersistableBundle.readFromStream(
                                    new ByteArrayInputStream(bundleBytes));
                        } catch (IOException e) {
                            Log.e(TAG,
                                    "Failed to deserialize data bundle blob for JSON export",
                                    e);
                        }
                        if (bundle != null && !bundle.isEmpty()) {
                            jsonWriter.name(columnName);
                            writeBundleToJson(jsonWriter, bundle);
                        }
                    }
                } else if (columnName.equals(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)) {
                    jsonWriter.name(columnName).value(cursor.getInt(i) != 0);
                } else {
                    if (cursor.isNull(i)) {
                        continue;
                    }
                    switch (columnType) {
                        case Cursor.FIELD_TYPE_INTEGER ->
                                jsonWriter.name(columnName).value(cursor.getLong(i));
                        case Cursor.FIELD_TYPE_STRING ->
                                jsonWriter.name(columnName).value(cursor.getString(i));
                        case Cursor.FIELD_TYPE_FLOAT ->
                                jsonWriter.name(columnName).value(cursor.getDouble(i));
                        case Cursor.FIELD_TYPE_BLOB -> {
                            byte[] blob = cursor.getBlob(i);
                            jsonWriter.name(columnName).value(
                                    Base64.encodeToString(blob, Base64.NO_WRAP));
                        }
                        default ->
                                Log.w(TAG, "Skipping unknown column type: " + columnType
                                        + " for column: " + columnName);
                    }
                }
            }
            jsonWriter.endObject();
        }
        jsonWriter.endArray();
        jsonWriter.endObject();
    }

    // PersistableBundle.get(String) is deprecated but it is the only way to retrieve
    // values generically when iterating over keySet() without knowing their types.
    @SuppressWarnings("deprecation")
    private static void writeBundleToJson(JsonWriter jsonWriter, PersistableBundle bundle)
            throws IOException {
        if (bundle == null) {
            jsonWriter.nullValue();
            return;
        }
        jsonWriter.beginObject();
        for (String key : bundle.keySet()) {
            Object val = bundle.get(key);
            jsonWriter.name(key);
            writePersistableValueToJson(jsonWriter, val);
        }
        jsonWriter.endObject();
    }

    private static void writePersistableValueToJson(JsonWriter jsonWriter, Object val)
            throws IOException {
        if (val == null) {
            jsonWriter.nullValue();
        } else if (val instanceof Boolean) {
            jsonWriter.value((Boolean) val);
        } else if (val instanceof Integer) {
            jsonWriter.value((Integer) val);
        } else if (val instanceof Long) {
            jsonWriter.value((Long) val);
        } else if (val instanceof Double) {
            double d = (Double) val;
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                jsonWriter.nullValue();
            } else {
                jsonWriter.value(d);
            }
        } else if (val instanceof String) {
            jsonWriter.value((String) val);
        } else if (val instanceof PersistableBundle) {
            writeBundleToJson(jsonWriter, (PersistableBundle) val);
        } else if (val instanceof boolean[]) {
            jsonWriter.beginArray();
            for (boolean b : (boolean[]) val) {
                jsonWriter.value(b);
            }
            jsonWriter.endArray();
        } else if (val instanceof int[]) {
            jsonWriter.beginArray();
            for (int i : (int[]) val) {
                jsonWriter.value(i);
            }
            jsonWriter.endArray();
        } else if (val instanceof long[]) {
            jsonWriter.beginArray();
            for (long l : (long[]) val) {
                jsonWriter.value(l);
            }
            jsonWriter.endArray();
        } else if (val instanceof double[]) {
            jsonWriter.beginArray();
            for (double d : (double[]) val) {
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    jsonWriter.nullValue();
                } else {
                    jsonWriter.value(d);
                }
            }
            jsonWriter.endArray();
        } else if (val instanceof String[]) {
            jsonWriter.beginArray();
            for (String s : (String[]) val) {
                jsonWriter.value(s);
            }
            jsonWriter.endArray();
        } else if (val instanceof byte[]) {
            jsonWriter.value(Base64.encodeToString((byte[]) val, Base64.NO_WRAP));
        } else {
            jsonWriter.value(val.toString());
        }
    }

    /** Deletes all entries inside the table and vacuums the database. */
    void clear() {
        synchronized (mLock) {
            try {
                SQLiteDatabase db = mSqliteHelper.getWritableDatabase();
                int deletedRows = db.delete(SqliteAuditLogSchema.TABLE_NAME, null, null);
                db.execSQL("VACUUM;");
                Log.i(TAG, "Cleared and vacuumed " + deletedRows + " audit log entries.");
                mCachedDbSize = -1;
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error clearing audit log table in database", e);
            } catch (RuntimeException e) {
                Log.e(TAG, "Runtime error clearing audit log table in database", e);
            }
        }
    }

    /**
     * Estimates the database file size on disk by subtracting free pages from total pages.
     *
     * <p>SQLite does not automatically shrink the database file size after rows are deleted (unless
     * VACUUM is run, which is expensive). Instead, deleted pages are moved to a "freelist" to be
     * reused for future insertions.
     *
     * <p>By subtracting the freelist count from the page count, we get the number of pages actively
     * holding data. This prevents the eviction logic from triggering repeatedly after a deletion
     * (since the raw file size/page count wouldn't decrease without VACUUM).
     *
     * <p>Note: This estimation only counts the main database file. Because WAL mode is enabled, the
     * actual disk usage may temporarily exceed the cap by the size of the uncheckpointed -wal file
     * (up to SQLite's wal_autocheckpoint threshold).
     *
     * <p>To minimize overhead in the audit logging path, this method is executed periodically
     * (every {@link #DB_SIZE_CHECK_INTERVAL} inserts) rather than on every insert, and the DB's
     * page size is cached after the first query.
     */
    @GuardedBy("mLock")
    private long estimateDbSizeOnDisk(SQLiteDatabase db) {
        if (mCachedPageSize == -1) {
            mCachedPageSize = DatabaseUtils.longForQuery(db, "PRAGMA page_size;", null);
        }
        long pageCount = DatabaseUtils.longForQuery(db, "PRAGMA page_count;", null);
        long freelistCount = DatabaseUtils.longForQuery(db, "PRAGMA freelist_count;", null);
        return (pageCount - freelistCount) * mCachedPageSize;
    }

    /** Returns the logical size of the database in bytes. */
    long getLogicalSizeBytes() {
        synchronized (mLock) {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            if (!dbFile.exists()) {
                return 0L;
            }
            try {
                SQLiteDatabase db = mSqliteHelper.getReadableDatabase();
                return estimateDbSizeOnDisk(db);
            } catch (SQLiteException e) {
                Log.e(TAG, "Failed to get database size", e);
                return 0L;
            }
        }
    }

    /** Returns the timestamp of the last audit log entry, or 0 if empty. */
    long getLastEntryTimestamp() {
        synchronized (mLock) {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            if (!dbFile.exists()) {
                return 0;
            }

            SQLiteDatabase db = mSqliteHelper.getReadableDatabase();
            try (Cursor cursor =
                    db.query(
                            SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS},
                            null,
                            null,
                            null,
                            null,
                            SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS + " DESC",
                            "1")) {
                if (cursor.moveToFirst()) {
                    return cursor.getLong(0);
                }
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error reading last entry timestamp", e);
            } catch (RuntimeException e) {
                Log.e(TAG, "Runtime error reading last entry timestamp", e);
            }
        }
        return 0;
    }

    /** Returns the database file size on disk in bytes, or 0 if it doesn't exist. */
    long getDatabaseFileSize() {
        synchronized (mLock) {
            File dbFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME);
            return dbFile.exists() ? dbFile.length() : 0;
        }
    }

    void deleteNonLimitedDataAndVacuum() {
        synchronized (mLock) {
            try {
                SQLiteDatabase db = mSqliteHelper.getWritableDatabase();
                int deletedRows = deleteNonLimitedData(db);
                if (deletedRows > 0) {
                    db.execSQL("VACUUM;");
                }
            } catch (SQLiteException e) {
                Log.e(TAG, "SQLite error deleting non-limited data and vacuuming", e);
            }
        }
    }

    @VisibleForTesting
    int deleteNonLimitedData(SQLiteDatabase db) {
        String whereClause = SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA + " = ?";
        String[] whereArgs = new String[] {"0"};

        int deletedRows = db.delete(SqliteAuditLogSchema.TABLE_NAME, whereClause, whereArgs);
        if (deletedRows > 0) {
            Log.d(TAG, "Deleted " + deletedRows + " non-limited audit log entries.");
            synchronized (mLock) {
                mCachedDbSize = -1;
            }
        }
        return deletedRows;
    }

    /**
     * Deletes rows given their individual retention period ({@link #RETENTION_MODE_ALL_MILLIS}
     * for data in "All" mode, {@link #RETENTION_MODE_LIMITED_MILLIS} for data in "Limited" mode).
     */
    @VisibleForTesting
    int deleteObsoleteData(SQLiteDatabase db) {
        List<String> whereArgs = new ArrayList<>();
        String whereClause =
                getRetentionClause(/* expired= */ true, System.currentTimeMillis(), whereArgs);

        int deletedRows =
                db.delete(
                        SqliteAuditLogSchema.TABLE_NAME,
                        whereClause,
                        whereArgs.toArray(new String[0]));
        if (deletedRows > 0) {
            Log.d(TAG, "Deleted " + deletedRows + " obsolete audit log entries.");
            synchronized (mLock) {
                mCachedDbSize = -1;
            }
        }
        return deletedRows;
    }

    /**
     * Builds a SQL WHERE selection string for non-expired rows according to retention policies.
     */
    private static String getRetentionSelection(
            long currentTimeMillis, List<String> selectionArgs) {
        return getRetentionClause(/* expired= */ false, currentTimeMillis, selectionArgs);
    }

    private static String getRetentionClause(
            boolean expired, long currentTimeMillis, List<String> args) {
        long cutoffAll = currentTimeMillis - RETENTION_MODE_ALL_MILLIS;
        long cutoffLimited = currentTimeMillis - RETENTION_MODE_LIMITED_MILLIS;

        args.add("0");
        args.add(String.valueOf(cutoffAll));
        args.add("1");
        args.add(String.valueOf(cutoffLimited));

        String op = expired ? " < ?" : " >= ?";
        return "(("
                + SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA
                + " = ? AND "
                + SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS
                + op
                + ") OR ("
                + SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA
                + " = ? AND "
                + SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS
                + op
                + "))";
    }

    private static byte[] serializeBundle(PersistableBundle bundle) {
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            bundle.writeToStream(stream);
            return stream.toByteArray();
        } catch (IOException e) {
            Log.e(TAG, "Failed to serialize client data bundle", e);
            return new byte[0];
        }
    }

    /** Closes the database helper connection pool. */
    @Override
    public void close() {
        mSqliteHelper.close();
    }

    /** OpenHelper to manage custom-folder SQLite life cycles. */
    static class SqliteAuditLogHelper extends SQLiteOpenHelper {
        SqliteAuditLogHelper(Context context, File folder) {
            super(
                    new CustomFolderDatabaseContext(context, folder),
                    SqliteAuditLogSchema.DATABASE_NAME,
                    SqliteAuditLogSchema.DATABASE_VERSION,
                    new SQLiteDatabase.OpenParams.Builder()
                            .setSynchronousMode(SQLiteDatabase.SYNC_MODE_NORMAL)
                            .addOpenFlags(SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
                            .build());
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL(SqliteAuditLogSchema.CREATE_TABLE_SQL);
            db.execSQL(SqliteAuditLogSchema.CREATE_INDEX_ENTRY_TYPE_TIMESTAMP_SQL);
            db.execSQL(SqliteAuditLogSchema.CREATE_INDEX_TIMESTAMP_SQL);
            db.execSQL(SqliteAuditLogSchema.CREATE_INDEX_IS_LIMITED_DATA_TIMESTAMP_SQL);
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // Audit logs are cache-like; wiping on schema upgrade is intentional.
            db.execSQL(SqliteAuditLogSchema.DROP_TABLE_SQL);
            onCreate(db);
        }

        @Override
        public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // Audit logs are cache-like; wiping on schema upgrade is intentional.
            db.execSQL(SqliteAuditLogSchema.DROP_TABLE_SQL);
            onCreate(db);
        }
    }

    /** A custom context wrapper that forces SQLite open targets to run inside mFolder CE path. */
    private static class CustomFolderDatabaseContext extends ContextWrapper {
        private final File mFolder;

        CustomFolderDatabaseContext(Context base, File folder) {
            super(base);
            mFolder = folder;
        }

        @Override
        public File getDatabasePath(String name) {
            return new File(mFolder, name);
        }

        @Override
        public SQLiteDatabase openOrCreateDatabase(
                String name, int mode, SQLiteDatabase.CursorFactory factory) {
            return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory);
        }

        @Override
        public SQLiteDatabase openOrCreateDatabase(
                String name,
                int mode,
                SQLiteDatabase.CursorFactory factory,
                DatabaseErrorHandler errorHandler) {
            return SQLiteDatabase.openOrCreateDatabase(
                    getDatabasePath(name).getPath(), factory, errorHandler);
        }
    }
}
