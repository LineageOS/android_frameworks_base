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

package android.service.personalcontext.insight;

import android.annotation.Hide;
import android.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Utility class to convert between android.service.personalcontext.insight and
 * android.app.personalcontext.insight types.
 */
@Hide
public final class InsightConversionUtils {
    private InsightConversionUtils() {}

    private static android.app.personalcontext.insight.ContextInsight.ConstructorParams
            convertParamsToApp(ContextInsight insight) {
        final ArrayList<android.app.personalcontext.hint.PublishedContextHint>
                appHints = new ArrayList<>();
        for (android.service.personalcontext.hint.PublishedContextHint hint :
                insight.getOriginHints()) {
            appHints.add(android.service.personalcontext.hint.HintConversionUtils.toApp(hint));
        }

        final ArrayList<android.app.personalcontext.Token> appTokens =
                new ArrayList<>();
        for (android.service.personalcontext.Token t : insight.getTokens()) {
            appTokens.add(android.service.personalcontext.Token.toApp(t));
        }

        return android.app.personalcontext.insight.InsightCreator.createConstructorParams(
                insight.getInsightId(),
                appHints,
                appTokens,
                insight.getCreationTime(),
                toApp(insight.getBranding()),
                toApp(insight.getAttributionDetails()),
                insight.getPublisherComponentId(),
                insight.getPublishedTimestampInternal());
    }

    private static ContextInsight.ConstructorParams convertParamsToService(
            android.app.personalcontext.insight.ContextInsight insight) {
        final ArrayList<android.service.personalcontext.hint.PublishedContextHint>
                serviceHints = new ArrayList<>();
        for (android.app.personalcontext.hint.PublishedContextHint hint :
                insight.getOriginHints()) {
            serviceHints.add(
                    android.service.personalcontext.hint.HintConversionUtils.toService(hint));
        }

        final ArrayList<android.service.personalcontext.Token> serviceTokens =
                new ArrayList<>();
        for (android.app.personalcontext.Token t : insight.getTokens()) {
            serviceTokens.add(android.service.personalcontext.Token.toService(t));
        }

        return new ContextInsight.ConstructorParams(
                insight.getInsightId(),
                serviceHints,
                serviceTokens,
                insight.getCreationTime(),
                toService(insight.getBranding()),
                toService(insight.getAttributionDetails()),
                insight.getPublisherComponentId(),
                insight.getPublishedTimestampInternal());
    }

