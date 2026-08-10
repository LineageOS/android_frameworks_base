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

package com.android.server.contentcapture.processing.modules.conversation.aggregators;

import static com.android.server.contentcapture.processing.modules.conversation.aggregators.messageutils.MessageTurnMerger
        .mergeAndOrderMessageTurns;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static java.util.stream.Collectors.toCollection;

import android.annotation.Nullable;
import android.content.ComponentName;
import android.graphics.Insets;
import android.os.Trace;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.TextRule.TitleModifier;
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.service.contentcapture.conversation.TurnClusteringRule.AggregationStrategy;
import android.text.TextUtils;
import android.view.View;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.modules.conversation.aggregators.entities.ContactTitle;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.entities.NewMessageFlags;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.entityprocessors.Aggregators;
import com.android.server.contentcapture.processing.modules.conversation.broadcasters.MessageTurnBroadcaster;
import com.android.server.contentcapture.processing.modules.conversation.data.CaptureState;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageState;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurnData;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Terminating annotator that iterates over a labeled VisualHierarchy to collect valid {@link
 * MessageTurn} instances from this and emit them using any injected listeners.
 */
public final class MessageAggregatorSupervisorV2 {

    private final Map<String, List<MessageTurnAggregationStrategy>> mStrategies;
    private final ConversationRulesWrapper mRulesReader;
    private final MessageTurnBroadcaster mMessageTurnBroadcaster;

    private MessageAggregatorSupervisorV2(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        mRulesReader = rulesReader;
        mStrategies = createStrategies(rulesReader);
        mMessageTurnBroadcaster = MessageTurnBroadcaster.create(connector, rulesReader);
    }

    /** Creates a new instance of {@link MessageAggregatorSupervisorV2}. */
    public static MessageAggregatorSupervisorV2 create(
            ConversationReconstructionConnector connector, ConversationRulesWrapper rulesReader) {
        return new MessageAggregatorSupervisorV2(connector, rulesReader);
    }

    static MessageTurn applyTitleModifier(MessageTurn mt, TitleModifier titleModifier) {
        String currentTitle = mt.conversationTitle().value();
        Optional<String> matchedSuffix =
                titleModifier.getDeleteTextSuffixes().stream()
                        .filter(currentTitle::endsWith)
                        .findFirst();
        if (matchedSuffix.isPresent()) {
            String suffix = matchedSuffix.get();
            String newTitle = currentTitle.substring(0, currentTitle.length() - suffix.length());
            if (!newTitle.trim().isEmpty()) {
                mt = mt.updateTitle(mt.conversationTitle().updateValue(newTitle));
            }
        }
        return mt;
    }

