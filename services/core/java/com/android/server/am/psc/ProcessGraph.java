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

import static android.app.ActivityManager.MIN_PROCESS_STATE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_ALL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_NONE;
import static android.app.ActivityManager.PROCESS_STATE_UNKNOWN;

import static com.android.server.am.psc.Constants.OomAdjust;
import static com.android.server.am.psc.OomAdjuster.ALL_CPU_TIME_CAPABILITIES;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NORMAL;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessCapability;
import android.app.ActivityManager.ProcessState;
import android.content.pm.ServiceInfo;
import android.content.pm.ServiceInfo.ForegroundServiceType;
import android.os.PerfettoCategories;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.server.am.Flags;
import com.android.server.am.psc.OomAdjuster.CpuTimeReasons;
import com.android.server.am.psc.OomAdjuster.ImplicitCpuTimeReasons;
import com.android.server.am.psc.OomAdjusterImpl.Connection.CpuTimeTransmissionType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A container class for the process graph elements. This class encapsulates nodes and edges that
 * represent processes and their relationships (like service bindings and content provider
 * connections) to facilitate graph-based propagation of importance values like capabilities and
 * process states.
 */
@RavenwoodKeepWholeClass
final class ProcessGraph {
    private static final String TAG = "ProcessGraph";

    // Prevent instantiation of this container class.
    private ProcessGraph() {}

    /**
     * Returns {@code true} if process graph computation is enabled.
     *
     * <p>The process graph is used by both {@link CapabilityController} and
     * {@link ProcStateController} to track process dependencies and propagate importance.
     */
    static boolean isEnabled() {
        return Flags.enableCapabilityControllerComputation()
                || Flags.enableProcstateControllerComputation();
    }

    /**
     * Cached trace enabled state.
     *
     * <p>The {@link PerfettoCategories#PSC_VALIDATION_CATEGORY} might be enabled or disabled in
     * the middle of an OOM update. We use this flag to make sure the flag won't be changed
     * during the OOM update.
     */
    private static volatile boolean sIsTraceEnabled = false;

    /**
     * Updates the cached trace enabled state.
     *
     * <p>Only called when {@link #isEnabled()} is true.
     */
    static void updateIsTraceEnabled() {
        sIsTraceEnabled = PerfettoCategories.PSC_VALIDATION_CATEGORY.isEnabled();
    }

    /** Returns whether tracing is enabled for the process state controller. */
    static boolean isTraceEnabled() {
        return sIsTraceEnabled;
    }

    /** Encapsulates the global arguments needed for evaluating process states in the graph. */
    static final class GlobalArgs {
        /** The global state of OomAdjuster. */
        private final @NonNull OomAdjuster.GlobalState mOomGlobalState;
        /** The constants used by OomAdjuster. */
        private final @NonNull OomAdjuster.Constants mOomConstants;

        /** The current process state of the top application. */
        private @ProcessState int mProcessStateCurTop;
        /** The process node of the current top application. */
        private @Nullable ProcessNode mTopAppNode;
        /** The current system time in milliseconds. */
        private long mNowMs;

        GlobalArgs(@NonNull OomAdjuster.GlobalState oomGlobalState,
                @NonNull OomAdjuster.Constants oomConstants) {
            mOomGlobalState = Objects.requireNonNull(oomGlobalState);
            mOomConstants = Objects.requireNonNull(oomConstants);
        }

        /** Updates the global arguments with the current system state. */
        void updateArgs(@ProcessState int processStateCurTop,
                @Nullable ProcessNode topAppNode, long nowMs) {
            mProcessStateCurTop = processStateCurTop;
            mTopAppNode = topAppNode;
            mNowMs = nowMs;
        }

        @Nullable ProcessNode getTopAppNode() {
            return mTopAppNode;
        }

        @ProcessState int getProcessStateCurTop() {
            return mProcessStateCurTop;
        }

        long getNowMs() {
            return mNowMs;
        }

        /** Returns whether the device is awake (e.g., the screen is on). */
        boolean isAwake() {
            return mOomGlobalState.isAwake();
        }
    }

    /**
     * Represents a node within the process graph.
     *
     * <p>A node can be either a {@link ProcessNode}, representing a specific process,
     * or the {@link SystemNode}, representing the system itself as a source of importance.
     */
    abstract static class GraphNode {
        /** Whether the node is enqueued for capability propagation. */
        private boolean mIsEnqueued;

        /** Streams the outgoing edges of this node to {@code consumer}. */
        abstract void forEachOutgoingEdge(@NonNull Consumer<GraphEdge> consumer);

        /** Gets output capabilities from the node. */
        abstract @ProcessCapability int getCapability();

        /** Gets the process state from the node. */
        abstract @ProcessState int getProcState();

        final boolean isEnqueued() {
            return mIsEnqueued;
        }

        final void setEnqueued(boolean isEnqueued) {
            mIsEnqueued = isEnqueued;
        }
    }

