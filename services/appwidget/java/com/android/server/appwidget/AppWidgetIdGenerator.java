/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.appwidget.AppWidgetManager;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;

/**
 * Manages thread-safe allocation of widget IDs per user.
 */
class AppWidgetIdGenerator {
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final SparseIntArray mNextAppWidgetIds = new SparseIntArray();

    /** Increments the next app widget ID for the specified user and returns the new value. */
    int incrementAndGet(@UserIdInt int userId) {
        synchronized (mLock) {
            int appWidgetId = peekNextAppWidgetIdLocked(userId) + 1;
            mNextAppWidgetIds.put(userId, appWidgetId);
            return appWidgetId;
        }
    }

    /** Sets the minimum next app widget ID for a specified user. */
    void setMinAppWidgetId(@UserIdInt int userId, int minWidgetId) {
        synchronized (mLock) {
            int nextId = peekNextAppWidgetIdLocked(userId);
            if (nextId < minWidgetId) {
                mNextAppWidgetIds.put(userId, minWidgetId);
            }
        }
    }

    /** Returns the next app widget ID for a user without incrementing. */
    int peekNextAppWidgetId(@UserIdInt int userId) {
        synchronized (mLock) {
            return peekNextAppWidgetIdLocked(userId);
        }
    }

    /** Clears the next app widget ID sequence for a user (e.g. on user stop). */
    void clearForUser(@UserIdInt int userId) {
        synchronized (mLock) {
            int index = mNextAppWidgetIds.indexOfKey(userId);
            if (index >= 0) {
                mNextAppWidgetIds.removeAt(index);
            }
        }
    }

    /** Clears all next app widget ID sequences for all users. */
    void clear() {
        synchronized (mLock) {
            mNextAppWidgetIds.clear();
        }
    }

    /** Returns a defensive copy of the backing next app widget IDs sparse array. */
    @NonNull
    SparseIntArray getNextAppWidgetIds() {
        synchronized (mLock) {
            return mNextAppWidgetIds.clone();
        }
    }

    @GuardedBy("mLock")
    private int peekNextAppWidgetIdLocked(@UserIdInt int userId) {
        return mNextAppWidgetIds.indexOfKey(userId) < 0
                ? AppWidgetManager.INVALID_APPWIDGET_ID + 1
                : mNextAppWidgetIds.get(userId);
    }
}
