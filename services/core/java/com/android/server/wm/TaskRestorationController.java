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

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;

import static com.android.server.wm.WindowManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.pm.UserProperties;
import android.os.UserManager;
import android.util.IntArray;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.pm.UserManagerInternal;

/**
 * Helper class to manage task restoration state per display on user switches.
 */
class TaskRestorationController {
    private static final String TAG = TAG_WITH_CLASS_NAME ? "TaskRestorationController" : TAG_WM;

    // Old task restoration logic tracking (home display only)
    @VisibleForTesting
    final SparseArray<IntArray> mUserVisibleRootTasks = new SparseArray<>();

    // New per-display task restoration logic tracking
    @VisibleForTesting
    final SparseArray<SparseArray<IntArray>> mUserVisibleRootTasksPerDisplay =
            new SparseArray<>();

    final RootWindowContainer mRootWindowContainer;
    private UserManagerInternal mUserManagerInternal;

    TaskRestorationController(@NonNull RootWindowContainer rootWindowContainer) {
        mRootWindowContainer = rootWindowContainer;
    }

    private UserManagerInternal getUserManagerInternal() {
        if (mUserManagerInternal == null) {
            mUserManagerInternal = mRootWindowContainer.mWmService.mUmInternal;
        }
        return mUserManagerInternal;
    }

    void saveUserVisibleTasks(int userId) {
        if (com.android.window.flags.Flags.restoreTaskStatePerDisplay()) {
            final SparseArray<IntArray> visibleRootTasksPerDisplay = new SparseArray<>();
            mRootWindowContainer.forAllDisplays(displayContent -> {
                if (shouldIgnoreDisplayForTaskRestoration(displayContent)) {
                    return;
                }
                if (!isDisplayVisibleToCurrentUser(displayContent.mDisplayId)) {
                    return;
                }
                final IntArray visibleRootTasks = new IntArray();
                displayContent.forAllRootTasks(rootTask -> {
                    // Only track visible root tasks. This captures the exact visual state
                    // of the session being switched off.
                    if (rootTask.isVisible()) {
                        visibleRootTasks.add(rootTask.getRootTaskId());
                    }
                }, /* traverseTopToBottom */ false);
                if (visibleRootTasks.size() > 0) {
                    visibleRootTasksPerDisplay.put(displayContent.mDisplayId, visibleRootTasks);
                }
            });
            mUserVisibleRootTasksPerDisplay.put(userId, visibleRootTasksPerDisplay);
        } else {
            final IntArray visibleRootTasks = new IntArray();
            mRootWindowContainer.forAllRootTasks(rootTask -> {
                // If the task is visible, it should have activities that are visible to
                // the current user, so don't check for task's user id since it is
                // redundant and might accidentally exclude a non-leaf tasks that
                // aren't associated with one particular user.
                final boolean restoreTask = rootTask.isVisible();
                // Only preserve the rootTask that is on the home display
                if (restoreTask && rootTask.isOnHomeDisplay()) {
                    visibleRootTasks.add(rootTask.getRootTaskId());
                }
            }, /* traverseTopToBottom */ false);
            mUserVisibleRootTasks.put(userId, visibleRootTasks);
        }
    }

    void persistAlwaysVisibleUserTaskIfNeeded(@Nullable Task topFocusedRootTask,
            int focusRootTaskId) {
        if (topFocusedRootTask != null && isAlwaysVisibleUser(topFocusedRootTask.mUserId)) {
            Slog.i(TAG, "Persisting top task because it belongs to an always-visible user");
            final int currentUserId = mRootWindowContainer.mCurrentUser;
            // For a normal user-switch, we will restore the new user's task. But if the pre-switch
            // top task is an always-visible (Communal) one, keep it even after the switch.
            if (com.android.window.flags.Flags.restoreTaskStatePerDisplay()) {
                final int displayId = topFocusedRootTask.getDisplayId();
                final SparseArray<IntArray> userTasks =
                        getPreviousUserVisibleRootTasks(currentUserId);
                final IntArray rootTasks = userTasks.get(displayId, new IntArray());
                rootTasks.add(focusRootTaskId);
                userTasks.put(displayId, rootTasks);
            } else {
                if (topFocusedRootTask.isOnHomeDisplay()) {
                    final IntArray rootTasks =
                            mUserVisibleRootTasks.get(currentUserId, new IntArray());
                    rootTasks.add(focusRootTaskId);
                    mUserVisibleRootTasks.put(currentUserId, rootTasks);
                }
            }
        }
    }

