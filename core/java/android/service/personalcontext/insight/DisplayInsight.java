/*
 * Copyright 2025 The Android Open Source Project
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

package android.service.personalcontext.insight;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.service.personalcontext.Token;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.PublishedContextHint;

import java.util.Objects;

/**
 * An insight that contains information for display purposes with no particular action associated.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 *     context service and the role that insights play in it.
 */
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
@SystemApi
public final class DisplayInsight extends ContextInsight {
    private static final String KEY_DISPLAY_DETAILS = "key_display_details";

    private final InsightDisplayDetails mDisplayDetails;

    /**
     * Creates an instance of {@link DisplayInsight} from the given display details and branding.
     */
    public DisplayInsight(
            @NonNull InsightDisplayDetails displayDetails,
            @Nullable InsightBranding branding) {
        super(new ContextInsight.ConstructorParams.Builder().setBranding(branding).build());
        mDisplayDetails = requireNonNull(displayDetails);
    }

    /** Constructor to facilitate conversion between app and service counterparts. */
    @Hide
    DisplayInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails) {
        super(requireNonNull(baseParams));
        mDisplayDetails = requireNonNull(displayDetails);
    }

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}.
     */
    DisplayInsight(@NonNull ContextInsight.ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                requireNonNull(baseParams),
                requireNonNull(
                        bundle.getParcelable(KEY_DISPLAY_DETAILS, InsightDisplayDetails.class)));
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    DisplayInsight(@NonNull ContextInsight.ConstructorParams baseParams, @NonNull Parcel src) {
        this(baseParams, requireNonNull(src.readParcelable(null, InsightDisplayDetails.class)));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        dest.writeParcelable(mDisplayDetails, flags);
    }

    @NonNull
    @Override
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle b = new Bundle();
        b.putParcelable(KEY_DISPLAY_DETAILS, mDisplayDetails);
        return b;
    }

    /** Returns the {@link InsightDisplayDetails} of this insight. */
    @NonNull
    public InsightDisplayDetails getDetails() {
        return mDisplayDetails;
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_DISPLAY;
    }

    @Hide
    @Override
    public void accept(@NonNull InsightVisitor visitor, int index) {
        visitor.visit(this, index);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DisplayInsight that)) return false;
        if (!super.equals(o)) return false;
        return Objects.equals(mDisplayDetails, that.mDisplayDetails);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mDisplayDetails);
    }

    @Override
    public String toString() {
        return "DisplayInsight{"
                + "mDisplayDetails="
                + mDisplayDetails
                + ", super="
                + super.toString()
                + "}";
    }

    /**
     * Builder for {@link DisplayInsight}.
     *
     * @deprecated use the {@link DisplayInsight} constructor instead.
     */
    @Deprecated
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final InsightDisplayDetails mDisplayDetails;

        /**
         * Creates a new builder for a display insight. By default, no hints are present. They can
         * be added using {@link #addOriginHint(PublishedContextHint)}.
         *
         * @param displayDetails the display details of the insight.
         */
        public Builder(@NonNull InsightDisplayDetails displayDetails) {
            mDisplayDetails = requireNonNull(displayDetails);
        }

        /**
         * Adds an origin {@link ContextHint} to the resulting {@link DisplayInsight}. This hint
         * will be used in determining how the insight should be delivered based on present {@link
         * android.service.personalcontext.RenderToken}. It can also be potentially used to
         * determine how the insight was formulated (attribution).
         *
         * @param hint the origin {@link ContextHint} to add
         * @deprecated origin hints will be removed in a future version.
         */
        @Deprecated
        @NonNull
        public Builder addOriginHint(@NonNull PublishedContextHint hint) {
            mBaseBuilder.addOriginHint(requireNonNull(hint));
            return this;
        }


        /**
         * Adds a token to the resulting {@link ContextInsight}.
         *
         * @param token the token to add
         * @deprecated tokens are no longer used.
         */
        @Deprecated
        @NonNull
        public Builder addToken(@NonNull Token token) {
            mBaseBuilder.addToken(requireNonNull(token));
            return this;
        }

        /** Builds the {@link DisplayInsight}. */
        @NonNull
        public DisplayInsight build() {
            return new DisplayInsight(mBaseBuilder.build(), mDisplayDetails);
        }
    }
}
