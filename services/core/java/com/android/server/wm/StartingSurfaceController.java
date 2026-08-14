/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static android.window.StartingWindowInfo.TYPE_PARAMETER_ACTIVITY_CREATED;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_ACTIVITY_DRAWN;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_ALLOW_HANDLE_SOLID_COLOR_SCREEN;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_ALLOW_TASK_SNAPSHOT;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_APP_PREFERS_ICON;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_LEGACY_SPLASH_SCREEN;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_NEW_TASK;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_PROCESS_RUNNING;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_TASK_SWITCH;
import static android.window.StartingWindowInfo.TYPE_PARAMETER_USE_SOLID_COLOR_SPLASH_SCREEN;

import static com.android.server.wm.ActivityRecord.STARTING_WINDOW_TYPE_SNAPSHOT;
import static com.android.server.wm.ActivityRecord.STARTING_WINDOW_TYPE_SPLASH_SCREEN;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.compat.CompatChanges;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledSince;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Slog;
import android.util.proto.ProtoOutputStream;
import android.view.Display;
import android.view.SurfaceControl;
import android.window.ITaskOrganizer;
import android.window.ITransitionPlayer;
import android.window.IWindowlessStartingSurfaceCallback;
import android.window.SplashScreenView;
import android.window.StartingWindowInfo;
import android.window.StartingWindowRemovalInfo;
import android.window.TaskSnapshot;
import android.window.TaskSnapshotManager;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.function.Supplier;

/**
 * Managing to create and release a starting window surface.
 */
