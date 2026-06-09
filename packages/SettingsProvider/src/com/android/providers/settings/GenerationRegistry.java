/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.providers.settings;

import android.annotation.NonNull;
import android.content.Context;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.providers.settings.BackingStoreProto;
import android.providers.settings.CacheEntryProto;
import android.providers.settings.GenerationRegistryProto;
import android.util.ArrayMap;
import android.util.LongSparseArray;
import android.util.MemoryIntArray;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.IOException;
import java.io.PrintWriter;

/**
 * This class tracks changes for config/global/secure/system tables
 * on a per-user basis and updates shared memory regions which
 * client processes can read to determine if their local caches are
 * stale.
 */
final class GenerationRegistry {
    private static final String LOG_TAG = "GenerationRegistry";

    private static final boolean DEBUG = false;

    // This lock is not the same lock used in SettingsProvider and SettingsState
    private final Object mLock = new Object();

    // Key -> backingStore mapping
    @GuardedBy("mLock")
    private final LongSparseArray<MemoryIntArray> mKeyToBackingStoreMap = new LongSparseArray<>();

    // Key -> (String->Index map) mapping
    @GuardedBy("mLock")
    private final LongSparseArray<ArrayMap<String, Integer>> mKeyToIndexMapMap =
            new LongSparseArray<>();

    @GuardedBy("mLock")
    private int mNumBackingStore = 0;

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    // Maximum size of an individual backing store
    static final int MAX_BACKING_STORE_SIZE = MemoryIntArray.getMaxSize();

    // Use an empty string to track the generation number of all non-predefined, unset settings
    // The generation number is only increased when a new non-predefined setting is inserted
    private static final String DEFAULT_MAP_KEY_FOR_UNSET_SETTINGS = "";

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    // Minimum number of backing stores; supports 10 users
    static final int MIN_NUM_BACKING_STORE = 22;

    private final int mMaxNumBackingStore;

    GenerationRegistry(int maxRunningUsers) {
        // maxRunningUsers is a soft limit, which is why we add a buffer. The actual number of
        // running users can exceed this limit.
        // If it is exceeded, apps on the additional users won't benefit from the cache
        // (but they will still get correct settings values, just with a performance penalty).
        maxRunningUsers = maxRunningUsers + 10;
        // Number of backing stores needed for N users is (N + N + 1 + 1) = N * 2 + 2
        // N Secure backing stores and N System backing stores, 1 Config and 1 Global for all users
        // However, we always make sure that at least 10 users are supported.
        mMaxNumBackingStore = Math.max(maxRunningUsers * 2 + 2, MIN_NUM_BACKING_STORE);
    }

    /**
     *  Increment the generation number if the setting is already cached in the backing stores.
     *  Otherwise, do nothing.
     */
    public void incrementGeneration(long key, String name) {
        final boolean isConfig = SettingsState.isConfigSettingsKey(key);
        // Only store the prefix if the mutated setting is a config
        final String indexMapKey = isConfig ? (name.split("/")[0] + "/") : name;
        incrementGenerationInternal(key, indexMapKey);
    }

    private void incrementGenerationInternal(long key, @NonNull String indexMapKey) {
        if (SettingsState.isGlobalSettingsKey(key)) {
            // Global settings are shared across users and devices, so ignore the userId and the
            // deviceId in the key
            key = SettingsState.makeKey(SettingsState.SETTINGS_TYPE_GLOBAL, UserHandle.USER_SYSTEM,
                    Context.DEVICE_ID_DEFAULT);
        }
        synchronized (mLock) {
            final MemoryIntArray backingStore = getBackingStoreLocked(key,
                    /* createIfNotExist= */ false);
            if (backingStore == null) {
                return;
            }
            try {
                final int index = getKeyIndexLocked(key, indexMapKey, mKeyToIndexMapMap,
                        backingStore, /* createIfNotExist= */ false);
                if (index < 0) {
                    return;
                }
                final int generation = backingStore.get(index) + 1;
                backingStore.set(index, generation);
                if (DEBUG) {
                    Slog.i(LOG_TAG, "Incremented generation for "
                            + (indexMapKey.isEmpty() ? "unset settings" : "setting:" + indexMapKey)
                            + " key:" + SettingsState.keyToString(key)
                            + " at index:" + index);
                }
            } catch (IOException e) {
                Slog.e(LOG_TAG, "Error updating generation id", e);
                destroyBackingStoreLocked(key);
            }
        }
    }

    // A new, non-predefined setting has been inserted, increment the tracking number for all unset
    // settings
    public void incrementGenerationForUnsetSettings(long key) {
        final boolean isConfig = SettingsState.isConfigSettingsKey(key);
        if (isConfig) {
            // No need to track new settings for configs
            return;
        }
        incrementGenerationInternal(key, DEFAULT_MAP_KEY_FOR_UNSET_SETTINGS);
    }

