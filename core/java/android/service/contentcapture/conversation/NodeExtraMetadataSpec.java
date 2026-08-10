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

package android.service.contentcapture.conversation;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.util.Objects;

/**
 * Composite rule specifying view node matching criteria, classification roles, and extra view
 * payload key mappings.
 *
 * <p>This class is used to define how view nodes should be classified into different {@link
 * ViewRule.ViewType}s and how to handle extra data associated with them.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class NodeExtraMetadataSpec implements Parcelable {

    /** Creator for {@link NodeExtraMetadataSpec}. */
    @NonNull
    public static final Parcelable.Creator<NodeExtraMetadataSpec> CREATOR =
            new Parcelable.Creator<NodeExtraMetadataSpec>() {
                @Override
                public NodeExtraMetadataSpec createFromParcel(Parcel in) {
                    return new NodeExtraMetadataSpec(in);
                }

                @Override
                public NodeExtraMetadataSpec[] newArray(int size) {
                    return new NodeExtraMetadataSpec[size];
                }
            };

    @Nullable private final String mExitLocusId;
    @Nullable private final String mResourceIdExtrasKey;

    private NodeExtraMetadataSpec(@NonNull Builder builder) {
        this.mExitLocusId = builder.mExitLocusId;
        this.mResourceIdExtrasKey = builder.mResourceIdExtrasKey;
    }

    private NodeExtraMetadataSpec(Parcel in) {
        this.mExitLocusId = in.readString();
        this.mResourceIdExtrasKey = in.readString();
    }

    /**
     * Gets the exit locus ID string.
     *
     * @return The exit locus ID, or {@code null}.
     */
    @Nullable
    public String getExitLocusId() {
        return mExitLocusId;
    }

    /**
     * Gets the resource ID extras key.
     *
     * @return The extras key, or {@code null}.
     */
    @Nullable
    public String getResourceIdExtrasKey() {
        return mResourceIdExtrasKey;
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's marshalled
     * representation.
     *
     * @return Describe the kinds of special objects.
     */
    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mExitLocusId);
        dest.writeString(mResourceIdExtrasKey);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NodeExtraMetadataSpec other)) return false;
        return Objects.equals(mExitLocusId, other.mExitLocusId)
                && Objects.equals(mResourceIdExtrasKey, other.mResourceIdExtrasKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mExitLocusId, mResourceIdExtrasKey);
    }

    /** Builder for {@link NodeExtraMetadataSpec}. */
    @Hide
    public static final class Builder {
        @Nullable private String mExitLocusId;
        @Nullable private String mResourceIdExtrasKey;

        /** Constructs a new {@link Builder} with default values. */
        public Builder() {}

        /**
         * Constructs a new {@link Builder} copying from an existing spec.
         *
         * @param copy The spec to copy from.
         */
        public Builder(@NonNull NodeExtraMetadataSpec copy) {
            Objects.requireNonNull(copy);
            this.mExitLocusId = copy.mExitLocusId;
            this.mResourceIdExtrasKey = copy.mResourceIdExtrasKey;
        }

        /**
         * Sets the exit locus ID.
         *
         * @param exitLocusId The locus ID.
         * @return This builder instance.
         */
        @NonNull
        public Builder setExitLocusId(@Nullable String exitLocusId) {
            this.mExitLocusId = exitLocusId;
            return this;
        }

        /**
         * Sets the resource ID extras key.
         *
         * @param key The extras key.
         * @return This builder instance.
         */
        @NonNull
        public Builder setResourceIdExtrasKey(@Nullable String key) {
            this.mResourceIdExtrasKey = key;
            return this;
        }

        /**
         * Builds and returns a new {@link NodeExtraMetadataSpec}.
         *
         * @return A new {@link NodeExtraMetadataSpec}.
         */
        @NonNull
        public NodeExtraMetadataSpec build() {
            return new NodeExtraMetadataSpec(this);
        }
    }
}
