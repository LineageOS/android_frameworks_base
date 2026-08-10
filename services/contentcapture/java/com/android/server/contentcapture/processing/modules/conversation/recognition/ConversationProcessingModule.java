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

import android.annotation.NonNull;
import android.content.Context;
import android.os.Handler;
import android.service.contentcapture.ActivityEvent;
import android.util.Log;
import android.view.contentcapture.ContentCaptureEvent;
import android.view.contentcapture.DataRemovalRequest;

import com.android.server.contentcapture.processing.ContentCaptureProcessingModule;
import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationEventsTrigger;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

public class ConversationProcessingModule extends ContentCaptureProcessingModule {
    private static final String TAG = "ccapiConvModule";

    private static final int MAX_ACTIVE_SESSIONS = 20;
    private final android.util.LruCache<Integer, ConversationSessionState> mStateDataHandlerMap =
            new android.util.LruCache<Integer, ConversationSessionState>(MAX_ACTIVE_SESSIONS) {
                @Override
                protected void entryRemoved(
                        boolean evicted,
                        Integer key,
                        ConversationSessionState oldValue,
                        ConversationSessionState newValue) {
                    if (oldValue != null) {
                        oldValue.clearStateData();
                    }
                }
            };
    private Context mContext;
    private final android.util.LruCache<Integer, MessageActivitySupervisor> mSupervisorMap =
            new android.util.LruCache<>(MAX_ACTIVE_SESSIONS);

    public ConversationProcessingModule(
            Context context, @NonNull Handler handler, @NonNull HintCallback hintCallback) {
        super(handler, hintCallback);
        this.mContext = context;
    }

    @Override
    public void onSessionStarted(ContentCaptureProcessingSessionMetadata metadata) {
        java.util.List<android.service.contentcapture.ConversationRule> convRules =
                new java.util.ArrayList<>();
        for (com.android.server.contentcapture.ContentCaptureProcessingRuleSet ruleSet :
                metadata.ruleSets) {
            for (android.service.contentcapture.ContentCaptureProcessingRule rule :
                    ruleSet.getRules()) {
                if (rule instanceof android.service.contentcapture.ConversationRule) {
                    convRules.add((android.service.contentcapture.ConversationRule) rule);
                }
            }
        }

        MessageActivitySupervisor supervisor =
                MessageActivitySupervisor.create(
                        new ConversationRulesWrapper(convRules, mContext),
                        getHandler(),
                        new ConversationEventsTrigger.HintSender() {
                            @Override
                            public void sendHint(
                                    @NonNull
                                            com.android.server.contentcapture.processing
                                                            .TargetedHint
                                                    hint) {
                                ConversationProcessingModule.this.sendHint(hint);
                            }

                            @Override
                            public void sendHints(
                                    @NonNull
                                            java.util.List<
                                                            com.android.server.contentcapture
                                                                    .processing.TargetedHint>
                                                    hints) {
                                ConversationProcessingModule.this.sendHints(hints);
                            }
                        },
                        mContext.getUserId(),
                        String.valueOf(metadata.sessionId));
        mSupervisorMap.put(metadata.sessionId, supervisor);
    }

    @Override
    public void processEvent(
            ContentCaptureProcessingSessionMetadata metadata,
            ContentCaptureEvent event,
            VisualHierarchy visualHierarchy) {

        getHandler()
                .post(
                        () -> {
                            try {
                                ConversationSessionState stateDataHandler =
                                        mStateDataHandlerMap.get(metadata.sessionId);
                                if (stateDataHandler == null) {
                                    stateDataHandler =
                                            ConversationSessionState.create(
                                                    metadata, visualHierarchy, mContext);
                                    mStateDataHandlerMap.put(metadata.sessionId, stateDataHandler);
                                } else {
                                    stateDataHandler.updateMetadata(metadata);
                                    stateDataHandler.updateVisualHierarchy(visualHierarchy);
                                }

                                UpdateEvent updateEvent = new UpdateEvent(metadata, event);
                                MessageActivitySupervisor supervisor =
                                        mSupervisorMap.get(metadata.sessionId);
                                if (supervisor != null) {
                                    supervisor.processEvent(stateDataHandler, updateEvent);
                                } else {
                                    Log.e(
                                            TAG,
                                            "processEvent async: MessageActivitySupervisor is"
                                                + " null! onSessionStarted was not called or failed"
                                                + " for sessionId="
                                                    + metadata.sessionId);
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "Error in async processing of event", e);
                            }
                        });
    }

    @Override
    public void onDataRemovalRequest(
            ContentCaptureProcessingSessionMetadata metadata, DataRemovalRequest request) {
        // No-op for now
    }

    @Override
    public void onActivitySnapshotRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.service.contentcapture.SnapshotData snapshotData) {
        // No-op for now
    }

    @Override
    public void onActivityLifecycleEvent(ActivityEvent event) {
        // No-op for now
    }

    @Override
    public void onSessionFinished(@NonNull ContentCaptureProcessingSessionMetadata metadata) {
        mSupervisorMap.remove(metadata.sessionId);
        mStateDataHandlerMap.remove(metadata.sessionId);
        com.android.server.contentcapture.processing.modules.conversation.pecan
                .ConversationReconstructionConnector.removeInstance(
                mContext.getUserId(), String.valueOf(metadata.sessionId));
    }
}
