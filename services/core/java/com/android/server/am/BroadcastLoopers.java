/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.am;

import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_BROADCAST;

import android.annotation.NonNull;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.MessageQueue;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.PrintWriter;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Collection of {@link Looper} that are known to be used for broadcast dispatch
 * within the system. This collection can be useful for callers interested in
 * confirming that all pending broadcasts have been successfully enqueued.
 */
public class BroadcastLoopers {
    private static final String TAG = "BroadcastLoopers";
    private static final Object sLoopersLock = new Object();

    /**
     * A set of Loopers used for broadcast dispatch.
     *
     * When {@link Flags#cleanupInactiveBroadcastLoopers()} is enabled, this set is backed
     * by a {@link WeakHashMap} (via {@link Collections#newSetFromMap}) to allow loopers
     * to be garbage collected when no longer in use.
     * In this mode, the collection automatically removes stale entries for loopers that
     * have been reclaimed by the garbage collector.
     *
     * When the flag is disabled, the set defaults to a standard {@link ArraySet},
     * which may retain references to loopers even after their threads have terminated.
     */
    @GuardedBy("sLoopersLock")
    private static Set<Looper> sLoopers;

    static {
        synchronized (sLoopersLock) {
            initLoopersLocked();
        }
    }

    @GuardedBy("sLoopersLock")
    private static void initLoopersLocked() {
        sLoopers = Flags.cleanupInactiveBroadcastLoopers()
                ? Collections.newSetFromMap(new WeakHashMap<>())
                : new ArraySet<>();
    }

    /**
     * Register the given {@link Looper} as possibly having messages that will
     * dispatch broadcasts.
     */
    public static void addLooper(@NonNull Looper looper) {
        synchronized (sLoopersLock) {
            sLoopers.add(Objects.requireNonNull(looper));
        }
    }

    /**
     * If the current thread is hosting a {@link Looper}, then register it as
     * possibly having messages that will dispatch broadcasts.
     */
    public static void addMyLooper() {
        final Looper looper = Looper.myLooper();
        if (looper != null) {
            synchronized (sLoopersLock) {
                if (sLoopers.add(looper)) {
                    if (DEBUG_BROADCAST) {
                        Slog.w(TAG, "Found previously unknown looper " + looper.getThread());
                    }
                }
            }
        }
    }

    /**
     * Prune inactive loopers from the collection.
     */
    @VisibleForTesting
    static void pruneInactiveLoopers() {
        synchronized (sLoopersLock) {
            pruneInactiveLoopersLocked();
        }
    }

    @GuardedBy("sLoopersLock")
    private static void pruneInactiveLoopersLocked() {
        sLoopers.removeIf(looper -> looper == null || !looper.getThread().isAlive());
    }

    /**
     * Remove all registered loopers. Only for use in tests.
     */
    @VisibleForTesting
    static void clearLoopers() {
        synchronized (sLoopersLock) {
            initLoopersLocked();
        }
    }

    @VisibleForTesting
    static int getLoopersCount() {
        synchronized (sLoopersLock) {
            return sLoopers.size();
        }
    }

    /**
     * Check if a looper is currently registered. Only for use in tests.
     */
    @VisibleForTesting
    static boolean containsLooper(@NonNull Looper looper) {
        synchronized (sLoopersLock) {
            return sLoopers.contains(looper);
        }
    }

    /**
     * Wait for all registered {@link Looper} instances to become idle, as
     * defined by {@link MessageQueue#isIdle()}. Note that {@link Message#when}
     * still in the future are ignored for the purposes of the idle test.
     *
     * <p><b>Note:</b> This method is intended to be used in testing or debugging environment.
     */
    public static void waitForIdle(@NonNull PrintWriter pw) {
        waitForCondition(pw, (looper, latch) -> {
            final MessageQueue queue = looper.getQueue();
            queue.addIdleHandler(() -> {
                latch.countDown();
                return false;
            });
        });
    }

    /**
     * Wait for all registered {@link Looper} instances to handle currently waiting messages.
     * Note that {@link Message#when} still in the future are ignored for the purposes
     * of the idle test.
     *
     * <p><b>Note:</b> This method is intended to be used in testing or debugging environment.
     */
    public static void waitForBarrier(@NonNull PrintWriter pw) {
        waitForCondition(pw, (looper, latch) -> {
            Handler handler = new Handler(looper);
            if (Flags.cleanupInactiveBroadcastLoopers()) {
                if (!handler.post(latch::countDown)) {
                    latch.countDown();
                }
            } else {
                handler.post(latch::countDown);
            }
        });
    }

    /**
     * Wait for all registered {@link Looper} instances to meet a certain condition.
     */
    private static void waitForCondition(@NonNull PrintWriter pw,
            @NonNull BiConsumer<Looper, CountDownLatch> condition) {
        final CountDownLatch latch;
        final Set<Looper> currentLoopers;
        synchronized (sLoopersLock) {
            if (Flags.cleanupInactiveBroadcastLoopers()) {
                pruneInactiveLoopersLocked();
            }
            currentLoopers = new ArraySet<>(sLoopers);
        }
        final int n = currentLoopers.size();
        latch = new CountDownLatch(n);
        for (Looper looper : currentLoopers) {
            if (looper == null || !looper.getThread().isAlive()) {
                latch.countDown();
                continue;
            }
            final MessageQueue queue = looper.getQueue();
            if (queue.isIdle()) {
                latch.countDown();
            } else {
                condition.accept(looper, latch);
            }
        }

        boolean interrupted = false;
        while (latch.getCount() > 0) {
            try {
                if (!latch.await(1, TimeUnit.SECONDS)) {
                    // If it returns false, it means 1 second passed and we're still waiting.
                    pw.println("Waiting for " + latch.getCount() + " loopers to drain...");
                    pw.flush();
                }
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        pw.println("Loopers drained!");
        pw.flush();
    }
}
