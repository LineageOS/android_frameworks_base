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

import android.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Data holder for conversation message turns extracted from the screen. This class is immutable.
 */
public final class MessageTurnData {

    private final String mStrategyType;
    private final CaptureState mCaptureState;
    private final List<MessageTurn> mTurns;
    private final boolean mHasNewMessage;
    private final boolean mIsScroll;

    // Constants for strategy types
    public static final String STRATEGY_ZERO_STATE = "zero_state";
    public static final String MESSAGE_TURN_STRATEGY = "message_turn";

  /**
     * Creates an immutable instance of {@link MessageTurnData}.
     *
     * @param strategyType The type of strategy used to generate this data.
     * @param captureState The state of the capture event.
     * @param turns The list of message turns. A defensive copy is made.
     * @param hasNewMessage Whether a new message is present.
     * @param isScroll Whether the view is considered scrolled.
     */
    public static MessageTurnData create(
            String strategyType,
            CaptureState captureState,
            List<MessageTurn> turns,
            boolean hasNewMessage,
            boolean isScroll) {
        return new MessageTurnData(strategyType, captureState, turns, hasNewMessage, isScroll);
    }

    private MessageTurnData(
            String strategyType,
            CaptureState captureState,
            List<MessageTurn> turns,
            boolean hasNewMessage,
            boolean isScroll) {
        this.mStrategyType = Objects.requireNonNull(strategyType);
        this.mCaptureState = Objects.requireNonNull(captureState);
        // Create an unmodifiable defensive copy of the list.
        this.mTurns = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(turns)));
        this.mHasNewMessage = hasNewMessage;
        this.mIsScroll = isScroll;
    }

  /** Returns the strategy type used to generate this turn data. */
    public String strategyType() {
        return mStrategyType;
    }

  /** Returns the capture state associated with this turn data. */
    public CaptureState state() {
        return mCaptureState;
    }

  /** Returns an unmodifiable list of message turns. */
    public List<MessageTurn> turns() {
        return mTurns;
    }

  /** Indicates whether a new message is present compared to the previous state. */
    public boolean hasNewMessage() {
        return mHasNewMessage;
    }

  /** Indicates whether the conversation view was scrolled. */
    public boolean isScroll() {
        return mIsScroll;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MessageTurnData)) {
            return false;
        }
        MessageTurnData that = (MessageTurnData) o;
        return mHasNewMessage == that.mHasNewMessage
                && mIsScroll == that.mIsScroll
                && mStrategyType.equals(that.mStrategyType)
                && mCaptureState.equals(that.mCaptureState)
                && mTurns.equals(that.mTurns);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mStrategyType, mCaptureState, mTurns, mHasNewMessage, mIsScroll);
    }

    @Override
    public String toString() {
        return "MessageTurnData{"
                + "mStrategyType='"
                + mStrategyType
                + '\''
                + ", mCaptureState="
                + mCaptureState
                + ", mTurns="
                + mTurns
                + ", mHasNewMessage="
                + mHasNewMessage
                + ", mIsScroll="
                + mIsScroll
                + '}';
    }
}
