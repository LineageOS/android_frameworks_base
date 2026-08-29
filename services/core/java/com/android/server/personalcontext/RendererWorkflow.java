/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.insight.ContextInsight;
import android.util.Log;
import android.util.Slog;

import com.android.server.personalcontext.component.Renderer;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Workflow for taking hints that have been passed in to the system and distributing them to all
 * interested refiners and understanders.
 */
@Hide
public final class RendererWorkflow {
    private static final String TAG = "RendererWorkflow";
    private static final AtomicLong FLOW_COUNTER = new AtomicLong(0);

    /** Starts a new pass of the renderer workflow with insights. */
    public static void start(
            ComponentProvider provider,
            Collection<InsightRenderParams> insights,
            EventListener eventListener,
            ScheduledExecutorService executor) {
        for (InsightRenderParams params : insights) {
            final Set<RenderToken> renderTokens = params.getInsight().getRenderTokens();
            if (renderTokens == null || renderTokens.isEmpty()) {
                start(provider, params, null, eventListener, executor);
            } else {
                for (RenderToken renderToken : renderTokens) {
                    start(
                            provider,
                            params,
                            new ContextSurface.RenderTokenContextSurface(renderToken),
                            eventListener,
                            executor);
                }
            }
        }
    }

    /** Starts a new pass of the renderer workflow with a single insight. */
    public static void start(
            ComponentProvider provider,
            InsightRenderParams params,
            ContextSurface surface,
            EventListener eventListener,
            ScheduledExecutorService executor) {
        // Build a new workflow instance and start it.
        new RendererWorkflow(provider, params, surface, eventListener, executor)
                .start();
    }

    private final long mFlowId = FLOW_COUNTER.incrementAndGet();
    private final ComponentProvider mProvider;
    private final InsightRenderParams mParams;
    private final ContextSurface mSurface;
    private final EventListener mEventListener;
    private final ScheduledExecutorService mExecutor;

    private RendererWorkflow(
            ComponentProvider provider,
            InsightRenderParams params,
            ContextSurface surface,
            EventListener eventListener,
            ScheduledExecutorService executor) {
        mProvider = provider;
        mParams = params;
        mSurface = surface;
        mEventListener = eventListener != null ? eventListener : new EventListener() {};
        mExecutor = executor;

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Starting renderer workflow " + mFlowId);
        }
    }

    private void start() {
        mExecutor.execute(() -> {
            try {
                mEventListener.onRendererWorkflowStarted(mFlowId, mParams.getInsight());

                if (mSurface != null) {
                    // If we have a surface, then only send the insight to that surface.
                    final Renderer renderer = mProvider.getRendererById(mSurface.getComponentId());
                    if (renderer == null) {
                        Log.e(TAG, String.format("Surface for %s not found", mSurface));
                        mEventListener.onRendererWorkflowError(
                                mFlowId, new IllegalStateException("Renderer not found"));
                    } else {
                        mEventListener.onInsightSentToRenderer(
                                mFlowId, mParams.getInsight(), renderer);
                        renderer.render(mParams, mSurface);
                    }

                } else {
                    // If we don't have a RenderToken, then send the insight to all renderers...
                    // TODO: Figure out what to do when we have multiple catch-all renderers.
                    for (Renderer renderer : mProvider.getRenderers()) {
                        // ... but only if the renderer actually wants it.
                        if (mParams.getInsight() != null
                                && renderer.isInterestedInInsight(mParams.getInsight())) {
                            mEventListener.onInsightSentToRenderer(mFlowId,
                                    mParams.getInsight(), renderer);
                            renderer.render(
                                    mParams,
                                    new ContextSurface.RenderTokenContextSurface(
                                            renderer.mintRenderToken()));
                        }
                    }
                }

                mEventListener.onRendererWorkflowFinished(mFlowId);
            } catch (Exception e) {
                Slog.e(TAG, "Render workflow failed", e);
                mEventListener.onRendererWorkflowError(mFlowId, e);
            }
        });
    }

    /**
     * Provides components needed by a RendererWorkflow.
     */
    @Hide
    public interface ComponentProvider {
        /** Gets currently-configured renderers. */
        @NonNull
        Collection<Renderer> getRenderers();

        /** Gets a single currently-configured renderer by id. */
        @Nullable
        Renderer getRendererById(UUID id);
    }

    /**
     * Listener interface, for testing / logging purposes.
     */
    @Hide
    public interface EventListener {
        /**
         * Called when a workflow is started.
         *
         * @param flowId the ID of the workflow
         * @param contextInsight the insight for the workflow. May be null if the workflow started
         *     an embedded visualization session, which does not require an insight
         */
        default void onRendererWorkflowStarted(
                long flowId, @Nullable ContextInsight contextInsight) {}

        /** Called when an insight is sent to a renderer. */
        default void onInsightSentToRenderer(
                long flowId, @Nullable ContextInsight insight, Renderer renderer) { }

        /** Called when a workflow stops. */
        default void onRendererWorkflowFinished(long flowId) { }

        /** Called when a workflow has an unexpected error. */
        default void onRendererWorkflowError(long flowId, Throwable t) { }
    }
}
