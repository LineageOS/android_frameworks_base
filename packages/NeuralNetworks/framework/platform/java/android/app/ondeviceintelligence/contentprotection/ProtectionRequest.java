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
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.Content;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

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
 * ProtectionRequest request = new ProtectionRequest(content);
 * model.scanContent(request, executor, callback);
 * }</pre>
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
public final class ProtectionRequest implements Parcelable, AutoCloseable {

    private final @NonNull Content mContent;

    /**
     * Constructs a new {@link ProtectionRequest} with the given content.
     *
     * @param content The content to scan.
     */
    public ProtectionRequest(@NonNull Content content) {
        mContent = Objects.requireNonNull(content);
    }

    /**
     * Returns the content to be scanned.
     */
    @NonNull
    public Content getContent() {
        return mContent;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mContent, flags);
    }

    public static final @NonNull Creator<ProtectionRequest> CREATOR =
            new Creator<ProtectionRequest>() {
                @Override
                public ProtectionRequest createFromParcel(Parcel in) {
                    return new ProtectionRequest(in);
                }

                @Override
                public ProtectionRequest[] newArray(int size) {
                    return new ProtectionRequest[size];
                }
            };

    private ProtectionRequest(Parcel in) {
        mContent = Objects.requireNonNull(in.readTypedObject(Content.CREATOR));
    }

    @Override
    public void close() throws IOException {
        mContent.close();
    }
}