    /** Converts a service ContextInsight to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.ContextInsight toApp(
            @Nullable ContextInsight insight) {
        if (insight == null) {
            return null;
        }
        if (insight instanceof ActionableInsight actionable) {
            return android.app.personalcontext.insight.InsightCreator.createActionableInsight(
                    convertParamsToApp(actionable),
                    toApp(actionable.getActionDetails()),
                    toApp(actionable.getDisplayDetails()));
        }
        if (insight instanceof DisplayInsight display) {
            return android.app.personalcontext.insight.InsightCreator.createDisplayInsight(
                    convertParamsToApp(display), toApp(display.getDetails()));
        }
        if (insight instanceof BundleInsight bundle) {
            return android.app.personalcontext.insight.InsightCreator.createBundleInsight(
                    convertParamsToApp(bundle),
                    bundle.getInsightTypeName(),
                    bundle.getDataBundle());
        }
        if (insight instanceof ListInsight list) {
            final List<android.app.personalcontext.insight.ContextInsight> appInsights =
                    new ArrayList<>();
            for (ContextInsight child : list.getInsights()) {
                appInsights.add(toApp(child));
            }
            return android.app.personalcontext.insight.InsightCreator.createListInsight(
                    convertParamsToApp(list), appInsights);
        }
        if (insight instanceof MapInsight map) {
            final Map<String, android.app.personalcontext.insight.ContextInsight> appInsights =
                    new HashMap<>();
            for (Map.Entry<String, ContextInsight> entry : map.getInsights().entrySet()) {
                appInsights.put(entry.getKey(), toApp(entry.getValue()));
            }
            return android.app.personalcontext.insight.InsightCreator.createMapInsight(
                    convertParamsToApp(map), appInsights);
        }
        if (insight instanceof InsightCollection collection) {
            final List<android.app.personalcontext.insight.ContextInsight> appInsights =
                    new ArrayList<>();
            for (ContextInsight child : collection.getInsights()) {
                appInsights.add(toApp(child));
            }
            return android.app.personalcontext.insight.InsightCreator.createInsightCollection(
                    convertParamsToApp(collection), appInsights);
        }
        if (insight instanceof NotificationInsight notification) {
            final List<android.app.personalcontext.insight.ContextInsight> appInsights =
                    new ArrayList<>();
            for (ContextInsight child : notification.getChildInsights()) {
                appInsights.add(toApp(child));
            }
            return android.app.personalcontext.insight.InsightCreator.createNotificationInsight(
                    convertParamsToApp(notification), appInsights);
        }
        if (insight instanceof AugmentedAutofillInsight augmented) {
            final List<android.app.personalcontext.insight.AugmentedAutofillOptionInsight>
                    appInsights = new ArrayList<>();
            for (AugmentedAutofillOptionInsight option : augmented.getChildInsights()) {
                appInsights.add(
                        (android.app.personalcontext.insight.AugmentedAutofillOptionInsight)
                                toApp(option));
            }
            return android.app.personalcontext.insight.InsightCreator
                    .createAugmentedAutofillInsight(convertParamsToApp(augmented), appInsights);
        }
        if (insight instanceof AugmentedAutofillOptionInsight option) {
            return android.app.personalcontext.insight.InsightCreator
                    .createAugmentedAutofillOptionInsight(
                            convertParamsToApp(option),
                            toApp(option.getDetails()),
                            option.getInlineSuggestionHints());
        }
        if (insight instanceof NoResultInsight noResult) {
            return android.app.personalcontext.insight.InsightCreator.createNoResultInsight(
                    convertParamsToApp(noResult));
        }
        if (insight instanceof PromptInsight prompt) {
            return android.app.personalcontext.insight.InsightCreator.createPromptInsight(
                    convertParamsToApp(prompt),
                    toApp(prompt.getDetails()),
                    prompt.getCount(),
                    prompt.getPromptIntent());
        }
        if (insight instanceof ScreenWhisperInsight whisper) {
            return android.app.personalcontext.insight.InsightCreator.createScreenWhisperInsight(
                    convertParamsToApp(whisper), toApp(whisper.getChildInsight()));
        }
        if (insight instanceof ScreenWhisperAutofillInsight autofill) {
            return android.app.personalcontext.insight.InsightCreator
                    .createScreenWhisperAutofillInsight(
                            convertParamsToApp(autofill), toApp(autofill.getChildInsight()));
        }
        if (insight instanceof HintInvalidationInsight invalidation) {
            return android.app.personalcontext.insight.InsightCreator.createHintInvalidationInsight(
                    convertParamsToApp(invalidation));
        }
        if (insight instanceof TextClassificationInsight classification) {
            return android.app.personalcontext.insight.InsightCreator
                    .createTextClassificationInsight(
                            convertParamsToApp(classification),
                            toApp(classification.getActionDetails()),
                            toApp(classification.getDisplayDetails()));
        }
        throw new IllegalArgumentException("Unknown ContextInsight type: " + insight.getClass());
    }

    /** Converts an app ContextInsight to its service version. */
    @Nullable
    public static ContextInsight toService(
            @Nullable android.app.personalcontext.insight.ContextInsight insight) {
        if (insight == null) {
            return null;
        }
        if (insight instanceof android.app.personalcontext.insight.ActionableInsight actionable) {
            return new ActionableInsight(
                    convertParamsToService(actionable),
                    toService(actionable.getActionDetails()),
                    toService(actionable.getDisplayDetails()));
        }
        if (insight instanceof android.app.personalcontext.insight.DisplayInsight display) {
            return new DisplayInsight(
                    convertParamsToService(display), toService(display.getDetails()));
        }
        if (insight instanceof android.app.personalcontext.insight.BundleInsight bundle) {
            return new BundleInsight(
                    convertParamsToService(bundle),
                    bundle.getInsightTypeName(),
                    bundle.getDataBundle());
        }
        if (insight instanceof android.app.personalcontext.insight.ListInsight list) {
            final List<ContextInsight> serviceInsights = new ArrayList<>();
            for (android.app.personalcontext.insight.ContextInsight child : list.getInsights()) {
                serviceInsights.add(toService(child));
            }
            return new ListInsight(convertParamsToService(list), serviceInsights);
        }
        if (insight instanceof android.app.personalcontext.insight.MapInsight map) {
            final Map<String, ContextInsight> serviceInsights = new HashMap<>();
            for (Map.Entry<String, android.app.personalcontext.insight.ContextInsight> entry :
                    map.getInsights().entrySet()) {
                serviceInsights.put(entry.getKey(), toService(entry.getValue()));
            }
            return new MapInsight(convertParamsToService(map), serviceInsights);
        }
        if (insight instanceof android.app.personalcontext.insight.InsightCollection collection) {
            final List<ContextInsight> serviceInsights = new ArrayList<>();
            for (android.app.personalcontext.insight.ContextInsight child :
                    collection.getInsights()) {
                serviceInsights.add(toService(child));
            }
            return new InsightCollection(convertParamsToService(collection), serviceInsights);
        }
        if (insight
                instanceof android.app.personalcontext.insight.NotificationInsight notification) {
            final List<ContextInsight> serviceInsights = new ArrayList<>();
            for (android.app.personalcontext.insight.ContextInsight child :
                    notification.getChildInsights()) {
                serviceInsights.add(toService(child));
            }
            return new NotificationInsight(convertParamsToService(notification), serviceInsights);
        }
        if (insight
                instanceof android.app.personalcontext.insight.AugmentedAutofillInsight augmented) {
            final List<AugmentedAutofillOptionInsight> serviceInsights = new ArrayList<>();
            for (android.app.personalcontext.insight.AugmentedAutofillOptionInsight option :
                    augmented.getChildInsights()) {
                serviceInsights.add((AugmentedAutofillOptionInsight) toService(option));
            }
            return new AugmentedAutofillInsight(convertParamsToService(augmented), serviceInsights);
        }
        if (insight
                instanceof
                android.app.personalcontext.insight.AugmentedAutofillOptionInsight option) {
            return new AugmentedAutofillOptionInsight(
                    convertParamsToService(option),
                    toService(option.getDetails()),
                    option.getInlineSuggestionHints());
        }
        if (insight instanceof android.app.personalcontext.insight.NoResultInsight noResult) {
            return new NoResultInsight(convertParamsToService(noResult));
        }
        if (insight instanceof android.app.personalcontext.insight.PromptInsight prompt) {
            return new PromptInsight(
                    convertParamsToService(prompt),
                    toService(prompt.getDetails()),
                    prompt.getCount(),
                    prompt.getPromptIntent());
        }
        if (insight instanceof android.app.personalcontext.insight.ScreenWhisperInsight whisper) {
            return new ScreenWhisperInsight(
                    convertParamsToService(whisper), toService(whisper.getChildInsight()));
        }
        if (insight
                instanceof
                android.app.personalcontext.insight.ScreenWhisperAutofillInsight autofill) {
            return new ScreenWhisperAutofillInsight(
                    convertParamsToService(autofill), toService(autofill.getChildInsight()));
        }
        if (insight
                instanceof
                android.app.personalcontext.insight.HintInvalidationInsight invalidation) {
            return new HintInvalidationInsight(convertParamsToService(invalidation));
        }
        if (insight
                instanceof
                android.app.personalcontext.insight.TextClassificationInsight classification) {
            return new TextClassificationInsight(
                    convertParamsToService(classification),
                    toService(classification.getActionDetails()),
                    toService(classification.getDisplayDetails()));
        }
        throw new IllegalArgumentException("Unknown ContextInsight type: " + insight.getClass());
    }

