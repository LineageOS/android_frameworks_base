/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.packageinstaller.stats;

import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_UNKNOWN;

import android.os.SystemClock;

import com.android.packageinstaller.stats.StatsUtil.PiaInstallStage;

import java.util.ArrayList;
import java.util.List;

/**
 * Helper class for tracking and reporting latency of Package Installer Activity (PIA) stages.
 */
public class PiaTelemetryTracker {

    private @PiaInstallStage int mCurrentStage;
    private long mCurrentStageStartTime;
    private int mSessionId;
    private int mApkSize;

    private final StatsdLogger mPiaLogger;

    List<Integer> mStagesListForLatency;

    List<Integer> mStagesLatencyList;

    List<Integer> mStagesListForActions;

    List<Integer> mActionsList;

    /**
     * Initializes the latency tracker.
     *
     * @param apkSize The size of the APK being installed, in bytes.
     */
    public PiaTelemetryTracker(
            int apkSize, StatsdLogger statsdLogger) {
        mPiaLogger = statsdLogger;
        mStagesListForLatency = new ArrayList<>();
        mStagesLatencyList = new ArrayList<>();
        mActionsList = new ArrayList<>();
        mStagesListForActions = new ArrayList<>();
        mApkSize = apkSize;
        mCurrentStage = PIA_INSTALL_STAGE_UNKNOWN;
    }

    public PiaTelemetryTracker(StatsdLogger statsdLogger) {
        mPiaLogger = statsdLogger;
        mStagesListForLatency = new ArrayList<>();
        mStagesLatencyList = new ArrayList<>();
        mActionsList = new ArrayList<>();
        mStagesListForActions = new ArrayList<>();
    }

    /**
     * Sets or updates the installation session ID.
     * <p>
     * This can be called after initialization since the session ID might be
     * generated dynamically later in the flow for URI-based installs.
     *
     * @param sessionId The ID of the current installation session.
     */
    public void setSessionId(int sessionId) {
        mSessionId = sessionId;
    }

    public void setApkSize(int apkSize) {
        mApkSize = apkSize;
    }

    /**
     * Ends the currently active stage (if any), records its latency, and begins tracking
     * the specified next stage.
     *
     * @param newStage The next {@link PiaInstallStage} to begin recording.
     */
    public void startRecordingNextStage(@PiaInstallStage int newStage) {
        endAndStorePreviousStage();
        mCurrentStageStartTime = SystemClock.elapsedRealtime();
        mCurrentStage = newStage;
    }

    /**
     * Calculates the duration of the currently active stage and stores the stage
     * along with its latency in the tracking lists.
     */
    private void endAndStorePreviousStage() {
        if (mCurrentStageStartTime == 0) {
            return;
        }
        long currentTime = SystemClock.elapsedRealtime();
        long currentStageDuration = currentTime - mCurrentStageStartTime;
        mStagesListForLatency.add(mCurrentStage);
        mStagesLatencyList.add((int) currentStageDuration);
    }

    /**
     * Records a dialog action along with the current install stage.
     */
    public void recordDialogAction(int stage, @StatsUtil.PiaDialogAction int action) {
        mStagesListForActions.add(stage);
        mActionsList.add(action);
    }


    /**
     * Stops recording and logs both latency and dialog action telemetry.
     */
    public void stopRecordingAndLog() {
        stopRecordingAndLogLatency();
        stopRecordingAndLogActions();
    }

    /**
     * Ends the final active stage and logs the aggregated stages and their respective
     * latencies to the StatsD logger.
     */
    public void stopRecordingAndLogLatency() {
        if (mCurrentStageStartTime == 0) {
            return;
        }
        endAndStorePreviousStage();

        PiaInstallStagesReportedStats stats = PiaInstallStagesReportedStats.builder()
                .setSessionId(mSessionId)
                .setApkSize(mApkSize)
                .setInstallStages(new ArrayList<>(mStagesListForLatency))
                .setInstallStagesLatency(new ArrayList<>(mStagesLatencyList))
                .build();
        mPiaLogger.logInstallStageStats(stats);

        mCurrentStageStartTime = 0;
        mStagesListForLatency.clear();
        mStagesLatencyList.clear();
    }

    /**
     * Logs the recorded dialog actions to the StatsD logger.
     */
    public void stopRecordingAndLogActions() {
        if (mStagesListForActions.isEmpty()) {
            return;
        }

        PackageInstallerActivityDialogActionReportedStats stats =
                PackageInstallerActivityDialogActionReportedStats.builder()
                        .setSessionId(mSessionId)
                        .setInstallStages(new ArrayList<>(mStagesListForActions))
                        .setUserActions(new ArrayList<>(mActionsList))
                        .build();
        mPiaLogger.logDialogActionStats(stats);

        mStagesListForActions.clear();
        mActionsList.clear();
    }
}
