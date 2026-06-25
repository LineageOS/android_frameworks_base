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
import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.app.ActivityManager.PROCESS_STATE_UNKNOWN;

import static com.android.server.am.psc.Constants.UNKNOWN_ADJ;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NONE;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager.ProcessCapability;
import android.app.ActivityManager.ProcessState;
import android.content.pm.ServiceInfo.ForegroundServiceType;

import com.android.server.am.psc.OomAdjuster.CpuTimeReasons;
import com.android.server.am.psc.OomAdjuster.ImplicitCpuTimeReasons;
import com.android.server.am.psc.OomAdjusterImpl.Connection.CpuTimeTransmissionType;
import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphEdge;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessNode;
import com.android.server.am.psc.ProcessGraph.ProviderBindingEdge;
import com.android.server.am.psc.ProcessGraph.ServiceBindingEdge;

import java.util.ArrayList;
import java.util.function.Consumer;

/** Container class for test-specific implementations of process graph node and edges. */
final class TestGraphElements {
    /**
     * A test implementation of {@link ProcessNode}. Uses a {@link Builder} pattern to set up
     * various fields.
     */
    static class TestProcessNode extends ProcessNode {
        private final boolean mIsHeavyWeightProcess;
        private final boolean mIsHomeProcess;
        private final boolean mIsPreviousProcess;
        private final boolean mIsBackupProcess;
        private final boolean mIsProcessRunning;
        private final boolean mHasUi;
        private final boolean mIsVisibleDozeUi;
        private final boolean mHasActiveInstrumentation;
        private final boolean mHasOverlayUi;
        private final boolean mHasForegroundServices;
        private final boolean mHasNonShortForegroundServices;
        private final boolean mAreAllShortForegroundServicesProcstateTimedOut;
        private final boolean mIsTreatLikeActivity;
        private final boolean mCachedCompatChangeCameraMicrophoneCapability;
        private final boolean mCachedCompatChangeProcessCapability;
        private final boolean mIsCurAllowListed;
        private final boolean mHasForegroundActivities;
        private final boolean mHasExecutingServices;
        private final boolean mIsReceivingBroadcast;
        private final boolean mIsRunningRemoteAnimation;
        private final boolean mIsScreenOnOrAnimating;
        private final boolean mIsPendingFinishAttach;
        private final boolean mHasShownUi;
        private final boolean mHasActivities;
        private final boolean mHasClientActivities;
        private final boolean mHasRecentTasks;
        private final int mActivityStateFlags;
        private final long mPerceptibleTaskStoppedTimeMillis;
        private final boolean mHasIntrinsicImplicitCpuTime;
        private final boolean mForcedToImportant;
        private boolean mToastActive;
        private final int mMaxAdj;
        private final @ProcessState int mCurProcState;
        private final ArrayList<TestServiceRecord> mServices;
        private final long mProviderRetainTimeMs;
        private final ArrayList<TestProcessProviderRecord> mProviders;
        private final ArrayList<GraphEdge> mIncomingEdges = new ArrayList<>();
        private final ArrayList<GraphEdge> mOutgoingEdges = new ArrayList<>();