    /**
     * A directional edge representing a relationship between nodes (processes) in the process
     * graph. It serves as a generic base class for defining how process importance values such as
     * capabilities, process states, and scheduling groups are propagated and evaluated across
     * different relationship types, including service bindings, content provider connections, and
     * intrinsic process attributes.
     *
     * <p>The source node of the edge is the process or system that provides the context for the
     * propagation, while the target node is the process whose state is being evaluated and updated.
     *
     * <p>This class is utilized by specialized controllers such as {@link CapabilityController}
     * during graph traversal to determine process importance values by evaluating policies
     * associated with each edge.
     */
    abstract static class GraphEdge {
        /** The cached value of {@link #evaluateCapabilityFilter}. */
        private @ProcessCapability int mCachedCapabilityFilter = PROCESS_CAPABILITY_NONE;

        /** The process state propagated through this edge. */
        private @ProcessState int mProcState = PROCESS_STATE_UNKNOWN;

        @ProcessCapability int getCachedCapabilityFilter() {
            return mCachedCapabilityFilter;
        }

        /** Updates the cached capability filter by evaluating the edge's properties. */
        void updateCachedCapabilityFilter(@NonNull GlobalArgs globalArgs) {
            mCachedCapabilityFilter = evaluateCapabilityFilter(globalArgs);
        }

        /** Gets CPU time reasons output by this edge. */
        abstract @CpuTimeReasons int getCpuTimeReasons();

        /** Gets implicit CPU time reasons output by this edge. */
        abstract @ImplicitCpuTimeReasons int getImplicitCpuTimeReasons();

        /** Returns the source node of the edge. */
        abstract @NonNull GraphNode getSource();

        /**
         * Returns the target node of the edge, which is by construction always a
         * {@link ProcessNode}. For binding edges, returns {@code null} if the host process record
         * is {@code null}.
         */
        abstract @Nullable ProcessNode getTarget();

        /**
         * Evaluates whether the edge propagates each capability.
         *
         * @return a bitmask where each bit indicates whether the edge propagates a capability.
         */
        abstract @ProcessCapability int evaluateCapabilityFilter(@NonNull GlobalArgs globalArgs);

        @ProcessState int getProcState() {
            return mProcState;
        }

        /** Updates the process state by evaluating the edge's properties. */
        void updateProcState(@NonNull GlobalArgs globalArgs) {
            mProcState = Math.max(getSource().getProcState(), evaluateProcState(globalArgs));
        }

        /** Resets the process state for this edge to {@link PROCESS_STATE_UNKNOWN}. */
        void resetProcState() {
            mProcState = PROCESS_STATE_UNKNOWN;
        }

        /**
         * Evaluates the process state that should be propagated through this edge.
         *
         * @return the evaluated {@link ProcessState}.
         */
        protected abstract @ProcessState int evaluateProcState(@NonNull GlobalArgs globalArgs);
    }

    /** Represents the system node in the process graph, acting as the root source of importance. */
    static final class SystemNode extends GraphNode {
        private static @Nullable SystemNode sInstance;

        /** Initializes the singleton instance of SystemNode. */
        static void initInstance(@NonNull ProcessListInternal processList) {
            sInstance = new SystemNode(processList);
        }

        /**
         * Returns the singleton instance of SystemNode.
         *
         * @throws IllegalStateException if the instance has not been initialized.
         */
        static @NonNull SystemNode getInstance() {
            if (sInstance == null) {
                throw new IllegalStateException("SystemNode is not initialized");
            }
            return sInstance;
        }

        /** A reference to the underlying ProcessListInternal to retrieve all processes. */
        private final @NonNull ProcessListInternal mProcessList;

        private SystemNode(@NonNull ProcessListInternal processList) {
            mProcessList = Objects.requireNonNull(processList);
        }

        @Override
        void forEachOutgoingEdge(@NonNull Consumer<GraphEdge> consumer) {
            final List<? extends ProcessRecordInternal> processes =
                    mProcessList.getLruProcessesLOSP();
            for (int i = processes.size() - 1; i >= 0; i--) {
                consumer.accept(processes.get(i).getProcessEdge());
            }
        }

        @Override
        @ProcessCapability int getCapability() {
            return PROCESS_CAPABILITY_ALL;
        }

        /**
         * Returns the cached process state of the system node, which is always
         * {@link ActivityManager#MIN_PROCESS_STATE}.
         */
        @Override
        @ProcessState int getProcState() {
            return MIN_PROCESS_STATE;
        }
    }

    /**
     * Represents a process within the process graph. Each node is embedded within a
     * {@link ProcessRecordInternal}.
     *
     * <p>This class stores the calculated importance values such as capabilities and the process
     * state for the process. The calculated values are used by specialized controllers such as
     * {@link CapabilityController} to evaluate the node's outgoing edges, which are service or
     * provider bindings, to determine the importance of the edges' target processes during
     * graph traversal.
     */
    static class ProcessNode extends GraphNode {
        /** A reference to the underlying ProcessRecordInternal. */
        private final @NonNull ProcessRecordInternal mProc;

        /** The ActivityManagerService object, which can only be used as a lock object. */
        @SuppressWarnings("unused")
        final @NonNull Object mServiceLock;

