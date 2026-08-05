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

package android.view;

import android.annotation.Hide;
import android.os.Looper;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/**
 * Predictively tracks and evaluates UI thread frame stage durations to detect
 * pipeline stalls and proactively send CPU frequency boosts.
 *
 * Threading Model & Scheduling Mechanics
 * At the start of each VSYNC, future predictive deadlines ("checkpoints") are
 * scheduled on a dedicated background Watchdog Thread via fixed-token messages.
 * As the UI thread successfully completes each pipeline stage (Input, Animation,
 * Traversal), it actively cancels the corresponding checkpoint on the Watchdog
 * Thread. If the UI thread stalls and fails to cancel a checkpoint before its
 * deadline, the Watchdog Thread fires a load up hint to request a CPU clock boost.
 *
 * Predictive Mathematics & Thresholding
 * Deadlines are mathematically modeled using a moving historical average of
 * successful frame stage durations. To account for natural rendering variance
 * and minimize false-positive boosts, a 3-standard-deviation buffer (capturing
 * 99.7% of historical variance) is added to the predicted stage duration. The
 * overall remaining pipeline deadline is dynamically calculated based on how long
 * historically the stages took and the expected total frame time.
 *
 * Multi-windowing Scenarios
 * The UI thread is shared across multiple windows belonging to the same app
 * process, so UI stages are already processed sequentially for all visible
 * windows on that thread and the histories contain the aggregated UI workload
 * across all windows. Asynchronous stages like RenderThread and GPU completion
 * are recorded using the max timestamp for the given frame VSYNC ID, so any old
 * data for the frame's completion time is overwritten and the true total duration
 * of a frame is dictated by the slowest window.
 */
@Hide
@RavenwoodKeepWholeClass
class FrameWorkloadTracker {
    public enum Stage {
        START_FRAME,
        INPUT,
        ANIMATION,
        TRAVERSAL,
        CPU_END,
        GPU_END
    }

    FrameWorkloadTracker(Choreographer choreographer, Looper looper) {
    }

    public int getWatchdogTid() {
        return -1;
    }

    public void setFrameData(long vsyncId, long deadlineNanos, long nextFrameStartNanos) {
    }

    public void setCompletedStage(Stage completedStage, long timeNanos, long vsyncId) {
    }
}
