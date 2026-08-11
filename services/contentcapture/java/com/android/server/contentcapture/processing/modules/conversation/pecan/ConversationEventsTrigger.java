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

package com.android.server.contentcapture.processing.modules.conversation.pecan;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.assist.ActivityId;
import android.content.ComponentName;
import android.service.personalcontext.hint.ChatMessageContentCaptureData;
import android.service.personalcontext.hint.ChatMessageData;
import android.service.personalcontext.hint.ContentCaptureConversationEvent;
import android.service.personalcontext.hint.ContentCaptureConversationEvent.ConversationEnterEvent;
import android.service.personalcontext.hint.ContentCaptureConversationEvent.ConversationExitEvent;
import android.service.personalcontext.hint.ContentCaptureConversationEvent.ConversationProcessingEvent;
import android.service.personalcontext.hint.ContentCaptureConversationEvent.ConversationUpdateEvent;
import android.service.personalcontext.hint.ContentCaptureConversationHint;
import android.service.personalcontext.hint.ConversationData;
import android.service.personalcontext.hint.HintInvalidationHint;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.ConversationActivityId;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.ConversationFragment;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.ConversationScopedId;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.ConversationSessionId;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.InputBoxAutofillId;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.InputBoxText;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.KeyboardShown;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.LocusId;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.Message;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector.UserActivity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class ConversationEventsTrigger
        implements ConversationReconstructionConnector.ConversationEventsTrigger {
    private static final String TAG = "ConvEventsTrigger";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final boolean INFO = Log.isLoggable(TAG, Log.INFO);

    private static final boolean ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION = true;
    // Static versions of the event type checks
    private static final Set<UserActivity> START_OR_RESUME_EVENTS =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Set.of(
                                    UserActivity.CONVERSATION_ENTERED,
                                    UserActivity.CONVERSATION_ON_SCREEN_RESUMED)));
    private static final Set<UserActivity> EXIT_OR_PAUSED_EVENTS =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Set.of(
                                    UserActivity.CONVERSATION_ON_SCREEN_PAUSED,
                                    UserActivity.CONVERSATION_EXITED)));

    /** Interface for sending context hints. */
    public interface HintSender {
        /** Sends a single hint. */
        void sendHint(@NonNull com.android.server.contentcapture.processing.TargetedHint hint);

        /** Sends a list of hints. */
        void sendHints(
                @NonNull
                        java.util.List<com.android.server.contentcapture.processing.TargetedHint>
                                hints);
    }

    private final HintSender mHintSender;
    @Nullable private UUID mLatestConversationUpdateHintId = null;

    public ConversationEventsTrigger(@NonNull HintSender hintSender) {
        this.mHintSender = Objects.requireNonNull(hintSender);
    }

    @Override
    public void logConversationUpdateEvent(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment,
            Instant processingStartTimeStamp,
            Instant processingCompletionTimeStamp) {
        if (ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION) {
            // Determine event type and log accordingly
            if (isStartOrResumeEvent(conversationFragment)) {
                maybeLogConversationEnterOrResumedEvent(
                        conversationSessionId, conversationFragment);
            } else if (isExitOrPausedEvent(conversationFragment)) {
                maybeLogConversationExitOrPausedEvent(conversationSessionId, conversationFragment);
            } else {
                // Regular update event
                ConversationData conversationData =
                        toConversationData(
                                conversationSessionId,
                                conversationFragment,
                                processingStartTimeStamp,
                                processingCompletionTimeStamp);
                if (conversationData != null) {
                    ConversationUpdateEvent event =
                            new ConversationUpdateEvent(
                                    getConversationSessionIdString(
                                            conversationSessionId, conversationFragment),
                                    processingStartTimeStamp,
                                    processingCompletionTimeStamp,
                                    conversationData);
                    publishTriggeringHint(event);
                }
            }
        }
    }

    @Override
    public void removeAllByPackage(String packageName) {
        if (INFO) {
            Log.i(
                    TAG,
                    "removeAllByPackage called for: " + packageName + ". No direct action in PCM.");
        }
    }

    private void maybeLogConversationEnterOrResumedEvent(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment) {
        ConversationEnterEvent event =
                new ConversationEnterEvent(
                        getConversationSessionIdString(conversationSessionId, conversationFragment),
                        conversationFragment.captureTimestamp, // startTime
                        Instant.now());
        publishTriggeringHint(event);
    }

    private void maybeLogConversationExitOrPausedEvent(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment) {
        ConversationExitEvent event =
                new ConversationExitEvent(
                        getConversationSessionIdString(conversationSessionId, conversationFragment),
                        conversationFragment.captureTimestamp,
                        Instant.now());
        publishTriggeringHint(event);
    }

    @Override
    public void logConversationProcessingEvent(
            String conversationSessionId,
            Instant eventTimestamp,
            Instant startProcessingTimestamp,
            AutofillId messageAutofillId) {
        if (ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION) {
            ConversationProcessingEvent event =
                    new ConversationProcessingEvent(
                            conversationSessionId,
                            eventTimestamp,
                            startProcessingTimestamp,
                            messageAutofillId);
            publishTriggeringHint(event);
        }
    }

    /** Publishes a triggering hint for the conversation event. */
    public void publishTriggeringHint(ContentCaptureConversationEvent conversationEvent) {
        if (INFO) {
            Log.i(
                    TAG,
                    "Publishing ConversationEvent: "
                            + conversationEvent.getClass().getSimpleName()
                            + " for session "
                            + conversationEvent.getConversationSessionId());
        }

        if (ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION) {
            ContentCaptureConversationHint conversationHint =
                    new ContentCaptureConversationHint.Builder(conversationEvent).build();
            List<com.android.server.contentcapture.processing.TargetedHint> targetedHints =
                    new ArrayList<>();

            // Default destination for these hints
            java.util.EnumSet<com.android.server.contentcapture.processing.TargetedHint.Destination>
                    destinations =
                            java.util.EnumSet.of(
                                    com.android.server.contentcapture.processing.TargetedHint
                                            .Destination.ACE);

            targetedHints.add(
                    new com.android.server.contentcapture.processing.TargetedHint(
                            conversationHint, destinations));

            if (conversationEvent instanceof ConversationUpdateEvent) {
                ConversationUpdateEvent updateEvent = (ConversationUpdateEvent) conversationEvent;
                if (updateEvent.getConversationData().isLastMessageFromTheUser()) {
                    if (mLatestConversationUpdateHintId != null) {
                        HintInvalidationHint hintInvalidationRequest =
                                new HintInvalidationHint.Builder(mLatestConversationUpdateHintId)
                                        .build();
                        targetedHints.add(
                                new com.android.server.contentcapture.processing.TargetedHint(
                                        hintInvalidationRequest, destinations));
                        if (INFO) {
                            Log.i(
                                    TAG,
                                    "Last message is from the user, publishing a"
                                            + " HintInvalidationHint");
                        }
                    }
                }
                mLatestConversationUpdateHintId = conversationHint.getHintId();
            }

            if (targetedHints.size() == 1) {
                if (INFO) Log.i(TAG, "Successfully sent 1 hint to HintSender.");
                mHintSender.sendHint(targetedHints.get(0));
            } else if (targetedHints.size() > 1) {
                if (INFO) {
                    Log.i(
                            TAG,
                            "Successfully sent " + targetedHints.size() + " hints to HintSender.");
                }
                mHintSender.sendHints(targetedHints);
            }
        } else {
            if (INFO) {
                Log.i(
                        TAG,
                        "ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION is false, hints will not be"
                                + " published.");
            }
        }
    }

    @Nullable
    private ConversationData toConversationData(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment,
            Instant processingStartTimeStamp,
            Instant processingCompletionTimeStamp) {
        if (!ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION) {
            return null;
        }

        String conversationTitle = "";
        boolean lastMessageFromTheUser = false;
        if (!conversationFragment.messages.isEmpty()) {
            conversationTitle = conversationFragment.messages.get(0).title;
            lastMessageFromTheUser =
                    conversationFragment.messages.get(conversationFragment.messages.size() - 1)
                            .isSent;
        }

        Set<ConversationScopedId> scopedIds = conversationFragment.conversationScopedIds;

        ActivityId activityId = getActivityId(scopedIds);
        boolean keyboardShown = isKeyboardShown(scopedIds);
        AutofillId inputBoxAutofillId = getInputBoxAutofillId(scopedIds);
        String inputBoxText = getInputBoxText(scopedIds);
        ComponentName componentName = conversationSessionId.componentName;

        ConversationData.Builder conversationDataBuilder =
                new ConversationData.Builder()
                        .setActivityId(activityId)
                        .setProcessingStartTimestamp(processingStartTimeStamp)
                        .setProcessingEndTimestamp(processingCompletionTimeStamp)
                        .setKeyboardShown(keyboardShown)
                        .setLastMessageFromTheUser(lastMessageFromTheUser)
                        .setConversationTitle(conversationTitle)
                        .setComponentName(componentName)
                        .setInputBoxAutofillId(inputBoxAutofillId)
                        .setInputBoxText(inputBoxText)
                        .setHasNewMessage(!conversationFragment.isScroll);

        List<ChatMessageData> chatMessages =
                conversationFragment.messages.stream()
                        .map(this::toChatMessageData)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());

        return conversationDataBuilder.setChatMessages(chatMessages).build();
    }

    @Nullable
    private ChatMessageData toChatMessageData(Message message) {
        if (!ENABLE_CONTENT_CAPTURE_PECAN_ACE_INTEGRATION) {
            return null;
        }

        String dateText = message.date != null ? message.date : "";
        AutofillId autofillId = message.autofillId;

        if (autofillId == null) {
            Log.w(TAG, "ERROR: AutofillId is null for the message, not sharing any data.");
            return null;
        }

        return new ChatMessageData.Builder()
                .setText(message.text)
                .setAuthor(message.contactName)
                .setReferenceTime(message.renderingTimestamp)
                .setOutgoingMessage(message.isSent)
                .setContentCaptureData(
                        new ChatMessageContentCaptureData.Builder()
                                .setRawTimeString(message.timestamp)
                                .setRawDateString(dateText)
                                .setAutofillId(autofillId)
                                .build())
                .build();
    }

    private String getConversationSessionIdString(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment) {
        String sessionId = conversationSessionId.id;
        Optional<LocusId> locusIdOptional =
                ConversationReconstructionConnector.findScopedIdInstances(
                                conversationFragment.conversationScopedIds, LocusId.class)
                        .stream()
                        .findFirst();

        if (locusIdOptional.isPresent()) {
            String locusId = locusIdOptional.get().getId();
            if (!locusId.isEmpty()) {
                return sessionId + "_" + locusId;
            }
        }
        return sessionId;
    }

    // Helper methods to extract info from Set<ConversationScopedId>
    @Nullable
    private AutofillId getInputBoxAutofillId(Set<ConversationScopedId> ids) {
        return ConversationReconstructionConnector.findScopedIdInstances(
                        ids, InputBoxAutofillId.class)
                .stream()
                .findFirst()
                .map(scopedId -> scopedId.autofillId)
                .orElse(null);
    }

    @Nullable
    private ActivityId getActivityId(Set<ConversationScopedId> ids) {
        return ConversationReconstructionConnector.findScopedIdInstances(
                        ids, ConversationActivityId.class)
                .stream()
                .findFirst()
                .map(scopedId -> scopedId.activityId)
                .orElse(null);
    }

    private boolean isKeyboardShown(Set<ConversationScopedId> ids) {
        return ConversationReconstructionConnector.findScopedIdInstances(ids, KeyboardShown.class)
                .stream()
                .findFirst()
                .map(scopedId -> scopedId.isShown)
                .orElse(false);
    }

    private String getInputBoxText(Set<ConversationScopedId> ids) {
        return ConversationReconstructionConnector.findScopedIdInstances(ids, InputBoxText.class)
                .stream()
                .findFirst()
                .map(scopedId -> scopedId.text)
                .orElse("");
    }

    private boolean isStartOrResumeEvent(ConversationFragment conversationFragment) {
        return START_OR_RESUME_EVENTS.contains(conversationFragment.userActivity);
    }

    private boolean isExitOrPausedEvent(ConversationFragment conversationFragment) {
        return EXIT_OR_PAUSED_EVENTS.contains(conversationFragment.userActivity);
    }
}
