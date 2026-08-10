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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entityprocessors;

import android.annotation.Nullable;
import android.service.contentcapture.ConversationRule;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.entities.AlignedPair;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.Map;
import java.util.Optional;

/**
 * Aggregates message elements into a MessageTurn using a defined strategy. This class encapsulates
 * the core logic for constructing a MessageTurn from various extracted pieces of information.
 */
public class SimpleMessageAggregator {

    private final ConversationSessionState mSessionState;
    private final int mSourceKey;
    private final Map<Integer, MessageElement> mMessageElements;
    @Nullable private final ConversationRule mRuleSet;
    @Nullable private final VisualNode mNode;

    public SimpleMessageAggregator(
            ConversationSessionState sessionState,
            int sourceKey,
            Map<Integer, MessageElement> messageElements,
            @Nullable ConversationRule ruleSet,
            @Nullable VisualNode node) {
        this.mSessionState = sessionState;
        this.mSourceKey = sourceKey;
        this.mMessageElements = messageElements;
        this.mRuleSet = ruleSet;
        this.mNode = node;
    }

    /** Aggregates the inputs into an {@link Optional} containing a {@link MessageTurn}. */
    public Optional<MessageTurn> aggregate() {
        MessageElement text = mMessageElements.get(mSourceKey);
        if (text == null) {
            return Optional.empty();
        }

        MessagePreProcessorHandler.Result preProcessResult =
                MessagePreProcessorHandler.apply(text, mRuleSet);
        text = preProcessResult.getText();

        MessageElement title = MessageElementExtractor.getTitleElement(mMessageElements);

        boolean sent =
                preProcessResult
                        .getOutgoingOverride()
                        .orElseGet(
                                () ->
                                        SentStatusResolver.isSentMessage(
                                                mSourceKey, mMessageElements, mRuleSet, title));

        MessageElement contactName =
                ContactNameResolver.getContactNameElement(
                        mSourceKey,
                        mMessageElements,
                        sent,
                        mRuleSet,
                        text.value(),
                        mNode,
                        preProcessResult.getContactNameOverride().orElse(MessageElement.UNKNOWN));

        boolean messageDeletionRequested =
                DeletionHandler.isMessageDeletionRequested(mMessageElements, mRuleSet);
        MessageElement time = MessageElementExtractor.getMessageTimeElement(mMessageElements);
        MessageElement subTitle = MessageElementExtractor.getSubTitleElement(mMessageElements);
        MessageElement date = MessageElementExtractor.getDateElement(mMessageElements, mRuleSet);

        AlignedPair<Integer> alignment =
                AlignmentCalculator.getAlignment(text, mSessionState, mSourceKey, mRuleSet);

        return Optional.of(
                MessageTurn.create(
                        title,
                        subTitle,
                        text,
                        contactName,
                        time,
                        sent,
                        StrategyType.DEFAULT,
                        messageDeletionRequested,
                        alignment.getLeft().orElse(Integer.MIN_VALUE),
                        alignment.getRight().orElse(Integer.MAX_VALUE),
                        text.index(),
                        date));
    }
}
