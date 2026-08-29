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

package com.android.server.personalcontext.component;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.app.personalcontext.destination.ContextDestination;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.insight.ContextInsight;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/** Container class grouping output parameters produced by an {@link Understander}. */
@Hide
public final class UnderstanderOutputParams {
    private final @NonNull UUID mComponentId;
    private final @NonNull Map<ContextDestination, ContextInsight> mInsights;
    private final @Nullable PendingIntent mFeedbackActivity;
    private final @Nullable IInsightVisualizer mVisualizerBinder;
    private final @Nullable Function<UUID, AutoCloseable> mKeepAliveSupplier;

    public UnderstanderOutputParams(
            @NonNull UUID componentId,
            @NonNull Map<ContextDestination, ContextInsight> insights,
            @Nullable PendingIntent feedbackActivity,
            @Nullable IInsightVisualizer visualizerBinder,
            @Nullable Function<UUID, AutoCloseable> keepAliveSupplier) {
        mComponentId = Objects.requireNonNull(componentId, "componentId cannot be null");
        mInsights = Objects.requireNonNull(insights, "insights cannot be null");
        mFeedbackActivity = feedbackActivity;
        mVisualizerBinder = visualizerBinder;
        mKeepAliveSupplier = keepAliveSupplier;
    }

    /** Returns the understander's component ID. */
    @NonNull
    public UUID getComponentId() {
        return mComponentId;
    }

    /** Returns the map of destinations to insights. */
    @NonNull
    public Map<ContextDestination, ContextInsight> getInsights() {
        return mInsights;
    }

    /** Returns the optional feedback activity {@link PendingIntent}. */
    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }

    /** Returns the optional {@link IInsightVisualizer} binder for visualization. */
    @Nullable
    public IInsightVisualizer getVisualizerBinder() {
        return mVisualizerBinder;
    }

    /**
     * Returns the optional function for acquiring a keep-alive lease on the understander.
     *
     * <p>Only present if the understander returned a visualizer session.
     */
    @Nullable
    public Function<UUID, AutoCloseable> getKeepAliveSupplier() {
        return mKeepAliveSupplier;
    }
}
