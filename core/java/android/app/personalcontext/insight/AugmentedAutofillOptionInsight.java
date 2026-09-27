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
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An insight that contains a single option for {@link AugmentedAutofillInsight}.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 *     context service and the role that insights play in it.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class AugmentedAutofillOptionInsight extends ContextInsight {
    private static final String KEY_DISPLAY_DETAILS = "key_display_details";
    private static final String KEY_INLINE_SUGGESTION_HINTS = "key_inline_suggestion_hints";

    private final InsightDisplayDetails mDisplayDetails;
    private final List<String> mInlineSuggestionHints;

    /** Private constructor used by {@link Builder}. */
    @Hide
    AugmentedAutofillOptionInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails,
            @NonNull List<String> inlineSuggestionHints) {
        super(requireNonNull(baseParams));
        mDisplayDetails = requireNonNull(displayDetails);
        mInlineSuggestionHints = Collections.unmodifiableList(inlineSuggestionHints);
    }

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}.
     */
    AugmentedAutofillOptionInsight(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                requireNonNull(baseParams),
                requireNonNull(
                        bundle.getParcelable(KEY_DISPLAY_DETAILS, InsightDisplayDetails.class)),
                bundle.getStringArrayList(KEY_INLINE_SUGGESTION_HINTS));
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    AugmentedAutofillOptionInsight(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(
                baseParams,
                requireNonNull(src.readParcelable(null, InsightDisplayDetails.class)),
                List.of(requireNonNull(src.readStringArray())));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        dest.writeParcelable(mDisplayDetails, flags);
        dest.writeStringArray(mInlineSuggestionHints.toArray(new String[0]));
    }

    @NonNull
    @Override
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle b = new Bundle();
        b.putParcelable(KEY_DISPLAY_DETAILS, mDisplayDetails);
        b.putStringArrayList(KEY_INLINE_SUGGESTION_HINTS, new ArrayList<>(mInlineSuggestionHints));
        return b;
    }

    /** Returns the {@link InsightDisplayDetails} of this insight. */
    @NonNull
    public InsightDisplayDetails getDetails() {
        return mDisplayDetails;
    }

    /** Returns the list of inline suggestion hints. */
    @NonNull
    public List<String> getInlineSuggestionHints() {
        return mInlineSuggestionHints;
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_AUGMENTED_AUTOFILL_OPTION;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof AugmentedAutofillOptionInsight that)) return false;
        if (!super.equals(o)) return false;
        return Objects.equals(mDisplayDetails, that.mDisplayDetails)
                && Objects.equals(mInlineSuggestionHints, that.mInlineSuggestionHints);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mDisplayDetails, mInlineSuggestionHints);
    }

    @Override
    public String toString() {
        return "AugmentedAutofillOptionInsight{"
                + "mDisplayDetails="
                + mDisplayDetails
                + ", mInlineSuggestionHints="
                + mInlineSuggestionHints
                + '}';
    }

    /** Builder for {@link AugmentedAutofillOptionInsight}. */
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final InsightDisplayDetails mDisplayDetails;
        private final List<String> mInlineSuggestionHints = new ArrayList<>();

        /**
         * Creates a new builder for a {@link AugmentedAutofillOptionInsight}.
         *
         * @param displayDetails the display details of the insight.
         */
        public Builder(@NonNull InsightDisplayDetails displayDetails) {
            mDisplayDetails = requireNonNull(displayDetails);
        }

        /**
         * Adds a hint to be passed into the inline suggestions UI. These hints are read by the
         * keyboard and used to customize the presentation of the suggestion.
         *
         * @param suggestionHint the inline suggestion hint to add
         */
        @NonNull
        public Builder addInlineSuggestionHint(@NonNull String suggestionHint) {
            mInlineSuggestionHints.add(suggestionHint);
            return this;
        }

        /** Builds the {@link AugmentedAutofillOptionInsight}. */
        @NonNull
        public AugmentedAutofillOptionInsight build() {
            return new AugmentedAutofillOptionInsight(
                    mBaseBuilder.build(), mDisplayDetails, mInlineSuggestionHints);
        }
    }
}
