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
import android.os.SystemClock;
import android.util.LongArray;

import com.android.internal.annotations.VisibleForTesting;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages in-memory rate limiting for PCC egress requests.
 */
final class AssistantQueryEgressRateLimiter {
    private static final String TAG = "AssistantQueryEgressRateLimiter";

    private static final long ROLLING_WINDOW_MS = 24 * 60 * 60 * 1000L; // 24 hours
    private static final int MAX_ATTEMPTS = 200;
    private static final int MAX_SUCCESSES = 100;
    private static final int MAX_USER_PACKAGE_ENTRIES = 100;

    // Buffer to accommodate concurrent in-flight successes that were initiated
    // before the success limit was reached.
    private static final int SUCCESS_BUFFER = 10;
    private static final int MAX_SUCCESSES_WITH_BUFFER = MAX_SUCCESSES + SUCCESS_BUFFER;

    // Constants for LinkedHashMap initial capacity and load factor
    private static final int MAP_INITIAL_CAPACITY = 16;
    private static final float MAP_LOAD_FACTOR = 0.75f;

    interface Clock {
        long elapsedRealtime();
    }

    private final Clock mClock;
    private final Object mLock = new Object();

    // LRU cache of call histories mapped by package name per user.
    // Key: User ID + "/" + Package Name
    private final Map<String, CallHistory> mHistories =
            new LinkedHashMap<String, CallHistory>(MAP_INITIAL_CAPACITY, MAP_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CallHistory> eldest) {
                    return size() > MAX_USER_PACKAGE_ENTRIES;
                }
            };

    AssistantQueryEgressRateLimiter() {
        this(SystemClock::elapsedRealtime);
    }

    @VisibleForTesting
    AssistantQueryEgressRateLimiter(Clock clock) {
        mClock = clock;
    }

    static class CallHistory {
        private final LongArray mAttempts = new LongArray();
        private final LongArray mSuccesses = new LongArray();

        void prune(long cutoff) {
            while (mAttempts.size() > 0 && mAttempts.get(0) < cutoff) {
                mAttempts.remove(0);
            }
            while (mSuccesses.size() > 0 && mSuccesses.get(0) < cutoff) {
                mSuccesses.remove(0);
            }
        }

        void addAttempt(long t, int maxLimit) {
            if (mAttempts.size() < maxLimit) {
                mAttempts.add(t);
            }
        }

        void addSuccess(long t, int maxLimit) {
            if (mSuccesses.size() < maxLimit) {
                mSuccesses.add(t);
            }
        }

        int getAttemptsSize() {
            return mAttempts.size();
        }

        int getSuccessesSize() {
            return mSuccesses.size();
        }
    }

    private String getCacheKey(int userId, String packageName) {
        return userId + "/" + packageName;
    }

    private CallHistory getOrCreateHistoryLocked(String key) {
        CallHistory history = mHistories.get(key);
        if (history == null) {
            history = new CallHistory();
            mHistories.put(key, history);
        }
        return history;
    }

    /**
     * Logs a new attempt and returns true if the rate limit is exceeded.
     * If already exceeded, the attempt is not logged.
     */
    public boolean getExceededStatusAndMaybeLogAttempt(int userId, @NonNull String packageName) {
        final long now = mClock.elapsedRealtime();
        final long cutoff = now - ROLLING_WINDOW_MS;
        final String key = getCacheKey(userId, packageName);

        synchronized (mLock) {
            final CallHistory history = getOrCreateHistoryLocked(key);
            history.prune(cutoff);
            if (history.getAttemptsSize() >= MAX_ATTEMPTS
                    || history.getSuccessesSize() >= MAX_SUCCESSES) {
                return true;
            }
            history.addAttempt(now, MAX_ATTEMPTS);
            return false;
        }
    }

    /**
     * Records a new success timestamp in-memory.
     */
    public void logSuccess(int userId, @NonNull String packageName) {
        final long now = mClock.elapsedRealtime();
        final String key = getCacheKey(userId, packageName);

        synchronized (mLock) {
            final CallHistory history = mHistories.get(key);
            if (history != null) {
                history.prune(now - ROLLING_WINDOW_MS);
                history.addSuccess(now, MAX_SUCCESSES_WITH_BUFFER);
            }
        }
    }

    public void clear() {
        synchronized (mLock) {
            mHistories.clear();
        }
    }
}
