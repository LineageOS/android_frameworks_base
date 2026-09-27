/*
 * Copyright 2026 The Android Open Source Project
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

package android.app.personalcontext.insight;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import android.service.personalcontext.Flags;

import java.util.Objects;

/**
 * A request for a prompt to be displayed to the user.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class PromptRequest implements Parcelable {

    private final PromptInsight mPromptInsight;
    private final ResultReceiver mResultReceiver;

    /**
     * Creates a new {@link PromptRequest}.
     */
    @Hide
    public PromptRequest(
            @NonNull PromptInsight promptInsight,
            @NonNull ResultReceiver resultReceiver) {
        mPromptInsight = requireNonNull(promptInsight);
        mResultReceiver = requireNonNull(resultReceiver);
    }

    private PromptRequest(@NonNull Parcel in) {
        mPromptInsight = (PromptInsight) requireNonNull(
                in.readTypedObject(ContextInsightWrapper.CREATOR))
                .getContextInsight();
        mResultReceiver = requireNonNull(in.readTypedObject(ResultReceiver.CREATOR));
    }

    /**
     * Returns the {@link PromptInsight} associated with this request.
     */
    @NonNull
    public PromptInsight getPromptInsight() {
        return mPromptInsight;
    }

    /**
     * Returns the {@link ResultReceiver} associated with this request.
     */
    @NonNull
    @Hide
    public ResultReceiver getResultReceiver() {
        return mResultReceiver;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(new ContextInsightWrapper(mPromptInsight), flags);
        dest.writeTypedObject(mResultReceiver, flags);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PromptRequest that)) return false;
        return Objects.equals(mPromptInsight, that.mPromptInsight);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPromptInsight);
    }

    @Override
    public String toString() {
        return "PromptRequest{"
                + "mPromptInsight=" + mPromptInsight
                + ", mResultReceiver=" + mResultReceiver
                + '}';
    }

    @NonNull
    public static final Creator<PromptRequest> CREATOR = new Creator<PromptRequest>() {
        @Override
        public PromptRequest createFromParcel(Parcel in) {
            return new PromptRequest(in);
        }

        @Override
        public PromptRequest[] newArray(int size) {
            return new PromptRequest[size];
        }
    };
}