        /** The ActivityManagerGlobalLock object, which can only be used as a lock object. */
        @SuppressWarnings("unused")
        final @NonNull Object mProcLock;

        /** Capabilities granted to this process. */
        @GuardedBy("mProcLock")
        private @ProcessCapability int mCapability = PROCESS_CAPABILITY_NONE;

        /**
         * Reasons for granting {@link ActivityManager#PROCESS_CAPABILITY_CPU_TIME} to this process.
         */
        @GuardedBy("mProcLock")
        private @CpuTimeReasons int mCpuTimeReasons = CPU_TIME_REASON_NONE;

        /**
         * Reasons for granting {@link ActivityManager#PROCESS_CAPABILITY_IMPLICIT_CPU_TIME} to this
         * process.
         */
        @GuardedBy("mProcLock")
        private @ImplicitCpuTimeReasons int mImplicitCpuTimeReasons = IMPLICIT_CPU_TIME_REASON_NONE;

        /**
         * Whether this process node has
         * {@link ActivityManager#PROCESS_CAPABILITY_IMPLICIT_CPU_TIME} intrinsically
         * (i.e., not propagated from other processes).
         *
         * <p>If true, this process will get {@link OomAdjuster#IMPLICIT_CPU_TIME_REASON_OTHER}.
         */
        // TODO: b/479393330 - Remove this property and evaluate implicit CPU time directly from
        //                     ProcessRecordInternal once the computation can be decoupled from
        //                     oomadj.
        @GuardedBy("mProcLock")
        private boolean mHasIntrinsicImplicitCpuTime;

        /**
         * Whether this process has a user interface.
         *
         * TODO: b/485393520 - Replace {@link ProcessRecordInternal#mSystemNoUi} field
         *                     with `getMaxAdj() <= Constants.FOREGROUND_APP_ADJ && !mHasUi`
         *                     after rolling out ProcStateController.
         */
        @GuardedBy("mProcLock")
        private boolean mHasUi;

        /** The process state of this process, calculated by {@link ProcStateController}. */
        @GuardedBy("mProcLock")
        private @ProcessState int mProcState = PROCESS_STATE_UNKNOWN;

        /**
         * A bitmask representing known inconsistent behaviors between {@link ProcStateController}
         * and the legacy OomAdjuster.
         */
        @GuardedBy("mProcLock")
        private @ProcStateController.Tracer.InconsistentBehavior int
                mProcStateInconsistentBehaviors = 0;

        /**
         * Constructs a new ProcessNode.
         *
         * @param proc the underlying ProcessRecordInternal.
         * @param serviceLock the lock protecting service-related operations.
         * @param procLock the lock protecting process-related operations.
         */
        ProcessNode(@NonNull ProcessRecordInternal proc, @NonNull Object serviceLock,
                @NonNull Object procLock) {
            mProc = Objects.requireNonNull(proc);
            mServiceLock = Objects.requireNonNull(serviceLock);
            mProcLock = Objects.requireNonNull(procLock);
        }

        /** Returns {@code true} if this node is the heavy-weight process. */
        boolean isHeavyWeightProcess(@NonNull GlobalArgs args) {
            return mProc == args.mOomGlobalState.getHeavyWeightProcess();
        }

        /** Returns {@code true} if this node is the home process. */
        boolean isHomeProcess(@NonNull GlobalArgs args) {
            return mProc == args.mOomGlobalState.getHomeProcess();
        }

        /** Returns {@code true} if this node is a backup process. */
        boolean isBackupProcess(@NonNull GlobalArgs args) {
            return mProc == args.mOomGlobalState.getBackupTarget(mProc.userId);
        }

        /** Returns {@code true} if this node is the previous process. */
        boolean isPreviousProcess(@NonNull GlobalArgs args) {
            return mProc == args.mOomGlobalState.getPreviousProcess();
        }

        /**
         * Returns the deadline in milliseconds until which the process should be retained in
         * the "last activity" state due to having hosted a content provider.
         */
        long getProviderRetainTimeMs(@NonNull GlobalArgs args) {
            return mProc.getProviders().getLastProviderTime()
                    + args.mOomConstants.mContentProviderRetainTime;
        }

        /** Returns whether this process is currently awake or running a remote animation. */
        // LINT.IfChange(ProcessNode_isScreenOnOrAnimating)
        @GuardedBy("mServiceLock")
        boolean isScreenOnOrAnimating(@NonNull GlobalArgs args) {
            return args.mOomGlobalState.isAwake() || isRunningRemoteAnimation();
        }
        // LINT.ThenChange(OomAdjuster.java:isScreenOnOrAnimatingLocked)

        /** Returns whether this process is the one currently showing UI while dozing. */
        // LINT.IfChange(ProcessNode_isVisibleDozeUiProcess)
        boolean isVisibleDozeUiProcess(@NonNull GlobalArgs args) {
            return mProc == args.mOomGlobalState.getShowingUiWhileDozingProcess();
        }
        // LINT.ThenChange(OomAdjuster.java:isVisibleDozeUiProcess)

