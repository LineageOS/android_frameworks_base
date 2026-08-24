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

package com.android.extensions.safetyevaluator.events;

import android.annotation.CallSuper;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SuppressLint;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SharedMemory;
import android.os.SystemClock;

import com.android.extensions.safetyevaluator.SafetyEvaluationScope;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;
import java.util.UUID;

/**
 * Abstract base class for strongly-typed multi-modal evaluation events dispatched down a {@link
 * SafetyEvaluationScope}.
 *
 * <p>Concrete final subclasses embody specific operational occurrences across the OS and directly
 * hold native zero-copy OS memory handles (like {@link SharedMemory} or {@link
 * android.hardware.HardwareBuffer}).
 *
 * <h3>Resource Lifecycle & Memory Ownership</h3>
 *
 * <p>Implements {@link AutoCloseable} to define cascading resource release across all enclosed
 * zero-copy memory handles. Under the <b>Caller-Ownership</b> model, the client retaining the
 * original {@link SafetyEvent} instance maintains full sovereignty over its memory handles without
 * unexpected destruction during dispatch.
 *
 * <p>Server and evaluator processes receive their own unparceled kernel descriptors over Binder IPC
 * and automatically release them upon evaluation completion.
 */
@SuppressLint("ParcelNotFinal")
public abstract class SafetyEvent implements AutoCloseable, Parcelable {

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        EVENT_TYPE_UNSPECIFIED,
        EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST,
        EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE,
        EVENT_TYPE_SESSION_CREATE,
        EVENT_TYPE_SESSION_UPDATE,
    })
    public @interface EventType {}

    /** Unspecified event type. */
    public static final int EVENT_TYPE_UNSPECIFIED = 0;

    // --- AppFunctions Range (2000 - 2999) ---

    /** Event type for {@link ExecuteAppFunctionRequestSafetyEvent}. */
    public static final int EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST = 2000;

    /** Event type for {@link ExecuteAppFunctionResponseSafetyEvent}. */
    public static final int EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE = 2001;

    // --- AppInteraction Session Range (3000 - 3999) ---

    /** Event type for {@link AppInteractionSessionCreateSafetyEvent}. */
    public static final int EVENT_TYPE_SESSION_CREATE = 3000;

    /** Event type for {@link AppInteractionSessionUpdateSafetyEvent}. */
    public static final int EVENT_TYPE_SESSION_UPDATE = 3001;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            flag = true,
            value = {FLAG_NONE, FLAG_DEBUG})
    public @interface EventFlags {}

    /** No special flags set. */
    public static final int FLAG_NONE = 0;

    /** Enables detailed evaluation debugging and telemetry trace logging. */
    public static final int FLAG_DEBUG = 1 << 0;

    private final String mEventId;
    private final long mTimestampNanos;
    @EventType private final int mEventType;
    @EventFlags private final int mFlags;

    SafetyEvent(
            @NonNull String eventId,
            long timestampNanos,
            @EventType int eventType,
            @EventFlags int flags) {
        this.mEventId = Objects.requireNonNull(eventId);
        this.mTimestampNanos = timestampNanos;
        this.mEventType = eventType;
        this.mFlags = flags;
    }

    SafetyEvent(@NonNull Parcel in, @EventType int eventType) {
        this.mEventType = eventType;
        String eventId = in.readString8();
        this.mEventId = eventId != null ? eventId : UUID.randomUUID().toString();
        this.mTimestampNanos = in.readLong();
        this.mFlags = in.readInt();
    }

    /** Returns the unique identifier for this specific event instance. */
    @NonNull
    public final String getEventId() {
        return mEventId;
    }

    /** Returns the monotonic timestamp (nanoseconds) when this event was originated. */
    public final long getTimestampNanos() {
        return mTimestampNanos;
    }

    /** Returns the {@link EventType} integer classification of this event. */
    @EventType
    public final int getEventType() {
        return mEventType;
    }

    /** Returns the execution flags bitmask. */
    @EventFlags
    public final int getFlags() {
        return mFlags;
    }

    @Override
    public abstract int describeContents();

    @Override
    @CallSuper
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mEventType);
        dest.writeString8(mEventId);
        dest.writeLong(mTimestampNanos);
        dest.writeInt(mFlags);
    }

    @NonNull
    public static final Parcelable.Creator<SafetyEvent> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public SafetyEvent createFromParcel(Parcel in) {
                    int eventType = in.readInt();
                    switch (eventType) {
                        case EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST:
                            return ExecuteAppFunctionRequestSafetyEvent.createFromParcelBody(in);
                        case EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE:
                            return ExecuteAppFunctionResponseSafetyEvent.createFromParcelBody(in);
                        case EVENT_TYPE_SESSION_CREATE:
                            return AppInteractionSessionCreateSafetyEvent.createFromParcelBody(in);
                        case EVENT_TYPE_SESSION_UPDATE:
                            return AppInteractionSessionUpdateSafetyEvent.createFromParcelBody(in);
                        default:
                            throw new IllegalArgumentException(
                                    "Unknown SafetyEvent classification type: " + eventType);
                    }
                }

                @Override
                public SafetyEvent[] newArray(int size) {
                    return new SafetyEvent[size];
                }
            };

    /**
     * Idempotently cascades closure across all enclosed native zero-copy memory descriptors.
     * Guaranteed safe against repeated invocations by evaluators or platform safety net sweeps.
     */
    @Override
    public abstract void close();

    /**
     * Base builder for constructing {@link SafetyEvent} instances.
     *
     * @param <T> The concrete builder type for fluent method chaining.
     */
    @Hide
    public abstract static class Builder<T extends Builder<T>> {
        String mEventId = UUID.randomUUID().toString();
        long mTimestampNanos = SystemClock.elapsedRealtimeNanos();
        @EventFlags int mFlags = FLAG_NONE;

        Builder() {}

        @SuppressWarnings("unchecked")
        T self() {
            return (T) this;
        }

        /** Sets the unique string identifier for this event. */
        @NonNull
        public T setEventId(@NonNull String eventId) {
            this.mEventId = Objects.requireNonNull(eventId);
            return self();
        }

        /** Sets the event creation timestamp in nanoseconds since boot. */
        @NonNull
        public T setTimestampNanos(long timestampNanos) {
            this.mTimestampNanos = timestampNanos;
            return self();
        }

        /** Sets the bitmask flags for this event. */
        @NonNull
        public T setFlags(@EventFlags int flags) {
            this.mFlags = flags;
            return self();
        }

        /** Adds bitmask flags to this event. */
        @NonNull
        public T addFlags(@EventFlags int flags) {
            this.mFlags |= flags;
            return self();
        }

        /** Builds and returns the concrete {@link SafetyEvent} instance. */
        @NonNull
        public abstract SafetyEvent build();
    }
}

