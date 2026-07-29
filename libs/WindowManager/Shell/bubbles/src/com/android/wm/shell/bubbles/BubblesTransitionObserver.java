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

package com.android.wm.shell.bubbles;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;

import static com.android.wm.shell.bubbles.util.BubbleUtils.getExitBubbleTransaction;
import static com.android.wm.shell.bubbles.util.BubbleUtils.isBubbleMovedToAnotherRootTask;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_BUBBLES_NOISY;

import android.app.ActivityManager;
import android.os.Binder;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.window.ActivityTransitionInfo;
import android.window.TransitionInfo;
import android.window.WindowContainerTransaction;

import androidx.annotation.NonNull;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.shared.TransitionUtil;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.taskview.TaskViewTaskController;
import com.android.wm.shell.taskview.TaskViewTransitions;
import com.android.wm.shell.transition.Transitions;

/**
 * Observer used to identify tasks that are opening or moving to front. If a bubble activity is
 * currently opened when this happens, we'll collapse the bubbles.
 */
public class BubblesTransitionObserver implements Transitions.TransitionObserver {

    @NonNull
    private final BubbleController mBubbleController;
    @NonNull
    private final BubbleData mBubbleData;
    @NonNull
    private final TaskViewTransitions mTaskViewTransitions;
    @NonNull
    private final BubbleFeatureConfig mFeatureConfig;

    public BubblesTransitionObserver(@NonNull BubbleController controller,
            @NonNull BubbleData bubbleData,
            @NonNull TaskViewTransitions taskViewTransitions,
            @NonNull BubbleFeatureConfig featureConfig) {
        mBubbleController = controller;
        mBubbleData = bubbleData;
        mTaskViewTransitions = taskViewTransitions;
        mFeatureConfig = featureConfig;
    }

    @Override
    public void onTransitionReady(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction) {
        collapseBubbleIfNeeded(info);
        if (TransitionUtil.isOpeningType(info.getType()) && mBubbleData.hasBubbles()) {
            removeBubbleIfLaunchingToAnotherRootTask(info);
        }
    }

