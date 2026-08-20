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

package com.android.server.security.authenticationpolicy.agent;

import android.annotation.DurationMillisLong;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.util.LruCache;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Cache for pending cross-device authentication payloads.
 */
@Hide
public class CrossDeviceAuthenticationCache {

    /** Default maximum number of entries in the cache. */
    public static final int DEFAULT_MAX_CACHE_SIZE = 100;

    private static final class Entry {
        final CrossDeviceAuthenticationSourceDeviceInfo mInfo;
        final long mTimestamp;

        public Entry(CrossDeviceAuthenticationSourceDeviceInfo info, long timestamp) {
            mInfo = info;
            mTimestamp = timestamp;
        }
    }

    private final LruCache<UUID, Entry> mCache;
    private final Clock mClock;
    private final LongSupplier mValidityIntervalMillisProvider;


    /**
     * Creates a new {@link CrossDeviceAuthenticationCache}.
     *
     * @param validityIntervalMillisProvider the provider for maximum age of an entry in the cache
     * @param clock the clock to use for timestamps
     */
    public CrossDeviceAuthenticationCache(@NonNull LongSupplier validityIntervalMillisProvider,
            @NonNull Clock clock) {
        this(validityIntervalMillisProvider, DEFAULT_MAX_CACHE_SIZE, clock);
    }

    /**
     * Creates a new {@link CrossDeviceAuthenticationCache}.
     *
     * @param validityIntervalMillisProvider the provider for maximum age of an entry in the cache
     * @param maxCacheSize the maximum number of entries of the cache
     * @param clock the clock to use for timestamps
     */
    public CrossDeviceAuthenticationCache(@NonNull LongSupplier validityIntervalMillisProvider,
            int maxCacheSize, @NonNull Clock clock) {
        mCache = new LruCache<>(maxCacheSize);
        mValidityIntervalMillisProvider = validityIntervalMillisProvider;
        mClock = clock;
    }

    /**
     * Adds an entry to the cache.
     *
     * @param info the {@link CrossDeviceAuthenticationSourceDeviceInfo} of the entry
     */
    public void put(@NonNull CrossDeviceAuthenticationSourceDeviceInfo info) {
        put(info, mClock.millis());
    }

    /** Adds an entry to the cache with a custom arrival timestamp (for tests). */
    public void put(@NonNull CrossDeviceAuthenticationSourceDeviceInfo info, long timestamp) {
        mCache.put(info.getUuid(), new Entry(info, timestamp));
    }

    /**
     * Retrieves an entry from the cache.
     *
     * @param uuid the UUID of the entry
     * @return the {@link CrossDeviceAuthenticationSourceDeviceInfo} of the entry, or null if the
     * entry is not found or has expired
     */
    public CrossDeviceAuthenticationSourceDeviceInfo get(@NonNull UUID uuid) {
        final Entry entry = mCache.get(uuid);
        if (entry == null) {
            return null;
        }

        if ((mClock.millis() - entry.mTimestamp) > mValidityIntervalMillisProvider.getAsLong()) {
            mCache.remove(uuid);
            return null;
        }

        // Overwrite the timestamp with the local arrival timestamp
        return new CrossDeviceAuthenticationSourceDeviceInfo.Builder(entry.mInfo.getUuid())
                .setPackageName(entry.mInfo.getPackageName())
                .setCurrentSignatures(entry.mInfo.getCurrentSignatures())
                .setPastSignatures(entry.mInfo.getPastSignatures())
                .setSignatureSchemeVersion(entry.mInfo.getSignatureSchemeVersion())
                .setCallingPackageAliases(entry.mInfo.getCallingPackageAliases())
                .setUserId(entry.mInfo.getUserId())
                .setRoles(entry.mInfo.getRoles())
                .setCallingPackageInForeground(entry.mInfo.isCallingPackageInForeground())
                .setTimestamp(Instant.ofEpochMilli(entry.mTimestamp))
                .setDevicePc(entry.mInfo.isDevicePc())
                .setDeviceWatch(entry.mInfo.isDeviceWatch())
                .setDeviceAutomotive(entry.mInfo.isDeviceAutomotive())
                .setDeviceXrPeripheral(entry.mInfo.isDeviceXrPeripheral())
                .setDeviceSecure(entry.mInfo.isDeviceSecure())
                .setDeviceLocked(entry.mInfo.isDeviceLocked())
                .setProtectedServiceExtensions(entry.mInfo.getProtectedServiceExtensions())
                .build();
    }

    /**
     * Removes an entry from the cache.
     *
     * @param uuid the UUID of the entry
     * @return true if the entry was removed, false if the entry was not found
     */
    public boolean remove(@NonNull UUID uuid) {
        return mCache.remove(uuid) != null;
    }
}
