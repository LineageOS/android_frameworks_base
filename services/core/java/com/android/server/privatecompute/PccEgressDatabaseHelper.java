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

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

/**
 * Shared SQLite open helper that creates and upgrades both hints and reminders tables.
 * References schemas defined in their respective feature DAO files.
 */
class PccEgressDatabaseHelper extends SQLiteOpenHelper {
    private static final String TAG = "PccEgressDatabaseHelper";
    private static final String DATABASE_NAME = "pcc_sandbox.db";
    private static final String LEGACY_DATABASE_NAME = "egress_validation.db";
    private static final int DATABASE_VERSION = 1;

    PccEgressDatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
        cleanupLegacyDatabase(context);
    }

    private void cleanupLegacyDatabase(Context context) {
        try {
            context.deleteDatabase(LEGACY_DATABASE_NAME);
        } catch (Exception e) {
            Log.w(TAG, "Failed to clean up legacy database: " + LEGACY_DATABASE_NAME, e);
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        try {
            db.execSQL(EgressValidationDatabase.CREATE_TABLE_HINTS);
            db.execSQL(EgressValidationDatabase.CREATE_INDEX_SCOPED_SESSION_ID);
            db.execSQL(EgressReminderDatabaseHandler.CREATE_TABLE_REMINDERS);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to create database tables", e);
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        try {
            db.execSQL("DROP TABLE IF EXISTS " + EgressValidationDatabase.TABLE_HINTS);
            db.execSQL("DROP TABLE IF EXISTS " + EgressReminderDatabaseHandler.TABLE_REMINDERS);
            onCreate(db);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to upgrade database tables", e);
        }
    }
}
