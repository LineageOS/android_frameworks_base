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

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Request details for user feedback. {@link FeedbackRequest} is provided to the understander's
 * feedback activity by being set as the
 * {@link android.service.personalcontext.PersonalContextManager#EXTRA_FEEDBACK_REQUEST} on the
 * provided {@link android.app.PendingIntent}. The properties retrieved by
 * {@link #getProperties()} contain details about initial feedback and other context of the
 * feedback initiation.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class FeedbackRequest implements Parcelable {

    @Hide
    @IntDef(flag = true, prefix = { "FEEDBACK_PROPERTY_" }, value = {
            FEEDBACK_PROPERTY_UNKNOWN,
            FEEDBACK_PROPERTY_POSITIVE,
            FEEDBACK_PROPERTY_NEGATIVE,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface FeedbackProperty {}

    /** Unknown feedback property. */
    public static final int FEEDBACK_PROPERTY_UNKNOWN = 0;

    /**
     * Positive feedback property. Indicates that the user has provided positive feedback,
     * signifying that the personal context insight was helpful or correct.
     *
     * <p>This property is mutually exclusive with {@link #FEEDBACK_PROPERTY_NEGATIVE}.
     */
    public static final int FEEDBACK_PROPERTY_POSITIVE = 1 << 0;

    /**
     * Negative feedback property. Indicates that the user has provided negative feedback,
     * signifying that the personal context insight was unhelpful or incorrect.
     *
     * <p>This property is mutually exclusive with {@link #FEEDBACK_PROPERTY_POSITIVE}.
     */
    public static final int FEEDBACK_PROPERTY_NEGATIVE = 1 << 1;

    private final ContextInsight mSource;
    private final @FeedbackProperty int mProperties;

    /**
     * Creates a new {@link FeedbackRequest} with the given source and properties.
     */
    public FeedbackRequest(@NonNull ContextInsight source, @FeedbackProperty int properties) {
        if ((properties & FEEDBACK_PROPERTY_POSITIVE) != 0
                && (properties & FEEDBACK_PROPERTY_NEGATIVE) != 0) {
            throw new IllegalArgumentException(
                    "Cannot set both positive and negative feedback properties");
        }
        mSource = source;
        mProperties = properties;
    }

    private FeedbackRequest(Parcel in) {
        mSource = ContextInsightWrapper.CREATOR.createFromParcel(in).getContextInsight();
        mProperties = in.readInt();
    }

    /**
     * Returns the source {@link ContextInsight} that this feedback request is for.
     */
    @NonNull
    public ContextInsight getSource() {
        return mSource;
    }

    /**
     * Returns the set of feedback property flags for this request.
     *
     * @return a flag set composed of {@link FeedbackProperty} flags.
     */
    public @FeedbackProperty int getProperties() {
        return mProperties;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        FeedbackRequest that = (FeedbackRequest) o;
        return getProperties() == that.getProperties()
                && Objects.equals(getSource(), that.getSource());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getSource(), getProperties());
    }

    @Override
    public String toString() {
        return "FeedbackRequest{mSource=" + mSource + ", mProperties=" + mProperties + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        new ContextInsightWrapper(mSource).writeToParcel(dest, flags);
        dest.writeInt(mProperties);
    }

    @NonNull
    public static final Creator<FeedbackRequest> CREATOR =
            new Creator<>() {
                @Override
                public FeedbackRequest createFromParcel(Parcel source) {
                    return new FeedbackRequest(source);
                }

                @Override
                public FeedbackRequest[] newArray(int size) {
                    return new FeedbackRequest[size];
                }
            };
}
