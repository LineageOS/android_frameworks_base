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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Objects;

/** The condition and action logic unit for DLP. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionRule implements Parcelable {
    // LINT.IfChange

    private final String mRuleId;
    private final @Nullable SourceMatcher mSourceMatcher;
    private final @Nullable DestinationMatcher mDestinationMatcher;
    private final @Nullable TransferActionMatcher mTransferActionMatcher;
    private final EnforcementAction mEnforcement;

    private DataLeakPreventionRule(Builder builder) {
        mRuleId = builder.mRuleId;
        mSourceMatcher = builder.mSourceMatcher;
        mDestinationMatcher = builder.mDestinationMatcher;
        mTransferActionMatcher = builder.mTransferActionMatcher;
        mEnforcement = builder.mEnforcementAction;
        validateRedactActionApplicability();
    }

    private DataLeakPreventionRule(Parcel in) {
        mRuleId = Objects.requireNonNull(in.readString8(), "ruleId cannot be null");
        if (mRuleId.isEmpty()) {
            throw new IllegalArgumentException("ruleId cannot be empty");
        }
        mSourceMatcher =
                in.readParcelable(SourceMatcher.class.getClassLoader(), SourceMatcher.class);
        mDestinationMatcher =
                in.readParcelable(
                        DestinationMatcher.class.getClassLoader(), DestinationMatcher.class);
        mTransferActionMatcher = in.readTypedObject(TransferActionMatcher.CREATOR);
        mEnforcement =
                Objects.requireNonNull(
                        in.readTypedObject(EnforcementAction.CREATOR),
                        "enforcementAction cannot be null");
        validateRedactActionApplicability();
    }

    private void validateRedactActionApplicability() {
        if (mEnforcement.getVerdict() == EnforcementAction.VERDICT_REDACTED) {
            if (mTransferActionMatcher == null
                    || mTransferActionMatcher.getTransferActions().isEmpty()) {
                throw new IllegalArgumentException(
                        "VERDICT_REDACTED is only applicable to ACTION_TYPE_SCREEN_CAPTURE");
            }
            for (TransferAction action : mTransferActionMatcher.getTransferActions()) {
                if (action.getActionType() != TransferAction.ACTION_TYPE_SCREEN_CAPTURE) {
                    throw new IllegalArgumentException(
                            "VERDICT_REDACTED is only applicable to ACTION_TYPE_SCREEN_CAPTURE");
                }
            }
        }
    }

    /**
     * Returns the rule ID.
     *
     * @return the rule ID
     */
    @NonNull
    public String getRuleId() {
        return mRuleId;
    }

    /**
     * Returns the source matcher, or null if any source matcher is allowed.
     *
     * @return the source matcher, or null if any source matcher is allowed.
     */
    @Nullable
    public SourceMatcher getSourceMatcher() {
        return mSourceMatcher;
    }

    /**
     * Returns the destination matcher, or null if any destination matcher is allowed.
     *
     * @return the destination matcher, or null if any destination matcher is allowed.
     */
    @Nullable
    public DestinationMatcher getDestinationMatcher() {
        return mDestinationMatcher;
    }

    /**
     * Returns the transfer action matcher, or null if any transfer action matcher is allowed.
     *
     * @return the transfer action matcher, or null if any transfer action matcher is allowed.
     */
    @Nullable
    public TransferActionMatcher getTransferActionMatcher() {
        return mTransferActionMatcher;
    }

    /**
     * Returns the enforcement action.
     *
     * @return the enforcement action
     */
    @NonNull
    public EnforcementAction getEnforcementAction() {
        return mEnforcement;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionRule that = (DataLeakPreventionRule) o;
        return Objects.equals(mRuleId, that.mRuleId)
                && Objects.equals(mSourceMatcher, that.mSourceMatcher)
                && Objects.equals(mDestinationMatcher, that.mDestinationMatcher)
                && Objects.equals(mTransferActionMatcher, that.mTransferActionMatcher)
                && Objects.equals(mEnforcement, that.mEnforcement);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mRuleId, mSourceMatcher, mDestinationMatcher, mTransferActionMatcher, mEnforcement);
    }

    @Override
    public String toString() {
        return "DataLeakPreventionRule {mRuleId="
                + mRuleId
                + ", mSourceMatcher="
                + mSourceMatcher
                + ", mDestinationMatcher="
                + mDestinationMatcher
                + ", mTransferActionMatcher="
                + mTransferActionMatcher
                + ", mEnforcement="
                + mEnforcement
                + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mRuleId);
        if (mSourceMatcher == null) {
            dest.writeParcelable(null, flags);
        } else if (mSourceMatcher instanceof AppSourceMatcher appSourceMatcher) {
            dest.writeParcelable(appSourceMatcher, flags);
        } else {
            throw new IllegalArgumentException(
                    "Unsupported SourceMatcher type: " + mSourceMatcher.getClass());
        }

        if (mDestinationMatcher == null) {
            dest.writeParcelable(null, flags);
        } else if (mDestinationMatcher instanceof AppDestinationMatcher appDestinationMatcher) {
            dest.writeParcelable(appDestinationMatcher, flags);
        } else if (mDestinationMatcher
                instanceof StorageDestinationMatcher storageDestinationMatcher) {
            dest.writeParcelable(storageDestinationMatcher, flags);
        } else {
            throw new IllegalArgumentException(
                    "Unsupported DestinationMatcher type: " + mDestinationMatcher.getClass());
        }

        dest.writeTypedObject(mTransferActionMatcher, flags);
        dest.writeTypedObject(mEnforcement, flags);
    }

    /**
     * Resolves the most restrictive rule between two rules.
     *
     * <p>The most restrictive rule is selected based on their restrictiveness scores: BLOCK >
     * REDACT > ALLOW. Within the same verdict, a rule with reporting enabled is considered more
     * restrictive. On a tie, {@code firstRule} is preferred.
     *
     * @param firstRule the first rule to compare
     * @param secondRule the second rule to compare
     * @return the most restrictive rule, or {@code null} if both are null
     */
    @Hide
    @Nullable
    public static DataLeakPreventionRule resolveMostRestrictive(
            @Nullable DataLeakPreventionRule firstRule,
            @Nullable DataLeakPreventionRule secondRule) {
        if (secondRule == null) {
            return firstRule;
        }
        if (firstRule == null) {
            return secondRule;
        }
        return secondRule.getEnforcementAction().getRestrictivenessScore()
                        > firstRule.getEnforcementAction().getRestrictivenessScore()
                ? secondRule
                : firstRule;
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<DataLeakPreventionRule> CREATOR =
            new Parcelable.Creator<DataLeakPreventionRule>() {
                @Override
                public DataLeakPreventionRule createFromParcel(Parcel in) {
                    return new DataLeakPreventionRule(in);
                }

                @Override
                public DataLeakPreventionRule[] newArray(int size) {
                    return new DataLeakPreventionRule[size];
                }
            };

    /** Builder for {@link DataLeakPreventionRule}. */
    @FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public static final class Builder {
        private final String mRuleId;
        private final EnforcementAction mEnforcementAction;
        private SourceMatcher mSourceMatcher;
        private DestinationMatcher mDestinationMatcher;
        private TransferActionMatcher mTransferActionMatcher;

        /**
         * Creates a new Builder.
         *
         * @param ruleId a unique identifier for the rule.
         * @param enforcementAction the action to take when the conditions match.
         */
        public Builder(@NonNull String ruleId, @NonNull EnforcementAction enforcementAction) {
            mRuleId = Objects.requireNonNull(ruleId, "ruleId cannot be null");
            if (ruleId.isEmpty()) {
                throw new IllegalArgumentException("ruleId cannot be empty");
            }
            mEnforcementAction =
                    Objects.requireNonNull(enforcementAction, "enforcementAction cannot be null");
        }

        /**
         * Sets the source matcher.
         *
         * @param sourceMatcher criteria for the source of the data, or null if any source matcher
         *     is allowed.
         * @return this builder.
         */
        @NonNull
        public Builder setSourceMatcher(@Nullable SourceMatcher sourceMatcher) {
            if (sourceMatcher != null && !(sourceMatcher instanceof AppSourceMatcher)) {
                throw new IllegalArgumentException(
                        "sourceMatcher must be an instance of AppSourceMatcher");
            }
            mSourceMatcher = sourceMatcher;
            return this;
        }

        /**
         * Sets the destination matcher.
         *
         * @param destinationMatcher criteria for the destination of the data, or null if any
         *     destination matcher is allowed.
         * @return this builder.
         */
        @NonNull
        public Builder setDestinationMatcher(@Nullable DestinationMatcher destinationMatcher) {
            if (destinationMatcher != null
                    && !(destinationMatcher instanceof AppDestinationMatcher
                            || destinationMatcher instanceof StorageDestinationMatcher)) {
                throw new IllegalArgumentException(
                        "destinationMatcher must be an instance of either AppDestinationMatcher or"
                                + " StorageDestinationMatcher");
            }
            mDestinationMatcher = destinationMatcher;
            return this;
        }

        /**
         * Sets the transfer action matcher.
         *
         * @param transferActionMatcher criteria for the transfer action, or null if any transfer
         *     action matcher is allowed.
         * @return this builder.
         */
        @NonNull
        public Builder setTransferActionMatcher(
                @Nullable TransferActionMatcher transferActionMatcher) {
            mTransferActionMatcher = transferActionMatcher;
            return this;
        }

        /**
         * Builds a new {@link DataLeakPreventionRule} instance.
         *
         * @return the built rule.
         */
        @NonNull
        public DataLeakPreventionRule build() {
            return new DataLeakPreventionRule(this);
        }
    }
    // LINT.ThenChange(/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
