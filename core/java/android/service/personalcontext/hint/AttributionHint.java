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

package android.service.personalcontext.hint;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;

/**
 * A hint representing a request to show attribution information for an insight.
 *
 * This contains a single {@link ContextInsight} for which attribution information should be shown.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class AttributionHint extends ContextHint {
    private static final String KEY_INSIGHT = "insight";

    private final ContextInsight mInsight;

    /**
     * Internal constructor only for use by {@link ContextHint#createHintFromBundle(Bundle)}.
     */
    AttributionHint(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                baseParams,
                requireNonNull(ContextInsight.createInsightFromBundle(
                        bundle.getBundle(KEY_INSIGHT))));
    }

    /** Public to aid in conversions between service and app package types. */
    @Hide
    public AttributionHint(
            @NonNull ConstructorParams baseParams,
            @NonNull ContextInsight insight) {
        super(baseParams);
        mInsight = insight;
    }

    /** Internal constructor only for use by {@link ContextHint#readFromParcel}. */
    AttributionHint(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(
                baseParams,
                requireNonNull(src.readParcelable(null, ContextInsightWrapper.class))
                        .getContextInsight());
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
        dest.writeParcelable(new ContextInsightWrapper(mInsight), flags);
    }

    @Override
    @HintType
    int getHintType() {
        return HINT_TYPE_ATTRIBUTION;
    }

    /**
     * Returns the insight contained within this hint.
     */
    @NonNull
    public ContextInsight getInsight() {
        return mInsight;
    }

    @NonNull
    @Override
    Bundle toBundleImpl() {
        Bundle result = new Bundle();
        result.putBundle(KEY_INSIGHT, mInsight.toBundle());
        return result;
    }

    @Override
    public String toString() {
        return super.toString() + ";" + mInsight;
    }

    /**
     * Creates a new {@link AttributionHint}.
     *
     * @param insight the {@link ContextInsight} to include (required)
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public AttributionHint(@NonNull ContextInsight insight) {
        this(
                new ConstructorParams.Builder().build(),
                requireNonNull(insight, "insight must not be null"));
    }
}