        // LINT.IfChange(ProcessNode_forEachOutgoingEdge)
        @Override
        @GuardedBy({"mServiceLock", "mProcLock"})
        void forEachOutgoingEdge(@NonNull Consumer<GraphEdge> consumer) {
            // Iterate over all outgoing ServiceBindingEdges from this node to non-sandbox service
            // nodes.
            final ProcessServiceRecordInternal psr = mProc.getServices();
            for (int i = psr.numberOfConnections() - 1; i >= 0; i--) {
                final ServiceBindingEdge edge =
                        psr.getConnectionInternalAt(i).getServiceBindingEdge();
                edge.updateTarget();
                final ProcessNode target = edge.getTarget();
                if (target == null || this == target || edge.isSandboxAttributedConnection()) {
                    continue;
                }
                consumer.accept(edge);
            }

            // Iterate over all outgoing ServiceBindingEdges from this node to sandbox service
            // nodes.
            for (int i = psr.numberOfSdkSandboxConnections() - 1; i >= 0; i--) {
                final ServiceBindingEdge edge = psr.getSdkSandboxConnectionInternalAt(i)
                        .getServiceBindingEdge();
                edge.updateTarget();
                final ProcessNode target = edge.getTarget();
                if (target == null || this == target) {
                    continue;
                }
                consumer.accept(edge);
            }

            // Iterate over all outgoing ProviderBindingEdges from this node to provider nodes.
            final ProcessProviderRecordInternal ppr = mProc.getProviders();
            for (int i = ppr.numberOfProviderConnections() - 1; i >= 0; i--) {
                final ProviderBindingEdge edge = ppr.getProviderConnectionInternalAt(i)
                        .getProviderBindingEdge();
                final ProcessNode target = edge.getTarget();
                if (target == null || this == target) {
                    continue;
                }
                consumer.accept(edge);
            }
        }
        // LINT.ThenChange(OomAdjusterImpl.java:forEachConnectionLSP)

        /**
         * Streams the incoming edges of this node to {@code consumer}. This method should only be
         * used when {@link Flags#enableCapabilityControllerComputation} is enabled.
         */
        // LINT.IfChange(ProcessNode_forEachIncomingEdge)
        @GuardedBy({"mServiceLock", "mProcLock"})
        void forEachIncomingEdge(@NonNull Consumer<GraphEdge> consumer) {
            // Visit the incoming ProcessEdge.
            consumer.accept(mProc.getProcessEdge());

            // Iterate over all incoming ServiceBindingEdges from client nodes to this node.
            final ProcessServiceRecordInternal psr = mProc.getServices();
            for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
                final ServiceRecordInternal s = psr.getRunningServiceInternalAt(i);
                for (int j = s.getConnectionsSize() - 1; j >= 0; j--) {
                    final ArrayList<? extends ConnectionRecordInternal> clist =
                            s.getConnectionAt(j);
                    for (int k = clist.size() - 1; k >= 0; k--) {
                        final ServiceBindingEdge edge = clist.get(k).getServiceBindingEdge();
                        if (this == edge.getSource()) continue;
                        edge.setTarget(this);
                        consumer.accept(edge);
                    }
                }
            }

            // Iterate over all incoming ProviderBindingEdges from client nodes to this node.
            final ProcessProviderRecordInternal ppr = mProc.getProviders();
            for (int i = ppr.numberOfProviders() - 1; i >= 0; i--) {
                final ContentProviderRecordInternal cpr = ppr.getProviderInternalAt(i);
                // cpr.getHostProcess() == null if the provider has not been published yet.
                if (cpr.getHostProcess() == null) continue;
                for (int j = cpr.numberOfConnections() - 1; j >= 0; j--) {
                    final ProviderBindingEdge edge =
                            cpr.getConnectionsAt(j).getProviderBindingEdge();
                    if (edge.getTarget() == null || this == edge.getSource()) continue;
                    consumer.accept(edge);
                }
            }
        }
        // LINT.ThenChange(OomAdjusterImpl.java:forEachClientConnectionLSP)

        @Override
        @GuardedBy("mProcLock")
        final @ProcessCapability int getCapability() {
            return mCapability;
        }

        @GuardedBy("mProcLock")
        final void clearCapability() {
            mCapability = PROCESS_CAPABILITY_NONE;
        }

        /**
         * Adds the given {@code capability} to the current capabilities of this process node.
         *
         * @param capability The capability to add.
         * @return {@code true} if the capabilities of this process node changed as a result of this
         * call.
         */
        @GuardedBy("mProcLock")
        final boolean addCapability(@ProcessCapability int capability) {
            final @ProcessCapability int oldCapability = mCapability;
            mCapability |= capability;
            return mCapability != oldCapability;
        }

        /**
         * Removes the given {@code capability} from the current capabilities of this process node.
         *
         * @param capability The capability to remove.
         */
        @GuardedBy("mProcLock")
        final void removeCapability(@ProcessCapability int capability) {
            mCapability &= ~capability;
        }

