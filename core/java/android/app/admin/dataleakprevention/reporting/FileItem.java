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
import android.net.Uri;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Arrays;
import java.util.Objects;

/** Represents the file being transferred with detailed file metadata. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class FileItem implements DataTransferItem {
    private final @Nullable String mMimeType;
    private final long mSizeBytes;
    private final @NonNull byte[] mSha256Hash;
    private final @Nullable Uri mUri;

    private FileItem(@NonNull Builder builder) {
        mMimeType = builder.mMimeType;
        mSizeBytes = builder.mSizeBytes;
        mSha256Hash = builder.mSha256Hash == null ? new byte[0] : builder.mSha256Hash;
        mUri = builder.mUri;
    }

    /** Returns the formalized MIME structure associated with the file extension. */
    public @Nullable String getMimeType() {
        return mMimeType;
    }

    /**
     * Returns the exact digital size allocated to the file in bytes, or -1 if the system couldn't
     * parse the dimensions.
     */
    public long getSizeBytes() {
        return mSizeBytes;
    }

    /**
     * Returns the SHA-256 cryptographic hash of the extracted file component, or an empty byte
     * array if the hash could not be computed.
     */
    public @NonNull byte[] getSha256Hash() {
        return mSha256Hash;
    }

    /** Returns the location tracking URI of the localized file object. */
    public @Nullable Uri getUri() {
        return mUri;
    }

    @Override
    public String toString() {
        return "FileItem { "
                + "mimeType = "
                + mMimeType
                + ", sizeBytes = "
                + mSizeBytes
                + ", sha256_hash = "
                + Arrays.toString(mSha256Hash)
                + ", uri = "
                + mUri
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        FileItem that = (FileItem) o;
        return Objects.equals(mMimeType, that.mMimeType)
                && mSizeBytes == that.mSizeBytes
                && Arrays.equals(mSha256Hash, that.mSha256Hash)
                && Objects.equals(mUri, that.mUri);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mMimeType, mSizeBytes, Arrays.hashCode(mSha256Hash), mUri);
    }

    /** Builder for {@link FileItem}. */
    @Hide
    public static final class Builder {
        private @Nullable String mMimeType;
        private long mSizeBytes = -1L;
        private @Nullable byte[] mSha256Hash;
        private @Nullable Uri mUri;

        /** Sets the MIME type. */
        public @NonNull Builder setMimeType(@Nullable String mime) {
            mMimeType = mime;
            return this;
        }

        /** Sets the size in bytes. */
        public @NonNull Builder setSizeBytes(long size) {
            mSizeBytes = size;
            return this;
        }

        /** Sets the hash. */
        public @NonNull Builder setSha256Hash(@Nullable byte[] sha256Hash) {
            mSha256Hash = sha256Hash;
            return this;
        }

        /** Sets the URI. */
        public @NonNull Builder setUri(@Nullable Uri uri) {
            mUri = uri;
            return this;
        }

        /** Builds the FileItem. */
        public @NonNull FileItem build() {
            return new FileItem(this);
        }
    }
}
