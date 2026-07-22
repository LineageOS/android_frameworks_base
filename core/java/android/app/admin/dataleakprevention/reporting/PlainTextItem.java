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
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Arrays;
import java.util.Objects;

/**
 * Represents a raw string or text block typically stripped from the user's active clipboard memory
 * or intent extras.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class PlainTextItem implements DataTransferItem {
    private final long mSizeBytes;
    private final @NonNull byte[] mSha256Hash;
    private final boolean mSensitive;

    private PlainTextItem(@NonNull Builder builder) {
        mSizeBytes = builder.mSizeBytes;
        mSha256Hash = builder.mSha256Hash == null ? new byte[0] : builder.mSha256Hash;
        mSensitive = builder.mSensitive;
    }

    /**
     * Returns the memory dimension of the plaintext array, allowing IT admins to estimate the
     * impact of the leak.
     */
    public long getSizeBytes() {
        return mSizeBytes;
    }

    /**
     * Returns the SHA-256 cryptographic hash of the text payload string.
     *
     * <p>An empty array means no hash is computed.
     */
    public @NonNull byte[] getSha256Hash() {
        return mSha256Hash;
    }

    /**
     * Indicates whether the application originating the clipboard text explicitly flagged the
     * content as private.
     *
     * <p>See {@link android.content.ClipDescription#EXTRA_IS_SENSITIVE}.
     */
    public boolean isSensitive() {
        return mSensitive;
    }

    @Override
    public String toString() {
        return "PlainTextItem { "
                + "sizeBytes = "
                + mSizeBytes
                + ", sha256_hash = "
                + Arrays.toString(mSha256Hash)
                + ", sensitive = "
                + mSensitive
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PlainTextItem that = (PlainTextItem) o;
        return mSizeBytes == that.mSizeBytes
                && Arrays.equals(mSha256Hash, that.mSha256Hash)
                && mSensitive == that.mSensitive;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSizeBytes, Arrays.hashCode(mSha256Hash), mSensitive);
    }

    /** Builder for {@link PlainTextItem}. */
    @Hide
    public static final class Builder {
        private long mSizeBytes;
        private @Nullable byte[] mSha256Hash;
        private boolean mSensitive;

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

        /**
         * Sets whether it is sensitive.
         *
         * <p>See {@link android.content.ClipDescription#EXTRA_IS_SENSITIVE}.
         */
        public @NonNull Builder setSensitive(boolean sensitive) {
            mSensitive = sensitive;
            return this;
        }

        /** Builds the PlainTextItem. */
        public @NonNull PlainTextItem build() {
            return new PlainTextItem(this);
        }
    }
}
