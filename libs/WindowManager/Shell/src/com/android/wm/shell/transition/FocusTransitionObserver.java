/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.transition;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.window.DesktopExperienceFlags.ENABLE_INTERACTIVE_PICTURE_IN_PICTURE;
import static android.window.TransitionInfo.FLAG_IS_DISPLAY;
import static android.window.TransitionInfo.FLAG_MOVED_TO_TOP;

import static com.android.wm.shell.transition.Transitions.TransitionObserver;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager.RunningTaskInfo;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.ArraySet;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseLongArray;
import android.window.TransitionInfo;

import com.android.internal.protolog.ProtoLog;
import com.android.window.flags.Flags;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.FocusTransitionListener;
import com.android.wm.shell.shared.IFocusTransitionListener;
import com.android.wm.shell.shared.TransitionUtil.LeafTaskFilter;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellInit;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * The {@link TransitionObserver} that observes for transitions involving focus switch.
 * It reports transitions to callers outside of the process via {@link IFocusTransitionListener},
 * and callers within the process via {@link FocusTransitionListener}.
 */
public class FocusTransitionObserver {
    private static final String TAG = FocusTransitionObserver.class.getSimpleName();

    private final ShellCommandHandler mShellCommandHandler;

    private IFocusTransitionListener mRemoteListener;
    private final Map<FocusTransitionListener, Executor> mLocalListeners =
            new HashMap<>();

    private int mFocusedDisplayId = DEFAULT_DISPLAY;
    private final SparseArray<RunningTaskInfo> mFocusedTaskOnDisplay = new SparseArray<>();
    private final SparseLongArray mTaskFocusTimes = new SparseLongArray();

    private final ArraySet<RunningTaskInfo> mTmpTasksToBeNotified = new ArraySet<>();

    @Nullable private final DisplayController mDisplayController;

    /**
     * Constructor for when this class is only used to track state.
     */
    public FocusTransitionObserver() {
        mShellCommandHandler = null;
        mDisplayController = null;
    }

    public FocusTransitionObserver(
            @NonNull ShellInit shellInit,
            @NonNull ShellCommandHandler shellCommandHandler,
            @NonNull DisplayController displayController) {
        mShellCommandHandler = shellCommandHandler;
        mDisplayController = displayController;
        shellInit.addInitCallback(this::onInit, this);
    }

    private void onInit() {
        mShellCommandHandler.addDumpCallback(this::dump, this);
    }

