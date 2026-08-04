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

package android.aiseal;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFeature;
import android.annotation.SystemApi;
import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;

import java.util.Objects;

/** Represents a request to donate a memory buffer to the AiSeal virtual machine. */
@SystemApi
@FlaggedApi(Flags.FLAG_AISEAL_MEMORY_SHARING_API)
@RequiresFeature(PackageManager.FEATURE_AISEAL)
public final class DonateMemoryBufferRequest {
    private final String mKey;
    @Nullable private final ParcelFileDescriptor mBuffer;

    private DonateMemoryBufferRequest(@NonNull Builder builder) {
        mKey = builder.mKey;
        mBuffer = builder.mBuffer;
    }

    /** Returns the unique client-assigned key for the memory buffer. */
    @NonNull
    public String getKey() {
        return mKey;
    }

    /** Returns the {@link ParcelFileDescriptor} that represents the DMA buffer to be donated. */
    @Nullable
    public ParcelFileDescriptor getBufferFileDescriptor() {
        return mBuffer;
    }

    /** Builder for {@link DonateMemoryBufferRequest}. */
    public static final class Builder {
        private final String mKey;
        @Nullable private ParcelFileDescriptor mBuffer;

        /**
         * Creates a new Builder for {@link DonateMemoryBufferRequest}.
         *
         * @param key Unique client-assigned key for identifying the memory buffer.
         */
        public Builder(@NonNull String key) {
            mKey = Objects.requireNonNull(key, "key cannot be null");
        }

        /**
         * Sets the {@link ParcelFileDescriptor} that represents the DMA buffer to be donated.
         *
         * @param pfd The {@link ParcelFileDescriptor} that represents the DMA buffer to be donated.
         * @return This builder.
         */
        @NonNull
        public Builder setBufferFileDescriptor(@NonNull ParcelFileDescriptor pfd) {
            mBuffer = Objects.requireNonNull(pfd, "file descriptor cannot be null");
            return this;
        }

        /**
         * Builds a new {@link DonateMemoryBufferRequest}.
         *
         * @throws IllegalStateException if {@link #setBufferFileDescriptor(ParcelFileDescriptor)}
         *     is not set.
         */
        @NonNull
        public DonateMemoryBufferRequest build() {
            if (mBuffer == null) {
                throw new IllegalStateException(
                        "ParcelFileDescriptor must be set before building.");
            }
            return new DonateMemoryBufferRequest(this);
        }
    }
}