    private static boolean processAllMessageTurns(
            List<MessageTurn> messageTurns,
            boolean needsRevision,
            boolean needsPartialCheck,
            boolean startsFromTop,
            UpdateEvent event,
            @Nullable String exitLocusId,
            ConversationRule ruleSet,
            boolean parseInputBoxAutofillId,
            boolean postUpdateOnKeyboardCollapsed,
            boolean enableContentCheckStrategy,
            boolean enableInputBoxTextAnnotation,
            ConversationSessionState stateDataHandler,
            MessageTurnBroadcaster messageTurnBroadcaster) {

        boolean isGroupChat = false;
        final MessageState lastMessageState = stateDataHandler.getUIState().getMessageState();
        final MessageState latestMessagesState =
                stateDataHandler.getUIState().getLatestMessageState();

        boolean enableSortMessagesByIndex =
                ruleSet.getTurnClusteringRule().isSortingByLayoutIndexEnabled();

        int contentCheckStrategy;
        if (enableContentCheckStrategy) {
            int strategy = ruleSet.getTurnClusteringRule().getContentCheckStrategy();
            contentCheckStrategy =
                    strategy != 0
                            ? strategy
                            : TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_ONLY;
        } else {
            contentCheckStrategy = 0;
        }

        int fewMessagesThreshold =
                ruleSet.getTurnClusteringRule().getInitialBurstMessageThreshold() > 0
                        ? ruleSet.getTurnClusteringRule().getInitialBurstMessageThreshold()
                        : 3;

        if (ruleSet.getTurnClusteringRule().getAncestorDepth() > 0 && messageTurns.size() > 1) {
            int minLeft = Integer.MAX_VALUE;
            int maxRight = Integer.MIN_VALUE;
            for (MessageTurn message : messageTurns) {
                if (message.leftAlignment() != Integer.MIN_VALUE) {
                    minLeft = min(message.leftAlignment(), minLeft);
                }
                if (message.rightAlignment() != Integer.MAX_VALUE) {
                    maxRight = max(maxRight, message.rightAlignment());
                }
            }

            boolean enableRTL = ruleSet.getTurnClusteringRule().isApplyRtlAdjustments();
            boolean isRTL =
                    TextUtils.getLayoutDirectionFromLocale(Locale.getDefault())
                                    == View.LAYOUT_DIRECTION_RTL
                            && enableRTL;

            List<MessageTurn> updatedTurns = new ArrayList<>();
            for (MessageTurn messageTurn : messageTurns) {
                boolean isSent = messageTurn.isSent();
                if (messageTurn.leftAlignment() == minLeft
                        && messageTurn.rightAlignment() != maxRight) {
                    isSent = false;
                } else if (messageTurn.rightAlignment() == maxRight
                        && messageTurn.leftAlignment() != minLeft) {
                    isSent = true;
                }
                isSent = isRTL != isSent; // Simplified XOR
                updatedTurns.add(messageTurn.updateIsSent(isSent));
            }
            messageTurns =
                    mergeAndOrderMessageTurns(
                            List.copyOf(updatedTurns),
                            lastMessageState.lastMessages(),
                            needsPartialCheck,
                            startsFromTop,
                            enableSortMessagesByIndex,
                            contentCheckStrategy,
                            fewMessagesThreshold,
                            stateDataHandler);
        } else {
            messageTurns =
                    mergeAndOrderMessageTurns(
                            messageTurns,
                            lastMessageState.lastMessages(),
                            needsPartialCheck,
                            startsFromTop,
                            enableSortMessagesByIndex,
                            contentCheckStrategy,
                            fewMessagesThreshold,
                            stateDataHandler);
        }

        if (messageTurns == null || messageTurns.isEmpty()) {
            return false;
        }

        String inputBoxTextString =
                enableInputBoxTextAnnotation
                        ? stateDataHandler.getUIState().getInputBoxText()
                        : null;
        AutofillId inputBoxAutofillId =
                parseInputBoxAutofillId
                        ? stateDataHandler.getUIState().getInputBoxAutofillId()
                        : null;

        MessageState messageState =
                MessageState.create(
                        messageTurns,
                        String.valueOf(stateDataHandler.getSessionId()),
                        TextUtils.isEmpty(inputBoxTextString));

        boolean isKeyboardShownNow = false;
        if (postUpdateOnKeyboardCollapsed) {
            boolean isKeyboardShownBefore = stateDataHandler.getUIState().getKeyBoardState();
            Insets currentInsets = event.getInsets();
            isKeyboardShownNow = currentInsets != null && currentInsets.bottom > 500;
            stateDataHandler.getUIState().setKeyBoardState(isKeyboardShownNow);
            if ((!isKeyboardShownBefore || isKeyboardShownNow)
                    && messageState.equalsByContents(lastMessageState)) {
                return false;
            }
        } else if (messageState.equalsByContents(lastMessageState)) {
            return false;
        }

        List<MessageTurn> collatedLatestMessageTurns =
                latestMessagesState.lastMessages().stream().collect(toCollection(ArrayList::new));

        com.android.server.contentcapture.processing.modules.conversation.aggregators.entities
                        .NewMessageFlags
                newMessageFlags =
                        computeNewMessageFlags(
                                collatedLatestMessageTurns, messageTurns, needsPartialCheck);
        boolean hasNewMessage = newMessageFlags.hasNewMessage();
        boolean isScroll = newMessageFlags.isScroll();

        if (hasNewMessage) {
            collatedLatestMessageTurns.clear();
            collatedLatestMessageTurns.addAll(messageTurns);
        }

        List<MessageTurn> latestMessageTurns = List.copyOf(collatedLatestMessageTurns);
        if (needsRevision) {
            List<
                            com.android.server.contentcapture.processing.modules.conversation
                                    .aggregators.entities.ContactTitle>
                    participants =
                            messageState.lastMessages().stream()
                                    .map(
                                            turn ->
                                                    new com.android.server.contentcapture.processing
                                                                    .modules.conversation
                                                                    .aggregators.entities
                                                                    .ContactTitle.Builder()
                                                            .setContactName(
                                                                    turn.contactName().value())
                                                            .setTitle(
                                                                    turn.conversationTitle()
                                                                            .value())
                                                            .build())
                                    .collect(Collectors.toList());
            com.android.server.contentcapture.processing.modules.conversation.aggregators.entities
                            .IndividualChatPair
                    individualChatPair = getIndividualChatPair(participants);
            isGroupChat = !individualChatPair.isIndividualChat();
            if (individualChatPair.isReceivedOnly()) {
                needsRevision = false;
            }
        }

        stateDataHandler.getUIState().setMessageState(messageState);
        stateDataHandler
                .getUIState()
                .setLatestMessageState(
                        MessageState.create(
                                latestMessageTurns,
                                String.valueOf(stateDataHandler.getSessionId())));

        boolean isKeyboardShown = false;
        if (parseInputBoxAutofillId) {
            if (postUpdateOnKeyboardCollapsed) {
                isKeyboardShown = isKeyboardShownNow;
            } else {
                Insets insets = event.getInsets();
                if (insets != null) {
                    isKeyboardShown = insets.bottom > 500;
                }
            }
        }

        ComponentName componentName =
                new ComponentName(
                        stateDataHandler.getActiveTaskPackageName(),
                        stateDataHandler.getActiveTaskActivityName());
        CaptureState captureState =
                CaptureState.createFromComponents(
                        componentName,
                        stateDataHandler.getActiveTaskLocusId(),
                        String.valueOf(stateDataHandler.getSessionId()),
                        Instant.ofEpochMilli(event.getTimestampMillis()),
                        event.getActivityId(),
                        stateDataHandler.getWindowToken(),
                        needsRevision,
                        isGroupChat,
                        exitLocusId,
                        inputBoxAutofillId,
                        inputBoxTextString,
                        isKeyboardShown);

        MessageTurnData messagesTurnData =
                MessageTurnData.create(
                        MessageTurnData.MESSAGE_TURN_STRATEGY,
                        captureState,
                        messageTurns,
                        hasNewMessage,
                        isScroll);
        messageTurnBroadcaster.process(event, stateDataHandler, messagesTurnData);

        return true;
    }

