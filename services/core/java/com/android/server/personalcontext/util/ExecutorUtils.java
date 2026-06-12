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

package com.android.server.personalcontext.util;

import static android.text.TextUtils.formatSimple;

import android.annotation.Hide;
import android.os.Build;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/** Provides utility functions around Executors. */
@Hide
public final class ExecutorUtils {
    private static final String TAG = "ContextExecutor";
    private static final ThreadLocal<Boolean> sExecutorThread =
            ThreadLocal.withInitial(() -> false);

    // No instances.
    private ExecutorUtils() {}

    /** Creates a new {@link ScheduledExecutorService} with the executor thread properly marked. */
    public static ScheduledExecutorService createNewExecutor() {
        final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        executor.execute(() -> markCurrentThreadAsExecutorThread(true));
        return executor;
    }

    /** Marks the current thread as the executor thread. */
    @VisibleForTesting
    static void markCurrentThreadAsExecutorThread(boolean onExecutorThread) {
        sExecutorThread.set(onExecutorThread);
    }

    /** Returns {@code true} if the current thread is on the executor, otherwise {@code false}. */
    public static boolean isOnExecutorThread() {
        Slog.d(TAG, formatSimple("Checked executor thread: %s", sExecutorThread.get()));
        return sExecutorThread.get();
    }

    /** Throws an exception if the current thread is not the executor thread. */
    public static void assertOnExecutorThread() {
        if (!isOnExecutorThread()) {
            Slog.e(TAG, "Not on executor thread");

            if (Build.isDebuggable()) {
                throw new NotOnExecutorException();
            }
        }
    }

    /** Exception thrown by {@link #assertOnExecutorThread}. */
    public static final class NotOnExecutorException extends RuntimeException {
        private NotOnExecutorException() {
            super("Not on executor thread");
        }
    }
}