    /** Converts a service ContextInsightWrapper to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.ContextInsightWrapper toApp(
            @Nullable ContextInsightWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.app.personalcontext.insight.ContextInsightWrapper(
                toApp(wrapper.getContextInsight()));
    }

    /** Converts an app ContextInsightWrapper to its service version. */
    @Nullable
    public static ContextInsightWrapper toService(
            @Nullable android.app.personalcontext.insight.ContextInsightWrapper wrapper) {
        if (wrapper == null) return null;
        return new ContextInsightWrapper(toService(wrapper.getContextInsight()));
    }

    /** Converts a service PublishedContextInsight to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.PublishedContextInsight toApp(
            @Nullable PublishedContextInsight insight) {
        if (insight == null) return null;
        return new android.app.personalcontext.insight.PublishedContextInsight(
                toApp(insight.getInsight()), insight.getPublisherComponentId());
    }

    /** Converts an app PublishedContextInsight to its service version. */
    @Nullable
    public static PublishedContextInsight toService(
            @Nullable android.app.personalcontext.insight.PublishedContextInsight insight) {
        if (insight == null) return null;
        return new PublishedContextInsight(
                toService(insight.getInsight()), insight.getPublisherComponentId());
    }

    /** Converts a service PublishedContextInsightWrapper to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.PublishedContextInsightWrapper toApp(
            @Nullable PublishedContextInsightWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.app.personalcontext.insight.PublishedContextInsightWrapper(
                toApp(wrapper.getPublishedContextInsight()));
    }

    /** Converts an app PublishedContextInsightWrapper to its service version. */
    @Nullable
    public static PublishedContextInsightWrapper toService(
            @Nullable android.app.personalcontext.insight.PublishedContextInsightWrapper wrapper) {
        if (wrapper == null) return null;
        return new PublishedContextInsightWrapper(toService(wrapper.getPublishedContextInsight()));
    }

