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

/**
 * Data class representing the egress reminder state for a single user and feature,
 * loaded from the database.
 */
final class EgressReminderState {
    private final int mUserId;
    private final String mFeatureName;
    private final boolean mReminderEnabled;
    private final boolean mReminderPending;
    private final long mLastReminderTimestamp;
    private final long mLastEgressTimestamp;
    @Nullable
    private final String mComponentName;

    EgressReminderState(int userId, @NonNull String featureName, boolean reminderEnabled,
            boolean reminderPending, long lastReminderTimestamp, long lastEgressTimestamp) {
        this(userId, featureName, reminderEnabled, reminderPending, lastReminderTimestamp,
                lastEgressTimestamp, null);
    }

    EgressReminderState(int userId, @NonNull String featureName, boolean reminderEnabled,
            boolean reminderPending, long lastReminderTimestamp, long lastEgressTimestamp,
            @Nullable String componentName) {
        mUserId = userId;
        mFeatureName = featureName;
        mReminderEnabled = reminderEnabled;
        mReminderPending = reminderPending;
        mLastReminderTimestamp = lastReminderTimestamp;
        mLastEgressTimestamp = lastEgressTimestamp;
        mComponentName = componentName;
    }

    /** Returns the Android User ID. */
    int getUserId() {
        return mUserId;
    }

    /** Returns the feature name. */
    @NonNull
    String getFeatureName() {
        return mFeatureName;
    }

    /** Returns true if reminders are enabled for this user and feature. */
    boolean isReminderEnabled() {
        return mReminderEnabled;
    }

    /** Returns true if a reminder is pending to be shown to the user on unlock. */
    boolean isReminderPending() {
        return mReminderPending;
    }

    /** Returns the epoch timestamp of the last shown reminder (or reset time). */
    long getLastReminderTimestamp() {
        return mLastReminderTimestamp;
    }

    /** Returns the epoch timestamp of the last data egress event. */
    long getLastEgressTimestamp() {
        return mLastEgressTimestamp;
    }

    /** Returns the component name recorded at the time of egress, or null. */
    @Nullable
    String getComponentName() {
        return mComponentName;
    }
}
