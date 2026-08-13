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

package com.android.server.people.prediction.config;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.PeopleInferenceConfig;
import android.app.people.RankingSpec;
import android.util.LruCache;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import dalvik.annotation.optimization.NeverCompile;

import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * Registry managing server-side PeopleInferenceConfig and RankingSpec dynamic lifecycle.
 * Clients supply configs natively via IPC using PeopleService.createPeopleInferenceSession.
 */
public final class ServerConfigRegistry {

    // Hard global bound on distinct apps to prevent unbounded memory growth in system_server.
    @VisibleForTesting
    static final int MAX_APPS = 10;

    // Hard bound on active sessions per calling application UID.
    @VisibleForTesting
    static final int MAX_SESSIONS_PER_APP = 10;

    @NonNull private final Object mLock = new Object();

    /**
     * Nested LRU caches mapping calling application UID ({@code Integer}) to an inner per-app
     * session cache mapping {@link PeopleInferenceConfig#getSessionId() session identifier} to
     * {@link PeopleInferenceConfig}.
     */
    @NonNull
    @GuardedBy("mLock")
    private final LruCache<Integer, LruCache<String, PeopleInferenceConfig>> mAppSessionCaches =
            new LruCache<>(MAX_APPS);

    @NonNull
    @GuardedBy("mLock")
    private final WeakHashMap<RankingSpec, WeakReference<RankingSpec>> mCanonicalRankingSpecs =
            new WeakHashMap<>();

    private static final class RegistryHolder {
        @NonNull static final ServerConfigRegistry INSTANCE = new ServerConfigRegistry();
    }

    /**
     * Returns the singleton instance of {@link ServerConfigRegistry}.
     */
    @NonNull
    public static ServerConfigRegistry getInstance() {
        return RegistryHolder.INSTANCE;
    }

    private ServerConfigRegistry() {
    }

    /**
     * Clears all cached application sessions and canonical ranking specifications.
     */
    public void clearCache() {
        synchronized (mLock) {
            mAppSessionCaches.evictAll();
            mCanonicalRankingSpecs.clear();
        }
    }

    /**
     * Returns the number of canonical specs currently retained in the weak interner pool.
     */
    @VisibleForTesting
    int getCanonicalSpecsCount() {
        synchronized (mLock) {
            return mCanonicalRankingSpecs.size();
        }
    }

    /**
     * Canonicalizes and deduplicates identical {@link RankingSpec} instances in memory using a
     * weak reference interner pool.
     */
    @NonNull
    @GuardedBy("mLock")
    private RankingSpec canonicalize(@NonNull RankingSpec spec) {
        WeakReference<RankingSpec> ref = mCanonicalRankingSpecs.get(spec);
        if (ref != null) {
            RankingSpec canonical = ref.get();
            if (canonical != null) {
                return canonical;
            }
        }
        mCanonicalRankingSpecs.put(spec, new WeakReference<>(spec));
        return spec;
    }

    /**
     * Registers a session config during createPeopleInferenceSession.
     */
    public void registerSessionConfig(
            int callingUid, @NonNull PeopleInferenceConfig config) {
        Objects.requireNonNull(config);
        String sessionId = config.getSessionId();

        synchronized (mLock) {
            RankingSpec spec = config.getRankingSpec();
            if (spec != null && spec.getPredefinedSpecName() == null) {
                // Deduplicate custom ranking spec instances across sessions
                RankingSpec canonicalSpec = canonicalize(spec);
                if (canonicalSpec != spec) {
                    config = new PeopleInferenceConfig.Builder(sessionId)
                            .setRankingSpec(canonicalSpec)
                            .build();
                }
            }

            LruCache<String, PeopleInferenceConfig> appCache = mAppSessionCaches.get(callingUid);
            if (appCache == null) {
                appCache = new LruCache<>(MAX_SESSIONS_PER_APP);
                mAppSessionCaches.put(callingUid, appCache);
            }
            appCache.put(sessionId, config);
        }
    }

    /**
     * Unregisters the session config associated with the given session ID.
     */
    public void unregisterSessionConfig(int callingUid, @NonNull String sessionId) {
        Objects.requireNonNull(sessionId);
        synchronized (mLock) {
            LruCache<String, PeopleInferenceConfig> appCache = mAppSessionCaches.get(callingUid);
            if (appCache != null) {
                appCache.remove(sessionId);
                if (appCache.size() == 0) {
                    mAppSessionCaches.remove(callingUid);
                }
            }
        }
    }

    /**
     * Returns the {@link PeopleInferenceConfig} associated with the given session ID,
     * or null if not found.
     */
    @Nullable
    public PeopleInferenceConfig getSessionConfig(int callingUid, @NonNull String sessionId) {
        Objects.requireNonNull(sessionId);
        synchronized (mLock) {
            LruCache<String, PeopleInferenceConfig> appCache = mAppSessionCaches.get(callingUid);
            return appCache != null ? appCache.get(sessionId) : null;
        }
    }

    /**
     * Returns the {@link RankingSpec} associated with the given session ID, or {@code null} if
     * the session is not registered or invalid.
     */
    @Nullable
    public RankingSpec getRankingSpec(int callingUid, @NonNull String sessionId) {
        synchronized (mLock) {
            PeopleInferenceConfig config = getSessionConfig(callingUid, sessionId);
            if (config == null || config.getRankingSpec() == null) {
                return null;
            }
            RankingSpec spec = config.getRankingSpec();
            String predefinedName = spec.getPredefinedSpecName();
            if (predefinedName != null) {
                return VanillaConfigs.getPredefinedRankingSpec(predefinedName);
            }
            return spec;
        }
    }

    /**
     * Dumps the current registry configuration state for system diagnostics.
     */
    @NeverCompile // Avoid size overhead of debugging code.
    public void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        Objects.requireNonNull(pw);
        Objects.requireNonNull(prefix);
        pw.printf("%sServerConfigRegistry:\n", prefix);

        synchronized (mLock) {
            pw.printf("%s  Registered Apps (%d):\n", prefix, mAppSessionCaches.size());
            for (Map.Entry<Integer, LruCache<String, PeopleInferenceConfig>> entry :
                    mAppSessionCaches.snapshot().entrySet()) {
                int uid = entry.getKey();
                LruCache<String, PeopleInferenceConfig> appCache = entry.getValue();
                if (appCache != null) {
                    pw.printf("%s    - UID: %d, Active Sessions: %d\n", prefix, uid,
                            appCache.size());
                }
            }
        }
    }
}