    /** Converts a service AttributionDetails to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.interaction.AttributionDetails toApp(
            @Nullable
                    android.service.personalcontext.insight.interaction.AttributionDetails
                            details) {
        if (details == null) return null;
        final List<
                        android.app.personalcontext.insight.interaction.AttributionDetails
                                .AttributionLine>
                appLines = new ArrayList<>();
        for (android.service.personalcontext.insight.interaction.AttributionDetails.AttributionLine
                line : details.getLines()) {
            appLines.add(
                    new android.app.personalcontext.insight.interaction.AttributionDetails
                            .AttributionLine(
                            line.getTitle(),
                            line.getIcon(),
                            line.getContentDescription(),
                            line.getSubtitle()));
        }
        return new android.app.personalcontext.insight.interaction.AttributionDetails(appLines);
    }

    /** Converts an app AttributionDetails to its service version. */
    @Nullable
    public static android.service.personalcontext.insight.interaction.AttributionDetails toService(
            @Nullable android.app.personalcontext.insight.interaction.AttributionDetails details) {
        if (details == null) return null;
        final List<
                        android.service.personalcontext.insight.interaction.AttributionDetails
                                .AttributionLine>
                serviceLines = new ArrayList<>();
        for (android.app.personalcontext.insight.interaction.AttributionDetails.AttributionLine
                line : details.getLines()) {
            serviceLines.add(
                    new android.service.personalcontext.insight.interaction.AttributionDetails
                            .AttributionLine(
                            line.getTitle(),
                            line.getIcon(),
                            line.getContentDescription(),
                            line.getSubtitle()));
        }
        return new android.service.personalcontext.insight.interaction.AttributionDetails(
                serviceLines);
    }

