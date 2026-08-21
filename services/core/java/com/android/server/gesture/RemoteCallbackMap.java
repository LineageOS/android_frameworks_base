/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.gesture;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteCallbackList;
import android.util.ArrayMap;

import com.android.internal.annotations.GuardedBy;

import java.util.Map;
import java.util.Objects;

// TODO(b/493654322): consider directly using RemoteCallbackList with a linear search for cookies
// instead of creating this map. The map allows an O(1) look up of a cookie for a given callback,
// but given that our list willl likely be small, the map may be a net negative with its overhead
// in both computation as well as added boilerplate code.
/**
 * A convenience extension of {@link RemoteCallbackList} for callbacks (K) that have associated
 * internal wrappers (V).
 */
abstract class RemoteCallbackMap<K extends IInterface, V> extends RemoteCallbackList<K> {
    final Object mLock = new Object();

    @GuardedBy("mLock")
    final Map<IBinder, V> mWrappersByBinder = new ArrayMap<>();

    /** Creates a wrapper instance for the given callback key. */
    @NonNull
    abstract V createWrapper(@NonNull K key);

    /**
     * Gets a wrapper for the key or creates and registers a new one if it does not exist.
     *
     * @return the wrapper if registration succeeds or an existing one was found, {@code null} if no
     *     existing registration exists and registration failed.
     */
    @Nullable
    V getOrRegister(@NonNull K key) {
        Objects.requireNonNull(key, "key cannot be null");
        V wrapper;
        synchronized (mLock) {
            wrapper = mWrappersByBinder.get(key.asBinder());
            if (wrapper == null) {
                wrapper = createWrapper(key);
            } else {
                return wrapper;
            }
        }
        if (super.register(key, wrapper)) {
            synchronized (mLock) {
                mWrappersByBinder.put(key.asBinder(), wrapper);
            }
            return wrapper;
        }
        return null;
    }

    /** Returns the wrapper associated with the given key, or {@code null} if not registered. */
    @Nullable
    V get(@NonNull K key) {
        Objects.requireNonNull(key, "key cannot be null");
        synchronized (mLock) {
            return mWrappersByBinder.get(key.asBinder());
        }
    }

    /**
     * Unregisters the callback key and removes its associated wrapper and returns {@code true}
     * if found.
     */
    boolean unregisterKey(@NonNull K key) {
        Objects.requireNonNull(key, "key cannot be null");
        V wrapper;
        synchronized (mLock) {
            wrapper = mWrappersByBinder.remove(key.asBinder());
        }
        if (wrapper != null) {
            return super.unregister(key);
        }
        return false;
    }

    @Override
    public void onCallbackDied(K key, Object cookie) {
        synchronized (mLock) {
            mWrappersByBinder.remove(key.asBinder());
        }
        super.onCallbackDied(key, cookie);
    }
}
