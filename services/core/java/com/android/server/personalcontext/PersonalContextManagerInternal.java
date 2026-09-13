/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.personalcontext;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.PendingIntent;
import android.app.personalcontext.understander.FeedbackRequest;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.builtin.InlineAutofillData;
import android.service.personalcontext.hint.AutofillInlineRequestHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.NotificationEvent;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.view.textclassifier.TextClassification;

import java.util.Set;
import java.util.function.Consumer;

/**
 * Personal context manager local system service interface.
 */
@Hide
public abstract class PersonalContextManagerInternal {
    /**
     * Called when a notification event occurs.
     *
     * @param event The notification event.
     */
    public abstract void onNotificationEvent(@NonNull NotificationEvent event);

    /**
     * Called when a classify text request occurs.
     *
     * @param userId The userId that triggered this
     * @param sessionId The TextClassification sessionId value for this request
     * @param request The TextClassification request
     */
    public abstract void onTextClassifyRequest(
            int userId, String sessionId, @NonNull TextClassification.Request request);

    /**
     * Triggers a Personal Context service flow with raw data in the form of hints.
     *
     * @param hints raw data to be injected into the context flow
     * @param renderToken optional token(s) indicating which renderer should be used to render
     *     results of this flow to the user; if {@code null} then this flow can be rendered by any
     *     Personal Context renderer
     * @param userId to run the flow as
     */
    public abstract void publishTriggeringHint(
            @NonNull Set<ContextHint> hints, @Nullable Set<RenderToken> renderToken, int userId);

    /**
     * Checks to see if the personal context service is enabled for a given package name and user.
     *
     * @param packageName package to check
     * @param userId user to check
     */
    public abstract boolean isPersonalContextServiceEnabledForPackage(
            String packageName, @UserIdInt int userId);

    /**
     * Publishes an augmented autofill hint along with the associated inline autofill data.
     *
     * @param hint the augmented autofill inline request hint
     * @param data the inline autofill data needed by the renderer
     * @param userId the user id
     */
    public abstract void publishAugmentedAutofillHint(
            @NonNull AutofillInlineRequestHint hint,
            @NonNull InlineAutofillData data,
            int userId);

    /**
     * Triggers disambiguation for a {@link PromptInsight}.
     *
     * @param promptInsight the prompt insight to disambiguate
     * @param onInsightSelected callback invoked when the understander responds with the chosen
     *                          insight (or null if cancelled)
     * @param userId the user ID
     */
    public abstract void triggerPromptDisambiguation(
            @NonNull PromptInsight promptInsight,
            @Nullable Consumer<ContextInsight> onInsightSelected,
            @UserIdInt int userId);

    /**
     * Reports an event that occurred on this insight from a Renderer back to the Understander that
     * published it.
     *
     * @param insight Insight the event occurred on
     * @param eventType Type of event that occurred (see {@code InsightEvent.EVENT_*})
     */
    public abstract void reportInsightEvent(
            @UserIdInt int userId,
            @NonNull ContextInsight insight,
            @InsightEvent.EventType int eventType);

    /**
     * Triggers the user feedback prompt flow for a given insight rendering parameters.
     *
     * @param userId The user id associated with the flow.
     * @param params The {@link PendingIntent} containing the {@code mFeedbackActivity}.
     * @param feedbackRequest The feedback request details, or null if none.
     */
    public abstract void triggerFeedback(
            @UserIdInt int userId,
            @NonNull PendingIntent params,
            @NonNull FeedbackRequest feedbackRequest);
}
