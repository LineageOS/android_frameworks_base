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
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

import java.util.Objects;

/**
 * An insight that represents a text classification result. This insight is displayed as an action
 * in the context menu when a user selects text.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 *     context service and the role that insights play in it.
 * @see android.service.personalcontext.hint.TextClassificationHint for information about a text
 *     classification request.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class TextClassificationInsight extends ContextInsight {
    private static final String KEY_ACTION_DETAILS = "key_action_details";
    private static final String KEY_DISPLAY_DETAILS = "key_display_details";

    private final InsightActionDetails mActionDetails;
    private final InsightDisplayDetails mDisplayDetails;

    /**
     * Creates an instance of {@link TextClassificationInsight} from the given action and display
     * details.
     */
    public TextClassificationInsight(
            @NonNull InsightActionDetails actionDetails,
            @NonNull InsightDisplayDetails displayDetails) {
        super(new ContextInsight.ConstructorParams.Builder().build());
        mActionDetails = requireNonNull(actionDetails);
        mDisplayDetails = requireNonNull(displayDetails);
    }

    /** Private constructor. Used by the builder. */
    @Hide
    TextClassificationInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull InsightActionDetails actionDetails,
            @NonNull InsightDisplayDetails displayDetails) {
        super(baseParams);
        mActionDetails = actionDetails;
        mDisplayDetails = displayDetails;
    }

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}.
     */
    TextClassificationInsight(@NonNull ConstructorParams baseParams, @NonNull Bundle b) {
        this(
                baseParams,
                b.getParcelable(KEY_ACTION_DETAILS, InsightActionDetails.class),
                b.getParcelable(KEY_DISPLAY_DETAILS, InsightDisplayDetails.class));
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    TextClassificationInsight(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(
                baseParams,
                requireNonNull(src.readParcelable(null, InsightActionDetails.class)),
                requireNonNull(src.readParcelable(null, InsightDisplayDetails.class)));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        dest.writeParcelable(mActionDetails, flags);
        dest.writeParcelable(mDisplayDetails, flags);
    }

    @Override
    @NonNull
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle b = new Bundle();
        b.putParcelable(KEY_ACTION_DETAILS, mActionDetails);
        b.putParcelable(KEY_DISPLAY_DETAILS, mDisplayDetails);
        return b;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TextClassificationInsight)) return false;
        if (!super.equals(o)) return false;

        TextClassificationInsight that = (TextClassificationInsight) o;
        return Objects.equals(mActionDetails, that.mActionDetails)
                && Objects.equals(mDisplayDetails, that.mDisplayDetails);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mActionDetails, mDisplayDetails);
    }

    @Override
    public String toString() {
        return "ActionableInsight{"
                + "mDisplayDetails="
                + mDisplayDetails
                + ", mActionDetails="
                + mActionDetails
                + ", "
                + super.toString()
                + '}';
    }

    /** Returns the display details of the actionable insight. */
    @NonNull
    public InsightDisplayDetails getDisplayDetails() {
        return mDisplayDetails;
    }

    /**
     * Returns the action details of the actionable insight. Action details contain information
     * (such as an {@link Intent}) that can be used when the insight triggers.
     */
    @NonNull
    public InsightActionDetails getActionDetails() {
        return mActionDetails;
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_TEXT_CLASSIFICATION;
    }
}