    /**
     *  Return the backing store's reference, the index and the current generation number
     *  of a cached setting. If it was not in the backing store, first create the entry in it before
     *  returning the result.
     */
    public void addGenerationData(Bundle bundle, long key, String indexMapKey) {
        if (SettingsState.isGlobalSettingsKey(key)) {
            // Global settings are shared across users and devices, so ignore the userId
            // and the deviceId in the key
            key = SettingsState.makeKey(SettingsState.SETTINGS_TYPE_GLOBAL, UserHandle.USER_SYSTEM,
                    Context.DEVICE_ID_DEFAULT);
        }
        synchronized (mLock) {
            final MemoryIntArray backingStore = getBackingStoreLocked(key,
                    /* createIfNotExist= */ true);
            if (backingStore == null) {
                // Error accessing existing backing store or no new backing store is available
                return;
            }
            try {
                final int index = getKeyIndexLocked(key, indexMapKey, mKeyToIndexMapMap,
                        backingStore, /* createIfNotExist= */ true);
                if (index < 0) {
                    // Should not happen unless having error accessing the backing store
                    return;
                }
                bundle.putParcelable(Settings.CALL_METHOD_TRACK_GENERATION_KEY, backingStore);
                bundle.putInt(Settings.CALL_METHOD_GENERATION_INDEX_KEY, index);
                bundle.putInt(Settings.CALL_METHOD_GENERATION_KEY, backingStore.get(index));
                if (DEBUG) {
                    Slog.i(LOG_TAG, "Exported index:" + index + " for "
                            + (indexMapKey.isEmpty() ? "unset settings" : "setting:" + indexMapKey)
                            + " key:" + SettingsState.keyToString(key));
                }
            } catch (IOException e) {
                Slog.e(LOG_TAG, "Error adding generation data", e);
                destroyBackingStoreLocked(key);
            }
        }
    }

    public void addGenerationDataForUnsetSettings(Bundle bundle, long key) {
        addGenerationData(bundle, key, /* indexMapKey= */ DEFAULT_MAP_KEY_FOR_UNSET_SETTINGS);
    }

    public void onUserAndDeviceRemoved(int userId, int deviceId) {
        final long secureKey = SettingsState.makeKey(
                SettingsState.SETTINGS_TYPE_SECURE, userId, deviceId);
        final long systemKey = SettingsState.makeKey(
                SettingsState.SETTINGS_TYPE_SYSTEM, userId, deviceId);
        synchronized (mLock) {
            if (mKeyToIndexMapMap.get(secureKey) != null) {
                destroyBackingStoreLocked(secureKey);
                mKeyToIndexMapMap.remove(secureKey);
                mNumBackingStore = mNumBackingStore - 1;
            }
            if (mKeyToIndexMapMap.get(systemKey) != null) {
                destroyBackingStoreLocked(systemKey);
                mKeyToIndexMapMap.remove(systemKey);
                mNumBackingStore = mNumBackingStore - 1;
            }
        }
    }

    public void onUserStopped(int userId) {
        synchronized (mLock) {
            for (int i = mKeyToBackingStoreMap.size() - 1; i >= 0; i--) {
                final long key = mKeyToBackingStoreMap.keyAt(i);
                if (SettingsState.getUserIdFromKey(key) == userId) {
                    destroyBackingStoreLocked(key);
                    mKeyToIndexMapMap.remove(key);
                    mNumBackingStore = mNumBackingStore - 1;
                }
            }
        }
    }

    @GuardedBy("mLock")
    private MemoryIntArray getBackingStoreLocked(long key, boolean createIfNotExist) {
        MemoryIntArray backingStore = mKeyToBackingStoreMap.get(key);
        if (!createIfNotExist) {
            return backingStore;
        }
        if (backingStore == null) {
            try {
                if (mNumBackingStore >= mMaxNumBackingStore) {
                    if (DEBUG) {
                        Slog.e(LOG_TAG, "Error creating backing store - at capacity");
                    }
                    return null;
                }
                backingStore = new MemoryIntArray(MAX_BACKING_STORE_SIZE);
                mKeyToBackingStoreMap.put(key, backingStore);
                mNumBackingStore += 1;
                if (DEBUG) {
                    Slog.e(LOG_TAG, "Created backing store for key "
                            + SettingsState.keyToString(key));
                }
            } catch (IOException e) {
                Slog.e(LOG_TAG, "Error creating generation tracker", e);
            }
        }
        return backingStore;
    }

    @GuardedBy("mLock")
    private void destroyBackingStoreLocked(long key) {
        MemoryIntArray backingStore = mKeyToBackingStoreMap.get(key);
        if (backingStore != null) {
            try {
                backingStore.close();
                if (DEBUG) {
                    Slog.e(LOG_TAG, "Destroyed backing store " + backingStore);
                }
            } catch (IOException e) {
                Slog.e(LOG_TAG, "Cannot close generation memory array", e);
            }
            mKeyToBackingStoreMap.remove(key);
        }
    }

