/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.wm.shell.freeform;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;

import static com.android.wm.shell.transition.Transitions.TRANSIT_START_RECENTS_TRANSITION;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.window.DesktopExperienceFlags;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.android.window.flags.Flags;
import com.android.wm.shell.bubbles.BubbleController;
import com.android.wm.shell.desktopmode.DesktopInOrderTransitionObserver;
import com.android.wm.shell.desktopmode.FreeformFallbackTransitionObserver;
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer;
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.WindowDecorViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The {@link Transitions.TransitionHandler} that handles freeform task launches, closes, maximizing
 * and restoring transitions. It also reports transitions so that window decorations can be a part
 * of transitions.
 */
public class FreeformTaskTransitionObserver implements Transitions.TransitionObserver {
    private final Transitions mTransitions;
    private final WindowDecorViewModel mWindowDecorViewModel;
    private final Optional<TaskChangeListener> mTaskChangeListener;
    private final DesksOrganizer mDesksOrganizer;
    private final Optional<DesktopInOrderTransitionObserver> mDesktopInOrderTransitionObserver;
    private final Optional<FreeformFallbackTransitionObserver> mFreeformFallbackTransitionObserver;

    private final Map<IBinder, List<ActivityManager.RunningTaskInfo>> mTransitionToTaskInfo =
            new HashMap<>();
    private final Map<Integer, ActivityManager.RunningTaskInfo> mPendingHiddenTasks =
            new HashMap<>();
    private IBinder mTransientTransition;

    private Optional<BubbleController> mBubbleController;

    public FreeformTaskTransitionObserver(
            ShellInit shellInit,
            Transitions transitions,
            WindowDecorViewModel windowDecorViewModel,
            Optional<TaskChangeListener> taskChangeListener,
            DesksOrganizer desksOrganizer,
            DesktopState desktopState,
            Optional<DesktopInOrderTransitionObserver> desktopInOrderTransitionObserver,
            Optional<FreeformFallbackTransitionObserver> freeformFallbackTransitionObserver,
            Optional<BubbleController> bubbleController) {
        mTransitions = transitions;
        mWindowDecorViewModel = windowDecorViewModel;
        mTaskChangeListener = taskChangeListener;
        mDesksOrganizer = desksOrganizer;
        mDesktopInOrderTransitionObserver = desktopInOrderTransitionObserver;
        mFreeformFallbackTransitionObserver = freeformFallbackTransitionObserver;
        mBubbleController = bubbleController;
        if (FreeformComponents.requiresFreeformComponents(desktopState)) {
            shellInit.addInitCallback(this::onInit, this);
        }
    }

    @VisibleForTesting
    void onInit() {
        mTransitions.registerObserver(this);
    }

    @Override
    public void onTransitionReady(
            @NonNull IBinder transition,
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startT,
            @NonNull SurfaceControl.Transaction finishT) {
        mDesktopInOrderTransitionObserver.ifPresent(
                o -> o.onTransitionReady(transition, info, startT, finishT));
        final ArrayList<ActivityManager.RunningTaskInfo> taskInfoList = new ArrayList<>();
        final ArrayList<WindowContainerToken> taskParents = new ArrayList<>();
        final ArrayList<TransitionInfo.Change> filteredChanges = new ArrayList<>();

        for (TransitionInfo.Change change : info.getChanges()) {
            if (shouldSkipChange(info, change, taskParents)) continue;
            filteredChanges.add(change);
        }

        for (TransitionInfo.Change change : filteredChanges.reversed()) {
            notifyChange(transition, info, startT, finishT, change, taskInfoList);
        }
        if (Flags.enableFreeformFallbackTransitionObserver()) {
            mFreeformFallbackTransitionObserver.ifPresent(
                    observer -> observer.onTransitionReady(info));
        }

        mTransitionToTaskInfo.put(transition, taskInfoList);
    }

    private void notifyChange(
            @NonNull IBinder transition,
            @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startT,
            @NonNull SurfaceControl.Transaction finishT,
            TransitionInfo.Change change,
            ArrayList<ActivityManager.RunningTaskInfo> taskInfoList) {
        switch (change.getMode()) {
            case WindowManager.TRANSIT_OPEN:
                onOpenTransitionReady(change, startT, finishT);
                break;
            case WindowManager.TRANSIT_TO_FRONT:
                onToFrontTransitionReady(change, startT, finishT);
                break;
            case WindowManager.TRANSIT_CHANGE:
                onChangeTransitionReady(change, startT, finishT);
                break;
            case WindowManager.TRANSIT_TO_BACK: {
                if (info.getType() == TRANSIT_START_RECENTS_TRANSITION) {
                    mTransientTransition = transition;
                }
                onToBackTransitionReady(change, startT, finishT);
                break;
            }
            case WindowManager.TRANSIT_CLOSE: {
                taskInfoList.add(change.getTaskInfo());
                onCloseTransitionReady(change, startT, finishT);
                break;
            }
            default:
                break;
        }
    }

    private boolean shouldSkipChange(
            @NonNull TransitionInfo info,
            TransitionInfo.Change change,
            ArrayList<WindowContainerToken> taskParents) {
        if ((change.getFlags() & TransitionInfo.FLAG_IS_WALLPAPER) != 0) {
            return true;
        }

        // Skip desk changes so that window decorations are not added to desk root tasks
        if (mDesksOrganizer.isDeskChange(change)) {
            return true;
        }

        final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
        if (taskInfo == null || taskInfo.taskId == -1) {
            return true;
        }

        if (hasNoLaunchIntent(taskInfo)) {
            return true;
        }

        // TODO b/515173357 - Enable window decoration on bubbles
        if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()
                && isBubblesTask(taskInfo)) {
            return true;
        }