    /** Converts a service InsightEvent to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.interaction.InsightEvent toApp(
            @Nullable android.service.personalcontext.insight.interaction.InsightEvent event) {
        if (event == null) return null;
        return new android.app.personalcontext.insight.interaction.InsightEvent(
                event.getEventType(), toApp(event.getContextInsight()), event.getTimestamp());
    }

    /** Converts an app InsightEvent to its service version. */
    @Nullable
    public static android.service.personalcontext.insight.interaction.InsightEvent toService(
            @Nullable android.app.personalcontext.insight.interaction.InsightEvent event) {
        if (event == null) return null;
        return new android.service.personalcontext.insight.interaction.InsightEvent(
                event.getEventType(), toService(event.getContextInsight()), event.getTimestamp());
    }

    /** Converts a service ReturnHintReport to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.interaction.ReturnHintReport toApp(
            @Nullable android.service.personalcontext.insight.interaction.ReturnHintReport report) {
        if (report == null) return null;
        final android.app.personalcontext.hint.InsightReferenceHint appHint =
                (android.app.personalcontext.hint.InsightReferenceHint)
                        android.service.personalcontext.hint.HintConversionUtils.toApp(
                                report.getInsightReferenceHint());

        final List<android.app.personalcontext.RenderToken> appTokens =
                new ArrayList<>();
        for (android.service.personalcontext.RenderToken t : report.getRenderTokens()) {
            appTokens.add(android.service.personalcontext.RenderToken.toApp(t));
        }

        return new android.app.personalcontext.insight.interaction.ReturnHintReport(
                appHint, appTokens);
    }

    /** Converts an app ReturnHintReport to its service version. */
    @Nullable
    public static android.service.personalcontext.insight.interaction.ReturnHintReport toService(
            @Nullable android.app.personalcontext.insight.interaction.ReturnHintReport report) {
        if (report == null) return null;
        final android.service.personalcontext.hint.InsightReferenceHint serviceHint =
                (android.service.personalcontext.hint.InsightReferenceHint)
                        android.service.personalcontext.hint.HintConversionUtils.toService(
                                report.getInsightReferenceHint());

        final List<android.service.personalcontext.RenderToken> serviceTokens =
                new ArrayList<>();
        for (android.app.personalcontext.RenderToken t : report.getRenderTokens()) {
            serviceTokens.add(android.service.personalcontext.RenderToken.toService(t));
        }

        return new android.service.personalcontext.insight.interaction.ReturnHintReport(
                serviceHint, serviceTokens);
    }

    /** Converts a service InsightActionDetails to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.InsightActionDetails toApp(
            @Nullable InsightActionDetails details) {
        if (details == null) return null;
        final android.app.personalcontext.insight.InsightActionDetails.Builder builder =
                new android.app.personalcontext.insight.InsightActionDetails.Builder();
        if (details.getPendingIntent() != null) {
            builder.setPendingIntent(details.getPendingIntent());
        }
        if (details.getRemoteAction() != null) {
            builder.setRemoteAction(details.getRemoteAction());
        }
        if (details.getRemoteAppFunctionAction() != null) {
            builder.setRemoteAppFunctionAction(toApp(details.getRemoteAppFunctionAction()));
        }
        return builder.build();
    }

    /** Converts an app InsightActionDetails to its service version. */
    @Nullable
    public static InsightActionDetails toService(
            @Nullable android.app.personalcontext.insight.InsightActionDetails details) {
        if (details == null) return null;
        final InsightActionDetails.Builder builder = new InsightActionDetails.Builder();
        if (details.getPendingIntent() != null) {
            builder.setPendingIntent(details.getPendingIntent());
        }
        if (details.getRemoteAction() != null) {
            builder.setRemoteAction(details.getRemoteAction());
        }
        if (details.getRemoteAppFunctionAction() != null) {
            builder.setRemoteAppFunctionAction(toService(details.getRemoteAppFunctionAction()));
        }
        return builder.build();
    }

