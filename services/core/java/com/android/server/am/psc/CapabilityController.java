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
package com.android.server.am.psc;

import static android.app.ActivityManager.PROCESS_CAPABILITY_ALL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_BFSL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_CPU_TIME;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_CAMERA;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_LOCATION;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_IMPLICIT_CPU_TIME;
import static android.app.ActivityManager.PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS;
import static android.app.ActivityManager.PROCESS_CAPABILITY_NONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_UNKNOWN;
import static android.app.ActivityManager.getCapabilitiesSummary;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
import static android.media.audio.Flags.roForegroundAudioControl;

import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.Constants.PSC_VALIDATION_TRACK_NAME;
import static com.android.server.am.psc.OomAdjuster.ALL_CPU_TIME_CAPABILITIES;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_ALLOW_LIST;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_FREEZE_DEBOUNCE;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_LEGACY;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NONE;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NORMAL;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessCapability;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.content.Context;
import android.net.NetworkPolicyManager;
import android.os.PerfettoCategories;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Slog;

import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidCapabilitySummaryEvent;
import com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidCapabilityUpdateEvent;
import com.android.internal.FrameworksBaseTrackEventOuterClass.FrameworksBaseTrackEvent;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.server.am.Flags;
import com.android.server.am.psc.OomAdjuster.CpuTimeReasons;
import com.android.server.am.psc.OomAdjuster.ImplicitCpuTimeReasons;
import com.android.server.am.psc.OomAdjusterImpl.Connection.CpuTimeTransmissionType;
import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphEdge;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessEdge;
import com.android.server.am.psc.ProcessGraph.ProcessNode;
import com.android.server.am.psc.ProcessGraph.ProviderBindingEdge;
import com.android.server.am.psc.ProcessGraph.ServiceBindingEdge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** The class that computes capabilities and CPU time reasons for processes. */
@RavenwoodKeepWholeClass
final class CapabilityController {
    private static final String TAG = "CapabilityController";

    private final @NonNull GlobalArgs mGlobalArgs;

    /** Lock protecting service-related operations (typically ActivityManagerService.this). */
    @SuppressWarnings("unused")
    private final @NonNull Object mServiceLock;

    /** Lock protecting process-related operations (typically ActivityManagerService.mProcLock). */
    @SuppressWarnings("unused")
    private final @NonNull Object mProcLock;

    /**
     * Constructs a new CapabilityController.
     *
     * @param globalArgs the global arguments containing system state and time.
     * @param serviceLock the lock protecting service-related operations.
     * @param procLock the lock protecting process-related operations.
     */
    CapabilityController(@NonNull GlobalArgs globalArgs, @NonNull Object serviceLock,
            @NonNull Object procLock) {
        mGlobalArgs = Objects.requireNonNull(globalArgs);
        mServiceLock = Objects.requireNonNull(serviceLock);
        mProcLock = Objects.requireNonNull(procLock);
        mUpdateCachedCapabilityFilterConsumer =
                edge -> edge.updateCachedCapabilityFilter(mGlobalArgs);
    }

    /**
     * A bitmask of all capabilities that can be granted by a foreground service.
     * Used for an optimization in {@link #evaluateForegroundServicePolicy}.
     */
    private static final @ProcessCapability int ALL_FOREGROUND_SERVICE_CAPABILITIES =
            PROCESS_CAPABILITY_FOREGROUND_LOCATION | PROCESS_CAPABILITY_FOREGROUND_CAMERA
                    | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE
                    | PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;

    /**
     * A bitmask of capabilities that are revoked when the process state is worse than
     * {@link ActivityManager#PROCESS_STATE_BOUND_FOREGROUND_SERVICE}.
     */
    private static final @ProcessCapability int CAPABILITIES_REVOKED_ABOVE_BFGS =
            PROCESS_CAPABILITY_BFSL | PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;

    private final Consumer<GraphEdge> mUpdateCachedCapabilityFilterConsumer;
    private final Consumer<GraphEdge> mResetTargetConsumer =
            this::resetTarget;
    private static final Consumer<GraphEdge> sUpdateTargetConsumer =
            CapabilityController::updateTargetCapability;

    /**
     * Evaluates a filter by combining all the policies of a process edge and also updates its CPU
     * time reasons.
     */
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    static @ProcessCapability int evaluateFilter(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        edge.clearCpuTimeReasons();
        // TODO(b/473696073): Optimize: If all the capabilities that a policy is able to give are
        //  already given by its preceding policies, the policy evaluation can be skipped.
        return evaluateForegroundServicePolicy(edge)
                | evaluateProcStatePolicy(edge)
                | evaluateCpuTimePolicy(edge, globalArgs)
                | evaluateImplicitCpuTimePolicy(edge);
    }

    /**
     * Returns true if the target node of the process edge is a non-running, system, or attaching
     * process that requires special handling.
     */
    @GuardedBy("edge.getTarget().mServiceLock")
    private static boolean isSpecialProcessEdge(@NonNull ProcessEdge edge) {
        final ProcessNode node = edge.getTarget();
        return !node.isProcessRunning()
                || node.getMaxAdj() <= FOREGROUND_APP_ADJ
                || node.isPendingFinishAttach();
    }

