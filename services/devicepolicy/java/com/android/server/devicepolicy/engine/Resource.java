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
 * Represents a resource that can be affected by a policy.
 *
 * While policy resource constants in DevicePolicyManager (RESOURCE_DEVICE_WIDE, RESOURCE_PER_USER)
 * are abstract--they don't specify a particular user, these values are concrete: Resource.User
 * references a particular user, whose resource may be subject to the policy.
 */
public sealed interface Resource permits Resource.DeviceWide, Resource.PerUser {

    /** Represents the entire device as a resource. */
    record DeviceWide() implements Resource {
        private static final DeviceWide sDeviceResource = new DeviceWide();
    }

    /** Represents a specific user as a resource. */
    record PerUser(int userId) implements Resource {
        /**
         * Chache to avoid allocation tons of objects for the same user.
         */
        private static final ConcurrentHashMap<Integer, PerUser> sUserResourceCache =
                new ConcurrentHashMap<>();
    }

    /**
     * Returns a cached resource representing the specified user.
     */
    static @NonNull Resource.PerUser perUser(int userId) {
        return PerUser.sUserResourceCache.computeIfAbsent(userId, PerUser::new);
    }

    /**
     * Returns the singleton resource representing the entire device.
     */
    static @NonNull Resource.DeviceWide deviceWide() {
        return DeviceWide.sDeviceResource;
    }
}
