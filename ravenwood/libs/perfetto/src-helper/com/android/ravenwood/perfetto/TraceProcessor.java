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
package com.android.ravenwood.perfetto;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-process binding to perfetto's {@code trace_processor} C++ library.
 *
 * <p>Parses trace blobs and exposes PerfettoSQL via {@link #executeQuery}.
 * Close after use to free native resources.
 */
public final class TraceProcessor implements AutoCloseable {

    static {
        System.loadLibrary("perfetto_trace_processor_jni");
    }

    private long mHandle;
    private boolean mEndOfFile;

    // Use IdentityHashMap to track open results and ensure they are closed
    // before the processor is destroyed.
    private final Map<QueryResult, WeakReference<QueryResult>> mOpenResults =
            new IdentityHashMap<>();

    public TraceProcessor() {
        mHandle = nativeCreate();
    }

    /**
     * Appends {@code traceBytes} to the trace being parsed. Can be called
     * multiple times before {@link #executeQuery}.
     */
    public void parse(byte[] traceBytes) {
        ensureOpen();
        if (mEndOfFile) {
            throw new IllegalStateException("parse() called after executeQuery()");
        }
        nativeParse(mHandle, traceBytes);
    }

    /**
     * Runs {@code sql} against the trace. Returns a {@link QueryResult} that
     * must be closed. The first call finalizes trace parsing.
     */
    public QueryResult executeQuery(String sql) {
        ensureOpen();
        if (!mEndOfFile) {
            nativeNotifyEndOfFile(mHandle);
            mEndOfFile = true;
        }
        final long iterHandle = nativeExecuteQuery(mHandle, sql);
        final QueryResult result = new QueryResult(this, iterHandle);
        mOpenResults.put(result, new WeakReference<>(result));
        return result;
    }

    @Override
    public void close() {
        if (mHandle == 0) return;
        closeOpenResults();
        nativeDestroy(mHandle);
        mHandle = 0;
    }

    // Bookkeeping for open QueryResults.
    void onResultClosed(QueryResult result) {
        mOpenResults.remove(result);
    }

    private void closeOpenResults() {
        final List<QueryResult> snapshot = new ArrayList<>(mOpenResults.keySet());
        for (QueryResult r : snapshot) {
            r.close();
        }
        mOpenResults.clear();
    }

    private void ensureOpen() {
        if (mHandle == 0) {
            throw new IllegalStateException("TraceProcessor is closed");
        }
    }

    private static native long nativeCreate();

    private static native void nativeDestroy(long handle);

    private static native void nativeParse(long handle, byte[] data);

    private static native void nativeNotifyEndOfFile(long handle);

    private static native long nativeExecuteQuery(long handle, String sql);
}
