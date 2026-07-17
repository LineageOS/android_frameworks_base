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

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.FrameworkStatsLog;

/**
 * Utility class for writing to the {@link FrameworkStatsLog#PENDING_BROADCAST_UPDATED} atom.
 */
final class ExcessivePendingBroadcastLogger {
    // The number of broadcasts in between logging of excessive pending broadcasts.
    @VisibleForTesting
    static final int SAMPLE_INTERVAL = 10;

    private ExcessivePendingBroadcastLogger() {}

    /**
     * Writes to the {@link FrameworkStatsLog#PENDING_BROADCAST_UPDATED} atom if the pending
     * broadcast count for the PID is not 0 and is a multiple of {@link #SAMPLE_INTERVAL}.
     *
     * @param callingUid The uid of the broadcast sender.
     * @param callerProcState The process state of the broadcast sender.
     * @param pendingBroadcastCountForProcess The number of pending broadcasts for the given process
     * @param callingPid The pid of the broadcast sender.
     * @param processName The process name of the broadcast sender.
     * @param threshold The threshold for start logging to the atom.
     * @param delta The change in the number of pending broadcasts for the given process.
     */
    public static void onPendingBroadcastCountUpdated(
            int callingUid,
            int callerProcState,
            int pendingBroadcastCountForProcess,
            int callingPid,
            @NonNull String processName,
            int threshold,
            int delta) {
        if (delta > 0
                && pendingBroadcastCountForProcess > 0
                && pendingBroadcastCountForProcess >= threshold
                && (pendingBroadcastCountForProcess - threshold) % SAMPLE_INTERVAL == 0) {
            FrameworkStatsLog.write(
                    FrameworkStatsLog.PENDING_BROADCAST_UPDATED,
                    callingUid,
                    callerProcState,
                    pendingBroadcastCountForProcess,
                    callingPid,
                    processName);
        }
    }
}
