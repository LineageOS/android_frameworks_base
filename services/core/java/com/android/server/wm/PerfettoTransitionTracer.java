/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.wm;

import static android.tracing.perfetto.DataSourceParams.PERFETTO_DS_BUFFER_EXHAUSTED_POLICY_STALL_AND_DROP;

import android.annotation.NonNull;
import android.os.SystemClock;
import android.os.Trace;
import android.tracing.TracingUtils;
import android.tracing.perfetto.DataSourceParams;
import android.tracing.perfetto.InitArguments;
import android.tracing.perfetto.Producer;
import android.tracing.transition.TransitionDataSource;
import android.util.proto.ProtoOutputStream;
import android.window.TransitionInfo;

import com.android.internal.tracing.winscope.protos.FrameworksBaseWinscope.FrameworksBaseWinscopeTracePacket;
import com.android.internal.tracing.winscope.protos.ShellTransitionOuterClass.ShellTransition;

import java.io.PrintWriter;
import java.util.concurrent.atomic.AtomicInteger;

class PerfettoTransitionTracer implements TransitionTracer {
    private final AtomicInteger mActiveTraces = new AtomicInteger(0);
    private final TransitionDataSource mDataSource =
            new TransitionDataSource(this.mActiveTraces::incrementAndGet, () -> {},
                    this.mActiveTraces::decrementAndGet);

    PerfettoTransitionTracer() {
        Producer.init(InitArguments.DEFAULTS);
        DataSourceParams params =
                new DataSourceParams.Builder()
                        .setBufferExhaustedPolicy(
                                PERFETTO_DS_BUFFER_EXHAUSTED_POLICY_STALL_AND_DROP)
                        .build();
        mDataSource.register(params);
    }

