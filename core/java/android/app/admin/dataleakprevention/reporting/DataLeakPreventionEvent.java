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

package android.app.admin.dataleakprevention.reporting;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.time.Instant;
import java.util.Objects;

/**
 * Represents an audited data leak prevention event detailing the source, targeted destination,
 * leakage action, transferred data and context, and enforcement verdict.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionEvent {
    private final @NonNull Instant mTimestamp;
    private final @UserIdInt int mUserId;
    private final @NonNull String mRuleId;
    private final @NonNull Source mSource;
    private final @NonNull TransferAction mTransferAction;
    private final @NonNull Destination mDestination;
    private final @NonNull Payload mPayload;
    private final @NonNull Enforcement mEnforcement;

    private DataLeakPreventionEvent(@NonNull Builder builder) {
        mTimestamp = builder.mTimestamp;
        mUserId = builder.mUserId;
        mRuleId = builder.mRuleId;
        mSource = builder.mSource;
        mTransferAction = builder.mTransferAction;
        mDestination = builder.mDestination;
        mPayload = builder.mPayload;
        mEnforcement = builder.mEnforcement;
    }

    @Override
    public String toString() {
        return "DataLeakPreventionEvent { "
                + "timestamp = "
                + mTimestamp
                + ", userId = "
                + mUserId
                + ", ruleId = "
                + mRuleId
                + ", source = "
                + mSource
                + ", transferAction = "
                + mTransferAction
                + ", destination = "
                + mDestination
                + ", payload = "
                + mPayload
                + ", enforcement = "
                + mEnforcement
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionEvent that = (DataLeakPreventionEvent) o;
        return Objects.equals(mTimestamp, that.mTimestamp)
                && mUserId == that.mUserId
                && Objects.equals(mRuleId, that.mRuleId)
                && Objects.equals(mSource, that.mSource)
                && Objects.equals(mTransferAction, that.mTransferAction)
                && Objects.equals(mDestination, that.mDestination)
                && Objects.equals(mPayload, that.mPayload)
                && Objects.equals(mEnforcement, that.mEnforcement);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mTimestamp,
                mUserId,
                mRuleId,
                mSource,
                mTransferAction,
                mDestination,
                mPayload,
                mEnforcement);
    }

    /** Returns the timestamp of the event. */
    public @NonNull Instant getTimestamp() {
        return mTimestamp;
    }

    /** Returns the Android User ID associated with the event. */
    @Hide
    public @UserIdInt int getUserId() {
        return mUserId;
    }

    /**
     * Returns the unique identifier of the IT admin policy constraint that triggered this event.
     */
    public @NonNull String getRuleId() {
        return mRuleId;
    }

    /**
     * Returns the origin location where the sensitive data resided or belonged to before the
     * transfer attempt.
     */
    public @NonNull Source getSource() {
        return mSource;
    }

    /** Returns the specific operation the user initiated that resulted in data movement. */
    public @NonNull TransferAction getTransferAction() {
        return mTransferAction;
    }

    /** Returns the target location where the sensitive data was attempting to be routed. */
    public @NonNull Destination getDestination() {
        return mDestination;
    }

    /** Returns the structured contents or forensic metadata constituting the leak. */
    public @NonNull Payload getPayload() {
        return mPayload;
    }

    /**
     * Returns the final administrative enforcement outcome applied to this event (e.g., whether the
     * data was allowed or blocked).
     */
    public @NonNull Enforcement getEnforcement() {
        return mEnforcement;
    }

    /** Builder for {@link DataLeakPreventionEvent}. */
    @Hide
    public static final class Builder {
        private @Nullable Instant mTimestamp;
        private @UserIdInt int mUserId;
        private @Nullable String mRuleId;
        private @Nullable Source mSource;
        private @Nullable TransferAction mTransferAction;
        private @Nullable Destination mDestination;
        private @Nullable Payload mPayload;
        private @Nullable Enforcement mEnforcement;

        /** Sets the timestamp. */
        public @NonNull Builder setTimestamp(@NonNull Instant t) {
            mTimestamp = t;
            return this;
        }

        /** Sets the Android User ID. */
        public @NonNull Builder setUserId(@UserIdInt int userId) {
            mUserId = userId;
            return this;
        }

        /** Sets the rule ID. */
        public @NonNull Builder setRuleId(@NonNull String id) {
            mRuleId = id;
            return this;
        }

        /** Sets the source where the data is originated. */
        public @NonNull Builder setSource(@NonNull Source s) {
            mSource = s;
            return this;
        }

        /** Sets the transfer action. */
        public @NonNull Builder setTransferAction(@NonNull TransferAction a) {
            mTransferAction = a;
            return this;
        }

        /** Sets the destination where the data is received. */
        public @NonNull Builder setDestination(@NonNull Destination d) {
            mDestination = d;
            return this;
        }

        /** Sets the payload. */
        public @NonNull Builder setPayload(@NonNull Payload p) {
            mPayload = p;
            return this;
        }

        /** Sets the enforcement. */
        public @NonNull Builder setEnforcement(@NonNull Enforcement e) {
            mEnforcement = e;
            return this;
        }

        /** Builds the DataLeakPreventionEvent. */
        public @NonNull DataLeakPreventionEvent build() {
            Objects.requireNonNull(mTimestamp, "timestamp is required");
            Objects.requireNonNull(mRuleId, "ruleId is required");
            Objects.requireNonNull(mSource, "source is required");
            Objects.requireNonNull(mTransferAction, "transferAction is required");
            Objects.requireNonNull(mDestination, "destination is required");
            Objects.requireNonNull(mPayload, "payload is required");
            Objects.requireNonNull(mEnforcement, "enforcement is required");
            return new DataLeakPreventionEvent(this);
        }
    }
}
