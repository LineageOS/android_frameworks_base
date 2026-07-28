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

import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;
import static android.view.View.DRAG_FLAG_GLOBAL;
import static android.view.View.DRAG_FLAG_GLOBAL_SAME_APPLICATION;
import static android.view.View.DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG;

import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_DRAG;
import static com.android.server.wm.WindowManagerDebugConfig.SHOW_LIGHT_TRANSACTIONS;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.annotation.NonNull;
import android.content.ClipData;
import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayTopology;
import android.hardware.input.InputManagerGlobal;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.os.Trace;
import android.util.Slog;
import android.view.Display;
import android.view.DragEvent;
import android.view.IWindow;
import android.view.InputDevice;
import android.view.PointerIcon;
import android.view.SurfaceControl;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.window.IGlobalDragListener;
import android.window.IUnhandledDragCallback;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.wm.WindowManagerInternal.IDragDropCallback;

import java.util.Objects;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Managing drag and drop operations initiated by View#startDragAndDrop.
 */
class DragDropController {
    private static final float DRAG_SHADOW_ALPHA_TRANSPARENT = .7071f;
    static final long DRAG_TIMEOUT_MS = 5000;
    private static final int A11Y_DRAG_TIMEOUT_DEFAULT_MS = 60000;

    // Messages for Handler.
    static final int MSG_DRAG_END_TIMEOUT = 0;
    static final int MSG_TEAR_DOWN_DRAG_AND_DROP_INPUT = 1;
    static final int MSG_ANIMATION_END = 2;
    static final int MSG_REMOVE_DRAG_SURFACE_TIMEOUT = 3;
    static final int MSG_UNHANDLED_DROP_LISTENER_TIMEOUT = 4;

    /**
     * Drag state per operation.
     * Needs a lock of {@code WindowManagerService#mWindowMap} to read this. Needs both locks of
     * {@code mWriteLock} and {@code WindowManagerService#mWindowMap} to update this.
     * The variable is cleared by {@code #onDragStateClosedLocked} which is invoked by DragState
     * itself, thus the variable can be null after calling DragState's methods.
     */
    private DragState mDragState;

    /**
     * Tokens used to authorize a window to initiate or accept an accessibility drag.
     */
    private IBinder mAccessibilityDragWindowToken;
    private IBinder mAccessibilityDropWindowToken;

    private WindowManagerService mService;
    private final Handler mHandler;
    private final Consumer<DisplayTopology> mDisplayTopologyListener =
            this::handleDisplayTopologyChange;

