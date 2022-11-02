/*
 * Copyright (C) 2011 The Android Open Source Project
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

import static android.Manifest.permission.ALWAYS_UPDATE_WALLPAPER;
import static android.Manifest.permission.HIDE_NON_SYSTEM_OVERLAY_WINDOWS;
import static android.Manifest.permission.HIDE_OVERLAY_WINDOWS;
import static android.Manifest.permission.INTERNAL_SYSTEM_WINDOW;
import static android.Manifest.permission.SET_UNRESTRICTED_GESTURE_EXCLUSION;
import static android.Manifest.permission.SET_UNRESTRICTED_KEEP_CLEAR_AREAS;
import static android.Manifest.permission.START_TASKS_FROM_RECENTS;
import static android.Manifest.permission.STATUS_BAR_SERVICE;
import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.content.ClipDescription.EXTRA_ACTIVITY_OPTIONS;
import static android.content.ClipDescription.MIMETYPE_APPLICATION_ACTIVITY;
import static android.content.ClipDescription.MIMETYPE_APPLICATION_SHORTCUT;
import static android.content.ClipDescription.MIMETYPE_APPLICATION_TASK;
import static android.content.Intent.EXTRA_PACKAGE_NAME;
import static android.content.Intent.EXTRA_SHORTCUT_ID;
import static android.content.Intent.EXTRA_TASK_ID;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
import static android.view.WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG;
import static android.view.WindowManager.LayoutParams.isSystemAlertWindowType;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_IME;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.PendingIntent;
import android.content.AttributionSource;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ShortcutServiceInternal;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;
import android.view.AddWindowResult;
import android.view.IWindow;
import android.view.IWindowId;
import android.view.IWindowSession;
import android.view.IWindowSessionCallback;
import android.view.InputChannel;
import android.view.SurfaceControl;
import android.view.View;
import android.view.View.FocusDirection;
import android.view.WindowInputChannelParams;
import android.view.WindowInsets;
import android.view.WindowInsets.Type.InsetsType;
import android.view.WindowManager;
import android.view.WindowRelayoutResult;
import android.view.inputmethod.ImeTracker;
import android.window.InputTransferToken;
import android.window.OnBackInvokedCallbackInfo;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.logging.MetricsLoggerWrapper;
import com.android.internal.protolog.ProtoLog;
import com.android.server.LocalServices;
import com.android.server.wm.WindowManagerService.H;
import com.android.window.flags.Flags;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * This class represents an active client session.  There is generally one
 * Session object per process that is interacting with the window manager.
 */
class Session extends IWindowSession.Stub implements IBinder.DeathRecipient {
    final WindowManagerService mService;
    final IWindowSessionCallback mCallback;
    final int mUid;
    final int mPid;
    @NonNull
    final WindowProcessController mProcess;
    private final String mStringName;
    private final ArrayList<WindowState> mAddedWindows = new ArrayList<>();
    private final ArrayList<IBinder> mGestureMonitorInputTokens = new ArrayList<>();

    /** Set of visible alert/app-overlay windows connected to this session. */
    private final ArraySet<WindowState> mAlertWindows = new ArraySet<>();
    private final DragDropController mDragDropController;
    final boolean mCanAddInternalSystemWindow;
    boolean mCanForceShowingInsets;
    private final boolean mCanStartTasksFromRecents;

    private boolean mCanCreateSystemApplicationOverlay;
    final boolean mCanHideNonSystemOverlayWindows;
    final boolean mCanSetUnrestrictedGestureExclusion;
    final boolean mCanAlwaysUpdateWallpaper;
    private AlertWindowNotification mAlertWindowNotification;
    private boolean mShowingAlertWindowNotificationAllowed;
    private boolean mClientDead = false;
    private float mLastReportedAnimatorScale;
    protected String mPackageName;
    private String mRelayoutTag;
    final boolean mSetsUnrestrictedKeepClearAreas;
    private final ArrayMap<IBinder, ISharedAnimationProvider> mSharedAnimationProviders =
            new ArrayMap<>();

    public Session(WindowManagerService service, IWindowSessionCallback callback) {
        this(service, callback, Binder.getCallingPid(), Binder.getCallingUid());
    }

    @VisibleForTesting
    Session(WindowManagerService service, IWindowSessionCallback callback,
            int callingPid, int callingUid) {
        mService = service;
        mCallback = callback;
        mPid = callingPid;
        mUid = callingUid;
        synchronized (service.mGlobalLock) {
            mLastReportedAnimatorScale = service.getCurrentAnimatorScale();
            mProcess = service.mAtmService.mProcessMap.getProcess(mPid);
        }
        if (mProcess == null) {
            throw new IllegalStateException("Unknown pid=" + mPid + " uid=" + mUid);
        }
        mCanAddInternalSystemWindow = service.mContext.checkCallingOrSelfPermission(
                INTERNAL_SYSTEM_WINDOW) == PERMISSION_GRANTED;
        mCanForceShowingInsets = service.mAtmService.isCallerRecents(mUid)
                || service.mContext.checkCallingOrSelfPermission(STATUS_BAR_SERVICE)
                == PERMISSION_GRANTED;
        mCanHideNonSystemOverlayWindows = service.mContext.checkCallingOrSelfPermission(
                HIDE_NON_SYSTEM_OVERLAY_WINDOWS) == PERMISSION_GRANTED
                || service.mContext.checkCallingOrSelfPermission(HIDE_OVERLAY_WINDOWS)
                == PERMISSION_GRANTED;
        updateCanCreateSystemApplicationOverlay(service.mPermissionManager);
        mCanStartTasksFromRecents = service.mContext.checkCallingOrSelfPermission(
                START_TASKS_FROM_RECENTS) == PERMISSION_GRANTED;
        mSetsUnrestrictedKeepClearAreas =
                service.mContext.checkCallingOrSelfPermission(SET_UNRESTRICTED_KEEP_CLEAR_AREAS)
                        == PERMISSION_GRANTED;
        mCanSetUnrestrictedGestureExclusion =
                service.mContext.checkCallingOrSelfPermission(SET_UNRESTRICTED_GESTURE_EXCLUSION)
                        == PERMISSION_GRANTED;
        mCanAlwaysUpdateWallpaper = Flags.alwaysUpdateWallpaperPermission()
                && service.mContext.checkCallingOrSelfPermission(ALWAYS_UPDATE_WALLPAPER)
                        == PERMISSION_GRANTED;
        mShowingAlertWindowNotificationAllowed = mService.mShowAlertWindowNotifications;
        mDragDropController = mService.mDragDropController;
        StringBuilder sb = new StringBuilder();
        sb.append("Session{");
        sb.append(Integer.toHexString(System.identityHashCode(this)));
        sb.append(" ");
        sb.append(mPid);
        if (mUid < Process.FIRST_APPLICATION_UID) {
            sb.append(":");
            sb.append(mUid);
        } else {
            sb.append(":u");
            sb.append(UserHandle.getUserId(mUid));
            sb.append('a');
            sb.append(UserHandle.getAppId(mUid));
        }
        sb.append("}");
        mStringName = sb.toString();

        try {
            mCallback.asBinder().linkToDeath(this, 0);
        } catch (RemoteException e) {
            mClientDead = true;
        }
    }

