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

import android.annotation.Nullable;
import android.app.assist.ActivityId;
import android.content.ComponentName;
import android.os.Handler;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.Log;
import android.util.LruCache;
import android.view.autofill.AutofillId;
import android.view.contentcapture.DataRemovalRequest;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.CaptureState;
import com.android.server.contentcapture.processing.modules.conversation.data.ExitReason;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.data.StrategyType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class ConversationReconstructionConnector {

    private static final String TAG = "ConvReconConnector";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private static final boolean VERBOSE = Log.isLoggable(TAG, Log.VERBOSE);

    private static final int MAX_PARALLEL_CONVERSATION_SESSIONS = 20;
    private static final int MAX_BACKGROUND_FRAGMENT_BUFFER_SIZE = 3;
    private static final boolean ENABLE_PECAN_SCROLL = true;
    private static final long SCROLL_DELAY_IN_MILLS = 200L;

    private final Map<ConversationSessionId, Runnable> mScrollRunnables = new ArrayMap<>();
    private final LruCache<ConversationSessionId, ConversationSessionState> mSessionStateCache;
    private Handler mHandler;

    private Handler getHandler() {
        if (mHandler == null) {
            Log.w(TAG, "getHandler: Handler is null! It should be injected.");
        }
        return mHandler;
    }

    private final ConversationEventsTrigger mEventsTrigger;
    private final NewMessageReviser mNewMessageReviser = new NewMessageReviser();

    /** Trigger interface for conversation events. */
    public interface ConversationEventsTrigger {
        /** Logs conversation update event. */
        void logConversationUpdateEvent(
                ConversationSessionId conversationSessionId,
                ConversationFragment fragment,
                Instant processingStartTimeStamp,
                Instant processingCompletionTimeStamp);

        /** Removes all items by package name. */
        void removeAllByPackage(String packageName);

        /** Logs conversation processing event. */
        void logConversationProcessingEvent(
                String conversationSessionId,
                Instant eventTimestamp,
                Instant startProcessingTimestamp,
                AutofillId messageAutofillId);
    }

    private static final class InstanceKey {
        final int mUserId;
        final String mSessionId;

        InstanceKey(int userId, String sessionId) {
            this.mUserId = userId;
            this.mSessionId = Objects.requireNonNull(sessionId);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            InstanceKey that = (InstanceKey) o;
            return mUserId == that.mUserId && mSessionId.equals(that.mSessionId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mUserId, mSessionId);
        }
    }

    private static final java.util.Map<InstanceKey, ConversationReconstructionConnector>
            sInstances = new java.util.HashMap<>();

    /** Gets or creates the singleton instance for the given session. */
    public static ConversationReconstructionConnector getInstance(
            ConversationEventsTrigger eventsTrigger,
            Handler handler,
            int userId,
            String sessionId) {
        Objects.requireNonNull(eventsTrigger, "eventsTrigger cannot be null");
        Objects.requireNonNull(handler, "handler cannot be null");
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        InstanceKey key = new InstanceKey(userId, sessionId);
        synchronized (sInstances) {
            ConversationReconstructionConnector instance = sInstances.get(key);
            if (instance == null) {
                instance = new ConversationReconstructionConnector(eventsTrigger, handler);
                sInstances.put(key, instance);
            }
            return instance;
        }
    }

    /** Removes the singleton instance for the given session. */
    public static void removeInstance(int userId, String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId cannot be null");
        InstanceKey key = new InstanceKey(userId, sessionId);
        synchronized (sInstances) {
            sInstances.remove(key);
        }
    }

    // Constructor managed per-user/per-service lifecycle
    private ConversationReconstructionConnector(
            ConversationEventsTrigger eventsTrigger, Handler handler) {
        this.mEventsTrigger = Objects.requireNonNull(eventsTrigger);
        this.mHandler = Objects.requireNonNull(handler);
        this.mSessionStateCache = new LruCache<>(10);
    }

    private void handleScrollingEvent(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment) {
        Runnable existingRunnable = mScrollRunnables.get(conversationSessionId);
        if (existingRunnable != null) {
            getHandler().removeCallbacks(existingRunnable);
        }

        Runnable delayedRunnable =
                () -> {
                    if (DEBUG) {
                        Log.d(
                                TAG,
                                "[Scrolled] scrollDelay reached for session: "
                                        + conversationSessionId);
                    }
                    dispatchConversationFragmentOnActiveSessions(
                            conversationSessionId, conversationFragment);
                    mScrollRunnables.remove(conversationSessionId);
                };
        mScrollRunnables.put(conversationSessionId, delayedRunnable);
        getHandler().postDelayed(delayedRunnable, SCROLL_DELAY_IN_MILLS);
    }

    private void dispatchConversationFragmentOnActiveSessions(
            ConversationSessionId conversationSessionId,
            ConversationFragment conversationFragment) {
        synchronized (conversationSessionId.id.intern()) {
            ConversationSessionState currentSessionState =
                    mSessionStateCache.get(conversationSessionId);
            String packageName = conversationSessionId.componentName.getPackageName();

            if (currentSessionState != null && currentSessionState.isActiveSession()) {
                Trace.beginSection("dispatchConvFrag");
                mEventsTrigger.logConversationUpdateEvent(
                        conversationSessionId,
                        conversationFragment,
                        conversationFragment.captureTimestamp,
                        Instant.now());
                Trace.endSection();

                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[dispatchConversationFragmentOnActiveSessions] dispatched conversation"
                                    + " event from ["
                                    + packageName
                                    + "] to active session: "
                                    + conversationSessionId);
                }

                if (!Objects.equals(
                        conversationFragment.conversationThreadId,
                        currentSessionState.conversationEnterThreadId)) {
                    Log.w(
                            TAG,
                            "[dispatchConversationFragmentOnActiveSessions] inconsistent thread ids"
                                    + " for session "
                                    + conversationSessionId
                                    + ". Fragment thread: "
                                    + conversationFragment.conversationThreadId
                                    + ", Session thread: "
                                    + currentSessionState.conversationEnterThreadId);
                }

                List<Message> newMessages =
                        conversationFragment.messages.stream()
                                .map(m -> m.toBuilder().setIsNewMessage(false).build())
                                .collect(Collectors.toList());
                ConversationFragment newLastTurn =
                        conversationFragment.toBuilder().setMessages(newMessages).build();
                ConversationSessionState newState =
                        currentSessionState.toBuilder()
                                .setLastConversationTurn(newLastTurn)
                                .build();
                mSessionStateCache.put(conversationSessionId, newState);
            } else {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[dispatchConversationFragmentOnActiveSessions] illegal state or"
                                    + " session not active for ["
                                    + packageName
                                    + "], session: "
                                    + conversationSessionId
                                    + ". Current state: "
                                    + currentSessionState);
                }
            }
        }
    }

    /** Called when a conversation turn is captured. */
    public void onConversationTurn(
            @Nullable CaptureState captureState,
            @Nullable List<MessageTurn> turn,
            boolean hasNewMessage,
            boolean isScroll) {
        if (captureState == null || turn == null || turn.isEmpty()) {
            return;
        }

        String packageName = captureState.packageName();
        ConversationSessionId conversationSessionId =
                new ConversationSessionId(captureState.vcSessionId(), captureState.componentName());
        synchronized (conversationSessionId.id.intern()) {
            ConversationSessionState currentSessionState =
                    mSessionStateCache.get(conversationSessionId);
            if (currentSessionState == null) {
                return;
            }

            if (!currentSessionState.vcSessionId.equals(captureState.vcSessionId())) {
                Log.w(
                        TAG,
                        "[onConversationTurn] Invalid vcSessionId detected for session ["
                                + conversationSessionId
                                + "], ignoring and returning. Expected: "
                                + currentSessionState.vcSessionId
                                + ", Got: "
                                + captureState.vcSessionId());
                resetConversationSession(conversationSessionId);
                return;
            }

            if (!hasNewMessage
                    && !turn.isEmpty()
                    && turn.get(0).strategyType() == StrategyType.ZERO_STATE) {
                return;
            }

            String currentSender = null;
            if (captureState.needsRevision()) {
                currentSender = computeSender(turn, captureState);
                if (currentSender == null) {
                    return;
                }
            }
            ConversationFragment conversationFragment =
                    createConversationFragment(
                            captureState, turn, currentSender, hasNewMessage, isScroll);
            Trace.beginAsyncSection(
                    "onConversationTurn",
                    (int) conversationFragment.captureTimestamp.toEpochMilli());

            String conversationEnterThreadId = currentSessionState.conversationEnterThreadId;
            if (conversationEnterThreadId != null
                    && !conversationFragment.conversationThreadId.equals(conversationEnterThreadId)
                    && !turn.get(0)
                            .conversationTitle()
                            .value()
                            .equals(MessageElement.UNKNOWN.value())) {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[onConversationTurn]: ThreadId changed for session "
                                    + conversationSessionId
                                    + ", EXIT "
                                    + conversationEnterThreadId
                                    + ", ENTER "
                                    + conversationFragment.conversationThreadId);
                }
                dispatchConversationActivityEventWithCurrentState(
                        conversationSessionId, ConversationState.EXITED);
                dispatchConversationActivityEvent(
                        conversationSessionId,
                        conversationFragment.packageName,
                        conversationFragment.conversationThreadId,
                        getParticipantMessageTemplates(conversationFragment),
                        ConversationState.ENTERED,
                        currentSessionState.captureTimestamp);
            }

            if (currentSessionState.conversationState == ConversationState.PENDING_ENTER) {
                dispatchConversationActivityEvent(
                        conversationSessionId,
                        conversationFragment.packageName,
                        conversationFragment.conversationThreadId,
                        getParticipantMessageTemplates(conversationFragment),
                        ConversationState.ENTERED,
                        currentSessionState.captureTimestamp);
                currentSessionState = mSessionStateCache.get(conversationSessionId);
            }

            if (ENABLE_PECAN_SCROLL && isScroll && SCROLL_DELAY_IN_MILLS != 0L) {
                handleScrollingEvent(conversationSessionId, conversationFragment);
                Trace.endAsyncSection(
                        "onConversationTurn",
                        (int) conversationFragment.captureTimestamp.toEpochMilli());
                return;
            }

            resetConversationScrollState(conversationSessionId);
            if (!ENABLE_PECAN_SCROLL && isScroll) {
                Trace.endAsyncSection(
                        "onConversationTurn",
                        (int) conversationFragment.captureTimestamp.toEpochMilli());
                return;
            }

            currentSessionState = mSessionStateCache.get(conversationSessionId);
            if (currentSessionState == null) {
                Trace.endAsyncSection(
                        "onConversationTurn",
                        (int) conversationFragment.captureTimestamp.toEpochMilli());
                return; // Session removed
            }

            if (currentSessionState.conversationState == ConversationState.EXITED) {
                if (conversationFragment.userActivity == UserActivity.CONVERSATION_SENT
                        || conversationFragment.userActivity
                                == UserActivity.CONVERSATION_RECEIVED) {
                    if (DEBUG) {
                        Log.d(
                                TAG,
                                "[onConversationTurn] Post-exited background event detected,"
                                        + " buffering event for session "
                                        + conversationSessionId);
                    }
                    List<ConversationFragment> buffer =
                            new ArrayList<>(currentSessionState.backgroundEventBuffer);
                    buffer.add(conversationFragment);
                    if (buffer.size() > MAX_BACKGROUND_FRAGMENT_BUFFER_SIZE) {
                        buffer =
                                buffer.subList(
                                        buffer.size() - MAX_BACKGROUND_FRAGMENT_BUFFER_SIZE,
                                        buffer.size());
                    }
                    mSessionStateCache.put(
                            conversationSessionId,
                            currentSessionState.toBuilder()
                                    .setBackgroundEventBuffer(buffer)
                                    .build());
                }
                Trace.endAsyncSection(
                        "onConversationTurn",
                        (int) conversationFragment.captureTimestamp.toEpochMilli());
                return;
            }

            dispatchConversationFragmentOnActiveSessions(
                    conversationSessionId, conversationFragment);
            Trace.endAsyncSection(
                    "onConversationTurn",
                    (int) conversationFragment.captureTimestamp.toEpochMilli());
        }
    }

    /** Called when a conversation is entered. */
    public void onConversationEntered(CaptureState captureState) {
        if (captureState == null) return;
        ComponentName componentName = captureState.componentName();
        String sessionId = captureState.vcSessionId();
        String packageName = componentName.getPackageName();
        ConversationSessionId conversationSessionId =
                new ConversationSessionId(sessionId, componentName);
        synchronized (conversationSessionId.id.intern()) {
            resetConversationScrollState(conversationSessionId);

            ConversationSessionState currentSessionState =
                    mSessionStateCache.get(conversationSessionId);
            if (currentSessionState != null && currentSessionState.isActiveSession()) {
                return;
            }

            String conversationEnterThreadId =
                    currentSessionState != null
                            ? currentSessionState.conversationEnterThreadId
                            : null;
            ConversationFragment lastConversationTurn =
                    currentSessionState != null ? currentSessionState.lastConversationTurn : null;

            if (conversationEnterThreadId != null && lastConversationTurn != null) {
                // When lastConversationTurn.conversationThreadId !=
                // conversationEnterThreadId, it means the lastConversationTurn is invalid because
                // its conversationThreadId is different from the last conversation enter event.
                List<Message> messageTemplates =
                        Objects.equals(
                                        lastConversationTurn.conversationThreadId,
                                        conversationEnterThreadId)
                                ? getParticipantMessageTemplates(lastConversationTurn)
                                : Collections.emptyList();
                dispatchConversationActivityEvent(
                        conversationSessionId,
                        packageName,
                        conversationEnterThreadId,
                        messageTemplates,
                        ConversationState.ENTERED,
                        captureState.timestamp());
                return;
            }

            mSessionStateCache.put(
                    conversationSessionId,
                    new ConversationSessionState.Builder()
                            .setVcSessionId(sessionId)
                            .setConversationEnterThreadId(null)
                            .setConversationState(ConversationState.PENDING_ENTER)
                            .setLastConversationTurn(
                                    new ConversationFragment.Builder()
                                            .setPackageName(packageName)
                                            .setMessages(Collections.emptyList())
                                            .setIsScroll(false)
                                            .setUserActivity(UserActivity.UNKNOWN)
                                            .setCaptureTimestamp(Instant.EPOCH)
                                            .setConversationScopedIds(
                                                    extractConversationScopedIds(captureState))
                                            .build())
                            .setCaptureTimestamp(captureState.timestamp())
                            .build());
        }
    }

    /** Called when a conversation is exited. */
    public void onConversationExited(
            CaptureState captureState, ExitReason exitReason, boolean requiredDeletion) {
        if (captureState == null) return;
        ComponentName componentName = captureState.componentName();
        String sessionId = captureState.vcSessionId();
        String packageName = componentName.getPackageName();
        ConversationSessionId conversationSessionId =
                new ConversationSessionId(sessionId, componentName);
        synchronized (conversationSessionId.id.intern()) {
            if (requiredDeletion && packageName != null && !packageName.isEmpty()) {
                mEventsTrigger.removeAllByPackage(packageName);
            }
            resetConversationScrollState(conversationSessionId);

            if (exitReason != ExitReason.DEFAULT) {
                resetConversationSession(conversationSessionId);
                return;
            }

            ConversationSessionState currentSessionState =
                    mSessionStateCache.get(conversationSessionId);
            if (currentSessionState == null) {
                Log.w(
                        TAG,
                        "[onConversationExited] Invalid State ERROR: current state is null for "
                                + conversationSessionId);
                return;
            }

            if (!currentSessionState.isActiveSession()) {
                return;
            }
            String currentThreadId = currentSessionState.conversationEnterThreadId;
            if (currentThreadId == null) {
                mSessionStateCache.remove(conversationSessionId);
                return;
            }

            dispatchConversationActivityEvent(
                    conversationSessionId,
                    packageName,
                    currentThreadId,
                    getParticipantMessageTemplates(currentSessionState.lastConversationTurn),
                    ConversationState.EXITED,
                    captureState.timestamp());
        }
    }

    /** Called when data removal is requested. */
    public void onDataRemoval(DataRemovalRequest request) {
        String packageName = request.getPackageName();
        if (packageName != null) {
            resetConversationSession(packageName);
            mEventsTrigger.removeAllByPackage(packageName);
        }
    }

    private void dispatchConversationActivityEventWithCurrentState(
            ConversationSessionId conversationSessionId, ConversationState conversationState) {
        ConversationSessionState currentSessionState =
                mSessionStateCache.get(conversationSessionId);
        if (currentSessionState == null || currentSessionState.conversationEnterThreadId == null) {
            return;
        }
        dispatchConversationActivityEvent(
                conversationSessionId,
                currentSessionState.getPackageName(),
                currentSessionState.conversationEnterThreadId,
                getParticipantMessageTemplates(currentSessionState.lastConversationTurn),
                conversationState,
                Instant.now());
    }

    private void dispatchConversationActivityEvent(
            ConversationSessionId conversationSessionId,
            String packageName,
            String conversationThreadId,
            List<Message> participantMessageTemplates,
            ConversationState conversationState,
            Instant eventCaptureTimestamp) {

        int sessionIdHash = conversationSessionId.hashCode();
        if (conversationState == ConversationState.ENTERED) {
            Trace.beginAsyncSection("inConversation", sessionIdHash);
        } else if (conversationState == ConversationState.EXITED) {
            Trace.endAsyncSection("inConversation", sessionIdHash);
        }

        UserActivity userActivity;
        switch (conversationState) {
            case ENTERED:
                userActivity = UserActivity.CONVERSATION_ENTERED;
                break;
            case ON_SCREEN_PAUSED:
                userActivity = UserActivity.CONVERSATION_ON_SCREEN_PAUSED;
                break;
            case ON_SCREEN_RESUMED:
                userActivity = UserActivity.CONVERSATION_ON_SCREEN_RESUMED;
                break;
            case EXITED:
            default:
                userActivity = UserActivity.CONVERSATION_EXITED;
                break;
        }

        ConversationFragment conversationFragment =
                new ConversationFragment.Builder()
                        .setPackageName(packageName)
                        .setMessages(participantMessageTemplates)
                        .setIsScroll(false)
                        .setConversationThreadId(conversationThreadId)
                        .setUserActivity(userActivity)
                        .setCaptureTimestamp(eventCaptureTimestamp)
                        .setConversationScopedIds(Set.of(conversationSessionId)) // Match Kotlin:
                        // setOf(conversationSessionId)
                        .build();

        mEventsTrigger.logConversationUpdateEvent(
                conversationSessionId,
                conversationFragment,
                conversationFragment
                        .captureTimestamp, // processingStartTimeStamp (Capture timestamp)
                Instant.now()); // processingCompletionTimeStamp (Current time)

        ConversationState updatedConversationState =
                (conversationState == ConversationState.ON_SCREEN_RESUMED)
                        ? ConversationState.ENTERED
                        : conversationState;

        ConversationSessionState previousSessionState =
                mSessionStateCache.get(conversationSessionId);
        if (conversationState != ConversationState.ENTERED
                && previousSessionState != null
                && !Objects.equals(
                        conversationThreadId, previousSessionState.conversationEnterThreadId)) {
            Log.w(
                    TAG,
                    "[dispatchConversationActivityEvent] inconsistent thread ids for "
                            + conversationSessionId
                            + ". New: "
                            + conversationThreadId
                            + ", Old: "
                            + previousSessionState.conversationEnterThreadId);
        }

        ConversationSessionState.Builder updatedSessionStateBuilder =
                new ConversationSessionState.Builder()
                        .setVcSessionId(conversationSessionId.id)
                        .setConversationEnterThreadId(conversationThreadId)
                        .setConversationState(updatedConversationState)
                        .setCaptureTimestamp(eventCaptureTimestamp);

        if (previousSessionState != null) {
            updatedSessionStateBuilder.setLastConversationTurn(
                    previousSessionState.lastConversationTurn);
            // Kotlin behavior: backgroundEventBuffer defaults to empty, dropping previous buffer
        } else {
            updatedSessionStateBuilder.setLastConversationTurn(
                    ConversationFragment.empty(packageName, Set.of(conversationSessionId)));
        }
        ConversationSessionState updatedSessionState = updatedSessionStateBuilder.build();
        mSessionStateCache.put(conversationSessionId, updatedSessionState);

        if (conversationState == ConversationState.ENTERED
                && previousSessionState != null
                && Objects.equals(
                        conversationThreadId, previousSessionState.conversationEnterThreadId)) {
            if (!previousSessionState.backgroundEventBuffer.isEmpty()) {
                for (ConversationFragment bufferedFragment :
                        previousSessionState.backgroundEventBuffer) {
                    dispatchConversationFragmentOnActiveSessions(
                            conversationSessionId,
                            bufferedFragment.toBuilder()
                                    .setCaptureTimestamp(Instant.now())
                                    .build());
                }
            } else if (previousSessionState.lastConversationTurn != null
                    && !previousSessionState.lastConversationTurn.messages.isEmpty()
                    && Objects.equals(
                            previousSessionState.lastConversationTurn.conversationThreadId,
                            conversationThreadId)) {
                dispatchConversationFragmentOnActiveSessions(
                        conversationSessionId,
                        previousSessionState.lastConversationTurn.toBuilder()
                                .setCaptureTimestamp(Instant.now())
                                .build());
            }
        }
    }

    private void resetConversationSession(String packageName) {
        List<ConversationSessionId> idsToRemove = new ArrayList<>();
        for (Map.Entry<ConversationSessionId, ConversationSessionState> entry :
                mSessionStateCache.snapshot().entrySet()) {
            if (entry.getKey().componentName.getPackageName().equals(packageName)) {
                idsToRemove.add(entry.getKey());
            }
        }
        if (idsToRemove.isEmpty()) {
            return;
        }
        for (ConversationSessionId id : idsToRemove) {
            resetConversationSession(id);
        }
    }

    private void resetConversationSession(ConversationSessionId conversationSessionId) {
        ConversationSessionState currentConversationState =
                mSessionStateCache.get(conversationSessionId);

        if (currentConversationState != null) {
            if (DEBUG) {
                Log.d(
                        TAG,
                        "[resetConversationSession] Found session state for ["
                                + conversationSessionId
                                + "]");
            }
            if (currentConversationState.isActiveSession()
                    && currentConversationState.conversationEnterThreadId != null) {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[resetConversationSession] Dispatching EXITED event for active session"
                                    + " "
                                    + conversationSessionId);
                }
                dispatchConversationActivityEvent(
                        conversationSessionId,
                        currentConversationState.getPackageName(),
                        currentConversationState.conversationEnterThreadId,
                        getParticipantMessageTemplates(
                                currentConversationState.lastConversationTurn),
                        ConversationState.EXITED,
                        Instant.now());
            } else {
                if (DEBUG) {
                    Log.d(
                            TAG,
                            "[resetConversationSession] Session "
                                    + conversationSessionId
                                    + " is not active or has no threadId, no EXITED event"
                                    + " dispatched.");
                }
            }
        } else {
            if (DEBUG) {
                Log.d(
                        TAG,
                        "[resetConversationSession] No session state found for ["
                                + conversationSessionId
                                + "]");
            }
        }

        mSessionStateCache.remove(conversationSessionId);
        if (DEBUG) {
            Log.d(
                    TAG,
                    "[resetConversationSession] Removed session from cache: "
                            + conversationSessionId);
        }
        resetConversationScrollState(conversationSessionId);
    }

    // NEW: extractConversationScopedIds
    private Set<ConversationScopedId> extractConversationScopedIds(CaptureState captureState) {
        Set<ConversationScopedId> ids = new HashSet<>();
        if (captureState.locusId() != null) {
            ids.add(new LocusId(captureState.locusId()));
        }
        if (captureState.activityId() != null) {
            ids.add(new ConversationActivityId(captureState.activityId()));
        }
        ids.add(
                new ConversationSessionId(
                        captureState.vcSessionId(), captureState.componentName()));

        if (captureState.autofillId() != null) {
            ids.add(new InputBoxAutofillId(captureState.autofillId()));
        }
        if (captureState.inputBoxText() != null) {
            ids.add(new InputBoxText(captureState.inputBoxText()));
        }
        ids.add(new KeyboardShown(captureState.keyboardShown()));

        return Collections.unmodifiableSet(ids);
    }

    private ConversationFragment createConversationFragment(
            CaptureState captureState,
            List<MessageTurn> turn,
            @Nullable String currentSender,
            boolean hasNewMessage,
            boolean isScroll) {
        List<Message> messages =
                turn.stream()
                        .map(t -> toMessage(t, captureState, currentSender))
                        .collect(Collectors.toList());

        UserActivity userActivity =
                (!turn.isEmpty() && turn.get(0).strategyType() == StrategyType.ZERO_STATE)
                        ? UserActivity.CONVERSATION_ZERO_STATE
                        : mapMessageToUserActivity(
                                messages.isEmpty() ? null : messages.get(messages.size() - 1));

        ConversationFragment fragment =
                new ConversationFragment.Builder()
                        .setPackageName(captureState.packageName())
                        .setMessages(messages)
                        .setIsScroll(!hasNewMessage)
                        .setUserActivity(userActivity)
                        .setCaptureTimestamp(captureState.timestamp())
                        .setConversationScopedIds(
                                extractConversationScopedIds(captureState)) // Populate Scoped Ids
                        .build();

        return mNewMessageReviser.patchConversationFragment(fragment, hasNewMessage, isScroll);
    }

    private Message toMessage(
            MessageTurn messageTurn, CaptureState captureState, @Nullable String currentSender) {
        AutofillId autofillId = null;
        MessageElement textElement = messageTurn.text();
        if (textElement != null && textElement.node() != null && textElement.node().isPresent()) {
            VisualNode node = textElement.node().get();
            if (node.getAutofillId() != null) {
                autofillId = node.getAutofillId();
            }
        }

        boolean sent =
                (currentSender != null)
                        ? currentSender.equals(messageTurn.contactName().value())
                        : messageTurn.isSent();

        MessageActivity messageActivity =
                messageTurn.messageDeletionRequested()
                        ? MessageActivity.DEFAULT
                        : sent ? MessageActivity.SENT : MessageActivity.RECEIVED;

        return new Message.Builder()
                .setTitle(messageTurn.conversationTitle().value())
                .setContactName(messageTurn.contactName().value())
                .setText(messageTurn.text().value())
                .setIsSent(sent)
                .setIsNewMessage(true)
                .setTimestamp(messageTurn.timestamp().value())
                .setRenderingTimestamp(captureState.timestamp())
                .setSignature(
                        SignatureCalculator.computeConversationMessageSignature(
                                messageTurn, captureState.packageName()))
                .setAutofillId(autofillId)
                .setMessageActivity(messageActivity)
                .setDate(messageTurn.date().value())
                .build();
    }

    private UserActivity mapMessageToUserActivity(@Nullable Message message) {
        if (message == null) return UserActivity.UNKNOWN;
        switch (message.messageActivity) {
            case DEFAULT:
                return UserActivity.CONVERSATION_DELETED;
            case SENT:
                return UserActivity.CONVERSATION_SENT;
            case RECEIVED:
                return UserActivity.CONVERSATION_RECEIVED;
        }
        return UserActivity.UNKNOWN;
    }

    private List<Message> getParticipantMessageTemplates(
            ConversationFragment conversationFragment) {
        return conversationFragment.messages.stream()
                .filter(m -> m.contactName != null)
                .collect(
                        Collectors.toMap(
                                Message::getContactName,
                                m -> m,
                                (m1, m2) -> m1)) // distinctBy contactName
                .values()
                .stream()
                .map(
                        m ->
                                m.toBuilder()
                                        .setText("")
                                        .setIsNewMessage(false)
                                        .setAutofillId(null)
                                        .build())
                .collect(Collectors.toList());
    }

    @Nullable
    private String computeSender(List<MessageTurn> turn, CaptureState captureState) {
        Set<String> allContacts = new HashSet<>();
        for (MessageTurn t : turn) {
            if (t.contactName() != null && t.contactName().value() != null) {
                allContacts.add(t.contactName().value());
            }
        }

        // Compute sender from title if it's an individual chat.
        if (!captureState.isGroupChat() && allContacts.size() == 2 && !turn.isEmpty()) {
            String title =
                    turn.get(0).conversationTitle() != null
                            ? turn.get(0).conversationTitle().value()
                            : null;
            if (title != null && allContacts.contains(title)) {
                for (String contact : allContacts) {
                    if (!contact.equals(title)) {
                        return contact;
                    }
                }
            }
        }

        // Chronicle-based historical/best guess logic is omitted for the platform.
        return null;
    }

    private void resetConversationScrollState(ConversationSessionId conversationSessionId) {
        if (SCROLL_DELAY_IN_MILLS == 0L) return;
        Runnable existingRunnable = mScrollRunnables.remove(conversationSessionId);
        if (existingRunnable != null) {
            getHandler().removeCallbacks(existingRunnable);
        }
    }

    // --- ConversationScopedId Inner Classes ---
    /** Abstract base class for conversation scoped IDs. */
    public abstract static class ConversationScopedId {
        /** Gets the ID string. */
        public abstract String getId();
    }

    public static final class LocusId extends ConversationScopedId {
        public final String id;

        public LocusId(String id) {
            this.id = Objects.requireNonNull(id);
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o != null && getClass() == o.getClass() && id.equals(((LocusId) o).id);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id);
        }

        @Override
        public String toString() {
            return "LocusId(" + id + ")";
        }
    }

    public static final class ConversationActivityId extends ConversationScopedId {
        public final ActivityId activityId;

        public ConversationActivityId(ActivityId activityId) {
            this.activityId = Objects.requireNonNull(activityId);
        }

        @Override
        public String getId() {
            return activityId.toString();
        } // Or hashCode

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o != null
                    && getClass() == o.getClass()
                    && activityId.equals(((ConversationActivityId) o).activityId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(activityId);
        }

        @Override
        public String toString() {
            return "ConvActivityId(" + activityId + ")";
        }
    }

    public static final class ConversationSessionId extends ConversationScopedId {
        public final String id;
        public final ComponentName componentName;

        public ConversationSessionId(String id, ComponentName componentName) {
            this.id = Objects.requireNonNull(id);
            this.componentName = Objects.requireNonNull(componentName);
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ConversationSessionId that = (ConversationSessionId) o;
            return id.equals(that.id) && componentName.equals(that.componentName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, componentName);
        }

        @Override
        public String toString() {
            return "ConvSessionId{" + id + ", " + componentName.toShortString() + '}';
        }
    }

    public static final class InputBoxAutofillId extends ConversationScopedId {
        public final AutofillId autofillId;

        public InputBoxAutofillId(AutofillId autofillId) {
            this.autofillId = Objects.requireNonNull(autofillId);
        }

        @Override
        public String getId() {
            return autofillId.toString();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o != null
                    && getClass() == o.getClass()
                    && autofillId.equals(((InputBoxAutofillId) o).autofillId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(autofillId);
        }

        @Override
        public String toString() {
            return "InputBoxAutofillId(" + autofillId + ")";
        }
    }

    public static final class InputBoxText extends ConversationScopedId {
        public final String text;

        public InputBoxText(String text) {
            this.text = Objects.requireNonNull(text);
        }

        @Override
        public String getId() {
            return text;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o != null && getClass() == o.getClass() && text.equals(((InputBoxText) o).text);
        }

        @Override
        public int hashCode() {
            return Objects.hash(text);
        }

        @Override
        public String toString() {
            return "InputBoxText(" + text + ")";
        }
    }

    public static final class KeyboardShown extends ConversationScopedId {
        public final boolean isShown;

        public KeyboardShown(boolean isShown) {
            this.isShown = isShown;
        }

        @Override
        public String getId() {
            return Boolean.toString(isShown);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o != null
                    && getClass() == o.getClass()
                    && isShown == ((KeyboardShown) o).isShown;
        }

        @Override
        public int hashCode() {
            return Objects.hash(isShown);
        }

        @Override
        public String toString() {
            return "KeyboardShown(" + isShown + ")";
        }
    }

    /** Finds instances of a specific ConversationScopedId subtype. */
    public static <T extends ConversationScopedId> List<T> findScopedIdInstances(
            Set<ConversationScopedId> ids, Class<T> cls) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        return ids.stream().filter(cls::isInstance).map(cls::cast).collect(Collectors.toList());
    }

    // --- Inner Data Classes (MessageActivity, UserActivity, Message, ConversationFragment,
    // ConversationState, ConversationSessionState) ---
    // ... Remain the same as the previous response, with adjustments to ConversationFragment to
    // include conversationScopedIds ...
    public enum MessageActivity {
        DEFAULT,
        SENT,
        RECEIVED
    }

    public enum UserActivity {
        UNKNOWN,
        CONVERSATION_ENTERED,
        CONVERSATION_EXITED,
        CONVERSATION_ON_SCREEN_PAUSED,
        CONVERSATION_ON_SCREEN_RESUMED,
        CONVERSATION_RECEIVED,
        CONVERSATION_SENT,
        CONVERSATION_ZERO_STATE,
        CONVERSATION_DELETED
    }

    public static final class Message {
        public final String title;
        public final String contactName;
        public final String text;
        public final boolean isSent;
        public final boolean isNewMessage;
        public final String timestamp;
        public final Instant renderingTimestamp;
        public final String signature;
        @Nullable public final AutofillId autofillId;
        public final MessageActivity messageActivity;
        public final String date;

        private Message(Builder builder) {
            this.title = builder.mTitle;
            this.contactName = builder.mContactName;
            this.text = builder.mText;
            this.isSent = builder.mIsSent;
            this.isNewMessage = builder.mIsNewMessage;
            this.timestamp = builder.mTimestamp;
            this.renderingTimestamp = builder.mRenderingTimestamp;
            this.signature = builder.mSignature;
            this.autofillId = builder.mAutofillId;
            this.messageActivity = builder.mMessageActivity;
            this.date = builder.mDate;
        }

        /** Gets the contact name. */
        public String getContactName() {
            return contactName;
        }

        /** Converts to Builder. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        @Override
        public String toString() {
            return "Message{sent="
                    + isSent
                    + ", new="
                    + isNewMessage
                    + "}";
        }

        public static final class Builder {
            private String mTitle = "";
            private String mContactName = "";
            private String mText = "";
            private boolean mIsSent = false;
            private boolean mIsNewMessage = false;
            private String mTimestamp = "";
            private Instant mRenderingTimestamp = Instant.EPOCH;
            private String mSignature = "";
            @Nullable private AutofillId mAutofillId;
            private MessageActivity mMessageActivity = MessageActivity.DEFAULT;
            private String mDate = "";

            Builder() {}

            Builder(Message source) {
                this.mTitle = source.title;
                this.mContactName = source.contactName;
                this.mText = source.text;
                this.mIsSent = source.isSent;
                this.mIsNewMessage = source.isNewMessage;
                this.mTimestamp = source.timestamp;
                this.mRenderingTimestamp = source.renderingTimestamp;
                this.mSignature = source.signature;
                this.mAutofillId = source.autofillId;
                this.mMessageActivity = source.messageActivity;
                this.mDate = source.date;
            }

            /** Sets the title. */
            public Builder setTitle(String title) {
                this.mTitle = title;
                return this;
            }

            /** Sets the contact name. */
            public Builder setContactName(String contactName) {
                this.mContactName = contactName;
                return this;
            }

            /** Sets the text. */
            public Builder setText(String text) {
                this.mText = text;
                return this;
            }

            /** Sets whether the message is sent. */
            public Builder setIsSent(boolean isSent) {
                this.mIsSent = isSent;
                return this;
            }

            /** Sets whether the message is a new message. */
            public Builder setIsNewMessage(boolean isNewMessage) {
                this.mIsNewMessage = isNewMessage;
                return this;
            }

            /** Sets the timestamp. */
            public Builder setTimestamp(String timestamp) {
                this.mTimestamp = timestamp;
                return this;
            }

            /** Sets the rendering timestamp. */
            public Builder setRenderingTimestamp(Instant renderingTimestamp) {
                this.mRenderingTimestamp = renderingTimestamp;
                return this;
            }

            /** Sets the signature. */
            public Builder setSignature(String signature) {
                this.mSignature = signature;
                return this;
            }

            /** Sets the autofill ID. */
            public Builder setAutofillId(@Nullable AutofillId autofillId) {
                this.mAutofillId = autofillId;
                return this;
            }

            /** Sets the message activity. */
            public Builder setMessageActivity(MessageActivity messageActivity) {
                this.mMessageActivity = messageActivity;
                return this;
            }

            /** Sets the date. */
            public Builder setDate(String date) {
                this.mDate = date;
                return this;
            }

            /** Builds the Message instance. */
            public Message build() {
                return new Message(this);
            }
        }
    }

    public static final class ConversationFragment {
        public final String packageName;
        public final List<Message> messages;
        public final boolean isScroll;
        public final UserActivity userActivity;
        public final Instant captureTimestamp;
        public final String conversationThreadId;
        public final Set<ConversationScopedId> conversationScopedIds; // ADDED

        private ConversationFragment(Builder builder) {
            this.packageName = builder.mPackageName;
            this.messages = Collections.unmodifiableList(new ArrayList<>(builder.mMessages));
            this.isScroll = builder.mIsScroll;
            this.userActivity = builder.mUserActivity;
            this.captureTimestamp = builder.mCaptureTimestamp;
            this.conversationThreadId =
                    builder.mConversationThreadId != null
                            ? builder.mConversationThreadId
                            : (!messages.isEmpty() ? messages.get(0).title : "UNKNOWN");
            this.conversationScopedIds =
                    Collections.unmodifiableSet(
                            new HashSet<>(builder.mConversationScopedIds)); // ADDED
        }

        /** Creates an empty ConversationFragment. */
        public static ConversationFragment empty(
                String packageName, Set<ConversationScopedId> scopedIds) {
            return new Builder()
                    .setPackageName(packageName)
                    .setConversationScopedIds(scopedIds)
                    .build();
        }

        /** Converts to Builder. */
        public Builder toBuilder() {
            return new Builder(this);
        }

        @Override
        public String toString() {
            return "ConvFragment{pkg='"
                    + packageName
                    + "', thread='"
                    + conversationThreadId
                    + "', userActivity="
                    + userActivity
                    + ", msgs="
                    + messages.toString()
                    + ", scroll="
                    + isScroll
                    + ", scopedIds="
                    + conversationScopedIds.toString()
                    + "}";
        }

        public static final class Builder {
            private String mPackageName = "";
            private List<Message> mMessages = Collections.emptyList();
            private boolean mIsScroll = false;
            private UserActivity mUserActivity = UserActivity.UNKNOWN;
            private Instant mCaptureTimestamp = Instant.EPOCH;
            @Nullable private String mConversationThreadId;
            private Set<ConversationScopedId> mConversationScopedIds =
                    Collections.emptySet(); // ADDED

            Builder() {}

            Builder(ConversationFragment source) {
                this.mPackageName = source.packageName;
                this.mMessages = source.messages;
                this.mIsScroll = source.isScroll;
                this.mUserActivity = source.userActivity;
                this.mCaptureTimestamp = source.captureTimestamp;
                this.mConversationThreadId = source.conversationThreadId;
                this.mConversationScopedIds = source.conversationScopedIds; // ADDED
            }

            /** Sets the package name. */
            public Builder setPackageName(String packageName) {
                this.mPackageName = packageName;
                return this;
            }

            /** Sets the messages. */
            public Builder setMessages(List<Message> messages) {
                this.mMessages = messages;
                return this;
            }

            /** Sets whether this is scroll. */
            public Builder setIsScroll(boolean isScroll) {
                this.mIsScroll = isScroll;
                return this;
            }

            /** Sets user activity. */
            public Builder setUserActivity(UserActivity userActivity) {
                this.mUserActivity = userActivity;
                return this;
            }

            /** Sets capture timestamp. */
            public Builder setCaptureTimestamp(Instant captureTimestamp) {
                this.mCaptureTimestamp = captureTimestamp;
                return this;
            }

            /** Sets conversation thread ID. */
            public Builder setConversationThreadId(String conversationThreadId) {
                this.mConversationThreadId = conversationThreadId;
                return this;
            }

            /** Sets conversation scoped IDs. */
            public Builder setConversationScopedIds(Set<ConversationScopedId> ids) {
                this.mConversationScopedIds = ids;
                return this;
            } // ADDED

            /** Builds the ConversationFragment. */
            public ConversationFragment build() {
                return new ConversationFragment(this);
            }
        }
    }

    private enum ConversationState {
        PENDING_ENTER,
        ENTERED,
        ON_SCREEN_PAUSED,
        ON_SCREEN_RESUMED,
        EXITED
    }

    private static final class ConversationSessionState {
        public final String vcSessionId;
        @Nullable public final String conversationEnterThreadId;
        public final ConversationState conversationState;
        public final ConversationFragment lastConversationTurn;
        public final Instant captureTimestamp;
        public final List<ConversationFragment> backgroundEventBuffer;

        private ConversationSessionState(Builder builder) {
            this.vcSessionId = builder.mVcSessionId;
            this.conversationEnterThreadId = builder.mConversationEnterThreadId;
            this.conversationState = builder.mConversationState;
            this.lastConversationTurn = builder.mLastConversationTurn;
            this.captureTimestamp = builder.mCaptureTimestamp;
            this.backgroundEventBuffer =
                    Collections.unmodifiableList(new ArrayList<>(builder.mBackgroundEventBuffer));
        }

        public boolean isActiveSession() {
            return conversationState == ConversationState.ENTERED
                    || conversationState == ConversationState.ON_SCREEN_PAUSED;
        }

        public String getPackageName() {
            return lastConversationTurn.packageName;
        }

        public Builder toBuilder() {
            return new Builder(this);
        }

        @Override
        public String toString() {
            return "ConvSessionState{vcId='"
                    + vcSessionId
                    + "', thread='"
                    + conversationEnterThreadId
                    + "', state="
                    + conversationState
                    + ", lastTurn="
                    + lastConversationTurn.userActivity
                    + ", buffered="
                    + backgroundEventBuffer.size()
                    + "}";
        }

        public static final class Builder {
            private String mVcSessionId;
            @Nullable private String mConversationEnterThreadId;
            private ConversationState mConversationState;
            private ConversationFragment mLastConversationTurn;
            private Instant mCaptureTimestamp;
            private List<ConversationFragment> mBackgroundEventBuffer = Collections.emptyList();

            Builder() {}

            Builder(ConversationSessionState source) {
                this.mVcSessionId = source.vcSessionId;
                this.mConversationEnterThreadId = source.conversationEnterThreadId;
                this.mConversationState = source.conversationState;
                this.mLastConversationTurn = source.lastConversationTurn;
                this.mCaptureTimestamp = source.captureTimestamp;
                this.mBackgroundEventBuffer = source.backgroundEventBuffer;
            }

            public Builder setVcSessionId(String vcSessionId) {
                this.mVcSessionId = vcSessionId;
                return this;
            }

            public Builder setConversationEnterThreadId(
                    @Nullable String conversationEnterThreadId) {
                this.mConversationEnterThreadId = conversationEnterThreadId;
                return this;
            }

            public Builder setConversationState(ConversationState conversationState) {
                this.mConversationState = conversationState;
                return this;
            }

            public Builder setLastConversationTurn(ConversationFragment lastConversationTurn) {
                this.mLastConversationTurn = lastConversationTurn;
                return this;
            }

            public Builder setCaptureTimestamp(Instant captureTimestamp) {
                this.mCaptureTimestamp = captureTimestamp;
                return this;
            }

            public Builder setBackgroundEventBuffer(List<ConversationFragment> buffer) {
                this.mBackgroundEventBuffer = buffer;
                return this;
            }

            public ConversationSessionState build() {
                Objects.requireNonNull(mVcSessionId);
                Objects.requireNonNull(mConversationState);
                Objects.requireNonNull(mLastConversationTurn);
                Objects.requireNonNull(mCaptureTimestamp);
                return new ConversationSessionState(this);
            }
        }
    }

    private static final class SignatureCalculator {
        static String computeConversationThreadSignature(
                ConversationFragment conversationFragment) {
            List<LocusId> locusIdList =
                    findScopedIdInstances(
                            conversationFragment.conversationScopedIds, LocusId.class);
            String text = "";
            if (!locusIdList.isEmpty()
                    && locusIdList.get(0).id != null
                    && !locusIdList.get(0).id.isEmpty()) {
                text = locusIdList.get(0).id;
            } else if (!conversationFragment.messages.isEmpty()) {
                text = conversationFragment.messages.get(0).title;
            }
            return computeSignatureForText(text, conversationFragment.packageName);
        }

        static String computeConversationFragmentSignature(
                ConversationFragment conversationFragment) {
            String text =
                    conversationFragment.messages.stream()
                            .map(m -> m.signature != null ? m.signature : "")
                            .sorted()
                            .collect(Collectors.joining(","));
            return computeSignatureForText(text, conversationFragment.packageName);
        }

        static String computeConversationMessageSignature(
                MessageTurn messageTurn, String packageName) {
            String text =
                    messageTurn.conversationTitle().value()
                            + "|"
                            + messageTurn.contactName().value()
                            + "|"
                            + messageTurn.isSent()
                            + "|"
                            + messageTurn.text().value();
            return computeSignatureForText(text, packageName);
        }

        private static String computeSignatureForText(String text, String packageName) {
            try {
                java.security.MessageDigest digest =
                        java.security.MessageDigest.getInstance("SHA-256");
                digest.update(packageName.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                digest.update(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                byte[] hash = digest.digest();
                StringBuilder hexString = new StringBuilder(2 * hash.length);
                for (byte b : hash) {
                    String hex = Integer.toHexString(0xff & b);
                    if (hex.length() == 1) {
                        hexString.append('0');
                    }
                    hexString.append(hex);
                }
                return hexString.toString();
            } catch (Exception e) {
                if (DEBUG) {
                    Log.w(TAG, "Failed to compute secure hash", e);
                }
                return String.valueOf(Objects.hash(text, packageName)); // fallback
            }
        }
    }

    private static final class NewMessageReviser {
        private static final int INDEXER_DEFAULT_SIZE = 2000;
        private static final int MESSAGE_SIGNATURE_CACHE_DEFAULT_SIZE = 20;

        private final LruCache<String, ConversationIndexCache> mConversationIndexer =
                new LruCache<>(INDEXER_DEFAULT_SIZE);

        private static class ConversationIndexCache {
            final String mConversationFragmentSignature;
            final List<String> mMessageSignatures;

            ConversationIndexCache(
                    String conversationFragmentSignature, List<String> messageSignatures) {
                this.mConversationFragmentSignature = conversationFragmentSignature;
                this.mMessageSignatures = messageSignatures;
            }
        }

        ConversationFragment patchConversationFragment(
                ConversationFragment conversationFragment,
                boolean hasNewMessage,
                boolean isScroll) {
            String conversationThreadSignature =
                    SignatureCalculator.computeConversationThreadSignature(conversationFragment);
            if (conversationThreadSignature == null || conversationThreadSignature.isEmpty()) {
                return conversationFragment;
            }

            boolean hasObserved =
                    hasObservedAllMessages(conversationFragment, conversationThreadSignature);

            List<Message> patchedMessages;
            if (hasObserved
                    || isScroll
                    || conversationFragment.userActivity == UserActivity.CONVERSATION_ZERO_STATE) {
                patchedMessages =
                        conversationFragment.messages.stream()
                                .map(m -> m.toBuilder().setIsNewMessage(false).build())
                                .collect(Collectors.toList());
            } else if (hasNewMessage) {
                patchedMessages =
                        getRevisedMessages(conversationFragment, conversationThreadSignature);
            } else {
                if (DEBUG) {
                    Log.w(
                            TAG,
                            "Conflict state: some messages have not been observed. newMessage:"
                                    + " false, isScroll: false");
                }
                patchedMessages =
                        conversationFragment.messages.stream()
                                .map(m -> m.toBuilder().setIsNewMessage(false).build())
                                .collect(Collectors.toList());
            }

            ConversationFragment patchedCf =
                    conversationFragment.toBuilder()
                            .setMessages(patchedMessages)
                            .setIsScroll(isScroll)
                            .setConversationThreadId(conversationThreadSignature)
                            .build();

            addConversationFragment(patchedCf);
            return patchedCf;
        }

        private void addConversationFragment(ConversationFragment conversationFragment) {
            String cfSignature =
                    SignatureCalculator.computeConversationFragmentSignature(conversationFragment);
            if (cfSignature == null || cfSignature.isEmpty()) return;

            String conversationThreadSignature = conversationFragment.conversationThreadId;
            ConversationIndexCache indexCacheEntry =
                    mConversationIndexer.get(conversationThreadSignature);

            if (indexCacheEntry != null
                    && cfSignature.equals(indexCacheEntry.mConversationFragmentSignature)) {
                return;
            }

            List<String> cachedMessageSignatures =
                    indexCacheEntry != null
                            ? indexCacheEntry.mMessageSignatures
                            : Collections.emptyList();
            List<String> newSignatures =
                    conversationFragment.messages.stream()
                            .filter(m -> m.isNewMessage)
                            .map(m -> m.signature)
                            .collect(Collectors.toList());

            List<String> combined = new ArrayList<>(cachedMessageSignatures);
            combined.addAll(newSignatures);

            int start = Math.max(0, combined.size() - MESSAGE_SIGNATURE_CACHE_DEFAULT_SIZE);
            List<String> updatedMessageSignature =
                    new ArrayList<>(combined.subList(start, combined.size()));

            mConversationIndexer.put(
                    conversationThreadSignature,
                    new ConversationIndexCache(cfSignature, updatedMessageSignature));
        }

        private boolean hasObservedAllMessages(
                ConversationFragment conversationFragment, String conversationThreadSignature) {
            String cfSignature =
                    SignatureCalculator.computeConversationFragmentSignature(conversationFragment);
            if (cfSignature == null || cfSignature.isEmpty()) return false;

            ConversationIndexCache cachedEntry =
                    mConversationIndexer.get(conversationThreadSignature);
            if (cachedEntry == null) return false;

            if (cfSignature.equals(cachedEntry.mConversationFragmentSignature)) return true;

            List<String> cachedMessageSig = cachedEntry.mMessageSignatures;
            if (cachedMessageSig == null || cachedMessageSig.isEmpty()) return false;

            Map<String, Long> foundCfMessageIdCountMap =
                    cachedMessageSig.stream()
                            .collect(Collectors.groupingBy(s -> s, Collectors.counting()));

            for (Message message : conversationFragment.messages) {
                if (!foundCfMessageIdCountMap.containsKey(message.signature)) return false;
                long count = foundCfMessageIdCountMap.get(message.signature);
                if (count > 1) {
                    foundCfMessageIdCountMap.put(message.signature, count - 1);
                } else {
                    foundCfMessageIdCountMap.remove(message.signature);
                }
            }
            return true;
        }

        private List<Message> getRevisedMessages(
                ConversationFragment conversationFragment, String conversationThreadSignature) {
            ConversationIndexCache cache = mConversationIndexer.get(conversationThreadSignature);
            List<String> lastCfMessageSignatures =
                    cache != null ? cache.mMessageSignatures : Collections.emptyList();
            if (lastCfMessageSignatures == null || lastCfMessageSignatures.isEmpty()) {
                return conversationFragment.messages;
            }

            Map<String, Long> foundCfMessageIdCountMap =
                    lastCfMessageSignatures.stream()
                            .collect(Collectors.groupingBy(s -> s, Collectors.counting()));

            List<Message> revised = new ArrayList<>();
            for (Message message : conversationFragment.messages) {
                Long count = foundCfMessageIdCountMap.get(message.signature);
                if (count != null) {
                    if (count > 1) {
                        foundCfMessageIdCountMap.put(message.signature, count - 1);
                    } else {
                        foundCfMessageIdCountMap.remove(message.signature);
                    }
                    revised.add(message.toBuilder().setIsNewMessage(false).build());
                } else {
                    revised.add(message);
                }
            }
            return revised;
        }
    }
}
