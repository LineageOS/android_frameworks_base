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
import android.annotation.Nullable;
import android.app.personalcontext.PersonalContextManager;
import android.app.personalcontext.destination.ContextDestination;
import android.os.Trace;
import android.os.UserHandle;
import android.service.personalcontext.Flags;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.text.TextUtils;

import com.android.server.personalcontext.component.Component;
import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;

import java.io.PrintWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

@Hide
public class ContextLogger implements
        HintProcessingWorkflow.EventListener,
        RendererWorkflow.EventListener,
        AccessController.EventListener,
        LegacyRefinerWorkflow.EventListener,
        LegacyRendererWorkflow.EventListener {
    private static final int MAX_RECENT_TIMELINES_TO_KEEP = 3;
    private static final int MAX_RECENT_ACCESSES_TO_KEEP = 25;
    private static final String TRACE_TRACK_HINTS = "PersonalContextHintWorkflows";
    private static final String TRACE_TRACK_INSIGHTS = "PersonalContextInsightWorkflows";
    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern(
            "MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private final Executor mExecutor;
    private final Queue<Timeline> mRecentRefinerTimelines = new ConcurrentLinkedQueue<>();
    private final Map<Long, Timeline> mActiveRefinerTimelines = new HashMap<>();
    private final Queue<Timeline> mRecentRendererTimelines = new ConcurrentLinkedQueue<>();
    private final Map<Long, Timeline> mActiveRendererTimelines = new HashMap<>();
    private final Queue<Timeline> mRecentAccessTimelines = new ConcurrentLinkedQueue<>();

    public ContextLogger(Executor executor) {
        mExecutor = executor;
    }

    /** Called when a workflow is started. */
    @Override
    public void onHintProcessingWorkflowStarted(
            long flowId,
            Collection<ContextHint> hints,
            Collection<ContextDestination> destinations) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackBegin(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    TRACE_TRACK_HINTS,
                    "HintProcessingWorkflow",
                    (int) flowId);
        }
        mExecutor.execute(() -> {
            final Timeline flowTimeline = new Timeline();

            flowTimeline.addStringDetail(timestamp, "Hint workflow %s started with %s hints",
                    flowId, hints.size());

            flowTimeline.addHintListDetail(hints);
            flowTimeline.addRenderTokenListDetail(hints);
            flowTimeline.addDestinationListDetail(destinations);

            mActiveRefinerTimelines.put(flowId, flowTimeline);
        });
    }

    /** Called when a set of hints is sent to a component. */
    @Override
    public void onHintsSentToComponent(
            long flowId, Collection<ContextHint> hints, Component component) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.instantForTrack(Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_HINTS,
                    "Hints Sent -> " + component.getClass().getSimpleName());
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Sent %s hints to refiner/understander",
                    hints.size());

            flowTimeline.addComponentDetail(component);
            flowTimeline.addHintListDetail(hints);
        });
    }

    /** Called when a set of hints is received from a refiner. */
    @Override
    public void onHintsReceivedFromRefiner(
            long flowId, Collection<ContextHint> hints, Refiner refiner) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.instantForTrack(Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_HINTS,
                    "Hints Received -> " + refiner.getClass().getSimpleName());
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Received %s hints from refiner", hints.size());

            flowTimeline.addComponentDetail(refiner);
            flowTimeline.addHintListDetail(hints);
        });
    }

    /** Called when an understander delivers insights. */
    @Override
    public void onInsightsReceivedFromUnderstander(
            long flowId,
            Collection<ContextInsight> insights,
            boolean hasVisualizerSession,
            Understander understander) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.instantForTrack(Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_INSIGHTS,
                    "Insights Received -> " + understander.getClass().getSimpleName());
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(
                    timestamp,
                    "Received %s insights from understander%s",
                    insights.size(),
                    hasVisualizerSession ? " (with visualizer session)" : "");

            flowTimeline.addComponentDetail(understander);
            flowTimeline.addInsightListDetail(insights);
        });
    }

    /** Called when insights are actually published. */
    @Override
    public void onInsightsPublished(long flowId, Collection<ContextInsight> insights) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.instantForTrack(Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_INSIGHTS,
                    "Insights Published");
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Published %s insights", insights.size());

            flowTimeline.addInsightListDetail(insights);
        });
    }

    /** Called when a workflow stops. */
    @Override
    public void onHintProcessingWorkflowFinished(long flowId) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_HINTS, (int) flowId);
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Finished");

            flushHintProcessingWorkflowTimeline(flowId, flowTimeline);
        });
    }

    /** Called when a workflow has an unexpected error. */
    @Override
    public void onHintProcessingWorkflowError(long flowId, Throwable t) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_HINTS, (int) flowId);
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRefinerTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Failed");
            flowTimeline.addThrowableDetail(t);

            flushHintProcessingWorkflowTimeline(flowId, flowTimeline);
        });
    }

    private void flushHintProcessingWorkflowTimeline(long flowId, Timeline timeline) {
        mActiveRefinerTimelines.remove(flowId);
        mRecentRefinerTimelines.add(timeline);
        while (mRecentRefinerTimelines.size() > MAX_RECENT_TIMELINES_TO_KEEP) {
            mRecentRefinerTimelines.remove();
        }
    }

    /** Called when a workflow is started. */
    @Override
    public void onRendererWorkflowStarted(long flowId, @Nullable ContextInsight insight) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackBegin(
                    Trace.TRACE_TAG_SYSTEM_SERVER,
                    TRACE_TRACK_INSIGHTS,
                    "RendererWorkflow",
                    (int) flowId);
        }
        mExecutor.execute(() -> {
            final Timeline flowTimeline = new Timeline();

            if (insight == null) {
                flowTimeline.addStringDetail(timestamp, "Embedded workflow %s started", flowId);
            } else {
                flowTimeline.addStringDetail(timestamp, "Insight workflow %s started", flowId);
                flowTimeline.addInsightDetail(insight);
            }

            mActiveRendererTimelines.put(flowId, flowTimeline);
        });
    }

    /** Called when an insight is sent to a renderer. */
    @Override
    public void onInsightSentToRenderer(
            long flowId, @Nullable ContextInsight insight, Renderer renderer) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.instantForTrack(Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_INSIGHTS,
                    (insight == null ? "Visualizer Session Sent -> " : "Insight Sent -> ")
                            + renderer.getClass().getSimpleName());
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRendererTimelines.get(flowId);
            if (flowTimeline == null) return;

            if (insight == null) {
                flowTimeline.addStringDetail(timestamp, "Sent visualizer session to renderer");
            } else {
                flowTimeline.addStringDetail(timestamp, "Sent insight to renderer");
            }
            flowTimeline.addComponentDetail(renderer);
        });
    }

    /** Called when a workflow stops. */
    @Override
    public void onRendererWorkflowFinished(long flowId) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_INSIGHTS, (int) flowId);
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRendererTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Finished");

            flushRendererWorkflowTimeline(flowId, flowTimeline);
        });
    }

    /** Called when a workflow has an unexpected error. */
    @Override
    public void onRendererWorkflowError(long flowId, Throwable t) {
        final Instant timestamp = Instant.now();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_SYSTEM_SERVER)) {
            Trace.asyncTraceForTrackEnd(
                    Trace.TRACE_TAG_SYSTEM_SERVER, TRACE_TRACK_INSIGHTS, (int) flowId);
        }
        mExecutor.execute(() -> {
            Timeline flowTimeline = mActiveRendererTimelines.get(flowId);
            if (flowTimeline == null) return;

            flowTimeline.addStringDetail(timestamp, "Failed");
            flowTimeline.addThrowableDetail(t);

            flushRendererWorkflowTimeline(flowId, flowTimeline);
        });
    }

    @Override
    public void onAccessChecked(String packageName, UserHandle user, String description,
            int result) {
        mExecutor.execute(() -> {
            final Timeline accessTimeline = new Timeline();

            accessTimeline.addStringDetail("%s (Package: %s, User: %s) - %s",
                    description,
                    packageName,
                    user.getIdentifier(),
                    result == AccessController.RESULT_ALLOWED ? "allowed" :
                            result == AccessController.RESULT_DENIED ? "denied" : "bypassed");

            mRecentAccessTimelines.add(accessTimeline);
            while (mRecentAccessTimelines.size() > MAX_RECENT_ACCESSES_TO_KEEP) {
                mRecentAccessTimelines.remove();
            }
        });
    }

    private void flushRendererWorkflowTimeline(long flowId, Timeline timeline) {
        mActiveRendererTimelines.remove(flowId);
        mRecentRendererTimelines.add(timeline);
        if (mRecentRendererTimelines.size() > MAX_RECENT_TIMELINES_TO_KEEP) {
            mRecentRendererTimelines.remove();
        }
    }

    /** Writes recent activity in a log format to the PrintWriter. */
    public void dump(PrintWriter fout, Runnable onComplete) {
        mExecutor.execute(() -> {
            fout.write("Recent Hint Workflows\n");
            fout.write("=====================\n");
            dumpTimelines(fout, List.of(mRecentRefinerTimelines, mActiveRefinerTimelines.values()));

            fout.write("Recent Insight Workflows\n");
            fout.write("========================\n");
            dumpTimelines(fout,
                    List.of(mRecentRendererTimelines, mActiveRendererTimelines.values()));

            fout.write("Recent Access Checks\n");
            fout.write("====================\n");
            for (Timeline timeline : mRecentAccessTimelines) {
                timeline.dump(fout);
            }
            fout.write("\n");

            onComplete.run();
        });
    }

    private void dumpTimelines(PrintWriter fout, Collection<Collection<Timeline>> timelineLists) {
        boolean first = true;
        for (Collection<Timeline> timelines : timelineLists) {
            for (Timeline timeline : timelines) {
                if (first) {
                    first = false;
                } else {
                    fout.write("---------------------\n");
                }
                timeline.dump(fout);
            }
        }
        fout.write("\n");
    }

    private static final class Timeline {
        private final List<String> mDetails = new ArrayList<>();

        public void addStringDetail(String pattern, Object... args) {
            mDetails.add(TextUtils.formatSimple(pattern, args));
        }

        /**
         * Add a string detail to the logs that is prefixed with the given timestamp.
         */
        public void addStringDetail(Instant timestamp, String pattern, Object... args) {
            final String message = TextUtils.formatSimple(pattern, args);
            mDetails.add(TextUtils.formatSimple("[%s] %s", TIMESTAMP_FORMATTER.format(timestamp),
                    message));
        }

        private void addRenderTokenListDetailFromPublishedHints(
                Collection<PublishedContextHint> hints) {
            if (Flags.surfaceBasedWorkflows()) {
                Set<ContextHint> unwrappedHints = new HashSet<>();
                for (PublishedContextHint hint : hints) {
                    unwrappedHints.add(hint.getContextHint());
                }
                addRenderTokenListDetail(unwrappedHints);
            } else {
                addRenderTokenListDetail(PublishedContextHint.unwrapList(hints));
            }
        }

        public void addRenderTokenListDetail(Collection<ContextHint> hints) {
            final Set<RenderToken> renderTokens = new HashSet<>();
            for (ContextHint hint : hints) {
                renderTokens.addAll(hint.getRenderTokens());
            }

            for (RenderToken renderToken : renderTokens) {
                addStringDetail(
                        "  RenderToken: %s - Renderer: %s",
                        renderToken.getTokenId(),
                        renderToken.getRendererComponentId());
            }
        }

        public void addHintListDetail(Collection<ContextHint> hints) {
            for (ContextHint hint : hints) {
                addStringDetail(
                        "  Hint: %s - %s (from %s)",
                        hint.getClass().getSimpleName(),
                        hint.getHintId(),
                        hint.getPublishingPackage());
            }
        }

        public void addComponentDetail(Component component) {
            addStringDetail("  Component: %s", component);
        }

        public void addThrowableDetail(Throwable t) {
            addStringDetail("  Exception: %s", t.getMessage());
        }

        public void addInsightListDetail(Collection<ContextInsight> insights) {
            for (ContextInsight insight : insights) {
                addStringDetail(
                        "  Insight: %s - %s",
                        insight.getClass().getSimpleName(),
                        insight.getInsightId());
            }
        }

        public void addInsightDetail(ContextInsight insight) {
            // TODO(b/517603485): Include publisher
            addStringDetail("  Insight: %s", insight);

            addHintListDetail(PublishedContextHint.unwrapList(insight.getOriginHints()));
            addRenderTokenListDetailFromPublishedHints(insight.getOriginHints());
        }

        public void addDestinationListDetail(Collection<ContextDestination> destinations) {
            if (destinations == null || destinations.isEmpty()) {
                return;
            }
            final List<String> names = new ArrayList<>();
            for (ContextDestination destination : destinations) {
                names.add(
                        PersonalContextManager.destinationToString(
                                destination.getDestinationType()));
            }
            addStringDetail("  Destinations: %s", String.join(", ", names));
        }

        public void dump(PrintWriter fout) {
            for (String detail : mDetails) {
                fout.write("  " + detail + "\n");
            }
        }
    }
}
