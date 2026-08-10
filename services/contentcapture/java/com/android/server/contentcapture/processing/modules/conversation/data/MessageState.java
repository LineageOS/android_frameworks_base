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
package com.android.server.contentcapture.processing.modules.conversation.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * Encapsulates an immutable state of message turns list and the session ID from which the list was
 * generated. This class is used to check for duplicated message lists.
 */
public final class MessageState {
    public static final MessageState EMPTY = new MessageState(Collections.emptyList(), "", true);

    /** The list of message turns, treated as immutable. */
    private final List<MessageTurn> mLastMessages;

    private final String mLastSessionId;
    private final boolean mInputBoxTextEmpty;

    private MessageState(List<MessageTurn> messages, String sessionId, boolean inputBoxTextEmpty) {
        this.mLastMessages =
                Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(messages)));
        this.mLastSessionId = Objects.requireNonNull(sessionId);
        this.mInputBoxTextEmpty = inputBoxTextEmpty;
    }

    /**
     * Creates a new {@link MessageState} instance.
     *
     * @param messages The list of message turns. A defensive copy is made.
     * @param sessionId The session ID associated with this state.
     */
    public static MessageState create(List<MessageTurn> messages, String sessionId) {
        return new MessageState(messages, sessionId, true);
    }

    /**
     * Creates a new {@link MessageState} instance.
     *
     * @param messages The list of message turns. A defensive copy is made.
     * @param sessionId The session ID associated with this state.
     * @param inputBoxTextEmpty Whether the input box text was empty.
     */
    public static MessageState create(
            List<MessageTurn> messages, String sessionId, boolean inputBoxTextEmpty) {
        return new MessageState(messages, sessionId, inputBoxTextEmpty);
    }

    /** Returns an unmodifiable list of the last message turns. */
    public List<MessageTurn> lastMessages() {
        return mLastMessages;
    }

    /** Returns the session ID of this state. */
    String lastSessionId() {
        return mLastSessionId;
    }

    /** Returns true if the input box text was empty when this state was captured. */
    public boolean inputBoxTextEmpty() {
        return mInputBoxTextEmpty;
    }

    /**
     * Checks if the contents of this {@link MessageState} are equivalent to another, considering
     * message content, autofill IDs, session ID, and input box state.
     *
     * @param other The other MessageState to compare with.
     * @return True if the contents are considered equivalent, false otherwise.
     */
    public boolean equalsByContents(MessageState other) {
        if (!mLastMessages.isEmpty() && mLastMessages.get(0).messageDeletionRequested()) {
            return false;
        }
        if (!mLastSessionId.equals(other.mLastSessionId)
                || mLastMessages.size() != other.mLastMessages.size()
                || mInputBoxTextEmpty != other.mInputBoxTextEmpty) {
            return false;
        }
        return IntStream.range(0, mLastMessages.size())
                .allMatch(
                        i ->
                                mLastMessages
                                        .get(i)
                                        .equalsByContentsAndAutofillId(
                                                other.mLastMessages.get(i), false));
    }

    @Override
    public String toString() {
        return "MessageState{"
                + "mLastMessages="
                + mLastMessages
                + ", mLastSessionId='"
                + mLastSessionId
                + '\''
                + ", mInputBoxTextEmpty="
                + mInputBoxTextEmpty
                + '}';
    }
}
