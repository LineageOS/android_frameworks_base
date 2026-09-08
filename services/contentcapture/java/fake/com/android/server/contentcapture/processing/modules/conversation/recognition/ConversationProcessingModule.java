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

package com.android.server.contentcapture.processing.modules.conversation.recognition;

import android.annotation.NonNull;
import android.content.Context;
import android.os.Handler;
import android.service.contentcapture.ActivityEvent;
import android.view.contentcapture.ContentCaptureEvent;
import android.view.contentcapture.DataRemovalRequest;

import com.android.server.contentcapture.processing.ContentCaptureProcessingModule;
import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;

public class ConversationProcessingModule extends ContentCaptureProcessingModule {

    public ConversationProcessingModule(
            Context context, @NonNull Handler handler, @NonNull HintCallback hintCallback) {
        super(handler, hintCallback);
    }

    @Override
    public void onSessionStarted(ContentCaptureProcessingSessionMetadata metadata) {
        // No-op stub
    }

    @Override
    public void processEvent(
            ContentCaptureProcessingSessionMetadata metadata,
            ContentCaptureEvent event,
            VisualHierarchy visualHierarchy) {
        // No-op stub
    }

    @Override
    public void onDataRemovalRequest(
            ContentCaptureProcessingSessionMetadata metadata, DataRemovalRequest request) {
        // No-op stub
    }

    @Override
    public void onActivitySnapshotRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.service.contentcapture.SnapshotData snapshotData) {
        // No-op stub
    }

    @Override
    public void onActivityLifecycleEvent(ActivityEvent event) {
        // No-op stub
    }

    @Override
    public void onSessionFinished(@NonNull ContentCaptureProcessingSessionMetadata metadata) {
        // No-op stub
    }
}
