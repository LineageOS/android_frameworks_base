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
import android.annotation.NonNull;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.Context;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.util.Pair;
import android.util.Slog;

import java.time.Clock;
import java.util.UUID;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/**
 * A Map wrapper of {@link AgentSession} entries.
 *
 * The map is backed by a {@link java.util.concurrent.ConcurrentHashMap} and offers the
 * same read/write behavior for map entries.
 */
@Hide
public class AgentSessionMap {

    private static final String TAG = "AgentSessionMap";

    private final Context mContext;
    private final Clock mClock;
    private final int mUserId;
    private final LongSupplier mValidityIntervalMillisProvider;

    // maps connected/known devices to AgentSessions (i.e. session metadata)
    private final Map<Key, AgentSession> mAgentSessionList =
            new ConcurrentHashMap<>();
    // maps connected/known devices to a cache of pending x-device auth requests
    private final Map<Key, CrossDeviceAuthenticationCache> mPayloadCache =
            new ConcurrentHashMap<>();

    /**
     * Create a new session map.
     *
     * @param context system_server context
     * @param userId user id
     */
    public AgentSessionMap(@NonNull Context context, @NonNull Clock clock,
            @NonNull LongSupplier validityIntervalMillisProvider, @UserIdInt int userId) {
        mContext = context;
        mClock = clock;
        mValidityIntervalMillisProvider = validityIntervalMillisProvider;
        mUserId = userId;
    }

    /** Lookup a session with the given key. */
    @Nullable
    public AgentSession get(@NonNull Key key) {
        return mAgentSessionList.get(key);
    }

    /** Add a new session to the map. */
    public boolean put(@NonNull Key key, @NonNull AgentSession value) {
        if (value.getUserId() == mUserId) {
            mAgentSessionList.put(key, value);
            return true;
        } else {
            Slog.e(TAG, "Invalid user id: " + value.getUserId() + ", ignoring session");
        }

        return false;
    }

    /**
     * Update all sessions to indicate that the user has authenticated on their device since the
     * session was created.
     */
    public void updateSessionsForStrongAuth() {
        mAgentSessionList.replaceAll((key, value) ->
               new AgentSession(value.getUserId(), value.getConnectedAtTimestamp(),
                   /* hasStrongAuthSinceConnection= */ true));
    }

    /** Add a cross-device authentication request to the cache. */
    public void put(@NonNull Key key, @NonNull CrossDeviceAuthenticationSourceDeviceInfo payload) {
        put(key, payload, mClock.millis());
    }

    /** Add a cross-device authentication request to the cache with custom arrival timestamp. */
    public void put(@NonNull Key key, @NonNull CrossDeviceAuthenticationSourceDeviceInfo payload,
            long timestamp) {
        CrossDeviceAuthenticationCache cache = mPayloadCache.get(key);
        if (cache == null) {
            cache = new CrossDeviceAuthenticationCache(mValidityIntervalMillisProvider, mClock);
            mPayloadCache.put(key, cache);
        }

        cache.put(payload, timestamp);
    }

    /** Remove an existing session from the map. */
    @Nullable
    public AgentSession remove(@NonNull Key key) {
        mPayloadCache.remove(key);
        return mAgentSessionList.remove(key);
    }

    /** Clear the map so it is empty. */
    public void clear() {
        mPayloadCache.clear();
        mAgentSessionList.clear();
    }

    /**
     * Get the data associated with the given request UUID.
     *
     * @param uuid the UUID of the request
     * @return the {@link Request} for the given UUID, or null if the request is not found or
     *         expired
     */
    @Nullable
    public Request getRequest(@NonNull UUID uuid) {
        final Pair<Key, CrossDeviceAuthenticationSourceDeviceInfo> keyWithPayload =
                findKeyByUuid(uuid);
        if (keyWithPayload == null) {
            Slog.d(TAG, "No key found for UUID: " + uuid);
            return null;
        }

        final Key key = keyWithPayload.first;
        final CrossDeviceAuthenticationSourceDeviceInfo payload = keyWithPayload.second;
        final AgentSession session = mAgentSessionList.get(key);
        if (session == null) {
            Slog.d(TAG, "No session found for key: " + key);
            return null;
        }

        return new Request(key, session, payload);
    }

    /**
     * Remove the given request from the cache.
     *
     * @param request the request to remove
     */
    public void removeRequest(@NonNull Request request) {
        final Key key = request.getKey();
        final CrossDeviceAuthenticationCache cache = mPayloadCache.get(key);
        if (cache != null) {
            cache.remove(request.getPayload().getUuid());
        }
    }

    private Pair<Key, CrossDeviceAuthenticationSourceDeviceInfo> findKeyByUuid(@NonNull UUID uuid) {
        for (Map.Entry<Key, CrossDeviceAuthenticationCache> entry : mPayloadCache.entrySet()) {
            final CrossDeviceAuthenticationSourceDeviceInfo payload = entry.getValue().get(uuid);
            if (payload != null && uuid.equals(payload.getUuid())) {
                return new Pair<>(entry.getKey(), payload);
            }
        }
        return null;
    }

    /** Key for an AgentSessionMap entry. */
    public static final class Key {
        private final int mId;
        private final int mSourceType;

        private static final int SOURCE_TYPE_CDM_ASSOCIATION_ID = 1;

        /**
         * Create a new key.
         *
         * @param id the id of the key
         * @param sourceType the source type of the key
         */
        public Key(int id, int sourceType) {
            this.mId = id;
            this.mSourceType = sourceType;
        }

        /** Get the id of the key. */
        public int getId() {
            return mId;
        }

        /** Get the source type of the key. */
        public int getSourceType() {
            return mSourceType;
        }

        /** Returns true if this key represents a remote agent connection. */
        public boolean isRemote() {
            return mSourceType == SOURCE_TYPE_CDM_ASSOCIATION_ID;
        }

        /**
         * Creates a key for remote agent associated with an
         * {@link android.companion.CompanionDeviceManager} association to a remote device.
         *
         * @param id association id
         */
        public static Key ofRemote(int id) {
            return new Key(id, SOURCE_TYPE_CDM_ASSOCIATION_ID);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key)) return false;
            Key key = (Key) o;
            return mId == key.mId && mSourceType == key.mSourceType;
        }

        @Override
        public int hashCode() {
            return 31 * mId + mSourceType;
        }

        @Override
        public String toString() {
            if (mSourceType == SOURCE_TYPE_CDM_ASSOCIATION_ID) return "remote_" + mId;
            return Integer.toString(mId);
        }
    }

    /** A single cross-device authentication request for a connected device/agent. */
    public static class Request {
        private final Key mKey;
        private final AgentSession mSession;
        private final CrossDeviceAuthenticationSourceDeviceInfo mPayload;

        /**
         * Create a new {@link Request}.
         *
         * @param session the session of the request
         * @param payload the payload of the request
         */
        public Request(@NonNull Key key, @NonNull AgentSession session,
                @NonNull CrossDeviceAuthenticationSourceDeviceInfo payload) {
            mKey = key;
            mSession = session;
            mPayload = payload;
        }

        /** Get the key of the request. */
        public Key getKey() {
            return mKey;
        }

        /** Get the session connection metadata associated with the request. */
        public AgentSession getSession() {
            return mSession;
        }

        /** Get the payload of the request, which contains the remote device state. */
        public CrossDeviceAuthenticationSourceDeviceInfo getPayload() {
            return mPayload;
        }
    }
}
