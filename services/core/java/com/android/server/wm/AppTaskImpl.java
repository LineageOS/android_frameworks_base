/*
 * Copyright (C) 2017 The Android Open Source Project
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

import static android.Manifest.permission.REPOSITION_SELF_WINDOWS;
import static android.Manifest.permission.USE_PINNED_WINDOWING_LAYER;
import static android.app.ActivityManager.AppTask.WINDOWING_LAYER_NORMAL_APP;
import static android.app.ActivityManager.AppTask.WINDOWING_LAYER_PINNED;
import static android.app.AppOpsManager.MODE_ALLOWED;
import static android.app.TaskInfo.SELF_MOVABLE_ALLOWED;
import static android.app.TaskInfo.SELF_MOVABLE_DEFAULT;
import static android.app.TaskMoveRequestHandler.REMOTE_CALLBACK_BOUNDS_KEY;
import static android.app.TaskMoveRequestHandler.REMOTE_CALLBACK_DISPLAY_ID_KEY;
import static android.app.TaskMoveRequestHandler.REMOTE_CALLBACK_RESULT_KEY;
import static android.app.TaskMoveRequestHandler.RESULT_APPROVED;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_BAD_BOUNDS;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_BAD_STATE;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_BAL_POLICY_VIOLATION;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_IMMOVABLE_TASK;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_NONEXISTENT_DISPLAY;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_NO_PERMISSIONS;
import static android.app.TaskMoveRequestHandler.RESULT_FAILED_UNABLE_TO_PLACE_TASK;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManager.TRANSIT_CHANGE;

import static com.android.server.wm.ActivityTaskManagerDebugConfig.DEBUG_ACTIVITY_STARTS;
import static com.android.server.wm.ActivityTaskManagerService.checkPermission;
import static com.android.server.wm.ActivityTaskSupervisor.REMOVE_FROM_RECENTS;
import static com.android.server.wm.BackgroundActivityStartController.BalVerdict;
import static com.android.server.wm.RootWindowContainer.MATCH_ATTACHED_TASK_OR_RECENT_TASKS;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManager.AppTask.WindowingLayer;
import android.app.AppOpsManager;
import android.app.IAppTask;
import android.app.IApplicationThread;
import android.app.TaskMoveRequestHandler;
import android.app.TaskWindowingLayerRequestHandler;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IRemoteCallback;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.util.Slog;
import android.view.SurfaceControl;
import android.window.IWindowingLayerChangeCallback;
import android.window.TransitionRequestInfo.WindowingLayerChange;
import android.window.WindowContainerTransaction;

import com.android.internal.annotations.VisibleForTesting;
import com.android.window.flags.Flags;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * An implementation of IAppTask, that allows an app to manage its own tasks via
 * {@link android.app.ActivityManager.AppTask}.  We keep track of the callingUid to ensure that
 * only the process that calls getAppTasks() can call the AppTask methods.
 */
class AppTaskImpl extends IAppTask.Stub {
    private static final String TAG = "AppTaskImpl";
    private static final String TRACE_WINDOWING_LAYER_NAME = "AppTaskImpl#requestWindowingLayer";
    /** Used to detect potential SysUI crash to reject the unhandled request. */
    @VisibleForTesting
    static final int WINDOWING_LAYER_CALLBACK_INVOKE_TIMEOUT_MS = 1000;
    private final ActivityTaskManagerService mService;

    private final int mTaskId;
    private final int mCallingUid;
    private final Handler mHandler;

    public AppTaskImpl(ActivityTaskManagerService service, int taskId, int callingUid) {
        this(service, taskId, callingUid, new Handler(Looper.getMainLooper()));
    }

    @VisibleForTesting
    AppTaskImpl(ActivityTaskManagerService service, int taskId, int callingUid, Handler handler) {
        mService = service;
        mTaskId = taskId;
        mCallingUid = callingUid;
        mHandler = handler;
    }

    private void checkCallerOrSystemOrRoot() {
        if (mCallingUid != Binder.getCallingUid() && Process.SYSTEM_UID != Binder.getCallingUid()
                && Process.ROOT_UID != Binder.getCallingUid()) {
            throw new SecurityException("Caller " + mCallingUid
                    + " does not match caller of getAppTasks(): " + Binder.getCallingUid());
        }
    }

