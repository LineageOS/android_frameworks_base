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
import android.app.people.EntityId;
import android.app.people.Feature;
import android.util.ArrayMap;

import com.android.server.people.prediction.utils.ImmutableSparseArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** A collection of {@link EntityInternal} instances for processing or scoring. */
public final class EntityStore {
    @NonNull private final List<EntityInternal> mEntities;
    @NonNull private final List<Function<EntityInternal, EntityInternal>> mTransformers;

    private EntityStore(@NonNull List<EntityInternal> entities) {
        mEntities = Collections.unmodifiableList(entities);
        mTransformers = new ArrayList<>();
    }

    /** Gets the list of {@link EntityInternal} instances. */
    @NonNull
    public List<EntityInternal> getEntities() {
        return mEntities;
    }

    @NonNull
    public EntityStore transform(@NonNull Function<EntityInternal, EntityInternal> transformer) {
        mTransformers.add(transformer);
        return this;
    }

    @NonNull
    public EntityStore materialize() {
        if (mTransformers.isEmpty()) {
            return this;
        }
        List<EntityInternal> results = new ArrayList<>();
        for (EntityInternal entity : mEntities) {
            for (Function<EntityInternal, EntityInternal> transformer : mTransformers) {
                entity = transformer.apply(entity);
                if (entity == null) {
                    break;
                }
            }
            if (entity != null) {
                results.add(entity);
            }
        }
        return new EntityStore(results);
    }

    /** Builds instances of {@link EntityStore}. */
    public static final class Builder {
        @NonNull
        private final ArrayMap<EntityId, EntityInternal.Builder> mEntities = new ArrayMap<>();

        /**
         * Adds the specified entity or merges its features with an existing entity under the same
         * ID.
         */
        @NonNull
        public Builder addOrMergeEntity(@NonNull EntityInternal entity) {
            EntityInternal.Builder entityBuilder =
                    mEntities.compute(
                            entity.getCore().getId(),
                            (id, builder) ->
                                    builder != null ? builder : new EntityInternal.Builder(id));
            ImmutableSparseArray<Feature> newFeatures = entity.getFeatures();
            for (int i = 0; i < newFeatures.size(); i++) {
                entityBuilder.addOrMergeFeature(newFeatures.keyAt(i), newFeatures.valueAt(i));
            }
            return this;
        }

        /** Gets the {@link EntityInternal.Builder} instance for the given {@link EntityId}. */
        @Nullable
        public EntityInternal.Builder getEntity(@NonNull EntityId id) {
            return mEntities.get(id);
        }

        /** Builds an {@link EntityStore} containing the list of built {@link EntityInternal}. */
        @NonNull
        public EntityStore build() {
            List<EntityInternal> entities = new ArrayList<>(mEntities.size());
            for (int i = 0; i < mEntities.size(); i++) {
                entities.add(mEntities.valueAt(i).build());
            }
            return new EntityStore(entities);
        }
    }
}
