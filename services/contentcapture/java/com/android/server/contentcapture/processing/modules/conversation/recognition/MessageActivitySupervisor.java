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

package com.android.server.contentcapture.processing.modules.conversation.recognition;

import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.text.TextUtils;
import android.util.Log;
import android.view.contentcapture.ContentCaptureEvent;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.GeometryUtils;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.InputBoxClassifier;
import com.android.server.contentcapture.processing.modules.conversation.broadcasters.MessageActivityBroadcaster;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationEventsTrigger;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import com.google.errorprone.annotations.concurrent.GuardedBy;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Agent for supervising and labeling an incoming stream of view updates by their activity type.
 * Filters out all views which cannot be labeled accurately.
 */
public final class MessageActivitySupervisor {

    private static final String TAG = "ccapiMesgeActivityS";
    private final MessageActivityBroadcaster mMessageActivityBroadcaster;
    private final MessageViewSupervisor mMessageViewSupervisor;
    private final ConversationRulesWrapper mRulesReader;

    @GuardedBy("this")
    private Map<String, MessagingAppLabeler> mLabelers;

    private MessageActivitySupervisor(
            ConversationRulesWrapper rulesReader,
            android.os.Handler handler,
            ConversationEventsTrigger.HintSender hintSender,
            int userId,
            String sessionId) {
        mRulesReader = rulesReader;
        com.android.server.contentcapture.processing.modules.conversation.pecan
                        .ConversationEventsTrigger
                trigger =
                        new com.android.server.contentcapture.processing.modules.conversation.pecan
                                .ConversationEventsTrigger(hintSender);
        ConversationReconstructionConnector connector =
                ConversationReconstructionConnector.getInstance(
                        trigger, handler, userId, sessionId);
        mMessageActivityBroadcaster = MessageActivityBroadcaster.create(connector, rulesReader);
        mMessageViewSupervisor = MessageViewSupervisor.create(connector, trigger, rulesReader);
    }

    /** Creates a new MessageActivitySupervisor instance. */
    public static MessageActivitySupervisor create(
            ConversationRulesWrapper rulesReader,
            android.os.Handler handler,
            ConversationEventsTrigger.HintSender hintSender,
            int userId,
            String sessionId) {
        return new MessageActivitySupervisor(rulesReader, handler, hintSender, userId, sessionId);
    }

    /** Processes the given update event for the session. */
    public void processEvent(ConversationSessionState stateDataHandler, UpdateEvent event) {
        String packageName = stateDataHandler.getActiveTaskPackageName();
        String activityName = stateDataHandler.getActiveTaskActivityName();

        ConversationRule ruleSet = mRulesReader.getMatchedRuleSet(packageName, activityName);
        if (ruleSet == null) {
            return;
        }

        String locusId = stateDataHandler.getActiveTaskLocusId();
        if (!TextUtils.isEmpty(locusId)) {
            stateDataHandler.getUIState().setTaskLocusId(locusId);
        }

        boolean isLocusIdExitEvent =
                event.getType() == ContentCaptureEvent.TYPE_CONTEXT_UPDATED
                        && isExitLocusId(locusId, ruleSet);
        if (event.getType() == ContentCaptureEvent.TYPE_SESSION_PAUSED || isLocusIdExitEvent) {
            clearAnnotations(event, isLocusIdExitEvent, stateDataHandler);
        }

        int label = labelActivity(packageName, activityName);

        if (label != ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW) {
            return;
        }

        boolean isSingleActivityInNoneConvView =
                isSingleActivityInNoneConversationView(stateDataHandler, ruleSet);
        if ((event.getType() == ContentCaptureEvent.TYPE_VIEW_TREE_APPEARED
                        || event.getType() == ContentCaptureEvent.TYPE_SESSION_FLUSH)
                && !isSingleActivityInNoneConvView) {
            mMessageViewSupervisor.process(event, stateDataHandler);
        }

        if (UpdateEvent.isSessionEvent(event.getType())
                || event.getType() == ContentCaptureEvent.TYPE_CONTEXT_UPDATED) {
            mMessageActivityBroadcaster.process(event, stateDataHandler, label);
        }

        if (ruleSet != null
                && ruleSet.getTurnClusteringRule().isInputBoxStatusDetectionEnabled()
                && (event.getType() == ContentCaptureEvent.TYPE_VIEW_APPEARED
                        || event.getType() == ContentCaptureEvent.TYPE_VIEW_DISAPPEARED)) {
            VisualNode node = null;
            android.view.autofill.AutofillId autofillId = event.getAutofillId();
            if (autofillId != null && stateDataHandler.getVisualHierarchy() != null) {
                node = stateDataHandler.getVisualHierarchy().getNode(autofillId);
            }
            if (node != null) {
                boolean isAnnotatedInputBox =
                        stateDataHandler
                                        .getNodeAttributeStore()
                                        .isViewTypeDataForNodeAvailable(node)
                                && stateDataHandler.getNodeAttributeStore().getNodeViewType(node)
                                        == ViewType.VIEW_TYPE_INPUT_BOX;

                boolean inputBoxDetected =
                        InputBoxClassifier.checkAndLabelInputBoxNode(
                                node,
                                ruleSet,
                                GeometryUtils.windowBoundingBox(stateDataHandler),
                                stateDataHandler);

                if (isAnnotatedInputBox || inputBoxDetected) {
                    mMessageActivityBroadcaster.process(event, stateDataHandler, label);
                }

                if (isAnnotatedInputBox
                        && event.getType() == ContentCaptureEvent.TYPE_VIEW_DISAPPEARED) {
                    stateDataHandler.getUIState().setInputBoxAutofillId(null);
                    clearAnnotations(event, /* isLocusIdExitEvent= */ true, stateDataHandler);
                }
            }
        }
    }

    private void clearAnnotations(
            UpdateEvent event,
            boolean isLocusIdExitEvent,
            ConversationSessionState stateDataHandler) {

        stateDataHandler.getNodeAttributeStore().clear();

        if (isLocusIdExitEvent) {
            stateDataHandler.clearUIState();
        }
    }

    private int labelActivity(String packageName, String activityName) {
        MessagingAppLabeler labeler = labelers().get(packageName);
        if (labeler != null) {
            return labeler.forActivity(activityName);
        }
        return ScreenRule.ACTIVITY_TYPE_UNKNOWN;
    }

    private synchronized Map<String, MessagingAppLabeler> labelers() {
        if (mLabelers == null) {
            Map<String, MessagingAppLabeler> labelers = new HashMap<>();
            for (ConversationRule ruleSet : mRulesReader.getRuleSets()) {
                MessagingAppLabeler labeler = MessagingAppLabeler.create(ruleSet);
                labelers.put(labeler.getPackageName(), labeler);
            }
            mLabelers = Collections.unmodifiableMap(labelers);
        }
        return mLabelers;
    }

    private boolean isSingleActivityInNoneConversationView(
            ConversationSessionState stateDataHandler, ConversationRule ruleSet) {
        String exitLocusId = ruleSet.getNodeExtraMetadataSpec().getExitLocusId();
        if (exitLocusId == null) {
            return false;
        }
        String lastSeenLocusId = stateDataHandler.getActiveTaskLocusId();
        return exitLocusId.equals(lastSeenLocusId);
    }

    private boolean isExitLocusId(String locusId, ConversationRule ruleSet) {
        String exitLocusId = ruleSet.getNodeExtraMetadataSpec().getExitLocusId();
        if (exitLocusId != null) {
            return exitLocusId.equals(locusId);
        }
        return false;
    }
}
