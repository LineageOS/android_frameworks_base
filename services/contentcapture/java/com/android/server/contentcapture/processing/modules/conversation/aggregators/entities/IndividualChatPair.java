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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entities;

import android.annotation.Nullable;

/**
 * Contains whether the conversation is an individual chat and has only received messages.
 * This is an immutable value class.
 */
public final class IndividualChatPair {

    private final boolean mIsIndividualChat;
    private final boolean mIsReceivedOnly;

    private IndividualChatPair(boolean isIndividualChat, boolean isReceivedOnly) {
        this.mIsIndividualChat = isIndividualChat;
        this.mIsReceivedOnly = isReceivedOnly;
    }

  /**
     * Creates a new {@link IndividualChatPair}.
     *
     * @param isIndividualChat True if the chat is one-on-one, false otherwise.
     * @param isReceivedOnly True if all messages in the current view are received, false otherwise.
     */
    public static IndividualChatPair create(boolean isIndividualChat, boolean isReceivedOnly) {
        return new IndividualChatPair(isIndividualChat, isReceivedOnly);
    }

  /** Returns true if the chat is an individual (one-on-one) conversation. */
    public boolean isIndividualChat() {
        return mIsIndividualChat;
    }

  /** Returns true if all messages currently visible are received messages. */
    public boolean isReceivedOnly() {
        return mIsReceivedOnly;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IndividualChatPair)) {
            return false;
        }
        IndividualChatPair that = (IndividualChatPair) o;
        return mIsIndividualChat == that.mIsIndividualChat
                && mIsReceivedOnly == that.mIsReceivedOnly;
    }


    @Override
    public int hashCode() {
        return java.util.Objects.hash(mIsIndividualChat, mIsReceivedOnly);
    }

    @Override
    public String toString() {
        return "IndividualChatPair{"
                + "isIndividualChat="
                + mIsIndividualChat
                + ", isReceivedOnly="
                + mIsReceivedOnly
                + '}';
    }
}
