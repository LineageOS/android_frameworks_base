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
import android.app.people.Entity;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.util.Log;
import android.util.SparseArray;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Represents an internal version of {@link android.app.people.Entity} to associate additional data
 * for processing.
 */
public final class EntityInternal {
    private static final String TAG = "EntityInternal";
    private static final double TYPE_MISMATCH_LOG_SAMPLING_RATE = 0.01;

    // The core entity builder that is used to build the {@link android.app.people.Entity}.
    @NonNull private final Entity.Builder mCore;
    // The map of features that are associated with the entity.
    @NonNull private final SparseArray<Feature> mFeatures;

    private EntityInternal(@NonNull Entity.Builder core, @NonNull SparseArray<Feature> features) {
        mCore = core;
        mFeatures = features;
    }

    /**
     * Gets the core entity builder that is used to build the {@link android.app.people.Entity}.
     */
    @NonNull
    public Entity.Builder getCore() {
        return mCore;
    }

    /**
     * Gets the SparseArray of features that are associated with the entity. This map contains the
     * feature key and the corresponding {@link Feature} instance.
     */
    @NonNull
    public SparseArray<Feature> getFeatures() {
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
            return Objects.equals(mCore.getId(), other.mCore.getId())
                    && mFeatures.contentEquals(other.mFeatures);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mCore.getId(), mFeatures.contentHashCode());
    }

    /** Builds instances of {@link EntityInternal}. */
    public static final class Builder {
        @NonNull private Entity.Builder mCore;
        @NonNull private final SparseArray<Feature> mFeatures = new SparseArray<>();

        public Builder(@NonNull EntityId id) {
            mCore = new Entity.Builder(id);
        }

        /**
         * Gets the core entity builder that is used to build the {@link android.app.people.Entity}.
         */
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
            Feature existingFeature = mFeatures.get(key);
            if (existingFeature == null) {
                mFeatures.put(key, feature);
                return this;
            }

            if (existingFeature.getKind() != feature.getKind()) {
                if (ThreadLocalRandom.current().nextDouble() < TYPE_MISMATCH_LOG_SAMPLING_RATE) {
                    Log.e(
                            TAG,
                            "Type mismatch for feature "
                                    + key
                                    + ". Existing kind: "
                                    + existingFeature.getKind()
                                    + ", New kind: "
                                    + feature.getKind());
                }
                return this; // Keep existing feature on type mismatch.
            }

            mFeatures.put(key, mergeFeature(existingFeature.getKind(), existingFeature, feature));
            return this;
        }

        @NonNull
        private static Feature mergeFeature(
                @Feature.Kind int kind,
                @NonNull Feature existingFeature,
                @NonNull Feature feature) {
            return switch (kind) {
                case Feature.KIND_BOOLEAN -> Feature.booleanFeature(
                        mergeLists(existingFeature.getBooleanValues(), feature.getBooleanValues()));
                case Feature.KIND_LONG -> Feature.longFeature(
                        mergeLists(existingFeature.getLongValues(), feature.getLongValues()));
                case Feature.KIND_DOUBLE -> Feature.doubleFeature(
                        mergeLists(existingFeature.getDoubleValues(), feature.getDoubleValues()));
                case Feature.KIND_STRING -> Feature.stringFeature(
                        mergeLists(existingFeature.getStringValues(), feature.getStringValues()));
                case Feature.KIND_BYTES -> Feature.bytesFeature(
                        mergeLists(existingFeature.getBytesValues(), feature.getBytesValues()));
                default -> {
                    Log.e(TAG, "Unknown feature kind: " + kind);
                    yield existingFeature;
                }
            };
        }

        @NonNull
        private static <T> List<T> mergeLists(@NonNull List<T> list1, @NonNull List<T> list2) {
            List<T> merged = new ArrayList<>(list1.size() + list2.size());
            merged.addAll(list1);
            merged.addAll(list2);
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
            return new EntityInternal(mCore, mFeatures);
        }
    }
}
