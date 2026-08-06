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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.service.autofill.FillEventHistory;
import android.service.notification.NotificationListenerService;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.personalcontext.Flags;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Utility class to convert between android.service.personalcontext.hint and
 * android.app.personalcontext.hint types.
 */
@Hide
public final class HintConversionUtils {
    private HintConversionUtils() {}

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.ContextHint} to its
     * app-side {@link android.app.personalcontext.hint.ContextHint} equivalent.
     *
     * @param hint the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ContextHint toApp(
            @Nullable android.service.personalcontext.hint.ContextHint hint) {
        if (hint == null) {
            return null;
        }

        // Convert tokens:
        Set<android.app.personalcontext.Token> appTokens = new HashSet<>();
        if (hint.getTokens() != null) {
            for (android.service.personalcontext.Token t : hint.getTokens()) {
                appTokens.add(android.service.personalcontext.Token.toApp(t));
            }
        }

        // Convert attribution hints:
        Set<android.app.personalcontext.hint.ContextHint> appAttributions =
                new HashSet<>();
        if (hint.getAttributionHints() != null) {
            for (android.service.personalcontext.hint.ContextHint h : hint.getAttributionHints()) {
                appAttributions.add(toApp(h));
            }
        }

        // Convert render tokens:
        Set<android.app.personalcontext.RenderToken> appRenderTokens =
                new HashSet<>();
        if (hint.getRenderTokens() != null) {
            for (android.service.personalcontext.RenderToken t : hint.getRenderTokens()) {
                appRenderTokens.add(android.service.personalcontext.RenderToken.toApp(t));
            }
        }

        android.app.personalcontext.hint.ContextHint.ConstructorParams appBaseParams =
                android.app.personalcontext.hint.ContextHint.createConstructorParams(
                        hint.getHintId(),
                        appTokens,
                        Instant.ofEpochMilli(hint.getCreationTimeMillis()),
                        hint.getPublishingPackage(),
                        Instant.ofEpochMilli(hint.getPublishedTimeMillis()),
                        appAttributions,
                        appRenderTokens);

        if (hint instanceof android.service.personalcontext.hint.BundleHint bundleHint) {
            return android.app.personalcontext.hint.HintCreator.createBundleHint(
                    appBaseParams, bundleHint.getHintTypeName(), bundleHint.getDataBundle());
        } else if (hint instanceof android.service.personalcontext.hint.CallHint callHint) {
            return android.app.personalcontext.hint.HintCreator.createCallHint(
                    appBaseParams, callHint.getModality(), callHint.getParticipants());
        } else if (hint
                instanceof
                android.service.personalcontext.hint.AutofillInlineRequestHint autofillHint) {
            android.app.personalcontext.hint.AugmentedAutofillProxy appProxy =
                    android.app.personalcontext.hint.AutofillInlineRequestHint
                            .createAugmentedAutofillProxy(
                                    autofillHint.getAugmentedAutofillProxy().asBinder());
            return android.app.personalcontext.hint.HintCreator.createAutofillInlineRequestHint(
                    appBaseParams,
                    autofillHint.getSessionId(),
                    autofillHint.getTaskId(),
                    Instant.ofEpochMilli(autofillHint.getRequestTimestampMillis()),
                    autofillHint.getActivityComponent(),
                    autofillHint.getFocusedId(),
                    autofillHint.getAutofillValue(),
                    autofillHint.getInlineSuggestionsRequest(),
                    appProxy,
                    autofillHint.createCompatBundle());
        } else if (hint
                instanceof
                android.service.personalcontext.hint.ContentCaptureConversationHint convHint) {
            android.app.personalcontext.hint.ContentCaptureConversationEvent appEvent =
                    toApp(convHint.getConversationEvent());
            return android.app.personalcontext.hint.HintCreator.createConversationHint(
                    appBaseParams,
                    android.app.personalcontext.hint.ConversationEvent
                            .fromContentCaptureConversationEvent(appEvent));
        } else if (hint
                instanceof
                android.service.personalcontext.hint.HintInvalidationHint invalidationHint) {
            return android.app.personalcontext.hint.HintCreator.createHintInvalidationHint(
                    appBaseParams, invalidationHint.getInvalidatedHintId());
        } else if (hint
                instanceof android.service.personalcontext.hint.InsightReferenceHint refHint) {
            return android.app.personalcontext.hint.HintCreator.createInsightReferenceHint(
                    appBaseParams, refHint.getInsightId());
        } else if (hint instanceof android.service.personalcontext.hint.MessagesHint messagesHint) {
            List<android.app.personalcontext.hint.ChatMessageData> appMessages =
                    new ArrayList<>();
            for (android.service.personalcontext.hint.ChatMessageData msg :
                    messagesHint.getChatMessages()) {
                appMessages.add(toApp(msg));
            }
            return android.app.personalcontext.hint.HintCreator.createMessagesHint(
                    appBaseParams, messagesHint.getPackageName(), appMessages);
        } else if (hint
                instanceof android.service.personalcontext.hint.NotificationHint notificationHint) {
            return android.app.personalcontext.hint.HintCreator.createNotificationHint(
                    appBaseParams,
                    toApp(notificationHint.getNotificationEvent()),
                    notificationHint.createCompatBundle());
        } else if (hint instanceof android.service.personalcontext.hint.RecentViewHint recentHint) {
            List<android.app.personalcontext.hint.CapturedText> appCapturedTexts =
                    new ArrayList<>();
            for (android.service.personalcontext.hint.CapturedText text :
                    recentHint.getCapturedTexts()) {
                appCapturedTexts.add(toApp(text));
            }
            return android.app.personalcontext.hint.HintCreator.createRecentViewHint(
                    appBaseParams,
                    appCapturedTexts,
                    recentHint.getSourceAppActivityComponentName(),
                    recentHint.getLocusId());
        } else if (hint
                instanceof
                android.service.personalcontext.hint.TextClassificationHint classificationHint) {
            return android.app.personalcontext.hint.HintCreator.createTextClassificationHint(
                    appBaseParams,
                    classificationHint.getTextClassificationRequest(),
                    classificationHint.getSessionId());
        } else if (hint instanceof android.service.personalcontext.hint.UserInputHint inputHint) {
            return android.app.personalcontext.hint.HintCreator.createUserInputHint(
                    appBaseParams,
                    toApp(inputHint.getUserInputText()),
                    inputHint.getSourceAppActivityComponentName());
        } else if (hint instanceof android.service.personalcontext.hint.AttributionHint attrHint) {
            return android.app.personalcontext.hint.HintCreator.createAttributionHint(
                    appBaseParams, toApp(attrHint.getInsight()));
        }
        return null;
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.ContextHint} to its
     * service-side {@link android.service.personalcontext.hint.ContextHint} equivalent.
     *
     * @param hint the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ContextHint toService(
            @Nullable android.app.personalcontext.hint.ContextHint hint) {
        if (hint == null) {
            return null;
        }

        // Convert tokens:
        Set<android.service.personalcontext.Token> serviceTokens =
                new HashSet<>();
        if (hint.getTokens() != null) {
            for (android.app.personalcontext.Token t : hint.getTokens()) {
                serviceTokens.add(android.service.personalcontext.Token.toService(t));
            }
        }

        // Convert attribution hints:
        Set<android.service.personalcontext.hint.ContextHint> serviceAttributions =
                new HashSet<>();
        if (hint.getAttributionHints() != null) {
            for (android.app.personalcontext.hint.ContextHint h : hint.getAttributionHints()) {
                serviceAttributions.add(toService(h));
            }
        }

        // Convert render tokens:
        Set<android.service.personalcontext.RenderToken> serviceRenderTokens =
                new HashSet<>();
        if (hint.getRenderTokens() != null) {
            for (android.app.personalcontext.RenderToken t : hint.getRenderTokens()) {
                serviceRenderTokens.add(android.service.personalcontext.RenderToken.toService(t));
            }
        }

        android.service.personalcontext.hint.ContextHint.ConstructorParams serviceBaseParams =
                android.service.personalcontext.hint.ContextHint.createConstructorParams(
                        hint.getHintId(),
                        serviceTokens,
                        Instant.ofEpochMilli(hint.getCreationTimeMillis()),
                        hint.getPublishingPackage(),
                        Instant.ofEpochMilli(hint.getPublishedTimeMillis()),
                        serviceAttributions,
                        serviceRenderTokens);

        if (hint instanceof android.app.personalcontext.hint.BundleHint bundleHint) {
            return new android.service.personalcontext.hint.BundleHint(
                    serviceBaseParams, bundleHint.getHintTypeName(), bundleHint.getDataBundle());
        } else if (hint instanceof android.app.personalcontext.hint.CallHint callHint) {
            return new android.service.personalcontext.hint.CallHint(
                    serviceBaseParams, callHint.getModality(), callHint.getParticipants());
        } else if (hint
                instanceof
                android.app.personalcontext.hint.AutofillInlineRequestHint autofillHint) {
            android.service.personalcontext.hint.autofill.AugmentedAutofillProxy serviceProxy =
                    android.service.personalcontext.hint.AutofillInlineRequestHint
                            .createAugmentedAutofillProxy(
                                    autofillHint.getAugmentedAutofillProxy().asBinder());
            FillEventHistory fillEventHistory =
                    android.service.personalcontext.hint.AutofillInlineRequestHint
                            .getFillEventHistoryFromCompatBundle(autofillHint.getServiceCompat());
            return new android.service.personalcontext.hint.AutofillInlineRequestHint(
                    serviceBaseParams,
                    autofillHint.getSessionId(),
                    autofillHint.getTaskId(),
                    Instant.ofEpochMilli(autofillHint.getRequestTimestampMillis()),
                    autofillHint.getActivityComponent(),
                    autofillHint.getFocusedId(),
                    autofillHint.getAutofillValue(),
                    autofillHint.getInlineSuggestionsRequest(),
                    serviceProxy,
                    fillEventHistory);
        } else if (hint instanceof android.app.personalcontext.hint.ConversationHint convHint) {
            android.service.personalcontext.hint.ContentCaptureConversationEvent serviceEvent =
                    toService(convHint.getConversationEvent().toContentCaptureConversationEvent());
            return new android.service.personalcontext.hint.ContentCaptureConversationHint(
                    serviceBaseParams, serviceEvent);
        } else if (hint
                instanceof android.app.personalcontext.hint.HintInvalidationHint invalidationHint) {
            return new android.service.personalcontext.hint.HintInvalidationHint(
                    serviceBaseParams, invalidationHint.getInvalidatedHintId());
        } else if (hint instanceof android.app.personalcontext.hint.InsightReferenceHint refHint) {
            return new android.service.personalcontext.hint.InsightReferenceHint(
                    serviceBaseParams, refHint.getInsightId());
        } else if (hint instanceof android.app.personalcontext.hint.MessagesHint messagesHint) {
            List<android.service.personalcontext.hint.ChatMessageData> serviceMessages =
                    new ArrayList<>();
            for (android.app.personalcontext.hint.ChatMessageData msg :
                    messagesHint.getChatMessages()) {
                serviceMessages.add(toService(msg));
            }
            return new android.service.personalcontext.hint.MessagesHint(
                    serviceBaseParams, messagesHint.getPackageName(), serviceMessages);
        } else if (hint
                instanceof android.app.personalcontext.hint.NotificationHint notificationHint) {
            return new android.service.personalcontext.hint.NotificationHint(
                    serviceBaseParams,
                    toService(
                            notificationHint.getNotificationEvent(),
                            notificationHint.getServiceCompat()));
        } else if (hint instanceof android.app.personalcontext.hint.RecentViewHint recentHint) {
            List<android.service.personalcontext.hint.CapturedText> serviceCapturedTexts =
                    new ArrayList<>();
            for (android.app.personalcontext.hint.CapturedText text :
                    recentHint.getCapturedTexts()) {
                serviceCapturedTexts.add(toService(text));
            }
            return new android.service.personalcontext.hint.RecentViewHint(
                    serviceBaseParams,
                    serviceCapturedTexts,
                    recentHint.getSourceAppActivityComponentName(),
                    recentHint.getLocusId());
        } else if (hint
                instanceof
                android.app.personalcontext.hint.TextClassificationHint classificationHint) {
            return new android.service.personalcontext.hint.TextClassificationHint(
                    serviceBaseParams,
                    classificationHint.getTextClassificationRequest(),
                    classificationHint.getSessionId());
        } else if (hint instanceof android.app.personalcontext.hint.UserInputHint inputHint) {
            return new android.service.personalcontext.hint.UserInputHint(
                    serviceBaseParams,
                    toService(inputHint.getUserInputText()),
                    inputHint.getSourceAppActivityComponentName());
        } else if (hint instanceof android.app.personalcontext.hint.AttributionHint attrHint) {
            return new android.service.personalcontext.hint.AttributionHint(
                    serviceBaseParams, toService(attrHint.getInsight()));
        }
        return null;
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.ContentCaptureConversationEvent} to its
     * app-side {@link android.app.personalcontext.hint.ContentCaptureConversationEvent}
     * equivalent.
     *
     * @param event the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ContentCaptureConversationEvent toApp(
            @Nullable android.service.personalcontext.hint.ContentCaptureConversationEvent event) {
        if (event == null) return null;
        if (event
                instanceof
                android.service.personalcontext.hint.ContentCaptureConversationEvent
                        .ConversationEnterEvent) {
            return new android.app.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationEnterEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()));
        } else if (event
                instanceof
                android.service.personalcontext.hint.ContentCaptureConversationEvent
                        .ConversationExitEvent) {
            return new android.app.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationExitEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()));
        } else if (event
                instanceof
                android.service.personalcontext.hint.ContentCaptureConversationEvent
                                .ConversationProcessingEvent
                        procEvent) {
            return new android.app.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationProcessingEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()),
                    procEvent.getMessageAutofillId());
        } else if (event
                instanceof
                android.service.personalcontext.hint.ContentCaptureConversationEvent
                                .ConversationUpdateEvent
                        updateEvent) {
            return new android.app.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationUpdateEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()),
                    toApp(updateEvent.getConversationData()));
        }
        return null;
    }

    /**
     * Converts a app-side
     * {@link android.app.personalcontext.hint.ContentCaptureConversationEvent} to its
     * service-side
     * {@link android.service.personalcontext.hint.ContentCaptureConversationEvent}
     * equivalent.
     *
     * @param event the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ContentCaptureConversationEvent toService(
            @Nullable android.app.personalcontext.hint.ContentCaptureConversationEvent event) {
        if (event == null) return null;
        if (event
                instanceof
                android.app.personalcontext.hint.ContentCaptureConversationEvent
                        .ConversationEnterEvent) {
            return new android.service.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationEnterEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()));
        } else if (event
                instanceof
                android.app.personalcontext.hint.ContentCaptureConversationEvent
                        .ConversationExitEvent) {
            return new android.service.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationExitEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()));
        } else if (event
                instanceof
                android.app.personalcontext.hint.ContentCaptureConversationEvent
                                .ConversationProcessingEvent
                        procEvent) {
            return new android.service.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationProcessingEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()),
                    procEvent.getMessageAutofillId());
        } else if (event
                instanceof
                android.app.personalcontext.hint.ContentCaptureConversationEvent
                                .ConversationUpdateEvent
                        updateEvent) {
            return new android.service.personalcontext.hint.ContentCaptureConversationEvent
                    .ConversationUpdateEvent(
                    event.getConversationSessionId(),
                    Instant.ofEpochMilli(event.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(event.getTimestampMillis()),
                    toService(updateEvent.getConversationData()));
        }
        return null;
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.ConversationData} to its
     * app-side {@link android.app.personalcontext.hint.ConversationData} equivalent.
     *
     * @param data the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ConversationData toApp(
            @Nullable android.service.personalcontext.hint.ConversationData data) {
        if (data == null) return null;
        List<android.app.personalcontext.hint.ChatMessageData> appMessages =
                new ArrayList<>();
        if (data.getChatMessages() != null) {
            for (android.service.personalcontext.hint.ChatMessageData msg :
                    data.getChatMessages()) {
                appMessages.add(toApp(msg));
            }
        }
        return new android.app.personalcontext.hint.ConversationData(
                data.getActivityId(),
                Instant.ofEpochMilli(data.getProcessingStartTimestampMillis()),
                Instant.ofEpochMilli(data.getProcessingEndTimestampMillis()),
                data.getComponentName(),
                data.getInputBoxAutofillId(),
                data.getInputBoxText(),
                data.getConversationTitle(),
                data.isKeyboardShown(),
                data.isLastMessageFromTheUser(),
                data.hasNewMessage(),
                appMessages);
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.ConversationData} to its
     * service-side {@link android.service.personalcontext.hint.ConversationData} equivalent.
     *
     * @param data the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ConversationData toService(
            @Nullable android.app.personalcontext.hint.ConversationData data) {
        if (data == null) return null;
        List<android.service.personalcontext.hint.ChatMessageData> serviceMessages =
                new ArrayList<>();
        if (data.getChatMessages() != null) {
            for (android.app.personalcontext.hint.ChatMessageData msg : data.getChatMessages()) {
                serviceMessages.add(toService(msg));
            }
        }
        return new android.service.personalcontext.hint.ConversationData(
                data.getActivityId(),
                Instant.ofEpochMilli(data.getProcessingStartTimestampMillis()),
                Instant.ofEpochMilli(data.getProcessingEndTimestampMillis()),
                data.getComponentName(),
                data.getInputBoxAutofillId(),
                data.getInputBoxText(),
                data.getConversationTitle(),
                data.isKeyboardShown(),
                data.isLastMessageFromTheUser(),
                data.hasNewMessage(),
                serviceMessages);
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.ChatMessageData} to its
     * app-side {@link android.app.personalcontext.hint.ChatMessageData} equivalent.
     *
     * @param data the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ChatMessageData toApp(
            @Nullable android.service.personalcontext.hint.ChatMessageData data) {
        if (data == null) return null;
        return new android.app.personalcontext.hint.ChatMessageData(
                data.getText(),
                data.getAuthor(),
                Instant.ofEpochMilli(data.getReferenceTimeMillis()),
                data.isOutgoingMessage(),
                toApp(data.getContentCaptureData()));
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.ChatMessageData} to its
     * service-side {@link android.service.personalcontext.hint.ChatMessageData} equivalent.
     *
     * @param data the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ChatMessageData toService(
            @Nullable android.app.personalcontext.hint.ChatMessageData data) {
        if (data == null) return null;
        return new android.service.personalcontext.hint.ChatMessageData(
                data.getText(),
                data.getAuthor(),
                Instant.ofEpochMilli(data.getReferenceTimeMillis()),
                data.isOutgoingMessage(),
                toService(data.getContentCaptureData()));
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.ChatMessageContentCaptureData} to its
     * app-side {@link android.app.personalcontext.hint.ChatMessageContentCaptureData}
     * equivalent.
     *
     * @param data the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ChatMessageContentCaptureData toApp(
            @Nullable android.service.personalcontext.hint.ChatMessageContentCaptureData data) {
        if (data == null) return null;
        return new android.app.personalcontext.hint.ChatMessageContentCaptureData(
                data.getRawTimeString(), data.getRawDateString(), data.getAutofillId());
    }

    /**
     * Converts a app-side
     * {@link android.app.personalcontext.hint.ChatMessageContentCaptureData} to its
     * service-side
     * {@link android.service.personalcontext.hint.ChatMessageContentCaptureData}
     * equivalent.
     *
     * @param data the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ChatMessageContentCaptureData toService(
            @Nullable android.app.personalcontext.hint.ChatMessageContentCaptureData data) {
        if (data == null) return null;
        return new android.service.personalcontext.hint.ChatMessageContentCaptureData(
                data.getRawTimeString(), data.getRawDateString(), data.getAutofillId());
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.NotificationEvent} to its
     * app-side {@link android.app.personalcontext.hint.NotificationEvent} equivalent.
     *
     * @param event the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.NotificationEvent toApp(
            @Nullable android.service.personalcontext.hint.NotificationEvent event) {
        if (event == null) return null;
        if (event
                instanceof
                android.service.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent
                        enqueuedEvent) {
            return new android.app.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent(
                    toApp(enqueuedEvent.getNotificationDetails()),
                    enqueuedEvent.getNotificationChannel());
        } else if (event
                instanceof
                android.service.personalcontext.hint.NotificationEvent.NotificationRemovedEvent
                        removedEvent) {
            return new android.app.personalcontext.hint.NotificationEvent.NotificationRemovedEvent(
                    toApp(removedEvent.getNotificationDetails()));
        }
        return null;
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.NotificationEvent} to its
     * service-side {@link android.service.personalcontext.hint.NotificationEvent} equivalent.
     *
     * @param event the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.NotificationEvent toService(
            @Nullable android.app.personalcontext.hint.NotificationEvent event,
            @NonNull android.os.Bundle compatBundle) {
        if (event == null) return null;
        if (event
                instanceof
                android.app.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent
                        enqueuedEvent) {
            RankingMap rankingMap =
                    android.service.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent
                            .getRankingMapFromCompatBundle(compatBundle);
            if (rankingMap == null) {
                rankingMap = new RankingMap(new Ranking[0]);
            }
            android.service.notification.StatusBarNotification sbn =
                    android.service.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent
                            .getStatusBarNotificationFromCompatBundle(compatBundle);
            if (sbn != null) {
                return new android.service.personalcontext.hint.NotificationEvent
                        .NotificationEnqueuedEvent(
                        sbn,
                        enqueuedEvent.getNotificationChannel(),
                        rankingMap);
            }
            return new android.service.personalcontext.hint.NotificationEvent
                    .NotificationEnqueuedEvent(
                    toService(enqueuedEvent.getNotificationDetails()),
                    enqueuedEvent.getNotificationChannel(),
                    rankingMap);
        } else if (event
                instanceof
                android.app.personalcontext.hint.NotificationEvent.NotificationRemovedEvent
                        removedEvent) {
            RankingMap rankingMap =
                    android.service.personalcontext.hint.NotificationEvent.NotificationRemovedEvent
                            .getRankingMapFromCompatBundle(compatBundle);
            if (rankingMap == null) {
                rankingMap = new RankingMap(new Ranking[0]);
            }
            int reason =
                    android.service.personalcontext.hint.NotificationEvent
                            .NotificationRemovedEvent.getReasonFromCompatBundle(compatBundle);
            if (reason == -1) {
                reason = NotificationListenerService.REASON_CANCEL;
            }
            android.service.notification.StatusBarNotification sbn =
                    android.service.personalcontext.hint.NotificationEvent.NotificationRemovedEvent
                            .getStatusBarNotificationFromCompatBundle(compatBundle);
            if (sbn != null) {
                return new android.service.personalcontext.hint.NotificationEvent
                        .NotificationRemovedEvent(
                        sbn,
                        rankingMap,
                        reason);
            }
            return new android.service.personalcontext.hint.NotificationEvent
                    .NotificationRemovedEvent(
                    toService(removedEvent.getNotificationDetails()),
                    rankingMap,
                    reason);
        }
        return null;
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.NotificationDetails} to its
     * app-side {@link android.app.personalcontext.hint.NotificationDetails}
     * equivalent.
     *
     * @param details the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.NotificationDetails toApp(
            @Nullable android.service.personalcontext.hint.NotificationDetails details) {
        if (details == null) return null;
        return new android.app.personalcontext.hint.NotificationDetails(
                details.getNotification(),
                details.getPackageName(),
                details.getPostTimeMillis(),
                details.getKey(),
                details.getUser());
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.NotificationDetails} to its
     * service-side {@link android.service.personalcontext.hint.NotificationDetails} equivalent.
     *
     * @param details the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.NotificationDetails toService(
            @Nullable android.app.personalcontext.hint.NotificationDetails details) {
        if (details == null) return null;
        return new android.service.personalcontext.hint.NotificationDetails(
                details.getNotification(),
                details.getPackageName(),
                details.getPostTimeMillis(),
                details.getKey(),
                details.getUser());
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.CapturedText} to its
     * app-side {@link android.app.personalcontext.hint.CapturedText} equivalent.
     *
     * @param text the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.CapturedText toApp(
            @Nullable android.service.personalcontext.hint.CapturedText text) {
        if (text == null) return null;
        return new android.app.personalcontext.hint.CapturedText(
                text.getViewNodeText(),
                text.getViewNodeDescription(),
                text.getViewId(),
                text.getViewNodeBoundingBox(),
                text.getResourceId(),
                Instant.ofEpochMilli(text.getViewNodeLastUpdatedMillis()),
                text.getViewNodeLastSeenMillis() == 0
                        ? null
                        : Instant.ofEpochMilli(text.getViewNodeLastSeenMillis()));
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.CapturedText} to its
     * service-side {@link android.service.personalcontext.hint.CapturedText} equivalent.
     *
     * @param text the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.CapturedText toService(
            @Nullable android.app.personalcontext.hint.CapturedText text) {
        if (text == null) return null;
        return new android.service.personalcontext.hint.CapturedText(
                text.getViewNodeText(),
                text.getViewNodeDescription(),
                text.getViewId(),
                text.getViewNodeBoundingBox(),
                text.getResourceId(),
                Instant.ofEpochMilli(text.getViewNodeLastUpdatedMillis()),
                text.getViewNodeLastSeenMillis() == 0
                        ? null
                        : Instant.ofEpochMilli(text.getViewNodeLastSeenMillis()));
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.UserInputText} to its
     * app-side {@link android.app.personalcontext.hint.UserInputText} equivalent.
     *
     * @param text the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.UserInputText toApp(
            @Nullable android.service.personalcontext.hint.UserInputText text) {
        if (text == null) return null;
        return new android.app.personalcontext.hint.UserInputText(
                text.getText(),
                text.getViewNodeBoundingBox(),
                text.getFieldType(),
                text.getUserInputTextSource());
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.UserInputText} to its
     * service-side {@link android.service.personalcontext.hint.UserInputText} equivalent.
     *
     * @param text the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.UserInputText toService(
            @Nullable android.app.personalcontext.hint.UserInputText text) {
        if (text == null) return null;
        return new android.service.personalcontext.hint.UserInputText(
                text.getText(),
                text.getViewNodeBoundingBox(),
                text.getFieldType(),
                text.getUserInputTextSource());
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.ContextHintWrapper} to its
     * app-side {@link android.app.personalcontext.hint.ContextHintWrapper}
     * equivalent.
     *
     * @param wrapper the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.ContextHintWrapper toApp(
            @Nullable android.service.personalcontext.hint.ContextHintWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.app.personalcontext.hint.ContextHintWrapper(
                toApp(wrapper.getContextHint()));
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.ContextHintWrapper} to its
     * service-side {@link android.service.personalcontext.hint.ContextHintWrapper} equivalent.
     *
     * @param wrapper the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.ContextHintWrapper toService(
            @Nullable android.app.personalcontext.hint.ContextHintWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.service.personalcontext.hint.ContextHintWrapper(
                toService(wrapper.getContextHint()));
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.ContextHintWrapper} collection to its
     * app-side {@code List<android.app.personalcontext.hint.ContextHintWrapper>}
     * equivalent.
     *
     * @param list the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static List<android.app.personalcontext.hint.ContextHintWrapper> toAppList(
            @Nullable
                    Collection<android.service.personalcontext.hint.ContextHintWrapper>
                            list) {
        if (list == null) return null;
        final List<android.app.personalcontext.hint.ContextHintWrapper> res =
                new ArrayList<>();
        for (android.service.personalcontext.hint.ContextHintWrapper w : list) {
            res.add(toApp(w));
        }
        return res;
    }

    /**
     * Converts a app-side
     * {@link android.app.personalcontext.hint.ContextHintWrapper} collection to its
     * service-side {@code List<android.service.personalcontext.hint.ContextHintWrapper>}
     * equivalent.
     *
     * @param list the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static List<
                    android.service.personalcontext.hint.ContextHintWrapper>
            toServiceList(
                    @Nullable
                            Collection<
                                            android.app.personalcontext.hint.ContextHintWrapper>
                                    list) {
        if (list == null) return null;
        final List<android.service.personalcontext.hint.ContextHintWrapper> res =
                new ArrayList<>();
        for (android.app.personalcontext.hint.ContextHintWrapper w : list) {
            res.add(toService(w));
        }
        return res;
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.PublishedContextHint} to its
     * app-side {@link android.app.personalcontext.hint.PublishedContextHint}
     * equivalent.
     *
     * @param hint the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.PublishedContextHint toApp(
            @Nullable android.service.personalcontext.hint.PublishedContextHint hint) {
        if (hint == null) return null;
        android.app.personalcontext.hint.ContextHint appHint = toApp(hint.getContextHint());
        if (Flags.surfaceBasedWorkflows()) {
            return new android.app.personalcontext.hint.PublishedContextHint(appHint);
        }
        byte[] signature = hint.getSignature();
        if (signature == null) signature = new byte[0];

        android.app.personalcontext.hint.ContextHintWrapper appHintWrapper =
                new android.app.personalcontext.hint.ContextHintWrapper(appHint);

        List<android.app.personalcontext.hint.PublishedContextHint> appAttributionHints =
                new ArrayList<>();
        for (android.service.personalcontext.hint.PublishedContextHint h :
                hint.getAttributionHints()) {
            appAttributionHints.add(toApp(h));
        }

        Set<android.app.personalcontext.RenderToken> appRenderTokens =
                new HashSet<>();
        Set<android.service.personalcontext.RenderToken> serviceRenderTokens =
                hint.getRenderTokens();
        if (serviceRenderTokens != null) {
            for (android.service.personalcontext.RenderToken t : serviceRenderTokens) {
                appRenderTokens.add(android.service.personalcontext.RenderToken.toApp(t));
            }
        }

        return new android.app.personalcontext.hint.PublishedContextHint(
                signature,
                appHintWrapper,
                appAttributionHints,
                hint.getRawOriginatingPackage(),
                appRenderTokens);
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.PublishedContextHint} to its
     * service-side {@link android.service.personalcontext.hint.PublishedContextHint} equivalent.
     *
     * @param hint the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.PublishedContextHint toService(
            @Nullable android.app.personalcontext.hint.PublishedContextHint hint) {
        if (hint == null) return null;
        android.service.personalcontext.hint.ContextHint serviceHint =
                toService(hint.getContextHint());
        if (Flags.surfaceBasedWorkflows()) {
            return new android.service.personalcontext.hint.PublishedContextHint(serviceHint);
        }
        byte[] signature = hint.getSignature();
        if (signature == null) signature = new byte[0];

        android.service.personalcontext.hint.ContextHintWrapper serviceHintWrapper =
                new android.service.personalcontext.hint.ContextHintWrapper(serviceHint);

        List<android.service.personalcontext.hint.PublishedContextHint>
                serviceAttributionHints = new ArrayList<>();
        for (android.app.personalcontext.hint.PublishedContextHint h : hint.getAttributionHints()) {
            serviceAttributionHints.add(toService(h));
        }

        Set<android.service.personalcontext.RenderToken> serviceRenderTokens =
                new HashSet<>();
        Set<android.app.personalcontext.RenderToken> appRenderTokens =
                hint.getRenderTokens();
        if (appRenderTokens != null) {
            for (android.app.personalcontext.RenderToken t : appRenderTokens) {
                serviceRenderTokens.add(android.service.personalcontext.RenderToken.toService(t));
            }
        }

        return new android.service.personalcontext.hint.PublishedContextHint(
                signature,
                serviceHintWrapper,
                serviceAttributionHints,
                hint.getRawOriginatingPackage(),
                serviceRenderTokens);
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.PublishedContextHintWrapper} to its
     * app-side
     * {@link android.app.personalcontext.hint.PublishedContextHintWrapper}
     * equivalent.
     *
     * @param wrapper the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.PublishedContextHintWrapper toApp(
            @Nullable android.service.personalcontext.hint.PublishedContextHintWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.app.personalcontext.hint.PublishedContextHintWrapper(
                toApp(wrapper.getPublishedContextHint()));
    }

    /**
     * Converts a app-side
     * {@link android.app.personalcontext.hint.PublishedContextHintWrapper} to its
     * service-side
     * {@link android.service.personalcontext.hint.PublishedContextHintWrapper}
     * equivalent.
     *
     * @param wrapper the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.PublishedContextHintWrapper toService(
            @Nullable android.app.personalcontext.hint.PublishedContextHintWrapper wrapper) {
        if (wrapper == null) return null;
        return new android.service.personalcontext.hint.PublishedContextHintWrapper(
                toService(wrapper.getPublishedContextHint()));
    }

    /**
     * Converts a service-side
     * {@link android.service.personalcontext.hint.PublishedContextHintWrapper} collection
     * to its app-side
     * {@code List<android.app.personalcontext.hint.PublishedContextHintWrapper>} equivalent.
     *
     * @param list the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static List<
                    android.app.personalcontext.hint.PublishedContextHintWrapper>
            toAppPublishedList(
                    @Nullable
                            Collection<
                                            android.service.personalcontext.hint
                                                    .PublishedContextHintWrapper>
                                    list) {
        if (list == null) return null;
        final List<android.app.personalcontext.hint.PublishedContextHintWrapper> res =
                new ArrayList<>();
        for (android.service.personalcontext.hint.PublishedContextHintWrapper w : list) {
            res.add(toApp(w));
        }
        return res;
    }

    /**
     * Converts a app-side
     * {@link android.app.personalcontext.hint.PublishedContextHintWrapper} collection
     * to its service-side
     * {@code List<android.service.personalcontext.hint.PublishedContextHintWrapper>}
     * equivalent.
     *
     * @param list the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static List<
                    android.service.personalcontext.hint.PublishedContextHintWrapper>
            toServicePublishedList(
                    @Nullable
                            Collection<
                                            android.app.personalcontext.hint
                                                    .PublishedContextHintWrapper>
                                    list) {
        if (list == null) return null;
        final List<android.service.personalcontext.hint.PublishedContextHintWrapper> res =
                new ArrayList<>();
        for (android.app.personalcontext.hint.PublishedContextHintWrapper w : list) {
            res.add(toService(w));
        }
        return res;
    }

        /**
     * Converts a service-side {@link android.service.personalcontext.hint.HintFilter} to its
     * app-side {@link android.app.personalcontext.hint.HintFilter} equivalent.
     *
     * @param filter the service-side object to convert
     * @return the converted app-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.app.personalcontext.hint.HintFilter toApp(
            @Nullable android.service.personalcontext.hint.HintFilter filter) {
        if (filter == null) return null;
        android.app.personalcontext.hint.HintFilter.Builder builder =
                new android.app.personalcontext.hint.HintFilter.Builder();
        int[] types = {
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_ALLOWED,
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_REQUIRED,
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_ALLOWED
                    | android.service.personalcontext.hint.HintFilter.FILTER_TYPE_REQUIRED
        };
        for (int type : types) {
            for (String pkg : filter.getPackages(type)) {
                builder.addPackage(pkg, type);
            }
            for (Class<?> cls : filter.getHintTypes(type)) {
                if (android.service.personalcontext.hint.ContextHint.class.isAssignableFrom(cls)) {
                    Class<? extends android.service.personalcontext.hint.ContextHint> serviceCls =
                            (Class<? extends android.service.personalcontext.hint.ContextHint>) cls;
                    Class<? extends android.app.personalcontext.hint.ContextHint> appCls =
                            toAppClass(serviceCls);
                    if (appCls != null) {
                        builder.addHintType(appCls, type);
                    }
                }
            }
            for (String name : filter.getBundleHintTypeNames(type)) {
                builder.addBundleHintTypeName(name, type);
            }
        }
        return builder.build();
    }

        /**
     * Converts a app-side {@link android.app.personalcontext.hint.HintFilter} to its
     * service-side {@link android.service.personalcontext.hint.HintFilter} equivalent.
     *
     * @param filter the app-side object to convert
     * @return the converted service-side object, or {@code null} if the input was null
     */
    @Nullable
    public static android.service.personalcontext.hint.HintFilter toService(
            @Nullable android.app.personalcontext.hint.HintFilter filter) {
        if (filter == null) return null;
        android.service.personalcontext.hint.HintFilter.Builder builder =
                new android.service.personalcontext.hint.HintFilter.Builder();
        int[] types = {
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_ALLOWED,
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_REQUIRED,
            android.service.personalcontext.hint.HintFilter.FILTER_TYPE_ALLOWED
                    | android.service.personalcontext.hint.HintFilter.FILTER_TYPE_REQUIRED
        };
        for (int type : types) {
            for (String pkg : filter.getPackages(type)) {
                builder.addPackage(pkg, type);
            }
            for (Class<?> cls : filter.getHintTypes(type)) {
                if (android.app.personalcontext.hint.ContextHint.class.isAssignableFrom(cls)) {
                    Class<? extends android.app.personalcontext.hint.ContextHint> appCls =
                            (Class<? extends android.app.personalcontext.hint.ContextHint>) cls;
                    Class<? extends android.service.personalcontext.hint.ContextHint> serviceCls =
                            toServiceClass(appCls);
                    if (serviceCls != null) {
                        builder.addHintType(serviceCls, type);
                    }
                }
            }
            for (String name : filter.getBundleHintTypeNames(type)) {
                builder.addBundleHintTypeName(name, type);
            }
        }
        return builder.build();
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends android.app.personalcontext.hint.ContextHint> toAppClass(
            Class<? extends android.service.personalcontext.hint.ContextHint> cls) {
        if (cls == null) return null;
        int type = android.service.personalcontext.hint.ContextHint.getHintTypeForClass(cls);
        return (Class<? extends android.app.personalcontext.hint.ContextHint>)
                android.app.personalcontext.hint.ContextHint.getClassForHintType(type);
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends android.service.personalcontext.hint.ContextHint> toServiceClass(
            Class<? extends android.app.personalcontext.hint.ContextHint> cls) {
        if (cls == null) return null;
        int type = android.app.personalcontext.hint.ContextHint.getHintTypeForClass(cls);
        return (Class<? extends android.service.personalcontext.hint.ContextHint>)
                android.service.personalcontext.hint.ContextHint.getClassForHintType(type);
    }

    /** Converts service ContextInsight to app ContextInsight. */
    @Nullable
    public static android.app.personalcontext.insight.ContextInsight toApp(
            @Nullable android.service.personalcontext.insight.ContextInsight insight) {
        return android.service.personalcontext.insight.InsightConversionUtils.toApp(insight);
    }

    /** Converts app ContextInsight to service ContextInsight. */
    @Nullable
    public static android.service.personalcontext.insight.ContextInsight toService(
            @Nullable android.app.personalcontext.insight.ContextInsight insight) {
        return android.service.personalcontext.insight.InsightConversionUtils.toService(insight);
    }
}