    private static int getKeyIndexLocked(long key, String indexMapKey,
            LongSparseArray<ArrayMap<String, Integer>> keyToIndexMapMap,
            MemoryIntArray backingStore, boolean createIfNotExist) throws IOException {
        ArrayMap<String, Integer> nameToIndexMap = keyToIndexMapMap.get(key);
        if (nameToIndexMap == null) {
            if (!createIfNotExist) {
                return -1;
            }
            nameToIndexMap = new ArrayMap<>();
            keyToIndexMapMap.put(key, nameToIndexMap);
        }
        int index = nameToIndexMap.getOrDefault(indexMapKey, -1);
        if (index < 0) {
            if (!createIfNotExist) {
                return -1;
            }
            index = findNextEmptyIndex(backingStore);
            if (index >= 0) {
                backingStore.set(index, 1);
                nameToIndexMap.put(indexMapKey, index);
                if (DEBUG) {
                    Slog.i(LOG_TAG, "Allocated index:" + index + " for setting:" + indexMapKey
                            + " of type:"
                            + SettingsState.settingTypeToString(SettingsState.getTypeFromKey(key))
                            + " on user:" + SettingsState.getUserIdFromKey(key)
                            + " on device:" + SettingsState.getDeviceIdFromKey(key));
                }
            } else {
                if (DEBUG) {
                    Slog.e(LOG_TAG, "Could not allocate generation index");
                }
            }
        }
        return index;
    }

    private static int findNextEmptyIndex(MemoryIntArray backingStore) throws IOException {
        final int size = backingStore.size();
        for (int i = 0; i < size; i++) {
            if (backingStore.get(i) == 0) {
                return i;
            }
        }
        return -1;
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    int getMaxNumBackingStores() {
        return mMaxNumBackingStore;
    }

    public void dumpProto(ProtoOutputStream proto) {
        synchronized (mLock) {
            final int numBackingStores = mKeyToBackingStoreMap.size();
            proto.write(GenerationRegistryProto.NUM_BACKING_STORES, numBackingStores);
            proto.write(GenerationRegistryProto.NUM_MAX_BACKING_STORES, getMaxNumBackingStores());

            for (int i = 0; i < numBackingStores; i++) {
                final long token = proto.start(GenerationRegistryProto.BACKING_STORES);
                final long key = mKeyToBackingStoreMap.keyAt(i);
                proto.write(BackingStoreProto.KEY, key);
                proto.write(BackingStoreProto.BACKING_STORE_SIZE,
                        mKeyToBackingStoreMap.get(key).size());
                proto.write(BackingStoreProto.NUM_CACHED_ENTRIES,
                        mKeyToIndexMapMap.get(key).size());
                final ArrayMap<String, Integer> indexMap = mKeyToIndexMapMap.get(key);
                final MemoryIntArray backingStore = getBackingStoreLocked(key,
                        /* createIfNotExist= */ false);
                if (indexMap == null || backingStore == null) {
                    continue;
                }
                for (String setting : indexMap.keySet()) {
                    try {
                        final int index = getKeyIndexLocked(key, setting, mKeyToIndexMapMap,
                                backingStore, /* createIfNotExist= */ false);
                        if (index < 0) {
                            continue;
                        }
                        final long cacheEntryToken = proto.start(
                                BackingStoreProto.CACHE_ENTRIES);
                        final int generation = backingStore.get(index);
                        proto.write(CacheEntryProto.NAME,
                                setting.equals(DEFAULT_MAP_KEY_FOR_UNSET_SETTINGS)
                                        ? "UNSET" : setting);
                        proto.write(CacheEntryProto.GENERATION, generation);
                        proto.end(cacheEntryToken);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }
                proto.end(token);
            }
        }
    }

    public void dump(PrintWriter pw) {
        pw.println("GENERATION REGISTRY");
        pw.println("Maximum number of backing stores:" + getMaxNumBackingStores());
        synchronized (mLock) {
            final int numBackingStores = mKeyToBackingStoreMap.size();
            pw.println("Number of backing stores:" + numBackingStores);
            for (int i = 0; i < numBackingStores; i++) {
                final long key = mKeyToBackingStoreMap.keyAt(i);
                pw.print("_Backing store for type:"); pw.print(SettingsState.settingTypeToString(
                        SettingsState.getTypeFromKey(key)));
                pw.print(" user:"); pw.print(SettingsState.getUserIdFromKey(key));
                pw.print(" deviceId:"); pw.print(SettingsState.getDeviceIdFromKey(key));
                pw.print(" size:" + mKeyToBackingStoreMap.get(key).size());
                pw.println(" cachedEntries:" + mKeyToIndexMapMap.get(key).size());
                final ArrayMap<String, Integer> indexMap = mKeyToIndexMapMap.get(key);
                final MemoryIntArray backingStore = getBackingStoreLocked(key,
                        /* createIfNotExist= */ false);
                if (indexMap == null || backingStore == null) {
                    continue;
                }
                for (String setting : indexMap.keySet()) {
                    try {
                        final int index = getKeyIndexLocked(key, setting, mKeyToIndexMapMap,
                                backingStore, /* createIfNotExist= */ false);
                        if (index < 0) {
                            continue;
                        }
                        final int generation = backingStore.get(index);
                        pw.print("  setting: "); pw.print(
                                setting.equals(DEFAULT_MAP_KEY_FOR_UNSET_SETTINGS)
                                        ? "UNSET" : setting);
                        pw.println(" generation:" + generation);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                }
            }
        }
    }
}