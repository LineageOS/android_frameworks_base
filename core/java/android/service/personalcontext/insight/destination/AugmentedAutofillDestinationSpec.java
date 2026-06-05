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

package android.service.personalcontext.insight.destination;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.service.autofill.Dataset;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.ListInsight;
import android.text.TextUtils;

/**
 * Destination spec for augmented autofill insights.
 *
 * <p>This destination expects a single {@link ListInsight} that contains {@link BundleInsight}s.
 * Each {@link BundleInsight} represents a single autofill suggestion and must contain a {@link
 * #KEY_DISPLAY_DETAILS} with a non-empty title. Other keys are optional.
 */
@Hide
public final class AugmentedAutofillDestinationSpec extends DestinationSpec {
    public static final AugmentedAutofillDestinationSpec INSTANCE =
            new AugmentedAutofillDestinationSpec();

    /**
     * Required {@link InsightDisplayDetails} key for the suggestion. This contains the visual
     * elements of the suggestion (title, subtitle, icon, content description). If this key is
     * missing, or if it doesn't contain a title, the suggestion will be ignored by the renderer.
     */
    public static final String KEY_DISPLAY_DETAILS = "displayDetails";

    /**
     * Optional string array key containing hints to be passed into the inline suggestions UI. These
     * hints are read by the keyboard and used to customize the presentation of the suggestion.
     */
    public static final String KEY_INLINE_SUGGESTIONS_HINTS = "inlineSuggestionHints";

    /**
     * Optional string key to set a custom ID on the {@link Dataset} generated from the insight. If
     * not specified, the {@link ContextInsight#getInsightId()} will be used as the dataset ID.
     */
    public static final String KEY_DATASET_ID = "datasetId";

    /**
     * Optional {@link android.app.PendingIntent} key for authentication. If provided, clicking the
     * suggestion will trigger this intent to authenticate the user before filling.
     */
    public static final String KEY_AUTHENTICATION = "authentication";

    private AugmentedAutofillDestinationSpec() {
        super(DESTINATION_SPEC_TYPE_AUGMENTED_AUTOFILL);
    }

    /**
     * Validates that the given insight has the expected format for this destination.
     *
     * @return {@code true} if the insight is valid for this of destination
     */
    @Override
    public boolean validate(@NonNull ContextInsight insight) {
        // Verify that the top-level insight is a ListInsight.
        if (!(insight instanceof ListInsight)) {
            return false;
        }

        // Verify that each child insight is a BundleInsight with the required keys.
        for (ContextInsight child : ((ListInsight) insight).getInsights()) {
            if (!(child instanceof BundleInsight bundleInsight)) {
                return false;
            }
            InsightDisplayDetails displayDetails =
                    bundleInsight
                            .getDataBundle()
                            .getParcelable(KEY_DISPLAY_DETAILS, InsightDisplayDetails.class);
            if (displayDetails == null) {
                return false;
            }
            if (TextUtils.isEmpty(displayDetails.getTitle())) {
                // Title is required for autofill suggestions.
                return false;
            }
        }

        return true;
    }
}
