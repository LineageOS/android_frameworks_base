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

package com.android.server.companion.virtual.computercontrol.allowlist;

import android.annotation.NonNull;
import android.content.pm.SigningDetails;

/**
 * Interface for allowlist/denylist backends.
 */
interface AllowlistBackend {
    /**
     * Initializes the backend.
     */
    void initialize();

    /**
     * Returns true if the package is allowlisted as a session owner.
     */
    boolean isSessionOwnerAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails);

    /**
     * Returns true if the package is allowlisted as an automatable app.
     */
    boolean isAutomatableAppAllowlisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails, boolean preinstalled);

    /**
     * Returns true if the package is denylisted as an automatable app.
     */
    boolean isAutomatableAppDenylisted(@NonNull String packageName,
            @NonNull SigningDetails signingDetails);

    /**
     * Closes the backend and cleans up resources.
     */
    void close();
}
