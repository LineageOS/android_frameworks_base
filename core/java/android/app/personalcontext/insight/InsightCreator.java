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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.app.personalcontext.Token;
import android.app.personalcontext.hint.PublishedContextHint;
import android.app.personalcontext.insight.interaction.AttributionDetails;
import android.os.Bundle;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Helper bridge to instantiate {@link ContextInsight} subclasses from outside the package. */
@Hide
public final class InsightCreator {
    private InsightCreator() {}

    /** Exposes ActionableInsight constructor. */
    @NonNull
    public static ActionableInsight createActionableInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightActionDetails actionDetails,
            @NonNull InsightDisplayDetails displayDetails) {
        return new ActionableInsight(baseParams, actionDetails, displayDetails);
    }

    /** Exposes AugmentedAutofillInsight constructor. */
    @NonNull
    public static AugmentedAutofillInsight createAugmentedAutofillInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull List<AugmentedAutofillOptionInsight> insights) {
        return new AugmentedAutofillInsight(baseParams, insights);
    }

    /** Exposes AugmentedAutofillOptionInsight constructor. */
    @NonNull
    public static AugmentedAutofillOptionInsight createAugmentedAutofillOptionInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails,
            @NonNull List<String> inlineSuggestionHints) {
        return new AugmentedAutofillOptionInsight(
                baseParams, displayDetails, inlineSuggestionHints);
    }

    /** Exposes BundleInsight constructor. */
    @NonNull
    public static BundleInsight createBundleInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull String insightTypeName,
            @NonNull Bundle data) {
        return new BundleInsight(baseParams, insightTypeName, data);
    }

    /** Exposes DisplayInsight constructor. */
    @NonNull
    public static DisplayInsight createDisplayInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails) {
        return new DisplayInsight(baseParams, displayDetails);
    }

    /** Exposes HintInvalidationInsight constructor. */
    @NonNull
    public static HintInvalidationInsight createHintInvalidationInsight(
            @NonNull ContextInsight.ConstructorParams baseParams) {
        return new HintInvalidationInsight(baseParams);
    }

    /** Exposes InsightCollection constructor. */
    @NonNull
    public static InsightCollection createInsightCollection(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull Collection<ContextInsight> insights) {
        return new InsightCollection(baseParams, insights);
    }

    /** Exposes ListInsight constructor. */
    @NonNull
    public static ListInsight createListInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull List<ContextInsight> insights) {
        return new ListInsight(baseParams, insights);
    }

    /** Exposes MapInsight constructor. */
    @NonNull
    public static MapInsight createMapInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull Map<String, ContextInsight> insights) {
        return new MapInsight(baseParams, insights);
    }

    /** Exposes NoResultInsight constructor. */
    @NonNull
    public static NoResultInsight createNoResultInsight(
            @NonNull ContextInsight.ConstructorParams baseParams) {
        return new NoResultInsight(baseParams);
    }

    /** Exposes NotificationInsight constructor. */
    @NonNull
    public static NotificationInsight createNotificationInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull List<ContextInsight> insights) {
        return new NotificationInsight(baseParams, insights);
    }

    /** Exposes PromptInsight constructor. */
    @NonNull
    public static PromptInsight createPromptInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightDisplayDetails displayDetails,
            int count,
            @Nullable PendingIntent promptIntent) {
        return new PromptInsight(baseParams, displayDetails, count, promptIntent);
    }

    /** Exposes ScreenWhisperAutofillInsight constructor. */
    @NonNull
    public static ScreenWhisperAutofillInsight createScreenWhisperAutofillInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull ContextInsight childInsight) {
        return new ScreenWhisperAutofillInsight(baseParams, childInsight);
    }

    /** Exposes ScreenWhisperInsight constructor. */
    @NonNull
    public static ScreenWhisperInsight createScreenWhisperInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull ContextInsight childInsight) {
        return new ScreenWhisperInsight(baseParams, childInsight);
    }

    /** Exposes TextClassificationInsight constructor. */
    @NonNull
    public static TextClassificationInsight createTextClassificationInsight(
            @NonNull ContextInsight.ConstructorParams baseParams,
            @NonNull InsightActionDetails actionDetails,
            @NonNull InsightDisplayDetails displayDetails) {
        return new TextClassificationInsight(baseParams, actionDetails, displayDetails);
    }

    /** Exposes ConstructorParams constructor. */
    @NonNull
    public static ContextInsight.ConstructorParams createConstructorParams(
            @NonNull UUID id,
            @NonNull Collection<PublishedContextHint> originHints,
            @NonNull Collection<Token> tokens,
            @NonNull java.time.Instant creationTime,
            @Nullable InsightBranding branding,
            @Nullable AttributionDetails attributionDetails,
            @Nullable UUID publisherComponentId,
            @NonNull java.time.Instant publishedTimestamp) {
        return ContextInsight.createConstructorParams(
                id,
                originHints,
                tokens,
                creationTime,
                branding,
                attributionDetails,
                publisherComponentId,
                publishedTimestamp);
    }
}
