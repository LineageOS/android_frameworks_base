/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.internal.protolog;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Log;

import dalvik.annotation.optimization.CriticalNative;
import dalvik.annotation.optimization.FastNative;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * JNI bridge to native ProtoLog implementation.
 *
 * @hide
 */
public final class ProtoLogNative {

    private static final String LOG_TAG = "ProtoLogNative";

    @IntDef({
            PROTO_LOG_LEVEL_UNDEFINED,
            PROTO_LOG_LEVEL_VERBOSE,
            PROTO_LOG_LEVEL_DEBUG,
            PROTO_LOG_LEVEL_INFO,
            PROTO_LOG_LEVEL_WARN,
            PROTO_LOG_LEVEL_ERROR,
            PROTO_LOG_LEVEL_WTF,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ProtoLogLevel {
    }

    public static final int PROTO_LOG_LEVEL_UNDEFINED = 0;
    public static final int PROTO_LOG_LEVEL_VERBOSE = 1;
    public static final int PROTO_LOG_LEVEL_DEBUG = 2;
    public static final int PROTO_LOG_LEVEL_INFO = 3;
    public static final int PROTO_LOG_LEVEL_WARN = 4;
    public static final int PROTO_LOG_LEVEL_ERROR = 5;
    public static final int PROTO_LOG_LEVEL_WTF = 6;

    private static final long[] EMPTY_PRIMITIVE_ARGS = new long[0];
    private static final Object[] EMPTY_STRING_ARGS = new Object[0];

    /**
     * Log a ProtoLog message.
     *
     * @param level   The log level.
     * @param tag     The log tag.
     * @param message The log message formatter string.
     * @param args    The log message arguments.
     */
    public static void log(@ProtoLogLevel int level, @NonNull String tag,
            @NonNull String message, @NonNull Object... args) {
        log(null, level, tag, message, args);
    }

    /**
     * Log a ProtoLog message.
     *
     * @param tr      The throwable.
     * @param level   The log level.
     * @param tag     The log tag.
     * @param message The log message formatter string.
     * @param args    The log message arguments.
     */
    public static void log(@Nullable Throwable tr, @ProtoLogLevel int level, @NonNull String tag,
            @NonNull String message, @NonNull Object... args) {
        String stacktrace = null;
        if (tr != null) {
            stacktrace = Log.getStackTraceString(tr);
        }
        if (args.length > 32) {
            // The limit of 32 arguments comes from using a 64-bit long for the parameter mask,
            // a 2-bit type identifier for each argument (2 bits * 32 args = 64 bits).
            throw new IllegalArgumentException(
                    "ProtoLog does not support more than 32 arguments: " + message);
        }

        if (args.length == 0) {
            if (stacktrace != null) {
                logWithThrowable(stacktrace, level, tag, message, 0L, 0,
                                EMPTY_PRIMITIVE_ARGS, EMPTY_STRING_ARGS);
            } else {
                log(level, tag, message, 0L, 0, EMPTY_PRIMITIVE_ARGS,
                        EMPTY_STRING_ARGS);
            }
            return;
        }

        // NOTE: Ensure that nothing in this function call triggers a ProtoLog call otherwise we
        //       will reuse the same shared buffer causing tracing inconsistencies.
        ThreadBuffer buffer = sThreadBuffer.get();
        boolean useSharedBuffer = !buffer.mInUse;
        if (useSharedBuffer) {
            buffer.mInUse = true;
        } else {
            buffer = new ThreadBuffer();
        }

        try {
            long[] primitiveArgs = buffer.mPrimitiveArgs;
            Object[] stringArgs = buffer.mStringArgs;

            long mask = 0;
            int argIdx = 0;

            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg == null) {
                    stringArgs[argIdx] = null;
                    primitiveArgs[argIdx] = 0L;
                    argIdx++;
                    continue;
                }

                switch (arg) {
                    case Integer x -> {
                        primitiveArgs[argIdx++] = x.longValue();
                        mask |= 0b01L << (i * 2);
                    }
                    case Long x -> {
                        primitiveArgs[argIdx++] = x;
                        mask |= 0b01L << (i * 2);
                    }
                    case Short x -> {
                        primitiveArgs[argIdx++] = x.longValue();
                        mask |= 0b01L << (i * 2);
                    }
                    case Byte x -> {
                        primitiveArgs[argIdx++] = x.longValue();
                        mask |= 0b01L << (i * 2);
                    }
                    case Float x -> {
                        primitiveArgs[argIdx++] = Double.doubleToRawLongBits(x);
                        mask |= 0b10L << (i * 2);
                    }
                    case Double x -> {
                        primitiveArgs[argIdx++] = Double.doubleToRawLongBits(x);
                        mask |= 0b10L << (i * 2);
                    }
                    case Boolean x -> {
                        primitiveArgs[argIdx++] = x ? 1 : 0;
                        mask |= 0b11L << (i * 2);
                    }
                    case String x -> stringArgs[argIdx++] = x;
                    default -> stringArgs[argIdx++] = arg.toString();
                }
            }

            if (stacktrace != null) {
                logWithThrowable(stacktrace, level, tag, message, mask, args.length, primitiveArgs,
                                stringArgs);
            } else {
                log(level, tag, message, mask, args.length, primitiveArgs, stringArgs);
            }
        } finally {
            if (useSharedBuffer) {
                buffer.mInUse = false;
                // We need to clear the string args to avoid memory leaks
                Object[] stringArgs = buffer.mStringArgs;
                for (int i = 0; i < args.length; i++) {
                    stringArgs[i] = null;
                }
            }
        }
    }