        private TestProcessNode(@NonNull Builder builder) {
            super(mock(ProcessRecordInternal.class), /*serviceLock=*/ new Object(),
                    /*procLock=*/ new Object());
            mIsBackupProcess = builder.mIsBackupProcess;
            mIsProcessRunning = builder.mIsProcessRunning;
            mHasUi = builder.mHasUi;
            mIsVisibleDozeUi = builder.mIsVisibleDozeUi;
            mIsHeavyWeightProcess = builder.mIsHeavyWeightProcess;
            mIsHomeProcess = builder.mIsHomeProcess;
            mIsPreviousProcess = builder.mIsPreviousProcess;
            mHasActiveInstrumentation = builder.mHasActiveInstrumentation;
            mHasOverlayUi = builder.mHasOverlayUi;
            mHasForegroundServices = builder.mHasForegroundServices;
            mHasNonShortForegroundServices = builder.mHasNonShortForegroundServices;
            mAreAllShortForegroundServicesProcstateTimedOut =
                    builder.mAreAllShortForegroundServicesProcstateTimedOut;
            mIsTreatLikeActivity = builder.mIsTreatLikeActivity;
            mCachedCompatChangeCameraMicrophoneCapability =
                    builder.mCachedCompatChangeCameraMicrophoneCapability;
            mCachedCompatChangeProcessCapability = builder.mCachedCompatChangeProcessCapability;
            mIsCurAllowListed = builder.mIsCurAllowListed;
            mHasForegroundActivities = builder.mHasForegroundActivities;
            mHasExecutingServices = builder.mHasExecutingServices;
            mIsReceivingBroadcast = builder.mIsReceivingBroadcast;
            mIsRunningRemoteAnimation = builder.mIsRunningRemoteAnimation;
            mIsScreenOnOrAnimating = builder.mIsScreenOnOrAnimating;
            mIsPendingFinishAttach = builder.mIsPendingFinishAttach;
            mHasShownUi = builder.mHasShownUi;
            mHasActivities = builder.mHasActivities;
            mHasClientActivities = builder.mHasClientActivities;
            mHasRecentTasks = builder.mHasRecentTasks;
            mActivityStateFlags = builder.mActivityStateFlags;
            mPerceptibleTaskStoppedTimeMillis = builder.mPerceptibleTaskStoppedTimeMillis;
            mHasIntrinsicImplicitCpuTime = builder.mHasIntrinsicImplicitCpuTime;
            mForcedToImportant = builder.mForcedToImportant;
            mToastActive = builder.mToastActive;
            mMaxAdj = builder.mMaxAdj;
            mCurProcState = builder.mCurProcState;
            mServices = builder.mServices;
            mProviderRetainTimeMs = builder.mProviderRetainTimeMs;
            mProviders = builder.mProviders;
            setHasStartedServices(builder.mHasStartedServices);
        }

        @Override
        void forEachIncomingEdge(@NonNull Consumer<GraphEdge> consumer) {
            mIncomingEdges.forEach(consumer);
        }

        @Override
        public void forEachOutgoingEdge(@NonNull Consumer<GraphEdge> consumer) {
            mOutgoingEdges.forEach(consumer);
        }

        void addIncomingEdge(@NonNull GraphEdge edge) {
            mIncomingEdges.add(edge);
        }

        void addOutgoingEdge(@NonNull GraphEdge edge) {
            mOutgoingEdges.add(edge);
        }

        @Override
        boolean isBackupProcess(@NonNull GlobalArgs args) {
            return mIsBackupProcess;
        }

        @Override
        boolean isHeavyWeightProcess(@NonNull GlobalArgs args) {
            return mIsHeavyWeightProcess;
        }

        @Override
        boolean isHomeProcess(@NonNull GlobalArgs args) {
            return mIsHomeProcess;
        }

        @Override
        boolean isPreviousProcess(@NonNull GlobalArgs args) {
            return mIsPreviousProcess;
        }

        @Override
        boolean isProcessRunning() {
            return mIsProcessRunning;
        }

        @Override
        boolean hasUi() {
            return mHasUi;
        }

        @Override
        boolean isScreenOnOrAnimating(@NonNull GlobalArgs args) {
            return mIsScreenOnOrAnimating;
        }

        @Override
        boolean isVisibleDozeUiProcess(@NonNull GlobalArgs args) {
            return mIsVisibleDozeUi;
        }

        @Override
        boolean hasActiveInstrumentation() {
            return mHasActiveInstrumentation;
        }

        @Override
        boolean hasOverlayUi() {
            return mHasOverlayUi;
        }

        @Override
        boolean isForcedToImportant() {
            return mForcedToImportant;
        }
        @Override
        boolean isToastActive() {
            return mToastActive;
        }
        @Override
        boolean hasForegroundServices() {
            return mHasForegroundServices;
        }

        @Override
        boolean hasNonShortForegroundServices() {
            return mHasNonShortForegroundServices;
        }

        @Override
        boolean areAllShortForegroundServicesProcstateTimedOut(long nowMs) {
            return mAreAllShortForegroundServicesProcstateTimedOut;
        }

