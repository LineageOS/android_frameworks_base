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

package android.service.contentcapture.conversation;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Composite rule defining message turn clustering, ordering, and aggregation heuristics.
 *
 * <p>This rule guides the content capture service on how to group individual view nodes (like
 * message text, sender name, timestamp) into cohesive message turns, how to order them, and how to
 * perform deduplication.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class TurnClusteringRule implements Parcelable {

    /**
     * Content matching strategy for message deduplication across view updates.
     *
     * <p>Controls how strictly captured messages are compared to determine whether a message is
     * new, updated, or a duplicate when screen refreshes occur.
     */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"MATCH_"},
            value = {
                ContentCheckStrategy.MATCH_DEFAULT,
                ContentCheckStrategy.MATCH_EXACT,
                ContentCheckStrategy.MATCH_TEXT_AND_DIRECTION,
                ContentCheckStrategy.MATCH_TEXT_ONLY,
                ContentCheckStrategy.MATCH_TEXT_IGNORE_CONTAINER
            })
    public @interface ContentCheckStrategy {
        /**
         * Uses the default system matching policy.
         *
         * <p>Delegates deduplication policy selection to framework. For most apps, framework
         * automatically applies {@link #MATCH_TEXT_ONLY}.
         */
        int MATCH_DEFAULT = 0;

        /** Strict matching: compares message text, sender name, direction, and timestamp. */
        int MATCH_EXACT = 1;

        /** Directional matching: compares message text and sent/received direction. */
        int MATCH_TEXT_AND_DIRECTION = 2;

        /** Content-only matching: compares message text body only. */
        int MATCH_TEXT_ONLY = 3;

        /** Container-agnostic matching: compares body while ignoring node ID changes. */
        int MATCH_TEXT_IGNORE_CONTAINER = 4;
    }

    /**
     * Defines an aggregation strategy for grouping view nodes under a common ancestor container.
     *
     * <p>Specifies how sibling views (e.g., message text, timestamp, sender name) are grouped
     * together based on their structural relationship in the view hierarchy.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
    public static final class AggregationStrategy implements Parcelable {

        /** Creator for {@link AggregationStrategy}. */
        @NonNull
        public static final Parcelable.Creator<AggregationStrategy> CREATOR =
                new Parcelable.Creator<AggregationStrategy>() {
                    @Override
                    public AggregationStrategy createFromParcel(Parcel in) {
                        return new AggregationStrategy(in);
                    }

                    @Override
                    public AggregationStrategy[] newArray(int size) {
                        return new AggregationStrategy[size];
                    }
                };

        /**
         * Indicates that no aggregation strategy is applied.
         *
         * <p>This strategy constant serves as a sentinel value representing an unconfigured policy.
         * When set to this value, the processing engine skips grouping view nodes.
         */
        public static final int AGGREGATION_STRATEGY_NONE = 0;

        /**
         * Groups related view nodes under a common ancestor layout container using a Lowest Common
         * Ancestor (LCA) structural hierarchy lookup.
         *
         * <p>Starting from a primary message text node, framework traverses up view hierarchy tree
         * to discover common parent layout node. It then aggregates matching view nodes.
         */
        public static final int AGGREGATION_STRATEGY_SIMPLE_LOWEST_COMMON_ANCESTOR = 1;

        /**
         * Aggregates conversation session metadata from top-level screen header nodes when no
         * message bubbles exist on screen.
         *
         * <p>This strategy is utilized for "zero-state" screens (e.g. newly created chat threads).
         * Rather than requiring message text nodes, it extracts top-level header views from the
         * conversation toolbar to establish session identity and contact representation.
         */
        public static final int AGGREGATION_STRATEGY_ZERO_STATE = 2;

        /** Supported aggregation strategy types. */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"AGGREGATION_STRATEGY_"},
                value = {
                    AGGREGATION_STRATEGY_NONE,
                    AGGREGATION_STRATEGY_SIMPLE_LOWEST_COMMON_ANCESTOR,
                    AGGREGATION_STRATEGY_ZERO_STATE
                })
        public @interface AggregationStrategyType {}

        private final @AggregationStrategyType int mStrategy;
        private final int mSource;
        private final List<Integer> mAssociatedViewTypes;

        /**
         * Constructs a new {@link AggregationStrategy}.
         *
         * @param strategy The aggregation strategy type.
         * @param source The source view type classification that triggers this strategy.
         * @param keys The associated view type classifications to aggregate with the source.
         */
        public AggregationStrategy(
                @AggregationStrategyType int strategy, int source, @NonNull List<Integer> keys) {
            this.mStrategy = strategy;
            this.mSource = source;
            this.mAssociatedViewTypes = List.copyOf(requireNonNull(keys, "keys cannot be null"));
        }

        private AggregationStrategy(Parcel in) {
            this.mStrategy = in.readInt();
            this.mSource = in.readInt();
            List<Integer> keys = new ArrayList<>();
            in.readList(keys, Integer.class.getClassLoader(), Integer.class);
            this.mAssociatedViewTypes = List.copyOf(keys);
        }

        /**
         * Returns the aggregation strategy algorithm type identifier.
         *
         * @return The aggregation strategy type.
         */
        @AggregationStrategyType
        public int getStrategy() {
            return mStrategy;
        }

        /**
         * Returns the primary anchor source view classification type identifier.
         *
         * <p>The source view classification type serves as anchor seed node for aggregation. For
         * every captured view node matching this classification, framework initiates turn
         * aggregation to discover sibling key elements within layout.
         *
         * @return The anchor source {@link ViewRule.ViewType} identifier.
         */
        public int getSourceViewType() {
            return mSource;
        }

        /**
         * Returns the list of secondary key view classification types to aggregate.
         *
         * <p>Secondary key view classification types represent metadata surrounding message bubble.
         * For each key in this list, the framework searches layout container to discover closest
         * matching node and bundles it into {@code MessageTurn}.
         *
         * @return Immutable list of secondary key view classification identifiers.
         */
        @NonNull
        public List<Integer> getAssociatedViewTypes() {
            return mAssociatedViewTypes;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
         *
         * @return Describe the kinds of special objects.
         */
        @Override
        public int describeContents() {
            return 0;
        }

        /**
         * Flatten this object in to a Parcel.
         *
         * @param dest The Parcel in which the object should be written.
         * @param flags Additional flags about how the object should be written.
         */
        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mStrategy);
            dest.writeInt(mSource);
            dest.writeList(mAssociatedViewTypes);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AggregationStrategy other)) return false;
            return mStrategy == other.mStrategy
                    && mSource == other.mSource
                    && mAssociatedViewTypes.equals(other.mAssociatedViewTypes);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mStrategy, mSource, mAssociatedViewTypes);
        }

        /** Builder for {@link AggregationStrategy}. */
        @Hide
        public static final class Builder {
            private int mStrategy;
            private int mSource;
            private List<Integer> mAssociatedViewTypes = List.of();

            /**
             * Sets the aggregation strategy type.
             *
             * @param strategy The strategy type.
             * @return This builder instance.
             */
            @NonNull
            public Builder setStrategy(int strategy) {
                this.mStrategy = strategy;
                return this;
            }

            /**
             * Sets the source view type that anchors this aggregation.
             *
             * @param source The source view type.
             * @return This builder instance.
             */
            @NonNull
            public Builder setSourceViewType(int source) {
                this.mSource = source;
                return this;
            }

            /**
             * Sets the associated view types to be aggregated.
             *
             * @param keys The associated view types.
             * @return This builder instance.
             */
            @NonNull
            public Builder setAssociatedViewTypes(@NonNull List<Integer> keys) {
                this.mAssociatedViewTypes = List.copyOf(requireNonNull(keys));
                return this;
            }

            /**
             * Builds the {@link AggregationStrategy}.
             *
             * @return The built strategy.
             */
            @NonNull
            public AggregationStrategy build() {
                return new AggregationStrategy(mStrategy, mSource, mAssociatedViewTypes);
            }
        }
    }

    /** Creator for {@link TurnClusteringRule}. */
    @NonNull
    public static final Parcelable.Creator<TurnClusteringRule> CREATOR =
            new Parcelable.Creator<TurnClusteringRule>() {
                @Override
                public TurnClusteringRule createFromParcel(Parcel in) {
                    return new TurnClusteringRule(in);
                }

                @Override
                public TurnClusteringRule[] newArray(int size) {
                    return new TurnClusteringRule[size];
                }
            };

    /** Default threshold for initial burst message sorting logic (3). */
    public static final int DEFAULT_FEW_MESSAGES_THRESHOLD = 3;

    @NonNull private final List<AggregationStrategy> mAggregationStrategies;
    private final int mAncestorDepth;
    private final int mFewMessagesThreshold;
    private final boolean mStartsFromTop;
    private final boolean mApplyRtlAdjustments;
    private final boolean mSortingByLayoutIndexEnabled;
    @ContentCheckStrategy private final int mContentCheckStrategy;
    private final boolean mInputBoxStatusDetectionEnabled;
    private final boolean mNeedsRevision;
    private final boolean mZeroStateTitleOnly;

    private TurnClusteringRule(@NonNull Builder builder) {
        this.mAggregationStrategies = List.copyOf(builder.mAggregationStrategies);
        this.mAncestorDepth = builder.mAncestorDepth;
        this.mFewMessagesThreshold = builder.mFewMessagesThreshold;
        this.mStartsFromTop = builder.mStartsFromTop;
        this.mApplyRtlAdjustments = builder.mApplyRtlAdjustments;
        this.mSortingByLayoutIndexEnabled = builder.mSortingByLayoutIndexEnabled;
        this.mContentCheckStrategy = builder.mContentCheckStrategy;
        this.mInputBoxStatusDetectionEnabled = builder.mInputBoxStatusDetectionEnabled;
        this.mNeedsRevision = builder.mNeedsRevision;
        this.mZeroStateTitleOnly = builder.mZeroStateTitleOnly;
    }

    private TurnClusteringRule(Parcel in) {
        List<AggregationStrategy> strategies = in.createTypedArrayList(AggregationStrategy.CREATOR);
        this.mAggregationStrategies = strategies != null ? List.copyOf(strategies) : List.of();
        this.mAncestorDepth = in.readInt();
        this.mFewMessagesThreshold = in.readInt();
        this.mStartsFromTop = in.readBoolean();
        this.mApplyRtlAdjustments = in.readBoolean();
        this.mSortingByLayoutIndexEnabled = in.readBoolean();
        this.mContentCheckStrategy = in.readInt();
        this.mInputBoxStatusDetectionEnabled = in.readBoolean();
        this.mNeedsRevision = in.readBoolean();
        this.mZeroStateTitleOnly = in.readBoolean();
    }

    /**
     * Returns an unmodifiable list of aggregation strategies.
     *
     * @return List of {@link AggregationStrategy}s.
     */
    @NonNull
    public List<AggregationStrategy> getAggregationStrategies() {
        return mAggregationStrategies;
    }

    /**
     * Returns the maximum parent container hierarchy depth limit for message turn grouping.
     *
     * <p>The depth limit is relative to the primary anchor {@code sourceViewType} node (e.g. {@link
     * ViewRule.ViewType#VIEW_TYPE_SENT_MESSAGE_TEXT} or {@link
     * ViewRule.ViewType#VIEW_TYPE_RECEIVED_MESSAGE_TEXT}). The framework traverses upward from the
     * anchor node up to this maximum number of parent layout levels (e.g. 1 = immediate parent view
     * group, 2 = grandparent layout container) to discover the common ancestor boundary enclosing
     * associated secondary keys.
     *
     * @return Maximum parent container tree depth limit (e.g. 2).
     */
    public int getAncestorDepth() {
        return mAncestorDepth;
    }

    /**
     * Returns the node threshold count for initial burst message sorting.
     *
     * @return The threshold count.
     */
    /**
     * Returns the node threshold count for initial burst message sorting.
     *
     * @return The threshold count.
     */
    public int getInitialBurstMessageThreshold() {
        return mFewMessagesThreshold;
    }

    /**
     * Returns whether messages render top-to-bottom on screen.
     *
     * @return {@code true} if messages render top-to-bottom, {@code false} otherwise.
     */
    public boolean isTopToBottomOrder() {
        return mStartsFromTop;
    }

    /**
     * Returns whether horizontal alignment adjustments are applied for RTL locales.
     *
     * @return {@code true} if RTL adjustments are applied, {@code false} otherwise.
     */
    public boolean isApplyRtlAdjustments() {
        return mApplyRtlAdjustments;
    }

    /**
     * Returns whether sibling nodes are ordered by layout index rather than spatial coordinates.
     *
     * @return {@code true} if sorting by layout index is enabled, {@code false} otherwise.
     */
    public boolean isSortingByLayoutIndexEnabled() {
        return mSortingByLayoutIndexEnabled;
    }

    /**
     * Returns the content check strategy identifier.
     *
     * @return The content check strategy.
     */
    @ContentCheckStrategy
    public int getContentCheckStrategy() {
        return mContentCheckStrategy;
    }

    /**
     * Returns whether input box typing presence detection is active.
     *
     * @return {@code true} if input box status detection is enabled, {@code false} otherwise.
     */
    public boolean isInputBoxStatusDetectionEnabled() {
        return mInputBoxStatusDetectionEnabled;
    }

    /**
     * Returns whether turn alignment revision is active.
     *
     * @return {@code true} if revision is enabled, {@code false} otherwise.
     */
    public boolean isTurnAlignmentRevisionEnabled() {
        return mNeedsRevision;
    }

    /**
     * Returns whether zero-state title header processing is active.
     *
     * @return {@code true} if zero-state title header only processing is active, {@code false}
     *     otherwise.
     */
    public boolean isZeroStateTitleHeaderOnly() {
        return mZeroStateTitleOnly;
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's marshalled
     * representation.
     *
     * @return Describe the kinds of special objects.
     */
    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedList(mAggregationStrategies);
        dest.writeInt(mAncestorDepth);
        dest.writeInt(mFewMessagesThreshold);
        dest.writeBoolean(mStartsFromTop);
        dest.writeBoolean(mApplyRtlAdjustments);
        dest.writeBoolean(mSortingByLayoutIndexEnabled);
        dest.writeInt(mContentCheckStrategy);
        dest.writeBoolean(mInputBoxStatusDetectionEnabled);
        dest.writeBoolean(mNeedsRevision);
        dest.writeBoolean(mZeroStateTitleOnly);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TurnClusteringRule other)) return false;
        return mAncestorDepth == other.mAncestorDepth
                && mFewMessagesThreshold == other.mFewMessagesThreshold
                && mStartsFromTop == other.mStartsFromTop
                && mApplyRtlAdjustments == other.mApplyRtlAdjustments
                && mSortingByLayoutIndexEnabled == other.mSortingByLayoutIndexEnabled
                && mContentCheckStrategy == other.mContentCheckStrategy
                && mInputBoxStatusDetectionEnabled == other.mInputBoxStatusDetectionEnabled
                && mNeedsRevision == other.mNeedsRevision
                && mZeroStateTitleOnly == other.mZeroStateTitleOnly
                && mAggregationStrategies.equals(other.mAggregationStrategies);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mAggregationStrategies,
                mAncestorDepth,
                mFewMessagesThreshold,
                mStartsFromTop,
                mApplyRtlAdjustments,
                mSortingByLayoutIndexEnabled,
                mContentCheckStrategy,
                mInputBoxStatusDetectionEnabled,
                mNeedsRevision,
                mZeroStateTitleOnly);
    }

    /** Builder for {@link TurnClusteringRule}. */
    @Hide
    public static final class Builder {
        @NonNull private List<AggregationStrategy> mAggregationStrategies = List.of();
        private int mAncestorDepth;
        private int mFewMessagesThreshold = DEFAULT_FEW_MESSAGES_THRESHOLD;
        private boolean mStartsFromTop;
        private boolean mApplyRtlAdjustments;
        private boolean mSortingByLayoutIndexEnabled;
        @ContentCheckStrategy private int mContentCheckStrategy;
        private boolean mInputBoxStatusDetectionEnabled;
        private boolean mNeedsRevision;
        private boolean mZeroStateTitleOnly;

        /** Constructs a new {@link Builder} with default values. */
        public Builder() {}

        /**
         * Constructs a new {@link Builder} copying from an existing rule.
         *
         * @param copy The rule to copy.
         */
        public Builder(@NonNull TurnClusteringRule copy) {
            Objects.requireNonNull(copy);
            this.mAggregationStrategies = copy.mAggregationStrategies;
            this.mAncestorDepth = copy.mAncestorDepth;
            this.mFewMessagesThreshold = copy.mFewMessagesThreshold;
            this.mStartsFromTop = copy.mStartsFromTop;
            this.mApplyRtlAdjustments = copy.mApplyRtlAdjustments;
            this.mSortingByLayoutIndexEnabled = copy.mSortingByLayoutIndexEnabled;
            this.mContentCheckStrategy = copy.mContentCheckStrategy;
            this.mInputBoxStatusDetectionEnabled = copy.mInputBoxStatusDetectionEnabled;
            this.mNeedsRevision = copy.mNeedsRevision;
            this.mZeroStateTitleOnly = copy.mZeroStateTitleOnly;
        }

        /**
         * Sets the aggregation strategies.
         *
         * @param strategies List of aggregation strategies.
         * @return This builder instance.
         */
        @NonNull
        public Builder setAggregationStrategies(@NonNull List<AggregationStrategy> strategies) {
            this.mAggregationStrategies = List.copyOf(strategies);
            return this;
        }

        /**
         * Sets the ancestor depth.
         *
         * @param depth Depth level.
         * @return This builder instance.
         */
        @NonNull
        public Builder setAncestorDepth(int depth) {
            this.mAncestorDepth = depth;
            return this;
        }

        /**
         * Sets the initial burst message threshold.
         *
         * @param threshold Threshold count.
         * @return This builder instance.
         */
        @NonNull
        public Builder setInitialBurstMessageThreshold(int threshold) {
            this.mFewMessagesThreshold = threshold;
            return this;
        }

        /**
         * Sets whether top-to-bottom order is enforced.
         *
         * @param topToBottomOrder {@code true} if top-to-bottom order is enforced.
         * @return This builder instance.
         */
        @NonNull
        public Builder setTopToBottomOrder(boolean topToBottomOrder) {
            this.mStartsFromTop = topToBottomOrder;
            return this;
        }

        /**
         * Sets whether RTL adjustments are applied.
         *
         * @param applyRtl {@code true} if RTL adjustments are applied.
         * @return This builder instance.
         */
        @NonNull
        public Builder setApplyRtlAdjustments(boolean applyRtl) {
            this.mApplyRtlAdjustments = applyRtl;
            return this;
        }

        /**
         * Sets whether sorting by layout index is enabled.
         *
         * @param enabled {@code true} if enabled.
         * @return This builder instance.
         */
        @NonNull
        public Builder setSortingByLayoutIndexEnabled(boolean enabled) {
            this.mSortingByLayoutIndexEnabled = enabled;
            return this;
        }

        /**
         * Sets the content check strategy.
         *
         * @param strategy Strategy constant.
         * @return This builder instance.
         */
        @NonNull
        public Builder setContentCheckStrategy(@ContentCheckStrategy int strategy) {
            this.mContentCheckStrategy = strategy;
            return this;
        }

        /**
         * Sets whether input box status detection is enabled.
         *
         * @param enabled {@code true} if enabled.
         * @return This builder instance.
         */
        @NonNull
        public Builder setInputBoxStatusDetectionEnabled(boolean enabled) {
            this.mInputBoxStatusDetectionEnabled = enabled;
            return this;
        }

        /**
         * Sets whether turn alignment revision is enabled.
         *
         * @param enabled {@code true} if enabled.
         * @return This builder instance.
         */
        @NonNull
        public Builder setTurnAlignmentRevisionEnabled(boolean enabled) {
            this.mNeedsRevision = enabled;
            return this;
        }

        /**
         * Sets whether zero state title header only mode is enabled.
         *
         * @param zeroStateTitleHeaderOnly {@code true} if enabled.
         * @return This builder instance.
         */
        @NonNull
        public Builder setZeroStateTitleHeaderOnly(boolean zeroStateTitleHeaderOnly) {
            this.mZeroStateTitleOnly = zeroStateTitleHeaderOnly;
            return this;
        }

        /**
         * Builds and returns a new {@link TurnClusteringRule}.
         *
         * @return A new {@link TurnClusteringRule}.
         */
        @NonNull
        public TurnClusteringRule build() {
            return new TurnClusteringRule(this);
        }
    }
}