    static boolean processZeroStateTurns(
            List<MessageTurn> zeroStateTurns,
            @Nullable String exitLocusId,
            UpdateEvent event,
            ConversationSessionState stateDataHandler,
            MessageTurnBroadcaster messageTurnBroadcaster) {
        final MessageState lastZeroMessageState = stateDataHandler.getUIState().getZeroState();

        boolean isZeroStateNewMessage =
                computeZeroStateNewMessage(zeroStateTurns, lastZeroMessageState.lastMessages());

        stateDataHandler
                .getUIState()
                .setZeroState(
                        MessageState.create(
                                zeroStateTurns, String.valueOf(stateDataHandler.getSessionId())));

        ComponentName cp =
                new ComponentName(
                        stateDataHandler.getActiveTaskPackageName(),
                        stateDataHandler.getActiveTaskActivityName());
        CaptureState captureState =
                CaptureState.createFromComponents(
                        cp,
                        stateDataHandler.getActiveTaskLocusId(),
                        String.valueOf(stateDataHandler.getSessionId()),
                        Instant.ofEpochMilli(event.getTimestampMillis()),
                        event.getActivityId(),
                        stateDataHandler.getWindowToken(),
                        /* needsRevision= */ false,
                        /* isGroupChat= */ false,
                        exitLocusId);

        MessageTurnData messageTurnData =
                MessageTurnData.create(
                        MessageTurnData.STRATEGY_ZERO_STATE,
                        captureState,
                        zeroStateTurns,
                        isZeroStateNewMessage,
                        /* isScroll= */ false);
        messageTurnBroadcaster.process(event, stateDataHandler, messageTurnData);

        return true;
    }

