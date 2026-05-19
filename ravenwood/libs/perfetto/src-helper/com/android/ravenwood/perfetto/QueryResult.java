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

/**
 * Row cursor over a perfetto trace_processor query result.
 *
 * <p>Returned by {@link TraceProcessor#executeQuery}. Positioned before the
 * first row; call {@link #next} to advance. Close after use to free native
 * resources.
 */
public final class QueryResult implements AutoCloseable {

    private final TraceProcessor mParent;
    private long mHandle;
    private String[] mColumnNamesCache;

    QueryResult(TraceProcessor parent, long handle) {
        mParent = parent;
        mHandle = handle;
    }

    /**
     * Advances to the next row. Returns {@code false} when exhausted.
     * Throws {@link IllegalStateException} on SQL error.
     */
    public boolean next() {
        ensureOpen();
        return nativeNext(mHandle);
    }

    /** Returns the number of columns. */
    public int columnCount() {
        ensureOpen();
        return nativeColumnCount(mHandle);
    }

    /** Returns the name of the column at {@code col} (0-indexed). */
    public String columnName(int col) {
        ensureOpen();
        if (mColumnNamesCache == null) {
            mColumnNamesCache = new String[columnCount()];
        }
        String cached = mColumnNamesCache[col];
        if (cached == null) {
            cached = nativeColumnName(mHandle, col);
            mColumnNamesCache[col] = cached;
        }
        return cached;
    }

    /** Returns the 0-indexed column index for {@code name}, or -1 if absent. */
    public int columnIndex(String name) {
        final int count = columnCount();
        for (int i = 0; i < count; i++) {
            if (columnName(i).equals(name)) return i;
        }
        return -1;
    }

    /**
     * Returns the raw cell value. Types: {@code null} (SQL NULL),
     * {@link Long} (INTEGER), {@link Double} (REAL), {@link String} (TEXT),
     * or {@code byte[]} (BLOB).
     */
    public Object get(int col) {
        ensureOpen();
        return nativeGet(mHandle, col);
    }

    /** Returns the raw cell value for the column named {@code name}. */
    public Object get(String name) {
        return get(requireColumn(name));
    }

    /** Returns the cell value at {@code col} as a long. */
    public long getLong(int col) {
        final Object v = get(col);
        if (v instanceof Long) return (Long) v;
        if (v instanceof Double) return ((Double) v).longValue();
        throw typeMismatch(col, "long", v);
    }

    /** Returns the cell value for column {@code name} as a long. */
    public long getLong(String name) {
        return getLong(requireColumn(name));
    }

    /** Returns the cell value at {@code col} as a double. */
    public double getDouble(int col) {
        final Object v = get(col);
        if (v instanceof Double) return (Double) v;
        if (v instanceof Long) return ((Long) v).doubleValue();
        throw typeMismatch(col, "double", v);
    }

    /** Returns the cell value for column {@code name} as a double. */
    public double getDouble(String name) {
        return getDouble(requireColumn(name));
    }

    /** Returns the cell value at {@code col} as a string. */
    public String getString(int col) {
        final Object v = get(col);
        if (v == null) return null;
        if (v instanceof String) return (String) v;
        return v.toString();
    }

    /** Returns the cell value for column {@code name} as a string. */
    public String getString(String name) {
        return getString(requireColumn(name));
    }

    /** Returns the cell value at {@code col} as a byte array. */
    public byte[] getBytes(int col) {
        final Object v = get(col);
        if (v == null) return null;
        if (v instanceof byte[]) return (byte[]) v;
        throw typeMismatch(col, "byte[]", v);
    }

    /** Returns the cell value for column {@code name} as a byte array. */
    public byte[] getBytes(String name) {
        return getBytes(requireColumn(name));
    }

    /** Returns true if the cell at {@code col} is NULL. */
    public boolean isNull(int col) {
        return get(col) == null;
    }

    /** Returns true if the cell for column {@code name} is NULL. */
    public boolean isNull(String name) {
        return isNull(requireColumn(name));
    }

    @Override
    public void close() {
        if (mHandle == 0) return;
        nativeDestroy(mHandle);
        mHandle = 0;
        mParent.onResultClosed(this);
    }

    private int requireColumn(String name) {
        final int idx = columnIndex(name);
        if (idx < 0) {
            throw new IllegalArgumentException("No such column: " + name);
        }
        return idx;
    }

    private IllegalStateException typeMismatch(int col, String wanted, Object actual) {
        return new IllegalStateException("Column " + col + " (" + columnName(col)
                + ") is " + (actual == null ? "null" : actual.getClass().getSimpleName())
                + ", not " + wanted);
    }

    private void ensureOpen() {
        if (mHandle == 0) {
            throw new IllegalStateException("QueryResult is closed");
        }
    }

    private static native void nativeDestroy(long handle);

    private static native boolean nativeNext(long handle);

    private static native int nativeColumnCount(long handle);

    private static native String nativeColumnName(long handle, int col);

    private static native Object nativeGet(long handle, int col);
}