    /**
     * Records key information about a transition that has been sent to Shell to be played.
     * More information will be appended to the same proto object once the transition is finished or
     * aborted.
     * Transition information won't be added to the trace buffer until
     * {@link #logFinishedTransition} or {@link #logAbortedTransition} is called for this
     * transition.
     *
     * @param transition The transition that has been sent to Shell.
     * @param info       Information about the target windows of the transition.
     */
    @Override
    public void logSentTransition(Transition transition, TransitionInfo info) {
        if (!isTracing()) {
            return;
        }

        Trace.traceBegin(Trace.TRACE_TAG_WINDOW_MANAGER,
                TracingUtils.uiTracingSliceName("Transition::logSent"));
        try {
            doLogSentTransition(transition, info);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_WINDOW_MANAGER);
        }
    }

    private void doLogSentTransition(Transition transition, TransitionInfo info) {
        mDataSource.trace((ctx) -> {
            final ProtoOutputStream os = ctx.newTracePacket();

            final long token = os.start(FrameworksBaseWinscopeTracePacket.SHELL_TRANSITION);

            os.write(ShellTransition.ID, transition.getSyncId());
            os.write(ShellTransition.CREATE_TIME_NS,
                    transition.mLogger.mCreateTimeNs);
            os.write(ShellTransition.SEND_TIME_NS, transition.mLogger.mSendTimeNs);
            os.write(ShellTransition.START_TRANSACTION_ID,
                    transition.getStartTransaction().getId());
            os.write(ShellTransition.FINISH_TRANSACTION_ID,
                    transition.getFinishTransaction().getId());
            os.write(ShellTransition.TYPE, transition.mType);
            os.write(ShellTransition.FLAGS, transition.getFlags());

            if (info != null) {
                addTransitionTargetsToProto(os, info);
            }

            os.end(token);
        });
    }

    /**
     * Completes the information dumped in {@link #logSentTransition} for a transition
     * that has finished or aborted, and add the proto object to the trace buffer.
     *
     * @param transition The transition that has finished.
     */
    @Override
    public void logFinishedTransition(Transition transition) {
        if (!isTracing()) {
            return;
        }

        Trace.traceBegin(Trace.TRACE_TAG_WINDOW_MANAGER,
                TracingUtils.uiTracingSliceName("Transition::logFinished"));
        try {
            doLogFinishTransition(transition);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_WINDOW_MANAGER);
        }
    }

    private void doLogFinishTransition(Transition transition) {
        mDataSource.trace((ctx) -> {
            final ProtoOutputStream os = ctx.newTracePacket();

            final long token = os.start(FrameworksBaseWinscopeTracePacket.SHELL_TRANSITION);
            os.write(ShellTransition.ID, transition.getSyncId());
            os.write(ShellTransition.FINISH_TIME_NS,
                    transition.mLogger.mFinishTimeNs);
            os.end(token);
        });
    }

    /**
     * Same as {@link #logFinishedTransition} but don't add the transition to the trace buffer
     * unless actively tracing.
     *
     * @param transition The transition that has been aborted
     */
    @Override
    public void logAbortedTransition(Transition transition) {
        if (!isTracing()) {
            return;
        }

        Trace.traceBegin(Trace.TRACE_TAG_WINDOW_MANAGER,
                TracingUtils.uiTracingSliceName("Transition::logAborted-coreSide"));
        try {
            doLogAbortedTransition(transition);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_WINDOW_MANAGER);
        }
    }

    private void doLogAbortedTransition(Transition transition) {
        mDataSource.trace((ctx) -> {
            final ProtoOutputStream os = ctx.newTracePacket();

            final long token = os.start(FrameworksBaseWinscopeTracePacket.SHELL_TRANSITION);
            os.write(ShellTransition.ID, transition.getSyncId());
            os.write(ShellTransition.WM_ABORT_TIME_NS,
                    transition.mLogger.mAbortTimeNs);
            os.end(token);
        });
    }

    @Override
    public void logRemovingStartingWindow(@NonNull StartingData startingData) {
        if (!isTracing()) {
            return;
        }

        Trace.traceBegin(Trace.TRACE_TAG_WINDOW_MANAGER,
                TracingUtils.uiTracingSliceName("Transition::logRemovingStartingWindow"));
        try {
            doLogRemovingStartingWindow(startingData);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_WINDOW_MANAGER);
        }
    }

    public void doLogRemovingStartingWindow(@NonNull StartingData startingData) {
        mDataSource.trace((ctx) -> {
            final ProtoOutputStream os = ctx.newTracePacket();

            final long token = os.start(FrameworksBaseWinscopeTracePacket.SHELL_TRANSITION);
            os.write(ShellTransition.ID, startingData.mTransitionId);
            os.write(ShellTransition.STARTING_WINDOW_REMOVE_TIME_NS,
                    SystemClock.elapsedRealtimeNanos());
            os.end(token);
        });
    }

    @Override
    public void startTrace(PrintWriter pw) {
        // No-op
    }

    @Override
    public void stopTrace(PrintWriter pw) {
        // No-op
    }

    @Override
    public void saveForBugreport(PrintWriter pw) {
        // Nothing to do here. Handled by Perfetto.
    }

    @Override
    public boolean isTracing() {
        return mActiveTraces.get() > 0;
    }

    private void addTransitionTargetsToProto(
            ProtoOutputStream os,
            TransitionInfo info
    ) {
        for (int i = 0; i < info.getChanges().size(); ++i) {
            final TransitionInfo.Change change = info.getChanges().get(i);

            final int layerId;
            if (change.getLeash() != null && change.getLeash().isValid()) {
                layerId = change.getLeash().getLayerId();
            } else {
                layerId = -1;
            }
            final int windowId =
                    change.getContainer() != null ? change.getContainer().hashCode() : -1;

            final long token = os.start(ShellTransition.CHANGES);
            os.write(ShellTransition.Change.MODE, change.getMode());
            os.write(ShellTransition.Change.FLAGS, change.getFlags());
            os.write(ShellTransition.Change.LAYER_ID, layerId);
            os.write(ShellTransition.Change.WINDOW_ID, windowId);

            os.write(ShellTransition.Change.START_DISPLAY_ID, change.getStartDisplayId());
            os.write(ShellTransition.Change.END_DISPLAY_ID, change.getEndDisplayId());

            os.write(ShellTransition.Change.START_ROTATION, change.getStartRotation());
            os.write(ShellTransition.Change.END_ROTATION, change.getEndRotation());

            change.getStartAbsBounds().dumpDebug(os, ShellTransition.Change.START_ABSOLUTE_BOUNDS);
            change.getEndAbsBounds().dumpDebug(os, ShellTransition.Change.END_ABSOLUTE_BOUNDS);

            os.end(token);
        }
    }
}
