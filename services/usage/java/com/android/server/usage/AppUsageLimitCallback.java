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
import com.android.internal.util.Preconditions;
import java.lang.ref.WeakReference;
import java.util.Objects;

/**
 * Implementation of UsageGroupCallback for the new internal API.
 * Delegates callback execution to AppTimeLimitController.TimeLimitCallbackListener.
 */
final class AppUsageLimitCallback implements UsageGroupCallback {

    private final WeakReference<AppTimeLimitController.TimeLimitCallbackListener> mListenerRef;
    private final String mSystemEntity;
    private final String mPackageName;

    public AppUsageLimitCallback(
            @NonNull String packageName,
            @NonNull String systemEntity,
            @NonNull AppTimeLimitController.TimeLimitCallbackListener listener) {
        Preconditions.checkStringNotEmpty(packageName);
        Preconditions.checkStringNotEmpty(systemEntity);
        Objects.requireNonNull(listener);
        mPackageName = packageName;
        mSystemEntity = systemEntity;
        mListenerRef = new WeakReference<>(listener);
    }

    @Override
    public void onLimitReached(
            int observerId,
            @UserIdInt int userId,
            long timeLimitMs,
            long usageTimeMs,
            @NonNull String[] observed) {
        final AppTimeLimitController.TimeLimitCallbackListener listener = mListenerRef.get();
        if (listener != null) {
            final long usageRemainingMillis = Math.max(0L, timeLimitMs - usageTimeMs);
            listener.onAppUsageLimitReached(
                    userId, mPackageName, usageTimeMs, usageRemainingMillis, mSystemEntity);
        }
    }

    /**
     * Returns the system entity associated with this callback.
     */
    @NonNull
    public String getSystemEntity() {
        return mSystemEntity;
    }
}
