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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.UserIdInt;

import java.time.Instant;

/**
 * Immutable metadata for a connected agent.
 */
@Hide
public class AgentSession {

    private final int mUserId;
    private final Instant mConnectedAtTimestamp;
    private final boolean mHasStrongAuthSinceConnection;

    /**
     * Create a new {@link AgentSession}.
     *
     * @param userId the user of the session owner
     * @param connectedAt the timestamp when the agent's device connected
     * @param hasStrongAuthSinceConnection whether the user has authenticated on their device
     *     since the agent's device connected
     */
    public AgentSession(@UserIdInt int userId, @NonNull Instant connectedAt,
            boolean hasStrongAuthSinceConnection) {
        mUserId = userId;
        mConnectedAtTimestamp = connectedAt;
        mHasStrongAuthSinceConnection = hasStrongAuthSinceConnection;
    }

    /** Get the user of the session owner. */
    @UserIdInt
    public int getUserId() {
        return mUserId;
    }

    /** Get the timestamp when the agent's device connected. */
    @NonNull
    public Instant getConnectedAtTimestamp() {
        return mConnectedAtTimestamp;
    }

    /** Whether the user has authenticated on their device since the agent's device connected. */
    public boolean hasStrongAuthSinceConnection() {
        return mHasStrongAuthSinceConnection;
    }
}
