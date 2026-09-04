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

package com.android.server.personalcontext;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.app.ActivityTaskManager;
import android.app.assist.ActivityId;
import android.os.IBinder;

import java.util.Objects;

/**
 * Tuple representing an associated {@link ActivityId} and task ID.
 */
@Hide
public class ActivityTaskInfo {
    @Nullable private final ActivityId mActivityId;
    private final int mTaskId;

    public ActivityTaskInfo(@Nullable ActivityId activityId, int taskId) {
        mActivityId = activityId;
        mTaskId = taskId;
    }

    @Nullable
    public ActivityId getActivityId() {
        return mActivityId;
    }

    /** Returns the activity token binder, or {@code null} if no activity is associated. */
    @Nullable
    public IBinder getActivityToken() {
        return mActivityId != null ? mActivityId.getToken() : null;
    }

    public int getTaskId() {
        return mTaskId;
    }

    /** Returns whether a target task or activity is specified. */
    public boolean hasTarget() {
        return mTaskId != ActivityTaskManager.INVALID_TASK_ID || mActivityId != null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ActivityTaskInfo that)) return false;
        return mTaskId == that.mTaskId && Objects.equals(mActivityId, that.mActivityId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mActivityId, mTaskId);
    }

    @Override
    public String toString() {
        return "ActivityTaskInfo{activityId=" + mActivityId + ", taskId=" + mTaskId + "}";
    }
}
