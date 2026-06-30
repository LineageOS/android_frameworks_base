/*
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
import android.annotation.Nullable;
import android.content.Context;
import android.net.Uri;

import com.android.server.people.prediction.utils.Cursor;

import java.time.Instant;
import java.util.Set;

/** Encapsulates the parameters and context required for fetching or predicting entities. */
public final class RequestContext {
    @NonNull public final Context systemContext;
    @NonNull public final Context callingContext;
    @NonNull public final Instant requestTime;
    @NonNull public final Set<Integer> requiredFeatures;

    /**
     * Constructs a request context with the given context, request time and required features.
     *
     * @param systemContext The system context.
     * @param callingContext The context associated with the calling user.
     * @param requestTime The instant when the fetch or prediction was requested.
     * @param requiredFeatures The set of features that need to be fetched.
     */
    public RequestContext(
            @NonNull Context systemContext,
            @NonNull Context callingContext,
            @NonNull Instant requestTime,
            @NonNull Set<Integer> requiredFeatures) {
        this.systemContext = systemContext;
        this.callingContext = callingContext;
        this.requestTime = requestTime;
        this.requiredFeatures = requiredFeatures;
    }

    /** Queries via content resolver as the calling user. */
    @NonNull
    public Cursor queryAsCallingUser(
            @NonNull Uri uri,
            @NonNull String[] projection,
            @Nullable String selection,
            @Nullable String[] selectionArgs,
            @Nullable String sortOrder) {
        android.database.Cursor cursor =
                callingContext
                        .getContentResolver()
                        .query(uri, projection, selection, selectionArgs, sortOrder);
        return cursor != null ? new Cursor(cursor) : null;
    }
}
