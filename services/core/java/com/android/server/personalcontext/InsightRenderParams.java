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

package com.android.server.personalcontext;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.insight.ContextInsight;

import java.util.UUID;

/**
 * Container class grouping a {@link ContextInsight} with its optional feedback {@link
 * PendingIntent} and optional {@link IInsightVisualizer} for a visualizer session.
 */
public final class InsightRenderParams {
    private final @NonNull UUID mUnderstanderComponentId;
    private final @NonNull ContextInsight mInsight;
    private final @Nullable PendingIntent mFeedbackActivity;
    private final @Nullable IInsightVisualizer mVisualizerBinder;

    // TODO(b/542315666): Revisit design of this class, consider merging into ContextInsight
    public InsightRenderParams(
            @NonNull UUID understanderComponentId,
            @Nullable ContextInsight insight,
            @Nullable PendingIntent feedbackActivity,
            @Nullable IInsightVisualizer visualizerBinder) {
        mInsight = insight;
        mFeedbackActivity = feedbackActivity;
        mVisualizerBinder = visualizerBinder;
        mUnderstanderComponentId = understanderComponentId;
    }

    public InsightRenderParams(
            @NonNull UUID understanderComponentId,
            @Nullable ContextInsight insight,
            @Nullable PendingIntent feedbackActivity) {
        this(understanderComponentId, insight, feedbackActivity, null);
    }

    /** Returns a copy of these parameters with a new {@link ContextInsight}. */
    @NonNull
    public InsightRenderParams withInsight(@NonNull ContextInsight newInsight) {
        return new InsightRenderParams(
                mUnderstanderComponentId, newInsight, mFeedbackActivity, mVisualizerBinder);
    }

    /** Returns the optional {@link ContextInsight}. */
    @Nullable
    public ContextInsight getInsight() {
        return mInsight;
    }

    /** Returns the optional {@link PendingIntent} to launch the feedback activity. */
    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }

    /**
     * Returns the optional {@link IInsightVisualizer} that indicates this response should start a
     * visualization session.
     */
    @Nullable
    public IInsightVisualizer getVisualizerBinder() {
        return mVisualizerBinder;
    }

    /**
     * Returns the optional understander component ID which is used by the visualization session to
     * route events back to the understander associated with the visualizer.
     */
    @Nullable
    public UUID getUnderstanderComponentId() {
        return mUnderstanderComponentId;
    }
}
