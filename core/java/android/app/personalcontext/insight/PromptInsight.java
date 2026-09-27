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
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.PendingIntent;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

import java.util.Objects;

/**
 * An insight that acts as a stand-in for data that will be provided on-demand by the understander
 * during disambiguation.
 *
 * <p>Some renderers will accept a PromptInsight as a placeholder instead of the final insight. When
 * the user interacts with the PromptInsight (e.g. tapping on it), the renderer will ask the
 * understander to disambiguate the insight. At this point the understander can present a UI to the
 * user. Once the understander has finished dismabiguating, the resulting insight will be delivered
 * to the renderer to handle in its place.
 *
 * <p>A {@link PromptInsight} must have display information to show to the user. It may also include
 * a count of items the user can expect to see during that disambiguation step .
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 * context service and the role that insights play in it.
 */

@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class PromptInsight extends ContextInsight {
    private static final String KEY_DISPLAY_DETAILS = "key_display_details";
    private static final String KEY_COUNT = "key_count";
    private static final String KEY_PROMPT_INTENT = "key_prompt_intent";

    private final InsightDisplayDetails mDisplayDetails;
    private final int mCount;
    private final PendingIntent mPromptIntent;

    /** Private constructor used by {@link Builder}. */
    @Hide
    PromptInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails,
            int count,
            @Nullable PendingIntent promptIntent) {
        super(requireNonNull(baseParams));
        mDisplayDetails = requireNonNull(displayDetails);
        mCount = count;
        mPromptIntent = promptIntent;
    }

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}.
     */
    PromptInsight(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                requireNonNull(baseParams),
                requireNonNull(
                        bundle.getParcelable(KEY_DISPLAY_DETAILS, InsightDisplayDetails.class)),
                bundle.getInt(KEY_COUNT, -1),
                bundle.getParcelable(KEY_PROMPT_INTENT, PendingIntent.class));
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    PromptInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull Parcel src) {
        this(
                baseParams,
                requireNonNull(src.readParcelable(null, InsightDisplayDetails.class)),
                src.readInt(),
                src.readTypedObject(PendingIntent.CREATOR));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        dest.writeParcelable(mDisplayDetails, flags);
        dest.writeInt(mCount);
        dest.writeTypedObject(mPromptIntent, flags);
    }

    @NonNull
    @Override
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle b = new Bundle();
        b.putParcelable(KEY_DISPLAY_DETAILS, mDisplayDetails);
        b.putInt(KEY_COUNT, mCount);
        if (mPromptIntent != null) {
            b.putParcelable(KEY_PROMPT_INTENT, mPromptIntent);
        }
        return b;
    }

    /** Returns the {@link InsightDisplayDetails} of this insight. */
    @NonNull
    public InsightDisplayDetails getDetails() {
        return mDisplayDetails;
    }

    /** Returns a boolean indicating if a count was provided. */
    public boolean hasCount() {
        return mCount > 0;
    }

    /**
     * Gets a count of the number of options that will be presented. If {@link #hasCount()} returns
     * {@code false} then the value of this is meaningless.
     */
    public int getCount() {
        return mCount;
    }

    /** Returns the {@link PendingIntent} to launch when the user interacts with the prompt. */
    @Nullable
    public PendingIntent getPromptIntent() {
        return mPromptIntent;
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_PROMPT;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof PromptInsight that)) return false;
        if (!super.equals(o)) return false;
        return Objects.equals(mDisplayDetails, that.mDisplayDetails)
                && mCount == that.mCount
                && Objects.equals(mPromptIntent, that.mPromptIntent);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mDisplayDetails, mCount, mPromptIntent);
    }

    @Override
    public String toString() {
        return "PromptInsight{"
                + "mDisplayDetails="
                + mDisplayDetails
                + ", mCount="
                + mCount
                + ", mPromptIntent="
                + mPromptIntent
                + ", super="
                + super.toString()
                + "}";
    }

    /**
     * Builder for {@link PromptInsight}.
     */
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final InsightDisplayDetails mDisplayDetails;
        private int mCount = -1;
        private PendingIntent mPromptIntent;

        /**
         * Creates a new builder for a {@link PromptInsight}.
         *
         * @param displayDetails the display details of the insight.
         */
        public Builder(@NonNull InsightDisplayDetails displayDetails) {
            mDisplayDetails = requireNonNull(displayDetails);
        }

        /**
         * Sets the number of options that will be prompted if known ahead of time. By default,
         * there will be no count provided. If provided, it must be greater than 0.
         */
        @NonNull
        public Builder setCount(int count) {
            if (count <= 0) throw new IllegalArgumentException("count must be positive");

            mCount = count;
            return this;
        }

        /**
         * Clears the count.
         */
        @NonNull
        public Builder clearCount() {
            mCount = -1;
            return this;
        }

        /**
         * Sets the {@link PendingIntent} to launch when the user interacts with the prompt.
         */
        @NonNull
        public Builder setPromptIntent(@Nullable PendingIntent promptIntent) {
            mPromptIntent = promptIntent;
            return this;
        }

        /** Sets branding to show the source of this insight. */
        @NonNull
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public Builder setBranding(@NonNull InsightBranding branding) {
            mBaseBuilder.setBranding(branding);
            return this;
        }

        /** Builds the {@link PromptInsight}. */
        @NonNull
        public PromptInsight build() {
            return new PromptInsight(mBaseBuilder.build(), mDisplayDetails, mCount, mPromptIntent);
        }
    }
}
