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

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Defines search criteria for querying the audit log data.
 *
 * <p>To paginate through audit logs:
 *
 * <ul>
 *   <li><b>Initial Page:</b> Set the desired page size using {@link #DEFAULT_MAX_NUMBER_OF_ENTRIES}
 *       as a value for {@link Builder#setMaxNumberOfEntries}, and leave {@code paginationToken} as
 *       null.
 *   <li><b>Subsequent Pages:</b> Pass the {@link AuditLogDataEntry#getPaginationToken()} from the
 *       last entry of the current page when requesting the next page.
 * </ul>
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
public final class AuditLogDataQuery implements Parcelable {
    static final String DEFAULT_AUDITED_PACKAGE_NAME = null;
    static final int DEFAULT_FEATURE = AuditLogDataEntry.FEATURE_UNSET;

    /** Default value for the number of entries to return. */
    @SystemApi public static final int DEFAULT_MAX_NUMBER_OF_ENTRIES = 500;

    @Nullable private final String mAuditedPackageName;
    private final @AuditLogDataEntry.AuditFeature int mFeature;
    private final boolean mHasFeature;
    private final int mMaxNumberOfEntries;
    @Nullable private final String mPaginationToken;

    private AuditLogDataQuery(Builder builder) {
        mAuditedPackageName = builder.mAuditedPackageName;
        mFeature = builder.mFeature;
        mHasFeature = builder.mHasFeature;
        mMaxNumberOfEntries = builder.mMaxNumberOfEntries;
        mPaginationToken = builder.mPaginationToken;
    }

    private AuditLogDataQuery(Parcel in) {
        mAuditedPackageName = in.readString8();
        mFeature = in.readInt();
        mHasFeature = in.readBoolean();
        mMaxNumberOfEntries = in.readInt();
        mPaginationToken = in.readString8();
    }

    /** Returns the package name to filter audit logs by, or null if not filtering by package. */
    @SystemApi
    @Nullable
    public String getAuditedPackageName() {
        return mAuditedPackageName;
    }

    /** Returns {@code true} if this query filters by a specific feature. */
    @SystemApi
    public boolean hasFeature() {
        return mHasFeature;
    }

    /**
     * Returns the feature to filter audit logs by.
     *
     * @throws IllegalStateException if {@link #hasFeature()} returns {@code false}.
     */
    @SystemApi
    public @AuditLogDataEntry.AuditFeature int getFeature() {
        if (!hasFeature()) {
            throw new IllegalStateException("Feature filter is not set");
        }
        return mFeature;
    }

    /**
     * Returns the maximum number of audit log entries to return for pagination, or {@link
     * #DEFAULT_MAX_NUMBER_OF_ENTRIES} if no limit has been set.
     */
    @SystemApi
    public int getMaxNumberOfEntries() {
        return mMaxNumberOfEntries;
    }

    /** Returns the opaque pagination token to resume querying from, or null. */
    @SystemApi
    @Nullable
    public String getPaginationToken() {
        return mPaginationToken;
    }

    /** Builder for {@link AuditLogDataQuery}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final class Builder {
        @Nullable private String mAuditedPackageName = DEFAULT_AUDITED_PACKAGE_NAME;
        private @AuditLogDataEntry.AuditFeature int mFeature = DEFAULT_FEATURE;
        private boolean mHasFeature = false;
        private int mMaxNumberOfEntries = DEFAULT_MAX_NUMBER_OF_ENTRIES;
        @Nullable private String mPaginationToken = null;

        /**
         * Creates a new empty Builder with default search criteria:
         *
         * <ul>
         *   <li>{@code feature}: no feature filtering ({@link #hasFeature()} returns {@code false})
         *   <li>{@code maxNumberOfEntries}: {@link AuditLogDataQuery#DEFAULT_MAX_NUMBER_OF_ENTRIES}
         *   <li>{@code paginationToken}: null (initial page)
         * </ul>
         */
        public Builder() {}

        /**
         * Sets the package name to filter audit logs by.
         *
         * <p>Defaults to {@code null} (no filtering by package name).
         *
         * @param auditedPackageName The package name to filter by, or null.
         */
        @NonNull
        public Builder setAuditedPackageName(@Nullable String auditedPackageName) {
            mAuditedPackageName = auditedPackageName;
            return this;
        }

        /**
         * Sets the feature filter for querying audit logs.
         *
         * <p>By default, feature filtering is disabled ({@link #hasFeature()} returns {@code
         * false}).
         *
         * @param feature The feature to filter by.
         */
        @NonNull
        public Builder setFeature(@AuditLogDataEntry.AuditFeature int feature) {
            mFeature = feature;
            mHasFeature = true;
            return this;
        }

        /** Clears the feature filter so that all features are included. */
        @NonNull
        public Builder clearFeature() {
            mHasFeature = false;
            return this;
        }

        /**
         * Sets the maximum number of audit log entries to return for pagination.
         *
         * <p>When combined with {@link #setPaginationToken(String)}, this limits the page size of
         * the returned entries.
         *
         * <p>Defaults to {@link AuditLogDataQuery#DEFAULT_MAX_NUMBER_OF_ENTRIES}.
         *
         * @param maxNumberOfEntries The maximum number of entries to return. Must be > 0.
         */
        @SuppressLint("MissingGetterMatchingBuilder")
        @NonNull
        public Builder setMaxNumberOfEntries(int maxNumberOfEntries) {
            if (maxNumberOfEntries <= 0) {
                throw new IllegalArgumentException(
                        "maxNumberOfEntries must be > 0, but was " + maxNumberOfEntries);
            }
            mMaxNumberOfEntries = maxNumberOfEntries;
            return this;
        }

        /**
         * Sets the opaque pagination token to resume querying after a previous page.
         *
         * @param paginationToken The token obtained from {@link
         *     AuditLogDataEntry#getPaginationToken()}, or null for the initial page.
         */
        @SuppressLint("MissingGetterMatchingBuilder")
        @NonNull
        public Builder setPaginationToken(@Nullable String paginationToken) {
            mPaginationToken = paginationToken;
            return this;
        }

        /**
         * Builds and returns an immutable {@link AuditLogDataQuery}.
         *
         * @return The built {@link AuditLogDataQuery}.
         */
        @NonNull
        public AuditLogDataQuery build() {
            return new AuditLogDataQuery(this);
        }
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        Objects.requireNonNull(dest, "dest must not be null");
        dest.writeString8(mAuditedPackageName);
        dest.writeInt(mFeature);
        dest.writeBoolean(mHasFeature);
        dest.writeInt(mMaxNumberOfEntries);
        dest.writeString8(mPaginationToken);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Creator<AuditLogDataQuery> CREATOR =
            new Creator<AuditLogDataQuery>() {
                @Override
                public AuditLogDataQuery createFromParcel(Parcel in) {
                    return new AuditLogDataQuery(in);
                }

                @Override
                public AuditLogDataQuery[] newArray(int size) {
                    return new AuditLogDataQuery[size];
                }
            };
}