    boolean restoreUserVisibleTasks(int userId) {
        boolean homeInFront = false;
        if (com.android.window.flags.Flags.restoreTaskStatePerDisplay()) {
            final SparseArray<IntArray> userTasks = mUserVisibleRootTasksPerDisplay.get(userId);
            mRootWindowContainer.forAllDisplays(display -> {
                if (shouldIgnoreDisplayForTaskRestoration(display)) {
                    return;
                }
                // Only restore state to displays the incoming user is allowed to see.
                // At this point, the system-wide state should have caught up, so we can use
                // isUserVisible for the target user.
                if (!getUserManagerInternal().isUserVisible(userId, display.mDisplayId)) {
                    return;
                }
                boolean restored = false;
                if (userTasks != null) {
                    final IntArray rootTaskIdsToRestore = userTasks.get(display.mDisplayId);
                    if (rootTaskIdsToRestore != null) {
                        for (int j = 0; j < rootTaskIdsToRestore.size(); j++) {
                            final Task rootTask = mRootWindowContainer.getRootTask(
                                    rootTaskIdsToRestore.get(j));
                            if (restoreRootTaskOnDisplay(rootTask, display.mDisplayId)) {
                                restored = true;
                            }
                        }
                    }
                }

                // If the display HAD saved tasks but none could be restored or not saved tasks,
                // launch home as a fallback if the display supports it.
                if (!restored && display.getDefaultTaskDisplayArea().canHostHomeTask()) {
                    mRootWindowContainer.resumeHomeActivity(/* prev */ null,
                            "switchUserOnDisplay", display.getDefaultTaskDisplayArea());
                }
            });
            // Clear the stored state after it has been restored.
            mUserVisibleRootTasksPerDisplay.remove(userId);
            // When per-display task restoration is enabled, any fallback Home launches
            // are already handled individually per display during the restoration phase.
            // Returning false prevents WindowManagerService#moveUserToForeground from
            // triggering an additional, redundant Home launch on the default display,
            // which could incorrectly obscure restored tasks.
            return false;
        } else {
            final IntArray rootTaskIdsToRestore = mUserVisibleRootTasks.get(userId);
            if (rootTaskIdsToRestore == null || rootTaskIdsToRestore.size() == 0) {
                // If there are no root tasks saved, try restore id 0 which should create and
                // launch the home task.
                handleRootTaskLaunchOnUserSwitch(INVALID_TASK_ID);
                homeInFront = true;
            } else {
                for (int i = 0; i < rootTaskIdsToRestore.size(); i++) {
                    handleRootTaskLaunchOnUserSwitch(
                            rootTaskIdsToRestore.get(i));
                }
                // Check if the top task is type home
                final int topRootTaskId = rootTaskIdsToRestore.get(rootTaskIdsToRestore.size() - 1);
                homeInFront = isHomeTask(mRootWindowContainer.getRootTask(topRootTaskId));
            }
        }
        return homeInFront;
    }

    private boolean isHomeTask(@Nullable Task rootTask) {
        return rootTask != null && rootTask.isActivityTypeHome();
    }

    private void handleRootTaskLaunchOnUserSwitch(int restoreRootTaskId) {
        Task rootTask = mRootWindowContainer.getRootTask(restoreRootTaskId);
        if (rootTask == null) {
            rootTask = mRootWindowContainer.getDefaultTaskDisplayArea().getOrCreateRootHomeTask();
        }
        if (rootTask.isOnHomeDisplay()) {
            rootTask.moveToFront("switchUserOnHomeDisplay");
        } else {
            // Root task was moved to another display while user was swapped out.
            mRootWindowContainer.resumeHomeActivity(null, "switchUserOnOtherDisplay",
                    mRootWindowContainer.getDefaultTaskDisplayArea());
        }
    }

    private boolean restoreRootTaskOnDisplay(@Nullable Task rootTask, int displayId) {
        if (rootTask != null && rootTask.getDisplayArea() != null
                && rootTask.getDisplayId() == displayId) {
            rootTask.moveToFront("switchUserOnDisplay");
            return true;
        }
        return false;
    }

    /** Returns whether the given user is to be always-visible (e.g. a communal profile). */
    private boolean isAlwaysVisibleUser(@UserIdInt int userId) {
        final UserProperties properties = getUserManagerInternal().getUserProperties(userId);
        return properties != null && properties.getAlwaysVisible();
    }

