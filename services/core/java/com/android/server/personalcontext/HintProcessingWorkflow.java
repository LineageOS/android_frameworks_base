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
import static java.util.Collections.emptySet;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.destination.EmbeddedDestinationSpec;
import android.content.ComponentName;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;

import com.android.server.personalcontext.component.Component;
import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.UnderstanderOutputParams;
import com.android.server.personalcontext.util.FragileReference;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Workflow for taking hints that have been passed in to the system and distributing them to all
 * interested refiners and understanders.
 */
@Hide
public final class HintProcessingWorkflow {
    private static final String TAG = "HintProcessingWorkflow";
    private static final AtomicLong FLOW_COUNTER = new AtomicLong(0);

    public interface InsightConsumer {
        /**
         * Called when new {@link ContextInsight}s and their render parameters are available.
         */
        void accept(Map<ContextSurface, InsightRenderParams> renderParams);
    }

    /** Starts a new pass of the hint processing workflow with a seeded set of hints. */
    public static HintProcessingWorkflow start(
            ComponentProvider provider,
            Set<ContextHint> initialHints,
            Set<ContextSurface> surfaces,
            EventListener eventListener,
            ScheduledExecutorService executor,
            InsightConsumer insightConsumer,
            long workflowTimeoutMs) {
        // Build a new workflow instance.
        final HintProcessingWorkflow workflow = new HintProcessingWorkflow(
                provider,
                surfaces,
                eventListener,
                executor,
                insightConsumer,
                workflowTimeoutMs);

        // Seed it with the first round of hints.
        workflow.seedHints(initialHints);

        return workflow;
    }

    private final long mFlowId = FLOW_COUNTER.incrementAndGet();
    private final Set<ContextHint> mAllHints = new HashSet<>();
    private final Map<Component, Set<UUID>> mSeenHintIds = new HashMap<>();
    private final Set<ComponentCallback> mPendingComponentCallbacks = new HashSet<>();
    private final ComponentProvider mProvider;
    private final EventListener mEventListener;
    private final ScheduledExecutorService mExecutor;
    private final InsightConsumer mInsightConsumer;
    private final long mWorkflowTimeoutMs;
    private final Map<ContextDestination, ContextSurface> mSurfaces = new HashMap<>();
    private final FragileReference<HintProcessingWorkflow> mFragileSelf =
            new FragileReference<>(this);
    private final Map<ContextSurface, InsightRenderParams> mPendingInsights = new HashMap<>();