    /**
     * Log a ProtoLog message.
     *
     * @param level       The log level.
     * @param tag         The log tag.
     * @param messageHash The hash of the log message.
     * @param paramsMask  The mask of the log message arguments.
     * @param args        The log message arguments.
     */
    public static void log(@ProtoLogLevel int level, @NonNull String tag, long messageHash,
            long paramsMask, @NonNull Object... args) {
        log(null, level, tag, messageHash, paramsMask, args);
    }

    /**
     * Log a ProtoLog message.
     *
     * @param tr          The throwable.
     * @param level       The log level.
     * @param tag         The log tag.
     * @param messageHash The hash of the log message.
     * @param paramsMask  The mask of the log message arguments.
     * @param args        The log message arguments.
     */
    public static void log(@Nullable Throwable tr, @ProtoLogLevel int level, @NonNull String tag,
            long messageHash, long paramsMask, @NonNull Object... args) {
        String stacktrace = null;
        if (tr != null) {
            stacktrace = Log.getStackTraceString(tr);
        }
        if (args.length > 32) {
            // The limit of 32 arguments comes from using a 64-bit long for the parameter mask,
            // a 2-bit type identifier for each argument (2 bits * 32 args = 64 bits).
            throw new IllegalArgumentException(
                    "ProtoLog does not support more than 32 arguments. Hash: " + messageHash);
        }

        if (args.length == 0) {
            if (stacktrace != null) {
                logWithThrowable(stacktrace, level, tag, messageHash, paramsMask, 0,
                                EMPTY_PRIMITIVE_ARGS, EMPTY_STRING_ARGS);
            } else {
                log(level, tag, messageHash, paramsMask, 0, EMPTY_PRIMITIVE_ARGS,
                        EMPTY_STRING_ARGS);
            }
            return;
        }

        // NOTE: Ensure that nothing in this function call triggers a ProtoLog call otherwise we
        //       will reuse the same shared buffer causing tracing inconsistencies.
        ThreadBuffer buffer = sThreadBuffer.get();
        boolean useSharedBuffer = !buffer.mInUse;
        if (useSharedBuffer) {
            buffer.mInUse = true;
        } else {
            buffer = new ThreadBuffer();
        }

        try {
            long[] primitiveArgs = buffer.mPrimitiveArgs;
            Object[] stringArgs = buffer.mStringArgs;

            int argIdx = 0;

            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg == null) {
                    stringArgs[argIdx] = null;
                    primitiveArgs[argIdx] = 0L;
                    argIdx++;
                    continue;
                }

                switch (arg) {
                    case Integer x -> primitiveArgs[argIdx++] = x.longValue();
                    case Long x -> primitiveArgs[argIdx++] = x;
                    case Short x -> primitiveArgs[argIdx++] = x.longValue();
                    case Byte x -> primitiveArgs[argIdx++] = x.longValue();
                    case Float x -> primitiveArgs[argIdx++] = Double.doubleToRawLongBits(x);
                    case Double x -> primitiveArgs[argIdx++] = Double.doubleToRawLongBits(x);
                    case Boolean x -> primitiveArgs[argIdx++] = x ? 1 : 0;
                    case String x -> stringArgs[argIdx++] = x;
                    default -> stringArgs[argIdx++] = arg.toString();
                }
            }