        @GuardedBy("mProcLock")
        final @CpuTimeReasons int getCpuTimeReasons() {
            return mCpuTimeReasons;
        }

        @GuardedBy("mProcLock")
        final void clearCpuTimeReasons() {
            mCpuTimeReasons = CPU_TIME_REASON_NONE;
        }

        /**
         * Adds the given {@code reasons} to the current CPU time reasons of this process node.
         *
         * @param reasons The CPU time reasons to add.
         * @return {@code true} if the CPU time reasons of this process node changed as a result of
         * this call.
         */
        @GuardedBy("mProcLock")
        final boolean addCpuTimeReasons(@CpuTimeReasons int reasons) {
            final @CpuTimeReasons int oldReasons = mCpuTimeReasons;
            mCpuTimeReasons |= reasons;
            return mCpuTimeReasons != oldReasons;
        }

        @GuardedBy("mProcLock")
        final @ImplicitCpuTimeReasons int getImplicitCpuTimeReasons() {
            return mImplicitCpuTimeReasons;
        }

        @GuardedBy("mProcLock")
        final void clearImplicitCpuTimeReasons() {
            mImplicitCpuTimeReasons = IMPLICIT_CPU_TIME_REASON_NONE;
        }

        /**
         * Adds the given {@code reasons} to the current implicit CPU time reasons of this process
         * node.
         *
         * @param reasons The implicit CPU time reasons to add.
         * @return {@code true} if the implicit CPU time reasons of this process node changed as a
         * result of this call.
         */
        @GuardedBy("mProcLock")
        final boolean addImplicitCpuTimeReasons(@ImplicitCpuTimeReasons int reasons) {
            final @ImplicitCpuTimeReasons int oldReasons = mImplicitCpuTimeReasons;
            mImplicitCpuTimeReasons |= reasons;
            return mImplicitCpuTimeReasons != oldReasons;
        }

        // TODO: b/483182189 - Move state getters below to ProcessEdge.
        @GuardedBy("mProcLock")
        boolean hasIntrinsicImplicitCpuTime() {
            return mHasIntrinsicImplicitCpuTime;
        }

        @GuardedBy("mProcLock")
        void setHasIntrinsicImplicitCpuTime(boolean hasIntrinsicImplicitCpuTime) {
            mHasIntrinsicImplicitCpuTime = hasIntrinsicImplicitCpuTime;
        }

        /**
         * Updates the cached state of this process node by evaluating the state of its underlying
         * process record.
         *
         * <p>Currently, this method updates the {@link #hasUi()} flag.</p>
         */
        @GuardedBy({"mServiceLock", "mProcLock"})
        void updateCachedFields(@NonNull GlobalArgs globalArgs) {
            // LINT.IfChange(ProcessNode_updateHasUi)
            setHasUi(this == globalArgs.getTopAppNode()
                    || getHasTopUi()
                    || getHasVisibleActivities());
            // LINT.ThenChange(
            //     OomAdjusterImpl.java:computeOomAdjLSP_maxAdjBelowForeground|
            //     ProcStateController.java:ProcessEdge_evaluateSystemProcessPolicy)
        }

        /** Returns whether this process node has any started services. */
        @GuardedBy("mServiceLock")
        boolean hasStartedServices() {
            return mProc.getServices().getNumStartedServices() > 0;
        }

        @GuardedBy("mProcLock")
        boolean hasUi() {
            return mHasUi;
        }

        @GuardedBy("mProcLock")
        void setHasUi(boolean hasUi) {
            mHasUi = hasUi;
        }

        @Override
        @GuardedBy("mProcLock")
        @ProcessState int getProcState() {
            return mProcState;
        }

        @GuardedBy("mProcLock")
        void setProcState(@ProcessState int procState) {
            mProcState = procState;
        }

        /**
         * Sets initial process state, capabilities, and CPU time reasons for an attaching process.
         *
         * <p>The initial capability should contain all CPU time capabilities (i.e.
         * {@link OomAdjuster#ALL_CPU_TIME_CAPABILITIES}) to prevent a freshly attached process
         * from being frozen before it completes attach. A WTF is logged if any CPU time capability
         * is missing.
         *
         * @param procState The initial process state.
         * @param capability The initial capability flags.
         */
        // LINT.IfChange(ProcessNode_setAttachingProcessStates)
        @GuardedBy("mProcLock")
        void setAttachingProcessStates(@ProcessState int procState,
                @ProcessCapability int capability) {
            if ((capability & ALL_CPU_TIME_CAPABILITIES) != ALL_CPU_TIME_CAPABILITIES) {
                Slog.wtf(TAG,
                        "Attaching process capability must include ALL_CPU_TIME_CAPABILITIES, got: "
                        + capability);
                capability |= ALL_CPU_TIME_CAPABILITIES;
            }
            mProcState = procState;
            mCapability = capability;
            mCpuTimeReasons = CPU_TIME_REASON_OTHER;
            mImplicitCpuTimeReasons = IMPLICIT_CPU_TIME_REASON_OTHER;
            mHasIntrinsicImplicitCpuTime = true;
        }
        // LINT.ThenChange(OomAdjuster.java:setAttachingProcessStatesLSP)

