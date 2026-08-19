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
import android.app.people.Entity;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.util.SparseArray;

import com.android.server.people.prediction.utils.ImmutableSparseArray;
import com.android.server.people.prediction.utils.Logcat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Represents an internal version of {@link Entity} to associate additional data for processing. */
public final class EntityInternal {
    private static final Logcat LOG = new Logcat(EntityInternal.class);

    private static final ImmutableSparseArray<Feature> EMPTY_FEATURES =
            new ImmutableSparseArray<>(new SparseArray<>());

    // The core entity builder that is used to build the {@link Entity}.
    @NonNull private final Entity.Builder mCore;
    // The map of features that are associated with the entity.
    @NonNull private final ImmutableSparseArray<Feature> mFeatures;

    private EntityInternal(@NonNull Entity.Builder core, @NonNull SparseArray<Feature> features) {
        mCore = core;
        mFeatures = features.size() == 0 ? EMPTY_FEATURES : new ImmutableSparseArray<>(features);
    }

    /** Gets the core entity builder that is used to build the {@link Entity}. */
    @NonNull
    public Entity.Builder getCore() {
        return mCore;
    }

    /**
     * Gets all features that are associated with the entity, mapping from int feature key to the
     * corresponding {@link Feature} instance.
     */
    @NonNull
    public ImmutableSparseArray<Feature> getFeatures() {
        return mFeatures;
    }

    /**
     * Gets the feature with the given key.
     *
     * @param key The key of the feature to get.
     * @return The feature with the given key, or null if the feature is not in the store.
     */
    @Nullable
    public Feature getFeature(int key) {
        return mFeatures.get(key);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof EntityInternal other) {
            return Objects.equals(mCore.getId(), other.mCore.getId());
        }
        return false;
    }

    @Override
    public int hashCode() {
        return mCore.getId().hashCode();
    }

    /** Builds instances of {@link EntityInternal}. */
    public static final class Builder {
        @NonNull private final Entity.Builder mCore;
        @NonNull private final SparseArray<FeatureCollector> mFeatures = new SparseArray<>();

        public Builder(@NonNull EntityId id) {
            mCore = new Entity.Builder(id);
        }

        /** Gets the core entity builder that is used to build the {@link Entity}. */
        @NonNull
        public Entity.Builder getCore() {
            return mCore;
        }

        /**
         * Adds or merges the given feature with an existing feature under the same key. If a
         * feature with the same key exists and has the same type, their value lists are
         * concatenated. Type mismatches are logged, and the existing feature is kept.
         */
        public Builder addOrMergeFeature(int key, @NonNull Feature feature) {
            mFeatures.compute(
                    key,
                    (__, existingFeatures) -> {
                        if (existingFeatures == null) {
                            List<Feature> features = new ArrayList<>();
                            features.add(feature);
                            return new FeatureCollector(feature.getKind(), features);
                        }
                        if (feature.getKind() != existingFeatures.kind()) {
                            LOG.atError()
                                    .sampled()
                                    .log(
                                            "Feature %d has kind %d but existing kind is %d",
                                            key, feature.getKind(), existingFeatures.kind());
                            return existingFeatures;
                        }
                        existingFeatures.features.add(feature);
                        return existingFeatures;
                    });
            return this;
        }

        @Nullable
        private static Feature mergeFeatures(
                @Feature.Kind int kind, @NonNull List<Feature> features) {
            if (features.isEmpty()) {
                return null;
            }
            if (features.size() == 1) {
                return features.getFirst();
            }
            return switch (kind) {
                case Feature.KIND_BOOLEAN ->
                        Feature.booleanFeature(mergeLists(features, Feature::getBooleanValues));
                case Feature.KIND_LONG ->
                        Feature.longFeature(mergeLists(features, Feature::getLongValues));
                case Feature.KIND_DOUBLE ->
                        Feature.doubleFeature(mergeLists(features, Feature::getDoubleValues));
                case Feature.KIND_STRING ->
                        Feature.stringFeature(mergeLists(features, Feature::getStringValues));
                case Feature.KIND_BYTES ->
                        Feature.bytesFeature(mergeLists(features, Feature::getBytesValues));
                default -> {
                    LOG.atError().sampled().log("Unknown feature kind: %d", kind);
                    yield null;
                }
            };
        }

        @NonNull
        private static <T> List<T> mergeLists(
                @NonNull List<Feature> features, @NonNull Function<Feature, List<T>> getValues) {
            List<List<T>> valuesList = new ArrayList<>(features.size());
            int totalSize = 0;
            for (Feature feature : features) {
                List<T> values = getValues.apply(feature);
                valuesList.add(values);
                totalSize += values.size();
            }
            List<T> merged = new ArrayList<>(totalSize);
            for (List<T> values : valuesList) {
                merged.addAll(values);
            }
            return merged;
        }

        /**
         * Builds and returns an {@link EntityInternal} instance containing the core entity data and
         * the added features.
         *
         * @return The {@link EntityInternal} instance containing the core entity data and the added
         *     features.
         */
        @NonNull
        public EntityInternal build() {
            SparseArray<Feature> mergedFeatures = new SparseArray<>(mFeatures.size());
            for (int i = 0; i < mFeatures.size(); i++) {
                FeatureCollector collector = mFeatures.valueAt(i);
                Feature mergedFeature = mergeFeatures(collector.kind, collector.features);
                if (mergedFeature != null) {
                    mergedFeatures.append(mFeatures.keyAt(i), mergedFeature);
                }
            }
            return new EntityInternal(mCore, mergedFeatures);
        }
    }

    private static record FeatureCollector(
            @Feature.Kind int kind, @NonNull List<Feature> features) {}
}
