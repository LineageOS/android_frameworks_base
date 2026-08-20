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

package com.android.server.am;

import android.app.ActivityManager;
import android.internal.perfetto.protos.TracePacketOuterClass.TracePacket;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.tracing.perfetto.DataSource;
import android.tracing.perfetto.DataSourceInstance;
import android.tracing.perfetto.DataSourceParams;
import android.tracing.perfetto.StopCallbackArguments;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.internal.FrameworksBaseTracePacketOuterClass.AndroidFreezerStateSnapshot;
import com.android.internal.FrameworksBaseTracePacketOuterClass.AndroidProcessStateSnapshot;
import com.android.internal.FrameworksBaseTracePacketOuterClass.FrameworksBaseTracePacket;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.am.psc.OomAdjuster;

import java.util.List;

/**
 * A Perfetto data source that records snapshots of all running process states
 * and currently frozen application states when a tracing session stops.
 *
 * <p>These snapshots establish a baseline of the system's process states at trace end,
 * allowing trace analysis tools to correlate process states and determine initial states.
 */
public final class ProcessStateDataSource
        extends DataSource<ProcessStateDataSource.Instance, Void, Void> {
    private static final String TAG = "ProcessStateDS";
    static final String DATA_SOURCE_NAME = "android.process_state";

    private final ActivityManagerService mAms;
    private final ActivityManagerGlobalLock mProcLock;

    /**
     * Registers the process state data source with the native Perfetto tracing service.
     */
    public static void register(ActivityManagerService ams) {
        new ProcessStateDataSource(ams);
    }

    @VisibleForTesting
    ProcessStateDataSource(ActivityManagerService ams) {
        super(DATA_SOURCE_NAME);
        mAms = ams;
        mProcLock = ams.mProcLock;
        // postponeStop: the trace-stop dump is written off-thread, so the stop
        // must wait for stopDone() rather than finalizing the writer first.
        register(new DataSourceParams.Builder()
                .setWillNotifyOnStop(true)
                .setPostponeStop(true)
                .build());
    }

    @Override
    public Instance createInstance(ProtoInputStream config, int instanceIdx) {
        return new Instance(this, instanceIdx);
    }

    /** Writes the dumps into the active session (no-op if not tracing). */
    private void emit() {
        // Snapshot the LRU process list under mProcLock to avoid concurrent modification.
        // Release mProcLock BEFORE acquiring any Perfetto DataSource locks to prevent
        // lock-inversion deadlocks with other threads that hold AMS/proc locks while emitting
        // Perfetto trace events.
        final byte[] procStateBytes;
        final byte[] freezerStateBytes;
        synchronized (mProcLock) {
            procStateBytes = serializeProcessStateSnapshot(mAms.mProcessList.getLruProcessesLOSP())
                                     .getBytes();
            freezerStateBytes =
                    serializeFreezerStateSnapshot(mAms.mProcessList.getLruProcessesLOSP())
                            .getBytes();
        }

        // Emit pre-serialized snapshots to Perfetto without holding any AMS locks.
        trace((ctx) -> {
            try (Instance inst = ctx.getDataSourceInstanceLocked()) {
                if (inst == null) {
                    return;
                }
                final ProtoOutputStream os = ctx.newTracePacket();
                writePacketToTrace(os, procStateBytes, freezerStateBytes);
            } catch (Throwable t) {
                Slog.w(TAG, "emit failed", t);
            }
        });
    }

    @VisibleForTesting
    @GuardedBy("mProcLock")
    ProtoOutputStream serializeProcessStateSnapshot(List<ProcessRecord> apps) {
        final ProtoOutputStream os = new ProtoOutputStream();
        if (apps == null) {
            return os;
        }
        final int size = apps.size();
        for (int i = 0; i < size; i++) {
            final ProcessRecord pr = apps.get(i);
            if (pr == null) {
                continue;
            }
            final long t = os.start(AndroidProcessStateSnapshot.RECORD);
            os.write(AndroidProcessStateSnapshot.Record.PID, pr.getPid());
            os.write(AndroidProcessStateSnapshot.Record.UID, pr.uid);
            os.write(AndroidProcessStateSnapshot.Record.PROC_STATE,
                    ActivityManager.processStateAmToProto(pr.getProcState()));
            os.write(AndroidProcessStateSnapshot.Record.OOM_SCORE, pr.getOomAdj());
            os.write(AndroidProcessStateSnapshot.Record.CAPABILITY_FLAGS,
                    pr.getCurCapability());
            os.write(AndroidProcessStateSnapshot.Record.PROCESS_NAME, pr.processName);
            os.write(AndroidProcessStateSnapshot.Record.START_SEQ_ID, pr.getStartSeq());
            os.write(AndroidProcessStateSnapshot.Record.START_TIME_MS,
                    pr.getStartElapsedTime());
            os.write(AndroidProcessStateSnapshot.Record.PROCESS_GROUP,
                    Process.processGroupToTrackEventProto(
                            OomAdjuster.schedGroupToThreadGroup(
                                    pr.getCurrentSchedulingGroup())));
            os.end(t);
        }
        return os;
    }

    /**
     * Serializes a snapshot of freezer states for all running processes.
     * Package-private for unit testing.
     */
    @VisibleForTesting
    @GuardedBy("mProcLock")
    ProtoOutputStream serializeFreezerStateSnapshot(List<ProcessRecord> apps) {
        final ProtoOutputStream os = new ProtoOutputStream();
        if (apps == null) {
            return os;
        }
        final long now = SystemClock.uptimeMillis();
        final int size = apps.size();
        for (int i = 0; i < size; i++) {
            final ProcessRecord app = apps.get(i);
            if (app == null || app.mOptRecord == null) {
                continue;
            }

            final long freezeUnfreezeTime = app.getFreezeUnfreezeTime();
            if (freezeUnfreezeTime <= 0) {
                continue;
            }
            final long t = os.start(AndroidFreezerStateSnapshot.RECORD);
            os.write(AndroidFreezerStateSnapshot.Record.UID, app.uid);
            os.write(AndroidFreezerStateSnapshot.Record.PID, app.getPid());
            if (app.isFrozen()) {
                os.write(AndroidFreezerStateSnapshot.Record.FROZEN_DUR_MS,
                        now - freezeUnfreezeTime);
            } else {
                os.write(AndroidFreezerStateSnapshot.Record.UNFROZEN_DUR_MS,
                        now - freezeUnfreezeTime);
                os.write(AndroidFreezerStateSnapshot.Record.UNFREEZE_REASON,
                        app.getUnfreezeReason());
            }
            os.end(t);
        }
        return os;
    }

    /**
     * Serializes a snapshot of process states for all running processes.
     * Kept static and package-private for unit testing.
     */
    @VisibleForTesting
    static void writePacketToTrace(
            ProtoOutputStream os, byte[] procStateBytes, byte[] freezerStateBytes) {
        os.write(TracePacket.TIMESTAMP, SystemClock.elapsedRealtimeNanos());
        if (procStateBytes.length > 0) {
            os.write(FrameworksBaseTracePacket.ANDROID_PROCESS_STATE, procStateBytes);
        }
        if (freezerStateBytes.length > 0) {
            os.write(FrameworksBaseTracePacket.ANDROID_FREEZER_STATE, freezerStateBytes);
        }
    }

    /** One per active session; writes the dump when the session stops. */
    public static class Instance extends DataSourceInstance {
        private static final String THREAD_NAME = "ProcessStateDS";

        private final ProcessStateDataSource mParent;
        private final HandlerThread mThread;
        private final Handler mHandler;

        Instance(ProcessStateDataSource parent, int instanceIdx) {
            super(parent, instanceIdx);
            mParent = parent;
            mThread = new HandlerThread(THREAD_NAME);
            mThread.start();
            mHandler = new Handler(mThread.getLooper());
        }

        @Override
        protected void onStop(StopCallbackArguments args) {
            // This is called on a Perfetto callback thread. Because the DataSource was
            // registered with setPostponeStop(true), Perfetto will wait until stopDone() is
            // called from the worker thread before finalizing the writer.
            mHandler.post(() -> {
                try {
                    mParent.emit();
                } finally {
                    stopDone();
                    mThread.quitSafely();
                }
            });
        }
    }
}
