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

package com.android.server.security.authenticationpolicy;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.os.Environment;
import android.os.PersistableBundle;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.SparseArray;

import android.annotation.Hide;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Store for persisting AuthenticationPolicyService settings.
 */
@Hide
public class AuthenticationPolicySettingsStore {
    private static final String TAG = "AuthenticationPolicySettingsStore";

    private static final String FILE_NAME = "authentication_policy_settings.xml";

    /** Key for the cross-device message validity interval in minutes. */
    public static final String KEY_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES =
            "cross_device_message_validity_interval_minutes";
    /** Default cross-device message validity interval in minutes. */
    public static final int DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES = 5;

    /** Key for the cross-device last strong authentication interval in minutes. */
    public static final String KEY_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES =
            "cross_device_last_strong_authentication_interval_minutes";
    /** Default cross-device last strong authentication interval in minutes. */
    public static final int DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES = 10;

    private final Object mLock = new Object();
    private final Executor mExecutor;
    private final File mBaseDir;

    @GuardedBy("mLock")
    private final SparseArray<PersistableBundle> mCache = new SparseArray<>();

    /**
     * Creates a new settings store using the default system directory.
     */
    public AuthenticationPolicySettingsStore() {
        mBaseDir = null;
        mExecutor = Executors.newSingleThreadExecutor();
    }

    @VisibleForTesting
    AuthenticationPolicySettingsStore(File baseDir, Executor executor) {
        mBaseDir = baseDir;
        mExecutor = executor;
    }

    /**
     * Preloads the settings for the specified user from disk into the in-memory cache.
     *
     * <p>This should be called during user startup to avoid blocking subsequent reads.
     *
     * @param userId The ID of the user whose settings should be preloaded.
     */
    public void preloadData(@UserIdInt int userId) {
        synchronized (mLock) {
            if (mCache.get(userId) == null) {
                mCache.put(userId, readDataFromDisk(userId));
            }
        }
    }

    /**
     * Reads the settings for the specified user.
     *
     * <p>Returns a copy of the settings from the in-memory cache if present, otherwise
     * reads them from disk and caches them.
     *
     * @param userId The ID of the user whose settings should be read.
     * @return A {@link PersistableBundle} containing the user's settings.
     */
    @NonNull
    public PersistableBundle readData(@UserIdInt int userId) {
        PersistableBundle data;
        synchronized (mLock) {
            data = mCache.get(userId);
        }
        if (data == null) {
            data = readDataFromDisk(userId);
            synchronized (mLock) {
                PersistableBundle existing = mCache.get(userId);
                if (existing != null) {
                    data = existing;
                } else {
                    mCache.put(userId, data);
                }
            }
        }
        return data.deepCopy();
    }

    /**
     * Writes the settings for the specified user.
     *
     * <p>Updates the in-memory cache immediately and schedules an asynchronous write to disk.
     *
     * @param userId The ID of the user whose settings should be written.
     * @param data A {@link PersistableBundle} containing the new settings.
     */
    public void writeData(@UserIdInt int userId, @NonNull PersistableBundle data) {
        synchronized (mLock) {
            mCache.put(userId, data);
            mExecutor.execute(() -> writeDataToDisk(userId, data.deepCopy()));
        }
    }

    /**
     * Gets the raw backup payload for the specified user.
     *
     * <p>This reads the raw settings file directly from disk.
     *
     * @param userId The ID of the user.
     * @return The raw bytes of the settings file, or an empty array if the file does not exist.
     */
    @NonNull
    public byte[] getBackupPayload(@UserIdInt int userId) {
        final File file = getStorageFile(userId);
        if (!file.exists()) {
            return new byte[0];
        }

        final AtomicFile atomicFile = new AtomicFile(file);
        try {
            return atomicFile.readFully();
        } catch (IOException e) {
            Slog.e(TAG, "Error reading backup payload for user " + userId, e);
            return new byte[0];
        }
    }

    /**
     * Restores the settings for the specified user from a backup payload.
     *
     * <p>Writes the payload directly to disk and clears the in-memory cache for the user
     * to force a reload on the next read.
     *
     * @param userId The ID of the user.
     * @param payload The raw bytes of the backup payload.
     */
    public void restoreFromPayload(@UserIdInt int userId, @NonNull byte[] payload) {
        final File file = getStorageFile(userId);
        final AtomicFile atomicFile = new AtomicFile(file);

        FileOutputStream fos = null;
        try {
            final PersistableBundle bundle = PersistableBundle.readFromStream(
                    new ByteArrayInputStream(payload));
            fos = atomicFile.startWrite();
            fos.write(payload);
            atomicFile.finishWrite(fos);
            synchronized (mLock) {
                mCache.put(userId, bundle);
            }
        } catch (IOException e) {
            Slog.e(TAG, "Error restoring payload for user " + userId, e);
            if (fos != null) {
                atomicFile.failWrite(fos);
            }
        }
    }

    @NonNull
    private PersistableBundle readDataFromDisk(@UserIdInt int userId) {
        final File file = getStorageFile(userId);
        if (!file.exists()) {
            return new PersistableBundle();
        }

        final AtomicFile atomicFile = new AtomicFile(file);
        try (FileInputStream in = atomicFile.openRead()) {
            return PersistableBundle.readFromStream(in);
        } catch (IOException e) {
            Slog.e(TAG, "Error reading settings for user " + userId, e);
            return new PersistableBundle();
        }
    }

    private void writeDataToDisk(@UserIdInt int userId, @NonNull PersistableBundle data) {
        final File file = getStorageFile(userId);
        final AtomicFile atomicFile = new AtomicFile(file);

        FileOutputStream fos = null;
        try {
            fos = atomicFile.startWrite();
            data.writeToStream(fos);
            atomicFile.finishWrite(fos);
        } catch (IOException e) {
            Slog.e(TAG, "Error writing settings for user " + userId, e);
            if (fos != null) {
                atomicFile.failWrite(fos);
            }
        }
    }

    private File getStorageFile(@UserIdInt int userId) {
        final File base = mBaseDir != null ? mBaseDir
                : Environment.getDataSystemDeDirectory(userId);
        return new File(base, FILE_NAME);
    }
}
