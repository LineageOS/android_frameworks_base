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

package android.service.contentcapture;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.NodeExtraMetadataSpec;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.view.contentcapture.flags.Flags;

import java.util.List;
import java.util.Objects;

/**
 * An immutable set of rules and configurations for a specific package, potentially version-scoped
 * used specifically for content capture related data processing of conversations/chats only.
 *
 * <p>The framework uses this class to define the overarching set of rules for a single app
 * (identified by its package name and version bounds). When a view hierarchy is captured from this
 * app, the system evaluates the {@link #getActivityMappingStrategies()} to find matching
 * activities, and then applies the associated {@link ViewRule}s and {@link AggregationStrategy}s to
 * identify and group semantic nodes (e.g., conversation messages, senders, timestamps).
 *
 * <p>Instances of this class are created using the {@link Builder}.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class ConversationRule extends ContentCaptureProcessingRule {

    /** Creator for {@link ConversationRule}. */
    @NonNull
    public static final Creator<ConversationRule> CREATOR =
            new Creator<ConversationRule>() {
                @Nullable
                @Override
                public ConversationRule createFromParcel(Parcel in) {
                    return new ConversationRule(in);
                }

                @Override
                public ConversationRule[] newArray(int size) {
                    return new ConversationRule[size];
                }
            };

    /** Version code unset constant. */
    public static final long VERSION_CODE_UNSET = -1L;

    /** Default threshold for "few messages" logic. */
    public static final int DEFAULT_FEW_MESSAGES_THRESHOLD = 3;

    private final @NonNull AppScope mAppScope;
    private final @NonNull ScreenRule mScreenRule;
    private final @NonNull TextRule mTextRule;
    private final @NonNull TurnClusteringRule mTurnClusteringRule;
    private final @NonNull NodeExtraMetadataSpec mNodeExtraMetadataSpec;

    /**
     * Constructs a ConversationRule instance from a Builder.
     *
     * @param builder The builder instance to construct from.
     */
    private ConversationRule(@NonNull Builder builder) {
        super(ContentCaptureProcessingRule.TYPE_CONVERSATION_RULE);
        this.mAppScope = Objects.requireNonNull(builder.buildAppScope(), "appScope cannot be null");
        this.mScreenRule =
                Objects.requireNonNull(builder.buildScreenRule(), "screenRule cannot be null");
        this.mTextRule = Objects.requireNonNull(builder.buildTextRule(), "textRule cannot be null");
        this.mTurnClusteringRule =
                Objects.requireNonNull(
                        builder.buildTurnClusteringRule(), "turnClusteringRule cannot be null");
        this.mNodeExtraMetadataSpec =
                Objects.requireNonNull(
                        builder.buildNodeExtraMetadataSpec(),
                        "nodeExtraMetadataSpec cannot be null");
    }

    ConversationRule(@NonNull Parcel in) {
        super(ContentCaptureProcessingRule.TYPE_CONVERSATION_RULE);
        this.mAppScope = Objects.requireNonNull(in.readTypedObject(AppScope.CREATOR));
        this.mScreenRule = Objects.requireNonNull(in.readTypedObject(ScreenRule.CREATOR));
        this.mTextRule = Objects.requireNonNull(in.readTypedObject(TextRule.CREATOR));
        this.mTurnClusteringRule =
                Objects.requireNonNull(in.readTypedObject(TurnClusteringRule.CREATOR));
        this.mNodeExtraMetadataSpec =
                Objects.requireNonNull(in.readTypedObject(NodeExtraMetadataSpec.CREATOR));
    }

    /**
     * Gets the composite {@link AppScope} defining package identity and version bounds.
     *
     * @return The app scope.
     */
    @NonNull
    public AppScope getAppScope() {
        return mAppScope;
    }

    /**
     * Gets the composite {@link ScreenRule} defining screen activity rules.
     *
     * @return The screen rules.
     */
    @NonNull
    public ScreenRule getScreenRule() {
        return mScreenRule;
    }

    /**
     * Gets the composite {@link TextRule} defining text extraction and inference.
     *
     * @return The text rules.
     */
    @NonNull
    public TextRule getTextRule() {
        return mTextRule;
    }

    /**
     * Gets the composite {@link TurnClusteringRule} defining turn aggregation and clustering rules.
     *
     * @return The turn clustering rules.
     */
    @NonNull
    public TurnClusteringRule getTurnClusteringRule() {
        return mTurnClusteringRule;
    }

    /**
     * Gets the composite {@link NodeExtraMetadataSpec} defining node matching specs.
     *
     * @return The node extra metadata spec.
     */
    @NonNull
    public NodeExtraMetadataSpec getNodeExtraMetadataSpec() {
        return mNodeExtraMetadataSpec;
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's marshalled
     * representation.
     *
     * @return Describe the kinds of special objects.
     */
    @Override
    public int describeContents() {
        return super.describeContents();
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Hide
    @Override
    protected void writeToParcelImpl(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mAppScope, flags);
        dest.writeTypedObject(mScreenRule, flags);
        dest.writeTypedObject(mTextRule, flags);
        dest.writeTypedObject(mTurnClusteringRule, flags);
        dest.writeTypedObject(mNodeExtraMetadataSpec, flags);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!super.equals(o)) {
            return false;
        }
        if (!(o instanceof ConversationRule other)) {
            return false;
        }
        return mAppScope.equals(other.mAppScope)
                && mScreenRule.equals(other.mScreenRule)
                && mTextRule.equals(other.mTextRule)
                && mTurnClusteringRule.equals(other.mTurnClusteringRule)
                && mNodeExtraMetadataSpec.equals(other.mNodeExtraMetadataSpec);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                super.hashCode(),
                mAppScope,
                mScreenRule,
                mTextRule,
                mTurnClusteringRule,
                mNodeExtraMetadataSpec);
    }

    /** Builder for {@link ConversationRule}. */
    @Hide
    public static final class Builder {
        @Nullable private AppScope mAppScope;
        @Nullable private ScreenRule mScreenRule;
        @Nullable private TextRule mTextRule;
        @Nullable private TurnClusteringRule mTurnClusteringRule;
        @Nullable private NodeExtraMetadataSpec mNodeExtraMetadataSpec;

        /** Constructs a new {@link Builder} with default values. */
        public Builder() {}

        /**
         * Constructs a new {@link Builder} pre-populated with an existing rule.
         *
         * @param existingRule The existing {@link ConversationRule} to copy parameters from.
         */
        public Builder(@NonNull ConversationRule existingRule) {
            Objects.requireNonNull(existingRule, "existingRule cannot be null");
            setAppScope(existingRule.getAppScope());
            setScreenRule(existingRule.getScreenRule());
            setTextRule(existingRule.getTextRule());
            setTurnClusteringRule(existingRule.getTurnClusteringRule());
            setNodeExtraMetadataSpec(existingRule.getNodeExtraMetadataSpec());
        }

        /**
         * Sets the composite {@link AppScope} defining package identity and version bounds.
         *
         * @param appScope The app scope rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setAppScope(@NonNull AppScope appScope) {
            this.mAppScope = Objects.requireNonNull(appScope, "appScope cannot be null");
            return this;
        }

        /**
         * Sets the composite {@link ScreenRule} defining screen activity rules.
         *
         * @param screenRule The screen rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setScreenRule(@NonNull ScreenRule screenRule) {
            this.mScreenRule = Objects.requireNonNull(screenRule, "screenRule cannot be null");
            return this;
        }

        /**
         * Sets the composite {@link TextRule} defining text inference and extraction rules.
         *
         * @param textRule The text rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setTextRule(@NonNull TextRule textRule) {
            this.mTextRule = Objects.requireNonNull(textRule, "textRule cannot be null");
            return this;
        }

        /**
         * Sets the composite {@link TurnClusteringRule} defining clustering rules.
         *
         * @param clusteringRule The turn clustering rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setTurnClusteringRule(@NonNull TurnClusteringRule clusteringRule) {
            this.mTurnClusteringRule =
                    Objects.requireNonNull(clusteringRule, "clusteringRule cannot be null");
            return this;
        }

        /**
         * Sets the composite {@link NodeExtraMetadataSpec} defining node matching specs.
         *
         * @param spec The node extra metadata spec.
         * @return This builder instance.
         */
        @NonNull
        public Builder setNodeExtraMetadataSpec(@NonNull NodeExtraMetadataSpec spec) {
            this.mNodeExtraMetadataSpec = Objects.requireNonNull(spec, "spec cannot be null");
            return this;
        }

        AppScope buildAppScope() {
            if (mAppScope != null) return mAppScope;
            return new AppScope("");
        }

        ScreenRule buildScreenRule() {
            if (mScreenRule != null) return mScreenRule;
            return new ScreenRule(List.of());
        }

        TextRule buildTextRule() {
            if (mTextRule != null) return mTextRule;
            return new TextRule.Builder().build();
        }

        TurnClusteringRule buildTurnClusteringRule() {
            if (mTurnClusteringRule != null) return mTurnClusteringRule;
            return new TurnClusteringRule.Builder().build();
        }

        NodeExtraMetadataSpec buildNodeExtraMetadataSpec() {
            if (mNodeExtraMetadataSpec != null) return mNodeExtraMetadataSpec;
            return new NodeExtraMetadataSpec.Builder().build();
        }

        /**
         * Builds and returns a new {@link ConversationRule} instance.
         *
         * @return A new {@link ConversationRule}.
         */
        @NonNull
        public ConversationRule build() {
            return new ConversationRule(this);
        }
    }
}
