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

package android.app.personalcontext.understander;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Request details for displaying attribution information.
 */
@Hide
public final class AttributionRequest implements Parcelable {

    private final ContextInsight mSource;

    /**
     * Creates a new {@link AttributionRequest} with the given source insight.
     */
    public AttributionRequest(@NonNull ContextInsight source) {
        mSource = Objects.requireNonNull(source, "source must not be null");
    }

    private AttributionRequest(Parcel in) {
        mSource = ContextInsightWrapper.CREATOR.createFromParcel(in).getContextInsight();
    }

    /**
     * Returns the source {@link ContextInsight} that this attribution request is for.
     */
    @NonNull
    public ContextInsight getSource() {
        return mSource;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        new ContextInsightWrapper(mSource).writeToParcel(dest, flags);
    }

    @NonNull
    public static final Creator<AttributionRequest> CREATOR =
            new Creator<>() {
                @Override
                public AttributionRequest createFromParcel(Parcel source) {
                    return new AttributionRequest(source);
                }

                @Override
                public AttributionRequest[] newArray(int size) {
                    return new AttributionRequest[size];
                }
            };
}
