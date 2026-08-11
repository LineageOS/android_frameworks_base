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
import android.annotation.WorkerThread;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Data Access Object (DAO) for PCC Egress Notification Reminders.
 * Delegates database connection and lifecycle to {@link PccEgressDatabaseHelper}.
 */
final class EgressReminderDatabaseHandler {
    private static final String TAG = "EgressReminderDatabaseHandler";
    private final PccEgressDatabaseHelper mDbHelper;

    static final String TABLE_REMINDERS = "pcc_egress_reminders";
    static final String COLUMN_REMINDER_USER_ID = "user_id";
    static final String COLUMN_FEATURE_NAME = "feature_name";
    static final String COLUMN_REMINDER_ENABLED = "reminder_enabled";
    static final String COLUMN_REMINDER_PENDING = "reminder_pending";
    static final String COLUMN_LAST_REMINDER_TIMESTAMP = "last_reminder_timestamp";
    static final String COLUMN_LAST_EGRESS_TIMESTAMP = "last_egress_timestamp";
    static final String COLUMN_COMPONENT_NAME = "component_name";

    static final String CREATE_TABLE_REMINDERS =
            "CREATE TABLE " + TABLE_REMINDERS + " ("
                    + COLUMN_REMINDER_USER_ID + " INTEGER NOT NULL, "
                    + COLUMN_FEATURE_NAME + " TEXT NOT NULL, "
                    + COLUMN_REMINDER_ENABLED + " INTEGER NOT NULL, "
                    + COLUMN_REMINDER_PENDING + " INTEGER NOT NULL, "
                    + COLUMN_LAST_REMINDER_TIMESTAMP + " INTEGER NOT NULL, "
                    + COLUMN_LAST_EGRESS_TIMESTAMP + " INTEGER NOT NULL, "
                    + COLUMN_COMPONENT_NAME + " TEXT NOT NULL, "
                    + "PRIMARY KEY (" + COLUMN_REMINDER_USER_ID + ", " + COLUMN_FEATURE_NAME + ")"
                    + ");";

    EgressReminderDatabaseHandler(@NonNull PccEgressDatabaseHelper dbHelper) {
        mDbHelper = dbHelper;
    }

    /**
     * Records that a data egress attempt occurred for the user and feature.
     * Inserts a new row with default values if the user does not exist,
     * or updates the last_egress_timestamp and component_name.
     */
    @WorkerThread
    void recordEgress(int userId, @NonNull String featureName, long egressTime,
            @NonNull String componentName) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            ContentValues values = createContentValues(
                    null, null, null, null, null, egressTime, componentName);

