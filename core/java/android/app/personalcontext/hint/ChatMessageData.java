/*
 * Copyright 2026 The Android Open Source Project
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

package android.app.personalcontext.hint;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;

import java.time.Instant;
import java.util.Objects;

/**
 * Data for a single message within a conversation.
 *
 * <p>Only message text is supported; attachments and media of any kind are not included.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class ChatMessageData implements Parcelable {

    private final @NonNull String mText;
    private final @NonNull String mAuthor;
    private final @NonNull Instant mReferenceTime;
    private final boolean mIsOutgoingMessage;
    private final @Nullable ChatMessageContentCaptureData mContentCaptureData;
    private final @Nullable ChatMessageContextData mContextData;

    @Hide
    public ChatMessageData(
            @NonNull String text,
            @NonNull String author,
            @NonNull Instant referenceTime,
            boolean isOutgoingMessage,
            @Nullable ChatMessageContentCaptureData contentCaptureData) {
        this(text, author, referenceTime, isOutgoingMessage, contentCaptureData, null);
    }

    @Hide
    public ChatMessageData(
            @NonNull String text,
            @NonNull String author,
            @NonNull Instant referenceTime,
            boolean isOutgoingMessage,
            @Nullable ChatMessageContentCaptureData contentCaptureData,
            @Nullable ChatMessageContextData contextData) {
        mText = text;
        mAuthor = author;
        mReferenceTime = referenceTime;
        mIsOutgoingMessage = isOutgoingMessage;
        mContentCaptureData = contentCaptureData;
        mContextData = contextData;
    }

    @Hide
    public ChatMessageData(
            @NonNull String text,
            @NonNull String author,
            @NonNull Instant referenceTime,
            boolean isOutgoingMessage,
            @Nullable ChatMessageContextData contextData) {
        this(text, author, referenceTime, isOutgoingMessage, null, contextData);
    }

    private ChatMessageData(Parcel in) {
        mText = in.readString8();
        mAuthor = in.readString8();
        mReferenceTime = Instant.ofEpochMilli(in.readLong());
        mIsOutgoingMessage = in.readBoolean();
        mContentCaptureData = in.readTypedObject(ChatMessageContentCaptureData.CREATOR);
        mContextData = in.readTypedObject(ChatMessageContextData.CREATOR);
    }

    /** Returns the text of the message. */
    @NonNull
    public String getText() {
        return mText;
    }

    /** Returns the author of the message. */
    @NonNull
    public String getAuthor() {
        return mAuthor;
    }

    /**
     * Returns the timestamp of when the message was sent or received.
     *
     * <p>This timestamp represents when the message content was detected.
     *
     */
    @Hide
    @NonNull
    public Instant getReferenceTime() {
        return mReferenceTime;
    }

    /**
     * Returns the timestamp of when the message was sent or received in milliseconds since epoch.
     *
     * <p>This timestamp represents when the message content was detected.
     */
    public long getReferenceTimeMillis() {
        return mReferenceTime.toEpochMilli();
    }

    /** Returns {@code true} if this is an outgoing message, and {@code false} otherwise. */
    public boolean isOutgoingMessage() {
        return mIsOutgoingMessage;
    }

    /**
     * Returns the content capture metadata associated with this message, if any.
     *
     */
    @Hide
    @Nullable
    public ChatMessageContentCaptureData getContentCaptureData() {
        if (mContentCaptureData != null) {
            return mContentCaptureData;
        }
        if (mContextData != null) {
            return mContextData.toChatMessageContentCaptureData();
        }
        return null;
    }

    /** Returns the context metadata associated with this message, if any. */
    @Nullable
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public ChatMessageContextData getContextData() {
        if (mContextData != null) {
            return mContextData;
        }
        if (mContentCaptureData != null) {
            return ChatMessageContextData.fromChatMessageContentCaptureData(mContentCaptureData);
        }
        return null;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mText);
        dest.writeString8(mAuthor);
        dest.writeLong(mReferenceTime.toEpochMilli());
        dest.writeBoolean(mIsOutgoingMessage);
        dest.writeTypedObject(mContentCaptureData, flags);
        dest.writeTypedObject(mContextData, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ChatMessageData)) return false;
        ChatMessageData that = (ChatMessageData) o;
        return mIsOutgoingMessage == that.mIsOutgoingMessage
                && Objects.equals(mText, that.mText)
                && Objects.equals(mAuthor, that.mAuthor)
                && Objects.equals(mReferenceTime, that.mReferenceTime)
                && Objects.equals(mContentCaptureData, that.mContentCaptureData)
                && Objects.equals(mContextData, that.mContextData);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mText,
                mAuthor,
                mReferenceTime,
                mIsOutgoingMessage,
                mContentCaptureData,
                mContextData);
    }

    @Override
    public String toString() {
        // mText and mAuthor purposefully omitted to prevent accidentally logging potentially
        // sensitive data.
        return "ChatMessageData{"
                + "mReferenceTime="
                + mReferenceTime
                + ", mIsOutgoingMessage="
                + mIsOutgoingMessage
                + ", mContentCaptureData="
                + mContentCaptureData
                + ", mContextData="
                + mContextData
                + "}";
    }

    /**
     * Converts a {@link ChatMessageData} containing {@link ChatMessageContentCaptureData} to one
     * containing {@link ChatMessageContextData}.
     */
    @Hide
    @NonNull
    public ChatMessageData toContextMessageData() {
        return new ChatMessageData(
                mText,
                mAuthor,
                mReferenceTime,
                mIsOutgoingMessage,
                mContentCaptureData != null
                        ? ChatMessageContextData.fromChatMessageContentCaptureData(
                                mContentCaptureData)
                        : null);
    }

    /**
     * Converts a {@link ChatMessageData} containing {@link ChatMessageContextData}
     * to one containing {@link ChatMessageContentCaptureData}.
     */
    @Hide
    @NonNull
    public ChatMessageData toContentCaptureMessageData() {
        return new ChatMessageData(
                mText,
                mAuthor,
                mReferenceTime,
                mIsOutgoingMessage,
                mContextData != null
                        ? mContextData.toChatMessageContentCaptureData()
                        : null);
    }

    /** Builder for {@link ChatMessageData}. */
    public static final class Builder {
        private @Nullable String mText;
        private @Nullable String mAuthor;
        private @Nullable Instant mReferenceTime;
        private @Nullable Boolean mIsOutgoingMessage;
        private @Nullable String mContentDescription;
        private @Nullable ChatMessageContentCaptureData mContentCaptureData;
        private @Nullable ChatMessageContextData mContextData;

        public Builder() {}

        /** Sets whether this is an outgoing message. */
        @NonNull
        public Builder setOutgoingMessage(boolean isOutgoingMessage) {
            mIsOutgoingMessage = isOutgoingMessage;
            return this;
        }

        /** Sets the text of the message. */
        @NonNull
        public Builder setText(@NonNull String text) {
            mText = requireNonNull(text);
            return this;
        }

        /** Sets the author of the message. */
        @NonNull
        public Builder setAuthor(@NonNull String author) {
            mAuthor = requireNonNull(author);
            return this;
        }

        /**
         * Sets the timestamp of when the message was sent or received.
         *
         * <p>If originating from the Content Capture API, this timestamp represents when the
         * message content was detected by content capture.
         */
        @Hide
        @NonNull
        public Builder setReferenceTime(@NonNull Instant referenceTime) {
            mReferenceTime = requireNonNull(referenceTime);
            return this;
        }

        /**
         * Sets the timestamp of when the message was sent or received in milliseconds since epoch.
         *
         * <p>If originating from the Content Capture API, this timestamp represents when the
         * message content was detected by content capture.
         */
        @NonNull
        public Builder setReferenceTimeMillis(long referenceTimeMillis) {
            mReferenceTime = Instant.ofEpochMilli(referenceTimeMillis);
            return this;
        }

        /**
         * Sets the content capture metadata associated with this message.
         *
         */
        @Hide
        @NonNull
        public Builder setContentCaptureData(
                @NonNull ChatMessageContentCaptureData contentCaptureData) {
            mContentCaptureData = requireNonNull(contentCaptureData);
            return this;
        }

        /** Sets the context metadata associated with this message. */
        @NonNull
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public Builder setContextData(
                @NonNull ChatMessageContextData contextData) {
            mContextData = requireNonNull(contextData);
            return this;
        }

        /** Builds the {@link ChatMessageData}. */
        @NonNull
        public ChatMessageData build() {
            return new ChatMessageData(
                    requireNonNull(mText),
                    requireNonNull(mAuthor),
                    requireNonNull(mReferenceTime),
                    requireNonNull(mIsOutgoingMessage),
                    mContentCaptureData,
                    mContextData);
        }
    }

    public static final @NonNull Creator<ChatMessageData> CREATOR =
            new Creator<>() {
                @Override
                public ChatMessageData createFromParcel(Parcel in) {
                    return new ChatMessageData(in);
                }

                @Override
                public ChatMessageData[] newArray(int size) {
                    return new ChatMessageData[size];
                }
            };
}