        // Skip non standard activities so that window decorations are not added to recents and
        // and launcher tasks
        if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()
                && taskInfo.getActivityType() != ACTIVITY_TYPE_STANDARD) {
            return true;
        }

        // Filter out non-leaf tasks. Freeform/fullscreen don't nest tasks, but split-screen
        // does, so this prevents adding duplicate captions in that scenario.
        if (change.getParent() != null
                && info.getChange(change.getParent()) != null
                && info.getChange(change.getParent()).getTaskInfo() != null) {
            // This logic relies on 2 assumptions: 1 is that child tasks will be visited before
            // parents (due to how z-order works). 2 is that no non-tasks are interleaved
            // between tasks (hierarchically).
            taskParents.add(change.getParent());
        }
        return taskParents.contains(change.getContainer());
    }

    private boolean hasNoLaunchIntent(ActivityManager.RunningTaskInfo taskInfo) {
        return taskInfo.baseIntent.filterEquals(new Intent());
    }

    private boolean isBubblesTask(ActivityManager.RunningTaskInfo taskInfo) {
        if (mBubbleController.isEmpty() || !BubbleFlagHelper.enableCreateAnyBubble()) {
            return false;
        }
        // The app bubbles that are organized by the bubble root task are not alwaysOnTop, and
        // the other bubble tasks (e.g. chat bubbles) reset alwaysOnTop when reordering its task
        // to the bottom to hide its task view. So, we need to explicitly check here to prevent
        // showing app handles for bubbles.
        final BubbleController controller = mBubbleController.get();
        return controller.hasStableBubbleForTask(taskInfo.taskId)
                || (BubbleFlagHelper.enableRootTaskForBubble()
                && controller.getBubbleHelper().isAppBubbleTask(taskInfo));
    }

    private void onOpenTransitionReady(
            TransitionInfo.Change change,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        mTaskChangeListener.ifPresent(listener -> listener.onTaskOpening(change.getTaskInfo()));
        mWindowDecorViewModel.onTaskOpening(
                change.getTaskInfo(), change.getLeash(), startT, finishT);
        mPendingHiddenTasks.remove(change.getTaskInfo().taskId);
    }

    private void onCloseTransitionReady(
            TransitionInfo.Change change,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        mTaskChangeListener.ifPresent(listener -> listener.onTaskClosing(change.getTaskInfo()));
        mWindowDecorViewModel.onTaskClosing(change.getTaskInfo(), startT, finishT);
    }

    private void onChangeTransitionReady(
            TransitionInfo.Change change,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        mTaskChangeListener.ifPresent(listener -> listener.onTaskChanging(change.getTaskInfo()));
        mWindowDecorViewModel.onTaskChanging(
                change.getTaskInfo(), change.getLeash(), startT, finishT);
        mPendingHiddenTasks.remove(change.getTaskInfo().taskId);
    }

    private void onToFrontTransitionReady(
            TransitionInfo.Change change,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        mTaskChangeListener.ifPresent(
                listener -> listener.onTaskMovingToFront(change.getTaskInfo()));
        mWindowDecorViewModel.onTaskChanging(
                change.getTaskInfo(), change.getLeash(), startT, finishT);
        mPendingHiddenTasks.remove(change.getTaskInfo().taskId);
    }

    private void onToBackTransitionReady(
            TransitionInfo.Change change,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        if (mTransientTransition != null) {
            // The tasks will be transiently hidden, which means they are still visible.
            mPendingHiddenTasks.put(change.getTaskInfo().taskId, change.getTaskInfo());
        } else {
            mTaskChangeListener.ifPresent(
                    listener -> listener.onTaskMovingToBack(change.getTaskInfo()));
        }
        mWindowDecorViewModel.onTaskChanging(
                change.getTaskInfo(), change.getLeash(), startT, finishT);
    }

    @Override
    public void onTransitionStarting(@NonNull IBinder transition) {
        mDesktopInOrderTransitionObserver.ifPresent(o -> o.onTransitionStarting(transition));
    }

    @Override
    public void onTransitionMerged(@NonNull IBinder merged, @NonNull IBinder playing) {
        mDesktopInOrderTransitionObserver.ifPresent(o -> o.onTransitionMerged(merged, playing));

        final List<ActivityManager.RunningTaskInfo> infoOfMerged =
                mTransitionToTaskInfo.get(merged);
        if (infoOfMerged == null) {
            // We are adding window decorations of the merged transition to them of the playing
            // transition so if there is none of them there is nothing to do.
            return;
        }
        mTransitionToTaskInfo.remove(merged);

        final List<ActivityManager.RunningTaskInfo> infoOfPlaying =
                mTransitionToTaskInfo.get(playing);
        if (infoOfPlaying != null) {
            infoOfPlaying.addAll(infoOfMerged);
        } else {
            mTransitionToTaskInfo.put(playing, infoOfMerged);
        }
    }

    @Override
    public void onTransitionFinished(@NonNull IBinder transition, boolean aborted) {
        mDesktopInOrderTransitionObserver.ifPresent(
                o -> o.onTransitionFinished(transition, aborted));
        final List<ActivityManager.RunningTaskInfo> taskInfo =
                mTransitionToTaskInfo.getOrDefault(transition, Collections.emptyList());
        mTransitionToTaskInfo.remove(transition);
        for (int i = 0; i < taskInfo.size(); ++i) {
            mWindowDecorViewModel.destroyWindowDecoration(taskInfo.get(i));
        }

        if (transition == mTransientTransition) {
            for (ActivityManager.RunningTaskInfo task : mPendingHiddenTasks.values()) {
                mTaskChangeListener.ifPresent(it -> it.onTaskMovingToBack(task));
            }
            mPendingHiddenTasks.clear();
            mTransientTransition = null;
        }
    }
}