    /**
     * Returns whether the given display is visible to the current user.
     * This check is optimized for the state-saving phase of a user switch.
     */
    @VisibleForTesting
    boolean isDisplayVisibleToCurrentUser(int displayId) {
        // The current user is always visible on the default display.
        if (displayId == DEFAULT_DISPLAY) {
            return true;
        }
        // If visible background users (MUMD) are NOT enabled, then all secondary displays
        // also belong to the current user.
        if (!UserManager.isVisibleBackgroundUsersEnabled()) {
            return true;
        }
        // On MUMD devices, we check if the user assigned to the display is a visible full
        // background user.
        final int assignedUserId = getUserManagerInternal().getUserAssignedToDisplay(displayId);
        return !getUserManagerInternal().isVisibleBackgroundFullUser(assignedUserId);
    }

    private int getProfileParentId(@UserIdInt int userId) {
        return getUserManagerInternal().getProfileParentId(userId);
    }

    void removeUser(int userId) {
        mUserVisibleRootTasks.delete(userId);
        mUserVisibleRootTasksPerDisplay.delete(userId);
    }

    /**
     * Returns whether the given {@code userId} and {@code displayId} should be tracked for
     * per-display task visibility restoration.
     */
    private boolean shouldTrackBgUserVisibleTasks(int userId, int displayId) {
        if (displayId == INVALID_DISPLAY) {
            return false;
        }
        final int parentId = getProfileParentId(userId);
        // Since the system user cannot transition into a visible background full user, we
        // only handle the restoration of background users that switch in coordination with
        // the system user.
        return parentId != mRootWindowContainer.mCurrentUser
                && !getUserManagerInternal().isVisibleBackgroundFullUser(parentId);
    }

    /**
     * Adds a root task to the per-display visible root task list for a background user.
     * Please use {@link #shouldTrackBgUserVisibleTasks(int, int)} to
     * make sure the root task should be traced first.
     *
     * @see #shouldTrackBgUserVisibleTasks(int, int)
     */
    @VisibleForTesting
    void addBgUserVisibleRootTask(int userId, int displayId, int rootTaskId) {
        final int parentId = getProfileParentId(userId);
        final SparseArray<IntArray> userTasks = getPreviousUserVisibleRootTasks(parentId);
        final IntArray tasks = userTasks.get(displayId, new IntArray());
        if (tasks.size() > 0 && tasks.get(tasks.size() - 1) == rootTaskId) {
            return;
        }

        // Ensure the task is added to the top (end) of the list.
        final int index = tasks.indexOf(rootTaskId);
        if (index != -1) {
            tasks.remove(index);
        }
        tasks.add(rootTaskId);
        userTasks.put(displayId, tasks);
    }

    /**
     * Removes a root task from the per-display visible root task list for a background user.
     * Please use {@link #shouldTrackBgUserVisibleTasks(int, int)} to
     * make sure the root task should be traced first.
     *
     * @see #shouldTrackBgUserVisibleTasks(int, int)
     */
    void removeBgUserVisibleRootTask(int userId, int displayId, int rootTaskId) {
        final int parentId = getProfileParentId(userId);
        final SparseArray<IntArray> userTasks = mUserVisibleRootTasksPerDisplay.get(parentId);
        if (userTasks == null) {
            return;
        }

        final IntArray tasks = userTasks.get(displayId);
        if (tasks != null) {
            final int index = tasks.indexOf(rootTaskId);
            if (index != -1) {
                tasks.remove(index);
                // Remove the display entry if it no longer has any tracked tasks.
                if (tasks.size() == 0) {
                    userTasks.remove(displayId);
                    // Also remove the user entry if they no longer have tasks on any display.
                    if (userTasks.size() == 0) {
                        mUserVisibleRootTasksPerDisplay.remove(parentId);
                    }
                }
            }
        }
    }