        @Override
        boolean isTreatLikeActivity() {
            return mIsTreatLikeActivity;
        }

        @Override
        boolean getCachedCompatChangeCameraMicrophoneCapability() {
            return mCachedCompatChangeCameraMicrophoneCapability;
        }

        @Override
        boolean getCachedCompatChangeProcessCapability() {
            return mCachedCompatChangeProcessCapability;
        }

        @Override
        boolean isCurAllowListed() {
            return mIsCurAllowListed;
        }

        @Override
        boolean hasForegroundActivities() {
            return mHasForegroundActivities;
        }

        @Override
        boolean hasExecutingServices() {
            return mHasExecutingServices;
        }

        @Override
        boolean isReceivingBroadcast() {
            return mIsReceivingBroadcast;
        }

        @Override
        boolean isPendingFinishAttach() {
            return mIsPendingFinishAttach;
        }

        @Override
        boolean getHasShownUi() {
            return mHasShownUi;
        }

        @Override
        boolean isRunningRemoteAnimation() {
            return mIsRunningRemoteAnimation;
        }

        @Override
        boolean getHasActivities() {
            return mHasActivities;
        }

        @Override
        boolean hasClientActivities() {
            return mHasClientActivities;
        }

        @Override
        boolean hasRecentTasks() {
            return mHasRecentTasks;
        }

        @Override
        int getActivityStateFlags() {
            return mActivityStateFlags;
        }

        @Override
        long getPerceptibleTaskStoppedTimeMillis() {
            return mPerceptibleTaskStoppedTimeMillis;
        }

        @Override
        boolean hasIntrinsicImplicitCpuTime() {
            return mHasIntrinsicImplicitCpuTime;
        }

        @Override
        int getMaxAdj() {
            return mMaxAdj;
        }

        @Override
        @ProcessState
        int getCurProcState() {
            return mCurProcState;
        }

        @Override
        int getNumberOfRunningServices() {
            return mServices.size();
        }

        @Override
        boolean isForegroundService(int index) {
            return mServices.get(index).mIsForegroundService;
        }

        @Override
        boolean isFgsAllowedWiuForCapabilities(int index) {
            return mServices.get(index).mIsFgsAllowedWiuForCapabilities;
        }

        @Override
        @ForegroundServiceType
        int getForegroundServiceType(int index) {
            return mServices.get(index).mForegroundServiceType;
        }

        @Override
        long getProviderRetainTimeMs(@NonNull GlobalArgs args) {
            return mProviderRetainTimeMs;
        }

        @Override
        int getNumberOfProviders() {
            return mProviders.size();
        }

        @Override
        boolean getHasExternalProcessHandles(int index) {
            return mProviders.get(index).getHasExternalProcessHandles();
        }

        static class Builder {
            private boolean mIsBackupProcess = false;
            private boolean mIsHeavyWeightProcess = false;
            private boolean mIsHomeProcess = false;
            private boolean mIsPreviousProcess = false;
            private boolean mIsProcessRunning = true;
            private boolean mHasUi = false;
            private boolean mIsVisibleDozeUi = false;
            private boolean mHasActiveInstrumentation = false;
            private boolean mHasOverlayUi = false;
            private boolean mHasForegroundServices = false;
            private boolean mHasNonShortForegroundServices = false;
            private boolean mAreAllShortForegroundServicesProcstateTimedOut = false;
            private boolean mIsTreatLikeActivity = false;
            private boolean mCachedCompatChangeCameraMicrophoneCapability = false;
            private boolean mCachedCompatChangeProcessCapability = false;
            private boolean mIsCurAllowListed = false;
            private boolean mHasForegroundActivities = false;
            private boolean mHasExecutingServices = false;
            private boolean mIsReceivingBroadcast = false;
            private boolean mIsRunningRemoteAnimation = false;
            private boolean mIsScreenOnOrAnimating = false;
            private boolean mIsPendingFinishAttach = false;
            private boolean mHasShownUi = false;
            private boolean mHasActivities = false;
            private boolean mHasClientActivities = false;
            private boolean mHasRecentTasks = false;
            private int mActivityStateFlags = 0;
            private long mPerceptibleTaskStoppedTimeMillis = -1;
            private boolean mHasIntrinsicImplicitCpuTime = false;
            private boolean mForcedToImportant = false;
            private boolean mToastActive = false;
            private int mMaxAdj = UNKNOWN_ADJ;
            private @ProcessState int mCurProcState = PROCESS_STATE_UNKNOWN;
            private boolean mHasStartedServices = false;
            private final ArrayList<TestServiceRecord> mServices = new ArrayList<>();
            private long mProviderRetainTimeMs = Long.MIN_VALUE;
            private final ArrayList<TestProcessProviderRecord> mProviders = new ArrayList<>();

