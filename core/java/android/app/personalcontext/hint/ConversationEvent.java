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

import android.annotation.CurrentTimeMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.util.Log;
import android.view.autofill.AutofillId;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.time.Instant;
import java.util.Objects;

/**
 * Base class for conversation-related events.
 *
 * <p>A single {@link ConversationEnterEvent} will always be sent first when an on-device
 * message recognizer begins capturing data about a conversation to be sent to personal
 * context understanders.
 *
 * <p>Afterwards, any number of pairs of {@link ConversationProcessingEvent} followed by
 * {@link ConversationUpdateEvent} may be sent, for the initial update and any subsequent
 * messages sent or received.
 *
 * <p>When the conversation is exited, a single {@link ConversationExitEvent} will be sent,
 * after which no other events will be sent for that conversation.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public abstract class ConversationEvent {
    private static final String TAG = "ConversationEvent";

    private static final String KEY_EVENT_TYPE = "key_event_type";
    private static final String KEY_CONVERSATION_SESSION_ID = "key_conversation_session_id";
    private static final String KEY_CLIENT_EVENT_TIMESTAMP = "key_client_event_timestamp";
    private static final String KEY_TIMESTAMP = "key_timestamp";
    private static final String KEY_EVENT_DATA = "key_event_data";

    /** Indicates an unknown event type. */
    static final int EVENT_TYPE_UNKNOWN = 0;

    /** Indicates a new conversation is visible. Corresponds to {@link ConversationEnterEvent}. */
    static final int EVENT_TYPE_ENTER = 1;

    /**
     * Indicates a conversation is no longer visible. Corresponds to {@link ConversationExitEvent}.
     */
    static final int EVENT_TYPE_EXIT = 2;

    /**
     * Indicates a message in the conversation is being processed. Corresponds to {@link
     * ConversationProcessingEvent}.
     */
    static final int EVENT_TYPE_PROCESSING = 3;

    /**
     * Indicates an update to the conversation data. Corresponds to {@link ConversationUpdateEvent}.
     */
    static final int EVENT_TYPE_UPDATE = 4;

    /** Enumeration of conversation event types. */
    @IntDef(
            prefix = {"EVENT_TYPE_"},
            value = {
                EVENT_TYPE_UNKNOWN,
                EVENT_TYPE_ENTER,
                EVENT_TYPE_EXIT,
                EVENT_TYPE_PROCESSING,
                EVENT_TYPE_UPDATE
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface EventType {}

    private final @NonNull String mConversationSessionId;

    /**
     * The timestamp of the event being created in the ACE client invoking the trigger in
     * milliseconds since epoch.
     */
    private final long mClientEventTimestampMillis;

    /** The timestamp of when the relevant event occurred in milliseconds since epoch. */
    private final long mTimestampMillis;

    ConversationEvent(
            @NonNull String conversationSessionId,
            long clientEventTimestampMillis,
            long timestampMillis) {
        mConversationSessionId = requireNonNull(conversationSessionId);
        mClientEventTimestampMillis = clientEventTimestampMillis;
        mTimestampMillis = timestampMillis;
    }

    /**
     * Returns the session ID of the conversation.
     *
     * <p>This is an arbitrary string ID that can be used by the understander to recognize this
     * particular conversation.
     */
    @NonNull
    public String getConversationSessionId() {
        return mConversationSessionId;
    }

    /**
     * Returns the timestamp of the event being created in the ACE client invoking the trigger.
     */
    @Hide
    @NonNull
    public Instant getClientEventTimestamp() {
        return Instant.ofEpochMilli(mClientEventTimestampMillis);
    }

    /**
     * Returns the timestamp of the event being created in the ACE client invoking the trigger in
     * milliseconds since epoch.
     */
    @CurrentTimeMillisLong
    public long getClientEventTimestampMillis() {
        return mClientEventTimestampMillis;
    }

    /**
     * Returns a timestamp of when the relevant event occurred.
     *
     * <p>Subclasses should to override to provide their own documentation on the meaning of the
     * timestamp.
     */
    @Hide
    @NonNull
    public Instant getTimestamp() {
        return Instant.ofEpochMilli(mTimestampMillis);
    }

    /** Returns a timestamp of when the relevant event occurred in milliseconds since epoch. */
    @CurrentTimeMillisLong
    public long getTimestampMillis() {
        return mTimestampMillis;
    }

    /** Returns the {@link EventType} of this conversation event. */
    @EventType
    abstract int getEventType();

    @NonNull
    abstract Bundle toBundleImpl();

    /** Writes the event data to a {@link Bundle}. */
    @Hide
    @NonNull
    public Bundle toBundle() {
        final Bundle bundle = toBundleBase();
        bundle.putBundle(KEY_EVENT_DATA, toBundleImpl());
        return bundle;
    }

    /**
     * Writes this event to a bundle for use by {@link ConversationHint#toBundle()},
     * minus the event data itself, which might contain binders or file descriptors that aren't
     * desired in {@link #writeToSignatureParcel(Parcel)}.
     */
    private Bundle toBundleBase() {
        final Bundle bundle = new Bundle();
        bundle.putInt(KEY_EVENT_TYPE, getEventType());
        bundle.putString(KEY_CONVERSATION_SESSION_ID, mConversationSessionId);
        bundle.putLong(KEY_CLIENT_EVENT_TIMESTAMP, mClientEventTimestampMillis);
        bundle.putLong(KEY_TIMESTAMP, mTimestampMillis);
        return bundle;
    }

    /**
     * Writes marshallable data used to sign and verify the data contained in this event.
     *
     * <p>This should be overridden by subclasses if their data contains any binders or file
     * descriptors, as these are not marshallable.
     *
     * @see ContextHint#writeToSignatureParcel(Parcel)
     */
    void writeToSignatureParcelImpl(@NonNull Parcel dest) {
        dest.writeBundle(toBundleImpl());
    }

    void writeToParcelImpl(Parcel dest, int flags) {}

    /** Writes the event data to a {@link Parcel}. */
    final void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(getEventType());
        dest.writeString8(mConversationSessionId);
        dest.writeLong(mClientEventTimestampMillis);
        dest.writeLong(mTimestampMillis);
        writeToParcelImpl(dest, flags);
    }

    final void writeToSignatureParcel(@NonNull Parcel dest) {
        if (Flags.hintSerializationByParcel()) {
            dest.writeInt(getEventType());
            dest.writeString8(mConversationSessionId);
            dest.writeLong(mClientEventTimestampMillis);
            dest.writeLong(mTimestampMillis);
        } else {
            dest.writeBundle(toBundleBase());
        }
        writeToSignatureParcelImpl(dest);
    }

    static ConversationEvent readFromParcel(Parcel src) {
        final int eventType = src.readInt();
        final String conversationSessionId = requireNonNull(src.readString8());
        final long clientEventTimestampMillis = src.readLong();
        final long timestampMillis = src.readLong();

        return switch (eventType) {
            case EVENT_TYPE_ENTER ->
                    new ConversationEnterEvent(
                            conversationSessionId, clientEventTimestampMillis, timestampMillis);
            case EVENT_TYPE_EXIT ->
                    new ConversationExitEvent(
                            conversationSessionId, clientEventTimestampMillis, timestampMillis);
            case EVENT_TYPE_PROCESSING ->
                    new ConversationProcessingEvent(
                            conversationSessionId,
                            clientEventTimestampMillis,
                            timestampMillis,
                            src);
            case EVENT_TYPE_UPDATE ->
                    new ConversationUpdateEvent(
                            conversationSessionId,
                            clientEventTimestampMillis,
                            timestampMillis,
                            src);
            default -> {
                Log.wtf(TAG, "Unknown event type: " + eventType);
                yield new ConversationEvent(
                        conversationSessionId, clientEventTimestampMillis, timestampMillis) {
                    @Override
                    int getEventType() {
                        return EVENT_TYPE_UNKNOWN;
                    }

                    @NonNull
                    @Override
                    Bundle toBundleImpl() {
                        return new Bundle();
                    }
                };
            }
        };
    }

    /**
     * Unbundles a conversation event into the correct subclass of event based on the event type.
     */
    @Hide
    @NonNull
    public static ConversationEvent fromBundle(@NonNull Bundle bundle) {
        final int eventType = bundle.getInt(KEY_EVENT_TYPE);
        final String conversationSessionId = bundle.getString(KEY_CONVERSATION_SESSION_ID);
        final long clientEventTimestampMillis = bundle.getLong(KEY_CLIENT_EVENT_TIMESTAMP);
        final long timestampMillis = bundle.getLong(KEY_TIMESTAMP);
        final Bundle eventData = bundle.getBundle(KEY_EVENT_DATA);
        requireNonNull(eventData);
        requireNonNull(conversationSessionId);

        return switch (eventType) {
            case EVENT_TYPE_ENTER ->
                    new ConversationEnterEvent(
                            conversationSessionId, clientEventTimestampMillis, timestampMillis);
            case EVENT_TYPE_EXIT ->
                    new ConversationExitEvent(
                            conversationSessionId, clientEventTimestampMillis, timestampMillis);
            case EVENT_TYPE_PROCESSING ->
                    new ConversationProcessingEvent(
                            conversationSessionId,
                            clientEventTimestampMillis,
                            timestampMillis,
                            eventData);
            case EVENT_TYPE_UPDATE ->
                    new ConversationUpdateEvent(
                            conversationSessionId,
                            clientEventTimestampMillis,
                            timestampMillis,
                            eventData);
            default -> {
                Log.wtf(TAG, "Unknown event type: " + eventType);
                yield new ConversationEvent(
                        conversationSessionId, clientEventTimestampMillis, timestampMillis) {
                    @Override
                    int getEventType() {
                        return EVENT_TYPE_UNKNOWN;
                    }

                    @NonNull
                    @Override
                    Bundle toBundleImpl() {
                        return new Bundle();
                    }
                };
            }
        };
    }

    /**
     * An event representing a new conversation being visible on the screen.
     *
     * <p>This event is sent once when the user enters a conversation and will be the first event
     * for the conversation.
     */
    public static final class ConversationEnterEvent extends ConversationEvent {
        /**
         * Creates a new {@link ConversationEnterEvent}.
         *
         * @param conversationSessionId the session ID of the conversation
         * @param clientEventTimestampMillis the timestamp of the event being
         *     created in the ACE client.
         * @param timestampMillis the timestamp when the Device Intelligence
         *     detected the conversation was entered
         */
        public ConversationEnterEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
        }

        /**
         * Creates a new {@link ConversationEnterEvent} using {@link Instant} timestamps.
         */
        @Hide
        public ConversationEnterEvent(
                @NonNull String conversationSessionId,
                @NonNull Instant clientEventTimestamp,
                @NonNull Instant timestamp) {
            super(
                    conversationSessionId,
                    clientEventTimestamp.toEpochMilli(),
                    timestamp.toEpochMilli());
        }

        /**
         * Returns the timestamp when the conversation was entered.
         */
        @Override
        @Hide
        @NonNull
        public Instant getTimestamp() {
            return super.getTimestamp();
        }

        /**
         * Returns the timestamp when the conversation was entered in milliseconds since epoch.
         */
        @Override
        @CurrentTimeMillisLong
        public long getTimestampMillis() {
            return super.getTimestampMillis();
        }

        @Override
        int getEventType() {
            return EVENT_TYPE_ENTER;
        }

        @NonNull
        @Override
        Bundle toBundleImpl() {
            return new Bundle();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConversationEnterEvent)) return false;
            ConversationEnterEvent that = (ConversationEnterEvent) o;
            return Objects.equals(getConversationSessionId(), that.getConversationSessionId())
                    && Objects.equals(getClientEventTimestamp(), that.getClientEventTimestamp())
                    && Objects.equals(getTimestamp(), that.getTimestamp());
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    getEventType(),
                    getConversationSessionId(),
                    getClientEventTimestamp(),
                    getTimestamp());
        }

        @Override
        public String toString() {
            return "ConversationEnterEvent{"
                    + "mConversationSessionId='"
                    + getConversationSessionId()
                    + "',"
                    + " mClientEventTimestamp="
                    + getClientEventTimestamp()
                    + ", mTimestamp="
                    + getTimestamp()
                    + '}';
        }
    }

    /**
     * An event representing a conversation not being visible on the screen anymore.
     *
     * <p>This event is the final event sent when a user exits a conversation, after which no other
     * events will be sent.
     */
    public static final class ConversationExitEvent extends ConversationEvent {
        /**
         * Creates a new {@link ConversationExitEvent}.
         *
         * @param conversationSessionId the session ID of the conversation
         * @param clientEventTimestampMillis the timestamp of the event being
         *     created in the ACE client
         * @param timestampMillis the timestamp when the Device Intelligence
         *     detected the conversation was exited
         */
        public ConversationExitEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
        }

        /**
         * Creates a new {@link ConversationExitEvent} using {@link Instant} timestamps.
         */
        @Hide
        public ConversationExitEvent(
                @NonNull String conversationSessionId,
                @NonNull Instant clientEventTimestamp,
                @NonNull Instant timestamp) {
            super(
                    conversationSessionId,
                    clientEventTimestamp.toEpochMilli(),
                    timestamp.toEpochMilli());
        }

        @Override
        int getEventType() {
            return EVENT_TYPE_EXIT;
        }

        /**
         * Returns the timestamp when the conversation was exited.
         *
         * <p>If the event is from Content Capture, this is the timestamp when System Intelligence
         * detected the conversation was exited.
         */
        @Override
        @Hide
        @NonNull
        public Instant getTimestamp() {
            return super.getTimestamp();
        }

        /**
         * Returns the timestamp when the conversation was exited in milliseconds since epoch.
         */
        @Override
        @CurrentTimeMillisLong
        public long getTimestampMillis() {
            return super.getTimestampMillis();
        }

        @NonNull
        @Override
        Bundle toBundleImpl() {
            return new Bundle();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConversationExitEvent)) return false;
            ConversationExitEvent that = (ConversationExitEvent) o;
            return Objects.equals(getConversationSessionId(), that.getConversationSessionId())
                    && Objects.equals(getClientEventTimestamp(), that.getClientEventTimestamp())
                    && Objects.equals(getTimestamp(), that.getTimestamp());
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    getEventType(),
                    getConversationSessionId(),
                    getClientEventTimestamp(),
                    getTimestamp());
        }

        @Override
        public String toString() {
            return "ConversationExitEvent{"
                    + "mConversationSessionId='"
                    + getConversationSessionId()
                    + "',"
                    + " mClientEventTimestamp="
                    + getClientEventTimestamp()
                    + ", mTimestamp="
                    + getTimestamp()
                    + '}';
        }
    }

    /**
     * An event representing a message from a conversation on screen being processed.
     *
     * <p>This event is sent after the conversation is first entered and anytime a new message is
     * sent or received. After this event, a {@link ConversationUpdateEvent} will be sent.
     */
    public static final class ConversationProcessingEvent extends
            ConversationEvent {
        private static final String KEY_MESSAGE_AUTOFILL_ID = "key_message_autofill_id";

        private final @NonNull AutofillId mMessageAutofillId;

        /**
         * Creates a new {@link ConversationProcessingEvent}.
         *
         * @param conversationSessionId the session ID of the conversation
         * @param clientEventTimestampMillis the timestamp of the event being
         *     created in the ACE client
         * @param timestampMillis the timestamp when the Device Intelligence
         *     detected the conversation was being processed
         * @param messageAutofillId the autofill id of the message being processed
         */
        public ConversationProcessingEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull AutofillId messageAutofillId) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mMessageAutofillId = messageAutofillId;
        }

        /**
         * Creates a new {@link ConversationProcessingEvent} using {@link Instant} timestamps.
         */
        @Hide
        public ConversationProcessingEvent(
                @NonNull String conversationSessionId,
                @NonNull Instant clientEventTimestamp,
                @NonNull Instant timestamp,
                @NonNull AutofillId messageAutofillId) {
            super(
                    conversationSessionId,
                    clientEventTimestamp.toEpochMilli(),
                    timestamp.toEpochMilli());
            mMessageAutofillId = messageAutofillId;
        }

        ConversationProcessingEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull Bundle bundle) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mMessageAutofillId = bundle.getParcelable(KEY_MESSAGE_AUTOFILL_ID, AutofillId.class);
        }

        ConversationProcessingEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull Parcel src) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mMessageAutofillId = src.readParcelable(null, AutofillId.class);
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mMessageAutofillId, flags);
        }

        /**
         * Returns the timestamp when the processing started.
         */
        @Override
        @Hide
        @NonNull
        public Instant getTimestamp() {
            return super.getTimestamp();
        }

        /**
         * Returns the timestamp when the processing started in milliseconds since epoch.
         *
         * <p>This is the timestamp when the conversation was being processed.
         */
        @Override
        @CurrentTimeMillisLong
        public long getTimestampMillis() {
            return super.getTimestampMillis();
        }

        /** Returns the autofill id of the message. */
        @NonNull
        public AutofillId getMessageAutofillId() {
            return mMessageAutofillId;
        }

        @Override
        int getEventType() {
            return EVENT_TYPE_PROCESSING;
        }

        @NonNull
        @Override
        Bundle toBundleImpl() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_MESSAGE_AUTOFILL_ID, mMessageAutofillId);
            return bundle;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConversationProcessingEvent)) return false;
            ConversationProcessingEvent that = (ConversationProcessingEvent) o;
            return Objects.equals(getConversationSessionId(), that.getConversationSessionId())
                    && Objects.equals(getClientEventTimestamp(), that.getClientEventTimestamp())
                    && Objects.equals(getTimestamp(), that.getTimestamp())
                    && Objects.equals(mMessageAutofillId, that.mMessageAutofillId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    getEventType(),
                    getConversationSessionId(),
                    getClientEventTimestamp(),
                    getTimestamp(),
                    mMessageAutofillId);
        }

        @Override
        public String toString() {
            return "ConversationProcessingEvent{"
                    + "mConversationSessionId='"
                    + getConversationSessionId()
                    + "',"
                    + " mClientEventTimestamp="
                    + getClientEventTimestamp()
                    + ", mTimestamp="
                    + getTimestamp()
                    + ", mMessageAutofillId="
                    + mMessageAutofillId
                    + '}';
        }
    }

    /**
     * An event representing an update to the data of a conversation visible on the screen.
     *
     * <p>This event is sent when the initial conversation or updates are processed and will always
     * be preceded by a {@link ConversationProcessingEvent}.
     */
    public static final class ConversationUpdateEvent extends ConversationEvent {
        private static final String KEY_CONVERSATION_DATA = "key_conversation_data";

        private final @NonNull ConversationData mConversationData;

        /**
         * Creates a new {@link ConversationUpdateEvent}.
         *
         * @param conversationSessionId the session ID of the conversation
         * @param clientEventTimestampMillis the timestamp of the event being
         *     created in the ACE client.
         * @param timestampMillis the timestamp when the Device Intelligence
         *     detected the conversation was updated
         * @param conversationData the data of the conversation
         */
        public ConversationUpdateEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull ConversationData conversationData) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mConversationData = conversationData;
        }

        /**
         * Creates a new {@link ConversationUpdateEvent} using {@link Instant} timestamps.
         */
        @Hide
         public ConversationUpdateEvent(
                @NonNull String conversationSessionId,
                @NonNull Instant clientEventTimestamp,
                @NonNull Instant timestamp,
                @NonNull ConversationData conversationData) {
            super(
                    conversationSessionId,
                    clientEventTimestamp.toEpochMilli(),
                    timestamp.toEpochMilli());
            mConversationData = conversationData;
        }

        ConversationUpdateEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull Bundle bundle) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mConversationData = bundle.getParcelable(KEY_CONVERSATION_DATA, ConversationData.class);
        }

        ConversationUpdateEvent(
                @NonNull String conversationSessionId,
                long clientEventTimestampMillis,
                long timestampMillis,
                @NonNull Parcel src) {
            super(conversationSessionId, clientEventTimestampMillis, timestampMillis);
            mConversationData = src.readParcelable(null, ConversationData.class);
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mConversationData, flags);
        }

        /** Returns the data of the conversation. */
        @NonNull
        public ConversationData getConversationData() {
            return mConversationData;
        }

        /**
         * Returns the timestamp when the conversation was updated.
         *
         * <p>This is the timestamp when System Intelligence
         * detected the conversation was updated.
         */
        @Override
        @Hide
        @NonNull
        public Instant getTimestamp() {
            return super.getTimestamp();
        }

        /**
         * Returns the timestamp when the conversation was updated in milliseconds since epoch.
         *
         * <p>This is the timestamp when System Intelligence
         * detected the conversation was updated.
         */
        @Override
        @CurrentTimeMillisLong
        public long getTimestampMillis() {
            return super.getTimestampMillis();
        }

        @Override
        int getEventType() {
            return EVENT_TYPE_UPDATE;
        }

        @NonNull
        @Override
        Bundle toBundleImpl() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_CONVERSATION_DATA, mConversationData);
            return bundle;
        }

        @Override
        void writeToSignatureParcelImpl(@NonNull Parcel dest) {
            mConversationData.writeToSignatureParcel(dest);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ConversationUpdateEvent)) return false;
            ConversationUpdateEvent that = (ConversationUpdateEvent) o;
            return Objects.equals(getConversationSessionId(), that.getConversationSessionId())
                    && Objects.equals(getClientEventTimestamp(), that.getClientEventTimestamp())
                    && Objects.equals(getTimestamp(), that.getTimestamp())
                    && Objects.equals(mConversationData, that.mConversationData);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    getEventType(),
                    getConversationSessionId(),
                    getClientEventTimestamp(),
                    getTimestamp(),
                    mConversationData);
        }

        @Override
        public String toString() {
            return "ConversationUpdateEvent{"
                    + "mConversationSessionId='"
                    + getConversationSessionId()
                    + "',"
                    + " mClientEventTimestamp="
                    + getClientEventTimestamp()
                    + ", mTimestamp="
                    + getTimestamp()
                    + ", mConversationData="
                    + mConversationData
                    + '}';
        }
    }

    /**
     * Converts a {@link ContentCaptureConversationEvent} to {@link ConversationEvent}.
     */
    @Hide
    @Nullable
    public static ConversationEvent fromContentCaptureConversationEvent(
            @Nullable ContentCaptureConversationEvent event) {
        if (event == null) {
            return null;
        }
        if (event
                instanceof ContentCaptureConversationEvent.ConversationEnterEvent enterEvent) {
            return new ConversationEvent.ConversationEnterEvent(
                    enterEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(enterEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(enterEvent.getTimestampMillis()));
        } else if (event
                instanceof ContentCaptureConversationEvent.ConversationExitEvent exitEvent) {
            return new ConversationEvent.ConversationExitEvent(
                    exitEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(exitEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(exitEvent.getTimestampMillis()));
        } else if (event
                instanceof ContentCaptureConversationEvent.ConversationProcessingEvent procEvent) {
            return new ConversationEvent.ConversationProcessingEvent(
                    procEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(procEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(procEvent.getTimestampMillis()),
                    procEvent.getMessageAutofillId());
        } else if (event
                instanceof ContentCaptureConversationEvent.ConversationUpdateEvent updateEvent) {
            return new ConversationEvent.ConversationUpdateEvent(
                    updateEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(updateEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(updateEvent.getTimestampMillis()),
                    updateEvent.getConversationData().toContextConversationData());
        }
        throw new IllegalArgumentException("Unknown ContentCaptureConversationEvent type: "
                + event.getClass().getCanonicalName());
    }

    /**
     * Converts this {@link ConversationEvent} to a {@link ContentCaptureConversationEvent}.
     */
    @Hide
    @NonNull
    public ContentCaptureConversationEvent toContentCaptureConversationEvent() {
        if (this instanceof ConversationEnterEvent enterEvent) {
            return new ContentCaptureConversationEvent.ConversationEnterEvent(
                    enterEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(enterEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(enterEvent.getTimestampMillis()));
        } else if (this instanceof ConversationExitEvent exitEvent) {
            return new ContentCaptureConversationEvent.ConversationExitEvent(
                    exitEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(exitEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(exitEvent.getTimestampMillis()));
        } else if (this instanceof ConversationProcessingEvent procEvent) {
            return new ContentCaptureConversationEvent.ConversationProcessingEvent(
                    procEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(procEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(procEvent.getTimestampMillis()),
                    procEvent.getMessageAutofillId());
        } else if (this instanceof ConversationUpdateEvent updateEvent) {
            return new ContentCaptureConversationEvent.ConversationUpdateEvent(
                    updateEvent.getConversationSessionId(),
                    Instant.ofEpochMilli(updateEvent.getClientEventTimestampMillis()),
                    Instant.ofEpochMilli(updateEvent.getTimestampMillis()),
                    updateEvent.getConversationData().toContentCaptureConversationData());
        }
        throw new IllegalStateException("Unknown ConversationEvent type: "
                + getClass().getCanonicalName());
    }
}
