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

package com.android.server.usage;

import android.annotation.NonNull;
import android.annotation.UserIdInt;

/**
 * Generic callback interface for UsageGroup to inform when a time limit or threshold is reached.
 * Enables UsageGroup to trigger either a PendingIntent or an AppUsageLimitListener.
 */
interface UsageGroupCallback {

    /**
     * Called when the time limit or threshold for the group is reached.
     *
     * @param observerId The unique observer ID of the group.
     * @param userId The user ID associated with the group.
     * @param timeLimitMs The configured time limit in milliseconds.
     * @param usageTimeMs The total time used in milliseconds.
     * @param observed The array of observed package/entity names.
     */
    void onLimitReached(
            int observerId,
            @UserIdInt int userId,
            long timeLimitMs,
            long usageTimeMs,
            @NonNull String[] observed);

    /**
     * Called when a usage session ends.
     *
     * @param observerId The unique observer ID of the group.
     * @param userId The user ID associated with the group.
     * @param usageTimeMs The total time used in milliseconds.
     */
    default void onSessionEnd(int observerId, @UserIdInt int userId, long usageTimeMs) {}
}