            Builder withProcessRunning(boolean isProcessRunning) {
                mIsProcessRunning = isProcessRunning;
                return this;
            }

            Builder withHasUi(boolean hasUi) {
                mHasUi = hasUi;
                return this;
            }

            Builder withIsVisibleDozeUi(boolean isVisibleDozeUi) {
                mIsVisibleDozeUi = isVisibleDozeUi;
                return this;
            }

            Builder withIsBackupProcess(boolean isBackupProcess) {
                mIsBackupProcess = isBackupProcess;
                return this;
            }

            Builder withIsHeavyWeightProcess(boolean isHeavyWeightProcess) {
                mIsHeavyWeightProcess = isHeavyWeightProcess;
                return this;
            }

            Builder withIsHomeProcess(boolean isHomeProcess) {
                mIsHomeProcess = isHomeProcess;
                return this;
            }

            Builder withIsPreviousProcess(boolean isPreviousProcess) {
                mIsPreviousProcess = isPreviousProcess;
                return this;
            }

            Builder withHasActiveInstrumentation(boolean hasActiveInstrumentation) {
                mHasActiveInstrumentation = hasActiveInstrumentation;
                return this;
            }

            Builder withHasOverlayUi(boolean hasOverlayUi) {
                mHasOverlayUi = hasOverlayUi;
                return this;
            }

            Builder withHasForegroundServices(boolean hasForegroundServices) {
                mHasForegroundServices = hasForegroundServices;
                return this;
            }

            Builder withHasNonShortForegroundServices(boolean hasNonShortForegroundServices) {
                mHasNonShortForegroundServices = hasNonShortForegroundServices;
                return this;
            }

            Builder withAreAllShortForegroundServicesProcstateTimedOut(boolean timedOut) {
                mAreAllShortForegroundServicesProcstateTimedOut = timedOut;
                return this;
            }

            Builder withIsTreatLikeActivity(boolean isTreatLikeActivity) {
                mIsTreatLikeActivity = isTreatLikeActivity;
                return this;
            }

            Builder withCachedCompatChangeCameraMicrophoneCapability(boolean enabled) {
                mCachedCompatChangeCameraMicrophoneCapability = enabled;
                return this;
            }

            Builder withCachedCompatChangeProcessCapability(boolean enabled) {
                mCachedCompatChangeProcessCapability = enabled;
                return this;
            }

            Builder withCurAllowListed(boolean isCurAllowListed) {
                mIsCurAllowListed = isCurAllowListed;
                return this;
            }

            Builder withHasForegroundActivities(boolean hasForegroundActivities) {
                mHasForegroundActivities = hasForegroundActivities;
                return this;
            }

            Builder withHasExecutingServices(boolean hasExecutingServices) {
                mHasExecutingServices = hasExecutingServices;
                return this;
            }

            Builder withReceivingBroadcast(boolean isReceivingBroadcast) {
                mIsReceivingBroadcast = isReceivingBroadcast;
                return this;
            }

            Builder withRunningRemoteAnimation(boolean isRunningRemoteAnimation) {
                mIsRunningRemoteAnimation = isRunningRemoteAnimation;
                return this;
            }

            Builder withIsScreenOnOrAnimating(boolean isScreenOnOrAnimating) {
                mIsScreenOnOrAnimating = isScreenOnOrAnimating;
                return this;
            }