    /**
     * Evaluates a filter for special process states (non-running, system, or attaching processes).
     */
    // LINT.IfChange(evaluateSpecialProcessEdge)
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    private static @ProcessCapability int evaluateSpecialProcessEdge(@NonNull ProcessEdge edge) {
        final ProcessNode node = edge.getTarget();
        if (!node.isProcessRunning()) {
            return PROCESS_CAPABILITY_NONE;
        }
        if (node.getMaxAdj() <= FOREGROUND_APP_ADJ) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            return revokeCapabilitiesAboveBfgs(
                    PROCESS_CAPABILITY_ALL, node.getCurProcState());
        }
        if (node.isPendingFinishAttach()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            return node.hasForegroundActivities()
                    ? PROCESS_CAPABILITY_ALL : ALL_CPU_TIME_CAPABILITIES;
        }
        return PROCESS_CAPABILITY_NONE;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:computeOomAdjLSP_isProcessNotRunning|
    //     OomAdjusterImpl.java:computeOomAdjLSP_maxAdjBelowForeground|
    //     OomAdjuster.java:setAttachingProcessStatesLSP
    // )

    /**
     * Revokes capabilities (BFSL and audio control) that are only allowed for process states
     * at or better than {@link ActivityManager#PROCESS_STATE_BOUND_FOREGROUND_SERVICE}.
     */
    private static @ProcessCapability int revokeCapabilitiesAboveBfgs(
            @ProcessCapability int capability, @ProcessState int procState) {
        if (procState <= PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            return capability;
        }
        return capability & ~CAPABILITIES_REVOKED_ABOVE_BFGS;
    }

    /**
     * Grants capabilities based on the process's foreground services. This includes BFSL for
     * non-short FGS, and other foreground capabilities including location, camera, microphone,
     * and audio control.
     */
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    private static @ProcessCapability int evaluateForegroundServicePolicy(
            @NonNull ProcessEdge edge) {
        if (isSpecialProcessEdge(edge)) {
            return evaluateSpecialProcessEdge(edge);
        }
        final ProcessNode node = edge.getTarget();
        if (!node.hasForegroundServices()) {
            return PROCESS_CAPABILITY_NONE;
        }
        // Grant BFSL for regular (non-short) FGS.
        @ProcessCapability int result = node.hasNonShortForegroundServices()
                ? PROCESS_CAPABILITY_BFSL : PROCESS_CAPABILITY_NONE;
        for (int i = node.getNumberOfRunningServices() - 1; i >= 0; i--) {
            result |= getForegroundServiceCapability(node, i);
            // Stop the iteration if we have already granted all foreground capabilities.
            if ((result & ALL_FOREGROUND_SERVICE_CAPABILITIES)
                    == ALL_FOREGROUND_SERVICE_CAPABILITIES) {
                break;
            }
        }
        return revokeCapabilitiesAboveBfgs(result, node.getCurProcState());
    }

    /**
     * Gets foreground service capabilities from the node's service record at index {@code index}.
     */
    // LINT.IfChange(getForegroundServiceCapability)
    private static @ProcessCapability int getForegroundServiceCapability(@NonNull ProcessNode node,
            int index) {
        if (!node.isForegroundService(index) || !node.isFgsAllowedWiuForCapabilities(index)) {
            return PROCESS_CAPABILITY_NONE;
        }

        final int fgsType = node.getForegroundServiceType(index);
        @ProcessCapability int result = PROCESS_CAPABILITY_NONE;
        // Any FGS grants audio control if the flag is enabled.
        if (roForegroundAudioControl()) {
            result |= PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
        }

        if ((fgsType & FOREGROUND_SERVICE_TYPE_LOCATION) != 0) {
            result |= PROCESS_CAPABILITY_FOREGROUND_LOCATION;
        }

        if ((fgsType & FOREGROUND_SERVICE_TYPE_CAMERA) != 0) {
            result |= PROCESS_CAPABILITY_FOREGROUND_CAMERA;
        }
        if ((fgsType & FOREGROUND_SERVICE_TYPE_MICROPHONE) != 0) {
            result |= PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
        }

        return result;
    }
    // LINT.ThenChange(
    //     OomAdjusterImpl.java:getForegroundServiceCapability|
    //     OomAdjusterImpl.java:computeOomAdjLSP_revokeBfslAndAudio
    // )

