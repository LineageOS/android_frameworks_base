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

package com.android.server.companion.devicetrust;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.os.PersistableBundle;
import android.util.Base64;
import android.util.Slog;
import android.util.SparseArray;

import com.android.server.companion.utils.PersistableBundleStore;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Manages disk storage for session unique keys for trusted devices session resumption.
 */
public class TrustKeyStore extends PersistableBundleStore {
    private static final String TAG = "CDM_TrustKeyStore";
    private static final String FILE_NAME = "cdm_trust_keys";
    private static final String KEY_SESSION_UNIQUE = "session_unique";

    private final ConcurrentMap<Integer, SparseArray<byte[]>> mSessionUniqueKeys =
            new ConcurrentHashMap<>();

    @Override
    protected String getTag() {
        return TAG;
    }

    @Override
    protected String getFileName() {
        return FILE_NAME;
    }

    public TrustKeyStore() {
        super(true);
    }

    /**
     * Get a session unique key for a given association id.
     */
    public synchronized byte[] getSessionUnique(@UserIdInt int userId, int associationId) {
        final SparseArray<byte[]> userKeys = mSessionUniqueKeys.get(userId);
        if (userKeys == null) {
            return null;
        }
        return userKeys.get(associationId);
    }

    /**
     * Store a session unique key for a given association id.
     */
    public synchronized void storeSessionUnique(@UserIdInt int userId, int associationId,
            @NonNull byte[] sessionUnique) {
        mSessionUniqueKeys.computeIfAbsent(userId, k -> new SparseArray<>())
                .put(associationId, sessionUnique);
        writeSessionUniqueForUser(userId);
    }

    /**
     * Remove a session unique key for a given association id.
     */
    public synchronized void removeSessionUnique(@UserIdInt int userId, int associationId) {
        final SparseArray<byte[]> userKeys = mSessionUniqueKeys.get(userId);
        if (userKeys == null || !userKeys.contains(associationId)) {
            return;
        }
        userKeys.remove(associationId);
        writeSessionUniqueForUser(userId);
    }

    /**
     * Reads session unique keys for a given user from disk.
     */
    public synchronized void readSessionUniqueForUser(@UserIdInt int userId) {
        Slog.i(TAG, "Reading trust pairing session keys for user " + userId + " from disk.");
        final SparseArray<byte[]> sessionKeys = new SparseArray<>();
        final PersistableBundle sessionKeysBundle = readData(userId);
        for (String id : sessionKeysBundle.keySet()) {
            int associationId;
            try {
                associationId = Integer.parseInt(id);
            } catch (NumberFormatException e) {
                Slog.e(TAG, "Failed to parse association ID [" + id
                        + "] when reading session key from disk", e);
                continue;
            }
            PersistableBundle bundle = sessionKeysBundle.getPersistableBundle(id);
            if (bundle == null) {
                continue;
            }
            String encodedKey = bundle.getString(KEY_SESSION_UNIQUE);
            if (encodedKey == null) {
                continue;
            }
            try {
                sessionKeys.put(associationId, Base64.decode(encodedKey, Base64.NO_WRAP));
            } catch (IllegalArgumentException e) {
                Slog.e(TAG, "Failed to decode session key for association id=["
                        + associationId + "] when reading from disk", e);
            }
        }
        mSessionUniqueKeys.put(userId, sessionKeys);
    }

    /**
     * Writes session unique keys for a given user to disk.
     */
    private synchronized void writeSessionUniqueForUser(@UserIdInt int userId) {
        final SparseArray<byte[]> sessionKeys = mSessionUniqueKeys.get(userId);
        if (sessionKeys == null) {
            return;
        }

        PersistableBundle sessionKeysBundle = new PersistableBundle();
        for (int i = 0; i < sessionKeys.size(); i++) {
            int associationId = sessionKeys.keyAt(i);
            byte[] key = sessionKeys.valueAt(i);
            PersistableBundle bundle = new PersistableBundle();
            bundle.putString(KEY_SESSION_UNIQUE, Base64.encodeToString(key, Base64.NO_WRAP));
            sessionKeysBundle.putPersistableBundle(Integer.toString(associationId), bundle);
        }
        writeData(userId, sessionKeysBundle);
    }
}
