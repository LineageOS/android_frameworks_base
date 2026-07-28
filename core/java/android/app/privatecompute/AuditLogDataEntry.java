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

package android.app.privatecompute;

import android.annotation.CurrentTimeMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Defines structured audit log entry data optimized for the Settings package dashboard without
 * payload bundles.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
public final class AuditLogDataEntry implements Parcelable {
    /** Annotation for predefined audit log features. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"FEATURE_"},
            value = {
                FEATURE_UNSET,
                FEATURE_PROACTIVE_ASSISTANCE,
            })
    public @interface AuditFeature {}

    /** Unset or unspecified feature. */
    public static final int FEATURE_UNSET = 0;

    /** Log feature for proactive assistance. */
    public static final int FEATURE_PROACTIVE_ASSISTANCE = 1;

    /** Annotation for the different types of audit log entries. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"ENTRY_TYPE_"},
            value = {
                ENTRY_TYPE_UNKNOWN,
                ENTRY_TYPE_BINDER_TRANSACTION,
                ENTRY_TYPE_PCC_GATEWAY_NETWORK,
                ENTRY_TYPE_PROACTIVE_ASSISTANCE,
            })
    public @interface EntryType {}

    /** Unknown or unspecified entry type. */
    public static final int ENTRY_TYPE_UNKNOWN = 0;

    /** Log entry for a Binder transaction. */
    public static final int ENTRY_TYPE_BINDER_TRANSACTION = 1;

    /** Log entry for a PCC Gateway app network request. */
    public static final int ENTRY_TYPE_PCC_GATEWAY_NETWORK = 2;

    /** Log entry for proactive assistance. */
    public static final int ENTRY_TYPE_PROACTIVE_ASSISTANCE = 3;

    private final @EntryType int mEntryType;
    private final @CurrentTimeMillisLong long mAuditTimestampMillis;
    @Nullable private final String mAuditedPackageName;
    private final @AuditFeature int mFeature;
    @Nullable private final String mProactiveAssistanceQueryTriggerPackageName;
    @Nullable private final String mGatewayPackageName;
    @Nullable private final String mEgressPackageName;
    @Nullable private final String mEgressedQuery;
    @Nullable private final String mResponse;
    @Nullable private final String mPaginationToken;

    private AuditLogDataEntry(Builder builder) {
        mEntryType = builder.mEntryType;
        mAuditTimestampMillis = builder.mAuditTimestampMillis;
        mAuditedPackageName = builder.mAuditedPackageName;
        mFeature = builder.mFeature;
        mProactiveAssistanceQueryTriggerPackageName =
                builder.mProactiveAssistanceQueryTriggerPackageName;
        mGatewayPackageName = builder.mGatewayPackageName;
        mEgressPackageName = builder.mEgressPackageName;
        mEgressedQuery = builder.mEgressedQuery;
        mResponse = builder.mResponse;
        mPaginationToken = builder.mPaginationToken;
    }

    private AuditLogDataEntry(Parcel in) {
        mEntryType = in.readInt();
        mAuditTimestampMillis = in.readLong();
        mAuditedPackageName = in.readString8();
        mFeature = in.readInt();
        mProactiveAssistanceQueryTriggerPackageName = in.readString8();
        mGatewayPackageName = in.readString8();
        mEgressPackageName = in.readString8();
        mEgressedQuery = in.readString8();
        mResponse = in.readString8();
        mPaginationToken = in.readString8();
    }

    /**
     * Returns the type of the entry.
     *
     * <p>If no entry type was set, returns {@link ENTRY_TYPE_UNKNOWN}.
     */
    public @EntryType int getEntryType() {
        return mEntryType;
    }

    /** Returns the timestamp in milliseconds when the entry was logged. */
    public @CurrentTimeMillisLong long getAuditTimestampMillis() {
        return mAuditTimestampMillis;
    }

    /**
     * Returns the package name audited in this entry.
     *
     * <p>Null in case no package name was recorded with this audit log entry.
     */
    @Nullable
    public String getAuditedPackageName() {
        return mAuditedPackageName;
    }

    /**
     * Returns the feature associated with this entry.
     *
     * <p>If not set, returns {@link FEATURE_UNSET}.
     */
    public @AuditFeature int getFeature() {
        return mFeature;
    }

    /**
     * Returns the package name of the proactive assistance query trigger for this event, or null if
     * not applicable.
     */
    @Nullable
    public String getProactiveAssistanceQueryTriggerPackageName() {
        return mProactiveAssistanceQueryTriggerPackageName;
    }

    /** Returns the gateway package name associated with this entry, or null if not applicable. */
    @Hide
    @Nullable
    public String getGatewayPackageName() {
        return mGatewayPackageName;
    }

    /** Returns the egress package name associated with this entry, or null if not applicable. */
    @Nullable
    public String getEgressPackageName() {
        return mEgressPackageName;
    }

    /** Returns the egressed query associated with this entry, or null if not applicable. */
    @Nullable
    public String getEgressedQuery() {
        return mEgressedQuery;
    }