        @GuardedBy("mProcLock")
        @ProcStateController.Tracer.InconsistentBehavior int getProcStateInconsistentBehaviors() {
            return mProcStateInconsistentBehaviors;
        }

        /** Clears all known inconsistent behaviors for this process node. */
        @GuardedBy("mProcLock")
        void clearProcStateInconsistentBehaviors() {
            mProcStateInconsistentBehaviors = 0;
        }

        /** Adds the known inconsistent behavior for this process node. */
        @GuardedBy("mProcLock")
        void addProcStateInconsistentBehavior(
                @ProcStateController.Tracer.InconsistentBehavior int behavior) {
            mProcStateInconsistentBehaviors |= behavior;
        }

        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        final int getPid() {
            return mProc.getPid();
        }

        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        final @OomAdjust int getCurAdj() {
            return mProc.getCurAdj();
        }

        @GuardedBy("mServiceLock")
        int getMaxAdj() {
            return mProc.getMaxAdj();
        }

        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        boolean isProcessRunning() {
            return mProc.isProcessRunning();
        }

        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        boolean isCurAllowListed() {
            final UidRecordInternal uidRec = mProc.getUidRecord();
            return uidRec != null && uidRec.isCurAllowListed();
        }

        @GuardedBy("mServiceLock")
        boolean isRunningRemoteAnimation() {
            return mProc.isRunningRemoteAnimation();
        }

        @GuardedBy("mServiceLock")
        boolean getHasActivities() {
            return mProc.getHasActivities();
        }

        @GuardedBy("mServiceLock")
        boolean getHasVisibleActivities() {
            return mProc.getHasVisibleActivities();
        }

        @GuardedBy("mServiceLock")
        boolean getHasTopUi() {
            return mProc.getHasTopUi();
        }

        @GuardedBy("mServiceLock")
        boolean getHasShownUi() {
            return mProc.getHasShownUi();
        }

        @GuardedBy("mServiceLock")
        int getActivityStateFlags() {
            return mProc.getActivityStateFlags();
        }

        @GuardedBy("mServiceLock")
        long getPerceptibleTaskStoppedTimeMillis() {
            return mProc.getPerceptibleTaskStoppedTimeMillis();
        }

        @GuardedBy("mServiceLock")
        boolean hasRecentTasks() {
            return mProc.getHasRecentTasks();
        }

        @GuardedBy("mServiceLock")
        boolean isReceivingBroadcast() {
            return mProc.getReceivers().isReceivingBroadcast();
        }

        @GuardedBy("mServiceLock")
        boolean isPendingFinishAttach() {
            return mProc.isPendingFinishAttach();
        }

        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        boolean hasActiveInstrumentation() {
            return mProc.hasActiveInstrumentation();
        }

        @GuardedBy("mServiceLock")
        boolean hasOverlayUi() {
            return mProc.getHasOverlayUi();
        }

        @GuardedBy("mServiceLock")
        boolean isForcedToImportant() {
            return mProc.isForcedToImportant();
        }

        @GuardedBy("mServiceLock")
        boolean isToastActive() {
            return mProc.isToastActive();
        }

        boolean hasForegroundServices() {
            return mProc.getServices().hasForegroundServices();
        }

        boolean hasNonShortForegroundServices() {
            return mProc.getServices().hasNonShortForegroundServices();
        }

        boolean areAllShortForegroundServicesProcstateTimedOut(long nowMs) {
            return mProc.getServices().areAllShortForegroundServicesProcstateTimedOut(nowMs);
        }

        /** Returns {@code true} if this node is marked to be treated like an activity. */
        boolean isTreatLikeActivity() {
            return mProc.getServices().isTreatLikeActivity();
        }

        /** @return Whether the process has client activities. */
        boolean hasClientActivities() {
            return mProc.getServices().hasClientActivities();
        }

        boolean hasForegroundActivities() {
            return mProc.getHasForegroundActivities();
        }

        boolean isFreezeDebouncing(long nowMs) {
            return mProc.isFreezeDebouncing(nowMs);
        }

        boolean hasExecutingServices() {
            return mProc.getServices().hasExecutingServices();
        }

        int getNumberOfRunningServices() {
            return mProc.getServices().numberOfRunningServices();
        }

        /**
         * @param index The index of the running service to check.
         * @return {@code true} if the service at the given index is a foreground service.
         */
        boolean isForegroundService(int index) {
            return getRunningServiceAt(index).isForeground();
        }

        /**
         * @param index The index of the running service to check.
         *              <p>Note: The caller is responsible for ensuring that the service at the
         *              given index is a foreground service
         *              (e.g., by calling {@link #isForegroundService}) before calling this method.
         * @return {@code true} if the FGS at the given index is allowed to have while-in-use
         * capabilities.
         */
        boolean isFgsAllowedWiuForCapabilities(int index) {
            return getRunningServiceAt(index).isFgsAllowedWiu_forCapabilities();
        }