    /** Evaluates process capabilities based on its process state. */
    // LINT.IfChange(evaluateProcStatePolicy)
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    private static @ProcessCapability int evaluateProcStatePolicy(@NonNull ProcessEdge edge) {
        if (isSpecialProcessEdge(edge)) {
            return evaluateSpecialProcessEdge(edge);
        }
        final ProcessNode node = edge.getTarget();
        final @ProcessState int procState = node.getCurProcState();
        final @ProcessCapability int networkCapabilities =
                NetworkPolicyManager.getDefaultProcessNetworkCapabilities(procState);
        final boolean hasActiveInstrumentation = node.hasActiveInstrumentation();
        @ProcessCapability int baseCapabilities;
        switch (procState) {
            case PROCESS_STATE_PERSISTENT:
            case PROCESS_STATE_PERSISTENT_UI:
            case PROCESS_STATE_TOP:
                // Note: When explicitCpuCapabilityForTopProcesses is false, top processes
                // inherit PROCESS_CAPABILITY_IMPLICIT_CPU_TIME from PROCESS_CAPABILITY_ALL.
                // In this legacy path no specific IMPLICIT_CPU_TIME_REASON is added by default
                // but this will be solved once the flag is completely rolled out.
                if (Flags.explicitCpuCapabilityForTopProcesses()) {
                    baseCapabilities =
                            PROCESS_CAPABILITY_ALL & (~ALL_CPU_TIME_CAPABILITIES); // BFSL allowed
                } else {
                    baseCapabilities = PROCESS_CAPABILITY_ALL;
                }
                break;
            case PROCESS_STATE_BOUND_TOP:
                if (hasActiveInstrumentation) {
                    baseCapabilities = PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS;
                } else {
                    baseCapabilities = PROCESS_CAPABILITY_BFSL;
                }
                break;
            case PROCESS_STATE_FOREGROUND_SERVICE:
                if (hasActiveInstrumentation) {
                    baseCapabilities = PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS;
                } else {
                    // Capabilities from foreground service are handled in
                    // evaluateForegroundServicePolicy.
                    baseCapabilities = PROCESS_CAPABILITY_NONE;
                }
                break;
            default:
                baseCapabilities = PROCESS_CAPABILITY_NONE;
                break;
        }
        if (hasActiveInstrumentation && procState <= PROCESS_STATE_BOUND_FOREGROUND_SERVICE) {
            // TODO(b/471530626): Whether the process is running remote animation or not is ignored,
            //  which is different from current OomAdjuster impl. Revisit this if needed.
            baseCapabilities |= PROCESS_CAPABILITY_BFSL;
        }
        return baseCapabilities | networkCapabilities;
    }
    // LINT.ThenChange(OomAdjuster.java:getDefaultCapability)

