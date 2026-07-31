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

package android.app.personalcontext.hint;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Person;
import android.content.ComponentName;
import android.os.Bundle;
import android.service.personalcontext.insight.ContextInsight;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.textclassifier.TextClassification;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Helper bridge to instantiate {@link ContextHint} subclasses from outside the package.
 *
 */
@Hide
public final class HintCreator {
    private HintCreator() {}

    /**
     * Creates a {@link BundleHint}.
     */
    @NonNull
    public static BundleHint createBundleHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull String hintTypeName,
            @NonNull Bundle bundle) {
        return new BundleHint(baseParams, hintTypeName, bundle);
    }

    /**
     * Creates a {@link CallHint}.
     */
    @NonNull
    public static CallHint createCallHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            int modality,
            @NonNull Set<Person> participants) {
        return new CallHint(baseParams, modality, participants);
    }

    /**
     * Creates an {@link AutofillInlineRequestHint}.
     */
    @NonNull
    public static AutofillInlineRequestHint createAutofillInlineRequestHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            int sessionId,
            int taskId,
            @NonNull Instant requestTimestamp,
            @NonNull ComponentName activityComponent,
            @NonNull AutofillId focusedId,
            @Nullable AutofillValue autofillValue,
            @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
            @NonNull AugmentedAutofillProxy augmentedAutofillProxy,
            @NonNull Bundle serviceCompat) {
        return new AutofillInlineRequestHint(
                baseParams,
                sessionId,
                taskId,
                requestTimestamp.toEpochMilli(),
                activityComponent,
                focusedId,
                autofillValue,
                inlineSuggestionsRequest,
                augmentedAutofillProxy,
                serviceCompat);
    }

    /**
     * Creates a {@link ContentCaptureConversationHint}.
     */
    @NonNull
    public static ContentCaptureConversationHint createContentCaptureConversationHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull ContentCaptureConversationEvent conversationEvent) {
        return new ContentCaptureConversationHint(baseParams, conversationEvent);
    }

    /**
     * Creates a {@link ConversationHint}.
     */
    @NonNull
    public static ConversationHint createConversationHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull ConversationEvent conversationEvent) {
        return new ConversationHint(baseParams, conversationEvent);
    }

    /**
     * Creates a {@link HintInvalidationHint}.
     */
    @NonNull
    public static HintInvalidationHint createHintInvalidationHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull UUID invalidatedHintId) {
        return new HintInvalidationHint(baseParams, invalidatedHintId);
    }

    /**
     * Creates an {@link InsightReferenceHint}.
     */
    @NonNull
    public static InsightReferenceHint createInsightReferenceHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull UUID insightId) {
        return new InsightReferenceHint(baseParams, insightId);
    }

    /**
     * Creates a {@link MessagesHint}.
     */
    @NonNull
    public static MessagesHint createMessagesHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull String packageName,
            @NonNull List<ChatMessageData> chatMessages) {
        return new MessagesHint(baseParams, packageName, chatMessages);
    }

    /**
     * Creates a {@link NotificationHint}.
     */
    @NonNull
    public static NotificationHint createNotificationHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull NotificationEvent notificationEvent,
            @NonNull Bundle serviceCompat) {
        return new NotificationHint(baseParams, notificationEvent, serviceCompat);
    }

    /**
     * Creates a {@link RecentViewHint}.
     */
    @NonNull
    public static RecentViewHint createRecentViewHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull List<CapturedText> capturedTexts,
            @NonNull ComponentName sourceAppActivityComponentName,
            @Nullable String locusId) {
        return new RecentViewHint(
                baseParams, capturedTexts, sourceAppActivityComponentName, locusId);
    }

    /**
     * Creates a {@link TextClassificationHint}.
     */
    @NonNull
    public static TextClassificationHint createTextClassificationHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull TextClassification.Request textClassificationRequest,
            @NonNull String sessionId) {
        return new TextClassificationHint(baseParams, textClassificationRequest, sessionId);
    }

    /**
     * Creates a {@link UserInputHint}.
     */
    @NonNull
    public static UserInputHint createUserInputHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull UserInputText userInputText,
            @NonNull ComponentName sourceAppActivityComponentName) {
        return new UserInputHint(baseParams, userInputText, sourceAppActivityComponentName);
    }

    /**
     * Creates an {@link AttributionHint}.
     */
    @NonNull
    public static AttributionHint createAttributionHint(
            @NonNull ContextHint.ConstructorParams baseParams,
            @NonNull ContextInsight insight) {
        return new AttributionHint(baseParams, insight);
    }
}
