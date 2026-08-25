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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.os.Handler;
import android.os.Message;
import android.os.Process;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.procstats.AssociationState;
import com.android.server.ServiceThread;
import com.android.server.am.psc.OomAdjusterImpl;
import com.android.server.am.psc.ProcStatsUpdater;

/**
 * Implementation of {@link ProcStatsUpdater} that offloads process statistics and association
 * state updates to a dedicated background handler thread ({@code OomAdjuster:procstats}) when the
 * {@link Flags#offloadAssociationStateTracking()} flag is enabled.
 *
 * <p>When the feature flag is disabled, updates are processed synchronously on the caller's thread
 * while holding {@link ProcessStatsService#mLock}.
 */
public final class ProcStatsUpdaterImpl implements ProcStatsUpdater {
    private static final int MSG_TRACK_PROC_STATE = 1;
    private static final int MSG_OOM_ADJ_UPDATED = 2;

    private final ProcessStatsService mProcessStats;
    @Nullable
    private final Handler mHandler;
    @Nullable
    private final ServiceThread mThread;

    public ProcStatsUpdaterImpl(@NonNull ProcessStatsService processStats) {
        this(processStats, null);
    }

    @VisibleForTesting
    public ProcStatsUpdaterImpl(@NonNull ProcessStatsService processStats,
            @Nullable Handler handler) {
        mProcessStats = processStats;
        if (Flags.offloadAssociationStateTracking()) {
            if (handler != null) {
                mHandler = handler;
                mThread = null;
            } else {
                mThread = new ServiceThread("OomAdjuster:procstats",
                        Process.THREAD_PRIORITY_BACKGROUND, false /* allowIo */);
                mThread.start();
                mHandler = new Handler(mThread.getLooper(), this::handleMessage);
            }
        } else {
            mHandler = null;
            mThread = null;
        }
    }

    /**
     * Shuts down the background handler thread if one was created internally.
     */
    @VisibleForTesting
    public void shutdown() {
        if (mThread != null) {
            mThread.quitSafely();
        }
    }

    @Override
    public void trackProcState(@NonNull OomAdjusterImpl.Connection conn,
            @ProcessState int procState, int adjSeq, long now) {
        if (getSourceState(conn) == null) {
            return;
        }

        if (mHandler != null) {
            final PendingAssociationBatchUpdate update = new PendingAssociationBatchUpdate(conn,
                    procState, adjSeq, now);
            mHandler.obtainMessage(MSG_TRACK_PROC_STATE, update).sendToTarget();
        } else {
            trackProcStateInternal(conn, procState, adjSeq, now);
        }
    }

    @Override
    public void completeUpdate(int adjSeq, long now) {
        if (mHandler != null) {
            final CompleteUpdatePayload payload = new CompleteUpdatePayload(adjSeq, now);
            mHandler.obtainMessage(MSG_OOM_ADJ_UPDATED, payload).sendToTarget();
        } else {
            updateProcStats(adjSeq, now);
        }
    }

    @VisibleForTesting
    boolean handleMessage(Message msg) {
        return switch (msg.what) {
            case MSG_TRACK_PROC_STATE -> {
                final PendingAssociationBatchUpdate update =
                        (PendingAssociationBatchUpdate) msg.obj;
                trackProcStateInternal(update.conn(), update.procState(), update.adjSeq(),
                        update.now());
                yield true;
            }
            case MSG_OOM_ADJ_UPDATED -> {
                final CompleteUpdatePayload payload = (CompleteUpdatePayload) msg.obj;
                updateProcStats(payload.adjSeq(), payload.now());
                yield true;
            }
            default -> false;
        };
    }

    private void trackProcStateInternal(@NonNull OomAdjusterImpl.Connection conn,
            @ProcessState int procState, int adjSeq, long now) {
        synchronized (mProcessStats.mLock) {
            final AssociationState.SourceState source = getSourceState(conn);
            if (source != null) {
                source.trackProcState(procState, adjSeq, now);
            }
        }
    }

    private void updateProcStats(int adjSeq, long now) {
        synchronized (mProcessStats.mLock) {
            if (mProcessStats.shouldWriteNowLocked(now)) {
                // TODO(b/522376522): Run writeStateAsync() directly on this background thread
                //  instead of posting to the main thread.
                mProcessStats.mAm.mHandler.post(mProcessStats::writeStateAsync);
            }
            mProcessStats.updateTrackingAssociationsLocked(adjSeq, now);
        }
    }

    @Nullable
    private AssociationState.SourceState getSourceState(@NonNull OomAdjusterImpl.Connection conn) {
        // TODO(b/451745285): Investigate a cleaner way to resolve association source state
        // from connection.
        if (conn instanceof ConnectionRecord) {
            return ((ConnectionRecord) conn).association;
        } else if (conn instanceof ContentProviderConnection) {
            return ((ContentProviderConnection) conn).association;
        }
        return null;
    }

    private record PendingAssociationBatchUpdate(
            @NonNull OomAdjusterImpl.Connection conn,
            @ActivityManager.ProcessState int procState,
            int adjSeq,
            long now) {}

    private record CompleteUpdatePayload(int adjSeq, long now) {}
}