            db.beginTransaction();
            try {
                if (getReminderStatesInternal(db, userId, featureName).isEmpty()) {
                    ContentValues insertValues = createContentValues(
                            userId, featureName, true, false, egressTime, egressTime,
                            componentName);
                    db.insert(TABLE_REMINDERS, null, insertValues);
                } else {
                    db.update(TABLE_REMINDERS, values,
                            COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?",
                            new String[]{String.valueOf(userId), featureName});
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to record egress for user: " + userId
                    + ", feature: " + featureName, e);
        }
    }

    /**
     * Resets the reminder state for a user and feature (or all features if featureName is null).
     * Starts a new 6-month countdown.
     */
    @WorkerThread
    void resetReminderState(int userId, @Nullable String featureName) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            ContentValues values = createContentValues(
                    null, null, true, false, System.currentTimeMillis(), 0L, null);

            String whereClause = (featureName != null)
                    ? COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?"
                    : COLUMN_REMINDER_USER_ID + " = ?";
            String[] whereArgs = (featureName != null)
                    ? new String[]{String.valueOf(userId), featureName}
                    : new String[]{String.valueOf(userId)};

            db.update(TABLE_REMINDERS, values, whereClause, whereArgs);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to reset reminder state for user: " + userId
                    + ", feature: " + featureName, e);
        }
    }

    /**
     * Records that a reminder was shown to the user for a feature, updating the last reminder
     * timestamp and clearing the pending flag.
     */
    @WorkerThread
    void recordReminderShown(int userId, @NonNull String featureName, long reminderTime) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            ContentValues values = createContentValues(
                    null, null, null, false, reminderTime, null, null);
            db.update(TABLE_REMINDERS, values,
                    COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?",
                    new String[]{String.valueOf(userId), featureName});
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to record reminder shown for user: " + userId
                    + ", feature: " + featureName, e);
        }
    }

    /**
     * Sets the reminder pending flag for a user and feature.
     */
    @WorkerThread
    void setReminderPending(int userId, @NonNull String featureName, boolean pending) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            ContentValues values = createContentValues(
                    null, null, null, pending, null, null, null);
            db.update(TABLE_REMINDERS, values,
                    COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?",
                    new String[]{String.valueOf(userId), featureName});
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to set reminder pending for user: " + userId
                    + ", feature: " + featureName, e);
        }
    }

    /**
     * Enables or disables reminders for the user and feature.
     */
    @WorkerThread
    void setReminderEnabled(int userId, @NonNull String featureName, boolean enabled) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            ContentValues values = createContentValues(
                    null, null, enabled, enabled ? null : false, null, null, null);
            db.update(TABLE_REMINDERS, values,
                    COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?",
                    new String[]{String.valueOf(userId), featureName});
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to set reminder enabled for user: " + userId
                    + ", feature: " + featureName, e);
        }
    }

    @NonNull
    private static ContentValues createContentValues(
            @Nullable Integer userId,
            @Nullable String featureName,
            @Nullable Boolean reminderEnabled,
            @Nullable Boolean reminderPending,
            @Nullable Long lastReminderTimestamp,
            @Nullable Long lastEgressTimestamp,
            @Nullable String componentName) {
        ContentValues values = new ContentValues();
        if (userId != null) {
            values.put(COLUMN_REMINDER_USER_ID, userId);
        }
        if (featureName != null) {
            values.put(COLUMN_FEATURE_NAME, featureName);
        }
        if (reminderEnabled != null) {
            values.put(COLUMN_REMINDER_ENABLED, reminderEnabled ? 1 : 0);
        }
        if (reminderPending != null) {
            values.put(COLUMN_REMINDER_PENDING, reminderPending ? 1 : 0);
        }
        if (lastReminderTimestamp != null) {
            values.put(COLUMN_LAST_REMINDER_TIMESTAMP, lastReminderTimestamp);
        }
        if (lastEgressTimestamp != null) {
            values.put(COLUMN_LAST_EGRESS_TIMESTAMP, lastEgressTimestamp);
        }
        if (componentName != null) {
            values.put(COLUMN_COMPONENT_NAME, componentName);
        }
        return values;
    }

    /**
     * Deletes all data for a specific user across all features.
     */
    @WorkerThread
    void deleteUser(int userId) {
        try {
            SQLiteDatabase db = mDbHelper.getWritableDatabase();
            db.delete(TABLE_REMINDERS,
                    COLUMN_REMINDER_USER_ID + " = ?",
                    new String[]{String.valueOf(userId)});
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to delete user: " + userId, e);
        }
    }

    /**
     * Retrieves reminder states for a user. If featureName is non-null, returns the state
     * for that specific feature; otherwise returns all states across all features for that user.
     */
    @NonNull
    @WorkerThread
    List<EgressReminderState> getReminderStates(int userId, @Nullable String featureName) {
        try {
            SQLiteDatabase db = mDbHelper.getReadableDatabase();
            return getReminderStatesInternal(db, userId, featureName);
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to get reminder states for user: " + userId
                    + ", feature: " + featureName, e);
            return new ArrayList<>();
        }
    }

    @NonNull
    private List<EgressReminderState> getReminderStatesInternal(
            SQLiteDatabase db, int userId, @Nullable String featureName) {
        List<EgressReminderState> states = new ArrayList<>();
        String selection = (featureName != null)
                ? COLUMN_REMINDER_USER_ID + " = ? AND " + COLUMN_FEATURE_NAME + " = ?"
                : COLUMN_REMINDER_USER_ID + " = ?";
        String[] selectionArgs = (featureName != null)
                ? new String[]{String.valueOf(userId), featureName}
                : new String[]{String.valueOf(userId)};

        try (Cursor cursor = db.query(TABLE_REMINDERS, null, selection, selectionArgs,
                null, null, null)) {
            if (cursor != null) {
                int colFeatureName = cursor.getColumnIndexOrThrow(COLUMN_FEATURE_NAME);
                int colEnabled = cursor.getColumnIndexOrThrow(COLUMN_REMINDER_ENABLED);
                int colPending = cursor.getColumnIndexOrThrow(COLUMN_REMINDER_PENDING);
                int colLastReminder = cursor.getColumnIndexOrThrow(
                        COLUMN_LAST_REMINDER_TIMESTAMP);
                int colLastEgress = cursor.getColumnIndexOrThrow(
                        COLUMN_LAST_EGRESS_TIMESTAMP);
                int colComponentName = cursor.getColumnIndexOrThrow(
                        COLUMN_COMPONENT_NAME);

                while (cursor.moveToNext()) {
                    String name = cursor.getString(colFeatureName);
                    boolean enabled = cursor.getInt(colEnabled) != 0;
                    boolean pending = cursor.getInt(colPending) != 0;
                    long lastReminder = cursor.getLong(colLastReminder);
                    long lastEgress = cursor.getLong(colLastEgress);
                    String componentName = cursor.getString(colComponentName);
                    states.add(new EgressReminderState(
                            userId, name, enabled, pending, lastReminder, lastEgress,
                            componentName));
                }
            }
        }
        return states;
    }

    /**
     * Retrieves all reminder states currently present in the database across all features.
     */
    @NonNull
    @WorkerThread
    List<EgressReminderState> getAllReminderStates() {
        List<EgressReminderState> states = new ArrayList<>();
        try {
            SQLiteDatabase db = mDbHelper.getReadableDatabase();
            try (Cursor cursor = db.query(TABLE_REMINDERS, null, null, null, null, null, null)) {
                if (cursor != null) {
                    int colUserId = cursor.getColumnIndexOrThrow(COLUMN_REMINDER_USER_ID);
                    int colFeatureName = cursor.getColumnIndexOrThrow(COLUMN_FEATURE_NAME);
                    int colEnabled = cursor.getColumnIndexOrThrow(COLUMN_REMINDER_ENABLED);
                    int colPending = cursor.getColumnIndexOrThrow(COLUMN_REMINDER_PENDING);
                    int colLastReminder = cursor.getColumnIndexOrThrow(
                            COLUMN_LAST_REMINDER_TIMESTAMP);
                    int colLastEgress = cursor.getColumnIndexOrThrow(
                            COLUMN_LAST_EGRESS_TIMESTAMP);
                    int colComponentName = cursor.getColumnIndexOrThrow(
                            COLUMN_COMPONENT_NAME);

                    while (cursor.moveToNext()) {
                        int userId = cursor.getInt(colUserId);
                        String featureName = cursor.getString(colFeatureName);
                        boolean enabled = cursor.getInt(colEnabled) != 0;
                        boolean pending = cursor.getInt(colPending) != 0;
                        long lastReminder = cursor.getLong(colLastReminder);
                        long lastEgress = cursor.getLong(colLastEgress);
                        String componentName = cursor.getString(colComponentName);
                        states.add(new EgressReminderState(
                                userId, featureName, enabled, pending, lastReminder, lastEgress,
                                componentName));
                    }
                }
            }
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to get all reminder states", e);
        }
        return states;
    }

    /**
     * Checks if there are any pending reminders across any user or feature.
     */
    @WorkerThread
    boolean hasPendingReminders() {
        try {
            SQLiteDatabase db = mDbHelper.getReadableDatabase();
            String selection = COLUMN_REMINDER_PENDING + " = 1";
            try (Cursor cursor = db.query(TABLE_REMINDERS,
                    new String[]{COLUMN_REMINDER_USER_ID},
                    selection, null, null, null, null, "1")) {
                return cursor != null && cursor.moveToFirst();
            }
        } catch (SQLiteException e) {
            Log.e(TAG, "Failed to check pending reminders", e);
            return false;
        }
    }
}
