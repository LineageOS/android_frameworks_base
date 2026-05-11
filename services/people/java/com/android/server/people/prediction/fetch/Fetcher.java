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

package com.android.server.people.prediction.fetch;

import android.annotation.NonNull;
import android.app.people.EntityId;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import java.util.Set;

/**
 * Interface for fetching {@link EntityInternal} data from different sources or features.
 */
public interface Fetcher {
    /**
     * Fetches the {@link EntityInternal} for all entities relevant to the given request context.
     *
     * @param requestContext contextual information about the fetch request (e.g. timestamp,
     *     required features).
     * @return A {@link EntityStore.Builder} containing the relevant entities.
     */
    @NonNull
    EntityStore.Builder fetchAll(@NonNull RequestContext requestContext);

    /**
     * Fetches the {@link EntityInternal} for the specified target entities.
     *
     * @param requestContext contextual information about the fetch request (e.g. timestamp,
     *     required features).
     * @param targetEntities The specific target entities to be fetched.
     * @return A {@link EntityStore.Builder} containing the relevant entities.
     */
    @NonNull
    EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities);
}
