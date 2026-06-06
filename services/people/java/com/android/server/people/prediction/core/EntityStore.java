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
import android.annotation.Nullable;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.util.SparseArray;
import android.util.ArrayMap;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/** A collection of {@link EntityInternal} instances for processing or scoring. */
public final class EntityStore {

    @NonNull private final Stream<EntityInternal> mEntityStream;

    private EntityStore(@NonNull Stream<EntityInternal> entityStream) {
        mEntityStream = entityStream;
    }

    /**
     * Gets the stream of {@link EntityInternal} instances.
     */
    @NonNull
    public Stream<EntityInternal> getEntitiesStream() {
        return mEntityStream;
    }

    /** Builds instances of {@link EntityStore}. */
    public static final class Builder {
        @NonNull private final Map<EntityId, EntityInternal.Builder> mEntities = new ArrayMap<>();

        /**
         * Adds the specified entity or merges its features with an existing entity under the same
         * ID.
         */
        @NonNull
        public Builder addOrMergeEntity(@NonNull EntityInternal entity) {
            mEntities.compute(
                    entity.getCore().getId(),
                    (id, builder) -> {
                        EntityInternal.Builder b =
                                builder != null ? builder : new EntityInternal.Builder(id);
                        SparseArray<Feature> newFeatures = entity.getFeatures();
                        for (int i = 0; i < newFeatures.size(); i++) {
                            b.addOrMergeFeature(newFeatures.keyAt(i), newFeatures.valueAt(i));
                        }
                        return b;
                    });
            return this;
        }

        /** Gets the {@link EntityInternal.Builder} instance for the given {@link EntityId}. */
        @Nullable
        public EntityInternal.Builder getEntity(@NonNull EntityId id) {
            return mEntities.get(id);
        }

        /** Builds an {@link EntityStore} instance containing a stream over the added entities. */
        @NonNull
        public EntityStore build() {
            return new EntityStore(mEntities.values().stream().map(EntityInternal.Builder::build));
        }
    }
}