    /**
     * Update the last used root task id for non-current user (current user's last
     * used root task is the focused root task)
     */
    void updateUserRootTask(int userId, @Nullable Task rootTask) {
        final int currentUserId = mRootWindowContainer.mCurrentUser;
        if (com.android.window.flags.Flags.restoreTaskStatePerDisplay()) {
            // Trigger tracking on launch for background users to bridge the gap:
            // In production, when a task is first created, it is added to TDA before
            // any activities are attached. During TDA#onChildPositionChanged, it has
            // no activities (task.hasActivity() is false), so tracking is skipped.
            //
            // Additionally, new tasks are always initialized with mUserId = 0 first.
            // For non-zero background users (e.g. User 11), setIntent() later updates the ID
            // (0 -> 11), triggering setIntent's change check and tracking it there.
            // But for User 0, setIntent sees no ID change (0 -> 0) and skips it.
            //
            // Since TDA is not notified when activities are later attached to the task,
            // we manually trigger the tracking check here once the task is fully populated.
            // We restrict this to non-current users (parentId != currentUserId)
            // to avoid duplicate calls for the foreground active session.
            final int parentId = getProfileParentId(userId);
            if (parentId != currentUserId && rootTask != null) {
                final TaskDisplayArea tda = rootTask.getDisplayArea();
                if (tda != null) {
                    trackBgUserVisibleTaskIfNeeded(tda);
                }
            }
            return;
        }

        if (userId != currentUserId) {
            if (rootTask == null) {
                rootTask = mRootWindowContainer.getDefaultTaskDisplayArea()
                        .getOrCreateRootHomeTask();
            }

            // Only update it when the rootTask that is on the home display
            if (!rootTask.isOnHomeDisplay()) {
                return;
            }

            final IntArray rootTasks = mUserVisibleRootTasks.get(userId, new IntArray());
            // If root task already exists in the list, move it to the top instead.
            final int rootTaskIndex = rootTasks.indexOf(rootTask.getRootTaskId());
            if (rootTaskIndex != -1) {
                rootTasks.remove(rootTaskIndex);
            }
            rootTasks.add(rootTask.getRootTaskId());
            mUserVisibleRootTasks.put(userId, rootTasks);
        }
    }

    /**
     * Tracks the topmost root task for a background user on the given display area.
     */
    void trackBgUserVisibleTaskIfNeeded(@NonNull TaskDisplayArea tda) {
        final Task topRootTask = tda.getRootTask(t -> !t.isAlwaysOnTop());
        // The reactive tracker is designed to capture only the frontmost visible task of the
        // background user's session.
        //
        // We only track the topmost root task. If the topmost task does not satisfy the tracking
        // criteria (e.g., it belongs to the current foreground user), it belongs to a different
        // active session and is already captured during switchUser(). Looking deeper into the
        // stack is unnecessary and would incorrectly capture covered, non-visible tasks.
        if (topRootTask != null && topRootTask.hasActivity()
                && !topRootTask.showToCurrentUser()) {
            final int topLeafTaskUserId = topRootTask.getTopLeafTask().mUserId;
            if (shouldTrackBgUserVisibleTasks(topLeafTaskUserId, tda.getDisplayId())) {
                addBgUserVisibleRootTask(topLeafTaskUserId, tda.getDisplayId(),
                        topRootTask.mTaskId);
            }
        }
    }

    /**
     * Gets the visible root tasks for a user from {@link #mUserVisibleRootTasksPerDisplay}.
     * Creates a new entry if it doesn't exist.
     */
    @NonNull
    private SparseArray<IntArray> getPreviousUserVisibleRootTasks(int userId) {
        SparseArray<IntArray> userTasks = mUserVisibleRootTasksPerDisplay.get(userId);
        if (userTasks == null) {
            userTasks = new SparseArray<>();
            mUserVisibleRootTasksPerDisplay.put(userId, userTasks);
        }
        return userTasks;
    }

    /**
     * Called when a task's parent changes.
     * Prunes the task from background user visible task tracking if it is detached,
     * no longer a root task, or moved to a different display.
     */
    void onTaskParentChanged(@NonNull Task task, @Nullable WindowContainer oldParent,
            @Nullable WindowContainer newParent) {
        if (!com.android.window.flags.Flags.restoreTaskStatePerDisplay()) {
            return;
        }
        final TaskDisplayArea oldTda = (oldParent != null)
                ? oldParent.asTaskDisplayArea() : null;
        if (oldTda != null) {
            final int topLeafTaskUserId = task.getTopLeafTask().mUserId;
            if (shouldTrackBgUserVisibleTasks(topLeafTaskUserId, oldTda.getDisplayId())) {
                // Prune the task from tracking if it is detached, no longer a root task
                // (e.g. reparented to an organized task), or moved to a different display.
                if (newParent == null || !task.isRootTask()
                        || oldTda.getDisplayId() != task.getDisplayId()) {
                    removeBgUserVisibleRootTask(topLeafTaskUserId, oldTda.getDisplayId(),
                            task.mTaskId);
                }
            }
        }
    }

    /**
     * Returns true if the display should be ignored during user switch operations
     * because we don't need to preserve (save) or restore visible tasks on it
     * (e.g. if it is being removed, already removed, or cannot host tasks).
     */
    private boolean shouldIgnoreDisplayForTaskRestoration(@NonNull DisplayContent display) {
        return display.isRemoving() || display.isRemoved() || !display.mDisplay.canHostTasks();
    }
}
