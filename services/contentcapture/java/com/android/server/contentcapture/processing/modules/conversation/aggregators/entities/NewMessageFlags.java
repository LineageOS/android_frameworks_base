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
 * Simple Data Class to indicate the state of a {@link MessageTurn}s.
 *
 * <p>If a new messageTurn is different from the previous state, hasNewMessage should equal
 * !isScroll.
 * However, our algorithm has failure cases and can get both hasNewMessage and isScroll as false.
 */
public final class NewMessageFlags {

    private final boolean mHasNewMessage;
    private final boolean mIsScroll;

    private NewMessageFlags(boolean hasNewMessage, boolean isScroll) {
        this.mHasNewMessage = hasNewMessage;
        this.mIsScroll = isScroll;
    }

  /**
     * Creates a new {@link NewMessageFlags} instance.
     *
     * @param hasNewMessage True if the current {@link MessageTurn}s has a new message and is at the
     *     bottom.
     * @param isScroll True if the current {@link MessageTurn}s is in a scrolled up state.
     */
    public static NewMessageFlags create(boolean hasNewMessage, boolean isScroll) {
        return new NewMessageFlags(hasNewMessage, isScroll);
    }

  /**
     * Indicates whether the current {@link MessageTurn}s has a new message and is at the bottom of
     * the conversation.
     */
    public boolean hasNewMessage() {
        return mHasNewMessage;
    }

  /** Indicates whether the current {@link MessageTurn}s is in a scrolled up state. */
    public boolean isScroll() {
        return mIsScroll;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof NewMessageFlags)) {
            return false;
        }
        NewMessageFlags that = (NewMessageFlags) o;
        return mHasNewMessage == that.mHasNewMessage && mIsScroll == that.mIsScroll;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(mHasNewMessage, mIsScroll);
    }

    @Override
    public String toString() {
        return "NewMessageFlags{"
                + "hasNewMessage="
                + mHasNewMessage
                + ", isScroll="
                + mIsScroll
                + '}';
    }
}
