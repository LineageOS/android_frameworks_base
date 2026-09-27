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
import android.annotation.SystemApi;
import android.app.personalcontext.Token;
import android.app.personalcontext.hint.ConversationEvent.ConversationUpdateEvent;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * A hint that contains a conversation-related event.
 *
 * <p>The data encapsulated in this hint represents the state of a conversation from on-screen
 * content, primarily from messaging applications. It captures messages and metadata at a specific
 * moment.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class ConversationHint extends ContextHint {
    private static final String KEY_CONVERSATION_EVENT = "key_conversation_event";
    private final ConversationEvent mConversationEvent;

    /**
     * Creates an instance of {@link ConversationHint} with the {@link ConversationEvent} contained
     * in the hint.
     */
    public ConversationHint(@NonNull ConversationEvent conversationEvent) {
        this(new ConstructorParams.Builder().build(), conversationEvent);
    }

    @Hide
    ConversationHint(
            @NonNull ConstructorParams baseParams, @NonNull ConversationEvent conversationEvent) {
        super(baseParams);
        mConversationEvent = requireNonNull(conversationEvent);
    }

    /** Internal constructor only for use by {@link ContextHint#createHintFromBundle(Bundle)}. */
    @Hide
    ConversationHint(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        this(
                baseParams,
                ConversationEvent.fromBundle(
                        requireNonNull(
                                bundle.getBundle(KEY_CONVERSATION_EVENT),
                                "Bundle must contain conversation event")));
    }

    /** Internal constructor only for use by {@link ContextHint#readFromParcel}. */
    @Hide
    ConversationHint(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(baseParams, ConversationEvent.readFromParcel(src));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
        mConversationEvent.writeToParcel(dest, flags);
    }

    @Override
    @HintType
    int getHintType() {
        return HINT_TYPE_CONVERSATION;
    }

    /** Returns the {@link ConversationEvent} contained in this hint. */
    @NonNull
    public ConversationEvent getConversationEvent() {
        return mConversationEvent;
    }

    @Hide
    @Nullable
    @Override
    public String getSourcePackageName() {
        if (mConversationEvent instanceof ConversationUpdateEvent updateEvent) {
            return updateEvent.getConversationData().getComponentName().getPackageName();
        }
        return null;
    }

    @Hide
    @Override
    public void writeToSignatureParcel(@NonNull Parcel dest) {
        mConversationEvent.writeToSignatureParcel(dest);
    }

    @NonNull
    @Override
    Bundle toBundleImpl() {
        final Bundle bundle = new Bundle();
        bundle.putBundle(KEY_CONVERSATION_EVENT, mConversationEvent.toBundle());
        return bundle;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ConversationHint)) {
            return false;
        }
        if (!super.equals(o)) {
            return false;
        }
        final ConversationHint that = (ConversationHint) o;
        return Objects.equals(mConversationEvent, that.mConversationEvent);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mConversationEvent);
    }

    @Override
    public String toString() {
        return "ConversationHint{"
                + "mId="
                + getHintId()
                + ", mConversationEvent="
                + mConversationEvent
                + "}";
    }

    /**
     * Converts a {@link ContentCaptureConversationHint} to {@link ConversationHint}.
     */
    @Hide
    @NonNull
    public static ConversationHint fromContentCaptureConversationHint(
            @NonNull ContentCaptureConversationHint contentCaptureHint) {
        return new ConversationHint(
                new ConstructorParams(contentCaptureHint),
                ConversationEvent.fromContentCaptureConversationEvent(
                        contentCaptureHint.getConversationEvent()));
    }

    /**
     * Converts this {@link ConversationHint} to a {@link ContentCaptureConversationHint}.
     */
    @Hide
    @NonNull
    public ContentCaptureConversationHint toContentCaptureConversationHint() {
        return new ContentCaptureConversationHint(
                new ConstructorParams(this),
                mConversationEvent.toContentCaptureConversationEvent());
    }

    /** Builder for {@link ConversationHint}. */
    @Hide
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final ConversationEvent mConversationEvent;

        /**
         * Creates an instance of {@link Builder} with the {@link ConversationEvent} contained in
         * the hint.
         */
        public Builder(@NonNull ConversationEvent conversationEvent) {
            mConversationEvent = requireNonNull(conversationEvent);
        }

        /**
         * Adds a token to the resulting {@link ConversationHint}.
         *
         * @param token the token to add
         */
        @NonNull
        public Builder addToken(@NonNull Token token) {
            mBaseBuilder.addToken(token);
            return this;
        }

        /** Creates the {@link ConversationHint}. */
        @NonNull
        public ConversationHint build() {
            return new ConversationHint(mBaseBuilder.build(), mConversationEvent);
        }
    }
}
