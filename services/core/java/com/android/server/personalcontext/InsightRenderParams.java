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

import com.android.internal.annotations.VisibleForTesting;

import java.util.Objects;
import java.util.UUID;

/**
 * Container class grouping a {@link ContextInsight} with its optional feedback {@link
 * PendingIntent} and optional {@link IInsightVisualizer} for a visualizer session.
 */
public final class InsightRenderParams {
    private final @Nullable ContextInsight mInsight;
    private final @Nullable PendingIntent mFeedbackActivity;
    private final @Nullable IInsightVisualizer mVisualizerBinder;
    private final @Nullable UUID mUnderstanderComponentId;

    // TODO(b/542315666): revisit design of this class
    @VisibleForTesting
    public InsightRenderParams(
            @Nullable ContextInsight insight,
            @Nullable PendingIntent feedbackActivity,
            @Nullable IInsightVisualizer visualizerBinder,
            @Nullable UUID understanderComponentId) {
        mInsight = insight;
        mFeedbackActivity = feedbackActivity;
        mVisualizerBinder = visualizerBinder;
        mUnderstanderComponentId = understanderComponentId;
    }

    /** Returns a copy of these parameters with a new {@link ContextInsight}. */
    @NonNull
    public InsightRenderParams withInsight(@NonNull ContextInsight newInsight) {
        return new InsightRenderParams(
                newInsight, mFeedbackActivity, mVisualizerBinder, mUnderstanderComponentId);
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

    /** Builder for {@link InsightRenderParams}. */
    public static final class Builder {
        private @Nullable ContextInsight mInsight;
        private @Nullable PendingIntent mFeedbackActivity;
        private @Nullable IInsightVisualizer mVisualizerBinder;
        private @Nullable UUID mUnderstanderComponentId;

        /**
         * Creates a new {@link Builder} for {@link InsightRenderParams} for a static insight.
         *
         * @param insight The required {@link ContextInsight} to render.
         */
        public Builder(@NonNull ContextInsight insight) {
            mInsight = Objects.requireNonNull(insight, "insight cannot be null");
        }

        /**
         * Creates a new {@link Builder} for {@link InsightRenderParams} for a visualizer session.
         *
         * @param visualizerBinder The required {@link IInsightVisualizer} for the session.
         * @param understanderComponentId The understander component ID associated with the
         *     visualizer.
         */
        public Builder(
                @NonNull IInsightVisualizer visualizerBinder,
                @NonNull UUID understanderComponentId) {
            mVisualizerBinder =
                    Objects.requireNonNull(visualizerBinder, "visualizerBinder cannot be null");
            mUnderstanderComponentId =
                    Objects.requireNonNull(
                            understanderComponentId, "understanderComponentId cannot be null");
        }

        /** Sets the optional {@link PendingIntent} to launch for user feedback. */
        @NonNull
        public Builder setFeedbackActivity(@Nullable PendingIntent feedbackActivity) {
            mFeedbackActivity = feedbackActivity;
            return this;
        }

        /** Builds and returns the {@link InsightRenderParams}. */
        @NonNull
        public InsightRenderParams build() {
            return new InsightRenderParams(
                    mInsight, mFeedbackActivity, mVisualizerBinder, mUnderstanderComponentId);
        }
    }
}
