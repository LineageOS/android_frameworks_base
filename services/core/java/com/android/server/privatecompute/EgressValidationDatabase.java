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
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.SystemClock;
import android.service.personalcontext.hint.ContextHint;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * SQLite database helper for Egress Validation Service.
 * Simplified to a single-table database containing only hint payloads,
 * completely eliminating Room dependencies for compatibility with PccNext framework.
 * Natively extends {@link SQLiteOpenHelper} with package-private encapsulation.
 */
final class EgressValidationDatabase extends SQLiteOpenHelper {
    private static final String TAG = "EgressValidationDatabase";
    private static final String DATABASE_NAME = "egress_validation.db";
    private static final int DATABASE_VERSION = 1;

    // Table and Columns
    private static final String TABLE_HINTS = "hints";
    private static final String COLUMN_ID = "id";
    private static final String COLUMN_SCOPED_SESSION_ID = "scoped_session_id";
    private static final String COLUMN_HINT_BLOB = "hint_blob";
    private static final String COLUMN_TIMESTAMP = "timestamp";

    private static final String CREATE_TABLE_HINTS =
            "CREATE TABLE " + TABLE_HINTS + " ("
                    + COLUMN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + COLUMN_SCOPED_SESSION_ID + " TEXT NOT NULL, "
                    + COLUMN_HINT_BLOB + " BLOB NOT NULL, "
                    + COLUMN_TIMESTAMP + " INTEGER NOT NULL"
                    + ");";

    private static final String CREATE_INDEX_SCOPED_SESSION_ID =
            "CREATE INDEX index_hints_scoped_session_id ON " + TABLE_HINTS
                    + "(" + COLUMN_SCOPED_SESSION_ID + ");";

    EgressValidationDatabase(@NonNull Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    /**
     * Creates the database tables and associated indexes.
     * Specifically, creates the "hints" table to store streamed hint payloads.
     *
     * @param db The {@link SQLiteDatabase} instance.
     */
    @Override
    public void onCreate(SQLiteDatabase db) {
        try {
            db.execSQL(CREATE_TABLE_HINTS);
            db.execSQL(CREATE_INDEX_SCOPED_SESSION_ID);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to create database tables", e);
        }
    }

    /**
     * Handles database upgrades by dropping the existing tables and recreating them.
     *
     * @param db The {@link SQLiteDatabase} instance.
     * @param oldVersion The old database version.
     * @param newVersion The new database version.
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        try {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_HINTS);
            onCreate(db);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to upgrade database tables", e);
        }
    }

    /**
     * Deletes all hints for a session, scoped by the combined "userId:sessionId" string.
     */
    @WorkerThread
    void deleteSession(@NonNull String scopedSessionId) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(TABLE_HINTS, COLUMN_SCOPED_SESSION_ID + " = ?",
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
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                long now = SystemClock.elapsedRealtime();
                for (ContextHint hint : hints) {
                    byte[] blob = EgressValidationUtils.fromContextHint(hint);
                    if (blob != null) {
                        ContentValues values = new ContentValues();
                        values.put(COLUMN_SCOPED_SESSION_ID, scopedSessionId);
                        values.put(COLUMN_HINT_BLOB, blob);
                        values.put(COLUMN_TIMESTAMP, now);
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
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor cursor = db.query(TABLE_HINTS, new String[]{COLUMN_HINT_BLOB},
                    COLUMN_SCOPED_SESSION_ID + " = ?", new String[]{scopedSessionId},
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
     * Wipes all tables from the database.
     */
    @WorkerThread
    void clearAllTables() {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete(TABLE_HINTS, null, null);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to clear database tables", e);
        }
    }
}
