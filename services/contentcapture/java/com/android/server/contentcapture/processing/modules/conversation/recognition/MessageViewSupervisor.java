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

import android.graphics.RectF;
import android.os.Trace;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.text.TextUtils;
import android.util.Log;

import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.MessageAggregatorSupervisorV2;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.GeometryUtils;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualHierarchyWrapper;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualNodeExtractor;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import com.google.errorprone.annotations.concurrent.GuardedBy;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Agent for supervising and labeling an incoming stream of view updates by their view type. Filters
 * out all views which cannot be labeled accurately using predefined rules.
 */
public final class MessageViewSupervisor {
    private static final String TAG = "ccapiMessageViewSu";

    private static final String AUTO_COMPLETE_TEXT_VIEW_CLASS =
            "android.widget.AutoCompleteTextView";
    private static final String IMAGE_VIEW = "ImageView";
    private static final String EDIT_TEXT = "EditText";

    private final ConversationRulesWrapper mRulesReader;
    private final MessageAggregatorSupervisorV2 mMessageAggregatorSupervisorV2;
    private final ConversationReconstructionConnector.ConversationEventsTrigger mEventsTrigger;

    @GuardedBy("this")
    private Map<String, MessagingAppLabeler> mLabelers;

    private MessageViewSupervisor(
            ConversationReconstructionConnector connector,
            ConversationReconstructionConnector.ConversationEventsTrigger trigger,
            ConversationRulesWrapper rulesReader) {
        mEventsTrigger = trigger;
        mRulesReader = rulesReader;
        mMessageAggregatorSupervisorV2 =
                MessageAggregatorSupervisorV2.create(connector, rulesReader);
    }

    /** Creates a {@link MessageViewSupervisor} that labels views based on rules. */
    public static MessageViewSupervisor create(
            ConversationReconstructionConnector connector,
            ConversationReconstructionConnector.ConversationEventsTrigger trigger,
            ConversationRulesWrapper rulesReader) {
        return new MessageViewSupervisor(connector, trigger, rulesReader);
    }

    /** Processes the update event and session state. */
    public void process(UpdateEvent event, ConversationSessionState stateDataHandler) {
        String packageName = stateDataHandler.getActiveTaskPackageName();
        String activityName = stateDataHandler.getActiveTaskActivityName();

        ConversationRule ruleSet = mRulesReader.getMatchedRuleSet(packageName, activityName);

        if (ruleSet == null) {
            Log.e(
                    TAG,
                    "[MessageViewSupervisor] No rules match for package "
                            + packageName
                            + ", activity "
                            + activityName
                            + ". This should not happen if called from MessageActivitySupervisor.");
            return;
        }

        boolean hasLabel;
        Trace.beginSection("MVS.processViewRules");
        hasLabel = processViewRules(event, packageName, activityName, ruleSet, stateDataHandler);
        Trace.endSection();

        if (hasLabel) {
            mMessageAggregatorSupervisorV2.process(event, stateDataHandler);
        }
    }

    // Label view type using resource ids.
    private boolean processViewRules(
            UpdateEvent event,
            String packageName,
            String activityName,
            ConversationRule ruleSet,
            ConversationSessionState stateDataHandler) {
        if (!labelers().containsKey(packageName)) {
            return false;
        }
        MessagingAppLabeler labeler = labelers().get(packageName);
        VisualHierarchy visualHierarchy = stateDataHandler.getVisualHierarchy();
        VisualHierarchyWrapper wrapper = VisualHierarchyWrapper.create(visualHierarchy);
        RectF windowRectangle = GeometryUtils.windowBoundingBox(stateDataHandler);
        boolean hasLabel = false;
        for (VisualNode node : visualHierarchy.getAllNodes()) {
            hasLabel |=
                    processVisualNode(
                            event,
                            wrapper,
                            node,
                            labeler,
                            activityName,
                            windowRectangle,
                            ruleSet,
                            stateDataHandler);
        }
        return hasLabel;
    }

