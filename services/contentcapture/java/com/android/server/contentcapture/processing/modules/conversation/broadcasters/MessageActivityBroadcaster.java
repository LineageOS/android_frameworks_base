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

package com.android.server.contentcapture.processing.modules.conversation.broadcasters;

import android.annotation.Nullable;
import android.content.ComponentName;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ScreenRule;
import android.text.TextUtils;
import android.util.Log;
import android.view.autofill.AutofillId;
import android.view.contentcapture.ContentCaptureEvent;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.InputBoxClassifier;
import com.android.server.contentcapture.processing.modules.conversation.data.CaptureState;
import com.android.server.contentcapture.processing.modules.conversation.data.ExitReason;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Agent for broadcasting new activity type events directly to the connector. */
public final class MessageActivityBroadcaster {
    private static final String TAG = "ccapiMsgActivityBroa";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final boolean INFO = Log.isLoggable(TAG, Log.INFO);

    private final ConversationReconstructionConnector mConnector;
    private final ConversationRulesWrapper mRulesReader;

    // Set of sessionIds that have entered conversation.
    private final Set<String> mInConversationSet = new HashSet<>();

    /**
     * Creates a {@link MessageActivityBroadcaster} that sends events directly to the provided
     * connector.
     */
    public static MessageActivityBroadcaster create(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        return new MessageActivityBroadcaster(connector, rulesReader);
    }

    private MessageActivityBroadcaster(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        this.mConnector = Objects.requireNonNull(connector);
        this.mRulesReader = Objects.requireNonNull(rulesReader);
    }

    /** Processes the update event and session state. */
    public void process(
            UpdateEvent event, ConversationSessionState stateDataHandler, int activityLabel) {
        if (activityLabel == ScreenRule.ACTIVITY_TYPE_UNKNOWN) {
            if (DEBUG) Log.d(TAG, "process: activityLabel is null");
            return;
        }

        if (DEBUG) {
            Log.d(
                    TAG,
                    "process: activityLabel=" + activityLabel + ", eventType=" + event.getType());
        }

        if (activityLabel != ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW) {
            return; // Only process conversation view related events.
        }

        String packageName = stateDataHandler.getActiveTaskPackageName();
        String activityName = stateDataHandler.getActiveTaskActivityName();
        String sessionId = String.valueOf(stateDataHandler.getSessionId());

        if (TextUtils.isEmpty(packageName) || TextUtils.isEmpty(sessionId)) {
            if (DEBUG) {
                Log.d(TAG, "process: Missing package name or session ID.");
            }
            return;
        }

        ConversationRule ruleSet = mRulesReader.getMatchedRuleSet(packageName, activityName);
        if (ruleSet == null) {
            Log.w(TAG, "No rules match package " + packageName + ", activity " + activityName);
            return;
        }

        Instant timestamp =
                event.getTimestampMillis() > 0
                        ? Instant.ofEpochMilli(event.getTimestampMillis())
                        : Instant.now();

        ComponentName componentName = new ComponentName(packageName, activityName);

        CaptureState captureState =
                CaptureState.createFromComponents(
                        componentName,
                        stateDataHandler.getActiveTaskLocusId(),
                        String.valueOf(stateDataHandler.getSessionId()),
                        timestamp,
                        event.getActivityId(),
                        stateDataHandler.getWindowToken(),
                        /* needsRevision= */ false, // This seems to be the default for activity
                        // events
                        /* isGroupChat= */ false, // Cannot be determined at this stage
                        ruleSet.getNodeExtraMetadataSpec().getExitLocusId());

        int eventType = event.getType();

        // Input box based enter/exit (if enabled)
        if (ruleSet != null && ruleSet.getTurnClusteringRule().isInputBoxStatusDetectionEnabled()) {
            VisualNode node = null;
            AutofillId autofillId = event.getAutofillId();
            if (autofillId != null && stateDataHandler.getVisualHierarchy() != null) {
                node = stateDataHandler.getVisualHierarchy().getNode(autofillId);
            }
            if (node != null && InputBoxClassifier.isInputBoxNode(node, stateDataHandler)) {
                if (eventType == ContentCaptureEvent.TYPE_VIEW_APPEARED
                        && !inConversation(sessionId)) {
                    onConversationEntered(
                            captureState,
                            stateDataHandler.getActiveTaskLocusId(),
                            stateDataHandler);
                    return;
                }
                if (eventType == ContentCaptureEvent.TYPE_VIEW_DISAPPEARED
                        && inConversation(sessionId)) {
                    if (INFO) {
                        Log.i(TAG, "Exit Conversation: input box disappeared");
                    }
                    onConversationExited(
                            captureState,
                            ExitReason.DEFAULT,
                            ruleSet.getTextRule().isDeletionDetectionEnabled());
                    return;
                }
            }
        }

        // Session/Context based enter/exit
        if (!(UpdateEvent.isSessionEvent(eventType)
                || eventType == ContentCaptureEvent.TYPE_CONTEXT_UPDATED)) {
            return;
        }

        String taskLocusId = stateDataHandler.getActiveTaskLocusId();
        Optional<String> exitLocusId =
                Optional.ofNullable(ruleSet.getNodeExtraMetadataSpec().getExitLocusId());
        boolean requiresDeletion = ruleSet.getTextRule().isDeletionDetectionEnabled();

        if (eventType == ContentCaptureEvent.TYPE_SESSION_STARTED
                || eventType == ContentCaptureEvent.TYPE_SESSION_RESUMED) {
            if (inConversation(sessionId)) {
                return;
            }
            boolean inputBoxDetectionEnabled = false;
            if (!inputBoxDetectionEnabled) {
                onConversationEntered(captureState, taskLocusId, stateDataHandler);
                return;
            }
            AutofillId inputBoxAutofillId = stateDataHandler.getUIState().getInputBoxAutofillId();
            if (inputBoxAutofillId == null) {
                if (INFO) {
                    Log.i(
                            TAG,
                            "Skip entering conversation: input box not detected on session start");
                }
                return;
            }
            onConversationEntered(captureState, taskLocusId, stateDataHandler);
            if (INFO) {
                Log.i(TAG, "Enter conversation: input box detected on session start");
            }
            return;
        }

        if (eventType == ContentCaptureEvent.TYPE_SESSION_PAUSED) {
            if (inConversation(sessionId)) {
                onConversationExited(
                        captureState, ExitReason.DEFAULT, /* requiresDeletion= */ false);
            }
            return;
        }

        if (eventType == ContentCaptureEvent.TYPE_SESSION_FINISHED) {
            if (inConversation(sessionId) || requiresDeletion) {
                onConversationExited(captureState, ExitReason.ACTIVITY_DESTROY, requiresDeletion);
            }
            return;
        }

        if (eventType == ContentCaptureEvent.TYPE_CONTEXT_UPDATED) {
            if (!TextUtils.isEmpty(taskLocusId) && !isExitLocusId(taskLocusId, exitLocusId)) {
                if (!inConversation(sessionId)) {
                    onConversationEntered(captureState, taskLocusId, stateDataHandler);
                }
            } else if (isExitLocusId(taskLocusId, exitLocusId)) {
                if (inConversation(sessionId)) {
                    onConversationExited(captureState, ExitReason.LOCUS_ID, requiresDeletion);
                }
            }
        }
    }

