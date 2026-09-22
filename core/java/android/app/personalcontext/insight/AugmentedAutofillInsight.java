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

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An insight that provides results for augmented autofill. Each AugmentedAutofillOptionInsight is
 * shown as an inline autofill suggestion in the IME.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 *     context service and the role that insights play in it.
 * @see android.service.personalcontext.hint.AutofillInlineRequestHint for information about
 *     autofill requests.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class AugmentedAutofillInsight extends ContextInsight {
    private static final String KEY_INSIGHTS = "insights";

    private final List<AugmentedAutofillOptionInsight> mInsights;

    /**
     * Constructs an instance of {@link AugmentedAutofillInsight} from the given list of option
     * insights.
     */
    public AugmentedAutofillInsight(@NonNull List<AugmentedAutofillOptionInsight> insights) {
        super(new ConstructorParams.Builder().build());
        mInsights = requireNonNull(insights);
    }

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}.
     */
    AugmentedAutofillInsight(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                baseParams,
                ContextInsightWrapper.unwrapList(
                        List.of(
                                bundle.getParcelableArray(
                                        KEY_INSIGHTS, ContextInsightWrapper.class)),
                        AugmentedAutofillOptionInsight.class));
    }

    @Hide
    AugmentedAutofillInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull List<AugmentedAutofillOptionInsight> insights) {
        super(baseParams);
        mInsights = Collections.unmodifiableList(insights);
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    AugmentedAutofillInsight(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(baseParams, readInsightsFromParcel(src, AugmentedAutofillOptionInsight.class));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        writeInsightsToParcel(mInsights, dest, flags, includeHints);
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_AUGMENTED_AUTOFILL;
    }

    /** Returns the insights inside the list. */
    @NonNull
    public List<AugmentedAutofillOptionInsight> getChildInsights() {
        return mInsights;
    }

    @Override
    @NonNull
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle result = new Bundle();
        result.putParcelableArray(
                KEY_INSIGHTS,
                ContextInsightWrapper.wrapList(mInsights).toArray(new ContextInsightWrapper[0]));
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AugmentedAutofillInsight that)) return false;
        if (!super.equals(o)) return false;
        return mInsights.equals(that.mInsights);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mInsights);
    }

    @Override
    public String toString() {
        return "AugmentedAutofillInsight{" + "mInsights=" + mInsights + '}';
    }
}