    /** Returns the response associated with this egressed query, or null if not applicable. */
    @Nullable
    public String getResponse() {
        return mResponse;
    }

    /** Returns the opaque pagination token for retrieving subsequent pages, or null. */
    @Nullable
    public String getPaginationToken() {
        return mPaginationToken;
    }

    /** Builder for {@link AuditLogDataEntry}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final class Builder {
        private @EntryType int mEntryType = ENTRY_TYPE_UNKNOWN;
        private @CurrentTimeMillisLong long mAuditTimestampMillis;
        @Nullable private String mAuditedPackageName = null;
        private @AuditFeature int mFeature = FEATURE_UNSET;
        @Nullable private String mProactiveAssistanceQueryTriggerPackageName = null;
        @Nullable private String mGatewayPackageName = null;
        @Nullable private String mEgressPackageName = null;
        @Nullable private String mEgressedQuery = null;
        @Nullable private String mResponse = null;
        @Nullable private String mPaginationToken = null;

        /** Creates a new empty Builder. */
        public Builder() {}

        /**
         * Sets the type of the entry.
         *
         * <p>Defaults to {@link ENTRY_TYPE_UNKNOWN} if not set.
         */
        @NonNull
        public Builder setEntryType(@EntryType int entryType) {
            mEntryType = entryType;
            return this;
        }

        /**
         * Sets the timestamp in milliseconds when the entry was logged.
         *
         * <p>Defaults to 0 if not set.
         */
        @NonNull
        public Builder setAuditTimestampMillis(@CurrentTimeMillisLong long auditTimestampMillis) {
            mAuditTimestampMillis = auditTimestampMillis;
            return this;
        }

        /**
         * Sets the package name audited in this entry.
         *
         * <p>Defaults to null if not set.
         */
        @NonNull
        public Builder setAuditedPackageName(@Nullable String auditedPackageName) {
            mAuditedPackageName = auditedPackageName;
            return this;
        }

        /**
         * Sets the feature associated with this entry.
         *
         * <p>Defaults to {@link FEATURE_UNSET} if not set.
         */
        @NonNull
        public Builder setFeature(@AuditFeature int feature) {
            mFeature = feature;
            return this;
        }

        /**
         * Sets the proactive assistance query trigger package name for this entry.
         *
         * <p>Defaults to null if not set.
         */
        @NonNull
        public Builder setProactiveAssistanceQueryTriggerPackageName(
                @Nullable String proactiveAssistanceQueryTriggerPackageName) {
            mProactiveAssistanceQueryTriggerPackageName =
                    proactiveAssistanceQueryTriggerPackageName;
            return this;
        }

        /** Sets the gateway package name associated with this entry. */
        @Hide
        @NonNull
        public Builder setGatewayPackageName(@Nullable String gatewayPackageName) {
            mGatewayPackageName = gatewayPackageName;
            return this;
        }

        /** Sets the egress package name associated with this entry. */
        @NonNull
        public Builder setEgressPackageName(@Nullable String egressPackageName) {
            mEgressPackageName = egressPackageName;
            return this;
        }

        /**
         * Sets the egressed query associated with this entry.
         *
         * <p>Defaults to null if not set.
         */
        @NonNull
        public Builder setEgressedQuery(@Nullable String egressedQuery) {
            mEgressedQuery = egressedQuery;
            return this;
        }

        /**
         * Sets the response associated with this entry.
         *
         * <p>Defaults to null if not set.
         */
        @NonNull
        public Builder setResponse(@Nullable String response) {
            mResponse = response;
            return this;
        }

        /**
         * Sets the opaque pagination token for this entry.
         *
         * <p>Defaults to null if not set.
         */
        @NonNull
        public Builder setPaginationToken(@Nullable String paginationToken) {
            mPaginationToken = paginationToken;
            return this;
        }

        /** Builds and returns an immutable {@link AuditLogDataEntry}. */
        @NonNull
        public AuditLogDataEntry build() {
            return new AuditLogDataEntry(this);
        }
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        Objects.requireNonNull(dest, "dest must not be null");
        dest.writeInt(mEntryType);
        dest.writeLong(mAuditTimestampMillis);
        dest.writeString8(mAuditedPackageName);
        dest.writeInt(mFeature);
        dest.writeString8(mProactiveAssistanceQueryTriggerPackageName);
        dest.writeString8(mGatewayPackageName);
        dest.writeString8(mEgressPackageName);
        dest.writeString8(mEgressedQuery);
        dest.writeString8(mResponse);
        dest.writeString8(mPaginationToken);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Creator<AuditLogDataEntry> CREATOR =
            new Creator<AuditLogDataEntry>() {
                @Override
                public AuditLogDataEntry createFromParcel(Parcel in) {
                    return new AuditLogDataEntry(in);
                }

                @Override
                public AuditLogDataEntry[] newArray(int size) {
                    return new AuditLogDataEntry[size];
                }
            };
}
