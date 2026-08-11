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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.UserIdInt;
import android.app.privatecompute.EgressRequest;
import android.app.privatecompute.EgressResponse;
import android.service.personalcontext.hint.ContextHint;

import java.util.List;

/**
 * Local service interface for Egress Validation Helper.
 * Acts as a secure bridge within the system_server to validate session integrity,
 * track hint counts, and audit egress requests/responses.
 */
public interface EgressValidationHelperInternal {

    /**
     * Generates a unique session ID.
     * Note: The session is not registered locally until the first call to {@link #streamHints}.
     *
     * @return A random UUID String representing the session ID.
     */
    @NonNull
    String startSession();

    /**
     * Streams hints for a session and increments the tracked hint count in memory.
     *
     * @param userId The Android user ID associated with the session.
     * @param sessionId The unique identifier for the active session.
     * @param hints The list of {@link ContextHint}s streamed.
     * @return {@code true} if the hints were successfully scheduled for processing,
     *         {@code false} otherwise (e.g. if invalid parameters were provided).
     */
    boolean streamHints(@UserIdInt int userId, @NonNull String sessionId,
            @NonNull List<ContextHint> hints);

    /**
     * Signals the completion of a session.
     * Prunes all associated tracked hint counts and session info from the cache.
     *
     * @param userId The Android user ID associated with the session.
     * @param sessionId The unique identifier for the session to be ended.
     */
    void endSession(@UserIdInt int userId, @NonNull String sessionId);

    /**
     * Validates whether the specified session is active and has available hints.
     *
     * @param userId The Android user ID associated with the session.
     * @param sessionId The unique identifier for the active session.
     * @return {@code true} if the session exists and has a remaining hint count greater than zero,
     *         {@code false} otherwise.
     */
    boolean validateSession(@UserIdInt int userId, @NonNull String sessionId);

    /**
     * Handles successful egress of a query. Decrements the remaining hint count
     * for the session and writes a request event to the audit log.
     *
     * @param userId The Android user ID associated with the session.
     * @param callingUid The UID of the client app making the egress call.
     * @param targetUid The UID of the target package.
     * @param packageName The package name of the client app.
     * @param request The {@link EgressRequest} payload.
     */
    void onEgressSuccess(@UserIdInt int userId, int callingUid, int targetUid,
            @NonNull String packageName, @NonNull EgressRequest<?> request);

    /**
     * Handles receipt of a query response. Writes a response event to the audit log.
     *
     * @param userId The Android user ID associated with the session.
     * @param callingUid The UID of the client app making the egress call.
     * @param targetUid The UID of the target package.
     * @param packageName The package name of the client app.
     * @param request The {@link EgressRequest} payload associated with the response.
     * @param response The {@link EgressResponse} payload.
     */
    void onQueryResponseReceived(@UserIdInt int userId, int callingUid, int targetUid,
            @NonNull String packageName, @NonNull EgressRequest<?> request,
            @NonNull EgressResponse response);

    /**
     * Prunes stale session data from the database.
     */
    void pruneStaleData();
}
