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

package com.android.server.contentcapture.processing.modules.conversation.state;

import android.annotation.Nullable;
import android.app.assist.ActivityId;
import android.graphics.Insets;
import android.view.autofill.AutofillId;
import android.view.contentcapture.ContentCaptureEvent;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;

/** Wraps a Content Capture event and session metadata for processing. */
public final class UpdateEvent {

    private final ContentCaptureProcessingSessionMetadata mMetadata;
    private final ContentCaptureEvent mEvent;

    /**
     * Constructs a new UpdateEvent.
     *
     * @param metadata The processing session metadata.
     * @param event The underlying ContentCaptureEvent.
     */
    public UpdateEvent(
            ContentCaptureProcessingSessionMetadata metadata, ContentCaptureEvent event) {
        this.mMetadata = metadata;
        this.mEvent = event;
    }

    /** Returns the type of the underlying ContentCaptureEvent, or -1 if the event is null. */
    public int getType() {
        return mEvent != null ? mEvent.getType() : -1;
    }

    /** Returns whether the given event type is a session-level event. */
    public static boolean isSessionEvent(int type) {
        return type == ContentCaptureEvent.TYPE_SESSION_STARTED
                || type == ContentCaptureEvent.TYPE_SESSION_RESUMED
                || type == ContentCaptureEvent.TYPE_SESSION_PAUSED
                || type == ContentCaptureEvent.TYPE_SESSION_FINISHED
                || type == ContentCaptureEvent.TYPE_SESSION_FLUSH;
    }

    /** Returns the autofill ID associated with this event, if any. */
    @Nullable
    public AutofillId getAutofillId() {
        if (mEvent == null) {
            return null;
        }
        AutofillId id = mEvent.getId();
        if (id == null && mEvent.getViewNode() != null) {
            id = mEvent.getViewNode().getAutofillId();
        }
        return id;
    }

    /** Returns the event timestamp in milliseconds, or 0 if the event is null. */
    public long getTimestampMillis() {
        return mEvent != null ? mEvent.getEventTime() : 0;
    }

    /** Returns the ActivityId from the session metadata context, if available. */
    @Nullable
    public ActivityId getActivityId() {
        return mMetadata != null && mMetadata.context != null
                ? mMetadata.context.getActivityId()
                : null;
    }

    /** Returns the Insets associated with the event, if any. */
    @Nullable
    public Insets getInsets() {
        return mEvent != null ? mEvent.getInsets() : null;
    }
}
