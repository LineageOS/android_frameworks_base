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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link TaskTrampolineDetector}.
 *
 * Build/Install/Run:
 *  atest WmTests:TaskTrampolineDetectorTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class TaskTrampolineDetectorTest extends WindowTestsBase {

    private ActivityLaunchStrictModeController mStrictModeController;
    private TaskTrampolineDetector mDetector;

    @Before
    public void setUp() throws Exception {
        mStrictModeController = mock(ActivityLaunchStrictModeController.class);
        mSupervisor.mActivityLaunchStrictModeController = mStrictModeController;
        mDetector = new TaskTrampolineDetector(mSupervisor);
    }

    /**
     * Verifies that when a transition candidate is checked within the trampoline window (< 300ms)
     * and the feature flag is enabled, the candidate is tracked and can be retrieved/removed once.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckAndTrackCandidate_flagEnabled_tracksAndRemovesCandidate() {
        // Step 1: Simulate a completed previous activity launch transition.
        final ActivityRecord r = createActivityRecord(mDisplayContent);
        final ActivityMetricsLogger.LaunchingState launchingState =
                new ActivityMetricsLogger.LaunchingState();
        final ActivityMetricsLogger.TransitionInfo transitionInfo =
                ActivityMetricsLogger.TransitionInfo.create(
                        r,
                        launchingState,
                        null /* options */,
                        true /* processRunning */,
                        true /* processSwitch */,
                        0 /* processState */,
                        0 /* processOomAdj */,
                        true /* newActivityCreated */,
                        false /* isInTaskActivityStart */,
                        android.app.ActivityManager.START_SUCCESS);

        // Step 2: Simulate a subsequent activity launch occurring immediately (< 300ms) after.
        final ActivityMetricsLogger.LaunchingState nextLaunchingState =
                new ActivityMetricsLogger.LaunchingState();

        // Step 3: Trigger candidate tracking to link the previous transition to the new launch.
        mDetector.checkAndTrackCandidate(nextLaunchingState, transitionInfo);

        // Step 4: Verify the candidate is retrieved successfully on the first check.
        assertThat(mDetector.removeTrampolineCandidate(nextLaunchingState))
                .isEqualTo(transitionInfo);

        // Step 5: Verify candidate removal is pop-once (subsequent checks return null).
        assertThat(mDetector.removeTrampolineCandidate(nextLaunchingState)).isNull();
    }

    /**
     * Verifies that passing a null {@link ActivityMetricsLogger.TransitionInfo} to candidate
     * tracking does not store any candidate in the detector.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckAndTrackCandidate_nullLastInfo_doesNotTrack() {
        // Step 1: Simulate an incoming activity launch state without a previous transition info.
        final ActivityMetricsLogger.LaunchingState launchingState =
                new ActivityMetricsLogger.LaunchingState();

        // Step 2: Attempt candidate tracking with null previous transition info.
        mDetector.checkAndTrackCandidate(launchingState, null);

        // Step 3: Verify the detector safely ignored tracking and stored no candidate.
        assertThat(mDetector.removeTrampolineCandidate(launchingState)).isNull();
    }

    /**
     * Verifies that candidate tracking returns early without storing any state when the feature
     * flags are disabled.
     */
    @Test
    @DisableFlags({
        com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE,
        com.android.window.flags.Flags.FLAG_LOG_TASK_TRAMPOLINES
    })
    public void testCheckAndTrackCandidate_flagsDisabled_doesNotTrack() {
        // Step 1: Simulate a completed previous activity launch transition.
        final ActivityRecord r = createActivityRecord(mDisplayContent);
        final ActivityMetricsLogger.LaunchingState launchingState =
                new ActivityMetricsLogger.LaunchingState();
        final ActivityMetricsLogger.TransitionInfo transitionInfo =
                ActivityMetricsLogger.TransitionInfo.create(
                        r,
                        launchingState,
                        null /* options */,
                        true /* processRunning */,
                        true /* processSwitch */,
                        0 /* processState */,
                        0 /* processOomAdj */,
                        true /* newActivityCreated */,
                        false /* isInTaskActivityStart */,
                        android.app.ActivityManager.START_SUCCESS);

        // Step 2: Simulate a subsequent activity launch occurring immediately after.
        final ActivityMetricsLogger.LaunchingState nextLaunchingState =
                new ActivityMetricsLogger.LaunchingState();

        // Step 3: Attempt candidate tracking while feature flags are disabled.
        mDetector.checkAndTrackCandidate(nextLaunchingState, transitionInfo);

        // Step 4: Verify the detector aborted early and stored no candidate.
        assertThat(mDetector.removeTrampolineCandidate(nextLaunchingState)).isNull();
    }

    /**
     * Verifies that consecutive activity launches occurring across different tasks trigger a
     * task trampoline strict mode violation when the feature flag is enabled.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckTaskTrampoline_differentTasks_notifiesController() {
        // Step 1: Create two distinct tasks and assign an activity record to each.
        final Task lastTask = new TaskBuilder(mSupervisor).build();
        final Task launchedTask = new TaskBuilder(mSupervisor).build();
        final ActivityRecord lastActivity = createActivityRecord(mDisplayContent, lastTask);
        final ActivityRecord launchedActivity = createActivityRecord(mDisplayContent, launchedTask);

        // Step 2: Perform trampoline check between the two activities across different tasks.
        mDetector.checkTaskTrampoline(lastActivity, launchedActivity, false /* canCoalesce */);

        // Step 3: Verify strict mode controller is notified of the task trampoline violation.
        verify(mStrictModeController).notifyTaskTrampolineViolation(
                eq(lastActivity.getUid()),
                any(String.class));
    }

    /**
     * Verifies that consecutive activity launches occurring within the same task are not treated
     * as trampolines and do not trigger a violation.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckTaskTrampoline_sameTask_doesNotNotifyController() {
        // Step 1: Create a single task and assign both activity records to the same task.
        final Task task = new TaskBuilder(mSupervisor).build();
        final ActivityRecord lastActivity = createActivityRecord(mDisplayContent, task);
        final ActivityRecord launchedActivity = createActivityRecord(mDisplayContent, task);

        // Step 2: Perform trampoline check between the two activities in the same task.
        mDetector.checkTaskTrampoline(lastActivity, launchedActivity, false /* canCoalesce */);

        // Step 3: Verify strict mode violation is NOT triggered since task did not change.
        verify(mStrictModeController, never()).notifyTaskTrampolineViolation(
                anyInt(),
                any(String.class));
    }

    /**
     * Verifies that when the originating activity is marked as no-display, a task trampoline
     * violation is still reported and the non-fatal warning log branch is exercised.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckTaskTrampoline_noDisplayActivity_notifiesController() {
        // Step 1: Create activities in different tasks and mark originating activity as no-display.
        final Task lastTask = new TaskBuilder(mSupervisor).build();
        final Task launchedTask = new TaskBuilder(mSupervisor).build();
        final ActivityRecord lastActivity = createActivityRecord(mDisplayContent, lastTask);
        final ActivityRecord launchedActivity = createActivityRecord(mDisplayContent, launchedTask);
        lastActivity.setIsNoDisplay(true);

        // Step 2: Perform trampoline check with the no-display activity.
        mDetector.checkTaskTrampoline(lastActivity, launchedActivity, false /* canCoalesce */);

        // Step 3: Verify violation is reported while exercising the warning log branch.
        verify(mStrictModeController).notifyTaskTrampolineViolation(
                eq(lastActivity.getUid()),
                any(String.class));
    }

    /**
     * Verifies that when the strict mode feature flag is disabled (even if logging is enabled),
     * strict mode violation callbacks are suppressed.
     */
    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testCheckTaskTrampoline_strictModeDisabled_doesNotNotifyController() {
        // Step 1: Create activities across different tasks while strict mode flag is disabled.
        final Task lastTask = new TaskBuilder(mSupervisor).build();
        final Task launchedTask = new TaskBuilder(mSupervisor).build();
        final ActivityRecord lastActivity = createActivityRecord(mDisplayContent, lastTask);
        final ActivityRecord launchedActivity = createActivityRecord(mDisplayContent, launchedTask);

        // Step 2: Perform trampoline check.
        mDetector.checkTaskTrampoline(lastActivity, launchedActivity, false /* canCoalesce */);

        // Step 3: Verify strict mode violation callback is suppressed when flag is disabled.
        verify(mStrictModeController, never()).notifyTaskTrampolineViolation(
                anyInt(),
                any(String.class));
    }

    /**
     * Verifies that when all trampoline feature flags are disabled, trampoline detection aborts
     * early without reporting any violations.
     */
    @Test
    @DisableFlags({
        com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE,
        com.android.window.flags.Flags.FLAG_LOG_TASK_TRAMPOLINES
    })
    public void testCheckTaskTrampoline_allFlagsDisabled_doesNotNotifyController() {
        // Step 1: Create activities across different tasks while all trampoline flags are disabled.
        final Task lastTask = new TaskBuilder(mSupervisor).build();
        final Task launchedTask = new TaskBuilder(mSupervisor).build();
        final ActivityRecord lastActivity = createActivityRecord(mDisplayContent, lastTask);
        final ActivityRecord launchedActivity = createActivityRecord(mDisplayContent, launchedTask);

        // Step 2: Perform trampoline check.
        mDetector.checkTaskTrampoline(lastActivity, launchedActivity, false /* canCoalesce */);

        // Step 3: Verify detection aborts early without reporting violations.
        verify(mStrictModeController, never()).notifyTaskTrampolineViolation(
                anyInt(),
                any(String.class));
    }
}
