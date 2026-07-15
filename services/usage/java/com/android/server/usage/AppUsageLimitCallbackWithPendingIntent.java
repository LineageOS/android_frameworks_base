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
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.PendingIntent;
import java.lang.ref.WeakReference;

/**
 * Implementation of UsageGroupCallback for existing public APIs that rely on PendingIntent.
 * Delegates callback execution to AppTimeLimitController.TimeLimitCallbackListener.
 */
final class AppUsageLimitCallbackWithPendingIntent implements UsageGroupCallback {

    private final PendingIntent mLimitReachedCallbackIntent;
    private final PendingIntent mSessionEndCallbackIntent;
    private final WeakReference<AppTimeLimitController.TimeLimitCallbackListener> mListenerRef;

    public AppUsageLimitCallbackWithPendingIntent(
            @Nullable PendingIntent limitReachedCallbackIntent,
            @NonNull AppTimeLimitController.TimeLimitCallbackListener listener) {
        this(limitReachedCallbackIntent, null, listener);
    }

    public AppUsageLimitCallbackWithPendingIntent(
            @Nullable PendingIntent limitReachedCallbackIntent,
            @Nullable PendingIntent sessionEndCallbackIntent,
            @NonNull AppTimeLimitController.TimeLimitCallbackListener listener) {
        mLimitReachedCallbackIntent = limitReachedCallbackIntent;
        mSessionEndCallbackIntent = sessionEndCallbackIntent;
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
            listener.onLimitReached(
                    observerId, userId, timeLimitMs, usageTimeMs, mLimitReachedCallbackIntent);
        }
    }

    @Override
    public void onSessionEnd(int observerId, @UserIdInt int userId, long usageTimeMs) {
        final AppTimeLimitController.TimeLimitCallbackListener listener = mListenerRef.get();
        if (listener != null) {
            listener.onSessionEnd(observerId, userId, usageTimeMs, mSessionEndCallbackIntent);
        }
    }
}
