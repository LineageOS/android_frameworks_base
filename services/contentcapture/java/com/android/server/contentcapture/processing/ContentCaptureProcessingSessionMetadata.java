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

import android.annotation.Nullable;
import android.view.contentcapture.ContentCaptureContext;
import android.annotation.NonNull;
import com.android.server.contentcapture.ContentCaptureProcessingRuleSet;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** A class to wrap session-specific metadata for passing to modules. */
public class ContentCaptureProcessingSessionMetadata {
    public final int sessionId;
    @Nullable public final ContentCaptureContext context;
    @NonNull public final List<ContentCaptureProcessingRuleSet> ruleSets;

    public ContentCaptureProcessingSessionMetadata(
            int sessionId, @Nullable ContentCaptureContext context) {
        this(sessionId, context, Collections.emptyList());
    }

    public ContentCaptureProcessingSessionMetadata(
            int sessionId,
            @Nullable ContentCaptureContext context,
            @NonNull List<ContentCaptureProcessingRuleSet> ruleSets) {
        this.sessionId = sessionId;
        this.context = context;
        this.ruleSets = List.copyOf(Objects.requireNonNull(ruleSets));
    }
}
