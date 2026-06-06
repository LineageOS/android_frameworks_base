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

package com.android.server.appfunctions;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Executors for App function operations. */
public final class AppFunctionExecutors {

    static final int sConcurrency = Runtime.getRuntime().availableProcessors();

    /** Executor for operations that do not need to block. */
    public static final ThreadPoolExecutor THREAD_POOL_EXECUTOR =
            new ThreadPoolExecutor(
                    /* corePoolSize= */ sConcurrency,
                    /* maxConcurrency= */ sConcurrency,
                    /* keepAliveTime= */ 1L,
                    /* unit= */ TimeUnit.SECONDS,
                    /* workQueue= */ new LinkedBlockingQueue<>(),
                    new NamedThreadFactory("AppFunctionExecutors"));

    /**
     * A shared background executor.
     *
     * <p>This is used for operations that do not need to block.
     */
    public static final ExecutorService SHARED_BACKGROUND_EXECUTOR =
            Executors.newSingleThreadExecutor(
                    new NamedThreadFactory("AppFunctionExecutors-background-priority"));

    static {
        THREAD_POOL_EXECUTOR.allowCoreThreadTimeOut(true);
    }

    /**
     * Executes tasks serially, delegating execution to another base {@link Executor}.
     *
     * <p>Regardless of whether base executor is single-threaded or not, this ensures that all
     * incoming tasks are enqueued and executed one after another.
     *
     * <p>Implementation copied from {@link Executor} javadoc.
     */
    static class SerialExecutor implements Executor {
        final Queue<Runnable> mTasks = new ArrayDeque<>();
        final Executor mExecutor;
        Runnable mActive;

        SerialExecutor(Executor executor) {
            this.mExecutor = executor;
        }

        @Override
        public synchronized void execute(Runnable r) {
            mTasks.add(
                    () -> {
                        try {
                            r.run();
                        } finally {
                            scheduleNext();
                        }
                    });
            if (mActive == null) {
                scheduleNext();
            }
        }

        private synchronized void scheduleNext() {
            if ((mActive = mTasks.poll()) != null) {
                mExecutor.execute(mActive);
            }
        }

        public synchronized boolean hasActiveOrPendingTasks() {
            return !mTasks.isEmpty() || mActive != null;
        }
    }

    private AppFunctionExecutors() {}
}