            Builder withIsPendingFinishAttach(boolean isPendingFinishAttach) {
                mIsPendingFinishAttach = isPendingFinishAttach;
                return this;
            }

            Builder withHasShownUi(boolean hasShownUi) {
                mHasShownUi = hasShownUi;
                return this;
            }

            Builder withHasActivities(boolean hasActivities) {
                mHasActivities = hasActivities;
                return this;
            }

            Builder withHasClientActivities(boolean hasClientActivities) {
                mHasClientActivities = hasClientActivities;
                return this;
            }

            Builder withHasRecentTasks(boolean hasRecentTasks) {
                mHasRecentTasks = hasRecentTasks;
                return this;
            }

            Builder withActivityStateFlags(int activityStateFlags) {
                mActivityStateFlags = activityStateFlags;
                return this;
            }

            Builder withPerceptibleTaskStoppedTimeMillis(long perceptibleTaskStoppedTimeMillis) {
                mPerceptibleTaskStoppedTimeMillis = perceptibleTaskStoppedTimeMillis;
                return this;
            }

            Builder withHasIntrinsicImplicitCpuTime(boolean hasIntrinsicImplicitCpuTime) {
                mHasIntrinsicImplicitCpuTime = hasIntrinsicImplicitCpuTime;
                return this;
            }

            Builder withForcedToImportant(boolean forcedToImportant) {
                mForcedToImportant = forcedToImportant;
                return this;
            }

            Builder withToastActive(boolean toastActive) {
                mToastActive = toastActive;
                return this;
            }
            Builder withMaxAdj(int maxAdj) {
                mMaxAdj = maxAdj;
                return this;
            }

            Builder withCurProcState(@ProcessState int procState) {
                mCurProcState = procState;
                return this;
            }

            Builder withHasStartedServices(boolean hasStartedServices) {
                mHasStartedServices = hasStartedServices;
                return this;
            }

            Builder addService(TestServiceRecord service) {
                mServices.add(service);
                return this;
            }

            Builder addProvider(@NonNull TestProcessProviderRecord provider) {
                mProviders.add(provider);
                return this;
            }

            Builder withProviderRetainTimeMs(long providerRetainTimeMs) {
                mProviderRetainTimeMs = providerRetainTimeMs;
                return this;
            }

            TestProcessNode build() {
                return new TestProcessNode(this);
            }
        }
    }

    /**
     * System node used in tests.
     */
    static class TestSystemNode extends GraphNode {
        private final ArrayList<GraphEdge> mOutgoingEdges = new ArrayList<>();

        @Override
        public void forEachOutgoingEdge(@NonNull Consumer<GraphEdge> consumer) {
            mOutgoingEdges.forEach(consumer);
        }

        void addOutgoingEdge(@NonNull GraphEdge edge) {
            mOutgoingEdges.add(edge);
        }

        @Override
        public @ProcessCapability int getCapability() {
            return PROCESS_CAPABILITY_ALL;
        }

        @Override
        public @ProcessState int getProcState() {
            return MIN_PROCESS_STATE;
        }
    }

    /**
     * A test implementation of general {@link GraphEdge}. Uses a {@link Builder} pattern to set up
     * various fields.
     */
    static class TestEdge extends GraphEdge {
        private final @NonNull GraphNode mSource;
        private final @NonNull TestProcessNode mTarget;
        private final @ProcessCapability int mCapabilityFilter;
        private final @CpuTimeReasons int mCpuTimeReasons;
        private final @ImplicitCpuTimeReasons int mImplicitCpuTimeReasons;
        private @ProcessState int mEvaluatedProcState;

        private TestEdge(@NonNull GraphNode source, @NonNull TestProcessNode target,
                @ProcessCapability int capabilityFilter, @CpuTimeReasons int cpuTimeReasons,
                @ImplicitCpuTimeReasons int implicitCpuTimeReasons,
                @ProcessState int evaluatedProcState) {
            mSource = source;
            mTarget = target;
            mCapabilityFilter = capabilityFilter;
            mCpuTimeReasons = cpuTimeReasons;
            mImplicitCpuTimeReasons = implicitCpuTimeReasons;
            mEvaluatedProcState = evaluatedProcState;
        }

