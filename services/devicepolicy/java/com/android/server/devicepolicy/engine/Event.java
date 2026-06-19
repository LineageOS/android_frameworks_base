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

/**
 * Represents a system event that can trigger changes in the policy topology.
 *
 * <p>Note: when the topology is initialized during boot, state of users in the system is "replayed"
 * as a sequence of events (e.g. UserCreate is triggered for each existing user) to bring the
 * topology to a state matching the state of the system.
 */
public sealed interface Event
        permits Event.UserCreated,
                Event.UserRemoved,
                Event.InheritableProfile,
                Event.UserStarted,
                Event.UserStopped {

    /**
     * Triggered to add user to the topology either when a new user is created or for existing users
     * during boot.
     */
    record UserCreated(int userId) implements Event {}

    /** Triggered when a user is removed. */
    record UserRemoved(int userId) implements Event {}

    /**
     * Triggered after UserCreated if the should inherit certain policies. This is an immutable
     * property of the user, so there is no opposite event, the edge is only removed when the user
     * is removed.
     */
    record InheritableProfile(int userId, int parentUserId) implements Event {}

    /** Triggered when a user is started. */
    record UserStarted(int userId) implements Event {}

    /** Triggered when a user is stopped. */
    record UserStopped(int userId) implements Event {}
}