    private boolean isExitLocusId(String locusId, Optional<String> exitLocusId) {
        return exitLocusId.isPresent() && locusId.equals(exitLocusId.get());
    }

    private void onConversationEntered(
            CaptureState captureState,
            @Nullable String taskLocusId,
            ConversationSessionState stateDataHandler) {
        synchronized (mInConversationSet) {
            if (!mInConversationSet.add(captureState.vcSessionId())) {
                return; // Already marked as in conversation
            }
        }
        if (INFO) {
            Log.i(
                    TAG,
                    "[component="
                            + captureState.componentName()
                            + "][sessionId="
                            + captureState.vcSessionId()
                            + "] Enter Conversation");
        }
        mConnector.onConversationEntered(captureState);
    }

    private void onConversationExited(
            CaptureState captureState, ExitReason exitReason, boolean requiresDeletion) {
        synchronized (mInConversationSet) {
            if (!mInConversationSet.remove(captureState.vcSessionId())) {
                return; // Not in conversation, or already exited
            }
        }
        if (INFO) {
            Log.i(
                    TAG,
                    "[component="
                            + captureState.componentName()
                            + "][sessionId="
                            + captureState.vcSessionId()
                            + "][exitReason="
                            + exitReason
                            + "][requiresDeletion="
                            + requiresDeletion
                            + "] Exit Conversation");
        }
        mConnector.onConversationExited(captureState, exitReason, requiresDeletion);
    }

    private boolean inConversation(String sessionId) {
        synchronized (mInConversationSet) {
            return mInConversationSet.contains(sessionId);
        }
    }
}