        /**
         * @param index The index of the running service to get the FGS type from.
         *              <p>Note: The caller is responsible for ensuring that the service at the
         *              given index is a foreground service
         *              (e.g., by calling {@link #isForegroundService}) before calling this method.
         * @return The foreground service type of the service at the given index.
         */
        @ForegroundServiceType int getForegroundServiceType(int index) {
            return getRunningServiceAt(index).getForegroundServiceType();
        }

        /** Returns the number of content providers in this process. */
        int getNumberOfProviders() {
            return mProc.getProviders().numberOfProviders();
        }

        /** Returns if the content provider at the given index has external process handles. */
        boolean getHasExternalProcessHandles(int index) {
            return mProc.getProviders().getProviderInternalAt(index).getHasExternalProcessHandles();
        }


        @GuardedBy(anyOf = {"mServiceLock", "mProcLock"})
        @ProcessState int getCurProcState() {
            return mProc.getCurProcState();
        }

        final @ProcessCapability int getOomAdjusterCapability() {
            return mProc.getCurCapability();
        }

        final @CpuTimeReasons int getOomAdjusterCpuTimeReasons() {
            return mProc.getCurCpuTimeReasons();
        }

        final @ImplicitCpuTimeReasons int getOomAdjusterImplicitCpuTimeReasons() {
            return mProc.getCurImplicitCpuTimeReasons();
        }

