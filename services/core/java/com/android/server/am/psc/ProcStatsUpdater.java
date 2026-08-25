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

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/**
 * Interface for tracking process statistics and association states for OOM adjustment updates.
 *
 * <p>Implementations of this interface may process updates synchronously or offload them to a
 * dedicated background thread to reduce lock contention on {@code ProcessStatsService} and
 * minimize execution time on the critical OOM adjustment path.
 */
@RavenwoodKeepWholeClass
public interface ProcStatsUpdater {

    /**
     * Tracks an association state change for a service binding or content provider connection.
     *
     * @param conn The connection whose association state is being updated.
     * @param procState The client process state associated with this connection.
     * @param adjSeq The current OOM adjustment sequence number.
     * @param now The timestamp (in uptime millis) when the OOM evaluation occurred.
     */
    void trackProcState(@NonNull OomAdjusterImpl.Connection conn,
            @ActivityManager.ProcessState int procState, int adjSeq, long now);

    /**
     * Called when an OOM adjustment cycle finishes to flush pending association updates and
     * perform process stats cycle-completion accounting.
     *
     * @param adjSeq The OOM adjustment sequence number of the completed cycle.
     * @param now The timestamp (in uptime millis) when the OOM adjustment cycle completed.
     */
    void completeUpdate(int adjSeq, long now);
}