    static boolean computeZeroStateNewMessage(
            List<MessageTurn> zeroStateTurns, List<MessageTurn> lastZeroMessageTurns) {
        if (lastZeroMessageTurns.isEmpty()) {
            return !zeroStateTurns.isEmpty();
        }
        return zeroStateTurns.size() > lastZeroMessageTurns.size();
    }

    private static com.android.server.contentcapture.processing.modules.conversation.aggregators
                    .entities.NewMessageFlags
            computeNewMessageFlags(
                    List<MessageTurn> latestMessageTurns,
                    List<MessageTurn> currentMessageTurns,
                    boolean needsPartialCheck) {
        boolean hasNewMessage = false;
        boolean isScroll = false;
        if (latestMessageTurns.isEmpty()) {
            hasNewMessage = true;
        } else {
            MessageTurn lastCurrentMessageTurn = currentMessageTurns.getLast();
            MessageTurn lastLatestMessageTurn = latestMessageTurns.getLast();

            boolean lastCurrentInLatest =
                    latestMessageTurns.stream()
                            .anyMatch(
                                    msg ->
                                            msg.equalsByContents(
                                                    lastCurrentMessageTurn, needsPartialCheck));

            if (lastCurrentInLatest) {
                int matchedLen = min(currentMessageTurns.size() - 1, latestMessageTurns.size());
                if (matchedLen > 0) {
                    List<MessageTurn> latestSub =
                            latestMessageTurns.subList(
                                    latestMessageTurns.size() - matchedLen,
                                    latestMessageTurns.size());
                    List<MessageTurn> currentSub =
                            currentMessageTurns.subList(
                                    currentMessageTurns.size() - 1 - matchedLen,
                                    currentMessageTurns.size() - 1);
                    hasNewMessage = messageTurnsMatch(latestSub, currentSub, needsPartialCheck);
                } else {
                    hasNewMessage = false;
                }

                if (!hasNewMessage
                        && !lastCurrentMessageTurn.equalsByContents(
                                lastLatestMessageTurn, needsPartialCheck)) {
                    isScroll = true;
                }
            } else {
                boolean lastLatestInCurrent =
                        currentMessageTurns.stream()
                                .anyMatch(
                                        msg ->
                                                msg.equalsByContents(
                                                        lastLatestMessageTurn, needsPartialCheck));
                if (!lastLatestInCurrent) {
                    isScroll = true;
                } else {
                    hasNewMessage = true;
                }
            }
        }
        return NewMessageFlags.create(hasNewMessage, isScroll);
    }

    static com.android.server.contentcapture.processing.modules.conversation.aggregators.entities
                    .IndividualChatPair
            getIndividualChatPair(Collection<ContactTitle> participants) {
        boolean individualChat =
                participants.size() <= 2
                        && participants.stream()
                                        .filter(turn -> turn.contactName().equals(turn.title()))
                                        .count()
                                == 1;
        boolean receivedOnly = individualChat && participants.size() == 1;
        return com.android.server.contentcapture.processing.modules.conversation.aggregators
                .entities.IndividualChatPair.create(individualChat, receivedOnly);
    }

