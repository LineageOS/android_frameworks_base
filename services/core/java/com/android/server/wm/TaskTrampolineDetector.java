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

package com.android.server.wm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Build;
import android.os.SystemClock;
import android.os.Trace;
import android.util.ArrayMap;
import android.util.Slog;

/**
 * Helper class for detecting and reporting Task Trampoline behavior.
 */
class TaskTrampolineDetector {
    private static final String TAG = "TaskTrampolineDetector";

    private final ActivityTaskSupervisor mSupervisor;
    private final ArrayMap<ActivityMetricsLogger.LaunchingState,
            ActivityMetricsLogger.TransitionInfo> mTrampolineCandidates = new ArrayMap<>();

    TaskTrampolineDetector(@NonNull ActivityTaskSupervisor supervisor) {
        mSupervisor = supervisor;
    }

    private void trackTrampolineCandidate(
            @NonNull ActivityMetricsLogger.LaunchingState launchingState,
            @NonNull ActivityMetricsLogger.TransitionInfo lastInfo) {
        mTrampolineCandidates.put(launchingState, lastInfo);
    }

    @Nullable
    ActivityMetricsLogger.TransitionInfo removeTrampolineCandidate(
            @NonNull ActivityMetricsLogger.LaunchingState launchingState) {
        return mTrampolineCandidates.remove(launchingState);
    }

    void checkAndTrackCandidate(@NonNull ActivityMetricsLogger.LaunchingState launchingState,
            @Nullable ActivityMetricsLogger.TransitionInfo lastInfo) {
        if (!com.android.window.flags.Flags.strictModeTaskTrampoline()
                && (!Build.isDebuggable()
                        || !com.android.window.flags.Flags.logTaskTrampolines())) {
            return;
        }

        if (lastInfo != null) {
            // Assuming it is a trampoline while launching activity right after previous
            // activity launch transition completed.
            long sinceLastLaunchMs = (SystemClock.uptimeNanos()
                    - lastInfo.mLaunchingState.mStartUptimeNs) / 1000000;
            if (sinceLastLaunchMs < 300) {
                trackTrampolineCandidate(launchingState, lastInfo);
            }
        }
    }

    void checkTaskTrampoline(@NonNull ActivityRecord lastActivity,
            @NonNull ActivityRecord launchedActivity, boolean canCoalesce) {
        if (!com.android.window.flags.Flags.strictModeTaskTrampoline()
                && (!Build.isDebuggable()
                        || !com.android.window.flags.Flags.logTaskTrampolines())) {
            return;
        }

        final Task lastTask = lastActivity.getTask();
        final Task currentTask = launchedActivity.getTask();
        if (lastTask != null && currentTask != null && lastTask != currentTask) {
            final int flags = launchedActivity.intent.getFlags();
            final int hashCode = lastActivity.shortComponentName.hashCode();
            final String log = "Task Trampoline Detected: from " + lastActivity.shortComponentName
                    + " hash=" + hashCode + " (affinity=" + lastActivity.taskAffinity + ", mode="
                    + lastActivity.launchMode + (lastActivity.isNoDisplay() ? " noDisplay" : "")
                    + ") to " + launchedActivity.shortComponentName + " (affinity="
                    + launchedActivity.taskAffinity + ", mode=" + launchedActivity.launchMode + (
                    launchedActivity.isNoDisplay() ? " noDisplay" : "") + ")"
                    + ". Task changed from " + lastTask + " to " + currentTask
                    + ". Intent flags: 0x" + Integer.toHexString(flags)
                    + ". canCoalesce=" + canCoalesce;

            if (Build.isDebuggable() && com.android.window.flags.Flags.logTaskTrampolines()) {
                if (lastActivity.isNoDisplay()) {
                    Slog.w(TAG, log);
                } else {
                    Slog.wtf(TAG, log);
                }
                Trace.instantForTrack(Trace.TRACE_TAG_ACTIVITY_MANAGER, "TaskTrampoline", log);
            }

            if (com.android.window.flags.Flags.strictModeTaskTrampoline()) {
                mSupervisor.getActivityLaunchStrictModeController()
                        .notifyTaskTrampolineViolation(lastActivity.getUid(), log);
            }
        }
    }
}