    private HintProcessingWorkflow(
            ComponentProvider provider,
            Set<ContextSurface> surfaces,
            EventListener eventListener,
            ScheduledExecutorService executor,
            InsightConsumer insightConsumer,
            long workflowTimeoutMs) {
        mProvider = provider;
        mEventListener = eventListener != null ? eventListener : new EventListener() {};
        mExecutor = executor;
        mInsightConsumer = insightConsumer;
        mWorkflowTimeoutMs = workflowTimeoutMs;

        // Auto-expire the workflow after the timeout is up.
        mExecutor.schedule(this::expire, mWorkflowTimeoutMs, TimeUnit.MILLISECONDS);

        // Build a mapping of destinations to surfaces.
        for (ContextSurface surface : surfaces) {
            mSurfaces.put(surface.getDestination(), surface);
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, "Starting hint processing workflow " + mFlowId);
        }
    }

    /** Immediately triggers the timeout for responses from components. */
    public void expire() {
        // Expire the {@link FragileReference}. Outstanding components will be ignored.
        if (mFragileSelf.get() == null) return;
        mFragileSelf.expire();

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, TextUtils.formatSimple(
                    "Workflow %s has expired, %s component calls pending, no more hints accepted",
                    mFlowId, mPendingComponentCallbacks.size()));
        }

        // If we have any insights, go ahead and deliver them.
        if (!mPendingInsights.isEmpty()) {
            // Report the final set of insights.
            final Set<ContextInsight> insights = new HashSet<>();
            for (InsightRenderParams param : mPendingInsights.values()) {
                insights.add(param.getInsight());
            }
            mEventListener.onInsightsPublished(mFlowId, insights);

            // Deliver the insights.
            mInsightConsumer.accept(mPendingInsights);
        }

        mEventListener.onHintProcessingWorkflowFinished(mFlowId);
    }

    private void seedHints(Set<ContextHint> initialHints) {
        mExecutor.execute(() -> {
            try {
                // Report this to the listener.
                mEventListener.onHintProcessingWorkflowStarted(
                        mFlowId, initialHints, mSurfaces.keySet());

                forwardHintsToRenderers(initialHints);

                runPassOnAllComponents(initialHints);
            } catch (Exception e) {
                Slog.e(TAG, "Error running workflow " + mFlowId, e);
                expire();
            }
        });
    }

    private void handleHints(
            Set<ContextHint> newHints,
            Set<ContextHint> attributionHints,
            @NonNull Component source,
            @NonNull ComponentCallback callback) {
        mExecutor.execute(() -> {
            try {
                // Log interesting stuff.
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, TextUtils.formatSimple(
                            "Adding %s new hints to workflow %s from %s",
                            newHints == null ? 0 : newHints.size(),
                            mFlowId,
                            source.getComponentId()));

                    if (newHints != null) {
                        for (ContextHint hint : newHints) {
                            Slog.d(TAG, "  Hint: " + hint);
                        }
                    }
                }

                // Keep track of the fact that we don't need a response from this callback any more.
                mPendingComponentCallbacks.remove(callback);
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, TextUtils.formatSimple(
                            "Waiting on responses from %s component calls",
                            mPendingComponentCallbacks.size()));
                }

                // If we don't have any new hints, then there's no point in doing a bunch of work.
                if (newHints == null || newHints.isEmpty()) {
                    runPassOnAllComponents(emptySet());
                    return;
                }

                // Mark the hints as published.
                final Set<ContextHint> publishedHints =
                        convertHintsToPublished(newHints, attributionHints, (Refiner) source);

                // Report this to the listener.
                mEventListener.onHintsReceivedFromRefiner(
                        mFlowId, publishedHints, (Refiner) source);

                forwardHintsToRenderers(publishedHints);

                // Mark this source as having seen these hints. No point in sending them back.
                markHintsAsSeen(source, newHints);

                runPassOnAllComponents(publishedHints);
            } catch (Exception e) {
                Slog.e(TAG, "Error running workflow " + mFlowId, e);
                expire();
            }
        });
    }

    private void forwardHintsToRenderers(@NonNull Set<ContextHint> hints) {
        if (hints.isEmpty()) {
            return;
        }
        for (Renderer renderer : mProvider.getRenderers()) {
            mEventListener.onHintsSentToComponent(mFlowId, hints, renderer);
            renderer.onHints(hints);
        }
    }

    private void handleInsights(
            UnderstanderOutputParams params,
            Understander understander,
            ComponentCallback callback) {
        mExecutor.execute(() -> {
            final IInsightVisualizer visualizerBinder = params.getVisualizerBinder();
            // Report this batch to the listener.
            mEventListener.onInsightsReceivedFromUnderstander(
                    mFlowId,
                    params.getInsights().values(),
                    visualizerBinder != null,
                    understander);

            final Map<ContextDestination, ContextInsight> insights = params.getInsights();

            boolean foundInsights = false;
            for (Map.Entry<ContextDestination, ContextSurface> entry : mSurfaces.entrySet()) {
                final ContextDestination destination = entry.getKey();
                final ContextSurface surface = entry.getValue();
                final ContextInsight insight = insights.get(destination);

                // TODO(b/543937235): Move insight publishing here.

                if (visualizerBinder != null
                        && destination.getDestinationSpec() instanceof EmbeddedDestinationSpec) {
                    Log.i(
                            TAG,
                            "Routing interactive session binder to EmbeddedDestinationSpec"
                                    + " surface: "
                                    + surface.getComponentId());

                    foundInsights = true;
                    mPendingInsights.put(
                            surface,
                            new InsightRenderParams(
                                    understander.getComponentId(),
                                    insight,
                                    params.getFeedbackActivity(),
                                    visualizerBinder,
                                    params.getKeepAliveSupplier()));

                } else if (insight != null) {
                    // TODO(b/547453189): Move validation.
                    if (!destination
                            .getDestinationSpec()
                            .validate(InsightConversionUtils.toApp(insight))) {
                        final String message =
                                TextUtils.formatSimple(
                                        "Insight %s does not conform to %s spec, ignored",
                                        insight.getInsightId(), destination.getDestinationSpec());

                        Log.e(TAG, message);
                        mEventListener.onHintProcessingWorkflowError(
                                mFlowId, new RuntimeException(message));

                    } else {
                        foundInsights = true;
                        mPendingInsights.put(
                                surface,
                                new InsightRenderParams(
                                        understander.getComponentId(),
                                        insight,
                                        params.getFeedbackActivity()));
                    }
                }
            }

            // Keep track of the fact that we don't need a response from this callback anymore.
            mPendingComponentCallbacks.remove(callback);

            // If insight came from Agent understander, then we're done; skip remaining callbacks.
            if (understander.isAgentUnderstander() && foundInsights) {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, "Agent understander responded, clearing pending callbacks");
                }
                mPendingComponentCallbacks.clear();
            } else if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, TextUtils.formatSimple(
                        "Waiting on responses from %s component calls",
                        mPendingComponentCallbacks.size()));
            }

            // If there are no more callbacks, then we're done.
            if (mPendingComponentCallbacks.isEmpty()) {
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Slog.d(TAG, "No remaining work to be done, workflow shutting down");
                }

                expire();
            }
        });
    }

    /** Marks a collection of hints as seen by a component. */
    private void markHintsAsSeen(Component component, Collection<ContextHint> hints) {
        if (component != null && hints != null && !hints.isEmpty()) {
            final Set<UUID> seenIds = mSeenHintIds.get(component);
            if (seenIds != null) {
                for (ContextHint hint : hints) {
                    seenIds.add(hint.getHintId());
                }
            }
        }
    }

    private Set<ContextHint> convertHintsToPublished(
            Collection<ContextHint> newHints,
            Collection<ContextHint> attributionHints,
            Refiner source) {
        final Set<ContextHint> result = new HashSet<>();
        if (newHints != null) {
            for (ContextHint hint : newHints) {
                final ComponentName componentName = source.getComponentName();
                final String packageName =
                        componentName != null ? componentName.getPackageName() : null;
                result.add(hint.attachPublisherInfo(packageName, attributionHints, Set.of()));
            }
        }
        return result;
    }

    private void runPassOnAllComponents(Set<ContextHint> publishedHints) {
        if (!publishedHints.isEmpty()) {
            // Stage new hints in the collection of pending hints.
            mAllHints.addAll(publishedHints);

            // Run a full pass for each understander available.
            for (Understander understander : mProvider.getUnderstanders()) {
                runPassOnSingleComponent(understander);
            }

            // Run a full pass for each refiner available.
            for (Refiner refiner : mProvider.getRefiners()) {
                runPassOnSingleComponent(refiner);
            }
        }

        // Check to see if we have any work left to do; if not we can shut down the flow.
        if (mPendingComponentCallbacks.isEmpty()) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, "No remaining work to be done, workflow shutting down");
            }
            expire();
        } else if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, TextUtils.formatSimple(
                    "Waiting on responses from %s component calls",
                    mPendingComponentCallbacks.size()));

            Slog.d(TAG, "Completed hint pass for workflow " + mFlowId);
        }
    }

    private void runPassOnSingleComponent(Component component) {
        // Get the list of hint IDs this component has seen or create a new one.
        mSeenHintIds.putIfAbsent(component, new HashSet<>());
        final Set<UUID> seenIds = mSeenHintIds.get(component);

        // Filter the hints to get just the ones that the component hasn't seen yet.
        final Set<ContextHint> unseenHints = new HashSet<>();
        for (ContextHint hint : mAllHints) {
            if (!seenIds.contains(hint.getHintId())) {
                unseenHints.add(hint);
            }
        }

        // Ask the component's filter for the clusters of hints that the component wants as input.
        // If this is null then we skip the component.
        final Set<ContextHint> interestedHints;
        if (component instanceof Refiner refiner) {
            interestedHints = refiner.getInterestedHintClusters(unseenHints);
        } else if (component instanceof Understander understander) {
            interestedHints = understander.getInterestedHintClusters(unseenHints);
        } else {
            interestedHints = emptySet();
        }

        // If the component isn't interested in any clusters, skip it.
        if (interestedHints == null || interestedHints.isEmpty()) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, TextUtils.formatSimple(
                        "  Component doesn't want any hints: %s", component));
            }

            return;
        }

        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, TextUtils.formatSimple(
                    "  Component wants %s hints: %s", interestedHints.size(), component));

            for (ContextHint hint : interestedHints) {
                Slog.d(TAG, "    Hint: " + hint);
            }
        }

        // Add all of the interesting hints' IDs to the set of IDs this component has seen.
        for (ContextHint hint : interestedHints) {
            seenIds.add(hint.getHintId());
        }

        // Report this batch to the listener.
        mEventListener.onHintsSentToComponent(mFlowId, interestedHints, component);

        // Finally, actually call the component.
        if (component instanceof Refiner refiner) {
            RefinerComponentCallback callback = new RefinerComponentCallback(
                    mFragileSelf, mFlowId, refiner, mExecutor, interestedHints);

            // Keep track of this callback that we're waiting for.
            mPendingComponentCallbacks.add(callback);

            refiner.refine(interestedHints, callback);
        } else if (component instanceof Understander understander) {
            UnderstanderComponentCallback callback = new UnderstanderComponentCallback(
                    mFragileSelf, mFlowId, understander, mExecutor);

            // Keep track of this callback that we're waiting for.
            mPendingComponentCallbacks.add(callback);

            understander.understand(interestedHints, mSurfaces.keySet(), callback::accept);
        }
    }

    /**
     * Provides components needed by a HintProcessingWorkflow.
     */
    @Hide
    public interface ComponentProvider {
        /** Gets currently-configured refiners. */
        Collection<Refiner> getRefiners();

        /** Gets currently-configured understanders. */
        Collection<Understander> getUnderstanders();

        /** Gets currently-configured renderers. */
        default Collection<Renderer> getRenderers() {
            return Collections.emptyList();
        }
    }

    /**
     * Listener interface, for testing / logging purposes.
     */
    @Hide
    public interface EventListener {
        /** Called when a workflow is started. */
        default void onHintProcessingWorkflowStarted(
                long flowId,
                Collection<ContextHint> hints,
                Collection<ContextDestination> destinations) { }

        /** Called when a set of hints is sent to a component. */
        default void onHintsSentToComponent(
                long flowId, Collection<ContextHint> hints, Component component) { }

        /** Called when a set of hints is received from a refiner. */
        default void onHintsReceivedFromRefiner(
                long flowId, Collection<ContextHint> hints, Refiner refiner) { }

        /** Called when an understander delivers insights. */
        default void onInsightsReceivedFromUnderstander(
                long flowId,
                Collection<ContextInsight> insights,
                boolean hasVisualizerSession,
                Understander understander) { }

        /** Called when insights are actually published. */
        default void onInsightsPublished(
                long flowId, Collection<ContextInsight> insights) { }

        /** Called when a workflow stops. */
        default void onHintProcessingWorkflowFinished(long flowId) { }

        /** Called when a workflow has an unexpected error. */
        default void onHintProcessingWorkflowError(long flowId, Throwable t) { }
    }

    /** Explicit base class for callbacks, so we don't hold a strong reference to the workflow. */
    private abstract static class ComponentCallback<T> implements Consumer<T> {
        private final FragileReference<HintProcessingWorkflow> mWorkflow;
        private final long mWorkflowId;
        private final ScheduledExecutorService mExecutor;
        private boolean mUsed = false;

        ComponentCallback(
                FragileReference<HintProcessingWorkflow> workflow,
                long workflowId,
                ScheduledExecutorService executor) {
            mWorkflow = workflow;
            mWorkflowId = workflowId;
            mExecutor = executor;
        }

        public final void accept(T response) {
            mExecutor.execute(() -> {
                // If mWorkflow is null then we've already reported hints.
                if (mUsed) {
                    Slog.e(TAG, TextUtils.formatSimple(
                            "Callback has been used with workflow %s, ignoring response",
                            mWorkflowId));
                    return;
                }

                // Mark this callback as used so it can't be used again.
                mUsed = true;

                // Grab the workflow. If the workflow is null then the workflow has timed out.
                final HintProcessingWorkflow workflow = mWorkflow.get();
                if (workflow == null) {
                    Slog.w(TAG, TextUtils.formatSimple(
                            "Workflow %s has expired, ignoring response", mWorkflowId));
                    return;
                }

                // Workflow is still accepting responses, forward it on.
                acceptImpl(response, workflow);
            });
        }

        protected abstract void acceptImpl(T response, HintProcessingWorkflow workflow);
    }

    /** Callback for refiners. */
    private static final class RefinerComponentCallback
            extends ComponentCallback<Set<ContextHint>> {
        private final Set<ContextHint> mAttributionHints;
        private final long mWorkflowId;
        private final Refiner mRefiner;

        RefinerComponentCallback(
                FragileReference<HintProcessingWorkflow> workflow,
                long workflowId,
                Refiner refiner,
                ScheduledExecutorService executor,
                Set<ContextHint> attributionHints) {
            super(workflow, workflowId, executor);

            mWorkflowId = workflowId;
            mRefiner = refiner;
            mAttributionHints = attributionHints;
        }

        @Override
        public void acceptImpl(Set<ContextHint> hints, HintProcessingWorkflow workflow) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, TextUtils.formatSimple(
                        "Received %s hints for workflow %s from %s",
                        hints == null ? 0 : hints.size(), mWorkflowId, mRefiner));
            }

            workflow.handleHints(hints, mAttributionHints, mRefiner, this);
        }
    }

    /** Callback for refiners. */
    private static final class UnderstanderComponentCallback
            extends ComponentCallback<UnderstanderOutputParams> {
        private final long mWorkflowId;
        private final Understander mUnderstander;

        UnderstanderComponentCallback(
                FragileReference<HintProcessingWorkflow> workflow,
                long workflowId,
                Understander understander,
                ScheduledExecutorService executor) {
            super(workflow, workflowId, executor);

            mWorkflowId = workflowId;
            mUnderstander = understander;
        }

        @Override
        public void acceptImpl(UnderstanderOutputParams params, HintProcessingWorkflow workflow) {
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Slog.d(TAG, TextUtils.formatSimple(
                        "Received insights for workflow %s from %s", mWorkflowId, mUnderstander));
            }

            workflow.handleInsights(params, mUnderstander, this);
        }
    }
}
