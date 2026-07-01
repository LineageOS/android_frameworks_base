/*
 * Copyright (C) 2013 The Android Open Source Project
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
import android.os.Trace;
import android.os.LooperDoctor;

import java.util.concurrent.Executor;

/**
 * Shared singleton I/O thread for the system.  This is a thread for non-background
 * service operations that can potential block briefly on network IO operations
 * (not waiting for data itself, but communicating with network daemons).
 */
public final class IoThread extends ServiceThread {
    private static final class NoPreloadHolder {
        private static final IoThread sInstance = new IoThread();
    }

    private final Handler mHandler;
    private final HandlerExecutor mHandlerExecutor;

    private IoThread() {
        super("android.io", android.os.Process.THREAD_PRIORITY_DEFAULT, true /*allowIo*/);
        start();
        final Looper looper = getLooper();
        looper.setTraceTag(Trace.TRACE_TAG_SYSTEM_SERVER);
        LooperDoctor.install(this);
        mHandler = new Handler(looper, /*callback=*/ null, /* async=*/ false, /* shared=*/ true);
        mHandlerExecutor = new HandlerExecutor(mHandler);
    }

    public static IoThread get() {
        return NoPreloadHolder.sInstance;
    }

    public static Handler getHandler() {
        return NoPreloadHolder.sInstance.mHandler;
    }

    public static Executor getExecutor() {
        return NoPreloadHolder.sInstance.mHandlerExecutor;
    }
}
