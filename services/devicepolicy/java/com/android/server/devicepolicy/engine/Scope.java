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

package com.android.server.devicepolicy.engine;

import android.annotation.NonNull;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Represents the scope at which a policy is set.
 *
 * While policy scope constants in DevicePolicyManager (POLICY_SCOPE_USER, POLICY_SCOPE_DEVICE,
 * POLICY_SCOPE_PARENT) are relative to the calling user (i.e. POLICY_SCOPE_PARENT means parent of
 * the calling user), scopes represented by this class are absolute. When an admin sets a policy at
 * POLICY_SCOPE_PARENT, from engine point of view it will be Scope.User(<parent user id>).
 */
public sealed interface Scope permits Scope.Device, Scope.User {

    /**
     * Represents the entire device as a scope.
     */
    record Device() implements Scope {
        private static final Device sDeviceScope = new Device();
    }

    /**
     * Represents a specific user as a scope.
     */
    record User(int userId) implements Scope {
        /**
         * Chache to avoid allocation tons of objects for the same user.
         */
        private static final ConcurrentHashMap<Integer, User> sUserScopeCache =
                new ConcurrentHashMap<>();
    }

    /**
     * Returns a cached scope representing the specified user.
     */
    static @NonNull Scope.User user(int userId) {
        return User.sUserScopeCache.computeIfAbsent(userId, User::new);
    }

    /**
     * Returns the singleton scope representing the entire device.
     */
    static @NonNull Scope.Device device() {
        return Device.sDeviceScope;
    }
}