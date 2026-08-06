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

package com.android.server;

import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.Looper;
import android.os.LooperDoctor;
import android.os.Process;
import android.os.Trace;

import com.android.internal.annotations.VisibleForTesting;

import java.util.concurrent.Executor;

/**
 * Shared singleton default priority I/O thread for the app scheduling module.
 *
 * @see com.android.internal.os.BackgroundThread
 */
public final class AppSchedulingModuleIoThread extends ServiceThread {
    @VisibleForTesting
    public static final String THREAD_NAME = "appscheduling.io";

    private static final long SLOW_DISPATCH_THRESHOLD_MS = 10_000;
    private static final long SLOW_DELIVERY_THRESHOLD_MS = 30_000;

    /**
     * Lazy initialization holder pattern. Using a nested holder class provides lock-free,
     * thread-safe lazy initialization governed by JVM class loading semantics, avoiding
     * synchronization overhead on each singleton retrieval.
     */
    private static final class NoPreloadHolder {
        private static final AppSchedulingModuleIoThread sInstance;
        private static final Handler sHandler;
        private static final Executor sHandlerExecutor;

        static {
            sInstance = new AppSchedulingModuleIoThread();
            sInstance.start();
            final Looper looper = sInstance.getLooper();
            looper.setTraceTag(Trace.TRACE_TAG_SYSTEM_SERVER);
            looper.setSlowLogThresholdMs(
                    SLOW_DISPATCH_THRESHOLD_MS, SLOW_DELIVERY_THRESHOLD_MS);
            sHandler = new Handler(looper, /* callback= */ null, /* async= */ false,
                    /* shared= */ true);
            sHandlerExecutor = new HandlerExecutor(sHandler);
        }
    }

    private AppSchedulingModuleIoThread() {
        super(THREAD_NAME, Process.THREAD_PRIORITY_DEFAULT, /* allowIo */ true);
    }

    /** Returns the AppSchedulingModuleIoThread singleton */
    public static AppSchedulingModuleIoThread get() {
        return NoPreloadHolder.sInstance;
    }

    /** Returns the singleton handler for AppSchedulingModuleIoThread */
    public static Handler getHandler() {
        return NoPreloadHolder.sHandler;
    }

    /** Returns the singleton handler executor for AppSchedulingModuleIoThread */
    public static Executor getExecutor() {
        return NoPreloadHolder.sHandlerExecutor;
    }

    @Override
    protected void onLooperPrepared() {
        LooperDoctor.install(this);
    }
}
