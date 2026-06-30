/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.utils;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.database.CursorWrapper;

public final class Cursor extends CursorWrapper {
    public Cursor(@NonNull android.database.Cursor cursor) {
        super(cursor);
    }

    @Override
    public boolean isNull(int columnIndex) {
        return columnIndex < 0 || mCursor.isNull(columnIndex);
    }

    /**
     * Checks if the value in the specified column is null. Returns true if the column doesn't exist
     * or the value is null.
     *
     * @param columnName The name of the column to check.
     * @return True if the column doesn't exist or the value is null, false otherwise.
     */
    public boolean isNull(@NonNull String columnName) {
        return isNull(mCursor.getColumnIndex(columnName));
    }

    /**
     * Gets the value of the specified column as an Integer. Returns null if the column doesn't
     * exist or the value is null.
     *
     * @param columnIndex The index of the column to get the value from.
     * @return The value of the specified column as an Integer, or null if the column doesn't exist
     *     or the value is null.
     */
    @Nullable
    public Integer getIntOrNull(int columnIndex) {
        return isNull(columnIndex) ? null : mCursor.getInt(columnIndex);
    }

    /**
     * Gets the value of the specified column as an Integer. Returns null if the column doesn't
     * exist.
     *
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as an Integer, or null if the column doesn't exist.
     */
    @Nullable
    public Integer getIntOrNull(@NonNull String columnName) {
        return getIntOrNull(mCursor.getColumnIndex(columnName));
    }

    /**
     * Gets the value of the specified column as a Long. Returns null if the column doesn't exist or
     * the value is null.
     *
     * @param columnIndex The index of the column to get the value from.
     * @return The value of the specified column as a Long, or null if the column doesn't exist or
     *     the value is null.
     */
    @Nullable
    public Long getLongOrNull(int columnIndex) {
        return isNull(columnIndex) ? null : mCursor.getLong(columnIndex);
    }

    /**
     * Gets the value of the specified column as a Long. Returns null if the column doesn't exist or
     * the value is null.
     *
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as a Long, or null if the column doesn't exist or
     *     the value is null.
     */
    @Nullable
    public Long getLongOrNull(@NonNull String columnName) {
        return getLongOrNull(mCursor.getColumnIndex(columnName));
    }

    /**
     * Gets the value of the specified column as a String. Returns null if the column doesn't exist.
     *
     * @param columnIndex The index of the column to get the value from.
     * @return The value of the specified column as a String, or null if the column doesn't exist.
     */
    @Nullable
    public String getStringOrNull(int columnIndex) {
        return columnIndex < 0 ? null : mCursor.getString(columnIndex);
    }

    /**
     * Gets the value of the specified column as a String. Returns null if the column doesn't exist.
     *
     * @param columnName The name of the column to get the value from.
     * @return The value of the specified column as a String, or null if the column doesn't exist.
     */
    @Nullable
    public String getStringOrNull(@NonNull String columnName) {
        return getStringOrNull(mCursor.getColumnIndex(columnName));
    }
}
