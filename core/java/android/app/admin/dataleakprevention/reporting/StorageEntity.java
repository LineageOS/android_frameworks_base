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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.net.Uri;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/** Provides component details of a distinct physical or external storage device. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class StorageEntity {

    /** Storage type portable. */
    public static final int STORAGE_TYPE_PORTABLE = 1;

    @IntDef(
            prefix = {"STORAGE_TYPE_"},
            value = {STORAGE_TYPE_PORTABLE})
    @android.annotation.SuppressLint("PublicTypedef")
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface StorageType {}

    private final @StorageType int mStorageType;
    private final @Nullable Uri mUri;
    private final @Nullable String mVendorId;
    private final @Nullable String mProductId;

    private StorageEntity(@NonNull Builder builder) {
        mStorageType = builder.mStorageType;
        mUri = builder.mUri;
        mVendorId = builder.mVendorId;
        mProductId = builder.mProductId;
    }

    /** Returns the broad device category, such as portable or shared storage. */
    public @StorageType int getStorageType() {
        return mStorageType;
    }

    /** Returns the system content URI generated or targeted on the destination device. */
    public @Nullable Uri getUri() {
        return mUri;
    }

    /** Returns the hardware string identifying the manufacturer of the storage. */
    public @Nullable String getVendorId() {
        return mVendorId;
    }

    /**
     * Returns the hardware string identifying the specific model or class of the targeted storage.
     */
    public @Nullable String getProductId() {
        return mProductId;
    }

    @Override
    public String toString() {
        String typeStr = mStorageType == STORAGE_TYPE_PORTABLE ? "PORTABLE" : "UNKNOWN";
        return "StorageEntity { "
                + "storageType = "
                + typeStr
                + ", uri = "
                + mUri
                + ", vendorId = "
                + mVendorId
                + ", productId = "
                + mProductId
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StorageEntity that = (StorageEntity) o;
        return mStorageType == that.mStorageType
                && Objects.equals(mUri, that.mUri)
                && Objects.equals(mVendorId, that.mVendorId)
                && Objects.equals(mProductId, that.mProductId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mStorageType, mUri, mVendorId, mProductId);
    }

    /** Builder for {@link StorageEntity}. */
    @Hide
    public static final class Builder {
        private final @StorageType int mStorageType;
        private @Nullable Uri mUri;
        private @Nullable String mVendorId;
        private @Nullable String mProductId;

        /** Creates a new Builder with the required storage type. */
        public Builder(@StorageType int storageType) {
            mStorageType = storageType;
        }

        /** Sets the URI of the file if there is a file created in the destination. */
        public @NonNull Builder setUri(@Nullable Uri uri) {
            mUri = uri;
            return this;
        }

        /** Sets the vendor ID. */
        public @NonNull Builder setVendorId(@Nullable String vendorId) {
            mVendorId = vendorId;
            return this;
        }

        /** Sets the product ID. */
        public @NonNull Builder setProductId(@Nullable String productId) {
            mProductId = productId;
            return this;
        }

        /** Builds the StorageEntity. */
        public @NonNull StorageEntity build() {
            return new StorageEntity(this);
        }
    }
}