    /**
     * Update display/window focus state from the given transition info and notifies changes if any.
     */
    public void updateFocusState(@NonNull TransitionInfo info) {
        ProtoLog.v(
                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "%s: Updating focus state for transition #%d",
                TAG,
                info.getDebugId());
        final SparseArray<RunningTaskInfo> lastTransitionFocusedTasks =
                mFocusedTaskOnDisplay.clone();
        final int initialGloballyFocusedTaskId = getGloballyFocusedTaskId();
        final int initialGloballyFocusedDisplayId = getGloballyFocusedDisplayId();

        // Find all leaf tasks in the transition.
        final List<Integer> leafTasks = new ArrayList<>();
        final LeafTaskFilter leafTaskFilter = new LeafTaskFilter(info);
        for (int i = 0; i < info.getChanges().size(); i++) {
            final TransitionInfo.Change change = info.getChanges().get(i);
            if (leafTaskFilter.test(change)) {
                leafTasks.add(change.getTaskInfo().taskId);
            }
        }
        final List<TransitionInfo.Change> changes = info.getChanges();
        // Iterate in reverse, so front-most tasks are processed last.
        for (int i = changes.size() - 1; i >= 0; i--) {
            final TransitionInfo.Change change = changes.get(i);

            final RunningTaskInfo task = change.getTaskInfo();
            final boolean updateTaskFocus = task != null && leafTasks.contains(task.taskId);
            if (updateTaskFocus) {
                // Update focus assuming that any task moved to another display is focused in
                // the new display.
                // TODO(sahok): remove this logic when b/388665104 is fixed
                final boolean isBeyondDisplay = change.getStartDisplayId() != INVALID_DISPLAY
                        && change.getEndDisplayId() != INVALID_DISPLAY
                        && change.getStartDisplayId() != change.getEndDisplayId();

                RunningTaskInfo lastTransitionFocusedTaskOnStartDisplay =
                        lastTransitionFocusedTasks.get(change.getStartDisplayId());
                final boolean isLastTransitionFocused =
                        lastTransitionFocusedTaskOnStartDisplay != null
                                && task.taskId
                                == lastTransitionFocusedTaskOnStartDisplay.taskId;
                if (change.getMode() == TRANSIT_CHANGE && isBeyondDisplay
                        && isLastTransitionFocused) {
                    // The task have moved to another display and keeps its focus.
                    // MOVE_TO_TOP is not reported but we need to update the focused task in
                    // the end display.
                    updateFocusedTaskPerDisplay(task, change.getEndDisplayId());
                    if (task.taskId == initialGloballyFocusedTaskId
                            && change.getStartDisplayId() == initialGloballyFocusedDisplayId
                            && change.hasFlags(FLAG_MOVED_TO_TOP)) {
                        updateFocusedDisplay(change.getEndDisplayId());
                    }
                } else if (ENABLE_INTERACTIVE_PICTURE_IN_PICTURE.isTrue() && task.isFocused) {
                    // With ENABLE_INTERACTIVE_PICTURE_IN_PICTURE enabled, transitions include
                    // task with global focus (if changed).
                    updateFocusedTaskPerDisplay(task, task.displayId);
                } else if (change.hasFlags(FLAG_MOVED_TO_TOP) || change.getMode() == TRANSIT_OPEN) {
                    updateFocusedTaskPerDisplay(task, task.displayId);
                }
            }

            if (change.hasFlags(FLAG_IS_DISPLAY) && change.hasFlags(FLAG_MOVED_TO_TOP)) {
                if (mFocusedDisplayId != change.getEndDisplayId()) {
                    // TODO(b/514358772): Investigate why close lid moves the display to the
                    //  front rather than just changing the physical device used.
                    if (mDisplayController != null &&
                        mDisplayController.getDisplay(mFocusedDisplayId) == null) {
                            ProtoLog.d(
                                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                                "%s: mFocusedDisplayId=%d is disconnected; wait until "
                                        + "after disconnect transition to update focus state.",
                                TAG,
                                mFocusedDisplayId);
                    } else {
                        updateFocusedDisplay(change.getEndDisplayId());
                    }
                }
            }
        }
        mTmpTasksToBeNotified.forEach(this::notifyTaskFocusChanged);
        mTmpTasksToBeNotified.clear();
    }

    /**
     * Called when a display is being disconnected (removed or switched to mirroring).
     * Resets the focused display if the disconnected display was the one with focus.
     */
    public void onDisplayDisconnected(int displayId, int nextDisplayId) {
        if (!Flags.enableFocusResetOnDisplayRemoval()) {
            return;
        }

        mFocusedTaskOnDisplay.remove(displayId);
        if (mFocusedDisplayId == displayId) {
            Slog.d(TAG, "The focused display " + displayId
                    + " is disconnected. Reset focus to " + nextDisplayId);
            updateFocusedDisplay(nextDisplayId);
        }
    }

    private void updateFocusedTaskPerDisplay(RunningTaskInfo task, int displayId) {
        final RunningTaskInfo lastFocusedTaskOnDisplay =
                mFocusedTaskOnDisplay.get(displayId);
        mFocusedTaskOnDisplay.put(displayId, task);

        final int lastFocusedId = lastFocusedTaskOnDisplay != null
                ? lastFocusedTaskOnDisplay.taskId : INVALID_TASK_ID;
        if (lastFocusedId == task.taskId) {
            ProtoLog.d(
                    ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                    "%s: Task id=%d is already focused on displayId=%d. Skip notifying.",
                    TAG,
                    task.taskId,
                    displayId);
            return;
        }

        ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "%s: Focus updated on displayId=%d to taskId=%d",
                TAG,
                displayId,
                task.taskId);

