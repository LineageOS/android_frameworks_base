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

import android.annotation.BinderThread;
import android.annotation.Nullable;
import android.os.IBinder;
import android.util.ArrayMap;
import android.util.Pair;
import android.util.Slog;
import android.view.IWindow;
import android.view.SurfaceControl;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Makes the transaction of drawing the client window and the one of drawing the window decoration
 * get applied at the same time.
 */
class DragResizingSynchronizer {
    private static final String TAG = "DragResizingSynchronizer";

    // How long to wait both callers (i.e., the client and the window decoration) for providing
    // their transaction of drawing the frame in milliseconds.
    private static final long SYNC_TIMEOUT = 200;

    private final Object mLock = new Object();
    private final WindowManagerService mWmService;

    /**
     * Mapping from a {@link Task} to its main {@link WindowState window} in syncing.
     */
    @GuardedBy("mWmService.mGlobalLock")
    private final ArrayMap<Task, WindowState> mTaskMainWindowMap = new ArrayMap<>();

    /** Mapping from a window binder to a list of on-frame-prepared callbacks. */
    @GuardedBy("mLock")
    private final ArrayMap<IBinder, DragResizingFrame> mWindowDragResizingFrameMap =
            new ArrayMap<>();

    /** Mapping from a window binder to a list of on-frame-prepared callbacks. */
    @GuardedBy("mLock")
    private final ArrayMap<IBinder, ArrayList<Pair<Integer, Predicate<Integer>>>>
            mOnFramePreparedCallbacks = new ArrayMap<>();

    DragResizingSynchronizer(WindowManagerService wms) {
        mWmService = wms;
    }

    void startSyncing(Task task, WindowState win) {
        mTaskMainWindowMap.put(task, win);
    }

    private WindowState getMainWindow(WindowContainer<?> wc) {
        for (int i = mTaskMainWindowMap.size() - 1; i >= 0; i--) {
            final WindowState win = mTaskMainWindowMap.valueAt(i);
            if (win.isDescendantOf(wc)) {
                return win;
            }
        }
        return null;
    }

    /**
     * Waits for the client of the main window of the given window container to start processing a
     * frame. When it happens, callback will be called and will supply a seqId, so the caller can
     * ask the window decoration to draw for the same frame in parallel. When both parties are
     * drawn, the transactions will be merged and applied. If a frame (seqId) is skipped by the
     * client, the corresponding callback will be skipped as well. If the client is not requested to
     * prepare a frame for drag-resizing, the callback will be called immediately with seqId=0.
     *
     * @param wc The window container which contains the main window to be synchronized.
     * @param callback The callback which will be called when the client starts to process a frame.
     * @see #onClientWindowDrawn(IWindow, SurfaceControl.Transaction, int)
     * @see #onWindowDecorationDrawn(WindowContainer, int, SurfaceControl.Transaction)
     */
    void waitForWindowFramePrepared(WindowContainer<?> wc, Consumer<Integer> callback) {
        final WindowState win = getMainWindow(wc);
        if (win == null || !win.isDragResizingFrameRequested()) {
            // Normal case when the container doesn't have a window requested to synchronize with
            // drag-resizing.
            callback.accept(0);
            return;
        }
        final int requestedSeqId = win.mSyncSeqId;
        // The requestedSeqId is the mSyncSeqId when this method is called; The preparedSeqId is the
        // seqId that the client is processing. The client might skip some requestedSeqId when the
        // request is too frequent to the client.
        final IBinder window = win.mClient.asBinder();
        addOnFramePreparedCallback(window, requestedSeqId, preparedSeqId -> {
            synchronized (mLock) {
                if (mWindowDragResizingFrameMap.get(window) != null) {
                    // The previous DragResizingFrame is still in progress. Don't start a new one.
                    return false;
                }
                final DragResizingFrame frame = new DragResizingFrame(window, preparedSeqId);
                mWindowDragResizingFrameMap.put(window, frame);
                mWmService.mH.postDelayed(() -> {
                    synchronized (mLock) {
                        if (frame.isWaitingForTransactions()) {
                            Slog.w(TAG, "Timeout waiting for transactions. frame=" + frame);
                            frame.applyTransactions();
                            frame.stopWaiting();
                            mWindowDragResizingFrameMap.remove(window);
                            removeOnFramePreparedCallback(window, preparedSeqId);
                        }
                    }
                }, SYNC_TIMEOUT);
            }
            callback.accept(preparedSeqId);
            return true;
        });
    }

    /**
     * Adds a callback which will be called when a frame of the given seqId is starting to be
     * prepared.
     *
     * @param window The window which owns the frame.
     * @param seqId The sequence ID of the frame.
     * @param callback A {@link Predicate} which will be called when the frame is starting to be
     *                 prepared. If it returns {@code true}, the frame should continue to be
     *                 processed; {@code false} otherwise.
     */
    private void addOnFramePreparedCallback(
            IBinder window, int seqId, Predicate<Integer> callback) {
        synchronized (mLock) {
            mOnFramePreparedCallbacks.computeIfAbsent(
                    window, k -> new ArrayList<>()).add(new Pair<>(seqId, callback));
        }
    }

    /**
     * Removes callbacks added via {@link #addOnFramePreparedCallback(IBinder, int, Predicate)} that
     * the associated seqIds are smaller than or equal to the given one.
     *
     * @param window The window which owns the frame.
     * @param seqId The sequence ID of the frame associated to the callback.
     */
    private void removeOnFramePreparedCallback(IBinder window, int seqId) {
        final ArrayList<Pair<Integer, Predicate<Integer>>> list =
                mOnFramePreparedCallbacks.get(window);
        if (list == null || list.isEmpty()) {
            return;
        }
        while (list.getFirst().first <= seqId) {
            list.removeFirst();
            if (list.isEmpty()) {
                mOnFramePreparedCallbacks.remove(window);
                return;
            }
        }
    }

