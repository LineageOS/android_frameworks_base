/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.people.prediction.utils;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.database.Cursor;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;


/** Utility methods for working with Cursors. */
public final class CursorUtils {

    /**
     * Maximum number of parameters allowed in a Content Provider query batch to
     * avoid SQLite limits.
     */
    private static final int CONTENT_PROVIDER_MAX_BATCH_SIZE = 900;

    private CursorUtils() {}



    /**
     * Partitions a list into sublists of default size (CONTENT_PROVIDER_MAX_BATCH_SIZE).
     * Uses subList views for memory efficiency.
     */
    @NonNull
    public static <T> List<List<T>> partition(@NonNull List<T> list) {
        // Equivalent to ceil(list.size() / CONTENT_PROVIDER_MAX_BATCH_SIZE).
        int capacity = (list.size() + CONTENT_PROVIDER_MAX_BATCH_SIZE - 1)
                / CONTENT_PROVIDER_MAX_BATCH_SIZE;
        List<List<T>> parts = new ArrayList<>(capacity);
        for (int i = 0; i < list.size(); i += CONTENT_PROVIDER_MAX_BATCH_SIZE) {
            parts.add(list.subList(i, Math.min(i + CONTENT_PROVIDER_MAX_BATCH_SIZE, list.size())));
        }
        return parts;
    }

    /**
     * Checks if the value in the specified column is null. Returns true if the column doesn't exist
     * or the value is null.
     *
     * @param cursor The cursor to check.
     * @param columnName The name of the column to check.
     * @return True if the column doesn't exist or the value is null, false otherwise.
     */
    public static boolean isNull(@NonNull Cursor cursor, @NonNull String columnName) {
        int idx = cursor.getColumnIndex(columnName);
        return idx < 0 || cursor.isNull(idx);
    }

    /**
     * Gets the value of the specified column as an Integer. Returns null if the column doesn't
     * exist.
     *
     * @param cursor The cursor to get the value from.
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as an Integer, or null if the column doesn't exist.
     */
    @Nullable
    public static Integer getIntOrNull(@NonNull Cursor cursor, @NonNull String columnName) {
        int idx = cursor.getColumnIndex(columnName);
        if (idx < 0 || cursor.isNull(idx)) {
            return null;
        }
        return cursor.getInt(idx);
    }

    /**
     * Gets the value of the specified column as a Long. Returns null if the column doesn't exist.
     *
     * @param cursor The cursor to get the value from.
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as a Long, or null if the column doesn't exist.
     */
    @Nullable
    public static Long getLongOrNull(@NonNull Cursor cursor, @NonNull String columnName) {
        int idx = cursor.getColumnIndex(columnName);
        if (idx < 0 || cursor.isNull(idx)) {
            return null;
        }
        return cursor.getLong(idx);
    }

    /**
     * Gets the value of the specified column as a String. Returns null if the column doesn't exist.
     *
     * @param cursor The cursor to get the value from.
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as a String, or null if the column doesn't exist.
     */
    @Nullable
    public static String getStringOrNull(@NonNull Cursor cursor, @NonNull String columnName) {
        int idx = cursor.getColumnIndex(columnName);
        if (idx < 0) {
            return null;
        }
        return cursor.getString(idx);
    }
}