    // The global drag listener for handling cross-window drags
    private IGlobalDragListener mGlobalDragListener;
    private final IBinder.DeathRecipient mGlobalDragListenerDeathRecipient =
            new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            synchronized (mService.mGlobalLock) {
                if (hasPendingUnhandledDropCallback()) {
                    onUnhandledDropCallback(false /* consumedByListeners */);
                }
                setGlobalDragListener(null);
            }
        }
    };

    /**
     * Callback which is used to sync drag state with the vendor-specific code.
     */
    @NonNull private AtomicReference<IDragDropCallback> mCallback = new AtomicReference<>(
            new IDragDropCallback() {});

    DragDropController(WindowManagerService service, Looper looper) {
        mService = service;
        mHandler = new DragHandler(service, looper);
        mService.mDisplayManager.registerTopologyListener(
                new HandlerExecutor(mService.mH), mDisplayTopologyListener);
    }

    @VisibleForTesting
    Handler getHandler() {
        return mHandler;
    }

    boolean dragDropActiveLocked() {
        return mDragState != null && !mDragState.isClosing();
    }

    @VisibleForTesting
    boolean dragSurfaceRelinquishedToDropTarget() {
        return mDragState != null && mDragState.mRelinquishDragSurfaceToDropTarget;
    }

    void registerCallback(IDragDropCallback callback) {
        Objects.requireNonNull(callback);
        mCallback.set(callback);
    }

    void setAccessibilityDragWindowToken(IBinder windowToken) {
        mAccessibilityDragWindowToken = windowToken;
    }

    void setAccessibilityDropWindowToken(IBinder windowToken) {
        mAccessibilityDropWindowToken = windowToken;
    }

    /**
     * Sets the listener for unhandled cross-window drags.
     */
    public void setGlobalDragListener(IGlobalDragListener listener) {
        if (mGlobalDragListener != null && mGlobalDragListener.asBinder() != null) {
            mGlobalDragListener.asBinder().unlinkToDeath(
                    mGlobalDragListenerDeathRecipient, 0);
        }
        mGlobalDragListener = listener;
        if (listener != null && listener.asBinder() != null) {
            try {
                mGlobalDragListener.asBinder().linkToDeath(
                        mGlobalDragListenerDeathRecipient, 0);
            } catch (RemoteException e) {
                mGlobalDragListener = null;
            }
        }
    }

    /**
     * Reports DRAG_STARTED to the newly added window if a drag is currently in progress.
     */
    void sendDragStartedIfNeededLocked(IBinder newWinToken) {
        final DragWindow newWindow = new DragWindow(mService, newWinToken);
        mDragState.sendDragStartedIfNeededLocked(newWindow);
    }

    /**
     * Reteurns a token for this drag gesture, or {@code null} if the drag can not be started.
     */
    IBinder performDrag(int callerPid, int callerUid, IWindow window, int flags,
            SurfaceControl surface, int touchSource, int touchDeviceId, int touchPointerId,
            int metaState, float touchX, float touchY, float thumbCenterX, float thumbCenterY,
            ClipData data) {
        final DragWindow dragWindow = new DragWindow(mService, window.asBinder());
        if (DEBUG_DRAG) {
            Slog.d(TAG_WM, "perform drag: win=" + dragWindow.getName() + " surface=" + surface
                    + " flags=0x" + Integer.toHexString(flags) + " data=" + data
                    + " touch(" + touchX + "," + touchY + ") thumb center(" + thumbCenterX
                    + "," + thumbCenterY + ")");
        }

        final IBinder dragToken = new Binder();
        final boolean callbackResult = mCallback.get().prePerformDrag(window, dragToken,
                touchSource, touchX, touchY, thumbCenterX, thumbCenterY, data);
        DragState createdDragState = null;
        try {
            DisplayContent displayContent = null;
            IBinder sourceInputChannelToken = null;
            IBinder dragInputToken = null;
            synchronized (mService.mGlobalLock) {
                try {
                    if ((flags & View.DRAG_FLAG_ACCESSIBILITY_ACTION) != 0) {
                        if (mAccessibilityDragWindowToken == null) {
                            Slog.w(TAG_WM, "performDrag: missing accessibility window token for "
                                    + "accessibility drag");
                            return null;
                        }
                        if (mAccessibilityDragWindowToken != window.asBinder()) {
                            Slog.w(TAG_WM, "performDrag: accessibility window token mismatch");
                            return null;
                        }
                    }

                    if (!callbackResult) {
                        Slog.w(TAG_WM, "IDragDropCallback rejects the performDrag request");
                        return null;
                    }

                    if (dragDropActiveLocked()) {
                        Slog.w(TAG_WM, "Drag already in progress");
                        return null;
                    }

                    if (!dragWindow.canReceiveTouch()) {
                        Slog.w(TAG_WM, "Bad requesting window " + dragWindow.getName());
                        return null;  // !!! TODO: throw here?
                    }

                    // !!! TODO: if input is not still focused on the initiating window, fail
                    // the drag initiation (e.g. an alarm window popped up just as the application
                    // called performDrag()

                    // !!! TODO: extract the current touch (x, y) in screen coordinates.  That
                    // will let us eliminate the (touchX,touchY) parameters from the API.

                    // !!! FIXME: put all this heavy stuff onto the mHandler looper, as well as
                    // the actual drag event dispatch stuff in the dragstate

                    displayContent = dragWindow.getDisplayContent();
                    if (displayContent == null) {
                        Slog.w(TAG_WM, "display content is null");
                        return null;
                    }

                    final float alpha = (flags & View.DRAG_FLAG_OPAQUE) == 0 ?
                            DRAG_SHADOW_ALPHA_TRANSPARENT : 1;
                    mDragState = new DragState(mService, this, dragToken, surface, flags,
                            dragWindow, touchSource, metaState);
                    createdDragState = mDragState;
                    surface = null;
                    mDragState.mPid = callerPid;
                    mDragState.mUid = callerUid;
                    mDragState.mStartDragAlpha = alpha;
                    mDragState.mAnimatedScale = dragWindow.getAnimationScale();
                    mDragState.mStartDragDisplayContent = displayContent;
                    mDragState.mCurrentDisplayContent = displayContent;
                    mDragState.mData = data;
                    mDragState.mCallingTaskIdToHide = shouldMoveCallingTaskToBack(dragWindow,
                            flags);
                    if (DEBUG_DRAG) {
                        Slog.d(TAG_WM, "Calling task to hide=" + mDragState.mCallingTaskIdToHide);
                    }

                    if ((flags & View.DRAG_FLAG_ACCESSIBILITY_ACTION) == 0) {
                        final Display display = displayContent.getDisplay();
                        mDragState.register(display);
                        sourceInputChannelToken = dragWindow.getInputChannelToken();
                        dragInputToken = mDragState.getInputToken();
                    } else {
                        // Skip surface logic for a drag triggered by an AccessibilityAction
                        mDragState.broadcastDragStartedLocked(touchX, touchY);

                        // Timeout for the user to drop the content. We use the window token here
                        // since we need a stable object to lookup if we need to remove the
                        // timeout.
                        sendTimeoutMessage(MSG_DRAG_END_TIMEOUT, dragWindow.getToken(),
                                getAccessibilityManager().getRecommendedTimeoutMillis(
                                        A11Y_DRAG_TIMEOUT_DEFAULT_MS,
                                        AccessibilityManager.FLAG_CONTENT_CONTROLS));

                        return dragToken;
                    }
                } finally {
                    if (surface != null) {
                        try (final SurfaceControl.Transaction transaction =
                                mService.mTransactionFactory.get()) {
                            transaction.remove(surface);
                            transaction.apply();
                        }
                    }
                }
            }

            Objects.requireNonNull(dragInputToken, "Must have a valid dragInputToken here");
            boolean touchFocusTransferred = false;
            if (mService.mInputManager.waitForWindow(dragInputToken, DRAG_TIMEOUT_MS)) {
                touchFocusTransferred = mService.mInputManager.startDragAndDrop(
                        sourceInputChannelToken, dragInputToken);
            } else {
                Slog.wtf(TAG_WM, "Timed out waiting for the drag window to be "
                        + "known to input, token: " + dragInputToken);
            }

            synchronized (mService.mGlobalLock) {
                if (!touchFocusTransferred) {
                    Slog.e(TAG_WM, "Unable to transfer touch focus");
                    mDragState.closeLocked();
                    return null;
                }

                final SurfaceControl surfaceControl = mDragState.mSurfaceControl;
                mDragState.broadcastDragStartedLocked(touchX, touchY);
                if ((mDragState.mFlags & View.DRAG_FLAG_DISABLE_DEFAULT_POINTER_ICON) == 0) {
                    if ((touchSource & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE) {
                        InputManagerGlobal.getInstance().setPointerIcon(
                                PointerIcon.getSystemIcon(
                                        mService.mContext, PointerIcon.TYPE_GRABBING),
                                mDragState.mCurrentDisplayContent.getDisplayId(), touchDeviceId,
                                touchPointerId, mDragState.getInputToken());
                    }
                }
                // remember the thumb offsets for later
                mDragState.mThumbOffsetX = thumbCenterX;
                mDragState.mThumbOffsetY = thumbCenterY;

                // Make the surface visible at the proper location
                if (SHOW_LIGHT_TRANSACTIONS) {
                    Slog.i(TAG_WM, ">>> OPEN TRANSACTION performDrag");
                }

                final SurfaceControl.Transaction transaction = mDragState.mTransaction;
                if (surfaceControl != null && isLocalDrag(flags)) {
                    transaction.setSecure(surfaceControl, dragWindow.isSecure());
                }
                transaction.setAlpha(surfaceControl, mDragState.mStartDragAlpha);
                transaction.show(surfaceControl);
                displayContent.reparentToOverlay(transaction, surfaceControl);
                mDragState.updateDragSurfaceLocked(true /* keepHandling */,
                        displayContent.getDisplayId(), touchX, touchY);
                if (SHOW_LIGHT_TRANSACTIONS) {
                    Slog.i(TAG_WM, "<<< CLOSE TRANSACTION performDrag");
                }
            }
            return dragToken;    // success!
        } catch (RuntimeException e) {
            Slog.e(TAG_WM, "Exception while executing performDrag", e);
            if (createdDragState != null) {
                synchronized (mService.mGlobalLock) {
                    if (mDragState == createdDragState) {
                        Slog.d(TAG_WM, "Rolling back failed drag start due to exception");
                        mDragState.closeLocked();
                    }
                }
            }
            throw e;
        } finally {
            mCallback.get().postPerformDrag();
        }
    }

    /**
     * This is called from the drop target window that received ACTION_DROP
     * (see DragState#reportDropWindowLock()).
     */
    void reportDropResult(IWindow window, boolean consumed) {
        final DragWindow dropWindow = new DragWindow(mService, window.asBinder());
        if (DEBUG_DRAG) {
            Slog.d(TAG_WM, "Drop result=" + consumed + " reported by " + dropWindow.getName());
        }

        mCallback.get().preReportDropResult(window, consumed);
        try {
            synchronized (mService.mGlobalLock) {
                if (mDragState == null) {
                    // Most likely the drop recipient ANRed and we ended the drag
                    // out from under it.  Log the issue and move on.
                    Slog.w(TAG_WM, "Drop result given but no drag in progress");
                    return;
                }

                if (!dropWindow.isSameWindow(mDragState.mDropWindow)) {
                    // We're in a drag, but the wrong window has responded.
                    Slog.w(TAG_WM, "Invalid drop-result claim by " + dropWindow.getName());
                    throw new IllegalStateException("reportDropResult() by non-recipient");
                }

                // The right window has responded, even if it's no longer around,
                // so be sure to halt the timeout even if the later WindowState
                // lookup fails.
                mHandler.removeMessages(MSG_DRAG_END_TIMEOUT, dropWindow.getToken());

                if (!dropWindow.isValidWindow()) {
                    Slog.w(TAG_WM, "Bad result-reporting window " + dropWindow.getName());
                    return;  // !!! TODO: throw here?
                }

                // If the drop was not consumed by the target window, then check if it should be
                // consumed by the system unhandled drag listener
                if (!consumed && notifyUnhandledDrop(mDragState.mUnhandledDropEvent,
                        "window-drop")) {
                    // If the unhandled drag listener is notified, then defer ending the drag until
                    // the listener calls back
                    return;
                }

                final boolean relinquishDragSurfaceToDropTarget =
                        consumed && dropWindow.canInterceptGlobalDrag();
                final boolean isCrossWindowDrag =
                        !mDragState.mDragOriginWindow.isSameWindow(dropWindow);
                mDragState.endDragLocked(consumed, relinquishDragSurfaceToDropTarget);

                final Task droppedWindowTask = dropWindow.getTask();
                if (mGlobalDragListener != null && droppedWindowTask != null && consumed
                        && isCrossWindowDrag) {
                    try {
                        mGlobalDragListener.onCrossWindowDrop(droppedWindowTask.getTaskInfo());
                    } catch (RemoteException e) {
                        Slog.e(TAG_WM, "Failed to call global drag listener for cross-window "
                                + "drop", e);
                    }
                }
            }
        } finally {
            mCallback.get().postReportDropResult();
        }
    }

    /**
     * If the calling window's task should be hidden for the duration of the drag, this returns the
     * task id of the task (or -1 otherwise).
     */
    private int shouldMoveCallingTaskToBack(DragWindow dragWindow, int flags) {
        if ((flags & View.DRAG_FLAG_HIDE_CALLING_TASK_ON_DRAG_START) == 0) {
            // Not requested by the app
            return -1;
        }
        final Task callingTask = dragWindow.getTask();
        if (callingTask == null) {
            // Not an activity
            return -1;
        }
        return callingTask.mTaskId;
    }

    /** Returns whether a drag with the given flags is considered local to the source window. */
    private boolean isLocalDrag(int dragFlags) {
        return (dragFlags & (DRAG_FLAG_GLOBAL_SAME_APPLICATION | DRAG_FLAG_GLOBAL)) == 0;
    }

    /**
     * Notifies the unhandled drag listener if needed.
     * @return whether the listener was notified and subsequent drag completion should be deferred
     *         until the listener calls back
     */
    boolean notifyUnhandledDrop(DragEvent dropEvent, String reason) {
        final boolean shouldDelegateUnhandledDrag =
                (mDragState.mFlags & DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG) != 0;
        if (mGlobalDragListener == null
                || !shouldDelegateUnhandledDrag
                || isLocalDrag(mDragState.mFlags)) {
            // Skip if the flag is disabled, there is no unhandled-drag listener, or if this is a
            // purely local drag
            if (DEBUG_DRAG) Slog.d(TAG_WM, "Skipping unhandled listener "
                    + "(listener=" + mGlobalDragListener + ", flags=" + mDragState.mFlags + ")");
            return false;
        }
        final int traceCookie = new Random().nextInt();
        Trace.asyncTraceBegin(TRACE_TAG_WINDOW_MANAGER, "DragDropController#notifyUnhandledDrop",
                traceCookie);
        if (DEBUG_DRAG) Slog.d(TAG_WM, "Sending DROP to unhandled listener (" + reason + ")");
        try {
            // Schedule timeout for the unhandled drag listener to call back
            sendTimeoutMessage(MSG_UNHANDLED_DROP_LISTENER_TIMEOUT, null, DRAG_TIMEOUT_MS);
            mGlobalDragListener.onUnhandledDrop(dropEvent, new IUnhandledDragCallback.Stub() {
                @Override
                public void notifyUnhandledDropComplete(boolean consumedByListener) {
                    if (DEBUG_DRAG) Slog.d(TAG_WM, "Unhandled listener finished handling DROP");
                    synchronized (mService.mGlobalLock) {
                        onUnhandledDropCallback(consumedByListener);
                        Trace.asyncTraceEnd(TRACE_TAG_WINDOW_MANAGER,
                                "DragDropController#notifyUnhandledDrop", traceCookie);
                    }
                }
            });
            return true;
        } catch (RemoteException e) {
            Slog.e(TAG_WM, "Failed to call global drag listener for unhandled drop", e);
            return false;
        }
    }

    /**
     * Called when the unhandled drag listener has completed handling the drop
     * (if it was notififed).
     */
    @VisibleForTesting
    void onUnhandledDropCallback(boolean consumedByListener) {
        mHandler.removeMessages(MSG_UNHANDLED_DROP_LISTENER_TIMEOUT, null);
        // If handled, then the listeners assume responsibility of cleaning up the drag surface
        mDragState.mDragResult = consumedByListener;
        mDragState.mRelinquishDragSurfaceToDropTarget = consumedByListener;
        mDragState.closeLocked();
    }

    /**
     * Returns whether we are currently waiting for the unhandled drag listener to callback after
     * it was notified of an unhandled drag.
     */
    boolean hasPendingUnhandledDropCallback() {
        return mHandler.hasMessages(MSG_UNHANDLED_DROP_LISTENER_TIMEOUT);
    }

    void cancelDragAndDrop(IBinder dragToken, boolean skipAnimation) {
        if (DEBUG_DRAG) {
            Slog.d(TAG_WM, "cancelDragAndDrop");
        }

        mCallback.get().preCancelDragAndDrop(dragToken);
        try {
            synchronized (mService.mGlobalLock) {
                if (mDragState == null) {
                    Slog.w(TAG_WM, "cancelDragAndDrop() without prepareDrag()");
                    throw new IllegalStateException("cancelDragAndDrop() without prepareDrag()");
                }

                if (mDragState.mDragToken != dragToken) {
                    Slog.w(TAG_WM,
                            "cancelDragAndDrop() does not match prepareDrag()");
                    throw new IllegalStateException(
                            "cancelDragAndDrop() does not match prepareDrag()");
                }

                mDragState.mDragResult = false;
                mDragState.cancelDragLocked(skipAnimation);
            }
        } finally {
            mCallback.get().postCancelDragAndDrop();
        }
    }

    @VisibleForTesting
    void handleDisplayTopologyChange(DisplayTopology unused) {
        synchronized (mService.mGlobalLock) {
            if (mDragState == null) {
                return;
            }
            if (DEBUG_DRAG) {
                Slog.d(TAG_WM, "DisplayTopology changed, cancelling DragAndDrop");
            }
            cancelDragAndDrop(mDragState.mDragToken, true /* skipAnimation */);
        }
    }

    /**
     * Handles motion events.
     * @param keepHandling Whether if the drag operation is continuing or this is the last motion
     *          event.
     * @param displayId id of the display the X,Y coordinate is n.
     * @param newX X coordinate value in dp in the screen coordinate
     * @param newY Y coordinate value in dp in the screen coordinate
     */
    void handleMotionEvent(boolean keepHandling, int displayId, float newX, float newY) {
        synchronized (mService.mGlobalLock) {
            if (!dragDropActiveLocked()) {
                // The drag has ended but the clean-up message has not been processed by
                // window manager. Drop events that occur after this until window manager
                // has a chance to clean-up the input handle.
                return;
            }

            mDragState.updateDragSurfaceLocked(keepHandling, displayId, newX, newY);
        }
    }

    void dragRecipientEntered(IWindow window) {
        if (DEBUG_DRAG) {
            Slog.d(TAG_WM, "Drag into new candidate view @ " + window.asBinder());
        }
        mCallback.get().dragRecipientEntered(window);
    }

    void dragRecipientExited(IWindow window) {
        if (DEBUG_DRAG) {
            Slog.d(TAG_WM, "Drag from old candidate view @ " + window.asBinder());
        }
        mCallback.get().dragRecipientExited(window);
    }

    /**
     * Sends a message to the Handler managed by DragDropController.
     */
    void sendHandlerMessage(int what, Object arg) {
        mHandler.obtainMessage(what, arg).sendToTarget();
    }

    /**
     * Sends a timeout message to the Handler managed by DragDropController.
     */
    void sendTimeoutMessage(int what, Object arg, long timeoutMs) {
        mHandler.removeMessages(what, arg);
        final Message msg = mHandler.obtainMessage(what, arg);
        mHandler.sendMessageDelayed(msg, timeoutMs);
    }

    /**
     * Notifies the current drag state is closed.
     */
    void onDragStateClosedLocked(DragState dragState) {
        if (mDragState != dragState) {
            Slog.wtf(TAG_WM, "Unknown drag state is closed");
            return;
        }
        mDragState = null;
        mAccessibilityDragWindowToken = null;
        mAccessibilityDropWindowToken = null;
    }

    void reportDropWindow(IBinder inputChannelToken, float windowX, float windowY, float rawX,
                    float rawY, int metaState) {
        if (mDragState == null) {
            Slog.w(TAG_WM, "Drag state is closed.");
            return;
        }

        synchronized (mService.mGlobalLock) {
            mDragState.reportDropWindowLock(inputChannelToken, windowX, windowY, rawX, rawY,
                    metaState);
        }
    }

    boolean dropForAccessibility(IWindow window, float windowX, float windowY) {
        synchronized (mService.mGlobalLock) {
            if (mAccessibilityDropWindowToken == null) {
                Slog.w(TAG_WM, "dropForAccessibility: missing accessibility window token for "
                        + "accessibility drop");
                return false;
            }
            if (mAccessibilityDropWindowToken != window.asBinder()) {
                Slog.w(TAG_WM, "dropForAccessibility: accessibility window token mismatch");
                return false;
            }

            final boolean isA11yEnabled = getAccessibilityManager().isEnabled();
            if (!dragDropActiveLocked()) {
                return false;
            }
            if (mDragState.isAccessibilityDragDrop() && isA11yEnabled) {
                final DragWindow dropWindow = new DragWindow(mService, window.asBinder());
                if (!mDragState.isWindowNotified(dropWindow)) {
                    return false;
                }
                final Point offset = dropWindow.getWindowOffset();
                return mDragState.reportDropWindowLock(dropWindow.getInputChannelToken(), windowX,
                        windowY, offset.x, offset.y, mDragState.mMetaState);
            }
            return false;
        }
    }

    AccessibilityManager getAccessibilityManager() {
        return (AccessibilityManager) mService.mContext.getSystemService(
                Context.ACCESSIBILITY_SERVICE);
    }

    private class DragHandler extends Handler {
        /**
         * Lock for window manager.
         */
        private final WindowManagerService mService;

        DragHandler(WindowManagerService service, Looper looper) {
            super(looper);
            mService = service;
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_DRAG_END_TIMEOUT: {
                    final DragWindow dragWindow = new DragWindow(mService, (IBinder) msg.obj);
                    if (DEBUG_DRAG) {
                        Slog.w(TAG_WM, "Timeout ending drag to win " + dragWindow.getName());
                    }

                    synchronized (mService.mGlobalLock) {
                        // !!! TODO: ANR the drag-receiving app
                        if (mDragState != null) {
                            mDragState.endDragLocked(false /* consumed */,
                                    false /* relinquishDragSurfaceToDropTarget */);
                        }
                    }
                    break;
                }

                case MSG_TEAR_DOWN_DRAG_AND_DROP_INPUT: {
                    if (DEBUG_DRAG)
                        Slog.d(TAG_WM, "Drag ending; tearing down input channel");
                    final DragState.InputInterceptor interceptor =
                            (DragState.InputInterceptor) msg.obj;
                    if (interceptor == null) return;
                    synchronized (mService.mGlobalLock) {
                        interceptor.tearDown();
                    }
                    break;
                }

                case MSG_ANIMATION_END: {
                    synchronized (mService.mGlobalLock) {
                        if (mDragState == null) {
                            Slog.wtf(TAG_WM, "mDragState unexpectedly became null while " +
                                    "playing animation");
                            return;
                        }
                        mDragState.closeLocked();
                    }
                    break;
                }

                case MSG_REMOVE_DRAG_SURFACE_TIMEOUT: {
                    synchronized (mService.mGlobalLock) {
                        mService.mTransactionFactory.get().remove((SurfaceControl) msg.obj).apply();
                    }
                    break;
                }

                case MSG_UNHANDLED_DROP_LISTENER_TIMEOUT: {
                    synchronized (mService.mGlobalLock) {
                        onUnhandledDropCallback(false /* consumedByListener */);
                    }
                    break;
                }
            }
        }
    }
}
