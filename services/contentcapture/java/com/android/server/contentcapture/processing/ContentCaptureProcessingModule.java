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
package com.android.server.contentcapture.processing;

import android.annotation.NonNull;
import android.os.Handler;

/** An abstract base class for content processing modules. */
public abstract class ContentCaptureProcessingModule {
    /** Callback for the module to send hints to the service. */
    public interface HintCallback {
        void sendHint(@NonNull TargetedHint hint);

        void sendHints(@NonNull java.util.List<TargetedHint> hints);
    }

    private final Handler mHandler;
    private final HintCallback mHintCallback;

    public ContentCaptureProcessingModule(
            @NonNull Handler handler, @NonNull HintCallback hintCallback) {
        mHandler = handler;
        mHintCallback = hintCallback;
    }

    @NonNull
    protected Handler getHandler() {
        return mHandler;
    }

    protected void sendHint(@NonNull TargetedHint hint) {
        mHintCallback.sendHint(hint);
    }

    protected void sendHints(@NonNull java.util.List<TargetedHint> hints) {
        mHintCallback.sendHints(hints);
    }

    public abstract void onSessionStarted(
            @NonNull ContentCaptureProcessingSessionMetadata metadata);

    public abstract void processEvent(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.view.contentcapture.ContentCaptureEvent event,
            @NonNull VisualHierarchy visualHierarchy);

    public abstract void onDataRemovalRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.view.contentcapture.DataRemovalRequest request);

    public abstract void onActivitySnapshotRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.service.contentcapture.SnapshotData snapshotData);

    /**
     * Called for activity lifecycle events. These events are system-wide, not tied to a specific
     * Content Capture session, and are not filtered by the Content Capture allowlist.
     */
    public abstract void onActivityLifecycleEvent(
            @NonNull android.service.contentcapture.ActivityEvent event);

    public abstract void onSessionFinished(
            @NonNull ContentCaptureProcessingSessionMetadata metadata);
}
