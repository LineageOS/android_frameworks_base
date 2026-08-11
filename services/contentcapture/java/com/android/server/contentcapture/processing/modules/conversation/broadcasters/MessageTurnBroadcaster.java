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

import android.os.Trace;
import android.service.contentcapture.ConversationRule;
import android.util.Log;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurnData;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Emits valid {@link MessageTurn} instances directly to the connector. */
public final class MessageTurnBroadcaster {
    private static final String TAG = "ccapiMessageTurnBroadc";

    private final ConversationReconstructionConnector mConnector;
    private final ConversationRulesWrapper mRulesReader;

    /** Creates a new MessageTurnBroadcaster instance. */
    public static MessageTurnBroadcaster create(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        return new MessageTurnBroadcaster(connector, rulesReader);
    }

    private MessageTurnBroadcaster(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        this.mConnector = Objects.requireNonNull(connector);
        this.mRulesReader = Objects.requireNonNull(rulesReader);
    }

    /** Processes the update event, session state, and message turn data. */
    public void process(
            UpdateEvent event, // This event parameter seems unused in the original logic
            ConversationSessionState stateDataHandler,
            MessageTurnData messageTurnData) {
        String packageName = stateDataHandler.getActiveTaskPackageName();
        String activityName = stateDataHandler.getActiveTaskActivityName();

        if (packageName == null) {
            return;
        }

        ConversationRule ruleSet = mRulesReader.getMatchedRuleSet(packageName, activityName);
        if (ruleSet == null) {
            Log.w(TAG, "No rules match package " + packageName + ", activity " + activityName);
            return;
        }

        Trace.beginSection("MTB.process");
        List<MessageTurn> turns = messageTurnData.turns();
        if (turns == null || turns.isEmpty()) {
            Trace.endSection();
            return;
        }

        // ConversationReconstructionConnector.onConversationTurn expects a MutableList.
        mConnector.onConversationTurn(
                messageTurnData.state(),
                new ArrayList<>(turns),
                messageTurnData.hasNewMessage(),
                messageTurnData.isScroll());

        Trace.endSection();
    }
}
