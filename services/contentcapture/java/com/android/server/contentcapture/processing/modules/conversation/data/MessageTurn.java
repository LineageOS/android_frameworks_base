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
/** Message State */
package com.android.server.contentcapture.processing.modules.conversation.data;
import android.service.contentcapture.conversation.TurnClusteringRule.ContentCheckStrategy;
import android.util.Log;
import android.view.autofill.AutofillId;
import java.util.Objects;
import java.util.Optional;
/**
 * A set of message elements completely describing a conversation turn by one actor in a
 * conversation. This is an immutable value class.
 */
public final class MessageTurn {
    private static final String TAG = "MessageTurn";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);
    private final MessageElement mConversationTitle;
    private final MessageElement mSubTitle;
    private final MessageElement mTimestamp;
    private final MessageElement mContactName;
    private final MessageElement mText;
    private final boolean mIsSent;
    private final boolean mMessageDeletionRequested;
    private final StrategyType mStrategyType;
    private final int mLeftAlignment;
    private final int mRightAlignment;
    private final int mIndex;
    private final MessageElement mDate;
    private MessageTurn(Builder builder) {
        mConversationTitle = builder.mConversationTitle;
        mSubTitle = builder.mSubTitle;
        mTimestamp = builder.mTimestamp;
        mContactName = builder.mContactName;
        mText = builder.mText;
        mIsSent = builder.mIsSent;
        mMessageDeletionRequested = builder.mMessageDeletionRequested;
        mStrategyType = builder.mStrategyType;
        mLeftAlignment = builder.mLeftAlignment;
        mRightAlignment = builder.mRightAlignment;
        mIndex = builder.mIndex;
        mDate = builder.mDate;
    }
    /**
     * Creates a {@link MessageTurn} with all specified fields.
     *
     * @param title The conversation title.
     * @param subTitle The conversation subtitle.
     * @param text The message content.
     * @param contactName The name of the sender.
     * @param timestamp The timestamp when the message was sent or received.
     * @param isSent Whether the message was sent by the user.
     * @param strategyType The classification strategy.
     * @param messageDeletionRequested Whether deletion was requested.
     * @param leftAlignment The left alignment pixel coordinate.
     * @param rightAlignment The right alignment pixel coordinate.
     * @param index The order of this turn.
     * @param date The date associated with this turn.
     * @return A new {@link MessageTurn} instance.
     */
    public static MessageTurn create(
            MessageElement title,
            MessageElement subTitle,
            MessageElement text,
            MessageElement contactName,
            MessageElement timestamp,
            boolean isSent,
            StrategyType strategyType,
            boolean messageDeletionRequested,
            int leftAlignment,
            int rightAlignment,
            int index,
            MessageElement date) {
        return new Builder()
                .setConversationTitle(title)
                .setSubTitle(subTitle)
                .setText(text)
                .setContactName(contactName)
                .setTimestamp(timestamp)
                .setIsSent(isSent)
                .setStrategyType(strategyType)
                .setMessageDeletionRequested(messageDeletionRequested)
                .setLeftAlignment(leftAlignment)
                .setRightAlignment(rightAlignment)
                .setIndex(index)
                .setDate(date)
                .build();
    }
    /**
     * Creates a {@link MessageTurn} without specifying an index, defaulting to -1, and using the
     * unknown date.
     *
     * @param title The conversation title.
     * @param subTitle The conversation subtitle.
     * @param text The message content.
     * @param contactName The name of the sender.
     * @param timestamp The timestamp when the message was sent or received.
     * @param isSent Whether the message was sent by the user.
     * @param strategyType The classification strategy.
     * @param messageDeletionRequested Whether deletion was requested.
     * @param leftAlignment The left alignment pixel coordinate.
     * @param rightAlignment The right alignment pixel coordinate.
     * @return A new {@link MessageTurn} instance.
     */
    public static MessageTurn create(
            MessageElement title,
            MessageElement subTitle,
            MessageElement text,
            MessageElement contactName,
            MessageElement timestamp,
            boolean isSent,
            StrategyType strategyType,
            boolean messageDeletionRequested,
            int leftAlignment,
            int rightAlignment) {
        return new Builder()
                .setConversationTitle(title)
                .setSubTitle(subTitle)
                .setText(text)
                .setContactName(contactName)
                .setTimestamp(timestamp)
                .setIsSent(isSent)
                .setStrategyType(strategyType)
                .setMessageDeletionRequested(messageDeletionRequested)
                .setLeftAlignment(leftAlignment)
                .setRightAlignment(rightAlignment)
                .setIndex(-1)
                .setDate(MessageElement.UNKNOWN)
                .build();
    }
    /**
     * Returns whether the text element and its associated visual node are present in the turn.
     *
     * @param turn The message turn to check.
     * @return True if the text element and node are present, false otherwise.
     */
    public static boolean textNodeIsPresent(MessageTurn turn) {
        return turn.text() != null && turn.text().node() != null && turn.text().node().isPresent();
    }
    /** Returns the title used to describe the conversation. */
    public MessageElement conversationTitle() {
        return mConversationTitle;
    }
    /** Returns the string representing the sender of the message turn. */
    public MessageElement subTitle() {
        return mSubTitle;
    }
    /** Returns the timestamp for the moment the message turn was taken. */
    public MessageElement timestamp() {
        return mTimestamp;
    }
    /** Returns the string representing the sender of the message turn. */
    public MessageElement contactName() {
        return mContactName;
    }
    /** Returns the content of the message turn. */
    public MessageElement text() {
        return mText;
    }
    /** Returns whether the message was sent or received. */
    public boolean isSent() {
        return mIsSent;
    }
    /** Returns whether any message in this conversation was attempted to be deleted. */
    public boolean messageDeletionRequested() {
        return mMessageDeletionRequested;
    }
    /** Returns the strategy type used to generate this turn. */
    public StrategyType strategyType() {
        return mStrategyType;
    }
    /** Returns the left alignment for this turn. */
    public int leftAlignment() {
        return mLeftAlignment;
    }
    /** Returns the right alignment for this turn. */
    public int rightAlignment() {
        return mRightAlignment;
    }
    /** Returns the index of this turn. */
    public int index() {
        return mIndex;
    }
    /** Returns the date of this turn. */
    public MessageElement date() {
        return mDate;
    }
    /**
     * Returns a copy of this {@link MessageTurn} with an updated sent/received status.
     *
     * @param isSent The new sent/received status.
     * @return A new {@link MessageTurn} instance with updated values.
     */
    public MessageTurn updateIsSent(boolean isSent) {
        // Change the contact name to "User" if the sent field is true
        MessageElement contactName = isSent ? MessageElement.create("User") : contactName();
        return toBuilder().setIsSent(isSent).setContactName(contactName).build();
    }
    /**
     * Returns a copy of this {@link MessageTurn} with an updated conversation title.
     *
     * @param conversationTitle The new title.
     * @return A new {@link MessageTurn} instance with updated values.
     */
    public MessageTurn updateTitle(MessageElement conversationTitle) {
        return toBuilder().setConversationTitle(conversationTitle).build();
    }
    /**
     * Returns true if the contents of two {@link MessageTurn}s are equivalent. This method is used
     * by {@link MessageAggregatorSupervisorV2} to check the current state against the last known
     * state.
     *
     * @deprecated Use {@link #equalsByContents(MessageTurn, ContentCheckStrategy)} instead.
     */
    @Deprecated
    public boolean equalsByContents(MessageTurn other, boolean needsPartialCheck) {
        if (needsPartialCheck) {
            return partiallyEquals(other);
        }
        return text().value().equals(other.text().value())
                && contactName().value().equals(other.contactName().value())
                && isSent() == other.isSent()
                && timestamp().value().equals(other.timestamp().value());
    }

    /**
     * Returns true if the contents of two {@link MessageTurn}s are equivalent upon the given
     * content check strategy.
     */
    /**
     * Returns true if the contents of two {@link MessageTurn}s are equivalent under the given
     * content check strategy.
     *
     * @param other The other MessageTurn to compare.
     * @param contentCheckStrategy The strategy to use for content comparison.
     * @return True if equivalent, false otherwise.
     */
    public boolean equalsByContents(
            MessageTurn other, @ContentCheckStrategy int contentCheckStrategy) {
        switch (contentCheckStrategy) {
            case ContentCheckStrategy.MATCH_EXACT:
                return text().value().equals(other.text().value())
                        && contactName().value().equals(other.contactName().value())
                        && isSent() == other.isSent()
                        && timestamp().value().equals(other.timestamp().value());
            case ContentCheckStrategy.MATCH_TEXT_AND_DIRECTION:
                return partiallyEquals(other);
            case ContentCheckStrategy.MATCH_TEXT_ONLY:
            case ContentCheckStrategy.MATCH_TEXT_IGNORE_CONTAINER:
                return text().value().equals(other.text().value());
            default:
                return false;
        }
    }
    
    /** Returns true if the message and sent flag of two {@link MessageTurn}s are equivalent. */
    public boolean partiallyEquals(MessageTurn other) {
        return text().value().equals(other.text().value()) && isSent() == other.isSent();
    }
    /**
     * Returns true if the contents and {@link AutofillId} of two {@link MessageTurn}s are
     * equivalent. This method is used by {@link MessageAggregatorSupervisorV2} to check if the
     * captured messages are equivalent across consequent sessions to reduce the number of
     * processing times.
     *
     * @deprecated Use {@link #equalsByContentsAndAutofillId(MessageTurn, ContentCheckStrategy)}
     *     instead.
     */
    @Deprecated
    public boolean equalsByContentsAndAutofillId(MessageTurn other, boolean needsPartialCheck) {
        return equalsByContents(other, needsPartialCheck) && equalsByAutofillId(other);
    }
    /**
     * Returns true if the contents and {@link AutofillId} of two {@link MessageTurn}s are
     * equivalent upon the given content check strategy. This method is used by {@link
     * MessageAggregatorSupervisorV2} to check if the captured messages are equivalent across
     * consequent sessions to reduce the number of processing times.
     */
    public boolean equalsByContentsAndAutofillId(
            MessageTurn other, @ContentCheckStrategy int contentCheckStrategy) {
        return equalsByContents(other, contentCheckStrategy) && equalsByAutofillId(other);
    }
    /** Returns true if the {@link AutofillId} of two {@link MessageTurn}s are equivalent. */
    public boolean equalsByAutofillId(MessageTurn other) {
        if (!sanityCheck(other)) {
            if (DEBUG) {
                Log.d(TAG, "[MessageTurn] Sanity check failed while comparing Autofill ID");
            }
            return false;
        }
        AutofillId thisId = text().node().get().getAutofillId();
        AutofillId otherId = other.text().node().get().getAutofillId();
        return Objects.equals(thisId, otherId);
    }
    private boolean sanityCheck(MessageTurn other) {
        return textNodeIsPresent(this) && textNodeIsPresent(other);
    }
    @Override
    public String toString() {
        return toString(0);
    }

    /**
     * Returns a formatted multi-line string representation of this instance with the given
     * indentation depth.
     *
     * @param depth The indentation depth level.
     * @return Formatted string representation.
     */
    public String toString(int depth) {
        StringBuilder spacer = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            spacer.append("\t");
        }
        String indent = spacer.toString();
        String innerIndent = indent + "\t";
        return indent
                + "MessageTurn {\n"
                + innerIndent
                + "IsSent="
                + mIsSent
                + ",\n"
                + innerIndent
                + "Strategy="
                + mStrategyType
                + ",\n"
                + innerIndent
                + "MessageDeletionRequested="
                + mMessageDeletionRequested
                + ",\n"
                + innerIndent
                + "LeftAlign="
                + mLeftAlignment
                + ",\n"
                + innerIndent
                + "RightAlign="
                + mRightAlignment
                + ",\n"
                + innerIndent
                + "NormalizedBottomCoordinate="
                + normalizedBottomCoordinate().map(String::valueOf).orElse("N/A")
                + ",\n"
                + innerIndent
                + "NormalizedTopCoordinate="
                + normalizedTopCoordinate().map(String::valueOf).orElse("N/A")
                + ",\n"
                + innerIndent
                + "Index="
                + mIndex
                + "\n"
                + indent
                + "}";
    }

    /**
     * Returns the normalized bottom coordinate of the message text bounding box, if present.
     *
     * @return The bottom coordinate, or empty if not present.
     */
    public Optional<Float> normalizedBottomCoordinate() {
        return text().normalizedBoundingBox().map(r -> r.bottom);
    }

    /**
     * Returns the normalized top coordinate of the message text bounding box, if present.
     *
     * @return The top coordinate, or empty if not present.
     */
    public Optional<Float> normalizedTopCoordinate() {
        return text().normalizedBoundingBox().map(r -> r.top);
    }

    /**
     * Creates a {@link Builder} initialized with the values from this instance.
     *
     * @return A new {@link Builder} instance.
     */
    public Builder toBuilder() {
        return new Builder()
                .setConversationTitle(mConversationTitle)
                .setSubTitle(mSubTitle)
                .setTimestamp(mTimestamp)
                .setContactName(mContactName)
                .setText(mText)
                .setIsSent(mIsSent)
                .setStrategyType(mStrategyType)
                .setMessageDeletionRequested(mMessageDeletionRequested)
                .setLeftAlignment(mLeftAlignment)
                .setRightAlignment(mRightAlignment)
                .setIndex(mIndex)
                .setDate(mDate);
    }

    /** Builder for creating new instances. */
    public static final class Builder {
        private MessageElement mConversationTitle = MessageElement.UNKNOWN;
        private MessageElement mSubTitle = MessageElement.UNKNOWN;
        private MessageElement mTimestamp = MessageElement.UNKNOWN;
        private MessageElement mContactName = MessageElement.UNKNOWN;
        private MessageElement mText = MessageElement.UNKNOWN;
        private boolean mIsSent;
        private boolean mMessageDeletionRequested;
        private StrategyType mStrategyType;
        private int mLeftAlignment;
        private int mRightAlignment;
        private int mIndex = -1;
        private MessageElement mDate = MessageElement.UNKNOWN;

        /**
         * Sets the conversation title message element.
         *
         * @param conversationTitle The conversation title element.
         * @return This Builder instance for chaining.
         */
        public Builder setConversationTitle(MessageElement conversationTitle) {
            this.mConversationTitle = Objects.requireNonNull(conversationTitle);
            return this;
        }

        /**
         * Sets the conversation subtitle message element.
         *
         * @param subTitle The subtitle element.
         * @return This Builder instance for chaining.
         */
        public Builder setSubTitle(MessageElement subTitle) {
            this.mSubTitle = Objects.requireNonNull(subTitle);
            return this;
        }

        /**
         * Sets the message timestamp element.
         *
         * @param timestamp The timestamp element.
         * @return This Builder instance for chaining.
         */
        public Builder setTimestamp(MessageElement timestamp) {
            this.mTimestamp = Objects.requireNonNull(timestamp);
            return this;
        }

        /**
         * Sets the sender contact name element.
         *
         * @param contactName The contact name element.
         * @return This Builder instance for chaining.
         */
        public Builder setContactName(MessageElement contactName) {
            this.mContactName = Objects.requireNonNull(contactName);
            return this;
        }

        /**
         * Sets the message body text element.
         *
         * @param text The body text element.
         * @return This Builder instance for chaining.
         */
        public Builder setText(MessageElement text) {
            this.mText = Objects.requireNonNull(text);
            return this;
        }

        /**
         * Sets whether this message was sent by the local user.
         *
         * @param isSent {@code true} if sent by local user; {@code false} if received.
         * @return This Builder instance for chaining.
         */
        public Builder setIsSent(boolean isSent) {
            this.mIsSent = isSent;
            return this;
        }

        /**
         * Sets the extraction strategy type used to construct this message turn.
         *
         * @param strategyType The extraction strategy type.
         * @return This Builder instance for chaining.
         */
        public Builder setStrategyType(StrategyType strategyType) {
            this.mStrategyType = Objects.requireNonNull(strategyType);
            return this;
        }

        /**
         * Sets whether deletion was requested for this message.
         *
         * @param messageDeletionRequested {@code true} if deletion requested; {@code false} otherwise.
         * @return This Builder instance for chaining.
         */
        public Builder setMessageDeletionRequested(boolean messageDeletionRequested) {
            this.mMessageDeletionRequested = messageDeletionRequested;
            return this;
        }

        /**
         * Sets the horizontal left alignment coordinate in pixels.
         *
         * @param leftAlignment Left alignment position.
         * @return This Builder instance for chaining.
         */
        public Builder setLeftAlignment(int leftAlignment) {
            this.mLeftAlignment = leftAlignment;
            return this;
        }

        /**
         * Sets the horizontal right alignment coordinate in pixels.
         *
         * @param rightAlignment Right alignment position.
         * @return This Builder instance for chaining.
         */
        public Builder setRightAlignment(int rightAlignment) {
            this.mRightAlignment = rightAlignment;
            return this;
        }

        /**
         * Sets the sequential index of this message turn within the conversation.
         *
         * @param index The zero-based or hierarchy-based index.
         * @return This Builder instance for chaining.
         */
        public Builder setIndex(int index) {
            this.mIndex = index;
            return this;
        }

        /**
         * Sets the date message element associated with this turn.
         *
         * @param date The date element.
         * @return This Builder instance for chaining.
         */
        public Builder setDate(MessageElement date) {
            this.mDate = Objects.requireNonNull(date);
            return this;
        }
        /**
         * Builds a new {@link MessageTurn} instance.
         *
         * @return A new {@link MessageTurn} instance.
         */
        public MessageTurn build() {
            // Add null checks for fields that are expected to be set
            Objects.requireNonNull(mStrategyType, "StrategyType is required");
            return new MessageTurn(this);
        }
    }
}
