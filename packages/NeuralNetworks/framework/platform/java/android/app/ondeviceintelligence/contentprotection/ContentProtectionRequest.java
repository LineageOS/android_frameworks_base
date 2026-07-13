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

package android.app.ondeviceintelligence.contentprotection;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.Content;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;

import java.io.IOException;
import java.util.Objects;

/**
 * Represents a request containing the content to be scanned to identify if the content
 * contains sensitive user data.
 * Clients should instantiate this class with the content they wish to scan and pass it to
 * {@link ContentProtectionModel#scanContent}.
 *
 * <p>Example usage:
 * <pre>{@code
 * Content content = ...; // construct content
 * ContentProtectionRequest request = new ContentProtectionRequest(content);
 * model.scanContent(request, executor, callback);
 * }</pre>
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
public final class ContentProtectionRequest implements Parcelable, AutoCloseable {

    private final @NonNull Content mContent;
    private final @Nullable PersistableBundle mRequestOptions;

    /**
     * Constructs a new {@link ContentProtectionRequest} with the given content.
     *
     * <p><strong>Note:</strong> Closing this request will also close the associated
     * {@link Content} object.
     *
     * @param content The content to scan.
     */
    public ContentProtectionRequest(@NonNull Content content) {
        this(content, null);
    }

    private ContentProtectionRequest(
            @NonNull Content content, @Nullable PersistableBundle requestOptions) {
        mContent = Objects.requireNonNull(content);
        mRequestOptions = requestOptions;
    }

    /**
     * Returns the content to be scanned.
     */
    @NonNull
    public Content getContent() {
        return mContent;
    }

    /**
     * Returns the options configuring the request.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public PersistableBundle getRequestOptions() {
        return mRequestOptions != null ? mRequestOptions : PersistableBundle.EMPTY;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mContent, flags);
        dest.writeTypedObject(mRequestOptions, flags);
    }

    public static final @NonNull Creator<ContentProtectionRequest> CREATOR =
            new Creator<ContentProtectionRequest>() {
                @Override
                public ContentProtectionRequest createFromParcel(Parcel in) {
                    return new ContentProtectionRequest(in);
                }

                @Override
                public ContentProtectionRequest[] newArray(int size) {
                    return new ContentProtectionRequest[size];
                }
            };

    private ContentProtectionRequest(Parcel in) {
        mContent = Objects.requireNonNull(in.readTypedObject(Content.CREATOR));
        mRequestOptions = in.readTypedObject(PersistableBundle.CREATOR);
    }

    /**
     * Closes this request and the underlying {@link Content}.
     *
     * @throws IOException if an I/O error occurs.
     */
    @Override
    public void close() throws IOException {
        mContent.close();
    }

    /**
     * Builder for {@link ProtectionRequest}.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public static final class Builder {
        private final Content mContent;
        private PersistableBundle mRequestOptions = PersistableBundle.EMPTY;

        /**
         * Creates a new builder with the given content.
         *
         * @param content The content to scan.
         */
        public Builder(@NonNull Content content) {
            mContent = Objects.requireNonNull(content);
        }

        /**
         * Sets the options configuring the scan request.
         *
         * @param requestOptions The options bundle.
         * @return This builder.
         */
        @NonNull
        public Builder setRequestOptions(@NonNull PersistableBundle requestOptions) {
            mRequestOptions = Objects.requireNonNull(requestOptions);
            return this;
        }

        /**
         * Builds the {@link ContentProtectionRequest}.
         *
         * @return The built request.
         */
        @NonNull
        public ContentProtectionRequest build() {
            return new ContentProtectionRequest(mContent, mRequestOptions);
        }
    }
}