public class StartingSurfaceController {
    private static final String TAG = TAG_WITH_CLASS_NAME
            ? StartingSurfaceController.class.getSimpleName() : TAG_WM;
    /**
     * Application is allowed to receive the
     * {@link
     * android.window.SplashScreen.OnExitAnimationListener#onSplashScreenExit(SplashScreenView)}
     * callback, even when the splash screen only shows a solid color.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = android.os.Build.VERSION_CODES.TIRAMISU)
    private static final long ALLOW_COPY_SOLID_COLOR_VIEW = 205907456L;

    private final WindowManagerService mService;
    private final SplashScreenExceptionList mSplashScreenExceptionsList;

    // Cache status while deferring add starting window
    boolean mInitProcessRunning;
    boolean mInitNewTask;
    boolean mInitTaskSwitch;
    private final ArrayList<DeferringStartingWindowRecord> mDeferringAddStartActivities =
            new ArrayList<>();
    private boolean mDeferringAddStartingWindow;

    public StartingSurfaceController(WindowManagerService wm) {
        mService = wm;
        mSplashScreenExceptionsList = new SplashScreenExceptionList(wm.mContext.getMainExecutor());
    }

    static boolean isStartingWindowViaTransitionPlayer() {
        // TODO(b/410930250, b/535437073): After unifyShellBinders enabled, clean up starting window
        //  related methods in ITransitonPlayer.
        return com.android.window.flags.Flags.routeStartingWindowViaTransitionPlayer()
                && !com.android.window.flags.Flags.unifyShellBinders();
    }

    StartingSurface createSplashScreenStartingSurface(ActivityRecord activity, int theme) {
        final Task task = activity.getTask();
        if (task == null) {
            return null;
        }
        if (addStartingWindow(task, activity, theme, null /* taskSnapshot */)) {
            if (!isStartingWindowViaTransitionPlayer()) {
                final TaskOrganizerController controller =
                        mService.mAtmService.mTaskOrganizerController;
                return new StartingSurface(task, controller.getTaskOrganizer());
            } else {
                return new StartingSurface(task, null);
            }
        }
        return null;
    }

    /**
     * @see SplashScreenExceptionList#isException(String, int, Supplier)
     */
    boolean isExceptionApp(@NonNull String packageName, int targetSdk,
            @Nullable Supplier<ApplicationInfo> infoProvider) {
        return mSplashScreenExceptionsList.isException(packageName, targetSdk, infoProvider);
    }

    static int makeStartingWindowTypeParameter(boolean newTask, boolean taskSwitch,
            boolean processRunning, boolean allowTaskSnapshot, boolean activityCreated,
            boolean isSolidColor, boolean useLegacy, boolean activityDrawn, int startingWindowType,
            boolean appPrefersIcon, String packageName, int userId) {
        int parameter = 0;
        if (newTask) {
            parameter |= TYPE_PARAMETER_NEW_TASK;
        }
        if (taskSwitch) {
            parameter |= TYPE_PARAMETER_TASK_SWITCH;
        }
        if (processRunning) {
            parameter |= TYPE_PARAMETER_PROCESS_RUNNING;
        }
        if (allowTaskSnapshot) {
            parameter |= TYPE_PARAMETER_ALLOW_TASK_SNAPSHOT;
        }
        if (activityCreated || startingWindowType == STARTING_WINDOW_TYPE_SNAPSHOT) {
            parameter |= TYPE_PARAMETER_ACTIVITY_CREATED;
        }
        if (isSolidColor) {
            parameter |= TYPE_PARAMETER_USE_SOLID_COLOR_SPLASH_SCREEN;
        }
        if (useLegacy) {
            parameter |= TYPE_PARAMETER_LEGACY_SPLASH_SCREEN;
        }
        if (activityDrawn) {
            parameter |= TYPE_PARAMETER_ACTIVITY_DRAWN;
        }
        if (startingWindowType == STARTING_WINDOW_TYPE_SPLASH_SCREEN
                && CompatChanges.isChangeEnabled(ALLOW_COPY_SOLID_COLOR_VIEW, packageName,
                UserHandle.of(userId))) {
            parameter |= TYPE_PARAMETER_ALLOW_HANDLE_SOLID_COLOR_SCREEN;
        }
        if (appPrefersIcon) {
            parameter |= TYPE_PARAMETER_APP_PREFERS_ICON;
        }
        return parameter;
    }

    StartingSurface createTaskSnapshotSurface(ActivityRecord activity, TaskSnapshot taskSnapshot) {
        final Task task = activity.getTask();
        if (task == null) {
            Slog.w(TAG, "TaskSnapshotSurface.create: Failed to find task for activity="
                    + activity);
            return null;
        }
        // For snapshot surface, the top activity could be trampoline activity, so here should
        // search for top fullscreen activity in the task.
        final WindowState mainWindow = task.getTopFullscreenMainWindow();
        if (mainWindow == null) {
            Slog.w(TAG, "TaskSnapshotSurface.create: no main window in " + activity);
            return null;
        }
        if (activity.mDisplayContent.getRotation() != taskSnapshot.getRotation()) {
            // The snapshot should have been checked by ActivityRecord#isSnapshotCompatible
            // that the activity will be updated to the same rotation as the snapshot. Since
            // the transition is not started yet, fixed rotation transform needs to be applied
            // earlier to make the snapshot show in a rotated container.
            final int knownRotation = com.android.window.flags.Flags.useSnapshotFixedRotation()
                    ? taskSnapshot.getRotation()
                    : android.app.WindowConfiguration.ROTATION_UNDEFINED;
            activity.mDisplayContent.handleTopActivityLaunchingInDifferentOrientation(
                    activity, false /* checkOpening */, knownRotation);
        }
        if (addStartingWindow(task, activity, 0, taskSnapshot)) {
            if (!isStartingWindowViaTransitionPlayer()) {
                final TaskOrganizerController controller =
                        mService.mAtmService.mTaskOrganizerController;
                return new StartingSurface(task, controller.getTaskOrganizer());
            } else {
                return new StartingSurface(task, null);
            }
        }
        return null;
    }

    private static final class DeferringStartingWindowRecord {
        final ActivityRecord mDeferring;
        final ActivityRecord mPrev;
        final ActivityRecord mSource;

        DeferringStartingWindowRecord(ActivityRecord deferring, ActivityRecord prev,
                ActivityRecord source) {
            mDeferring = deferring;
            mPrev = prev;
            mSource = source;
        }
    }

    /**
     * Shows a starting window while starting a new activity. Do not use this method to create a
     * starting window for an existing activity.
     */
    void showStartingWindow(ActivityRecord target, ActivityRecord prev,
            boolean newTask, boolean isTaskSwitch, ActivityRecord source) {
        if (mDeferringAddStartingWindow) {
            addDeferringRecord(target, prev, newTask, isTaskSwitch, source);
        } else {
            target.showStartingWindow(prev, newTask, isTaskSwitch, true /* startActivity */,
                    source);
        }
    }

    /**
     * Queueing the starting activity status while deferring add starting window.
     * @see Task#startActivityLocked
     */
    private void addDeferringRecord(ActivityRecord deferring, ActivityRecord prev,
            boolean newTask, boolean isTaskSwitch, ActivityRecord source) {
        // Set newTask, taskSwitch, processRunning form first activity because those can change
        // after first activity started.
        if (mDeferringAddStartActivities.isEmpty()) {
            mInitProcessRunning = deferring.isProcessRunning();
            mInitNewTask = newTask;
            mInitTaskSwitch = isTaskSwitch;
        }
        mDeferringAddStartActivities.add(new DeferringStartingWindowRecord(
                deferring, prev, source));
    }

    private void showStartingWindowFromDeferringActivities(ActivityOptions topOptions) {
        // Attempt to add starting window from the top-most activity.
        for (int i = mDeferringAddStartActivities.size() - 1; i >= 0; --i) {
            final DeferringStartingWindowRecord next = mDeferringAddStartActivities.get(i);
            if (next.mDeferring.getTask() == null) {
                Slog.e(TAG, "No task exists: " + next.mDeferring.shortComponentName
                        + " parent: " + next.mDeferring.getParent());
                continue;
            }
            next.mDeferring.showStartingWindow(next.mPrev, mInitNewTask, mInitTaskSwitch,
                    mInitProcessRunning, true /* startActivity */, next.mSource, topOptions);
            // If one succeeds, it is done.
            if (next.mDeferring.mStartingData != null) {
                break;
            }
        }
        mDeferringAddStartActivities.clear();
    }

    /**
     * Begin deferring add starting window in one pass.
     * This is used to deferring add starting window while starting multiples activities because
     * system only need to provide a starting window to the top-visible activity.
     * Most call {@link #endDeferAddStartingWindow} when starting activities process finished.
     * @see #endDeferAddStartingWindow()
     */
    void beginDeferAddStartingWindow() {
        mDeferringAddStartingWindow = true;
    }

    /**
     * End deferring add starting window.
     */
    void endDeferAddStartingWindow(ActivityOptions topOptions) {
        mDeferringAddStartingWindow = false;
        showStartingWindowFromDeferringActivities(topOptions);
    }

    private StartingWindowInfo getStartingWindowInfo(Task task, ActivityRecord activity,
            int launchTheme, TaskSnapshot taskSnapshot) {
        final StartingWindowInfo info = task.getStartingWindowInfo(activity);
        if (launchTheme != 0) {
            info.splashScreenThemeResId = launchTheme;
        }
        info.taskSnapshot = taskSnapshot;
        info.appToken = activity.token;
        final Transition collecting = activity.mTransitionController.getCollectingTransition();
        if (collecting != null && !activity.mTransitionController.mIsWaitingForDisplayEnabled) {
            info.transitionToken = collecting.getToken();
        } else {
            Slog.w(TAG, "The starting window is created without transition.");
        }
        return info;
    }

    private boolean addStartingWindow(Task task, ActivityRecord activity, int launchTheme,
            TaskSnapshot taskSnapshot) {
        final Task rootTask = task.getRootTask();
        if (rootTask == null || activity.mStartingData == null) {
            return false;
        }
        if (!isStartingWindowViaTransitionPlayer()) {
            return mService.mAtmService.mTaskOrganizerController.addStartingWindow(() ->
                    getStartingWindowInfo(task, activity, launchTheme, taskSnapshot));
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return false;
        }
        final StartingWindowInfo info = getStartingWindowInfo(task, activity, launchTheme,
                taskSnapshot);
        try {
            transitionPlayer.addStartingWindow(info);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending addStartingWindow callback", e);
            return false;
        }
        return true;
    }

    private void removeStartingWindow(Task task, boolean prepareAnimation,
            ITaskOrganizer taskOrganizer, boolean hasImeSurface, boolean withTransition) {
        if (!isStartingWindowViaTransitionPlayer()) {
            mService.mAtmService.mTaskOrganizerController.removeStartingWindow(taskOrganizer,
                    () -> getStartingWindowRemovalInfo(task, prepareAnimation, hasImeSurface,
                            withTransition));
            return;
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return;
        }
        final StartingWindowRemovalInfo removalInfo =
                getStartingWindowRemovalInfo(task, prepareAnimation, hasImeSurface,
                        withTransition);
        try {
            transitionPlayer.removeStartingWindow(removalInfo);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending removeStartingWindow callback", e);
        }
    }

    private StartingWindowInfo getWindowlessStartingWindowInfo(Task task, ActivityRecord activity,
            SurfaceControl root, TaskSnapshot taskSnapshot, Configuration configuration,
            IWindowlessStartingSurfaceCallback callback) {
        final StartingWindowInfo info = task.getStartingWindowInfo(activity);
        info.taskInfo.configuration.setTo(configuration);
        info.taskInfo.taskDescription = activity.taskDescription;
        info.taskSnapshot = taskSnapshot;
        info.windowlessStartingSurfaceCallback = callback;
        info.rootSurface = root;
        final Transition collecting = activity.mTransitionController.getCollectingTransition();
        if (collecting != null) {
            info.transitionToken = collecting.getToken();
        }
        return info;
    }

    /**
     * Create a starting surface which attach on a given surface.
     * @param activity Target activity, this isn't necessary to be the top activity.
     * @param root The root surface which the created surface will attach on.
     * @param taskSnapshot Whether to draw snapshot.
     * @param callback Called when surface is drawn and attached to the root surface.
     * @return The taskId, this is a token and should be used to remove the surface, even if
     *         the task was removed from hierarchy.
     */
    int addWindowlessStartingSurface(Task task, ActivityRecord activity, SurfaceControl root,
            TaskSnapshot taskSnapshot, Configuration configuration,
            IWindowlessStartingSurfaceCallback callback) {
        if (!isStartingWindowViaTransitionPlayer()) {
            return mService.mAtmService.mTaskOrganizerController.addWindowlessStartingSurface(
                    task, () -> getWindowlessStartingWindowInfo(task, activity, root,
                            taskSnapshot, configuration, callback));
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return ActivityTaskManager.INVALID_TASK_ID;
        }
        final StartingWindowInfo info = getWindowlessStartingWindowInfo(task, activity, root,
                taskSnapshot, configuration, callback);
        try {
            transitionPlayer.addStartingWindow(info);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending addWindowlessStartingSurface callback", e);
            return ActivityTaskManager.INVALID_TASK_ID;
        }
        return task.mTaskId;
    }

    private StartingWindowRemovalInfo getWindowlessRemovalInfo(int taskId, boolean immediately,
            boolean deferRemove) {
        final StartingWindowRemovalInfo removalInfo = new StartingWindowRemovalInfo();
        removalInfo.taskId = taskId;
        removalInfo.windowlessSurface = true;
        // Immediate removal logic: if immediately is true, we might want to bypass animation.
        // But we pass it to removalInfo.
        removalInfo.playRevealAnimation = !immediately;
        // Defer remove mode for IME: if deferRemove is true, we defer it.
        if (deferRemove) {
            removalInfo.deferRemoveMode = StartingWindowRemovalInfo.DEFER_MODE_NORMAL;
        }
        return removalInfo;
    }

    void removeWindowlessStartingSurface(int taskId, boolean immediately, boolean deferRemove) {
        if (taskId == 0) {
            return;
        }
        if (!isStartingWindowViaTransitionPlayer()) {
            mService.mAtmService.mTaskOrganizerController.removeWindowlessStartingSurface(
                    () -> getWindowlessRemovalInfo(taskId, immediately, deferRemove));
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return;
        }
        final StartingWindowRemovalInfo removalInfo = getWindowlessRemovalInfo(taskId,
                immediately, deferRemove);
        try {
            transitionPlayer.removeStartingWindow(removalInfo);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending removeWindowlessStartingSurface callback", e);
        }
    }

    boolean copySplashScreenView(Task task, ITaskOrganizer taskOrganizer) {
        if (!isStartingWindowViaTransitionPlayer()) {
            return mService.mAtmService.mTaskOrganizerController.copySplashScreenView(task,
                    taskOrganizer);
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return false;
        }
        try {
            transitionPlayer.copySplashScreenView(task.mTaskId);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending copySplashScreenView callback", e);
            return false;
        }
        return true;
    }

    boolean isSupportWindowlessStartingSurface() {
        if (!isStartingWindowViaTransitionPlayer()) {
            return mService.mAtmService.mTaskOrganizerController
                    .isSupportWindowlessStartingSurface();
        }
        return mService.mAtmService.getTransitionController().getTransitionPlayer() != null;
    }

    /**
     * Notify the shell ({@link com.android.wm.shell.ShellTaskOrganizer} that the client has
     * removed the splash screen view.
     * @see com.android.wm.shell.ShellTaskOrganizer#onAppSplashScreenViewRemoved(int)
     * @see SplashScreenView#remove()
     */
    void onAppSplashScreenViewRemoved(Task task, ITaskOrganizer taskOrganizer) {
        if (!isStartingWindowViaTransitionPlayer()) {
            mService.mAtmService.mTaskOrganizerController.onAppSplashScreenViewRemoved(task,
                    taskOrganizer);
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return;
        }
        try {
            transitionPlayer.onAppSplashScreenViewRemoved(task.mTaskId);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending onAppSplashScreenViewRemoved callback", e);
        }
    }

    void onImeDrawnOnTask(Task task) {
        if (!isStartingWindowViaTransitionPlayer()) {
            mService.mAtmService.mTaskOrganizerController.reportImeDrawnOnTask(task);
        }
        final ITransitionPlayer transitionPlayer =
                mService.mAtmService.getTransitionController().getTransitionPlayer();
        if (transitionPlayer == null) {
            return;
        }
        try {
            transitionPlayer.onImeDrawnOnTask(task.mTaskId);
        } catch (RemoteException e) {
            Slog.e(TAG, "Exception sending onImeDrawnOnTask callback", e);
        }
    }

    StartingWindowRemovalInfo getStartingWindowRemovalInfo(Task task,
            boolean prepareAnimation, boolean hasImeSurface, boolean withTransition) {
        final Task rootTask = task.getRootTask();
        if (rootTask == null) {
            return null;
        }
        final StartingWindowRemovalInfo removalInfo = new StartingWindowRemovalInfo();
        removalInfo.taskId = task.mTaskId;
        removalInfo.playRevealAnimation = prepareAnimation
                && task.getDisplayContent() != null
                && task.getDisplayInfo().state == Display.STATE_ON;
        removalInfo.withTransition = withTransition;
        final boolean playShiftUpAnimation = !task.inMultiWindowMode();
        final ActivityRecord topActivity = task.topActivityContainsStartingWindow();
        if (topActivity != null) {
            final DisplayContent dc = topActivity.getDisplayContent();
            if (hasImeSurface) {
                if (topActivity.isVisibleRequested() && dc.getImeWindow() != null
                        && dc.isFixedRotationLaunchingApp(topActivity)) {
                    removalInfo.deferRemoveMode = StartingWindowRemovalInfo.DEFER_MODE_ROTATION;
                } else {
                    removalInfo.deferRemoveMode = StartingWindowRemovalInfo.DEFER_MODE_NORMAL;
                }
            }

            final WindowState mainWindow =
                    topActivity.findMainWindow(false/* includeStartingApp */);
            if (mainWindow == null || mainWindow.mRemoved) {
                removalInfo.playRevealAnimation = false;
            } else if (removalInfo.playRevealAnimation && playShiftUpAnimation) {
                removalInfo.roundedCornerRadius =
                        topActivity.mAppCompatController.getLetterboxPolicy()
                                .getRoundedCornersRadius(mainWindow);
                removalInfo.windowAnimationLeash = applyStartingWindowAnimation(mainWindow);
                removalInfo.mainFrame = new Rect(mainWindow.getFrame());
                removalInfo.mainFrame.offsetTo(mainWindow.mSurfacePosition.x,
                        mainWindow.mSurfacePosition.y);
            }
        }
        return removalInfo;
    }

    static TaskSnapshot getTaskSnapshotForStarting(@NonNull Task task) {
        TaskSnapshot snapshot;
        if (com.android.window.flags.Flags.preferHighResSnapshotStartingWindow()) {
            snapshot = task.mRootWindowContainer.mWindowManager.mTaskSnapshotController
                    .getSnapshot(task.mTaskId, TaskSnapshotManager.RESOLUTION_HIGH,
                            TaskSnapshot.REFERENCE_ADD_STARTING);
            if (snapshot == null) {
                snapshot = task.mRootWindowContainer.mWindowManager.mTaskSnapshotController
                        .getSnapshot(task.mTaskId, TaskSnapshotManager.RESOLUTION_LOW,
                                TaskSnapshot.REFERENCE_ADD_STARTING);
            }
        } else {
            snapshot = task.mRootWindowContainer.mWindowManager.mTaskSnapshotController
                    .getSnapshot(task.mTaskId, TaskSnapshotManager.RESOLUTION_ANY);
        }
        return snapshot;
    }

    static class StartingWindowAnimationAdaptor implements AnimationAdapter {

        @Override
        public boolean getShowWallpaper() {
            return false;
        }

        @Override
        public void startAnimation(SurfaceControl animationLeash, SurfaceControl.Transaction t,
                int type, @NonNull SurfaceAnimator.OnAnimationFinishedCallback finishCallback) {
        }

        @Override
        public void onAnimationCancelled(SurfaceControl animationLeash) {
        }

        @Override
        public long getDurationHint() {
            return 0;
        }

        @Override
        public long getStatusBarTransitionsStartTime() {
            return 0;
        }

        @Override
        public void dump(PrintWriter pw, String prefix) {
        }

        @Override
        public void dumpDebug(ProtoOutputStream proto) {
        }
    }

    static SurfaceControl applyStartingWindowAnimation(WindowState window) {
        final SurfaceControl.Transaction t = window.getPendingTransaction();
        final StartingWindowAnimationAdaptor adaptor = new StartingWindowAnimationAdaptor();
        window.startAnimation(t, adaptor, false, SurfaceAnimator.ANIMATION_TYPE_STARTING_REVEAL);
        final SurfaceControl leash = window.getAnimationLeash();
        if (leash == null) {
            Slog.e(TAG, "Cannot start starting window animation, the window " + window
                    + " was removed");
            return null;
        }
        t.setPosition(leash, window.mSurfacePosition.x, window.mSurfacePosition.y);
        t.apply();
        return leash;
    }

    final class StartingSurface {
        final Task mTask;
        // The task organizer which hold the client side reference of this surface.
        final ITaskOrganizer mTaskOrganizer;

        StartingSurface(Task task, ITaskOrganizer taskOrganizer) {
            mTask = task;
            mTaskOrganizer = taskOrganizer;
        }

        /**
         * Removes the starting window surface. Do not hold the window manager lock when calling
         * this method!
         *
         * @param animate Whether need to play the default exit animation for starting window.
         * @param hasImeSurface Whether the starting window has IME surface.
         * @param withTransition Whether this starting window was added while a corresponding
         *                       transition was present.
         */
        public void remove(boolean animate, boolean hasImeSurface, boolean withTransition) {
            synchronized (mService.mGlobalLock) {
                StartingSurfaceController.this.removeStartingWindow(mTask, animate,
                        mTaskOrganizer, hasImeSurface, withTransition);
            }
        }
    }
}