        @Override
        @NonNull
        GraphNode getSource() {
            return mSource;
        }

        @Override
        @NonNull
        ProcessNode getTarget() {
            return mTarget;
        }

        @Override
        @ProcessCapability
        int getCachedCapabilityFilter() {
            return mCapabilityFilter;
        }

        @Override
        @ProcessCapability
        int evaluateCapabilityFilter() {
            return mCapabilityFilter;
        }

        @Override
        @CpuTimeReasons
        int getCpuTimeReasons() {
            return mCpuTimeReasons;
        }

        @Override
        @ImplicitCpuTimeReasons
        int getImplicitCpuTimeReasons() {
            return mImplicitCpuTimeReasons;
        }

        @Override
        protected int evaluateProcState(@NonNull GlobalArgs globalArgs) {
            return mEvaluatedProcState;
        }

        void setEvaluatedProcState(@ProcessState int evaluatedProcState) {
            mEvaluatedProcState = evaluatedProcState;
        }

        static class Builder {
            private final @NonNull GraphNode mSource;
            private final @NonNull TestProcessNode mTarget;
            private @ProcessCapability int mCapabilityFilter = PROCESS_CAPABILITY_NONE;
            private @CpuTimeReasons int mCpuTimeReasons = CPU_TIME_REASON_NONE;
            private @ImplicitCpuTimeReasons int mImplicitCpuTimeReasons =
                    IMPLICIT_CPU_TIME_REASON_NONE;
            private @ProcessState int mEvaluatedProcState = PROCESS_STATE_NONEXISTENT;

            Builder(@NonNull GraphNode source, @NonNull TestProcessNode target) {
                mSource = source;
                mTarget = target;
            }

            Builder withCapabilityFilter(@ProcessCapability int capabilityFilter) {
                mCapabilityFilter = capabilityFilter;
                return this;
            }

            Builder withCpuTimeReasons(@CpuTimeReasons int cpuTimeReasons) {
                mCpuTimeReasons = cpuTimeReasons;
                return this;
            }

            Builder withImplicitCpuTimeReasons(@ImplicitCpuTimeReasons int implicitCpuTimeReasons) {
                mImplicitCpuTimeReasons = implicitCpuTimeReasons;
                return this;
            }

            Builder withEvaluatedProcState(@ProcessState int evaluatedProcState) {
                mEvaluatedProcState = evaluatedProcState;
                return this;
            }

            TestEdge build() {
                return new TestEdge(mSource, mTarget, mCapabilityFilter, mCpuTimeReasons,
                        mImplicitCpuTimeReasons, mEvaluatedProcState);
            }
        }
    }

    /**
     * A test implementation of {@link ProviderBindingEdge}.
     */
    static class TestProviderBindingEdge extends ProviderBindingEdge {
        private final ProcessNode mSource;
        private final ProcessNode mTarget;

        TestProviderBindingEdge(@NonNull ProcessNode source, @Nullable ProcessNode target) {
            super(mock(ContentProviderConnectionInternal.class));
            mSource = source;
            mTarget = target;
        }

        @Override
        @NonNull ProcessNode getSource() {
            return mSource;
        }

        @Override
        @Nullable ProcessNode getTarget() {
            return mTarget;
        }
    }

    /**
     * A test implementation of {@link ServiceBindingEdge}. Uses a {@link Builder} pattern to set up
     * various fields.
     */
    static class TestServiceBindingEdge extends ServiceBindingEdge {
        private final @CpuTimeTransmissionType int mCpuTimeTransmissionType;
        private final long mFlags;
        private final ProcessNode mSource;
        private final ProcessNode mTarget;

        private TestServiceBindingEdge(@CpuTimeTransmissionType int cpuTimeTransmissionType,
                long flags, ProcessNode source, ProcessNode target) {
            super(buildMockConnectionRecord());
            mCpuTimeTransmissionType = cpuTimeTransmissionType;
            mFlags = flags;
            mSource = source;
            mTarget = target;
        }