    private void collapseBubbleIfNeeded(@NonNull TransitionInfo info) {
        // --- Pre-conditions (Loop-invariant checks) ---
        // If bubbles aren't expanded, are animating, or no bubble is selected,
        // we don't need to process any transitions for collapsing.
        if (mBubbleController.isStackAnimating()
                || !mBubbleData.isExpanded()
                || mBubbleData.getSelectedBubble() == null) {
            return;
        }

        final int expandedTaskId = mBubbleData.getSelectedBubble().getTaskId();
        // If expanded task id is invalid, we don't need to process any transitions for collapsing.
        if (expandedTaskId == INVALID_TASK_ID) {
            return;
        }

        final int bubbleViewDisplayId = mBubbleController.getCurrentViewDisplayId();
        for (TransitionInfo.Change change : info.getChanges()) {
            final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
            // We only care about opens / move to fronts.
            if (!TransitionUtil.isOpeningType(change.getMode())) {
                ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                                + "skip collapsing, change mode is not opening type - instead "
                                + "change mode=%d "
                                + "for taskId=%d", change.getMode(),
                        (taskInfo == null ? INVALID_TASK_ID : taskInfo.taskId));
                continue;
            }
            // If the opening transition is on a different display, skip collapsing because
            // it does not visually overlap with the bubbles.
            if (change.getEndDisplayId() != bubbleViewDisplayId) {
                continue;
            }


            final ActivityTransitionInfo activityInfo = change.getActivityTransitionInfo();
            if (taskInfo != null) {  // Task transition.
                if (shouldBypassCollapseForChange(change, taskInfo.taskId, expandedTaskId, info)) {
                    continue;
                }

                // If the opening task was launched by another bubble, skip collapsing the
                // existing one since BubbleTransitions will start a new bubble for it.
                if (mBubbleController.getBubbleHelper().isAppBubbleTask(taskInfo)) {
                    ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                            "BubblesTransitionObserver.onTransitionReady(): "
                                    + "skipping app bubble for taskId=%d", taskInfo.taskId);
                    continue;
                }
            } else if (activityInfo != null) {  // Activity transition.
                if (shouldBypassCollapseForChange(change, activityInfo.getTaskId(),
                        expandedTaskId, info)) {
                    continue;
                }
            } else {  // Invalid transition.
                continue;
            }

            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                    + "collapse the expanded bubble for taskId=%d", expandedTaskId);
            mBubbleData.setExpanded(false);
            return;
        }
    }

    /** Checks if a transition change should be skipped for bubble collapse. */
    private boolean shouldBypassCollapseForChange(TransitionInfo.Change change, int taskId,
            int expandedTaskId, @NonNull TransitionInfo info) {
        if (taskId == INVALID_TASK_ID) {
            ProtoLog.w(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                    + "task id is invalid so skip collapsing");
            return true;
        }
        // If the opening task id is the same as the expanded bubble, skip collapsing
        // because it is our bubble that is opening.
        if (taskId == expandedTaskId) {
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                    + "task %d is our bubble so skip collapsing", taskId);
            return true;
        }

        // If the opening tasks contains the bubble root task, skip collapsing.
        if (mBubbleController.getBubbleHelper().isAppBubbleRootTask(taskId)) {
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                    + "task %d is the root task so skip collapsing", taskId);
            return true;
        }

        final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
        if (taskInfo == null) {
            // Return now if there is no task transition to inspect, allow collapse to go ahead.
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                            + "taskId=%d is has change mode=%d; fall back to collapsing",
                    taskId, change.getMode());
            return false;
        }

        // Only continue examining the transition to decide if the task should stay expanded;
        // otherwise allow bubble to collapse.
        if (!(Flags.enableBubblePinOverTaskReorganization() && mFeatureConfig.isPinningEnabled(
                mBubbleController.getContext().getDisplayId()))) {
            return false;
        }

        final int activityType = taskInfo.getActivityType();
        if (activityType == android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
                || activityType == android.app.WindowConfiguration.ACTIVITY_TYPE_RECENTS) {
            // Check if this is a desktop mode activation (freeform task opening).
            // In that case, HOME becomes visible, but we shouldn't collapse the bubble.
            if (isDesktopActivationFlow(info)) {
                ProtoLog.d(WM_SHELL_BUBBLES_NOISY,
                        "BubblesTransitionObserver.onTransitionReady(): "
                        + "taskId=%d is home/recents but desktop activating, skipping collapse",
                        taskId);
                return true;
            }
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                    + "taskId=%d is home/recents so collapse", taskId);
            return false;
        }

        ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                        + "taskId=%d change mode=%d windowingMode=%d only skip collapse if "
                        + "opening mode",
                taskId, change.getMode(), taskInfo.getWindowingMode());
        // When bubble pinning is enabled, keep the bubble expanded for new task launches, or the
        // task being moved to the front.
        return TransitionUtil.isOpeningMode(change.getMode());
    }

    private boolean isDesktopActivationFlow(@NonNull TransitionInfo info) {
        for (TransitionInfo.Change c : info.getChanges()) {
            if (c.getTaskInfo() != null
                    && c.getTaskInfo().getWindowingMode() == WINDOWING_MODE_FREEFORM
                    && TransitionUtil.isOpeningMode(c.getMode())) {
                return true;
            }
        }
        return false;
    }

    private void removeBubbleIfLaunchingToAnotherRootTask(@NonNull TransitionInfo info) {
        for (final TransitionInfo.Change change : info.getChanges()) {
            final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
            if (taskInfo == null) continue;
            final Bubble bubble = mBubbleData.getBubbleInStackWithTaskId(taskInfo.taskId);
            if (bubble == null) continue;
            if (!isBubbleMovedToAnotherRootTask(taskInfo, mBubbleController.getBubbleHelper())) {
                continue;
            }
            // There is a bubble task that is moving to split screen or desktop
            ProtoLog.d(WM_SHELL_BUBBLES_NOISY, "BubblesTransitionObserver.onTransitionReady(): "
                            + "removing bubble for task launching into split/desktop taskId=%d",
                    taskInfo.taskId);
            final TaskViewTaskController controller = bubble.getTaskView().getController();
            final ShellTaskOrganizer taskOrganizer = controller.getTaskOrganizer();
            // Don't change the bounds here, the split-screen or desktop controller will handle
            // setting the bounds for the task.
            final WindowContainerTransaction wct = getExitBubbleTransaction(
                    mBubbleController.getBubbleHelper(), taskInfo.token,
                    bubble.getTaskView().getCaptionInsetsOwner(), bubble.isApp(),
                    false /* resetBounds */,
                    false /* reparentToTda */);

            // Notify the task removal, but block all TaskViewTransitions during removal so we can
            // clear them without triggering
            final IBinder gate = new Binder();
            mTaskViewTransitions.enqueueRunningExternal(controller, gate);

            taskOrganizer.applyTransaction(wct);
            controller.notifyTaskRemovalStarted(taskInfo);
            mTaskViewTransitions.removePendingTransitions(controller);
            mTaskViewTransitions.onExternalDone(gate);
        }
    }

    @Override
    public void onTransitionStarting(@NonNull IBinder transition) {

    }

    @Override
    public void onTransitionMerged(@NonNull IBinder merged, @NonNull IBinder playing) {

    }

    @Override
    public void onTransitionFinished(@NonNull IBinder transition, boolean aborted) {

    }
}
