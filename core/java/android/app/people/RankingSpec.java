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

package android.app.people;

import static com.android.internal.util.Preconditions.checkNotNull;
import static com.android.internal.util.Preconditions.checkStringNotEmpty;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.ArrayMap;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Configures how a ranked list of {@link Entity} should be computed, including filters for
 * determining the eligible {@link Entity}s and scorers for calculating their scores, etc.
 *
 * <p>Note that only up to 2048 {@link FeatureSpec}s are supported per {@link RankingSpec}.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class RankingSpec implements Parcelable {
    @Nullable private final String mPredefinedSpecName;
    @NonNull private final Map<Integer, FeatureSpec> mFeatures;
    @NonNull private final List<HeuristicInferrer> mHeuristicInferrers;
    @NonNull private final Map<String, Expression> mEntityLabelers;

    private RankingSpec(@NonNull Builder builder) {
        mPredefinedSpecName =
                TextUtils.isEmpty(builder.mPredefinedSpecName) ? null : builder.mPredefinedSpecName;
        mFeatures =
                mPredefinedSpecName != null
                        ? Collections.emptyMap()
                        : Collections.unmodifiableMap(
                                checkNotNull(builder.mFeatures, "features cannot be null"));
        mHeuristicInferrers =
                mPredefinedSpecName != null
                        ? Collections.emptyList()
                        : Collections.unmodifiableList(
                                checkNotNull(
                                        builder.mHeuristicInferrers,
                                        "heuristicInferrers cannot be null"));
        mEntityLabelers =
                mPredefinedSpecName != null
                        ? Collections.emptyMap()
                        : Collections.unmodifiableMap(
                                checkNotNull(builder.mEntityLabelers, "labelers cannot be null"));
    }

    private RankingSpec(@NonNull Parcel in) {
        String predefinedSpecName = in.readString8();
        mPredefinedSpecName = TextUtils.isEmpty(predefinedSpecName) ? null : predefinedSpecName;
        mFeatures =
                mPredefinedSpecName != null
                        ? Collections.emptyMap()
                        : ParcelUtils.readIntMap(in, /* depth= */ 0, FeatureSpec::new);
        mHeuristicInferrers =
                mPredefinedSpecName != null
                        ? Collections.emptyList()
                        : ParcelUtils.readTypedList(in, /* depth= */ 0, HeuristicInferrer::new);
        mEntityLabelers =
                mPredefinedSpecName != null
                        ? Collections.emptyMap()
                        : ParcelUtils.readStringMap(in, /* depth= */ 0, Expression::new);
    }

    /** Returns the name of the predefined {@link RankingSpec}, or null if not specified. */
    @Nullable
    public String getPredefinedSpecName() {
        return mPredefinedSpecName;
    }

    /** Returns the specifications of the features to be used in the {@link HeuristicInferrer}s. */
    @NonNull
    public Map<Integer, FeatureSpec> getFeatures() {
        return mFeatures;
    }

    /**
     * Returns the {@link HeuristicInferrer}s to be applied at inference time. The {@link
     * HeuristicInferrer}s are applied in the order as they appear in the list.
     */
    @NonNull
    public List<HeuristicInferrer> getHeuristicInferrers() {
        return mHeuristicInferrers;
    }

    /**
     * Returns a map from label names to labelers to be applied at inference time. A labeler is
     * represented as an {@link Expression} that evaluates to a boolean value. Given an {@link
     * Entity}, if the labeler evaluates to true, the label name will be added to the entity
     * (accessible via {@link Entity#getLabels()}).
     */
    @NonNull
    public Map<String, Expression> getEntityLabelers() {
        return mEntityLabelers;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof RankingSpec other) {
            return Objects.equals(mPredefinedSpecName, other.mPredefinedSpecName)
                    && Objects.equals(mFeatures, other.mFeatures)
                    && Objects.equals(mHeuristicInferrers, other.mHeuristicInferrers)
                    && Objects.equals(mEntityLabelers, other.mEntityLabelers);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPredefinedSpecName, mFeatures, mHeuristicInferrers, mEntityLabelers);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mPredefinedSpecName);
        if (TextUtils.isEmpty(mPredefinedSpecName)) {
            ParcelUtils.writeIntMap(mFeatures, dest, flags);
            dest.writeTypedList(mHeuristicInferrers, flags);
            ParcelUtils.writeStringMap(mEntityLabelers, dest, flags);
        }
    }

    @NonNull
    public static final Parcelable.Creator<RankingSpec> CREATOR =
            new Parcelable.Creator<RankingSpec>() {
                @Override
                public RankingSpec createFromParcel(@NonNull Parcel in) {
                    return new RankingSpec(in);
                }

                @Override
                public RankingSpec[] newArray(int size) {
                    return new RankingSpec[size];
                }
            };

    /** Builder for {@link RankingSpec}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
    public static final class Builder {
        @Nullable private String mPredefinedSpecName = null;
        @NonNull private Map<Integer, FeatureSpec> mFeatures = Collections.emptyMap();
        @NonNull private final ArrayList<HeuristicInferrer> mHeuristicInferrers = new ArrayList<>();
        @NonNull private final Map<String, Expression> mEntityLabelers = new ArrayMap<>();

        /**
         * Sets the name of a predefined {@link RankingSpec}. If set, the other fields will be
         * ignored.
         *
         * @param predefinedSpecName The name of a predefined {@link RankingSpec}.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder setPredefinedSpecName(@Nullable String predefinedSpecName) {
            mPredefinedSpecName = predefinedSpecName;
            return this;
        }

        /**
         * Sets the specifications of the features to be used in the {@link HeuristicInferrer}s.
         *
         * @param features The specifications of the features to be used in the {@link
         *     HeuristicInferrer}s.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder setFeatures(@NonNull Map<Integer, FeatureSpec> features) {
            mFeatures = features;
            return this;
        }

        /**
         * Adds a {@link HeuristicInferrer} to be applied at inference time.
         *
         * @param heuristicInferrers The {@link HeuristicInferrer}s to add.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder addHeuristicInferrers(@NonNull HeuristicInferrer... heuristicInferrers) {
            for (HeuristicInferrer inferrer : heuristicInferrers) {
                mHeuristicInferrers.add(checkNotNull(inferrer, "Cannot add null inferrer"));
            }
            return this;
        }

        /**
         * Adds an {@link Expression} to be used for attaching a label to an {@link Entity}. The
         * expression must evaluate to a boolean value.
         *
         * @param labelerName The name of the label that may be attached to an {@link Entity}.
         * @param expression The {@link Expression} to be evaluated on an {@link Entity} to
         *     determine if the label should be attached to it.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder addEntityLabeler(
                @NonNull String labelerName, @NonNull Expression expression) {
            mEntityLabelers.put(
                    checkStringNotEmpty(labelerName, "Label name cannot be empty"),
                    checkNotNull(expression, "Cannot add null labeler expression"));
            return this;
        }

        /** Builds a {@link RankingSpec}. */
        @NonNull
        public RankingSpec build() {
            return new RankingSpec(this);
        }
    }
}