            if (stacktrace != null) {
                logWithThrowable(stacktrace, level, tag, messageHash, paramsMask, args.length,
                                primitiveArgs, stringArgs);
            } else {
                log(level, tag, messageHash, paramsMask, args.length, primitiveArgs, stringArgs);
            }
        } finally {
            if (useSharedBuffer) {
                buffer.mInUse = false;
                // We need to clear the string args to avoid memory leaks
                Object[] stringArgs = buffer.mStringArgs;
                for (int i = 0; i < args.length; i++) {
                    stringArgs[i] = null;
                }
            }
        }
    }

    private static final ThreadLocal<ThreadBuffer> sThreadBuffer =
            ThreadLocal.withInitial(ThreadBuffer::new);

    private static class ThreadBuffer {
        final long[] mPrimitiveArgs = new long[32];
        final Object[] mStringArgs = new Object[32];
        boolean mInUse = false;
    }

    public static final int PERFETTO_BACKEND_IN_PROCESS = (1 << 0);
    public static final int PERFETTO_BACKEND_SYSTEM = (1 << 1);

    private static boolean sInitialized = false;

    /**
     * Initialize the native implementation.
     */
    public static synchronized void init() {
        init(PERFETTO_BACKEND_SYSTEM);
    }

    /**
     * Initialize the native implementation with a specific backend mask.
     *
     * @param backends The backend mask to use for initialization.
     */
    public static synchronized void init(int backends) {
        if (sInitialized) {
            Log.w(LOG_TAG, "ProtoLogNative already initialized in this process.");
            return;
        }
        sInitialized = true;
        nativeInit(backends);
    }

    private static native void nativeInit(int backends);

    /**
     * Native log implementation. This is what will be called from Java.
     * The parameter types in args are defined by paramsMask.
     */
    @FastNative
    private static native void log(int level, @NonNull String group,
            @NonNull String message, long paramsMask, int argCount, long[] primitiveArgs,
            Object[] stringArgs);

    /**
     * Native log implementation. This is what will be called from Java.
     * The parameter types in args are defined by paramsMask.
     */
    @FastNative
    private static native void log(int level, @NonNull String group,
            long messageHash, long paramsMask, int argCount, long[] primitiveArgs,
            Object[] stringArgs);

    /**
     * Native log implementation for messages with stacktraces.
     */
    @FastNative
    private static native void logWithThrowable(@NonNull String stacktrace, int level,
            @NonNull String group, @NonNull String message, long paramsMask, int argCount,
            long[] primitiveArgs, Object[] stringArgs);

    /**
     * Native log implementation for messages with stacktraces.
     */
    @FastNative
    private static native void logWithThrowable(@NonNull String stacktrace, int level,
            @NonNull String group, long messageHash, long paramsMask, int argCount,
            long[] primitiveArgs, Object[] stringArgs);

    /**
     * Check whether native ProtoLog tracing is active.
     */
    @CriticalNative
    public static native boolean isProtoLogActive();

    /**
     * Set whether logging calls on the current thread should route to the test datasource.
     *
     * @param active True to route current thread to test datasource.
     */
    public static native void setThreadLocalTestDataSourceActive(boolean active);

    /**
     * Returns an AutoCloseable scope that activates the test datasource on the current thread
     * and automatically deactivates it when closed.
     *
     * @return An AutoCloseable scope wrapper.
     */
    public static AutoCloseable withTestDataSource() {
        setThreadLocalTestDataSourceActive(true);
        return () -> setThreadLocalTestDataSourceActive(false);
    }

    /**
     * Listener for native data source events.
     */
    public interface NativeDataSourceListener {
        /**
         * Called when a tracing instance starts.
         *
         * @param dsName      The name of the DataSource.
         * @param instanceIdx The instance index.
         * @param config      The tracing configuration.
         */
        void onTracingInstanceStart(String dsName, int instanceIdx, byte[] config);

        /**
         * Called when a tracing instance stops.
         *
         * @param dsName      The name of the DataSource.
         * @param instanceIdx The instance index.
         * @param config      The tracing configuration.
         */
        void onTracingInstanceStop(String dsName, int instanceIdx, byte[] config);
    }

    private static final Set<NativeDataSourceListener> sListeners = new CopyOnWriteArraySet<>();

    /**
     * Register a DataSource event listener.
     * @param listener The listener.
     */
    public static void registerListener(NativeDataSourceListener listener) {
        sListeners.add(listener);
    }

    /**
     * Unregister a DataSource event listener.
     * @param listener The listener.
     */
    public static void unregisterListener(NativeDataSourceListener listener) {
        sListeners.remove(listener);
    }

    /**
     * Called from JNI when a tracing instance starts.
     *
     * @param dsName      The name of the DataSource.
     * @param instanceIdx The instance index.
     * @param config      The tracing configuration.
     */
    public static void onTracingInstanceStart(String dsName, int instanceIdx, byte[] config) {
        for (NativeDataSourceListener listener : sListeners) {
            listener.onTracingInstanceStart(dsName, instanceIdx, config);
        }
    }

    /**
     * Called from JNI when a tracing instance stops.
     *
     * @param dsName      The name of the DataSource.
     * @param instanceIdx The instance index.
     * @param config      The tracing configuration.
     */
    public static void onTracingInstanceStop(String dsName, int instanceIdx, byte[] config) {
        for (NativeDataSourceListener listener : sListeners) {
            listener.onTracingInstanceStop(dsName, instanceIdx, config);
        }
    }
}