        if (lastFocusedTaskOnDisplay != null) {
            mTmpTasksToBeNotified.add(lastFocusedTaskOnDisplay);
        }
        mTmpTasksToBeNotified.add(task);
    }

    private void updateFocusedDisplay(int endDisplayId) {
        final RunningTaskInfo lastGloballyFocusedTask =
                mFocusedTaskOnDisplay.get(mFocusedDisplayId);
        if (lastGloballyFocusedTask != null) {
            mTmpTasksToBeNotified.add(lastGloballyFocusedTask);
        }
        mFocusedDisplayId = endDisplayId;
        ProtoLog.d(
                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "%s: Globally focused display changed to displayId=%d",
                TAG,
                endDisplayId);
        notifyFocusedDisplayChanged();
        final RunningTaskInfo currentGloballyFocusedTask =
                mFocusedTaskOnDisplay.get(mFocusedDisplayId);
        if (currentGloballyFocusedTask != null) {
            mTmpTasksToBeNotified.add(currentGloballyFocusedTask);
        }
    }

    /**
     * Sets the focus transition listener that receives any transitions resulting in focus switch.
     * This is for calls from outside the Shell, within the host process.
     *
     */
    public void setLocalFocusTransitionListener(FocusTransitionListener listener,
            Executor executor) {
        mLocalListeners.put(listener, executor);
        final int focusedDisplayId = mFocusedDisplayId;
        final RunningTaskInfo focusedTask = mFocusedTaskOnDisplay.get(focusedDisplayId);
        executor.execute(() -> {
            listener.onFocusedDisplayChanged(focusedDisplayId);
            if (focusedTask != null) {
                listener.onFocusedTaskChanged(focusedTask,
                        /* isFocusedOnDisplay= */ true,
                        /* isFocusedGlobally= */ true);
            }
        });
    }

    /**
     * Unsets the focus transition listener that receives any transitions resulting in focus switch.
     * This is for calls from outside the Shell, within the host process.
     *
     */
    public void unsetLocalFocusTransitionListener(FocusTransitionListener listener) {
        mLocalListeners.remove(listener);
    }

    /**
     * Sets the focus transition listener that receives any transitions resulting in focus switch.
     * This is for calls from outside the host process.
     */
    public void setRemoteFocusTransitionListener(Transitions transitions,
            IFocusTransitionListener listener) {
        mRemoteListener = listener;
        notifyFocusedDisplayChangedToRemote();
    }

    private void notifyTaskFocusChanged(RunningTaskInfo task) {
        final boolean isFocusedOnDisplay = isFocusedOnDisplay(task);
        final boolean isFocusedGlobally = hasGlobalFocus(task);
        if (isFocusedOnDisplay) {
            long time = SystemClock.elapsedRealtime();
            mTaskFocusTimes.put(task.taskId, time);
        }
        notifyFocusedTaskChangedToRemote(task, isFocusedOnDisplay, isFocusedGlobally);
        ProtoLog.v(
                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "%s: Notifying local listeners of task focus change: taskId=%d,"
                    + " isFocusedOnDisplay=%b, isFocusedGlobally=%b",
                TAG,
                task.taskId,
                isFocusedOnDisplay,
                isFocusedGlobally);
        mLocalListeners.forEach((listener, executor) ->
                executor.execute(() -> listener.onFocusedTaskChanged(task, isFocusedOnDisplay,
                        isFocusedGlobally)));
    }

    /**
     * Removes the given task ID from the task focus times array so that the ID can be later
     * reused.
     */
    public void onTaskRemoved(int taskId) {
        mTaskFocusTimes.delete(taskId);
    }

    private void notifyFocusedDisplayChanged() {
        notifyFocusedDisplayChangedToRemote();
        final int focusedDisplayId = mFocusedDisplayId;
        ProtoLog.v(
                ShellProtoLogGroup.WM_SHELL_TRANSITIONS,
                "%s: Notifying local listeners of display focus change: displayId=%d",
                TAG,
                focusedDisplayId);
        mLocalListeners.forEach((listener, executor) ->
                executor.execute(() -> listener.onFocusedDisplayChanged(focusedDisplayId)));
    }

    private void notifyFocusedDisplayChangedToRemote() {
        if (mRemoteListener != null) {
            try {
                mRemoteListener.onFocusedDisplayChanged(mFocusedDisplayId);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed call notifyFocusedDisplayChangedToRemote", e);
            }
        }
    }

    private void notifyFocusedTaskChangedToRemote(RunningTaskInfo task, boolean isFocusedOnDisplay,
            boolean isFocusedGlobally) {
        if (mRemoteListener != null) {
            try {
                mRemoteListener.onFocusedTaskChanged(task, isFocusedOnDisplay, isFocusedGlobally);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed call notifyFocusedTaskChangedToRemote", e);
            }
        }
    }

    /** Returns if the given RunningTaskInfo is focused */
    public boolean isFocusedOnDisplay(@NonNull RunningTaskInfo task) {
        final RunningTaskInfo focusedTaskOnDisplay = mFocusedTaskOnDisplay.get(task.displayId);
        return focusedTaskOnDisplay != null && focusedTaskOnDisplay.taskId == task.taskId;
    }

    /** Returns the globally focused display id. */
    public int getGloballyFocusedDisplayId() {
        if (mFocusedDisplayId == INVALID_DISPLAY) {
            return INVALID_DISPLAY;
        }
        return mFocusedDisplayId;
    }

    /**
     * Gets the globally focused task ID.
     */
    public int getGloballyFocusedTaskId() {
        if (mFocusedDisplayId == INVALID_DISPLAY) {
            return INVALID_TASK_ID;
        }
        final RunningTaskInfo globallyFocusedTask = mFocusedTaskOnDisplay.get(mFocusedDisplayId);
        return globallyFocusedTask != null ? globallyFocusedTask.taskId : INVALID_TASK_ID;
    }

    /**
     * Checks whether the given task has focused globally on the system.
     * (Note {@link RunningTaskInfo#isFocused} represents per-display focus.)
     */
    public boolean hasGlobalFocus(@NonNull RunningTaskInfo task) {
        return task.displayId == mFocusedDisplayId && isFocusedOnDisplay(task);
    }

    /**
     * Gets the focused task ID on a specific display.
     *
     * @param displayId The ID of the display.
     * @return The task ID of the focused task on the given display,
     *         or {@code INVALID_TASK_ID} if no task is focused or display not recorded in the
     *         observer.
     */
    public int getFocusedTaskIdOnDisplay(int displayId) {
        final RunningTaskInfo taskInfo = mFocusedTaskOnDisplay.get(displayId);
        // Some properties of `taskInfo` can be stale as this observer only updates the cache when
        // the focus changes. So we here returns only taskId to ask callers to fetch the TaskInfo
        // if needed.
        return taskInfo != null ? taskInfo.taskId : INVALID_TASK_ID;
    }

    /**
     * Gets the latest focus time for a task.
     */
    public long getTaskFocusTime(int taskId) {
        return mTaskFocusTimes.get(taskId, /* valueIfKeyNotFound= */ 0L);
    }

    /**
     * Returns a mapping of display id -> focused task id on that display.
     */
    public void setFocusedTaskIdsPerDisplay(Map<Integer, Integer> focusedTaskPerDisplay) {
        focusedTaskPerDisplay.clear();
        for (int i = 0; i < mFocusedTaskOnDisplay.size(); i++) {
            final int displayId = mFocusedTaskOnDisplay.keyAt(i);
            final RunningTaskInfo taskInfo = mFocusedTaskOnDisplay.valueAt(i);
            focusedTaskPerDisplay.put(displayId, taskInfo.taskId);
        }
    }

    /** Dumps focused display and tasks. */
    public void dump(PrintWriter originalWriter, String prefix) {
        final IndentingPrintWriter writer =
                new IndentingPrintWriter(originalWriter, "    ", prefix);
        writer.println("FocusTransitionObserver:");
        writer.increaseIndent();
        writer.printf("currentFocusedDisplayId=%d\n", mFocusedDisplayId);
        writer.println("currentFocusedTaskOnDisplay:");
        writer.increaseIndent();
        for (int i = 0; i < mFocusedTaskOnDisplay.size(); i++) {
            writer.printf("Display #%d: taskId=%d topActivity=%s\n",
                    mFocusedTaskOnDisplay.keyAt(i),
                    mFocusedTaskOnDisplay.valueAt(i).taskId,
                    mFocusedTaskOnDisplay.valueAt(i).topActivity);
        }
    }
}
