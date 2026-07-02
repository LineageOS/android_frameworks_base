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
import android.annotation.Nullable;
import android.view.contentcapture.ContentCaptureContext;
import android.view.contentcapture.ContentCaptureEvent;
import android.view.contentcapture.ViewNode;
import android.view.autofill.AutofillId;
import android.util.Slog;
import com.android.server.contentcapture.ContentCaptureProcessingRuleSet;
import java.util.List;

/**
 * Represents a session in the Content Capture Processing Service. Holds the view tree
 * (VisualHierarchy) and session metadata.
 */
public class ContentCaptureProcessingSession {
    private static final String TAG = "ContentCaptureProcessingSession";
    private final int mUid;
    private final MutableVisualHierarchy mVisualHierarchy;
    @NonNull private ContentCaptureProcessingSessionMetadata mMetadata;

    public ContentCaptureProcessingSession(
            int sessionId,
            int uid,
            @Nullable ContentCaptureContext context,
            @NonNull List<ContentCaptureProcessingRuleSet> ruleSets) {
        mUid = uid;
        mMetadata = new ContentCaptureProcessingSessionMetadata(sessionId, context, ruleSets);
        mVisualHierarchy = new MutableVisualHierarchy();
    }

    public int getSessionId() {
        return mMetadata.sessionId;
    }

    public int getUid() {
        return mUid;
    }

    @Nullable
    public ContentCaptureContext getContext() {
        return mMetadata.context;
    }

    public void setContext(@Nullable ContentCaptureContext context) {
        mMetadata =
                new ContentCaptureProcessingSessionMetadata(
                        mMetadata.sessionId, context, mMetadata.ruleSets);
    }

    @NonNull
    public ContentCaptureProcessingSessionMetadata getMetadata() {
        return mMetadata;
    }

    @NonNull
    public VisualHierarchy getVisualHierarchy() {
        return mVisualHierarchy;
    }

    public void processEvent(@NonNull ContentCaptureEvent event) {
        int type = event.getType();
        long timestamp = event.getEventTime();
        switch (type) {
            case ContentCaptureEvent.TYPE_VIEW_APPEARED:
                {
                    ViewNode viewNode = event.getViewNode();
                    if (viewNode == null) {
                        Slog.w(TAG, "Capture event has no associated view node");
                        break;
                    }
                    AutofillId autofillId = viewNode.getAutofillId();
                    if (autofillId == null) {
                        Slog.w(TAG, "Capture event has no associated autofill id");
                        break;
                    }
                    AutofillId parentId = viewNode.getParentAutofillId();
                    VisualPropertySet properties =
                            new VisualPropertySetWrapper(viewNode, timestamp);
                    String text = viewNode.getText() != null ? viewNode.getText().toString() : null;
                    mVisualHierarchy.createNode(autofillId, parentId, properties, text, timestamp);
                    break;
                }
            case ContentCaptureEvent.TYPE_VIEW_DISAPPEARED:
                {
                    AutofillId id = event.getId();
                    if (id != null) {
                        mVisualHierarchy.removeNode(id);
                    } else if (event.getIds() != null) {
                        for (AutofillId autofillId : event.getIds()) {
                            mVisualHierarchy.removeNode(autofillId);
                        }
                    }
                    break;
                }
            case ContentCaptureEvent.TYPE_VIEW_TEXT_CHANGED:
                {
                    AutofillId id = event.getId();
                    CharSequence text = event.getText();
                    if (id != null) {
                        mVisualHierarchy.applyContentUpdate(
                                id, text != null ? text.toString() : null, timestamp);
                    }
                    break;
                }
            case ContentCaptureEvent.TYPE_CONTEXT_UPDATED:
                {
                    ContentCaptureContext context = event.getContentCaptureContext();
                    if (context != null) {
                        ContentCaptureContext newContext =
                                new ContentCaptureContext.Builder(context.getLocusId()).build();
                        newContext =
                                new ContentCaptureContext(
                                        newContext,
                                        mMetadata.context.getActivityId(),
                                        mMetadata.context.getActivityComponent(),
                                        mMetadata.context.getDisplayId(),
                                        mMetadata.context.getWindowToken(),
                                        mMetadata.context.getFlags());
                        mMetadata =
                                new ContentCaptureProcessingSessionMetadata(
                                        mMetadata.sessionId, newContext);
                    }
                    break;
                }
            default:
                break;
        }
    }
}