        private ServiceRecordInternal getRunningServiceAt(int index) {
            return mProc.getServices().getRunningServiceInternalAt(index);
        }
    }

    /**
     * An edge that determines the propagation of importance from the system to the process
     * based on the process's intrinsic attributes.
     */
    static final class ProcessEdge extends GraphEdge {
        private final @NonNull ProcessNode mNode;

        /**
         * The cached reasons for granting {@link ActivityManager#PROCESS_CAPABILITY_CPU_TIME}
         * through this edge.
         */
        @GuardedBy("mNode.mProcLock")
        private @CpuTimeReasons int mCpuTimeReasons = CPU_TIME_REASON_NONE;

        ProcessEdge(@NonNull ProcessNode node) {
            mNode = Objects.requireNonNull(node);
        }

        @Override
        @GuardedBy("mNode.mProcLock")
        @CpuTimeReasons int getCpuTimeReasons() {
            return mCpuTimeReasons;
        }

        @GuardedBy("mNode.mProcLock")
        void addCpuTimeReasons(@CpuTimeReasons int reasons) {
            mCpuTimeReasons |= reasons;
        }

        @GuardedBy("mNode.mProcLock")
        void clearCpuTimeReasons() {
            mCpuTimeReasons = CPU_TIME_REASON_NONE;
        }

        @Override
        @ImplicitCpuTimeReasons int getImplicitCpuTimeReasons() {
            return mNode.hasIntrinsicImplicitCpuTime() ? IMPLICIT_CPU_TIME_REASON_OTHER
                    : IMPLICIT_CPU_TIME_REASON_NONE;
        }

        /** Returns the {@link SystemNode} singleton instance. */
        @Override
        @NonNull SystemNode getSource() {
            return SystemNode.getInstance();
        }

        @Override
        @NonNull ProcessNode getTarget() {
            return mNode;
        }

        @Override
        @ProcessCapability int evaluateCapabilityFilter(@NonNull GlobalArgs globalArgs) {
            return CapabilityController.evaluateFilter(this, globalArgs);
        }

        @Override
        protected @ProcessState int evaluateProcState(@NonNull GlobalArgs globalArgs) {
            return ProcStateController.evaluateProcState(this, globalArgs);
        }
    }

    /**
     * Edge that decides propagation through {@link ConnectionRecordInternal} from client to
     * service.
     */
    static class ServiceBindingEdge extends GraphEdge {
        private final @NonNull ConnectionRecordInternal mConn;
        /**
         * Source node of this edge. The node represents the client process. It is computed lazily
         * upon the first request and remains unchanged during the lifetime of this edge. This field
         * should always be accessed via {@link #getSource()} to ensure it's properly initialized.
         */
        private ProcessNode mSource;
        /**
         * Target node of this edge. The node represents the service host process. When
         * {@link ServiceRecordInternal#setHostProcess} is called, the host process record can
         * change or become {@code null}. Consequently, the target node may change during the
         * lifetime of this edge.
         *
         * {@link #updateTarget()} and {@link #setTarget(ProcessNode)} update the target node.
         * Either should be called before evaluating this edge in each update.
         */
        private ProcessNode mTarget;

        ServiceBindingEdge(@NonNull ConnectionRecordInternal conn) {
            mConn = Objects.requireNonNull(conn);
        }

        final boolean isSandboxAttributedConnection() {
            return mConn.getService().isSdkSandbox && mConn.getAttributedClient() != null;
        }

        /**
         * Checks if any of specific flags (int) is set for this connection.
         */
        final boolean hasFlags(int flags) {
            return hasFlags(Integer.toUnsignedLong(flags));
        }

        /**
         * Checks if any of specific flags (long) is set for this connection.
         *
         * @see ConnectionRecordInternal#hasFlag(long)
         */
        boolean hasFlags(long flags) {
            return mConn.hasFlag(flags);
        }

        long getFlags() {
            return mConn.getFlags();
        }

        @CpuTimeTransmissionType int getCpuTimeTransmissionType() {
            return mConn.cpuTimeTransmissionType();
        }

        @Override
        @CpuTimeReasons int getCpuTimeReasons() {
            return CapabilityController.getTransmittedCpuTimeReasons(getSource(),
                    getCpuTimeTransmissionType());
        }

        @Override
        @ImplicitCpuTimeReasons int getImplicitCpuTimeReasons() {
            return CapabilityController.getTransmittedImplicitCpuTimeReasons(getSource(),
                    getCpuTimeTransmissionType());
        }

        @Override
        @NonNull ProcessNode getSource() {
            if (mSource == null) {
                // Compute the source node and save it to mSource.
                // All the attributes used for the computation are final, so the source node is
                // immutable during the lifetime of this edge.
                // Note: This method is not thread-safe. However, since the ProcessNode computation
                // only relies on final attributes, multiple concurrent calls when mSource is null
                // will result in the same ProcessNode being computed and set. Thus, thread-unsafe
                // lazy initialization is acceptable here.
                final ServiceRecordInternal service = mConn.getService();
                final ProcessRecordInternal attributedClient = mConn.getAttributedClient();
                final ProcessRecordInternal client;
                // LINT.IfChange(ServiceBindingEdge_getServiceClient)
                if (service.isSdkSandbox && attributedClient != null) {
                    client = attributedClient;
                } else {
                    client = mConn.getClient();
                }
                // LINT.ThenChange(OomAdjusterImpl.java:forEachClientConnectionLSP)

                mSource = Objects.requireNonNull(client.getProcessNode());
            }
            return mSource;
        }

        @Override
        @Nullable ProcessNode getTarget() {
            return mTarget;
        }

        /**
         * Updates the target node of this edge.
         */
        final void updateTarget() {
            final ServiceRecordInternal service = mConn.getService();
            final ProcessRecordInternal host;
            // LINT.IfChange(ServiceBindingEdge_getServiceHost)
            if (service.isSdkSandbox) {
                host = service.getHostProcessInternal();
            } else {
                host = mConn.hasFlag(ServiceInfo.FLAG_ISOLATED_PROCESS)
                        ? service.getIsolationHostProcess() : service.getHostProcessInternal();
            }
            // LINT.ThenChange(OomAdjusterImpl.java:forEachConnectionLSP)
            mTarget = (host == null) ? null : host.getProcessNode();
        }

        /**
         * Sets the target node of this edge. Useful when the target node is already known
         * (e.g., when iterating over the incoming edges of a node).
         */
        final void setTarget(@NonNull ProcessNode target) {
            mTarget = Objects.requireNonNull(target);
        }

        @Override
        @ProcessCapability int evaluateCapabilityFilter(@NonNull GlobalArgs globalArgs) {
            return CapabilityController.evaluateFilter(this);
        }

        @Override
        protected @ProcessState int evaluateProcState(@NonNull GlobalArgs globalArgs) {
            return ProcStateController.evaluateProcState(this, globalArgs);
        }
    }

    /**
     * Edge that decides propagation through {@link ContentProviderConnectionInternal} from client
     * to content provider.
     */
    static class ProviderBindingEdge extends GraphEdge {
        private final @NonNull ContentProviderConnectionInternal mConn;

        ProviderBindingEdge(@NonNull ContentProviderConnectionInternal conn) {
            mConn = Objects.requireNonNull(conn);
        }

        @Override
        @CpuTimeReasons int getCpuTimeReasons() {
            return CapabilityController.getTransmittedCpuTimeReasons(getSource(),
                    CPU_TIME_TRANSMISSION_NORMAL);
        }

        @Override
        @ImplicitCpuTimeReasons int getImplicitCpuTimeReasons() {
            return CapabilityController.getTransmittedImplicitCpuTimeReasons(getSource(),
                    CPU_TIME_TRANSMISSION_NORMAL);
        }

        @Override
        @NonNull ProcessNode getSource() {
            return mConn.getClient().getProcessNode();
        }

        @Override
        @Nullable ProcessNode getTarget() {
            final ProcessRecordInternal provider = mConn.getProvider().getHostProcess();
            // The target can be null if the ContentProviderConnection is not yet associated with a
            // host process, or if the host process has died.
            if (provider == null) return null;
            return provider.getProcessNode();
        }

        @Override
        @ProcessCapability int evaluateCapabilityFilter(@NonNull GlobalArgs globalArgs) {
            return CapabilityController.evaluateFilter(this);
        }

        @Override
        protected @ProcessState int evaluateProcState(@NonNull GlobalArgs globalArgs) {
            return ProcStateController.evaluateProcState(this, globalArgs);
        }
    }
}
