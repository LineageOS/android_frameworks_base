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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.util.Preconditions;

import java.util.Objects;

/** Params for providing additional context for evaluating a content URI access attempt. */
@SystemApi
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class CheckContentUriAccessParams implements Parcelable {

    private final @NonNull Uri mUri;
    private final int mUid;
    private final @Nullable String mFilePath;
    private final int mModeFlags;

    private CheckContentUriAccessParams(Builder builder) {
        mUri = builder.mUri;
        mUid = builder.mUid;
        mFilePath = builder.mFilePath;
        mModeFlags = builder.mModeFlags;
    }

    private CheckContentUriAccessParams(Parcel in) {
        mUri = Uri.CREATOR.createFromParcel(in);
        mUid = in.readInt();
        mFilePath = in.readString8();
        mModeFlags = in.readInt();
    }

    /**
     * Returns the content URI being accessed.
     *
     * @return The content URI.
     */
    @NonNull
    public Uri getUri() {
        return mUri;
    }

    /**
     * Returns the UID of the application requesting access.
     *
     * @return The UID of the application.
     */
    public int getUid() {
        return mUid;
    }

    /**
     * Returns the file path of the file on device for content URI being accessed.
     *
     * @return The device file path.
     */
    @Nullable
    public String getFilePath() {
        return mFilePath;
    }

    /**
     * Returns the mode flags for the content URI access.
     *
     * <p>This is a bitmask of access mode flags (similar to modeFlags in {@link
     * Context#grantUriPermission}); bitwise OR (|) is used to combine multiple flags. Supported
     * values: {@link Intent#FLAG_GRANT_READ_URI_PERMISSION}, {@link
     * Intent#FLAG_GRANT_WRITE_URI_PERMISSION}. Other flags are ignored during instantiation.
     *
     * @return A bitmask of mode flags.
     */
    public int getModeFlags() {
        return mModeFlags;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CheckContentUriAccessParams that = (CheckContentUriAccessParams) o;
        return mUid == that.mUid
                && mUri.equals(that.mUri)
                && (Objects.equals(mFilePath, that.mFilePath))
                && mModeFlags == that.mModeFlags;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mUri, mUid, mFilePath, mModeFlags);
    }

    @Override
    public String toString() {
        return "CheckContentUriAccessParams{"
                + "mUri="
                + mUri
                + ", mUid="
                + mUid
                + ", mFilePath="
                + mFilePath
                + ", mModeFlags="
                + mModeFlags
                + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        mUri.writeToParcel(dest, flags);
        dest.writeInt(mUid);
        dest.writeString8(mFilePath);
        dest.writeInt(mModeFlags);
    }

    /**
     * Creates a new builder for {@link CheckContentUriAccessParams}.
     *
     * @param uri The content URI being accessed.
     * @param uid The UID of the application requesting access.
     * @param modeFlags A bitmask of mode flags. This is a bitmask of access mode flags (similar to
     *     modeFlags in {@link Context#grantUriPermission}); bitwise OR (|) can be used to combine
     *     multiple flags. Supported values: {@link Intent#FLAG_GRANT_READ_URI_PERMISSION}, {@link
     *     Intent#FLAG_GRANT_WRITE_URI_PERMISSION}. Other flags are ignored.
     * @return This builder.
     */
    @NonNull
    public static Builder builder(@NonNull Uri uri, int uid, int modeFlags) {
        return new Builder(uri, uid, modeFlags);
    }

    @NonNull
    public static final Parcelable.Creator<CheckContentUriAccessParams> CREATOR =
            new Parcelable.Creator<CheckContentUriAccessParams>() {
                @Override
                public CheckContentUriAccessParams createFromParcel(Parcel in) {
                    return new CheckContentUriAccessParams(in);
                }

                @Override
                public CheckContentUriAccessParams[] newArray(int size) {
                    return new CheckContentUriAccessParams[size];
                }
            };

    @Hide
    public static int cleanModeFlags(int modeFlags) {
        return modeFlags
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    @Hide
    public static void validateModeFlags(int modeFlags) {
        Preconditions.checkArgument(
                cleanModeFlags(modeFlags) != 0,
                "modeFlags must at least have one of Intent.FLAG_GRANT_READ_URI_PERMISSION and"
                        + " Intent.FLAG_GRANT_WRITE_URI_PERMISSION");
    }

    /** Builder for {@link CheckContentUriAccessParams}. */
    public static final class Builder {
        private final @NonNull Uri mUri;
        private final int mUid;
        private @Nullable String mFilePath;
        private int mModeFlags;

        private Builder(@NonNull Uri uri, int uid, int modeFlags) {
            Objects.requireNonNull(uri, "uri must not be null");
            Preconditions.checkArgument(uid >= 0, "uid must be non-negative");
            validateModeFlags(modeFlags);
            mUri = uri;
            mUid = uid;
            mModeFlags = cleanModeFlags(modeFlags);
        }

        /**
         * Sets the file path of the file on device for the content URI being accessed.
         *
         * @param filePath The file path. Null if the file path is not resolved or available in
         *     context.
         * @return This builder.
         */
        @NonNull
        public Builder setFilePath(@Nullable String filePath) {
            mFilePath = filePath;
            return this;
        }

        /**
         * Builds the {@link CheckContentUriAccessParams}.
         *
         * @return The built options.
         */
        @NonNull
        public CheckContentUriAccessParams build() {
            return new CheckContentUriAccessParams(this);
        }
    }
}