    private static Map<String, List<MessageTurnAggregationStrategy>> createStrategies(
            ConversationRulesWrapper rulesReader) {
        Map<String, List<MessageTurnAggregationStrategy>> strategies = new HashMap<>();
        for (ConversationRule ruleSet : rulesReader.getRuleSets()) {
            String packageName = ruleSet.getAppScope().getPackageName();
            for (AggregationStrategy strategy :
                    ruleSet.getTurnClusteringRule().getAggregationStrategies()) {
                switch (strategy.getStrategy()) {
                    case AggregationStrategy.AGGREGATION_STRATEGY_SIMPLE_LOWEST_COMMON_ANCESTOR:
                        strategies
                                .computeIfAbsent(packageName, k -> new ArrayList<>())
                                .add(
                                        LowestCommonAncestorStrategy.create(
                                                strategy.getSourceViewType(),
                                                Set.copyOf(strategy.getAssociatedViewTypes()),
                                                Aggregators.SIMPLE,
                                                ruleSet));
                        break;
                    case AggregationStrategy.AGGREGATION_STRATEGY_ZERO_STATE:
                        strategies
                                .computeIfAbsent(packageName, k -> new ArrayList<>())
                                .add(
                                        ZeroStateStrategy.create(
                                                ruleSet.getTurnClusteringRule()
                                                        .isZeroStateTitleHeaderOnly()));
                        break;
                    default:
                        break;
                }
            }
        }

        Map<String, List<MessageTurnAggregationStrategy>> unmodifiableStrategies = new HashMap<>();
        for (Map.Entry<String, List<MessageTurnAggregationStrategy>> entry :
                strategies.entrySet()) {
            unmodifiableStrategies.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(unmodifiableStrategies);
    }

    private static boolean messageTurnsMatch(
            List<MessageTurn> messageTurns1,
            List<MessageTurn> messageTurns2,
            boolean needsPartialCheck) {
        if (messageTurns1.size() != messageTurns2.size()) {
            return false;
        }
        for (int i = 0; i < messageTurns1.size(); ++i) {
            if (!messageTurns1.get(i).equalsByContents(messageTurns2.get(i), needsPartialCheck)) {
                return false;
            }
        }
        return true;
    }

    /** Processes the given UpdateEvent using active session state. */
    public void process(UpdateEvent event, ConversationSessionState stateDataHandler) {
        String packageName = stateDataHandler.getActiveTaskPackageName();
        String activityName = stateDataHandler.getActiveTaskActivityName();

        ConversationRule ruleSet = mRulesReader.getMatchedRuleSet(packageName, activityName);
        if (ruleSet == null) {
            return;
        }
        String exitLocusId = ruleSet.getNodeExtraMetadataSpec().getExitLocusId();

        boolean needsRevision = ruleSet.getTurnClusteringRule().isTurnAlignmentRevisionEnabled();
        boolean needsPartialCheck = true;
        boolean startsFromTop = ruleSet.getTurnClusteringRule().isTopToBottomOrder();

        if (!mStrategies.containsKey(packageName)) {
            return;
        }

        Trace.beginSection("MASV2.process");
        TitleModifier titleModifier = ruleSet.getTextRule().getTitleModifier();
        boolean hasTitleModifier = titleModifier != null;

        List<MessageTurnAggregationStrategy> packageStrategies =
                mStrategies.getOrDefault(packageName, List.of());

        List<MessageTurn> collectedTurns = new ArrayList<>();
        for (MessageTurnAggregationStrategy s : packageStrategies) {
            List<MessageTurn> turnsFromStrategy = s.onView(stateDataHandler);
            for (MessageTurn mt : turnsFromStrategy) {
                MessageTurn potentiallyModifiedTurn =
                        hasTitleModifier ? applyTitleModifier(mt, titleModifier) : mt;
                collectedTurns.add(potentiallyModifiedTurn);
            }
        }

        // Deduplicate turns
        List<MessageTurn> messageTurns = List.copyOf(new HashSet<>(collectedTurns));

        if (!messageTurns.isEmpty()) {
            List<MessageTurn> zeroStateTurns =
                    messageTurns.stream()
                            .filter(turn -> turn.strategyType().equals(StrategyType.ZERO_STATE))
                            .collect(Collectors.toList());
            List<MessageTurn> defaultTurns =
                    messageTurns.stream()
                            .filter(turn -> turn.strategyType().equals(StrategyType.DEFAULT))
                            .collect(Collectors.toList());

            if (!zeroStateTurns.isEmpty() && defaultTurns.isEmpty()) {
                processZeroStateTurns(
                        zeroStateTurns,
                        exitLocusId,
                        event,
                        stateDataHandler,
                        mMessageTurnBroadcaster);
            }
            if (!defaultTurns.isEmpty()) {
                processAllMessageTurns(
                        defaultTurns, // Pass only default turns here
                        needsRevision,
                        needsPartialCheck,
                        startsFromTop,
                        event,
                        exitLocusId,
                        ruleSet,
                        true,
                        true,
                        true,
                        true,
                        stateDataHandler,
                        mMessageTurnBroadcaster);
            }
        }
        Trace.endSection();
    }
}
