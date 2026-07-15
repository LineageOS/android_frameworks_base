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
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Metadata about the Private Compute Core audit log database.
 *
 * <p>This metadata represents a snapshot in time of the audit log database, and can change even
 * during the request.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
public final class AuditLogMetadata implements Parcelable {
    private final long mLastAuditTimestampMillis;
    private final long mDatabaseSizeBytes;

    private AuditLogMetadata(Builder builder) {
        mLastAuditTimestampMillis = builder.mLastAuditTimestampMillis;
        mDatabaseSizeBytes = builder.mDatabaseSizeBytes;
    }

    private AuditLogMetadata(Parcel in) {
        mLastAuditTimestampMillis = in.readLong();
        mDatabaseSizeBytes = in.readLong();
    }

    /**
     * Returns the timestamp (measured as a non-negative number of milliseconds since
     * 1970-01-01T00:00:00Z) when the last entry was logged.
     *
     * <p>Defaults to 0 if no audit logs have been recorded.
     */
    @CurrentTimeMillisLong
    public long getLastAuditTimestampMillis() {
        return mLastAuditTimestampMillis;
    }

    /**
     * Returns the total size of the database in bytes.
     *
     * <p>Defaults to 0 if no database exists or size cannot be determined.
     */
    public long getDatabaseSizeBytes() {
        return mDatabaseSizeBytes;
    }

    /** Builder for {@link AuditLogMetadata}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public static final class Builder {
        private long mLastAuditTimestampMillis = 0;
        private long mDatabaseSizeBytes = 0;

        /** Creates a new empty Builder. */
        public Builder() {}

        /**
         * Sets the timestamp in milliseconds when the last entry was logged.
         *
         * <p>Defaults to 0 if not set.
         */
        @NonNull
        public Builder setLastAuditTimestampMillis(
                @CurrentTimeMillisLong long lastAuditTimestampMillis) {
            mLastAuditTimestampMillis = lastAuditTimestampMillis;
            return this;
        }

        /**
         * Sets the total size of the database in bytes.
         *
         * <p>Defaults to 0 if not set.
         */
        @NonNull
        public Builder setDatabaseSizeBytes(long databaseSizeBytes) {
            mDatabaseSizeBytes = databaseSizeBytes;
            return this;
        }

        /** Builds and returns an immutable {@link AuditLogMetadata}. */
        @NonNull
        public AuditLogMetadata build() {
            return new AuditLogMetadata(this);
        }
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        Objects.requireNonNull(dest, "dest must not be null");
        dest.writeLong(mLastAuditTimestampMillis);
        dest.writeLong(mDatabaseSizeBytes);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Creator<AuditLogMetadata> CREATOR =
            new Creator<AuditLogMetadata>() {
                @Override
                public AuditLogMetadata createFromParcel(Parcel in) {
                    return new AuditLogMetadata(in);
                }

                @Override
                public AuditLogMetadata[] newArray(int size) {
                    return new AuditLogMetadata[size];
                }
            };
}
