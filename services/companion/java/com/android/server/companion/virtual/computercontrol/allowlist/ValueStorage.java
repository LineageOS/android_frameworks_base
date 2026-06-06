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

package com.android.server.companion.virtual.computercontrol.allowlist;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.AtomicFile;
import android.util.Slog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Handles persistence of allowlist/denylist values.
 */
final class ValueStorage {
    private static final String TAG = "ValueStorage";
    @NonNull
    private final AtomicFile mAtomicFile;
    @NonNull
    private final Object mLock = new Object();

    /**
     * Creates an instance that manages the value at the specified file path.
     *
     * @param file The file to read from and write to.
     */
    ValueStorage(@NonNull File file) {
        mAtomicFile = new AtomicFile(file);
    }

    void monitor() {
        synchronized (mLock) { /* no-op */ }
    }

    /**
     * Reads and parses the value from persistent storage.
     *
     * <p>If the file is found to be corrupt during reading or parsing, it will be deleted.
     *
     * @return A list of {@link SignedPackage}s if the file exists and is valid, or
     * {@code null}
     */
    @Nullable
    SignedPackages readPersistedValue() {
        synchronized (mLock) {
            if (!mAtomicFile.exists()) {
                Slog.w(TAG, "Allowlist file does not exist.");
                return null;
            }

            try {
                byte[] data = mAtomicFile.readFully();
                final String value = new String(data, StandardCharsets.UTF_8);
                return AllowlistParser.parseList(value);
            } catch (Exception e) {
                Slog.e(TAG, "Error reading or parsing allowlist file", e);
                mAtomicFile.delete();
                return null;
            }
        }
    }

    /**
     * Writes the given value to persistent storage atomically.
     *
     * @param value The raw string representation of the allowlist/denylist to be written.
     */
    void writeValue(@NonNull String value) {
        synchronized (mLock) {
            FileOutputStream fos = null;
            try {
                fos = mAtomicFile.startWrite();
                fos.write(value.getBytes(StandardCharsets.UTF_8));
                mAtomicFile.finishWrite(fos);
            } catch (IOException e) {
                Slog.e(TAG, "Error writing allowlist file", e);
                if (fos != null) {
                    mAtomicFile.failWrite(fos);
                }
            }
        }
    }
}