        private static ConnectionRecordInternal buildMockConnectionRecord() {
            final ConnectionRecordInternal conn = mock(ConnectionRecordInternal.class);
            when(conn.getService()).thenReturn(mock(ServiceRecordInternal.class));
            when(conn.getClient()).thenReturn(mock(ProcessRecordInternal.class));
            return conn;
        }

        @Override
        @CpuTimeTransmissionType
        int getCpuTimeTransmissionType() {
            return mCpuTimeTransmissionType;
        }

        @Override
        boolean hasFlags(long flags) {
            return (mFlags & flags) != 0;
        }

        @Override
        long getFlags() {
            return mFlags;
        }

        @Override
        @NonNull
        ProcessNode getSource() {
            return mSource;
        }

        @Override
        @NonNull
        ProcessNode getTarget() {
            return mTarget;
        }

        static class Builder {
            private @CpuTimeTransmissionType int mCpuTimeTransmissionType =
                    CPU_TIME_TRANSMISSION_NONE;
            private long mFlags;
            private ProcessNode mSource = new TestProcessNode.Builder().build();
            private ProcessNode mTarget = new TestProcessNode.Builder().build();

            Builder withCpuTimeTransmissionType(
                    @CpuTimeTransmissionType int cpuTimeTransmissionType) {
                mCpuTimeTransmissionType = cpuTimeTransmissionType;
                return this;
            }

            Builder withFlags(int flags) {
                mFlags = Integer.toUnsignedLong(flags);
                return this;
            }

            Builder withFlags(long flags) {
                mFlags = flags;
                return this;
            }

            Builder withSource(ProcessNode source) {
                mSource = source;
                return this;
            }

            Builder withTarget(ProcessNode target) {
                mTarget = target;
                return this;
            }

            TestServiceBindingEdge build() {
                return new TestServiceBindingEdge(mCpuTimeTransmissionType, mFlags, mSource,
                        mTarget);
            }
        }
    }

    /**
     * A test service record. Uses a {@link Builder} pattern to set up various fields.
     */
    static class TestServiceRecord {
        final boolean mIsForegroundService;
        final boolean mIsFgsAllowedWiuForCapabilities;
        final @ForegroundServiceType int mForegroundServiceType;

        private TestServiceRecord(boolean isForegroundService,
                boolean isFgsAllowedWiuForCapabilities,
                @ForegroundServiceType int foregroundServiceType) {
            mIsForegroundService = isForegroundService;
            mIsFgsAllowedWiuForCapabilities = isFgsAllowedWiuForCapabilities;
            mForegroundServiceType = foregroundServiceType;
        }

        static class Builder {
            private boolean mIsForegroundService = true;
            private boolean mIsFgsAllowedWiuForCapabilities = true;
            private @ForegroundServiceType int mForegroundServiceType = 0;

            Builder withForegroundService(boolean isForegroundService) {
                mIsForegroundService = isForegroundService;
                return this;
            }

            Builder withFgsAllowedWiuForCapabilities(boolean isFgsAllowedWiuForCapabilities) {
                mIsFgsAllowedWiuForCapabilities = isFgsAllowedWiuForCapabilities;
                return this;
            }

            Builder withForegroundServiceType(@ForegroundServiceType int foregroundServiceType) {
                mForegroundServiceType = foregroundServiceType;
                return this;
            }

            TestServiceRecord build() {
                return new TestServiceRecord(mIsForegroundService, mIsFgsAllowedWiuForCapabilities,
                        mForegroundServiceType);
            }
        }
    }

    /**
     * A test implementation of the {@link ProcessProviderRecordInternal}, providing information
     * about content providers within a process.
     */
    static class TestProcessProviderRecord {
        private final boolean mHasExternalProcessHandles;

        TestProcessProviderRecord(boolean hasExternalProcessHandles) {
            mHasExternalProcessHandles = hasExternalProcessHandles;
        }

        boolean getHasExternalProcessHandles() {
            return mHasExternalProcessHandles;
        }
    }

    private TestGraphElements() {
    }
}
