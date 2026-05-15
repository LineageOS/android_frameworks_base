/**
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.core;

import android.annotation.NonNull;

import java.time.Instant;
import java.util.Collections;
import java.util.Set;

/**
 * Encapsulates the parameters and context required for fetching or predicting entities.
 */
public final class RequestContext {
    @NonNull private final Instant mRequestTime;
    @NonNull private final Set<Integer> mRequiredFeatures;

    /**
     * Constructs a request context with the given request time and required features.
     *
     * @param requestTime The instant when the fetch or prediction was requested.
     * @param requiredFeatures The set of features that need to be fetched.
     */
    public RequestContext(@NonNull Instant requestTime, @NonNull Set<Integer> requiredFeatures) {
        mRequestTime = requestTime;
        mRequiredFeatures = requiredFeatures;
    }

    /** Returns the instant when the fetch or prediction was requested. */
    @NonNull
    public Instant getRequestTime() {
        return mRequestTime;
    }

    /** Returns the set of features that need to be fetched. */
    @NonNull
    public Set<Integer> getRequiredFeatures() {
        return mRequiredFeatures;
    }
}