    @Override
    public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        try {
            return super.onTransact(code, data, reply, flags);
        } catch (RuntimeException e) {
            throw ActivityTaskManagerService.logAndRethrowRuntimeExceptionOnTransact(TAG, e);
        }
    }

    @Override
    public void finishAndRemoveTask() {
        checkCallerOrSystemOrRoot();

        synchronized (mService.mGlobalLock) {
            int origCallingUid = Binder.getCallingUid();
            int origCallingPid = Binder.getCallingPid();
            final long callingIdentity = Binder.clearCallingIdentity();
            try {
                // We remove the task from recents to preserve backwards
                if (!mService.mTaskSupervisor.removeTaskById(mTaskId, false,
                        REMOVE_FROM_RECENTS, "finish-and-remove-task", origCallingUid,
                        origCallingPid)) {
                    throw new IllegalArgumentException("Unable to find task ID " + mTaskId);
                }
            } finally {
                Binder.restoreCallingIdentity(callingIdentity);
            }
        }
    }

    @Override
    public ActivityManager.RecentTaskInfo getTaskInfo() {
        checkCallerOrSystemOrRoot();

        synchronized (mService.mGlobalLock) {
            final int callingPid = Binder.getCallingPid();
            final int callingUid = Binder.getCallingUid();
            final long origId = Binder.clearCallingIdentity();
            try {
                Task task = mService.mRootWindowContainer.anyTaskForId(mTaskId,
                        MATCH_ATTACHED_TASK_OR_RECENT_TASKS);
                if (task == null) {
                    Slog.w(TAG, "Unable to find task ID " + mTaskId);
                    return null;
                }
                final boolean getTasksAllowed = mService.isGetTasksAllowed(
                        "getTaskInfo", callingPid, callingUid);
                return mService.getRecentTasks().createRecentTaskInfo(task,
                        false /* stripExtras */, getTasksAllowed);
            } finally {
                Binder.restoreCallingIdentity(origId);
            }
        }
    }

    @Override
    public void moveToFront(IApplicationThread appThread, String callingPackage) {
        checkCallerOrSystemOrRoot();
        // Will bring task to front if it already has a root activity.
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();
        mService.assertPackageMatchesCallingUid(callingPackage);
        final long origId = Binder.clearCallingIdentity();
        try {
            synchronized (mService.mGlobalLock) {
                WindowProcessController callerApp = null;
                if (appThread != null) {
                    callerApp = mService.getProcessController(appThread);
                }
                final BackgroundActivityStartController balController =
                        mService.mTaskSupervisor.getBackgroundActivityLaunchController();
                BalVerdict balVerdict = balController.checkBackgroundActivityStart(
                        callingUid,
                        callingPid,
                        callingPackage,
                        -1,
                        -1,
                        callerApp,
                        null,
                        false,
                        null,
                        null,
                        null);
                if (balVerdict.blocks() && !mService.isBackgroundActivityStartsEnabled()) {
                    Slog.w(TAG, "moveTaskToFront blocked: : " + balVerdict);
                    return;
                }
                if (DEBUG_ACTIVITY_STARTS) {
                    Slog.d(TAG, "moveTaskToFront allowed: " + balVerdict);
                }
            }
            mService.mTaskSupervisor.startActivityFromRecents(callingPid, callingUid, mTaskId,
                    null /* options */);
        } finally {
            Binder.restoreCallingIdentity(origId);
        }
    }

    /**
     * This method uses different Shell Transitions machinery than
     * {@link ActivityTaskManagerService#resizeTask}. We want to give the Shell some freedom to
     * adjust the target bounds as the WM Core may not know about some limitations of how the tasks
     * are presented by the WM Shell.
     */
    @Override
    public void moveTaskTo(
            int displayId,
            Rect bounds,
            IRemoteCallback callback,
            String callingPackage) {
        checkCallerOrSystemOrRoot();
        mService.assertPackageMatchesCallingUid(callingPackage);
        final int origCallingPid = Binder.getCallingPid();
        final int origCallingUid = Binder.getCallingUid();
        final long origId = Binder.clearCallingIdentity();
        try {
            if (checkPermission(REPOSITION_SELF_WINDOWS, origCallingPid, origCallingUid)
                    != PERMISSION_GRANTED) {
                reportTaskMoveRequestResult(
                        RESULT_FAILED_NO_PERMISSIONS, INVALID_DISPLAY, null /* bounds */, callback);
                return;
            }
            synchronized (mService.mGlobalLock) {
                final Task task = mService.mRootWindowContainer.anyTaskForId(mTaskId);
                if (task == null) {
                    reportTaskMoveRequestResult(
                            RESULT_FAILED_BAD_STATE, INVALID_DISPLAY, null /* bounds */, callback);
                    return;
                }

                if (displayId == INVALID_DISPLAY) {
                    displayId = task.getDisplayId();
                }

                final int result = validateTaskMoveRequest(displayId, bounds, task,
                        origCallingPid, origCallingUid, callingPackage);
                if (result != RESULT_APPROVED) {
                    reportTaskMoveRequestResult(
                            result, INVALID_DISPLAY, null /* bounds */, callback);
                    return;
                }

                final TransitionController controller = mService.getTransitionController();
                final Transition transition = new Transition(
                        TRANSIT_CHANGE, 0, controller, mService.mWindowManager.mSyncEngine);
                transition.setRequestedLocation(displayId, bounds);
                transition.addTransactionPresentedListener(() ->
                        reportTaskMoveRequestResult(
                                result, task.getDisplayId(), task.getBounds(), callback));
                controller.startCollectOrQueue(transition,
                        (deferred) -> {
                            if (deferred) {
                                int lateResult = validateTaskMoveRequest(
                                        transition.getRequestedLocation().getDisplayId(),
                                        transition.getRequestedLocation().getBounds(),
                                        task,
                                        origCallingPid,
                                        origCallingUid,
                                        callingPackage);
                                if (lateResult != RESULT_APPROVED) {
                                    reportTaskMoveRequestResult(
                                            lateResult,
                                            INVALID_DISPLAY,
                                            null /* bounds */,
                                            callback);
                                    transition.abort();
                                    return;
                                }
                            }
                            controller.requestStartTransition(transition, task, null, null);
                            transition.setReady(task, true);
                        });
            }
        } finally {
            Binder.restoreCallingIdentity(origId);
        }
    }

    /**
     * Reports execution result of a {@link #moveTaskTo} request using the callback provided.
     *
     * @param result    The result code.
     * @param displayId The final display ID of the moved task after request execution.
     * @param bounds    The final bounds on host display of the moved task after request execution.
     * @param callback  The callback to notify about request result.
     */
    private void reportTaskMoveRequestResult(
            int result, int displayId, Rect bounds, IRemoteCallback callback) {
        if (callback == null) {
            return;
        }
        final Bundle res = new Bundle();
        res.putInt(REMOTE_CALLBACK_RESULT_KEY, result);
        if (result == RESULT_APPROVED) {
            res.putInt(REMOTE_CALLBACK_DISPLAY_ID_KEY, displayId);
            res.putParcelable(REMOTE_CALLBACK_BOUNDS_KEY, bounds);
        }

        try {
            callback.sendResult(res);
        } catch (RemoteException e) {
            // Client throwed an exception back to the server, ignoring it.
        }
    }

    @TaskMoveRequestHandler.RequestResult
    private int validateTaskMoveRequest(
            int displayId,
            Rect bounds,
            @NonNull Task task,
            int origCallingPid,
            int origCallingUid,
            String callingPackage) {
        final DisplayContent targetDisplay =
                mService.mRootWindowContainer.getDisplayContent(displayId);
        if (targetDisplay == null) {
            return RESULT_FAILED_NONEXISTENT_DISPLAY;
        }

        if (!mService.mDisplayLaunchPermissionChecker.canPlaceEntityOnDisplay(
                displayId, origCallingPid, origCallingUid, origCallingUid, task)) {
            return RESULT_FAILED_UNABLE_TO_PLACE_TASK;
        }

        final Rect maximalBounds = targetDisplay.getBounds();
        if (!maximalBounds.contains(bounds)) {
            return RESULT_FAILED_BAD_BOUNDS;
        }

        final float minimalWindowSizeDp = (float) targetDisplay.mMinSizeOfResizeableTaskDp;
        final float targetDisplayDensity = targetDisplay.getDisplayMetrics().density;
        if (bounds.width() < Math.ceil(minimalWindowSizeDp * targetDisplayDensity)
                || bounds.height() < Math.ceil(minimalWindowSizeDp * targetDisplayDensity)) {
            return RESULT_FAILED_BAD_BOUNDS;
        }

        final int taskMovableState = task.getSelfMovable();
        final boolean isTaskMovable = (taskMovableState == SELF_MOVABLE_ALLOWED
                || (taskMovableState == SELF_MOVABLE_DEFAULT
                && task.getWindowingMode() == WINDOWING_MODE_FREEFORM));
        if (!isTaskMovable) {
            return RESULT_FAILED_IMMOVABLE_TASK;
        }

        final WindowProcessController callerApp =
                mService.getProcessController(origCallingPid, origCallingUid);
        final BackgroundActivityStartController balController =
                mService.mTaskSupervisor.getBackgroundActivityLaunchController();
        final BalVerdict balVerdict = balController.checkBackgroundActivityStart(
                origCallingUid,
                origCallingPid,
                callingPackage,
                -1,
                -1,
                callerApp,
                null,
                false,
                null,
                null,
                null);

        if (balVerdict.blocks() && !mService.isBackgroundActivityStartsEnabled()) {
            return RESULT_FAILED_BAL_POLICY_VIOLATION;
        }

        return RESULT_APPROVED;
    }

    @Override
    public int startActivity(IBinder whoThread, String callingPackage, String callingFeatureId,
            Intent intent, String resolvedType, Bundle bOptions) {
        checkCallerOrSystemOrRoot();
        mService.assertPackageMatchesCallingUid(callingPackage);
        mService.mAmInternal.addCreatorToken(intent, callingPackage);

        int callingUser = UserHandle.getCallingUserId();
        Task task;
        IApplicationThread appThread;
        synchronized (mService.mGlobalLock) {
            task = mService.mRootWindowContainer.anyTaskForId(mTaskId,
                    MATCH_ATTACHED_TASK_OR_RECENT_TASKS);
            if (task == null) {
                throw new IllegalArgumentException("Unable to find task ID " + mTaskId);
            }
            appThread = IApplicationThread.Stub.asInterface(whoThread);
            if (appThread == null) {
                throw new IllegalArgumentException("Bad app thread " + appThread);
            }
        }
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();
        return mService.getActivityStartController().obtainStarter(intent, "AppTaskImpl")
                .setCaller(appThread)
                .setCallingPackage(callingPackage)
                .setCallingFeatureId(callingFeatureId)
                .setResolvedType(resolvedType)
                .setActivityOptions(bOptions, callingPid, callingUid)
                .setUserId(callingUser)
                .setInTask(task)
                .execute();
    }

    @Override
    public void setExcludeFromRecents(boolean exclude) {
        checkCallerOrSystemOrRoot();

        synchronized (mService.mGlobalLock) {
            final long origId = Binder.clearCallingIdentity();
            try {
                Task task = mService.mRootWindowContainer.anyTaskForId(mTaskId,
                        MATCH_ATTACHED_TASK_OR_RECENT_TASKS);
                if (task == null) {
                    throw new IllegalArgumentException("Unable to find task ID " + mTaskId);
                }
                Intent intent = task.getBaseIntent();
                if (exclude) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                } else {
                    intent.setFlags(intent.getFlags()
                            & ~Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                }
            } finally {
                Binder.restoreCallingIdentity(origId);
            }
        }
    }

    @Override
    public void requestWindowingLayer(@WindowingLayer int layer, IRemoteCallback callback) {
        checkCallerOrSystemOrRoot();
        Objects.requireNonNull(callback, "The callback provided is null.");
        if (!Flags.enableInteractivePictureInPicture()) {
            Slog.d(TAG, "Requesting windowing layer not enabled.");
            sendWindowingLayerResult(TaskWindowingLayerRequestHandler.RESULT_FAILED_BAD_STATE,
                    callback);
            return;
        }

        final int origCallingPid = Binder.getCallingPid();
        final int origCallingUid = Binder.getCallingUid();
        final long origId = Binder.clearCallingIdentity();
        try {
            synchronized (mService.mGlobalLock) {
                final Task task = mService.mRootWindowContainer.anyTaskForId(mTaskId);
                if (task == null) {
                    Slog.w(TAG, "Did not find any task to request windowing layer.");
                    sendWindowingLayerResult(
                            TaskWindowingLayerRequestHandler.RESULT_FAILED_BAD_STATE, callback);
                    return;
                }
                final String packageName = task.getBasePackageName();
                if (!isWindowingLayerRequestAllowed(layer, origCallingPid,
                        origCallingUid, packageName)) {
                    sendWindowingLayerResult(
                            TaskWindowingLayerRequestHandler.RESULT_FAILED_INSUFFICIENT_PERMISSIONS,
                            callback);
                    return;
                }
                if (layer != WINDOWING_LAYER_NORMAL_APP && !task.isFocused()) {
                    Slog.w(TAG, "Task is not focused, therefore the pinned windowing layer request "
                            + "is rejected.");
                    sendWindowingLayerResult(
                            TaskWindowingLayerRequestHandler.RESULT_FAILED_BAD_STATE,
                            callback);
                    return;
                }

                final TransitionController controller = mService.getTransitionController();

                // If the task is already part of an open transition collection (e.g. app launch),
                // instead of creating a new transition, we pause the active collection, query Shell
                // to pre-calculate the custom layout WCT, and merge those changes directly into the
                // ongoing collecting transition.
                final Transition collecting = getCollectingOpenTransition(controller, task);
                if (collecting != null) {
                    if (controller.isFlushing()) {
                        Slog.e(TAG, "Cannot request windowing layer change: transition "
                                + "controller is flushing");
                        sendWindowingLayerResult(
                                TaskWindowingLayerRequestHandler.RESULT_FAILED_BAD_STATE,
                                callback);
                        collecting.abort();
                        return;
                    }
                    final Transition.ReadyCondition requestProcessed =
                            new Transition.ReadyCondition("PinnedLayerRequestProcessed");
                    collecting.mReadyTracker.add(requestProcessed);

                    try {
                        controller.getTransitionPlayer().requestWindowingLayerChange(
                                collecting.getToken(),
                                task.getTaskInfo(),
                                createWindowingLayerChange(collecting, task, layer, callback),
                                new IWindowingLayerChangeCallback.Stub() {
                                    @Override
                                    public void onResult(WindowContainerTransaction wct) {
                                        if (wct != null) {
                                            mService.mWindowOrganizerController
                                                    .applyTransaction(wct);
                                        }
                                        requestProcessed.meet();
                                    }
                                });
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Error requesting windowing layer change from Shell", e);
                        requestProcessed.meet();
                    }
                    return;
                }

                final Transition transition = new Transition(TRANSIT_CHANGE, 0, controller,
                        mService.mWindowManager.mSyncEngine);

                controller.startCollectOrQueue(
                        transition,
                        (deferred) -> {
                            if (deferred) {
                                if (!isWindowingLayerRequestAllowed(
                                        layer, origCallingPid, origCallingUid, packageName)) {
                                    sendWindowingLayerResult(
                                            TaskWindowingLayerRequestHandler
                                                    .RESULT_FAILED_INSUFFICIENT_PERMISSIONS,
                                            callback);
                                    transition.abort();
                                    return;
                                }
                            }

                            controller.requestStartWindowingLayerTransition(
                                    transition,
                                    task,
                                    createWindowingLayerChange(transition, task, layer, callback));
                            transition.setReady(task, true);
                        });
            }
        } finally {
            Binder.restoreCallingIdentity(origId);
        }
    }

    private boolean isWindowingLayerRequestAllowed(@WindowingLayer int layer,
            int pid, int uid, String packageName) {
        if (layer == WINDOWING_LAYER_PINNED) {
            final AppOpsManager appOpsManager = mService.getAppOpsManager();
            return checkPermission(USE_PINNED_WINDOWING_LAYER, pid, uid) == PERMISSION_GRANTED
                    && appOpsManager.checkOpNoThrow(AppOpsManager.OP_PICTURE_IN_PICTURE, uid,
                    packageName) == MODE_ALLOWED;
        }
        if (layer == WINDOWING_LAYER_NORMAL_APP) {
            return true; // no permissions required
        }
        return false;
    }

    private void sendWindowingLayerResult(@TaskWindowingLayerRequestHandler.Result int result,
            IRemoteCallback callback) {
        final Bundle bundle = new Bundle();
        bundle.putInt(TaskWindowingLayerRequestHandler.REMOTE_CALLBACK_RESULT_KEY, result);
        try {
            callback.sendResult(bundle);
        } catch (RemoteException e) {
            // Client thrown an exception back to the server, ignoring it.
        }
    }

    /** Verifies the callback was invoked by sysUI in time and rejects the request if wasn't */
    private void rejectRequestIfNotHandledAfterTimeout(ObservedRemoteCallback callback) {
        mHandler.postDelayed(() -> {
            final Bundle bundle = new Bundle();
            bundle.putInt(TaskWindowingLayerRequestHandler.REMOTE_CALLBACK_RESULT_KEY,
                    TaskWindowingLayerRequestHandler.RESULT_FAILED_BAD_STATE);
            try {
                callback.sendFallbackResult(bundle,
                        () -> Slog.w(TAG, "WindowingLayerChange not handled properly, "
                                + "rejecting."));
            } catch (RemoteException e) {
                // Client thrown an exception back to the server, ignoring it.
            }
        }, WINDOWING_LAYER_CALLBACK_INVOKE_TIMEOUT_MS);
    }

    /**
     * Consumes the asynchronous result of a windowing layer request to update the trusted overlay
     * state of the target task's surface. Only pinned layer allows the trusted overlay. If pinned
     * windowing layer request is rejected or any other layer is approved the trusted overlay is
     * unset.
     */
    private final class UpdateTrustedOverlayOnLayerResult implements Consumer<Bundle> {

        private final Task mTask;
        @WindowingLayer
        private final int mWindowingLayerRequested;

        private UpdateTrustedOverlayOnLayerResult(Task task, int windowingLayerRequested) {
            this.mTask = task;
            this.mWindowingLayerRequested = windowingLayerRequested;
        }

        @Override
        public void accept(Bundle result) {
            if (!Flags.enablePinnedWindowTrustedOverlay()) {
                return;
            }

            final boolean isApproved = result != null
                    && result.getInt(TaskWindowingLayerRequestHandler.REMOTE_CALLBACK_RESULT_KEY)
                    == TaskWindowingLayerRequestHandler.RESULT_APPROVED;
            final boolean shouldHaveTrustedOverlayIfApproved =
                    mWindowingLayerRequested == WINDOWING_LAYER_PINNED;
            final boolean isTrustedOverlay = isApproved && shouldHaveTrustedOverlayIfApproved;
            synchronized (mService.mGlobalLock) {
                final SurfaceControl sc = mTask.getSurfaceControl();
                if (sc != null && sc.isValid()) {
                    mService.mWindowManager.mTransactionFactory.get()
                            .setTrustedOverlay(sc, isTrustedOverlay)
                            .apply();
                }
            }
        }
    }

    private WindowingLayerChange createWindowingLayerChange(
            Transition transition, Task task, @WindowingLayer int layer, IRemoteCallback callback) {
        final ObservedRemoteCallback observedCallback =
                new ObservedRemoteCallback(
                        callback, new UpdateTrustedOverlayOnLayerResult(task, layer));

        final int cookieTraceId = transition.getSyncId();
        transition.addTransitionEndedListener(
                () -> {
                    if (layer != WINDOWING_LAYER_NORMAL_APP) {
                        rejectRequestIfNotHandledAfterTimeout(observedCallback);
                    } else {
                        sendWindowingLayerResult(
                                TaskWindowingLayerRequestHandler.RESULT_APPROVED, observedCallback);
                    }
                    Trace.endAsyncSection(TRACE_WINDOWING_LAYER_NAME, cookieTraceId);
                });
        Trace.beginAsyncSection(TRACE_WINDOWING_LAYER_NAME, cookieTraceId);

        final ObservedRemoteCallback propagatedCallback =
                layer == WINDOWING_LAYER_NORMAL_APP ? null : observedCallback;
        return new WindowingLayerChange(layer, propagatedCallback);
    }

    @Nullable
    private Transition getCollectingOpenTransition(TransitionController controller, Task task) {
        final Transition collecting = controller.getCollectingTransition();
        if (collecting == null) {
            return null;
        }
        // Check if the task is going from invisible to visible.
        final Transition.ChangeInfo change = collecting.mChanges.get(task);
        if (change != null && !change.mVisible) {
            return collecting;
        }
        return null;
    }
}