    /**
     * Called from the client when it is starting to process a frame (without holding the WM lock).
     *
     * @param session The session of the window.
     * @param client The client window.
     * @param seqId The sequence ID of the frame.
     * @return {@code true} if the client can continue processing the frame; {@code false}
     *         otherwise (usually means the WM is still waiting for the window decoration).
     */
    @BinderThread
    boolean onFramePrepared(Session session, IWindow client, int seqId) {
        final IBinder window = client.asBinder();
        final ArrayList<Pair<Integer, Predicate<Integer>>> list;
        Pair<Integer, Predicate<Integer>> pair = null;
        boolean canProceed = true;
        synchronized (mLock) {
            list = mOnFramePreparedCallbacks.get(window);
            if (list == null || list.isEmpty()) {
                return true;
            }
            for (int i = list.size() - 1; i >= 0; i--) {
                pair = list.get(i);
                if (pair.first > seqId) {
                    continue;
                } else {
                    if (pair != null) {
                        canProceed = pair.second.test(seqId);
                    }
                    break;
                }
            }
        }
        // Call win.onFramePrepared(seqId) from another thread to avoid blocking the caller while
        // waiting for mGlobalLock.
        mWmService.mH.post(() -> {
            synchronized (mWmService.mGlobalLock) {
                final WindowState win = mWmService.windowForClient(session, window);
                if (win == null) {
                    return;
                }
                win.onFramePrepared(seqId);
            }
        });
        return canProceed;
    }

    /**
     * Called from the client when it finishes drawing a window (without holding the WM lock).
     *
     * @param client The client window.
     * @param postDrawTransaction The transaction associated with the drawn frame.
     * @param seqId The sequence ID of the frame.
     * @return {@code true} if the postDrawTransaction will be handled by the callback.
     */
    @BinderThread
    boolean onClientWindowDrawn(
            IWindow client, @Nullable SurfaceControl.Transaction postDrawTransaction, int seqId) {
        if (postDrawTransaction == null) {
            return false;
        }
        synchronized (mLock) {
            final DragResizingFrame frame = mWindowDragResizingFrameMap.get(client.asBinder());
            if (frame == null || !frame.isWaitingForTransactions()) {
                // Normal case when there is no drag-resizing.
                return false;
            }
            if (seqId < frame.getSeqId()) {
                // This might happen if drag-resizing starts right before the client is reporting
                // drawn.
                return false;
            }
            setOrApplyTransaction(frame, DragResizingFrame.CLIENT, seqId, postDrawTransaction);
        }
        return true;
    }

    /**
     * Called when the window decoration is drawn.
     *
     * @param wc The window container associated with the window decoration. It should be the same
     *           as the one passed to {@link #waitForWindowFramePrepared(WindowContainer, Consumer)}
     * @param seqId The sequence ID of the frame of the window decoration is drawn.
     * @param t The transaction associated with the drawn frame.
     * @see android.window.WindowContainerTransaction#setWindowDecorationTransaction
     */
    void onWindowDecorationDrawn(WindowContainer<?> wc, int seqId, SurfaceControl.Transaction t) {
        final WindowState win = getMainWindow(wc);
        if (win == null) {
            Slog.w(TAG, "onWindowDecorationDrawn with seqId=" + seqId
                    + " is called while the target window doesn't exist.");
            t.apply();
            return;
        }
        synchronized (mLock) {
            final DragResizingFrame frame = mWindowDragResizingFrameMap.get(win.mClient.asBinder());
            setOrApplyTransaction(frame, DragResizingFrame.DECOR, seqId, t);
        }
    }

    /**
     * Sets the transaction to the {@link DragResizingFrame}. If the transactions from both callers
     * are set, the transactions will be merged and applied.
     *
     * @param caller The one which sets the transaction.
     * @param seqId The seqId of the frame drawn by the caller.
     * @param t The transaction to be applied when both callers provide such.
     */
    private void setOrApplyTransaction(
            DragResizingFrame frame, int caller, int seqId, SurfaceControl.Transaction t) {
        if (frame == null || !frame.isWaitingForTransactions()) {
            Slog.w(TAG, DragResizingFrame.callerToString(caller)
                    + " is sending a transaction of seqId=" + seqId
                    + " while no frame is waiting for transactions");
            t.apply();
            return;
        }
        final int frameId = frame.getSeqId();
        if (frameId > seqId) {
            Slog.w(TAG, DragResizingFrame.callerToString(caller)
                    + " is sending a stale transaction of seqId=" + seqId
                    + " while the frame is now waiting for seqId=" + frameId);
            t.apply();
        } else if (frame.setTransaction(caller, t)) {
            final IBinder window = frame.getWindow();
            frame.stopWaiting();
            if (window != null) {
                mWindowDragResizingFrameMap.remove(window);
                removeOnFramePreparedCallback(window, frameId);
            }
        }
    }

    void onWindowRemoved(WindowState win) {
        for (int i = mTaskMainWindowMap.size() - 1; i >= 0; i--) {
            if (mTaskMainWindowMap.valueAt(i) == win) {
                mTaskMainWindowMap.removeAt(i);
            }
        }
    }

    static boolean shouldSynchronizeWithDragResizing(Task task, WindowState win) {
        if (!com.android.window.flags.Flags.perfectEdge()) {
            return false;
        }
        if (task == null) {
            return false;
        }
        if (win == null || win != task.getTopFullscreenMainWindow()) {
            return false;
        }
        return win.getBounds().equals(task.getBounds());
    }
}