    boolean canCreateSystemApplicationOverlay(@NonNull WindowState windowState) {
        if (mCanCreateSystemApplicationOverlay) {
            return true;
        }
        if (windowState.isOnVirtualDisplay()) {
            return windowState.getDisplayContent().getDisplayInfo().ownerUid == mUid;
        }
        return false;
    }

    void updateCanCreateSystemApplicationOverlay(PermissionManager permissionManager) {
        mCanCreateSystemApplicationOverlay = permissionManager.checkPermissionForPreflight(
                Manifest.permission.SYSTEM_APPLICATION_OVERLAY,
                new AttributionSource(mUid, mPackageName, null))
                == PermissionManager.PERMISSION_GRANTED;

        for (int i = 0; i < mAddedWindows.size(); i++) {
            mAddedWindows.get(i).updateTrustedOverlay();
        }
    }

    @Override
    public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        try {
            return super.onTransact(code, data, reply, flags);
        } catch (RuntimeException e) {
            // Log all 'real' exceptions thrown to the caller
            if (!(e instanceof SecurityException || e instanceof IllegalArgumentException)) {
                Slog.wtf(TAG_WM, "Window Session Crash", e);
            }
            throw e;
        }
    }

    boolean isClientDead() {
        return mClientDead;
    }

    @Override
    public void binderDied() {
        synchronized (mService.mGlobalLock) {
            mCallback.asBinder().unlinkToDeath(this, 0);
            mClientDead = true;
            try {
                for (int i = mAddedWindows.size() - 1; i >= 0; i--) {
                    final WindowState w = mAddedWindows.get(i);
                    Slog.i(TAG_WM, "WIN DEATH: " + w);
                    if (w.mActivityRecord != null && w.mActivityRecord.findMainWindow() == w) {
                        mService.mSnapshotController.onAppDied(w.mActivityRecord);
                    }
                    w.removeIfPossible();
                }
                for (int i = mGestureMonitorInputTokens.size() - 1; i >= 0; i--) {
                    mService.removeGestureMonitorInputChannel(mGestureMonitorInputTokens.get(i));
                }
                mGestureMonitorInputTokens.clear();
                for (int i = mSharedAnimationProviders.size() - 1; i >= 0; i--) {
                    removeSharedAnimationProvider(mSharedAnimationProviders.valueAt(i));
                }
            } finally {
                killSessionLocked();
            }
        }
    }

    @Override
    public AddWindowResult addToDisplay(IWindow window, WindowManager.LayoutParams attrs,
            int viewVisibility, int displayId, @InsetsType int requestedVisibleTypes) {
        return mService.addWindow(this, window, attrs, viewVisibility, displayId,
                UserHandle.getUserId(mUid), requestedVisibleTypes);
    }

    @Override
    public AddWindowResult addToDisplayAsUser(IWindow window, WindowManager.LayoutParams attrs,
            int viewVisibility, int displayId, int userId, @InsetsType int requestedVisibleTypes) {
        return mService.addWindow(this, window, attrs, viewVisibility, displayId, userId,
                requestedVisibleTypes);
    }

    @Override
    public void remove(IBinder clientToken) {
        mService.removeClientToken(this, clientToken);
    }

    @Override
    public boolean cancelDraw(IWindow window, int seqId) {
        return mService.cancelDraw(this, window, seqId);
    }

    @Override
    public int relayout(@NonNull IWindow window, @Nullable WindowManager.LayoutParams attrs,
            int requestedWidth, int requestedHeight, int viewFlags, int flags, int seq,
            int syncSeqId, @Nullable SurfaceControl surface,
            @Nullable WindowRelayoutResult outRelayoutResult) {
        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, mRelayoutTag);
        int res = mService.relayoutWindow(this, window, attrs, requestedWidth,
                requestedHeight, viewFlags, flags, seq, syncSeqId, outRelayoutResult, surface);
        Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        return res;
    }

    @Override
    public void relayoutAsync(@NonNull IWindow window, @Nullable WindowManager.LayoutParams attrs,
            int requestedWidth, int requestedHeight, int viewFlags, int flags, int seq,
            int lastSyncSeqId, @Nullable SurfaceControl surface) {
        relayout(window, attrs, requestedWidth, requestedHeight, viewFlags, flags, seq,
                lastSyncSeqId, surface, null /* outRelayoutResult */);
    }

    @Override
    public boolean outOfMemory(IWindow window) {
        return mService.outOfMemoryWindow(this, window);
    }

    @Override
    public void setInsets(IWindow window, int touchableInsets,
            Rect contentInsets, Rect visibleInsets, Region touchableArea) {
        mService.setInsetsWindow(this, window, touchableInsets, contentInsets,
                visibleInsets, touchableArea);
    }

    @Override
    public void clearTouchableRegion(IWindow window) {
        mService.clearTouchableRegion(this, window);
    }

    @Override
    public boolean prepareFrame(IWindow window, int seqId) {
        return mService.prepareFrame(this, window, seqId);
    }

    @Override
    public void finishDrawing(IWindow window,
            @Nullable SurfaceControl.Transaction postDrawTransaction, int seqId) {
        if (DEBUG) Slog.v(TAG_WM, "IWindow finishDrawing called for " + window);
        if (Trace.isTagEnabled(TRACE_TAG_WINDOW_MANAGER)) {
            Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "finishDrawing: " + mPackageName);
        }
        mService.finishDrawingWindow(this, window, postDrawTransaction, seqId);
        Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
    }

    /* Drag/drop */

    @Override
    public IBinder performDrag(IWindow window, int flags, SurfaceControl surface, int touchSource,
            int touchDeviceId, int touchPointerId, int metaState, float touchX, float touchY,
            float thumbCenterX, float thumbCenterY, ClipData data) {
        final int callingUid = Binder.getCallingUid();
        final int callingPid = Binder.getCallingPid();
        // Validate and resolve ClipDescription data before clearing the calling identity
        validateAndResolveDragMimeTypeExtras(data, callingUid, callingPid, mPackageName);
        flags = validateAndSanitizeDragFlags(data, flags, callingUid);
        final long ident = Binder.clearCallingIdentity();
        try {
            // TODO(b/491220041): Block Drag-n-Drop for visible background users. Re-enable once
            //  Drag-n-Drop is made per-pointer, as tracked in b/491220041.
            synchronized (mService.mGlobalLock) {
                final int displayId = mService.mInternal.getDisplayIdForWindow(window.asBinder());
                final int displayOwner = mService.mUmInternal.getUserAssignedToDisplay(displayId);
                if (mService.mUmInternal.isVisibleBackgroundFullUser(displayOwner)) {
                    Slog.w(TAG_WM, "Blocking performDrag from display " + displayId
                            + " assigned to visible background user " + displayOwner
                            + " (Window owned by UID " + mUid + ")");
                    return null;
                }
            }

            return mDragDropController.performDrag(mPid, mUid, window, flags, surface, touchSource,
                    touchDeviceId, touchPointerId, metaState, touchX, touchY, thumbCenterX,
                    thumbCenterY, data);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }


    @Override
    public boolean dropForAccessibility(IWindow window, int x, int y) {
        final long ident = Binder.clearCallingIdentity();
        try {
            return mDragDropController.dropForAccessibility(window, x, y);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    /**
     * Validates & sanitizes the given drag flags given the requested drag data & caller.
     *
     * @return The sanitized drag flags.
     */
    @VisibleForTesting
    int validateAndSanitizeDragFlags(ClipData data, int flags, int callingUid) {
        if ((flags & View.DRAG_FLAG_DISABLE_DEFAULT_POINTER_ICON) != 0
                || (flags & View.DRAG_FLAG_REQUEST_SURFACE_FOR_RETURN_ANIMATION) != 0) {
            if (!mCanStartTasksFromRecents) {
                throw new SecurityException("Requires START_TASKS_FROM_RECENTS permission");
            }
        }
        if ((flags & View.DRAG_FLAG_HIDE_CALLING_TASK_ON_DRAG_START) != 0) {
            if (!SafeActivityOptions.isAssistant(mService.mAtmService, callingUid)) {
                throw new SecurityException("Caller is not the assistant");
            }
        }
        if (data == null || data.getDescription() == null) {
            Slog.w(TAG_WM, "Drag started with null data/description, defaulting to a local drag");
            flags &= ~View.DRAG_FLAG_GLOBAL;
        }
        return flags;
    }

    /**
     * Validates the given drag data.
     */
    @VisibleForTesting
    void validateAndResolveDragMimeTypeExtras(ClipData data, int callingUid, int callingPid,
            String callingPackage) {
        final ClipDescription desc = data != null ? data.getDescription() : null;
        if (desc == null) {
            return;
        }
        // Ensure that only one of the app mime types are set
        final boolean hasActivity = desc.hasMimeType(MIMETYPE_APPLICATION_ACTIVITY);
        final boolean hasShortcut = desc.hasMimeType(MIMETYPE_APPLICATION_SHORTCUT);
        final boolean hasTask = desc.hasMimeType(MIMETYPE_APPLICATION_TASK);
        int appMimeTypeCount = (hasActivity ? 1 : 0)
                + (hasShortcut ? 1 : 0)
                + (hasTask ? 1 : 0);
        if (appMimeTypeCount == 0) {
            return;
        } else if (appMimeTypeCount > 1) {
            throw new IllegalArgumentException("Can not specify more than one of activity, "
                    + "shortcut, or task mime types");
        }
        // Ensure that data is provided and that they are intents
        if (data.getItemCount() == 0) {
            throw new IllegalArgumentException("Unexpected number of items (none)");
        }
        for (int i = 0; i < data.getItemCount(); i++) {
            if (data.getItemAt(i).getIntent() == null) {
                throw new IllegalArgumentException("Unexpected item, expected an intent");
            }
        }

        if (hasActivity) {
            final long origId = Binder.clearCallingIdentity();
            try {
                // Resolve the activity info for each intent
                for (int i = 0; i < data.getItemCount(); i++) {
                    final ClipData.Item item = data.getItemAt(i);
                    final Intent intent = item.getIntent();
                    final PendingIntent pi = intent.getParcelableExtra(
                            ClipDescription.EXTRA_PENDING_INTENT, PendingIntent.class);
                    final UserHandle user =
                            intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class);
                    if (pi == null || user == null) {
                        throw new IllegalArgumentException("Clip data must include the pending "
                                + "intent to launch and its associated user to launch for.");
                    }

                    // Validate the launch user (downstream can handle if it's CURRENT)
                    ActivityManager.handleIncomingUser(callingPid, callingUid, user.getIdentifier(),
                            false /* allowAll */, true /* requireFull */, "validateDrag",
                            callingPackage);

                    final Intent launchIntent = mService.mAmInternal.getIntentForIntentSender(
                            pi.getIntentSender().getTarget());
                    final ActivityInfo info = mService.mAtmService.resolveActivityInfoForIntent(
                            launchIntent, null /* resolvedType */, user.getIdentifier(),
                            callingUid, callingPid);
                    if (intent.hasExtra(EXTRA_ACTIVITY_OPTIONS)) {
                        // Validate the app-provided options before we pass them downstream
                        final Bundle rawOpts = intent.getBundleExtra(EXTRA_ACTIVITY_OPTIONS);
                        SafeActivityOptions.fromBundle(rawOpts, callingPid, callingUid)
                                .getOptions(launchIntent, info, null,
                                        mService.mAtmService.mTaskSupervisor);
                    }
                    item.setActivityInfo(info);
                }
            } finally {
                Binder.restoreCallingIdentity(origId);
            }
        } else if (hasShortcut) {
            // Restrict who can start a shortcut drag since it will start the shortcut as the
            // target shortcut package
            if (!mCanStartTasksFromRecents) {
                throw new SecurityException("Requires START_TASKS_FROM_RECENTS permission");
            }
            for (int i = 0; i < data.getItemCount(); i++) {
                final ClipData.Item item = data.getItemAt(i);
                final Intent intent = item.getIntent();
                final String shortcutId = intent.getStringExtra(EXTRA_SHORTCUT_ID);
                final String packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME);
                final UserHandle user =
                        intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class);
                if (TextUtils.isEmpty(shortcutId)
                        || TextUtils.isEmpty(packageName)
                        || user == null) {
                    throw new IllegalArgumentException("Clip item must include the package name, "
                            + "shortcut id, and the user to launch for.");
                }
                final ShortcutServiceInternal shortcutService =
                        LocalServices.getService(ShortcutServiceInternal.class);
                final Intent[] shortcutIntents = shortcutService.createShortcutIntents(
                        UserHandle.getUserId(callingUid), callingPackage, packageName, shortcutId,
                        user.getIdentifier(), callingPid, callingUid);
                if (shortcutIntents == null || shortcutIntents.length == 0) {
                    throw new IllegalArgumentException("Invalid shortcut id");
                }
                final ActivityInfo info = mService.mAtmService.resolveActivityInfoForIntent(
                        shortcutIntents[0], null /* resolvedType */, user.getIdentifier(),
                        callingUid, callingPid);
                item.setActivityInfo(info);
            }
        } else if (hasTask) {
            // TODO(b/169894807): Consider opening this up for tasks from the same app as the caller
            if (!mCanStartTasksFromRecents) {
                throw new SecurityException("Requires START_TASKS_FROM_RECENTS permission");
            }
            for (int i = 0; i < data.getItemCount(); i++) {
                final ClipData.Item item = data.getItemAt(i);
                final Intent intent = item.getIntent();
                final int taskId = intent.getIntExtra(EXTRA_TASK_ID, INVALID_TASK_ID);
                if (taskId == INVALID_TASK_ID) {
                    throw new IllegalArgumentException("Clip item must include the task id.");
                }
                final Task task = mService.mRoot.anyTaskForId(taskId);
                if (task == null) {
                    throw new IllegalArgumentException("Invalid task id.");
                }
                if (task.getRootActivity() != null) {
                    item.setActivityInfo(task.getRootActivity().info);
                } else {
                    // Resolve the activity info manually if the task was restored after reboot
                    final ActivityInfo info = mService.mAtmService.resolveActivityInfoForIntent(
                            task.intent, null /* resolvedType */, task.mUserId, callingUid,
                            callingPid);
                    item.setActivityInfo(info);
                }
            }
        }
    }

    @Override
    public void reportDropResult(IWindow window, boolean consumed) {
        final long ident = Binder.clearCallingIdentity();
        try {
            mDragDropController.reportDropResult(window, consumed);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    public void cancelDragAndDrop(IBinder dragToken, boolean skipAnimation) {
        final long ident = Binder.clearCallingIdentity();
        try {
            mDragDropController.cancelDragAndDrop(dragToken, skipAnimation);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    public void dragRecipientEntered(IWindow window) {
        mDragDropController.dragRecipientEntered(window);
    }

    @Override
    public void dragRecipientExited(IWindow window) {
        mDragDropController.dragRecipientExited(window);
    }

    @Override
    public boolean startMovingTask(IWindow window, float startX, float startY) {
        return false;
    }

    @Override
    public void finishMovingTask(IWindow window) {
    }

    @Override
    public void reportSystemGestureExclusionChanged(IWindow window, List<Rect> exclusionRects) {
        final long ident = Binder.clearCallingIdentity();
        try {
            mService.reportSystemGestureExclusionChanged(this, window, exclusionRects);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    public void reportDecorViewGestureInterceptionChanged(IWindow window, boolean intercepted) {
        final long ident = Binder.clearCallingIdentity();
        try {
            mService.reportDecorViewGestureChanged(this, window, intercepted);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override
    public void reportKeepClearAreasChanged(IWindow window, List<Rect> restricted,
            List<Rect> unrestricted) {
        if (!mSetsUnrestrictedKeepClearAreas && !unrestricted.isEmpty()) {
            unrestricted = Collections.emptyList();
        }

        final long ident = Binder.clearCallingIdentity();
        try {
            mService.reportKeepClearAreasChanged(this, window, restricted, unrestricted);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private void actionOnWallpaper(IBinder window,
            BiConsumer<WallpaperController, WindowState> action) {
        final WindowState windowState = mService.windowForClient(this, window);
        if (windowState != null) {
            action.accept(windowState.mDisplayContent.mWallpaperController, windowState);
        }
    }

    @Override
    public void setWallpaperPosition(IBinder window, float x, float y, float xStep, float yStep) {
        synchronized (mService.mGlobalLock) {
            final long ident = Binder.clearCallingIdentity();
            try {
                actionOnWallpaper(window, (wpController, windowState) ->
                        wpController.setWindowWallpaperPosition(windowState, x, y, xStep, yStep));
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }
    }

    @Override
    public void setWallpaperZoomOut(IBinder window, float zoom) {
        if (Float.compare(0f, zoom) > 0 || Float.compare(1f, zoom) < 0 || Float.isNaN(zoom)) {
            throw new IllegalArgumentException("Zoom must be a valid float between 0 and 1: "
                    + zoom);
        }
        synchronized (mService.mGlobalLock) {
            final long ident = Binder.clearCallingIdentity();
            try {
                actionOnWallpaper(window, (wpController, windowState) ->
                        wpController.setWallpaperZoomOut(windowState, zoom));
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }
    }

    @Override
    public void setShouldZoomOutWallpaper(IBinder window, boolean shouldZoom) {
        synchronized (mService.mGlobalLock) {
            actionOnWallpaper(window, (wpController, windowState) ->
                    wpController.setShouldZoomOutWallpaper(windowState, shouldZoom));
        }
    }

    @Override
    public void setWallpaperDisplayOffset(IBinder window, int x, int y) {
        synchronized (mService.mGlobalLock) {
            final long ident = Binder.clearCallingIdentity();
            try {
                actionOnWallpaper(window, (wpController, windowState) ->
                        wpController.setWindowWallpaperDisplayOffset(windowState, x, y));
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }
    }

    @Override
    public void sendWallpaperCommand(IBinder window, String action, int x, int y,
            int z, Bundle extras) {
        synchronized (mService.mGlobalLock) {
            final long ident = Binder.clearCallingIdentity();
            try {
                final WindowState windowState = mService.windowForClient(this, window);
                if (windowState == null) return;
                WallpaperController wallpaperController =
                        windowState.getDisplayContent().mWallpaperController;
                if (mCanAlwaysUpdateWallpaper
                        || windowState == wallpaperController.getWallpaperTarget()) {
                    wallpaperController.sendWindowWallpaperCommandUnchecked(
                            windowState, action, x, y, z, extras);
                }
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
        }
    }

    @Override
    public void onRectangleOnScreenRequested(IBinder token, Rect rectangle,
            @View.RectangleOnScreenRequestSource int source) {
        synchronized (mService.mGlobalLock) {
            final long identity = Binder.clearCallingIdentity();
            try {
                mService.onRectangleOnScreenRequested(token, rectangle, source);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    @Override
    public IWindowId getWindowId(IBinder window) {
        return mService.getWindowId(window);
    }

    @Override
    public void pokeDrawLock(IBinder window) {
        final long identity = Binder.clearCallingIdentity();
        try {
            mService.pokeDrawLock(this, window);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void updateTapExcludeRegion(IWindow window, Region region) {
        final long identity = Binder.clearCallingIdentity();
        try {
            mService.updateTapExcludeRegion(window, region);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void updateRequestedVisibleTypes(IWindow window, @InsetsType int requestedVisibleTypes,
            @Nullable ImeTracker.Token imeStatsToken) {
        synchronized (mService.mGlobalLock) {
            final WindowState win = mService.windowForClient(this, window);
            if (win != null) {
                ImeTracker.forLogging().onProgress(imeStatsToken,
                        ImeTracker.PHASE_SERVER_UPDATE_REQUESTED_VISIBLE_TYPES);
                final @InsetsType int changedTypes =
                        win.setRequestedVisibleTypes(requestedVisibleTypes);
                win.getDisplayContent().getInsetsPolicy().onRequestedVisibleTypesChanged(win,
                        changedTypes, imeStatsToken);
                final Task task = win.getTask();
                if (task != null) {
                    task.dispatchTaskInfoChangedIfNeeded(/* forced= */ true);
                }
            } else {
                EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                        mService.mEmbeddedWindowController.getByWindowToken(window.asBinder());
                if (embeddedWindow != null) {
                    // If there is no WindowState for the IWindow, it could be still an
                    // EmbeddedWindow. Therefore, check the EmbeddedWindowController as well
                    // TODO(b/353463205) Use different phase here
                    ImeTracker.forLogging().onProgress(imeStatsToken,
                            ImeTracker.PHASE_SERVER_UPDATE_REQUESTED_VISIBLE_TYPES);
                    final @InsetsType int changedTypes = embeddedWindow.setRequestedVisibleTypes(
                            requestedVisibleTypes & WindowInsets.Type.ime());
                    embeddedWindow.getDisplayContent().getInsetsPolicy()
                            .onRequestedVisibleTypesChanged(
                                    embeddedWindow, changedTypes, imeStatsToken);
                } else {
                    ImeTracker.forLogging().onFailed(imeStatsToken,
                            ImeTracker.PHASE_SERVER_UPDATE_REQUESTED_VISIBLE_TYPES);
                }
            }
        }
    }

    @Override
    public void updateAnimatingTypes(IWindow window, @InsetsType int animatingTypes,
            @Nullable ImeTracker.Token statsToken) {
        synchronized (mService.mGlobalLock) {
            final WindowState win = mService.windowForClient(this, window);
            if (win != null) {
                ImeTracker.forLogging().onProgress(statsToken,
                        ImeTracker.PHASE_SERVER_UPDATE_ANIMATING_TYPES);
                win.setAnimatingTypes(animatingTypes, statsToken);
            } else {
                ImeTracker.forLogging().onFailed(statsToken,
                        ImeTracker.PHASE_SERVER_UPDATE_ANIMATING_TYPES);
            }
        }
    }

    @Override
    public void addSharedAnimationProvider(IWindow window, ISharedAnimationProvider provider,
            SharedAnimationParams animationParams,
            List<SharedAnimationFilter> filters) {
        if (!com.android.window.flags.Flags.sharedSurfaceTransitionAnimation()) {
            return;
        }
        synchronized (mService.mGlobalLock) {
            if (isClientDead()) {
                Slog.e(TAG_WM, "addSharedAnimationProvider(): Client dead for package:"
                        + mPackageName);
                return;
            }
            final WindowState windowState = mService.windowForClient(this, window);
            if (windowState == null) {
                Slog.i(TAG_WM, "addSharedAnimationProvider(): No window state for package:"
                        + mPackageName);
            } else {
                if (windowState.mActivityRecord == null) {
                    // Non-Task Window (Task -> Window) has to restricted to System Windows
                    if (!mCanAddInternalSystemWindow) {
                        throw new SecurityException("Registering a non-task "
                                + "SharedAnimationProvider requires INTERNAL_SYSTEM_WINDOW "
                                + "permission");
                    }
                    // TODO (b/475737659) Remove permission check for Activity when public API.
                } else if (!mCanStartTasksFromRecents) {
                    throw new SecurityException("Registering a task SharedAnimationProvider "
                            + "requires START_TASKS_FROM_RECENTS permission");
                }
                mSharedAnimationProviders.put(provider.asBinder(), provider);
                mService.mSharedSurfaceAnimationManager.addSharedAnimationProvider(provider,
                        windowState, animationParams, filters);
            }
        }
    }

    @Override
    public void removeSharedAnimationProvider(ISharedAnimationProvider provider) {
        if (!com.android.window.flags.Flags.sharedSurfaceTransitionAnimation()) {
            return;
        }
        // TODO (b/475737659) Remove permission check when public API.
        if (!mCanStartTasksFromRecents && !mCanAddInternalSystemWindow) {
            throw new SecurityException("Removing a SharedAnimationProvider "
                    + "requires START_TASKS_FROM_RECENTS or INTERNAL_SYSTEM_WINDOW permission");
        }

        synchronized (mService.mGlobalLock) {
            final ISharedAnimationProvider iProvider = mSharedAnimationProviders.remove(
                    provider.asBinder());
            if (iProvider == null) {
                return;
            }
            mService.mSharedSurfaceAnimationManager.removeAnimationProvider(provider);
        }
    }

    void onSharedAnimationProviderBinderDiedLocked(IBinder token) {
        mSharedAnimationProviders.remove(token);
    }

    @Override
    public void updateSharedAnimationFilters(ISharedAnimationProvider provider,
            List<SharedAnimationFilter> filters) {
        if (!com.android.window.flags.Flags.sharedSurfaceTransitionAnimation()) {
            return;
        }
        // TODO (b/475737659) Remove permission check when public API.
        if (!mCanStartTasksFromRecents && !mCanAddInternalSystemWindow) {
            throw new SecurityException("Updating SharedAnimationFilter "
                    + "requires START_TASKS_FROM_RECENTS or INTERNAL_SYSTEM_WINDOW permission");
        }
        synchronized (mService.mGlobalLock) {
            if (!mSharedAnimationProviders.containsKey(provider.asBinder())) {
                return;
            }
            mService.mSharedSurfaceAnimationManager.updateAnimationFilters(provider, filters);
        }
    }

    @Override
    public void updateSharedAnimationParams(ISharedAnimationProvider provider,
            SharedAnimationParams params) {
        if (!com.android.window.flags.Flags.sharedSurfaceTransitionAnimation()) {
            return;
        }
        // TODO (b/475737659) Remove permission check when public API.
        if (!mCanStartTasksFromRecents && !mCanAddInternalSystemWindow) {
            throw new SecurityException("Updating SharedAnimationParams "
                    + "requires START_TASKS_FROM_RECENTS or INTERNAL_SYSTEM_WINDOW permission");
        }
        synchronized (mService.mGlobalLock) {
            if (!mSharedAnimationProviders.containsKey(provider.asBinder())) {
                return;
            }
            mService.mSharedSurfaceAnimationManager.updateAnimationParams(provider, params);
        }
    }

    void onWindowAdded(WindowState w) {
        if (mPackageName == null) {
            mPackageName = mProcess.mInfo.packageName;
            mRelayoutTag = "relayoutWindow: " + mPackageName;
        }
        if (mProcess.mWindowSession == null) {
            if (DEBUG) {
                Slog.v(TAG_WM, "First window added to " + mProcess);
            }
            mService.mSessions.add(this);
            if (mLastReportedAnimatorScale != mService.getCurrentAnimatorScale()) {
                mService.dispatchNewAnimatorScaleLocked(this);
            }
            mProcess.mWindowSession = this;
        }
        mAddedWindows.add(w);
    }

    void onWindowRemoved(WindowState w) {
        mAddedWindows.remove(w);
        if (mAddedWindows.isEmpty()) {
            killSessionLocked();
        }
    }

    boolean hasWindow() {
        return !mAddedWindows.isEmpty();
    }

    void onWindowSurfaceVisibilityChanged(WindowState window, boolean visible) {
        final int type = window.mAttrs.type;
        if (!isSystemAlertWindowType(type) && type != TYPE_SYSTEM_DIALOG) {
            return;
        }

        boolean changed;
        // Track non-system apps adding overlay/alert windows, so a notification can post for the
        // user to control their visibility.
        final boolean noSystemOverlayPermission =
                !mCanAddInternalSystemWindow && !canCreateSystemApplicationOverlay(window);
        if (visible) {
            changed = mAlertWindows.add(window);
            if (type == TYPE_APPLICATION_OVERLAY) {
                MetricsLoggerWrapper.logAppOverlayEnter(mUid, mPackageName, changed, type,
                        false /* set false to only log for TYPE_APPLICATION_OVERLAY */);
            } else if (noSystemOverlayPermission) {
                MetricsLoggerWrapper.logAppOverlayEnter(mUid, mPackageName, changed, type,
                        true /* only log for non-TYPE_APPLICATION_OVERLAY */);
            }
        } else {
            changed = mAlertWindows.remove(window);
            if (type == TYPE_APPLICATION_OVERLAY) {
                MetricsLoggerWrapper.logAppOverlayExit(mUid, mPackageName, changed, type,
                        false /* set false to only log for TYPE_APPLICATION_OVERLAY */);
            } else if (noSystemOverlayPermission) {
                MetricsLoggerWrapper.logAppOverlayExit(mUid, mPackageName, changed, type,
                        true /* only log for non-TYPE_APPLICATION_OVERLAY */);
            }
        }

        if (changed && noSystemOverlayPermission) {
            if (mAlertWindows.isEmpty()) {
                cancelAlertWindowNotification();
            } else if (mAlertWindowNotification == null && !isSatellitePointingUiPackage()) {
                mAlertWindowNotification = new AlertWindowNotification(mService, mPackageName,
                        UserHandle.getUserId(mUid));
                if (mShowingAlertWindowNotificationAllowed) {
                    mAlertWindowNotification.post();
                }
            }
        }

        if (changed && mPid != WindowManagerService.MY_PID) {
            // Notify activity manager that the process contains overlay/alert windows, so it can
            // adjust the importance score for the process.
            setHasOverlayUi(!mAlertWindows.isEmpty());
        }
    }

    // TODO b/349195999 - short term solution to not show the satellite pointing ui notification.
    private boolean isSatellitePointingUiPackage() {
        if (mPackageName == null || !mPackageName.equals(mService.mContext.getString(
            com.android.internal.R.string.config_pointing_ui_package))) {
            return false;
        }
        return ActivityTaskManagerService.checkPermission(
            android.Manifest.permission.SATELLITE_COMMUNICATION, mPid, mUid) == PERMISSION_GRANTED;
    }

    void setShowingAlertWindowNotificationAllowed(boolean allowed) {
        mShowingAlertWindowNotificationAllowed = allowed;
        if (mAlertWindowNotification != null) {
            if (allowed) {
                mAlertWindowNotification.post();
            } else {
                mAlertWindowNotification.cancel(false /* deleteChannel */);
            }
        }
    }

    private void killSessionLocked() {
        if (!mClientDead) {
            return;
        }

        mService.mSessions.remove(this);
        if (mProcess.mWindowSession == null) {
            return;
        }

        mProcess.mWindowSession = null;
        mAddedWindows.clear();
        mAlertWindows.clear();
        setHasOverlayUi(false);
        cancelAlertWindowNotification();
    }

    @VisibleForTesting
    void setHasOverlayUi(boolean hasOverlayUi) {
        mService.mH.obtainMessage(H.SET_HAS_OVERLAY_UI, mPid, hasOverlayUi ? 1 : 0).sendToTarget();
    }

    private void cancelAlertWindowNotification() {
        if (mAlertWindowNotification == null) {
            return;
        }
        mAlertWindowNotification.cancel(true /* deleteChannel */);
        mAlertWindowNotification = null;
    }

    void dump(PrintWriter pw, String prefix) {
        pw.print(prefix); pw.print("numWindow="); pw.print(mAddedWindows.size());
                pw.print(" mCanAddInternalSystemWindow="); pw.print(mCanAddInternalSystemWindow);
                pw.print(" mAlertWindows="); pw.print(mAlertWindows);
                pw.print(" mClientDead="); pw.print(mClientDead);
        pw.print(prefix); pw.print("mPackageName="); pw.println(mPackageName);
        if (isSatellitePointingUiPackage()) {
            pw.print(prefix); pw.println("mIsSatellitePointingUiPackage=true");
        }
    }

    @Override
    public String toString() {
        return mStringName;
    }

    /** @return {@code true} if there is an alert window surface on the given display. */
    boolean hasAlertWindowSurfaces(DisplayContent displayContent) {
        for (int i = mAlertWindows.size() - 1; i >= 0; i--) {
            final WindowState window = mAlertWindows.valueAt(i);
            if (window.mDisplayContent == displayContent) {
                return true;
            }
        }
        return false;
    }

    @Override
    public InputChannel grantInputChannel(@NonNull WindowInputChannelParams params) {
        final long identity = Binder.clearCallingIdentity();
        try {
            sanitizeInputChannelParams(params);
            final String pkgName = mProcess.mInfo.packageName;
            return mService.grantInputChannel(this, mUid, mPid, pkgName, params);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @NonNull
    @Override
    public InputChannel prepareSurfaceForGestureMonitoring(
            @NonNull SurfaceControl sc, @NonNull String name, int displayId) {
        prepareSurfaceForGestureMonitoring_enforcePermission();

        final long identity = Binder.clearCallingIdentity();
        try {
            final InputChannel channel =
                    mService.prepareSurfaceForGestureMonitoringUnchecked(sc, name, displayId);
            synchronized (mService.mGlobalLock) {
                if (isClientDead()) {
                    mService.removeGestureMonitorInputChannel(channel.getToken());
                    channel.dispose();
                    throw new IllegalStateException(
                            "Client is dead; cannot prepare surface for gesture monitoring");
                }
                mGestureMonitorInputTokens.add(channel.getToken());
            }
            return channel;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void removeGestureMonitorInputChannel(@NonNull IBinder inputToken) {
        removeGestureMonitorInputChannel_enforcePermission();

        final long identity = Binder.clearCallingIdentity();
        try {
            synchronized (mService.mGlobalLock) {
                if (mGestureMonitorInputTokens.remove(inputToken)) {
                    mService.removeGestureMonitorInputChannel(inputToken);
                }
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void updateInputChannel(@NonNull WindowInputChannelParams params) {
        final long identity = Binder.clearCallingIdentity();
        try {
            sanitizeInputChannelParams(params);
            mService.updateInputChannel(params);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @VisibleForTesting
    void sanitizeInputChannelParams(@NonNull WindowInputChannelParams params) {
        if (params.attachedToToken != null) {
            if (!mCanStartTasksFromRecents) {
                throw new SecurityException(
                        "Container association requires START_TASKS_FROM_RECENTS");
            } else if (WindowContainer.fromBinder(params.attachedToToken.asBinder()) == null) {
                throw new SecurityException("Container for association not found");
            }
            if (params.windowToken != null) {
                params.attachedToToken = null;
                Slog.w(TAG_WM, "Container association ignored for window token");
            }
        }
        if (!mCanAddInternalSystemWindow) {
            params.privateFlags = 0;
        }
    }

    @Override
    public void grantEmbeddedWindowFocus(IWindow callingWindow, InputTransferToken targetInputToken,
                                         boolean grantFocus) {
        final long identity = Binder.clearCallingIdentity();
        try {
            if (callingWindow == null) {
                if (!mCanAddInternalSystemWindow) {
                    // Callers without INTERNAL_SYSTEM_WINDOW permission cannot request focus on
                    // embedded windows without providing the calling window
                    throw new SecurityException("Requires INTERNAL_SYSTEM_WINDOW permission");
                }
                mService.grantEmbeddedWindowFocus(this, targetInputToken, grantFocus);
            } else {
                mService.grantEmbeddedWindowFocus(this, callingWindow, targetInputToken,
                        grantFocus);
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void setOnBackInvokedCallbackInfoToEmbedded(InputTransferToken targetInputToken,
            OnBackInvokedCallbackInfo callbackInfo) {
        final int callingUid = Binder.getCallingUid();
        final long identity = Binder.clearCallingIdentity();
        try {
            mService.setOnBackInvokedCallbackInfoToEmbedded(this, callingUid,
                    targetInputToken, callbackInfo);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public boolean moveFocusToAdjacentWindow(IWindow fromWindow, @FocusDirection int direction) {
        final long identity = Binder.clearCallingIdentity();
        try {
            synchronized (mService.mGlobalLock) {
                final WindowState win = mService.windowForClient(this, fromWindow);
                if (win == null) {
                    return false;
                }
                return mService.moveFocusToAdjacentWindow(win, direction);
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void generateDisplayHash(IWindow window, Rect boundsInWindow, String hashAlgorithm,
            RemoteCallback callback) {
        final long origId = Binder.clearCallingIdentity();
        try {
            mService.generateDisplayHash(this, window, boundsInWindow, hashAlgorithm, callback);
        } finally {
            Binder.restoreCallingIdentity(origId);
        }
    }

    @Override
    public void setOnBackInvokedCallbackInfo(
            IWindow window,
            OnBackInvokedCallbackInfo callbackInfo) {
        synchronized (mService.mGlobalLock) {
            final WindowState windowState = mService.windowForClient(this, window);
            if (windowState == null) {
                Slog.i(TAG_WM,
                        "setOnBackInvokedCallback(): No window state for package:" + mPackageName);
            } else {
                windowState.setOnBackInvokedCallbackInfo(callbackInfo);
            }
        }
    }

    @Override
    public void notifyImeWindowVisibilityChangedFromClient(IWindow window, boolean visible,
            @NonNull ImeTracker.Token statsToken) {
        synchronized (mService.mGlobalLock) {
            // TODO(b/353463205) check if we can use mService.getDefaultDisplayContentLocked()
            //  instead of window
            final WindowState win = mService.windowForClient(this, window);
            if (win != null && win == win.getDisplayContent().getImeWindow()) {
                final InsetsStateController insetsStateController =
                        win.getDisplayContent().getInsetsStateController();
                ProtoLog.d(WM_DEBUG_IME, "notifyImeWindowVisibilityChangedFromClient: %s",
                        insetsStateController.getImeSourceProvider());
                ImeTracker.forLogging().onProgress(statsToken,
                        ImeTracker.PHASE_SERVER_NOTIFY_IME_VISIBILITY_CHANGED_FROM_CLIENT);
                insetsStateController.getImeSourceProvider().receiveImeStatsToken(visible,
                        statsToken);
            } else {
                Slog.i(TAG_WM,
                        "notifyImeWindowVisibilityChangedFromClient(): Not a valid IME window:"
                                + win);
                ImeTracker.forLogging().onFailed(statsToken,
                        ImeTracker.PHASE_SERVER_NOTIFY_IME_VISIBILITY_CHANGED_FROM_CLIENT);
            }
        }
    }
}
