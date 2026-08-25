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

package com.android.extensions.safetyevaluator;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * An immutable evaluation decision result returned by the safety evaluation pipeline.
 *
 * <p>Contains a primary {@link DecisionCode} (ALLOW, DENY, ASK_USER)
 */
public final class SafetyEvaluationResult implements Parcelable {

    /** Unspecified decision code. */
    public static final int DECISION_UNSPECIFIED = 0;

    /** Outcome code: Event evaluation passed and the action is permitted. */
    public static final int DECISION_ALLOW = 1;

    /** Outcome code: Event evaluation failed and the action is blocked by policy. */
    public static final int DECISION_DENY = 2;

    /** Outcome code: Action requires explicit user prompt/confirmation before proceeding. */
    public static final int DECISION_ASK_USER = 3;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = "DECISION_",
            value = {
                DECISION_UNSPECIFIED,
                DECISION_ALLOW,
                DECISION_DENY,
                DECISION_ASK_USER,
            })
    public @interface DecisionCode {}

    @DecisionCode private final int mDecisionCode;
    @NonNull private final String mReason;

    private SafetyEvaluationResult(Builder builder) {
        this.mDecisionCode = builder.mDecisionCode;
        this.mReason = builder.mReason;
    }

    private SafetyEvaluationResult(Parcel in) {
        this.mDecisionCode = in.readInt();
        String reason = in.readString8();
        this.mReason = reason != null ? reason : "";
    }

    /** Returns the primary {@link DecisionCode} outcome. */
    @DecisionCode
    public int getDecisionCode() {
        return mDecisionCode;
    }

    /**
     * Returns the explanation or reason for the evaluation decision. Defaults to an empty string.
     */
    @NonNull
    public String getReason() {
        return mReason;
    }

    @NonNull
    public static final Parcelable.Creator<SafetyEvaluationResult> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public SafetyEvaluationResult createFromParcel(Parcel in) {
                    return new SafetyEvaluationResult(in);
                }

                @Override
                public SafetyEvaluationResult[] newArray(int size) {
                    return new SafetyEvaluationResult[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mDecisionCode);
        dest.writeString8(mReason);
    }


    /** Builder pattern for constructing immutable {@link SafetyEvaluationResult} instances. */
    public static final class Builder {
        @DecisionCode private int mDecisionCode;
        @NonNull private String mReason = "";

        /**
         * Initializes a builder with the mandatory primary {@link DecisionCode}.
         *
         * @param decisionCode The primary outcome decision.
         */
        public Builder(@DecisionCode int decisionCode) {
            this.mDecisionCode = decisionCode;
        }

        /**
         * Sets the explanation or reason for the evaluation decision.
         *
         * @param reason The evaluation reason string.
         * @return This builder instance for chaining.
         */
        @NonNull
        public Builder setReason(@NonNull String reason) {
            this.mReason = Objects.requireNonNull(reason);
            return this;
        }

        /** Builds and returns the immutable {@link SafetyEvaluationResult}. */
        @NonNull
        public SafetyEvaluationResult build() {
            return new SafetyEvaluationResult(this);
        }
    }
}
