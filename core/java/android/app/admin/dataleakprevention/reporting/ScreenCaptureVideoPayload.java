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

package android.app.admin.dataleakprevention.reporting;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Audited payload identifying real-time surfaces monitored continuously via screen recording or
 * sharing events.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class ScreenCaptureVideoPayload implements Payload {
    /** Session event type unspecified. */
    public static final int SESSION_EVENT_TYPE_UNSPECIFIED = 0;

    /** Session event type start. */
    public static final int SESSION_EVENT_TYPE_START = 1;

    /**
     * Indicates that the screen capture session state has changed.
     *
     * <p>This event is reported when managed windows of interest to the admin either appear on or
     * disappear from the screen.
     */
    public static final int SESSION_EVENT_TYPE_UPDATE = 2;

    /** Session event type stop. */
    public static final int SESSION_EVENT_TYPE_STOP = 3;

    @IntDef(
            prefix = {"SESSION_EVENT_TYPE_"},
            value = {
                SESSION_EVENT_TYPE_UNSPECIFIED,
                SESSION_EVENT_TYPE_START,
                SESSION_EVENT_TYPE_UPDATE,
                SESSION_EVENT_TYPE_STOP
            })
    @android.annotation.SuppressLint("PublicTypedef")
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface SessionEventType {}

    private final @NonNull List<ScreenCaptureItem> mItems;
    private final @SessionEventType int mEventType;
    private final @Nullable String mSessionId;

    private ScreenCaptureVideoPayload(@NonNull Builder builder) {
        mItems = builder.mItems;
        mEventType = builder.mEventType;
        mSessionId = builder.mSessionId;
    }

    /**
     * Returns the current active inventory of rendered windows captured within this frame of the
     * session.
     */
    public @NonNull List<ScreenCaptureItem> getItems() {
        return mItems;
    }

    /**
     * Returns the lifecycle stage of the video recording session (e.g. startup, when new windows
     * show up or close, conclusion).
     */
    public @SessionEventType int getEventType() {
        return mEventType;
    }

    /**
     * Returns a unique token correlating all lifecycle frames of a continuous screen recording back
     * to one session.
     */
    public @Nullable String getSessionId() {
        return mSessionId;
    }

    @Override
    public String toString() {
        String eventTypeStr = "UNKNOWN";
        if (mEventType == SESSION_EVENT_TYPE_UNSPECIFIED) {
            eventTypeStr = "UNSPECIFIED";
        } else if (mEventType == SESSION_EVENT_TYPE_START) {
            eventTypeStr = "START";
        } else if (mEventType == SESSION_EVENT_TYPE_UPDATE) {
            eventTypeStr = "UPDATE";
        } else if (mEventType == SESSION_EVENT_TYPE_STOP) {
            eventTypeStr = "STOP";
        }
        return "ScreenCaptureVideoPayload { "
                + "items = "
                + mItems
                + ", eventType = "
                + eventTypeStr
                + ", sessionId = "
                + mSessionId
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ScreenCaptureVideoPayload that = (ScreenCaptureVideoPayload) o;
        return Objects.equals(mItems, that.mItems)
                && mEventType == that.mEventType
                && Objects.equals(mSessionId, that.mSessionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mItems, mEventType, mSessionId);
    }

    /** Builder for {@link ScreenCaptureVideoPayload}. */
    @Hide
    public static final class Builder {
        private List<ScreenCaptureItem> mItems = new ArrayList<>();
        private @SessionEventType int mEventType = SESSION_EVENT_TYPE_UNSPECIFIED;
        private @Nullable String mSessionId;

        /** Sets the list of screen capture items. */
        public @NonNull Builder setItems(@NonNull List<ScreenCaptureItem> items) {
            mItems = Collections.unmodifiableList(new ArrayList<>(items));
            return this;
        }

        /** Sets the session event type. */
        public @NonNull Builder setEventType(@SessionEventType int type) {
            mEventType = type;
            return this;
        }

        /** Sets the session ID. */
        public @NonNull Builder setSessionId(@Nullable String sessionId) {
            mSessionId = sessionId;
            return this;
        }

        /** Builds the ScreenCaptureVideoPayload. */
        public @NonNull ScreenCaptureVideoPayload build() {
            if (mEventType == SESSION_EVENT_TYPE_UNSPECIFIED) {
                throw new IllegalArgumentException("Session event type must be set");
            }
            return new ScreenCaptureVideoPayload(this);
        }
    }
}
