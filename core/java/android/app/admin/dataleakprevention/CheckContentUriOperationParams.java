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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/** Params for providing additional context for evaluating a content URI operation attempt. */
@SystemApi
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class CheckContentUriOperationParams implements Parcelable {

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        FILE_OPERATION_TYPE_UNKNOWN,
        FILE_OPERATION_TYPE_COPY_AND_PASTE,
        FILE_OPERATION_TYPE_MOVE,
        FILE_OPERATION_TYPE_COMPRESS
    })
    public @interface FileOperationType {}

    /** Unknown file operation type. */
    public static final int FILE_OPERATION_TYPE_UNKNOWN = 0;

    /** File operation type representing a copy and paste operation. */
    public static final int FILE_OPERATION_TYPE_COPY_AND_PASTE = 1;

    /** File operation type representing a move operation. */
    public static final int FILE_OPERATION_TYPE_MOVE = 2;

    /** File operation type representing a zip/compress/archive operation. */
    public static final int FILE_OPERATION_TYPE_COMPRESS = 3;

    private final @NonNull Uri mSource;
    private final @NonNull Uri mDestination;
    private final @FileOperationType int mFileOperationType;

    private CheckContentUriOperationParams(Builder builder) {
        mSource = builder.mSource;
        mDestination = builder.mDestination;
        mFileOperationType = builder.mFileOperationType;
    }

    private CheckContentUriOperationParams(Parcel in) {
        mSource = Uri.CREATOR.createFromParcel(in);
        mDestination = Uri.CREATOR.createFromParcel(in);
        mFileOperationType = in.readInt();
    }

    /**
     * Returns the source content URI.
     *
     * @return The source content URI.
     */
    @NonNull
    public Uri getSource() {
        return mSource;
    }

    /**
     * Returns the destination content URI.
     *
     * @return The destination content URI.
     */
    @NonNull
    public Uri getDestination() {
        return mDestination;
    }

    /**
     * Returns the file operation type.
     *
     * @return One of values in {@link FileOperationType}.
     */
    @FileOperationType
    public int getFileOperationType() {
        return mFileOperationType;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CheckContentUriOperationParams that = (CheckContentUriOperationParams) o;
        return mSource.equals(that.mSource)
                && mDestination.equals(that.mDestination)
                && mFileOperationType == that.mFileOperationType;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSource, mDestination, mFileOperationType);
    }

    @Override
    public String toString() {
        return "CheckContentUriOperationParams{"
                + "mSource="
                + mSource
                + ", mDestination="
                + mDestination
                + ", mFileOperationType="
                + mFileOperationType
                + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        mSource.writeToParcel(dest, flags);
        mDestination.writeToParcel(dest, flags);
        dest.writeInt(mFileOperationType);
    }

    /**
     * Creates a new builder for {@link CheckContentUriOperationParams}.
     *
     * @param source The source content URI. In case of a file copy and paste operation, this is the
     *     content URI of the file being copied.
     * @param destination The destination content URI. In case of a file copy and paste operation,
     *     this is the content URI of the file being pasted to.
     * @return This builder.
     */
    @NonNull
    public static Builder builder(@NonNull Uri source, @NonNull Uri destination) {
        return new Builder(source, destination);
    }

    @NonNull
    public static final Parcelable.Creator<CheckContentUriOperationParams> CREATOR =
            new Parcelable.Creator<CheckContentUriOperationParams>() {
                @Override
                public CheckContentUriOperationParams createFromParcel(Parcel in) {
                    return new CheckContentUriOperationParams(in);
                }

                @Override
                public CheckContentUriOperationParams[] newArray(int size) {
                    return new CheckContentUriOperationParams[size];
                }
            };

    /** Builder for {@link CheckContentUriOperationParams}. */
    public static final class Builder {
        private final @NonNull Uri mSource;
        private final @NonNull Uri mDestination;
        private @FileOperationType int mFileOperationType = FILE_OPERATION_TYPE_UNKNOWN;

        private Builder(@NonNull Uri source, @NonNull Uri destination) {
            mSource = Objects.requireNonNull(source, "source must not be null");
            mDestination = Objects.requireNonNull(destination, "destination must not be null");
        }

        /**
         * Sets the file operation type.
         *
         * @param fileOperationType One of values in {@link FileOperationType}.
         * @return This builder.
         */
        @NonNull
        public Builder setFileOperationType(@FileOperationType int fileOperationType) {
            mFileOperationType = fileOperationType;
            return this;
        }

        /**
         * Builds the {@link CheckContentUriOperationParams}.
         *
         * @return The built options.
         */
        @NonNull
        public CheckContentUriOperationParams build() {
            return new CheckContentUriOperationParams(this);
        }
    }
}