    /** Evaluates process CPU time capability and updates CPU time reasons on the process edge. */
    // LINT.IfChange(evaluateCpuTimePolicy)
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    private static @ProcessCapability int evaluateCpuTimePolicy(@NonNull ProcessEdge edge,
            @NonNull GlobalArgs globalArgs) {
        if (isSpecialProcessEdge(edge)) {
            return evaluateSpecialProcessEdge(edge);
        }
        final ProcessNode node = edge.getTarget();
        final long now = globalArgs.getNowMs();
        boolean hasReason = false;
        if (node.isCurAllowListed()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_ALLOW_LIST);
            hasReason = true;
        }
        // TODO: b/482137218 - Replace all usages of CPU_TIME_REASON_OTHER with explicit reasons.
        if (node.getCurProcState() <= PROCESS_STATE_TOP
                && node.getCurProcState() != PROCESS_STATE_UNKNOWN) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (node.hasForegroundActivities()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (node.hasExecutingServices()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (node.hasForegroundServices()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (node.isReceivingBroadcast()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (node.hasActiveInstrumentation()) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_OTHER);
            hasReason = true;
        }
        if (!hasReason && node.isFreezeDebouncing(now)) {
            edge.addCpuTimeReasons(CPU_TIME_REASON_FREEZE_DEBOUNCE);
            hasReason = true;
        }
        if (hasReason) {
            return PROCESS_CAPABILITY_CPU_TIME;
        }
        return PROCESS_CAPABILITY_NONE;
    }
    // LINT.ThenChange(OomAdjuster.java:getCpuCapability)

    /** Evaluates implicit CPU time capability on the process edge. */
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    private static @ProcessCapability int evaluateImplicitCpuTimePolicy(@NonNull ProcessEdge edge) {
        if (isSpecialProcessEdge(edge)) {
            return evaluateSpecialProcessEdge(edge);
        }
        return edge.getTarget().hasIntrinsicImplicitCpuTime()
                ? PROCESS_CAPABILITY_IMPLICIT_CPU_TIME : PROCESS_CAPABILITY_NONE;
    }

    /**
     * Evaluates a filter by combining all the policies of a {@link ProviderBindingEdge}.
     */
    @GuardedBy("edge.getTarget().mServiceLock")
    static @ProcessCapability int evaluateFilter(@NonNull ProviderBindingEdge edge) {
        return evaluateBfslPolicy(edge) | evaluateCpuTimePolicy(edge);
    }

    /** Evaluates whether a {@link ProviderBindingEdge} propagates BFSL. */
    // TODO: b/514527466 - Reconsider whether we should propagate BFSL through providers.
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateBfslPolicy(@NonNull ProviderBindingEdge edge) {
        final ProcessNode target = edge.getTarget();
        if (target.isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        return revokeCapabilitiesAboveBfgs(PROCESS_CAPABILITY_BFSL, target.getCurProcState());
    }

    /** Evaluates whether a {@link ProviderBindingEdge} propagates CPU time capabilities. */
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateCpuTimePolicy(@NonNull ProviderBindingEdge edge) {
        if (edge.getTarget().isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        // Always propagate CPU time capabilities since
        // ContentProviderConnectionInternal#cpuTimeTransmissionType() always returns
        // CPU_TIME_TRANSMISSION_NORMAL.
        return ALL_CPU_TIME_CAPABILITIES;
    }

    /**
     * Evaluates a filter by combining all the policies of a {@link ServiceBindingEdge}.
     */
    @GuardedBy("edge.getTarget().mServiceLock")
    static @ProcessCapability int evaluateFilter(@NonNull ServiceBindingEdge edge) {
        return evaluateBfslPolicy(edge)
                | evaluateAudioPolicy(edge)
                | evaluateCpuTimePolicy(edge)
                | evaluateBindIncludeCapabilitiesPolicy(edge)
                | evaluateNetworkPolicy(edge);
    }

    /** Evaluates whether a {@link ServiceBindingEdge} propagates BFSL. */
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateBfslPolicy(@NonNull ServiceBindingEdge edge) {
        final ProcessNode target = edge.getTarget();
        if (target.isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        return revokeCapabilitiesAboveBfgs(PROCESS_CAPABILITY_BFSL, target.getCurProcState());
    }

    /** Evaluates whether a {@link ServiceBindingEdge} propagates audio control. */
    // LINT.IfChange(evaluateAudioPolicy)
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateAudioPolicy(@NonNull ServiceBindingEdge edge) {
        final ProcessNode target = edge.getTarget();
        if (target.isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        return revokeCapabilitiesAboveBfgs(
                PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL, target.getCurProcState());
    }
    // LINT.ThenChange(
    //     OomAdjuster.java:getAudioCapabilitiesFromClient|
    //     OomAdjusterImpl.java:computeServiceHostOomAdjLSP_revokeBfslAndAudio
    // )

    /** Evaluates whether a {@link ServiceBindingEdge} propagates CPU time capabilities. */
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateCpuTimePolicy(@NonNull ServiceBindingEdge edge) {
        if (edge.getTarget().isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        // LINT.IfChange(getCpuTimeFilterFromTransmissionType)
        return edge.getCpuTimeTransmissionType() == CPU_TIME_TRANSMISSION_NONE
                ? PROCESS_CAPABILITY_NONE : ALL_CPU_TIME_CAPABILITIES;
        // LINT.ThenChange(OomAdjuster.java:getCpuCapabilitiesFromTransmissionType)
    }

    /** Evaluates a filter based on BIND_INCLUDE_CAPABILITIES flag. */
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateBindIncludeCapabilitiesPolicy(
            @NonNull ServiceBindingEdge edge) {
        final ProcessNode target = edge.getTarget();
        if (target.isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        final long flags = edge.getFlags();
        if ((flags & Integer.toUnsignedLong(Context.BIND_WAIVE_PRIORITY)) != 0) {
            return PROCESS_CAPABILITY_NONE;
        }
        return revokeCapabilitiesAboveBfgs(
                getFilterForBindIncludeCapabilities(flags), target.getCurProcState());
    }

    /**
     * Returns the capabilities propagated by {@link Context#BIND_INCLUDE_CAPABILITIES} from the
     * service client to the host.
     *
     * @param flags The binding flags.
     * @return The capabilities propagated.
     */
    // TODO: b/490952311 - Revisit the capabilities propagated by BIND_INCLUDE_CAPABILITIES.
    //  It currently propagates PROCESS_CAPABILITY_ALL, which can conflict with flags intended to
    //  reduce capabilities (e.g., BIND_ALLOW_FREEZE).
    static @ProcessCapability int getFilterForBindIncludeCapabilities(long flags) {
        if ((flags & Integer.toUnsignedLong(Context.BIND_INCLUDE_CAPABILITIES)) != 0) {
            return PROCESS_CAPABILITY_ALL;
        }
        return PROCESS_CAPABILITY_NONE;
    }


    /**
     * Evaluates whether network capabilities are propagated to a job (and its reachables).
     */
    // LINT.IfChange(evaluateNetworkPolicy)
    @GuardedBy("edge.getTarget().mServiceLock")
    private static @ProcessCapability int evaluateNetworkPolicy(
            @NonNull ServiceBindingEdge edge) {
        if (edge.getTarget().isPendingFinishAttach()) {
            return PROCESS_CAPABILITY_NONE;
        }
        if (edge.hasFlags(Context.BIND_WAIVE_PRIORITY)) {
            return PROCESS_CAPABILITY_NONE;
        }

        @ProcessCapability int filter = PROCESS_CAPABILITY_NONE;
        // The BIND_BYPASS_* flags are only used by the system for jobs.
        // TODO: b/498442317 - Revisit how BIND_BYPASS_POWER_NETWORK_RESTRICTIONS affects
        //  PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK propagation to the job.
        if (edge.hasFlags(Context.BIND_BYPASS_POWER_NETWORK_RESTRICTIONS)) {
            filter |= PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
        }

        final @ProcessState int sourceProcState = edge.getSource().getCurProcState();
        if (edge.hasFlags(Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)
                && sourceProcState != PROCESS_STATE_UNKNOWN
                && sourceProcState <= PROCESS_STATE_IMPORTANT_FOREGROUND) {
            filter |= PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;
        }
        return filter;
    }
    // LINT.ThenChange(OomAdjusterImpl.java:bindNetworkCapabilities)

    /** Evaluates output capabilities of an edge based on its filter and source input. */
    @VisibleForTesting
    @GuardedBy("edge.getSource().mProcLock")
    static @ProcessCapability int evaluateOutputCapability(@NonNull GraphEdge edge) {
        return edge.getCachedCapabilityFilter() & edge.getSource().getCapability();
    }

    /**
     * Gets the reasons for transmitting {@link ActivityManager#PROCESS_CAPABILITY_CPU_TIME} from
     * {@code source} through a connection with {@code transmissionType}.
     */
    // LINT.IfChange(getTransmittedCpuTimeReasons)
    @GuardedBy("source.mProcLock")
    static @CpuTimeReasons int getTransmittedCpuTimeReasons(@NonNull ProcessNode source,
            @CpuTimeTransmissionType int transmissionType) {
        if ((source.getCapability() & PROCESS_CAPABILITY_CPU_TIME) == 0) {
            return CPU_TIME_REASON_NONE;
        }
        switch (transmissionType) {
            case CPU_TIME_TRANSMISSION_NONE:
                return CPU_TIME_REASON_NONE;
            case CPU_TIME_TRANSMISSION_LEGACY:
                return CPU_TIME_REASON_TRANSMITTED_LEGACY;
            case CPU_TIME_TRANSMISSION_NORMAL:
                final @CpuTimeReasons int sourceReasons = source.getCpuTimeReasons();
                @CpuTimeReasons int reasons = CPU_TIME_REASON_NONE;
                if ((sourceReasons & CPU_TIME_REASON_TRANSMITTED_LEGACY) != 0) {
                    reasons |= CPU_TIME_REASON_TRANSMITTED_LEGACY;
                }
                // If there is any source reason other than LEGACY, add TRANSMITTED.
                if ((sourceReasons & ~CPU_TIME_REASON_TRANSMITTED_LEGACY) != 0) {
                    reasons |= CPU_TIME_REASON_TRANSMITTED;
                }
                return reasons;
            default:
                throw new IllegalArgumentException(
                        "Unknown transmission type: " + transmissionType);
        }
    }
    // LINT.ThenChange(OomAdjuster.java:getTransmittedCpuTimeReasons)

    /**
     * Gets the reasons for transmitting
     * {@link ActivityManager#PROCESS_CAPABILITY_IMPLICIT_CPU_TIME} from {@code source} through a
     * connection with {@code transmissionType}.
     */
    // LINT.IfChange(getTransmittedImplicitCpuTimeReasons)
    @GuardedBy("source.mProcLock")
    static @ImplicitCpuTimeReasons int getTransmittedImplicitCpuTimeReasons(
            @NonNull ProcessNode source, @CpuTimeTransmissionType int transmissionType) {
        if ((source.getCapability() & PROCESS_CAPABILITY_IMPLICIT_CPU_TIME) == 0) {
            return IMPLICIT_CPU_TIME_REASON_NONE;
        }
        switch (transmissionType) {
            case CPU_TIME_TRANSMISSION_NONE:
                return IMPLICIT_CPU_TIME_REASON_NONE;
            case CPU_TIME_TRANSMISSION_LEGACY:
                return IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY;
            case CPU_TIME_TRANSMISSION_NORMAL:
                final @ImplicitCpuTimeReasons int sourceReasons =
                        source.getImplicitCpuTimeReasons();
                @ImplicitCpuTimeReasons int reasons = IMPLICIT_CPU_TIME_REASON_NONE;
                if ((sourceReasons & IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY) != 0) {
                    reasons |= IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY;
                }
                // If there is any source reason other than LEGACY, add TRANSMITTED.
                if ((sourceReasons & ~IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY) != 0) {
                    reasons |= IMPLICIT_CPU_TIME_REASON_TRANSMITTED;
                }
                return reasons;
            default:
                throw new IllegalArgumentException(
                        "Unknown transmission type: " + transmissionType);
        }
    }
    // LINT.ThenChange(OomAdjuster.java:getTransmittedImplicitCpuTimeReasons)

    /**
     * Updates the capabilities of the target node by merging the output capabilities of the edge.
     *
     * @return {@code true} if the capabilities or CPU time reasons of the target node were updated.
     */
    @VisibleForTesting
    @GuardedBy({"edge.getTarget().mServiceLock", "edge.getTarget().mProcLock"})
    static boolean updateTargetCapability(@NonNull GraphEdge edge) {
        final ProcessNode target = edge.getTarget();
        final @ProcessCapability int outputCapability = evaluateOutputCapability(edge);
        final @CpuTimeReasons int outputCpuTimeReasons;
        final @ImplicitCpuTimeReasons int outputImplicitCpuTimeReasons;

        if ((outputCapability & PROCESS_CAPABILITY_CPU_TIME) != 0) {
            outputCpuTimeReasons = edge.getCpuTimeReasons();
        } else {
            outputCpuTimeReasons = CPU_TIME_REASON_NONE;
        }
        if ((outputCapability & PROCESS_CAPABILITY_IMPLICIT_CPU_TIME) != 0) {
            outputImplicitCpuTimeReasons = edge.getImplicitCpuTimeReasons();
        } else {
            outputImplicitCpuTimeReasons = IMPLICIT_CPU_TIME_REASON_NONE;
        }

        // Use non-short-circuit OR to ensure all methods are called and output capabilities and
        // reasons are applied to the target node.
        return target.addCapability(outputCapability)
                | target.addCpuTimeReasons(outputCpuTimeReasons)
                | target.addImplicitCpuTimeReasons(outputImplicitCpuTimeReasons);
    }

    /**
     * Resets an edge's target's capabilities and CPU time reasons, and updates its incoming edge
     * filters to prepare for an update.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void resetTarget(@NonNull GraphEdge edge) {
        final ProcessNode node = edge.getTarget();
        node.forEachIncomingEdge(mUpdateCachedCapabilityFilterConsumer);
        node.clearCapability();
        node.clearCpuTimeReasons();
        node.clearImplicitCpuTimeReasons();
    }

    private final Consumer<GraphEdge> mUpdateAndEnqueueTargetConsumer =
            this::updateAndEnqueueTarget;

    /** Queue for nodes whose output capabilities need to be propagated. */
    @GuardedBy("mProcLock")
    private final ArrayDeque<GraphNode> mPropagationQueue = new ArrayDeque<>();

    /** Metrics tracer for capability updates. */
    @GuardedBy("mProcLock")
    private final Tracer mTracer = new Tracer();

    /**
     * Performs a partial update in the process graph.
     *
     * @param reachableNodes The list of nodes that are reachable from the target nodes and thus may
     *                       have their capabilities changed in the update.
     * @param oomAdjReason   The reason for the OOM adjustment.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void partialUpdate(@NonNull ArrayList<ProcessNode> reachableNodes,
            @OomAdjReason int oomAdjReason) {
        if (!mPropagationQueue.isEmpty()) {
            Slog.w(TAG, "mPropagationQueue is not empty before partial update");
            mPropagationQueue.clear();
        }

        // Update all incoming edges' filters, and clear capabilities for all reachable nodes.
        for (int i = 0, size = reachableNodes.size(); i < size; i++) {
            final ProcessNode node = reachableNodes.get(i);
            node.forEachIncomingEdge(mUpdateCachedCapabilityFilterConsumer);
            node.clearCapability();
            node.clearCpuTimeReasons();
            node.clearImplicitCpuTimeReasons();
        }
        // Compute initial capabilities for all reachable nodes. The loop is not merged into the
        // previous one because we want the cached capabilities on all reachable nodes to be
        // cleared first.
        for (int i = 0, size = reachableNodes.size(); i < size; i++) {
            // There are two kinds of edges here:
            // 1. Edges that have an unreachable source. For such an edge, its output capabilities
            //    remain unchanged during propagation, since its source remains unchanged.
            // 2. Edges that have a reachable source. For such an edge, its initial output
            //    capabilities are a subset of its final output capabilities after propagation,
            //    for capability computation is monotonic and all reachable nodes' capabilities
            //    have been cleared before this step. We don't exclude such edges from this step
            //    because the pre-computation here speeds up the convergence in the propagation
            //    step below.
            // TODO: b/493522532 - Consider whether to use caching to avoid recomputing the first
            //  type of edges' output capabilities.
            final ProcessNode node = reachableNodes.get(i);
            node.forEachIncomingEdge(sUpdateTargetConsumer);
            if (node.getCapability() != PROCESS_CAPABILITY_NONE) {
                enqueueNode(node);
            }
        }

        // Propagate capabilities from nodes in the queue until no more capabilities can be added.
        propagate();

        if (PerfettoCategories.DEBUG_CAPABILITY_CATEGORY.isEnabled()
                || PerfettoCategories.PSC_VALIDATION_CATEGORY.isEnabled()) {
            mTracer.tracePartialUpdate(reachableNodes, oomAdjReason);
        }
    }

    /**
     * Performs a full update for all nodes in the process graph.
     *
     * @param systemNode   The {@link SystemNode} of the process graph.
     * @param oomAdjReason The reason for the OOM adjustment.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    void fullUpdate(@NonNull GraphNode systemNode, @OomAdjReason int oomAdjReason) {
        if (!mPropagationQueue.isEmpty()) {
            Slog.w(TAG, "mPropagationQueue is not empty before full update");
            mPropagationQueue.clear();
        }

        // Update all edges' filters, and clear all nodes' capabilities.
        systemNode.forEachOutgoingEdge(mResetTargetConsumer);

        // Enqueue the system node, and propagate capabilities from nodes in the queue until no more
        // capabilities can be added.
        enqueueNode(systemNode);
        propagate();

        if (PerfettoCategories.DEBUG_CAPABILITY_CATEGORY.isEnabled()
                || PerfettoCategories.PSC_VALIDATION_CATEGORY.isEnabled()) {
            mTracer.traceFullUpdate(systemNode, oomAdjReason);
        }
    }

    /**
     * Propagates capabilities from nodes in {@link #mPropagationQueue} until the queue becomes
     * empty.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void propagate() {
        while (!mPropagationQueue.isEmpty()) {
            final GraphNode node = mPropagationQueue.pollFirst();
            node.setEnqueued(false);
            // Check all its outgoing edges and enqueue targets that have gained new capabilities.
            node.forEachOutgoingEdge(mUpdateAndEnqueueTargetConsumer);
        }
    }

    /**
     * Updates the target node of {@code edge} and adds it to {@link #mPropagationQueue} if it has
     * gained any new capability.
     */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void updateAndEnqueueTarget(@NonNull GraphEdge edge) {
        if (updateTargetCapability(edge)) {
            enqueueNode(edge.getTarget());
        }
    }

    /** Adds {@code node} to {@link #mPropagationQueue} if it is not enqueued. */
    @GuardedBy({"mServiceLock", "mProcLock"})
    private void enqueueNode(@NonNull GraphNode node) {
        if (!node.isEnqueued()) {
            node.setEnqueued(true);
            mPropagationQueue.add(node);
        }
    }

    /**
     * An encapsulated Perfetto tracer designed to track process graph capability updates.
     */
    private final class Tracer {
        private static final int TRACE_FLAG_ACTIVE_INSTRUMENTATION = 1 << 0;
        private static final int TRACE_FLAG_RUNNING_REMOTE_ANIMATION = 1 << 1;
        private static final int TRACE_FLAG_FOREGROUND_SERVICES = 1 << 2;
        private static final int TRACE_FLAG_NON_SHORT_FGS = 1 << 3;
        private static final int TRACE_FLAG_PENDING_FINISH_ATTACH = 1 << 4;
        private static final int TRACE_FLAG_FOREGROUND_ACTIVITIES = 1 << 5;

        @GuardedBy("mProcLock")
        private @OomAdjReason int mCurOomAdjReason;
        @GuardedBy("mProcLock")
        private int mTotalProcesses;
        @GuardedBy("mProcLock")
        private int mDiscrepantProcesses;
        private final Consumer<GraphEdge> mTraceTargetConsumer = this::traceTarget;

        /**
         * Traces capability changes for all processes during a full update.
         *
         * @param systemNode The system node initiating the process graph propagation.
         * @param oomAdjReason The reason for the OOM adjustment.
         */
        @GuardedBy({"mServiceLock", "mProcLock"})
        void traceFullUpdate(@NonNull GraphNode systemNode, @OomAdjReason int oomAdjReason) {
            mCurOomAdjReason = oomAdjReason;
            mTotalProcesses = 0;
            mDiscrepantProcesses = 0;
            systemNode.forEachOutgoingEdge(mTraceTargetConsumer);
            emitSummary(/* isFullUpdate= */ true, oomAdjReason, mTotalProcesses,
                    mDiscrepantProcesses);
        }

        @GuardedBy({"mServiceLock", "mProcLock"})
        private void traceTarget(@NonNull GraphEdge edge) {
            mTotalProcesses++;
            final ProcessNode target = edge.getTarget();
            final boolean hasDiscrepancy = hasDiscrepancy(target);
            if (hasDiscrepancy) {
                mDiscrepantProcesses++;
            }
            traceProcessNode(target, /* isFullUpdate= */ true, mCurOomAdjReason, hasDiscrepancy);
        }

        /**
         * Traces capability changes for all reachable processes during a partial update.
         *
         * @param reachableNodes The processes affected by the partial graph update.
         * @param oomAdjReason The reason for the OOM adjustment.
         */
        @GuardedBy({"mServiceLock", "mProcLock"})
        void tracePartialUpdate(@NonNull List<ProcessNode> reachableNodes,
                @OomAdjReason int oomAdjReason) {
            final int totalProcesses = reachableNodes.size();
            int discrepantProcesses = 0;
            for (int i = 0; i < totalProcesses; i++) {
                final ProcessNode node = reachableNodes.get(i);
                final boolean hasDiscrepancy = hasDiscrepancy(node);
                if (hasDiscrepancy) {
                    discrepantProcesses++;
                }
                traceProcessNode(node, /* isFullUpdate= */ false, oomAdjReason, hasDiscrepancy);
            }
            emitSummary(/* isFullUpdate= */ false, oomAdjReason, totalProcesses,
                    discrepantProcesses);
        }

        /**
         * Returns whether the given process node has a discrepancy between the capability, CPU
         * time reasons, or implicit CPU time reasons computed by the CapabilityController and those
         * computed by the legacy OomAdjuster.
         */
        @GuardedBy("node.mProcLock")
        private static boolean hasDiscrepancy(@NonNull ProcessNode node) {
            return node.getCapability() != node.getOomAdjusterCapability()
                    || node.getCpuTimeReasons() != node.getOomAdjusterCpuTimeReasons()
                    || node.getImplicitCpuTimeReasons()
                            != node.getOomAdjusterImplicitCpuTimeReasons();
        }

        /**
         * Emits summary trace events to the enabled Perfetto categories.
         *
         * @param isFullUpdate Whether the update is a full update.
         * @param oomAdjReason The reason for the OOM adjustment.
         * @param totalProcesses The total number of processes evaluated during the update.
         * @param discrepantProcesses The number of processes with discrepancies.
         */
        private static void emitSummary(boolean isFullUpdate, @OomAdjReason int oomAdjReason,
                int totalProcesses, int discrepantProcesses) {
            if (PerfettoCategories.PSC_VALIDATION_CATEGORY.isEnabled()) {
                PerfettoTrace.instant(PerfettoCategories.PSC_VALIDATION_CATEGORY,
                        "capability_summary")
                        .usingProcessNamedTrack(
                                PSC_VALIDATION_TRACK_NAME.hashCode(),
                                PSC_VALIDATION_TRACK_NAME)
                        .beginProto()
                        .beginNested(FrameworksBaseTrackEvent.CAPABILITY_SUMMARY_EVENT)
                        .addField(AndroidCapabilitySummaryEvent.IS_FULL_UPDATE,
                                isFullUpdate ? 1 : 0)
                        .addField(AndroidCapabilitySummaryEvent.REASON, oomAdjReason)
                        .addField(AndroidCapabilitySummaryEvent.TOTAL_PROCESSES, totalProcesses)
                        .addField(AndroidCapabilitySummaryEvent.DISCREPANT_PROCESSES,
                                discrepantProcesses)
                        .endNested()
                        .endProto()
                        .emit();
            }
            if (PerfettoCategories.DEBUG_CAPABILITY_CATEGORY.isEnabled()) {
                PerfettoTrace.instant(
                        PerfettoCategories.DEBUG_CAPABILITY_CATEGORY,
                        "capability_summary")
                        .addArg("isFullUpdate", isFullUpdate)
                        .addArg("oomAdjReason", oomAdjReason)
                        .addArg("totalProcesses", totalProcesses)
                        .addArg("discrepantProcesses", discrepantProcesses)
                        .emit();
            }
        }

        /**
         * Emits a Perfetto trace event containing the detailed capability state of a process node.
         *
         * @param node The process node to trace.
         * @param isFullUpdate Whether the update is a full update.
         * @param oomAdjReason The reason for the OOM adjustment.
         * @param hasDiscrepancy Whether the process has a capability or CPU reason discrepancy.
         */
        @GuardedBy({"node.mServiceLock", "node.mProcLock"})
        private static void traceProcessNode(@NonNull ProcessNode node, boolean isFullUpdate,
                @OomAdjReason int oomAdjReason, boolean hasDiscrepancy) {
            final @ProcessCapability int capability = node.getCapability();
            final @CpuTimeReasons int cpuTimeReasons = node.getCpuTimeReasons();
            final @ImplicitCpuTimeReasons int implicitCpuTimeReasons =
                    node.getImplicitCpuTimeReasons();

            final @ProcessCapability int legacyCapability = node.getOomAdjusterCapability();
            final @CpuTimeReasons int legacyCpuTimeReasons =
                    node.getOomAdjusterCpuTimeReasons();
            final @ImplicitCpuTimeReasons int legacyImplicitCpuTimeReasons =
                    node.getOomAdjusterImplicitCpuTimeReasons();

            final int flags =
                    (node.hasActiveInstrumentation() ? TRACE_FLAG_ACTIVE_INSTRUMENTATION : 0)
                    | (node.isRunningRemoteAnimation() ? TRACE_FLAG_RUNNING_REMOTE_ANIMATION : 0)
                    | (node.hasForegroundServices() ? TRACE_FLAG_FOREGROUND_SERVICES : 0)
                    | (node.hasNonShortForegroundServices() ? TRACE_FLAG_NON_SHORT_FGS : 0)
                    | (node.isPendingFinishAttach() ? TRACE_FLAG_PENDING_FINISH_ATTACH : 0)
                    | (node.hasForegroundActivities() ? TRACE_FLAG_FOREGROUND_ACTIVITIES : 0);

            if (PerfettoCategories.PSC_VALIDATION_CATEGORY.isEnabled()
                    && hasDiscrepancy) {
                PerfettoTrace.instant(PerfettoCategories.PSC_VALIDATION_CATEGORY,
                        "capability_update")
                        .usingProcessNamedTrack(
                                PSC_VALIDATION_TRACK_NAME.hashCode(),
                                PSC_VALIDATION_TRACK_NAME)
                        .beginProto()
                        .beginNested(FrameworksBaseTrackEvent.CAPABILITY_UPDATE_EVENT)
                        .addField(AndroidCapabilityUpdateEvent.IS_FULL_UPDATE, isFullUpdate ? 1 : 0)
                        .addField(AndroidCapabilityUpdateEvent.REASON, oomAdjReason)
                        .addField(AndroidCapabilityUpdateEvent.PID, node.getPid())
                        .addField(AndroidCapabilityUpdateEvent.CAPABILITY, capability)
                        .addField(AndroidCapabilityUpdateEvent.CPU_REASONS, cpuTimeReasons)
                        .addField(AndroidCapabilityUpdateEvent.IMPLICIT_CPU_REASONS,
                                implicitCpuTimeReasons)
                        .addField(AndroidCapabilityUpdateEvent.LEGACY_CAPABILITY, legacyCapability)
                        .addField(AndroidCapabilityUpdateEvent.LEGACY_CPU_REASONS,
                                legacyCpuTimeReasons)
                        .addField(AndroidCapabilityUpdateEvent.LEGACY_IMPLICIT_CPU_REASONS,
                                legacyImplicitCpuTimeReasons)
                        .addField(AndroidCapabilityUpdateEvent.OOM_ADJ, node.getCurAdj())
                        .addField(AndroidCapabilityUpdateEvent.PROC_STATE,
                                ActivityManager.processStateAmToProto(node.getCurProcState()))
                        .addField(AndroidCapabilityUpdateEvent.FLAGS, flags)
                        .endNested()
                        .endProto()
                        .emit();
            }
            if (PerfettoCategories.DEBUG_CAPABILITY_CATEGORY.isEnabled()) {
                PerfettoTrace.instant(
                        PerfettoCategories.DEBUG_CAPABILITY_CATEGORY,
                        "capability_update")
                        .addArg("isFullUpdate", isFullUpdate)
                        .addArg("oomAdjReason", oomAdjReason)
                        .addArg("pid", node.getPid())
                        .addArg("capability", getCapabilitiesSummary(capability))
                        .addArg("cpuReasons", cpuTimeReasons)
                        .addArg("implicitCpuReasons", implicitCpuTimeReasons)
                        .addArg("legacyCapability", getCapabilitiesSummary(legacyCapability))
                        .addArg("legacyCpuReasons", legacyCpuTimeReasons)
                        .addArg("legacyImplicitCpuReasons", legacyImplicitCpuTimeReasons)
                        .addArg("oomAdj", node.getCurAdj())
                        .addArg("procState", node.getCurProcState())
                        .addArg("flags", flags)
                        .emit();
            }
        }
    }
}
