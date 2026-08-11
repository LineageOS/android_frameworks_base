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
import android.annotation.WorkerThread;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.os.SystemClock;
import android.service.personalcontext.hint.ContextHint;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Data Access Object (DAO) for Egress Validation hints.
 * Delegates database connection and lifecycle to {@link PccEgressDatabaseHelper}.
 */
final class EgressValidationDatabase {
    private static final String TAG = "EgressValidationDatabase";
    private final PccEgressDatabaseHelper mDbHelper;

    // Database schema constants
    static final String TABLE_HINTS = "hints";
    static final String COLUMN_HINT_ID = "id";
    static final String COLUMN_HINT_SCOPED_SESSION_ID = "scoped_session_id";
    static final String COLUMN_HINT_BLOB = "hint_blob";
    static final String COLUMN_HINT_TIMESTAMP = "timestamp";

    static final String CREATE_TABLE_HINTS =
            "CREATE TABLE " + TABLE_HINTS + " ("
                    + COLUMN_HINT_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + COLUMN_HINT_SCOPED_SESSION_ID + " TEXT NOT NULL, "
                    + COLUMN_HINT_BLOB + " BLOB NOT NULL, "
                    + COLUMN_HINT_TIMESTAMP + " INTEGER NOT NULL"
                    + ");";

    static final String CREATE_INDEX_SCOPED_SESSION_ID =
            "CREATE INDEX index_hints_scoped_session_id ON " + TABLE_HINTS
                    + "(" + COLUMN_HINT_SCOPED_SESSION_ID + ");";

    EgressValidationDatabase(@NonNull PccEgressDatabaseHelper dbHelper) {
        mDbHelper = dbHelper;
    }

    /**
     * Deletes all hints for a session, scoped by the combined "userId:sessionId" string.
     */
    @WorkerThread
    void deleteSession(@NonNull String scopedSessionId) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            db.delete(TABLE_HINTS,
                    COLUMN_HINT_SCOPED_SESSION_ID + " = ?",
                    new String[]{scopedSessionId});
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to delete session for key: " + scopedSessionId, e);
        }
    }

    /**
     * Inserts a list of streamed hints for a session within a single transaction,
     * performing a single, highly optimized batch write to the database.
     */
    @WorkerThread
    void insertHints(@NonNull String scopedSessionId, @NonNull List<ContextHint> hints) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            db.beginTransaction();
            try {
                long now = SystemClock.elapsedRealtime();
                for (ContextHint hint : hints) {
                    byte[] blob = EgressValidationUtils.fromContextHint(hint);
                    if (blob != null) {
                        ContentValues values = new ContentValues();
                        values.put(COLUMN_HINT_SCOPED_SESSION_ID, scopedSessionId);
                        values.put(COLUMN_HINT_BLOB, blob);
                        values.put(COLUMN_HINT_TIMESTAMP, now);
                        db.insert(TABLE_HINTS, null, values);
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to insert batch hints for key: " + scopedSessionId, e);
        }
    }

    /**
     * Retrieves all hints associated with a session, scoped by the combined
     * "userId:sessionId" string.
     */
    @NonNull
    @WorkerThread
    List<ContextHint> getHintsForSession(@NonNull String scopedSessionId) {
        List<ContextHint> hints = new ArrayList<>();
        try {
            SQLiteDatabase db = mDbHelper.getReadableDatabase();
            try (Cursor cursor = db.query(TABLE_HINTS,
                    new String[]{COLUMN_HINT_BLOB},
                    COLUMN_HINT_SCOPED_SESSION_ID + " = ?",
                    new String[]{scopedSessionId},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    do {
                        byte[] blob = cursor.getBlob(0);
                        ContextHint hint = EgressValidationUtils.toContextHint(blob);
                        if (hint != null) {
                            hints.add(hint);
                        }
                    } while (cursor.moveToNext());
                }
            }
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to retrieve hints for session key: " + scopedSessionId, e);
        }
        return hints;
    }

    /**
     * Deletes all entries from the validation hints table.
     */
    @WorkerThread
    void clearHintsTable() {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            db.delete(TABLE_HINTS, null, null);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to clear validation hints table", e);
        }
    }
}