    /** Converts a service RemoteAppFunctionAction to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.RemoteAppFunctionAction toApp(
            @Nullable RemoteAppFunctionAction action) {
        if (action == null) return null;
        return new android.app.personalcontext.insight.RemoteAppFunctionAction.Builder(
                        action.getRequest())
                .build();
    }

    /** Converts an app RemoteAppFunctionAction to its service version. */
    @Nullable
    public static RemoteAppFunctionAction toService(
            @Nullable android.app.personalcontext.insight.RemoteAppFunctionAction action) {
        if (action == null) return null;
        return new RemoteAppFunctionAction.Builder(action.getRequest()).build();
    }

    /** Converts a service InsightDisplayDetails to its app version. */
    @Nullable
    public static android.app.personalcontext.insight.InsightDisplayDetails toApp(
            @Nullable InsightDisplayDetails details) {
        if (details == null) return null;
        final android.app.personalcontext.insight.InsightDisplayDetails.Builder builder;
        if (details.getTitle() != null && details.getIcon() != null) {
            builder =
                    new android.app.personalcontext.insight.InsightDisplayDetails.Builder(
                            details.getTitle(), details.getIcon());
        } else if (details.getTitle() != null) {
            builder =
                    new android.app.personalcontext.insight.InsightDisplayDetails.Builder(
                            details.getTitle());
        } else if (details.getIcon() != null) {
            builder =
                    new android.app.personalcontext.insight.InsightDisplayDetails.Builder(
                            details.getIcon());
        } else {
            throw new IllegalArgumentException("Title or Icon must be provided");
        }
        builder.setContentDescription(details.getContentDescription());
        builder.setSubtitle(details.getSubtitle());
        return builder.build();
    }

    /** Converts an app InsightDisplayDetails to its service version. */
    @Nullable
    public static InsightDisplayDetails toService(
            @Nullable android.app.personalcontext.insight.InsightDisplayDetails details) {
        if (details == null) return null;
        final InsightDisplayDetails.Builder builder;
        if (details.getTitle() != null && details.getIcon() != null) {
            builder = new InsightDisplayDetails.Builder(details.getTitle(), details.getIcon());
        } else if (details.getTitle() != null) {
            builder = new InsightDisplayDetails.Builder(details.getTitle());
        } else if (details.getIcon() != null) {
            builder = new InsightDisplayDetails.Builder(details.getIcon());
        } else {
            throw new IllegalArgumentException("Title or Icon must be provided");
        }
        builder.setContentDescription(details.getContentDescription());
        builder.setSubtitle(details.getSubtitle());
        return builder.build();
    }

    /**
     * Converts service-side {@link InsightBranding} to app-side.
     *
     * @param branding the object to convert
     * @return the converted object, or {@code null} if input was null
     */
    @Nullable
    public static android.app.personalcontext.insight.InsightBranding toApp(
            @Nullable InsightBranding branding) {
        if (branding == null) return null;
        final android.app.personalcontext.insight.InsightBranding.Builder builder =
                new android.app.personalcontext.insight.InsightBranding.Builder();
        for (InsightBranding.IconDetails details : branding.getIconDetails()) {
            builder.setIcon(details.getType(), details.getPosition(), details.getIcon());
        }
        final android.util.SparseIntArray colors = branding.getColors();
        for (int i = 0; i < colors.size(); i++) {
            builder.setColor(colors.keyAt(i), colors.valueAt(i));
        }
        return builder.build();
    }

    /**
     * Converts app-side {@link android.app.personalcontext.insight.InsightBranding}
     * to service-side.
     *
     * @param branding the object to convert
     * @return the converted object, or {@code null} if input was null
     */
    @Nullable
    public static InsightBranding toService(
            @Nullable android.app.personalcontext.insight.InsightBranding branding) {
        if (branding == null) return null;
        final InsightBranding.Builder builder = new InsightBranding.Builder();
        for (android.app.personalcontext.insight.InsightBranding.IconDetails details :
                branding.getIconDetails()) {
            builder.setIcon(details.getType(), details.getPosition(), details.getIcon());
        }
        final android.util.SparseIntArray colors = branding.getColors();
        for (int i = 0; i < colors.size(); i++) {
            builder.setColor(colors.keyAt(i), colors.valueAt(i));
        }
        return builder.build();
    }
}
