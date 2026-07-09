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

package com.android.server.am.psc;

import static android.app.ActivityManager.MAX_PROCESS_STATE;
import static android.app.ActivityManager.PROCESS_STATE_BACKUP;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_RECENT;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_TOP_SLEEPING;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_UNKNOWN;
import static android.content.Context.BIND_ABOVE_CLIENT;
import static android.content.Context.BIND_ALLOW_OOM_MANAGEMENT;
import static android.content.Context.BIND_FOREGROUND_SERVICE;
import static android.content.Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE;
import static android.content.Context.BIND_IMPORTANT;
import static android.content.Context.BIND_IMPORTANT_BACKGROUND;
import static android.content.Context.BIND_NOT_FOREGROUND;
import static android.content.Context.BIND_TREAT_LIKE_ACTIVITY;
import static android.content.Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE;
import static android.content.Context.BIND_WAIVE_PRIORITY;

import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.PSC_VALIDATION_TRACK_NAME;
import static com.android.server.am.psc.OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_VISIBLE;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.os.PerfettoCategories;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.BucketPriorityQueue;
import android.util.Slog;

import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidProcStateSummaryEvent;
import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidProcStateUpdateEvent;
import com.android.internal.FrameworksBaseTrackEventOuterClass.FrameworksBaseTrackEvent;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphEdge;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessEdge;
import com.android.server.am.psc.ProcessGraph.ProcessNode;
import com.android.server.am.psc.ProcessGraph.ProviderBindingEdge;
import com.android.server.am.psc.ProcessGraph.ServiceBindingEdge;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The controller responsible for computing and managing {@link ProcessState} using
 * the binding-based graph traversal algorithm.
 *
 * <p>During calculation:
 * <ul>
 *   <li>{@link ActivityManager#PROCESS_STATE_UNKNOWN} represents the <b>null state</b>.
 *   It indicates that a node's or edge's value hasn't been calculated or has been cleared
 *   before calculation.</li>
 *   <li>{@link ActivityManager#MAX_PROCESS_STATE} represents the <b>identity
 *   element</b> for value aggregation via {@link Math#min(int, int)}. A node's process state is
 *   determined by the smallest value (highest priority) among its incoming edges.</li>
 * </ul>
 */
@RavenwoodKeepWholeClass
final class ProcStateController {
    private static final String TAG = "ProcStateController";

    /** The global state required for process state evaluation. */
    private final @NonNull GlobalArgs mGlobalArgs;

    /** Lock protecting service-related operations (typically ActivityManagerService.this). */
    @SuppressWarnings("unused")
    private final @NonNull Object mServiceLock;

    /** Lock protecting process-related operations (typically ActivityManagerService.mProcLock). */
    @SuppressWarnings("unused")
    private final @NonNull Object mProcLock;

    @GuardedBy("mProcLock")
    private final BucketPriorityQueue<GraphEdge> mEdgeQueue =
            new BucketPriorityQueue<>(MAX_PROCESS_STATE);

    @GuardedBy("mProcLock")
    private final Tracer mTracer;

    /**
     * Constructs a new ProcStateController.
     *
     * @param globalArgs the global arguments for process state evaluation.
     * @param serviceLock the lock protecting service-related operations.
     * @param procLock the lock protecting process-related operations.
     */
    ProcStateController(@NonNull GlobalArgs globalArgs, @NonNull Object serviceLock,
            @NonNull Object procLock) {
        mGlobalArgs = Objects.requireNonNull(globalArgs);
        mServiceLock = Objects.requireNonNull(serviceLock);
        mProcLock = Objects.requireNonNull(procLock);
        mTracer = new Tracer();
    }

    /**
     * Performs a full update of process states for all processes in the system.
     *
     * <p>This method initiates a system-wide traversal starting from the root {@code systemNode}.
     * It resets the state of all directly reachable nodes and propagates the most important
     * states through the process graph using a Dijkstra-like algorithm.
     *
     * <p>The caller is responsible for updating {@link #mGlobalArgs} before calling this method.
     *
     * @param systemNode The root node representing the system from which traversal begins.
     * @param oomAdjReason The reason for the OOM adjustment.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void fullUpdate(@NonNull GraphNode systemNode, @OomAdjReason int oomAdjReason) {
        if (!mEdgeQueue.isEmpty()) {
            Slog.wtf(TAG, "mEdgeQueue is not empty before fullUpdate, dropping stale edges.");
            mEdgeQueue.clear();
        }

        // Reset all the nodes, evaluate and enqueue all the ProcessEdges.
        systemNode.forEachOutgoingEdge(mResetTargetAndEvaluateEdgeConsumer);

        propagate();

        if (ProcessGraph.isTraceEnabled()) {
            mTracer.traceFullUpdate(systemNode, oomAdjReason);
        }
    }

    /**
     * Performs a partial update of process states for a specific set of graph edges.
     *
     * <p>The caller is responsible for updating {@link #mGlobalArgs} before calling this method.
     *
     * @param edges          The list of graph edges that have changed and need re-evaluation.
     * @param reachableNodes The list of nodes that are affected by these changes and need
     *                       re-computation.
     * @param oomAdjReason   The reason for the OOM adjustment.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void partialUpdate(@NonNull List<GraphEdge> edges, @NonNull List<ProcessNode> reachableNodes,
            @OomAdjReason int oomAdjReason) {
        // Reset the edges and the reachable nodes.
        for (int i = edges.size() - 1; i >= 0; i--) {
            final GraphEdge edge = edges.get(i);
            edge.resetProcState();
        }
        for (int i = reachableNodes.size() - 1; i >= 0; i--) {
            final ProcessNode node = reachableNodes.get(i);
            node.setProcState(PROCESS_STATE_UNKNOWN);
        }

        if (!mEdgeQueue.isEmpty()) {
            Slog.wtf(TAG, "mEdgeQueue is not empty before partialUpdate, dropping stale edges.");
            mEdgeQueue.clear();
        }

        for (int i = reachableNodes.size() - 1; i >= 0; i--) {
            final ProcessNode node = reachableNodes.get(i);
            node.forEachIncomingEdge(mEvaluateAndEnqueueEdgeIfFeasibleConsumer);
        }

        propagate();

        if (ProcessGraph.isTraceEnabled()) {
            mTracer.tracePartialUpdate(reachableNodes, oomAdjReason);
        }
    }

    /**
     * Propagates process states through the graph using a Dijkstra-like traversal.
     *
     * <p>This traversal ensures that each node is assigned the highest priority process state
     * (lowest numerical value) from its incoming edges.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void propagate() {
        while (!mEdgeQueue.isEmpty()) {
            final GraphEdge edge = mEdgeQueue.remove();
            final ProcessNode target = edge.getTarget();

            // In Dijkstra algorithm, the first dequeued value must be the best option. So we should
            // skip the result if the target node is already set.
            if (target == null || target.getProcState() != PROCESS_STATE_UNKNOWN) {
                continue;
            }

            target.setProcState(edge.getProcState());
            target.forEachOutgoingEdge(mEvaluateAndEnqueueEdgeConsumer);
        }
    }

    /**
     * Resets the target node's cached process state, evaluates the edge's process state,
     * and adds the edge to the bucket queue for traversal.
     *
     * @param edge The graph edge pointing to the node to be reset and evaluated.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void resetTargetAndEvaluateEdge(@NonNull GraphEdge edge) {
        final ProcessNode node = edge.getTarget();
        if (node == null) {
            return;
        }

        node.setProcState(PROCESS_STATE_UNKNOWN);
        evaluateAndEnqueueEdge(edge);
    }
    private final Consumer<GraphEdge> mResetTargetAndEvaluateEdgeConsumer =
            this::resetTargetAndEvaluateEdge;

    /**
     * Evaluates the edge's process state and adds it to the bucket queue for traversal.
     *
     * @param edge The graph edge to be evaluated and enqueued.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void evaluateAndEnqueueEdge(@NonNull GraphEdge edge) {
        edge.updateProcState(mGlobalArgs);
        mEdgeQueue.add(edge, edge.getProcState());
    }
    private final Consumer<GraphEdge> mEvaluateAndEnqueueEdgeConsumer =
            this::evaluateAndEnqueueEdge;

    /**
     * Evaluates the process state of the edge and enqueues it if the source node has a known
     * process state.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void evaluateAndEnqueueEdgeIfFeasible(@NonNull GraphEdge edge) {
        final GraphNode source = edge.getSource();
        if (source.getProcState() == PROCESS_STATE_UNKNOWN) {
            return;
        }

        if (edge.getProcState() == PROCESS_STATE_UNKNOWN) {
            edge.updateProcState(mGlobalArgs);
        }
        mEdgeQueue.add(edge, edge.getProcState());
    }
    private final Consumer<GraphEdge> mEvaluateAndEnqueueEdgeIfFeasibleConsumer =
            this::evaluateAndEnqueueEdgeIfFeasible;

    /**
     * Evaluates the {@link ProcessState} propagated from the given {@link ProcessEdge} to
     * its target.
     */
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    static @ProcessState int evaluateProcState(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();

        // LINT.IfChange(evaluateProcState_isProcessNotRunning)
        if (!node.isProcessRunning()) {
            return PROCESS_STATE_CACHED_EMPTY;
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isProcessNotRunning)

        // LINT.IfChange(evaluateProcState_maxAdjBelowForeground)
        if (node.getMaxAdj() <= FOREGROUND_APP_ADJ) {
            return evaluateSystemProcessPolicy(edge, globalArgs);
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_maxAdjBelowForeground)

        // LINT.IfChange(evaluateProcState_isPendingFinishAttach)
        if (node.isPendingFinishAttach()) {
            return evaluatePendingAttachingProcessPolicy(edge, globalArgs);
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isPendingFinishAttach)

        // Evaluate all the policies and return the minimum result.
        @ProcessState int result = evaluateTopPolicy(edge, globalArgs);
        result = Math.min(result, evaluateRunningRemoteAnimationPolicy(edge, globalArgs));
        result = Math.min(result, evaluateActivityPolicy(edge, globalArgs));
        result = Math.min(result, evaluateActiveInstrumentationPolicy(edge));
        result = Math.min(result, evaluateForegroundServicePolicy(edge, globalArgs));
        result = Math.min(result, evaluateHasExternalProcessHandlePolicy(edge));
        result = Math.min(result, evaluateHasOverlayUiPolicy(edge));
        result = Math.min(result, evaluateForceToImportantPolicy(edge));
        result = Math.min(result, evaluateToastPolicy(edge));
        result = Math.min(result, evaluateBackupProcessPolicy(edge, globalArgs));
        result = Math.min(result, evaluateStartRequestedServicePolicy(edge));
        result = Math.min(result, evaluateHasExecutingServicesPolicy(edge));
        result = Math.min(result, evaluateReceivingBroadcastPolicy(edge));
        result = Math.min(result, evaluateHeavyWeightProcessPolicy(edge, globalArgs));
        result = Math.min(result, evaluateHomeProcessPolicy(edge, globalArgs));
        result = Math.min(result, evaluateProviderRetainTimePolicy(edge, globalArgs));
        result = Math.min(result, evaluatePreviousProcessPolicy(edge, globalArgs));
        result = Math.min(result, evaluateTreatLikeActivityPolicy(edge));
        result = Math.min(result, evaluateHasClientActivitiesPolicy(edge));
        result = Math.min(result, evaluateHasRecentTasksPolicy(edge));

        // Running processes should default to at least PROCESS_STATE_CACHED_EMPTY.
        result = Math.min(result, PROCESS_STATE_CACHED_EMPTY);
        return result;
    }

    /**
     * Evaluates the {@link ProcessState} for the system process policy.
     *
     * <p>A system process (defined as having a maximum OOM adjustment score of {@link
     * Constants#FOREGROUND_APP_ADJ} or lower) is assigned a state based on its UI visibility:
     * <ul>
     *   <li>{@link ActivityManager#PROCESS_STATE_PERSISTENT_UI} if the screen is on or the process
     *       is animating.</li>
     *   <li>{@link ActivityManager#PROCESS_STATE_BOUND_FOREGROUND_SERVICE} if the screen is off and
     *       it is not the process currently showing UI while dozing.</li>
     *   <li>{@link ActivityManager#PROCESS_STATE_PERSISTENT} otherwise (e.g., system processes
     *       without UI, or those showing UI while dozing).</li>
     * </ul>
     *
     * @param edge The process edge being evaluated.
     * @param globalArgs The global arguments containing the current state and screen status.
     * @return The evaluated {@link ProcessState} for the system process.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateSystemProcessPolicy)
    static @ProcessState int evaluateSystemProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();

        if (!node.hasUi()) {
            return PROCESS_STATE_PERSISTENT;
        }
        if (node.isScreenOnOrAnimating(globalArgs)) {
            // System processes with UI get a higher priority state when the screen is on.
            return PROCESS_STATE_PERSISTENT_UI;
        }
        if (!node.isVisibleDozeUiProcess(globalArgs)) {
            // System processes with UI that are not visible during doze are treated as
            // bound foreground services.
            return PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
        }

        return PROCESS_STATE_PERSISTENT;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_maxAdjBelowForeground|
    //     ProcessGraph.java:ProcessNode_updateHasUi)

    /**
     * Evaluates the {@link ProcessState} for a process that is in the pending finish attach state.
     * This logic ensures consistency with the legacy behavior where newly attaching processes
     * with foreground activities while the screen is on are assigned PROCESS_STATE_TOP.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluatePendingAttachingProcessPolicy)
    static @ProcessState int evaluatePendingAttachingProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();

        return (node.hasForegroundActivities() && node.isScreenOnOrAnimating(globalArgs))
                ? PROCESS_STATE_TOP
                : PROCESS_STATE_CACHED_EMPTY;
    }
    // LINT.ThenChange(OomAdjuster.java:setAttachingProcessStatesLSP)

    /**
     * Evaluates the {@link ProcessState} for the top app policy, which checks if the target
     * process is the current top application.
     *
     * @param edge The process edge being evaluated.
     * @param globalArgs The global arguments containing the current top app and process state.
     * @return The process state corresponding to the top application, or
     *         {@link ActivityManager#MAX_PROCESS_STATE} if the target is not the top application.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateTopPolicy)
    static @ProcessState int evaluateTopPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        if (edge.getTarget() == globalArgs.getTopAppNode()) {
            return globalArgs.getProcessStateCurTop();
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_topAppAndTopState|
    //     OomAdjusterImpl.java:computeOomAdjLSP_topAppAndTopSleepingState|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceInitialization)

    /**
     * Evaluates the {@link ProcessState} for a process that is running a remote animation.
     *
     * <p>Processes running remote animations are prioritized and typically assigned a top-level
     * process state to ensure smooth performance during transitions.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateRunningRemoteAnimationPolicy)
    static @ProcessState int evaluateRunningRemoteAnimationPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        if (edge.getTarget().isRunningRemoteAnimation()) {
            return globalArgs.getProcessStateCurTop();
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_isRunningRemoteAnimation|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceInitialization)

    /**
     * Evaluates the {@link ProcessState} for a process that has activities.
     *
     * <p>The process state is determined based on the visibility and status of its activities.
     *
     * @param edge The process edge being evaluated.
     * @param globalArgs The global arguments containing current time and top process state.
     * @return The evaluated {@link ProcessState}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    static @ProcessState int evaluateActivityPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();
        final @ProcessState int processStateCurTop = globalArgs.getProcessStateCurTop();
        final long nowMs = globalArgs.getNowMs();

        // LINT.IfChange(ProcessEdge_evaluateActivityPolicy_HasActivities)
        if (!node.getHasActivities() || node == globalArgs.getTopAppNode()) {
            return MAX_PROCESS_STATE;
        }
        // LINT.ThenChange(
        //     OomAdjusterImpl.java:computeOomAdjLSP_getHasActivities)

        final int flags = node.getActivityStateFlags();

        // Visible activity.
        // LINT.IfChange(ProcessEdge_evaluateActivityPolicy_VisibleActivity)
        if ((flags & ACTIVITY_STATE_FLAG_IS_VISIBLE) != 0) {
            return processStateCurTop;
        }
        // LINT.ThenChange(
        //     OomAdjuster.java:computeOomAdjFromActivitiesIfNecessary_VisibleActivity|
        //     OomAdjuster.java:onVisibleActivity_ProcState)

        // Paused activity.
        // LINT.IfChange(ProcessEdge_evaluateActivityPolicy_PausedActivity)
        if ((flags & ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED) != 0) {
            return processStateCurTop;
        }
        // LINT.ThenChange(
        //     OomAdjuster.java:computeOomAdjFromActivitiesIfNecessary_PausedActivity|
        //     OomAdjuster.java:onPausedActivity_ProcState)

        // Stopping activity.
        // LINT.IfChange(ProcessEdge_evaluateActivityPolicy_StoppingActivity)
        if ((flags & ACTIVITY_STATE_FLAG_IS_STOPPING) != 0) {
            if ((flags & ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING) == 0) {
                return PROCESS_STATE_LAST_ACTIVITY;
            }
            return MAX_PROCESS_STATE;
        }
        // LINT.ThenChange(
        //     OomAdjuster.java:computeOomAdjFromActivitiesIfNecessary_StoppingActivity|
        //     OomAdjuster.java:onStoppingActivity_ProcState)

        // The process with activities that are not visible, paused, or stopping.
        // LINT.IfChange(ProcessEdge_evaluateActivityPolicy_OtherActivity)
        final long perceptibleTaskStoppedTimeMillis = node.getPerceptibleTaskStoppedTimeMillis();
        if (perceptibleTaskStoppedTimeMillis >= 0) {
            if (nowMs - perceptibleTaskStoppedTimeMillis < PERCEPTIBLE_TASK_TIMEOUT_MILLIS) {
                // TODO: b/485393520 - Schedule a follow-up update to downgrade to
                //                     PROCESS_STATE_LAST_ACTIVITY after
                //                     PERCEPTIBLE_TASK_TIMEOUT_MILLIS.
                return PROCESS_STATE_IMPORTANT_BACKGROUND;
            }
            return PROCESS_STATE_LAST_ACTIVITY;
        }
        return PROCESS_STATE_CACHED_ACTIVITY;
        // LINT.ThenChange(
        //     OomAdjuster.java:computeOomAdjFromActivitiesIfNecessary_OtherActivity|
        //     OomAdjuster.java:onOtherActivity)
    }

    /**
     * Evaluates the {@link ProcessState} based on whether the target process has active
     * instrumentation.
     *
     * @param edge The process edge being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_FOREGROUND_SERVICE} if the process has active
     *         instrumentation, or {@link ActivityManager#MAX_PROCESS_STATE} otherwise.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateActiveInstrumentationPolicy)
    static @ProcessState int evaluateActiveInstrumentationPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasActiveInstrumentation()
                ? PROCESS_STATE_FOREGROUND_SERVICE
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_hasActiveInstrumentation|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceInitialization)

    /**
     * Evaluates the {@link ProcessState} based on the foreground service state of the target node.
     *
     * <p>This includes:
     * <ul>
     *   <li>Regular (non-short) foreground services.</li>
     *   <li>Short foreground services that have not yet timed out.</li>
     * </ul>
     *
     * @param edge The process edge being evaluated.
     * @param globalArgs The global arguments containing the current time.
     * @return {@link ActivityManager#PROCESS_STATE_FOREGROUND_SERVICE} if the process has an active
     *         foreground service, or {@link ActivityManager#MAX_PROCESS_STATE} otherwise.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateForegroundServicePolicy)
    static @ProcessState int evaluateForegroundServicePolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();
        final long nowMs = globalArgs.getNowMs();

        if (node.hasForegroundServices()
                && (node.hasNonShortForegroundServices()
                    || !node.areAllShortForegroundServicesProcstateTimedOut(nowMs))) {
            return PROCESS_STATE_FOREGROUND_SERVICE;
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_foregroundService)

    /**
     * Evaluates the {@link ProcessState} based on whether any content providers in the target
     * process have any external (non-framework) process handles.
     *
     * <p>External process handles represent references to content providers held by non-framework
     * process. These are tracked directly on the provider record because they lack a corresponding
     * {@link ProcessRecordInternal} that could be modeled as a standard process-to-process edge in
     * the graph.
     *
     * @param edge The process edge whose target node is being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_IMPORTANT_FOREGROUND} if the target has
     *         external process handles, or {@link ActivityManager#MAX_PROCESS_STATE} otherwise.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHasExternalProcessHandlePolicy)
    static @ProcessState int evaluateHasExternalProcessHandlePolicy(@NonNull ProcessEdge edge) {
        final ProcessNode node = edge.getTarget();

        for (int index = node.getNumberOfProviders() - 1; index >= 0; index--) {
            if (node.getHasExternalProcessHandles(index)) {
                return PROCESS_STATE_IMPORTANT_FOREGROUND;
            }
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_getHasExternalProcessHandles)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process has any overlay UI.
     *
     * @param edge The process edge whose target node is being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_IMPORTANT_FOREGROUND} if the target has
     *         overlay UI, or {@link ActivityManager#MAX_PROCESS_STATE} otherwise.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHasOverlayUiPolicy)
    static @ProcessState int evaluateHasOverlayUiPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasOverlayUi()
                ? PROCESS_STATE_IMPORTANT_FOREGROUND
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_getHasOverlayUi)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process is forced to the
     * important state.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateForceToImportantPolicy)
    static @ProcessState int evaluateForceToImportantPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().isForcedToImportant()
                ? PROCESS_STATE_TRANSIENT_BACKGROUND
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isForcedToImportant)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process is showing a toast.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateToastPolicy)
    static @ProcessState int evaluateToastPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().isToastActive()
                ? PROCESS_STATE_TRANSIENT_BACKGROUND
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_toasts)

    /**
     * Evaluates the {@link ProcessState} for a backup process.
     *
     * @param edge The process edge to evaluate.
     * @param globalArgs The global arguments for the evaluation.
     * @return {@link ActivityManager#PROCESS_STATE_BACKUP} if the process is a backup target,
     *         otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateBackupProcessPolicy)
    static @ProcessState int evaluateBackupProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        return edge.getTarget().isBackupProcess(globalArgs)
                ? PROCESS_STATE_BACKUP
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isBackupProcess)

    /**
     * Evaluates the {@link ProcessState} based on whether the process has any services that have
     * been requested to start.
     *
     * @param edge The process edge representing the process being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_SERVICE} if at least one service has been
     *         requested to start, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateStartRequestedServicePolicy)
    static @ProcessState int evaluateStartRequestedServicePolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasStartedServices()
                ? PROCESS_STATE_SERVICE
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isStartRequested)

    /**
     * Evaluates the {@link ProcessState} based on whether the process is currently executing a
     * service.
     *
     * @param edge The process edge representing the process being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_SERVICE} if the process has executing services,
     *         otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHasExecutingServicesPolicy)
    static @ProcessState int evaluateHasExecutingServicesPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasExecutingServices()
                ? PROCESS_STATE_SERVICE
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_hasExecutingServices|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceInitialization)

    /**
     * Evaluates the {@link ProcessState} based on whether the process is receiving a broadcast.
     *
     * @param edge The process edge representing the process being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_RECEIVER} if the process is receiving a
     *         broadcast, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateReceivingBroadcastPolicy)
    static @ProcessState int evaluateReceivingBroadcastPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().isReceivingBroadcast()
                ? PROCESS_STATE_RECEIVER
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_isReceivingBroadcast|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceInitialization)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process is the heavy-weight
     * process.
     *
     * @param edge The process edge representing the process being evaluated.
     * @param globalArgs The global arguments containing the OomAdjuster state.
     * @return {@link ActivityManager#PROCESS_STATE_HEAVY_WEIGHT} if the target is the heavy-weight
     *         process, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHeavyWeightProcessPolicy)
    static @ProcessState int evaluateHeavyWeightProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        return edge.getTarget().isHeavyWeightProcess(globalArgs)
                ? PROCESS_STATE_HEAVY_WEIGHT
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isHeavyWeightProcess)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process is the home process.
     *
     * @param edge The process edge representing the process being evaluated.
     * @param globalArgs The global arguments containing the OomAdjuster state.
     * @return {@link ActivityManager#PROCESS_STATE_HOME} if the target is the home process,
     *         otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHomeProcessPolicy)
    static @ProcessState int evaluateHomeProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        return edge.getTarget().isHomeProcess(globalArgs)
                ? PROCESS_STATE_HOME
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isHomeProcess)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process recently hosted a
     * content provider that is still within its retain time.
     *
     * <p>This policy keeps such processes in {@link ActivityManager#PROCESS_STATE_LAST_ACTIVITY}
     * to prevent them from being immediately killed after their providers are no longer in active
     * use, allowing for potential reuse in the near future.
     *
     * @param edge The process edge representing the process being evaluated.
     * @param globalArgs The global arguments containing the current time.
     * @return {@link ActivityManager#PROCESS_STATE_LAST_ACTIVITY} if the target process hosted
     *         a content provider within its retain time, otherwise
     *         {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateProviderRetainTimePolicy)
    static @ProcessState int evaluateProviderRetainTimePolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        if (edge.getTarget().getProviderRetainTimeMs(globalArgs) > globalArgs.getNowMs()) {
            // TODO: b/485393520 - Schedule a follow-up update to downgrade the proc state after
            //                     the provider retain time.
            return PROCESS_STATE_LAST_ACTIVITY;
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_contentProviderRetainTime)

    /**
     * Evaluates the {@link ProcessState} based on whether the target process is the previous
     * process.
     *
     * <p>The previous process is the one that most recently showed UI to the user. We want to
     * keep it around more aggressively to provide a better user experience when switching
     * back to it.
     *
     * @param edge The process edge representing the process being evaluated.
     * @param globalArgs The global arguments containing the OomAdjuster state.
     * @return {@link ActivityManager#PROCESS_STATE_LAST_ACTIVITY} if the target is the previous
     *         process and has activities, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluatePreviousProcessPolicy)
    static @ProcessState int evaluatePreviousProcessPolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode node = edge.getTarget();
        return (node.isPreviousProcess(globalArgs) && node.getHasActivities())
                ? PROCESS_STATE_LAST_ACTIVITY
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_isPreviousProcess)

    /**
     * Evaluates the "treat like activity" policy for the given process edge.
     *
     * <p>This policy allows a process to be treated as if it has an activity, which results
     * in it being assigned the {@link ActivityManager#PROCESS_STATE_CACHED_ACTIVITY} state.
     *
     * @param edge The process edge whose target node is being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_CACHED_ACTIVITY} if the target is marked to be
     *         treated like an activity, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateTreatLikeActivityPolicy)
    static @ProcessState int evaluateTreatLikeActivityPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().isTreatLikeActivity()
                ? PROCESS_STATE_CACHED_ACTIVITY
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_isTreatLikeActivity|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceTreatLikeActivity)

    /**
     * Evaluates the client activities policy for the given process edge.
     *
     * <p>This policy ensures that a process with client activities is assigned the
     * {@link ActivityManager#PROCESS_STATE_CACHED_ACTIVITY_CLIENT} state.
     *
     * @param edge The process edge whose target node is being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_CACHED_ACTIVITY_CLIENT} if the target has
     *         client activities, otherwise {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHasClientActivitiesPolicy)
    static @ProcessState int evaluateHasClientActivitiesPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasClientActivities()
                ? PROCESS_STATE_CACHED_ACTIVITY_CLIENT
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_hasClientActivities|
    //     OomAdjusterImpl.java:computeOomAdjLSP_traceTreatLikeActivity)

    /**
     * Evaluates the {@link ProcessState} propagated from the given {@link ProcessEdge} to its
     * target, based on whether the target process has recent tasks.
     *
     * @param edge The process edge whose target node is being evaluated.
     * @return {@link ActivityManager#PROCESS_STATE_CACHED_RECENT} if the target has recent
     *         tasks, or {@link ActivityManager#MAX_PROCESS_STATE} otherwise.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    // LINT.IfChange(ProcessEdge_evaluateHasRecentTasksPolicy)
    static @ProcessState int evaluateHasRecentTasksPolicy(@NonNull ProcessEdge edge) {
        return edge.getTarget().hasRecentTasks()
                ? PROCESS_STATE_CACHED_RECENT
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeOomAdjLSP_hasRecentTasks)

    /**
     * Evaluates the {@link ProcessState} propagated from the given {@link ServiceBindingEdge} to
     * its target.
     *
     * @param edge The service binding edge representing the connection.
     * @param globalArgs The global arguments for evaluation.
     * @return The propagated process state.
     */
    @GuardedBy({"edge.getSource().mServiceLock", "edge.getSource().mProcLock"})
    static @ProcessState int evaluateProcState(@NonNull ServiceBindingEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode target = edge.getTarget();
        // LINT.IfChange(evaluateProcState_ServiceBindingEdge_isPendingFinishAttach)
        if (target.isPendingFinishAttach()) {
            // This process is still in the process of being attached, its process state shouldn't
            // be affected by bindings yet. We bail out here, and the correct process state will
            // be calculated in a follow-up update once the attachment is complete.
            return MAX_PROCESS_STATE;
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeServiceHostOomAdjLSP_isPendingFinishAttach)

        // LINT.IfChange(evaluateProcState_ServiceBindingEdge_AllowOomManagement)
        // If the binding allows OOM management, and the target node has shown UI and is not the
        // home process, its ProcState cannot be promoted by this edge. Thus, we return
        // MAX_PROCESS_STATE early.
        if (edge.hasFlags(BIND_ALLOW_OOM_MANAGEMENT)
                && target.getHasShownUi() && !target.isHomeProcess(globalArgs)) {
            return MAX_PROCESS_STATE;
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeServiceHostOomAdjLSP_BindAllowOomManagement)

        // LINT.IfChange(evaluateProcState_ServiceBindingEdge_Cached)
        if (edge.getSource().getProcState() >= PROCESS_STATE_CACHED_ACTIVITY) {
            return PROCESS_STATE_CACHED_EMPTY;
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeServiceHostOomAdjLSP_Cached)

        @ProcessState int procState = evaluatePersistentPolicy(edge);
        procState = Math.min(procState, evaluateMainPolicy(edge, globalArgs));
        procState = Math.min(procState, evaluateTreatLikeActivityPolicy(edge));
        return procState;
    }

    /**
     * Evaluates the propagated process state based on the BIND_ABOVE_CLIENT and
     * BIND_IMPORTANT flags.
     *
     * @param edge The service binding edge representing the connection.
     * @return The client's process state if it is persistent and the relevant flags are set,
     *         otherwise {@link android.app.ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy("edge.getSource().mProcLock")
    // b/523051709 Inconsistent behavior with OomAdjusterImpl:
    // To decouple from OOM adjustment calculations, the ProcStateController
    // replaces the OOM adjustment criteria with a check that the client's procState
    // is equal to PROCESS_STATE_PERSISTENT or PROCESS_STATE_PERSISTENT_UI. The
    // conditions `app.getHasShownUi() && !isHomeProcess(app)` at OomAdjusterImpl are also ignored
    // here.
    // Also, the ProcStateController doesn't promote the service's procState more
    // important than the client's procState. The ProcStateController propagates the
    // clientProcState instead of the fixed PROCESS_STATE_PERSISTENT value.
    // TODO: b/523051709 - Analyze the result of the inconsistent behavior.
    // LINT.IfChange(ServiceBindingEdge_evaluatePersistentPolicy)
    static @ProcessState int evaluatePersistentPolicy(@NonNull ServiceBindingEdge edge) {
        if (edge.hasFlags(BIND_WAIVE_PRIORITY)) {
            return MAX_PROCESS_STATE;
        }

        final @ProcessState int sourceProcState = edge.getSource().getProcState();

        // Return early when the source is not persistent.
        if (sourceProcState >= PROCESS_STATE_TOP) {
            return MAX_PROCESS_STATE;
        }

        // Treat process as important as client.
        if (edge.hasFlags(BIND_ABOVE_CLIENT | BIND_IMPORTANT)) {
            return sourceProcState;
        }
        return MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeServiceHostOomAdjLSP_BindAboveClient|
    //     OomAdjusterImpl.java:computeServiceHostOomAdjLSP_TracePersistentPolicy)

    /**
     * Evaluates the propagated process state based on the main service binding policy,
     * including BIND_IMPORTANT_BACKGROUND, BIND_NOT_FOREGROUND, and foreground service flags.
     *
     * @param edge The service binding edge representing the connection.
     * @param globalArgs The global arguments containing state like device awake status.
     * @return The evaluated process state, or the source process state if no special flags or
     *         states apply.
     */
    @VisibleForTesting
    @GuardedBy("edge.getSource().mProcLock")
    // LINT.IfChange(ServiceBindingEdge_evaluateMainPolicy)
    static @ProcessState int evaluateMainPolicy(@NonNull ServiceBindingEdge edge,
            @NonNull GlobalArgs globalArgs) {
        if (edge.hasFlags(BIND_WAIVE_PRIORITY)) {
            return MAX_PROCESS_STATE;
        }

        final @ProcessState int sourceProcState = edge.getSource().getProcState();

        if (edge.hasFlags(BIND_IMPORTANT_BACKGROUND)) {
            return Math.max(sourceProcState, PROCESS_STATE_IMPORTANT_BACKGROUND);
        }
        if (edge.hasFlags(BIND_NOT_FOREGROUND)) {
            return Math.max(sourceProcState, PROCESS_STATE_TRANSIENT_BACKGROUND);
        }

        if (sourceProcState > PROCESS_STATE_TOP) {
            return sourceProcState;
        }
        if (sourceProcState == PROCESS_STATE_TOP) {
            return PROCESS_STATE_BOUND_TOP;
        }

        // Special handling for above-top states (persistent processes).
        // These should not bring the current process into the top state, since they are not on top.
        // Instead give them the best bound state after that.
        // TODO: b/524805762 - Rethink the monotonicity issue.
        if (edge.hasFlags(BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE)) {
            return PROCESS_STATE_FOREGROUND_SERVICE;
        }
        if (edge.hasFlags(BIND_FOREGROUND_SERVICE)) {
            return PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
        }
        if (globalArgs.isAwake() && edge.hasFlags(BIND_FOREGROUND_SERVICE_WHILE_AWAKE)) {
            return PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
        }
        return PROCESS_STATE_IMPORTANT_FOREGROUND;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeServiceHostOomAdjLSP_BindImportantBackground)

    /**
     * Evaluates the propagated process state based on the
     * {@link android.content.Context#BIND_TREAT_LIKE_ACTIVITY} flag.
     *
     * @param edge The service binding edge representing the connection.
     * @return {@link ActivityManager#PROCESS_STATE_CACHED_ACTIVITY} if the binding
     *         has the {@link android.content.Context#BIND_TREAT_LIKE_ACTIVITY} flag, otherwise
     *         {@link ActivityManager#MAX_PROCESS_STATE}.
     */
    @VisibleForTesting
    @GuardedBy("edge.getSource().mProcLock")
    // LINT.IfChange(ServiceBindingEdge_evaluateTreatLikeActivityPolicy)
    static @ProcessState int evaluateTreatLikeActivityPolicy(@NonNull ServiceBindingEdge edge) {
        if (edge.getSource().getProcState() > PROCESS_STATE_CACHED_ACTIVITY) {
            return MAX_PROCESS_STATE;
        }
        return edge.hasFlags(BIND_TREAT_LIKE_ACTIVITY)
                ? PROCESS_STATE_CACHED_ACTIVITY
                : MAX_PROCESS_STATE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeServiceHostOomAdjLSP_TreatLikeActivity|
    //     OomAdjusterImpl.java:computeServiceHostOomAdjLSP_Cached)

    /**
     * Evaluates the {@link ProcessState} propagated from the given {@link ProviderBindingEdge} to
     * its target.
     *
     * @param edge The provider binding edge representing the connection.
     * @param globalArgs The global arguments for evaluation.
     * @return The propagated process state.
     */
    @GuardedBy({"edge.getSource().mServiceLock", "edge.getSource().mProcLock"})
    static @ProcessState int evaluateProcState(@NonNull ProviderBindingEdge edge,
            @NonNull GlobalArgs globalArgs) {
        final ProcessNode target = edge.getTarget();
        // LINT.IfChange(evaluateProcState_ProviderBindingEdge_isPendingFinishAttach)
        if (target.isPendingFinishAttach()) {
            // This process is still in the process of being attached, its process state shouldn't
            // be affected by bindings yet. We bail out here, and the correct process state will
            // be calculated in a follow-up update once the attachment is complete.
            return MAX_PROCESS_STATE;
        }
        // LINT.ThenChange(OomAdjusterImpl.java:computeProviderHostOomAdjLSP_isPendingFinishAttach)

        return evaluateProviderPolicy(edge);
    }

    /**
     * Evaluates the {@link ProcessState} propagated from a source process to a provider target
     * node.
     *
     * @param edge The provider binding edge representing the connection.
     * @return The propagated process state.
     */
    @VisibleForTesting
    @GuardedBy("edge.getSource().mProcLock")
    // LINT.IfChange(evaluateProviderPolicy)
    static @ProcessState int evaluateProviderPolicy(@NonNull ProviderBindingEdge edge) {
        final @ProcessState int sourceProcState = edge.getSource().getProcState();

        return switch (sourceProcState) {
            case PROCESS_STATE_PERSISTENT,
                 PROCESS_STATE_PERSISTENT_UI
                    -> PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
            case PROCESS_STATE_TOP
                    -> PROCESS_STATE_BOUND_TOP;
            case PROCESS_STATE_BOUND_TOP,
                 PROCESS_STATE_FOREGROUND_SERVICE
                    -> PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
            case PROCESS_STATE_BOUND_FOREGROUND_SERVICE,
                 PROCESS_STATE_IMPORTANT_FOREGROUND,
                 PROCESS_STATE_IMPORTANT_BACKGROUND,
                 PROCESS_STATE_TRANSIENT_BACKGROUND,
                 PROCESS_STATE_BACKUP,
                 PROCESS_STATE_SERVICE,
                 PROCESS_STATE_RECEIVER,
                 PROCESS_STATE_TOP_SLEEPING,
                 PROCESS_STATE_HEAVY_WEIGHT,
                 PROCESS_STATE_HOME,
                 PROCESS_STATE_LAST_ACTIVITY
                    -> sourceProcState;
            case PROCESS_STATE_CACHED_ACTIVITY,
                 PROCESS_STATE_CACHED_ACTIVITY_CLIENT,
                 PROCESS_STATE_CACHED_RECENT,
                 PROCESS_STATE_CACHED_EMPTY
                    -> PROCESS_STATE_CACHED_EMPTY;
            case PROCESS_STATE_NONEXISTENT
                    -> PROCESS_STATE_NONEXISTENT;
            default -> PROCESS_STATE_UNKNOWN;
        };
    }
    // LINT.ThenChange(OomAdjusterImpl.java:computeProviderHostOomAdjLSP_ProcState)

    /** An encapsulated Perfetto tracer designed to track process graph process state updates. */
    final class Tracer {
        /**
         * Represents known sources of behavioral discrepancies between {@link ProcStateController}
         * and the legacy {@link OomAdjuster}. These are used to categorize and track the progress
         * of aligning the two calculation systems.
         */
        // LINT.IfChange(InconsistentBehavior)
        static final int INCONSISTENT_BEHAVIOR_OTHER_ACTIVITY = 1 << 0; // b/475983091
        static final int INCONSISTENT_BEHAVIOR_ATTACHING_TOP = 1 << 1; // b/521700925
        static final int INCONSISTENT_BEHAVIOR_FORCE_IMP = 1 << 2; // b/475982199
        static final int INCONSISTENT_BEHAVIOR_BACKUP = 1 << 3; // b/475982332
        static final int INCONSISTENT_BEHAVIOR_CLIENT_ACT_TREAT_LIKE_ACT = 1 << 4; // b/513452568
        static final int INCONSISTENT_BEHAVIOR_PERSISTENT_POLICY = 1 << 5; // b/523051709
        static final int INCONSISTENT_BEHAVIOR_INITIALIZATION_IF_ELSE = 1 << 6; // b/475982344
        @IntDef(flag = true, prefix = "INCONSISTENT_BEHAVIOR_", value = {
                INCONSISTENT_BEHAVIOR_OTHER_ACTIVITY,
                INCONSISTENT_BEHAVIOR_ATTACHING_TOP,
                INCONSISTENT_BEHAVIOR_FORCE_IMP,
                INCONSISTENT_BEHAVIOR_BACKUP,
                INCONSISTENT_BEHAVIOR_CLIENT_ACT_TREAT_LIKE_ACT,
                INCONSISTENT_BEHAVIOR_PERSISTENT_POLICY,
                INCONSISTENT_BEHAVIOR_INITIALIZATION_IF_ELSE,
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface InconsistentBehavior {}
        // LINT.ThenChange(
        //    /proto/tracing/frameworks_base_track_event.proto:ProcStateControllerInconsistentBehavior)

        // These flags are correlated to the flags field of the AndroidProcStateUpdateEvent proto.
        // LINT.IfChange(TraceFlags)
        private static final int TRACE_FLAG_IS_RUNNING = 1 << 0;
        private static final int TRACE_FLAG_SYSTEM_PROCESS = 1 << 1;
        private static final int TRACE_FLAG_PENDING_FINISH_ATTACH = 1 << 2;
        private static final int TRACE_FLAG_RUNNING_REMOTE_ANIMATION = 1 << 3;
        private static final int TRACE_FLAG_HAS_ACTIVITIES = 1 << 4;
        private static final int TRACE_FLAG_ACTIVITY_VISIBLE = 1 << 5;
        private static final int TRACE_FLAG_ACTIVITY_PAUSED = 1 << 6;
        private static final int TRACE_FLAG_ACTIVITY_STOPPING = 1 << 7;
        private static final int TRACE_FLAG_ACTIVE_INSTRUMENTATION = 1 << 8;
        private static final int TRACE_FLAG_FOREGROUND_SERVICES = 1 << 9;
        private static final int TRACE_FLAG_NON_SHORT_FGS = 1 << 10;
        private static final int TRACE_FLAG_EXTERNAL_PROCESS_HANDLE = 1 << 11;
        private static final int TRACE_FLAG_OVERLAY_UI = 1 << 12;
        private static final int TRACE_FLAG_FORCED_TO_IMPORTANT = 1 << 13;
        private static final int TRACE_FLAG_TOAST_ACTIVE = 1 << 14;
        private static final int TRACE_FLAG_BACKUP_PROCESS = 1 << 15;
        private static final int TRACE_FLAG_STARTED_SERVICES = 1 << 16;
        private static final int TRACE_FLAG_EXECUTING_SERVICES = 1 << 17;
        private static final int TRACE_FLAG_RECEIVING_BROADCAST = 1 << 18;
        private static final int TRACE_FLAG_HEAVY_WEIGHT_PROCESS = 1 << 19;
        private static final int TRACE_FLAG_HOME_PROCESS = 1 << 20;
        private static final int TRACE_FLAG_PROVIDER_RETAIN_TIME = 1 << 21;
        private static final int TRACE_FLAG_PREVIOUS_PROCESS = 1 << 22;
        private static final int TRACE_FLAG_TREAT_LIKE_ACTIVITY = 1 << 23;
        private static final int TRACE_FLAG_CLIENT_ACTIVITIES = 1 << 24;
        private static final int TRACE_FLAG_RECENT_TASKS = 1 << 25;
        @IntDef(flag = true, prefix = "TRACE_FLAG_", value = {
                TRACE_FLAG_IS_RUNNING,
                TRACE_FLAG_SYSTEM_PROCESS,
                TRACE_FLAG_PENDING_FINISH_ATTACH,
                TRACE_FLAG_RUNNING_REMOTE_ANIMATION,
                TRACE_FLAG_HAS_ACTIVITIES,
                TRACE_FLAG_ACTIVITY_VISIBLE,
                TRACE_FLAG_ACTIVITY_PAUSED,
                TRACE_FLAG_ACTIVITY_STOPPING,
                TRACE_FLAG_ACTIVE_INSTRUMENTATION,
                TRACE_FLAG_FOREGROUND_SERVICES,
                TRACE_FLAG_NON_SHORT_FGS,
                TRACE_FLAG_EXTERNAL_PROCESS_HANDLE,
                TRACE_FLAG_OVERLAY_UI,
                TRACE_FLAG_FORCED_TO_IMPORTANT,
                TRACE_FLAG_TOAST_ACTIVE,
                TRACE_FLAG_BACKUP_PROCESS,
                TRACE_FLAG_STARTED_SERVICES,
                TRACE_FLAG_EXECUTING_SERVICES,
                TRACE_FLAG_RECEIVING_BROADCAST,
                TRACE_FLAG_HEAVY_WEIGHT_PROCESS,
                TRACE_FLAG_HOME_PROCESS,
                TRACE_FLAG_PROVIDER_RETAIN_TIME,
                TRACE_FLAG_PREVIOUS_PROCESS,
                TRACE_FLAG_TREAT_LIKE_ACTIVITY,
                TRACE_FLAG_CLIENT_ACTIVITIES,
                TRACE_FLAG_RECENT_TASKS,
        })
        @Retention(RetentionPolicy.SOURCE)
        @interface TraceFlags {}
        // LINT.ThenChange(
        //     /proto/tracing/frameworks_base_track_event.proto:ProcStateControllerTraceFlags)

        /** Computes and returns the tracing flags for a given process node. */
        @GuardedBy({"mServiceLock", "mProcLock"})
        private @TraceFlags int getTraceFlags(@NonNull ProcessNode node) {
            final int activityFlags = node.getActivityStateFlags();
            boolean hasExternalProcessHandle = false;
            for (int index = node.getNumberOfProviders() - 1; index >= 0; index--) {
                if (node.getHasExternalProcessHandles(index)) {
                    hasExternalProcessHandle = true;
                    break;
                }
            }

            return (node.isProcessRunning() ? TRACE_FLAG_IS_RUNNING : 0)
                    | (node.getMaxAdj() <= FOREGROUND_APP_ADJ ? TRACE_FLAG_SYSTEM_PROCESS : 0)
                    | (node.isPendingFinishAttach() ? TRACE_FLAG_PENDING_FINISH_ATTACH : 0)
                    | (node.isRunningRemoteAnimation() ? TRACE_FLAG_RUNNING_REMOTE_ANIMATION : 0)
                    | (node.getHasActivities() ? TRACE_FLAG_HAS_ACTIVITIES : 0)
                    | ((activityFlags & ACTIVITY_STATE_FLAG_IS_VISIBLE) != 0
                    ? TRACE_FLAG_ACTIVITY_VISIBLE : 0)
                    | ((activityFlags & ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED) != 0
                    ? TRACE_FLAG_ACTIVITY_PAUSED : 0)
                    | ((activityFlags & ACTIVITY_STATE_FLAG_IS_STOPPING) != 0
                    ? TRACE_FLAG_ACTIVITY_STOPPING : 0)
                    | (node.hasActiveInstrumentation() ? TRACE_FLAG_ACTIVE_INSTRUMENTATION : 0)
                    | (node.hasForegroundServices() ? TRACE_FLAG_FOREGROUND_SERVICES : 0)
                    | (node.hasNonShortForegroundServices() ? TRACE_FLAG_NON_SHORT_FGS : 0)
                    | (hasExternalProcessHandle ? TRACE_FLAG_EXTERNAL_PROCESS_HANDLE : 0)
                    | (node.hasOverlayUi() ? TRACE_FLAG_OVERLAY_UI : 0)
                    | (node.isForcedToImportant() ? TRACE_FLAG_FORCED_TO_IMPORTANT : 0)
                    | (node.isToastActive() ? TRACE_FLAG_TOAST_ACTIVE : 0)
                    | (node.isBackupProcess(mGlobalArgs) ? TRACE_FLAG_BACKUP_PROCESS : 0)
                    | (node.hasStartedServices() ? TRACE_FLAG_STARTED_SERVICES : 0)
                    | (node.hasExecutingServices() ? TRACE_FLAG_EXECUTING_SERVICES : 0)
                    | (node.isReceivingBroadcast() ? TRACE_FLAG_RECEIVING_BROADCAST : 0)
                    | (node.isHeavyWeightProcess(mGlobalArgs) ? TRACE_FLAG_HEAVY_WEIGHT_PROCESS : 0)
                    | (node.isHomeProcess(mGlobalArgs) ? TRACE_FLAG_HOME_PROCESS : 0)
                    | (node.getProviderRetainTimeMs(mGlobalArgs) > mGlobalArgs.getNowMs()
                    ? TRACE_FLAG_PROVIDER_RETAIN_TIME : 0)
                    | (node.isPreviousProcess(mGlobalArgs) ? TRACE_FLAG_PREVIOUS_PROCESS : 0)
                    | (node.isTreatLikeActivity() ? TRACE_FLAG_TREAT_LIKE_ACTIVITY : 0)
                    | (node.hasClientActivities() ? TRACE_FLAG_CLIENT_ACTIVITIES : 0)
                    | (node.hasRecentTasks() ? TRACE_FLAG_RECENT_TASKS : 0);
        }

        @GuardedBy("mProcLock")
        private boolean mIsFullUpdate;
        @GuardedBy("mProcLock")
        private @OomAdjReason int mOomAdjReason;
        @GuardedBy("mProcLock")
        private int mTotalProcesses;
        @GuardedBy("mProcLock")
        private int mDiscrepantProcesses;
        @GuardedBy("mProcLock")
        private int mKnownDiscrepantProcesses;

        /**
         * Resets the trace counters and updates the trace context for a new evaluation run.
         *
         * @param isFullUpdate true if tracing a full graph update, false for a partial update.
         * @param oomAdjReason the reason for the OOM adjustment.
         */
        @GuardedBy("mProcLock")
        private void setup(boolean isFullUpdate, @OomAdjReason int oomAdjReason) {
            mIsFullUpdate = isFullUpdate;
            mOomAdjReason = oomAdjReason;
            mTotalProcesses = 0;
            mDiscrepantProcesses = 0;
            mKnownDiscrepantProcesses = 0;
        }

        /**
         * Traces the process states for a full update.
         *
         * @param systemNode the root system node of the graph.
         * @param oomAdjReason the reason for the OOM adjustment.
         */
        @GuardedBy({"mServiceLock", "mProcLock"})
        void traceFullUpdate(@NonNull GraphNode systemNode, @OomAdjReason int oomAdjReason) {
            setup(/*isFullUpdate=*/ true, oomAdjReason);
            systemNode.forEachOutgoingEdge(mTraceEdgeTargetConsumer);
            emitUpdateSummary();
        }

        /**
         * Traces the process states for a partial update.
         *
         * @param reachableNodes the list of reachable nodes affected by the update.
         * @param oomAdjReason the reason for the OOM adjustment.
         */
        @GuardedBy({"mServiceLock", "mProcLock"})
        void tracePartialUpdate(@NonNull List<ProcessNode> reachableNodes,
                @OomAdjReason int oomAdjReason) {
            setup(/*isFullUpdate=*/ false, oomAdjReason);
            for (int i = 0, size = reachableNodes.size(); i < size; i++) {
                traceNode(reachableNodes.get(i));
            }
            emitUpdateSummary();
        }

        /** Traces the target process node of a graph edge. */
        @GuardedBy({"mServiceLock", "mProcLock"})
        private void traceEdgeTarget(@NonNull GraphEdge edge) {
            final ProcessNode target = edge.getTarget();
            if (target != null) {
                traceNode(target);
            }
        }
        private final Consumer<GraphEdge> mTraceEdgeTargetConsumer = this::traceEdgeTarget;

        /** Traces a single process node and updates the discrepancy counters. */
        @GuardedBy({"mServiceLock", "mProcLock"})
        private void traceNode(@NonNull ProcessNode node) {
            mTotalProcesses++;
            if (isDiscrepant(node)) {
                mDiscrepantProcesses++;
                if (node.getProcStateInconsistentBehaviors() != 0) {
                    mKnownDiscrepantProcesses++;
                }
                emitNodeUpdate(node);
            }
        }

        /** Emits a summary trace event to the Perfetto validation track. */
        @GuardedBy({"mServiceLock", "mProcLock"})
        private void emitUpdateSummary() {
            PerfettoTrace.instant(PerfettoCategories.PSC_VALIDATION_CATEGORY, "proc_state_summary")
                    .usingProcessNamedTrack(PSC_VALIDATION_TRACK_NAME.hashCode(),
                            PSC_VALIDATION_TRACK_NAME)
                    .beginProto()
                    .beginNested(FrameworksBaseTrackEvent.PROC_STATE_SUMMARY_EVENT)
                    .addField(AndroidProcStateSummaryEvent.IS_FULL_UPDATE,
                            mIsFullUpdate ? 1 : 0)
                    .addField(AndroidProcStateSummaryEvent.REASON, mOomAdjReason)
                    .addField(AndroidProcStateSummaryEvent.TOTAL_PROCESSES, mTotalProcesses)
                    .addField(AndroidProcStateSummaryEvent.DISCREPANT_PROCESSES,
                            mDiscrepantProcesses)
                    .addField(AndroidProcStateSummaryEvent.KNOWN_DISCREPANT_PROCESSES,
                            mKnownDiscrepantProcesses)
                    .endNested()
                    .endProto()
                    .emit();
        }

        /** Emits a detailed trace event for a process node. */
        @GuardedBy({"mServiceLock", "mProcLock"})
        private void emitNodeUpdate(@NonNull ProcessNode node) {
            final @ProcessState int procState = node.getProcState();
            final @ProcessState int legacyProcState = node.getCurProcState();
            final @TraceFlags int flags = getTraceFlags(node);

            PerfettoTrace.instant(PerfettoCategories.PSC_VALIDATION_CATEGORY, "proc_state_update")
                    .usingProcessNamedTrack(PSC_VALIDATION_TRACK_NAME.hashCode(),
                            PSC_VALIDATION_TRACK_NAME)
                    .beginProto()
                    .beginNested(FrameworksBaseTrackEvent.PROC_STATE_UPDATE_EVENT)
                    .addField(AndroidProcStateUpdateEvent.IS_FULL_UPDATE, mIsFullUpdate ? 1 : 0)
                    .addField(AndroidProcStateUpdateEvent.REASON, mOomAdjReason)
                    .addField(AndroidProcStateUpdateEvent.PID, node.getPid())
                    .addField(AndroidProcStateUpdateEvent.PROC_STATE,
                            ActivityManager.processStateAmToProto(procState))
                    .addField(AndroidProcStateUpdateEvent.LEGACY_PROC_STATE,
                            ActivityManager.processStateAmToProto(legacyProcState))
                    .addField(AndroidProcStateUpdateEvent.OOM_ADJ, node.getCurAdj())
                    .addField(AndroidProcStateUpdateEvent.FLAGS, flags)
                    .addField(AndroidProcStateUpdateEvent.KNOWN_INCONSISTENT_BEHAVIOR,
                            node.getProcStateInconsistentBehaviors())
                    .endNested()
                    .endProto()
                    .emit();
        }

        /**
         * Returns whether the process state computed by the controller differs from the legacy
         * OomAdjuster.
         */
        @GuardedBy("mProcLock")
        private boolean isDiscrepant(@NonNull ProcessNode node) {
            return node.getProcState() != node.getCurProcState();
        }
    }
}