    /**
     * Annotates the given visual node with a {@link ViewType} label. Returns true if it has a known
     * label, false otherwise.
     */
    private boolean processVisualNode(
            UpdateEvent event,
            VisualHierarchyWrapper wrapper,
            VisualNode node,
            MessagingAppLabeler labeler,
            String activityName,
            RectF windowRectangle,
            ConversationRule ruleSet,
            ConversationSessionState stateDataHandler) {
        boolean isViewTypeDataForNodeAvailable =
                stateDataHandler.getNodeAttributeStore().isViewTypeDataForNodeAvailable(node);

        int viewType =
                isViewTypeDataForNodeAvailable
                        ? stateDataHandler.getNodeAttributeStore().getNodeViewType(node)
                        : ViewType.VIEW_TYPE_UNKNOWN;

        if (isViewTypeDataForNodeAvailable) {
            if (viewType == ViewType.VIEW_TYPE_EXITED_VIEW) {
                return false;
            }
            if (viewType == ViewType.VIEW_TYPE_DELETION_REQUESTED) {
                stateDataHandler
                        .getNodeAttributeStore()
                        .updateNodeViewLabelData(node, ViewType.VIEW_TYPE_EXITED_VIEW, false);
                return false;
            }
        }

        // Annotate the text of the input box.
        if (isViewTypeDataForNodeAvailable && viewType == ViewType.VIEW_TYPE_INPUT_BOX) {
            String inputText = VisualNodeExtractor.text(node).orElse("");
            stateDataHandler.getUIState().setInputBoxText(inputText);
        }

        if (isViewTypeDataForNodeAvailable && viewType != ViewType.VIEW_TYPE_UNKNOWN) {
            stateDataHandler.getNodeAttributeStore().updateNodeViewLabelData(node, viewType, false);
            return true;
        }

        // Process new or UNKNOWN nodes.
        boolean isImageView = false;
        boolean isEditText = false;
        VisualPropertySet visualPropertySet = node.getVisualPropertySet();
        if (visualPropertySet != null) {
            String className = visualPropertySet.getClassName();
            if (!TextUtils.isEmpty(className)) {
                if (className.endsWith(IMAGE_VIEW)) {
                    isImageView = true;
                }
                if (className.endsWith(EDIT_TEXT)
                        || className.equals(AUTO_COMPLETE_TEXT_VIEW_CLASS)) {
                    isEditText = true;
                }
            }
        }

        String text = VisualNodeExtractor.textOrContentDescription(node).orElse("");

        boolean hasExtras = false;
        if (visualPropertySet != null && visualPropertySet.getExtras() != null) {
            String resourceIdExtrasKey =
                    ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey();
            if (!TextUtils.isEmpty(resourceIdExtrasKey)
                    && visualPropertySet.getExtras().containsKey(resourceIdExtrasKey)) {
                hasExtras = true;
            }
        }

        int newViewType = ViewType.VIEW_TYPE_UNKNOWN;
        if (!TextUtils.isEmpty(text) || isImageView || isEditText || hasExtras) {
            newViewType = labelView(labeler, activityName, ruleSet, node, wrapper, windowRectangle);
        }

        stateDataHandler.getNodeAttributeStore().updateNodeViewLabelData(node, newViewType, true);

        if (!isViewTypeDataForNodeAvailable && isMessageTextType(newViewType)) {
            mEventsTrigger.logConversationProcessingEvent(
                    String.valueOf(stateDataHandler.getSessionId()),
                    java.time.Instant.ofEpochMilli(event.getTimestampMillis()),
                    java.time.Instant.now(),
                    node.getAutofillId());
        }

        if (newViewType != ViewType.VIEW_TYPE_UNKNOWN) {
            RectF rectangle = GeometryUtils.boundingBox(wrapper, node);
            RectF normalizedRectangle =
                    GeometryUtils.normalizeBoundingBox(rectangle, windowRectangle);
            stateDataHandler
                    .getNodeAttributeStore()
                    .updateNodeBoundingBox(node, normalizedRectangle);

            if (newViewType == ViewType.VIEW_TYPE_INPUT_BOX) {
                stateDataHandler.getUIState().setInputBoxAutofillId(node.getAutofillId());
                String inputText = VisualNodeExtractor.text(node).orElse("");
                stateDataHandler.getUIState().setInputBoxText(inputText);
            }
            return true;
        }
        return false;
    }

    private int labelView(
            MessagingAppLabeler labeler,
            String activityName,
            ConversationRule ruleSet,
            VisualNode node,
            VisualHierarchyWrapper wrapper,
            RectF windowRectangle) {
        return labeler.forPackageActivityResource(
                labeler.getPackageName(), activityName, node, wrapper, windowRectangle, ruleSet);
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

    private static boolean isMessageTextType(int viewType) {
        return viewType == ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT
            || viewType == ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT
            || viewType == ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT;
    }
}
