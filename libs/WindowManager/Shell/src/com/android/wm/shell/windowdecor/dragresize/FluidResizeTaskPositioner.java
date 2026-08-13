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

package com.android.wm.shell.windowdecor.dragresize;

import static android.view.WindowManager.TRANSIT_CHANGE;

import static com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW;
import static com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW;
import static com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_RESIZE_WINDOW;
import static com.android.wm.shell.desktopmode.DesktopModeEventLogger.getInputMethodType;

import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.view.Surface;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerTransaction;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.jank.Cuj;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod;
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.WindowDecoration;
import com.android.wm.shell.windowdecor.WindowDecorationWrapper;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * A task positioner that resizes/relocates task contents as it is dragged.
 * Utilizes {@link DragPositioningCallbackUtility} to determine new task bounds.
 *
 * This positioner applies the final bounds after a resize or drag using a shell transition in order
 * to utilize the startAnimation callback to set the final task position and crop. In most cases,
 * the transition will be aborted since the final bounds are usually the same bounds set in the
 * final {@link #onDragPositioningMove} call. In this case, the cropping and positioning would be
 * set by {@link WindowDecoration#relayout} due to the final bounds change; however, it is important
 * that we send the final shell transition since we still utilize the {@link #onTransitionConsumed}
 * callback.
 */
public class FluidResizeTaskPositioner implements TaskPositioner, Transitions.TransitionHandler {
    // Timeout used for resize and drag CUJs, this is longer than the default timeout to avoid
    // timing out in the middle of a resize or drag action.
    private static final long LONG_CUJ_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(10L);
    private final ShellTaskOrganizer mTaskOrganizer;
    private final Transitions mTransitions;
    private final WindowDecorationWrapper mWindowDecoration;
    private final Supplier<SurfaceControl.Transaction> mTransactionSupplier;
    private final InteractionJankMonitor mInteractionJankMonitor;
    private DisplayController mDisplayController;
    private ArrayList<DragPositioningCallbackUtility.DragEventListener> mDragEventListeners =
            new ArrayList<>();
    private final Rect mStableBounds = new Rect();
    private final Rect mTaskBoundsAtDragStart = new Rect();
    private final PointF mRepositionStartPoint = new PointF();
    private final DragPositioningCallbackUtility.ChangeBoundsResult mChangeBoundsResult =
            new DragPositioningCallbackUtility.ChangeBoundsResult();
    private final DragPositioningCallback.OnDragPositioningResult mOnDragPositioningResult =
            new DragPositioningCallback.OnDragPositioningResult();
    private final DesktopState mDesktopState;
    private ResizeTrigger mResizeTrigger;
    private InputMethod mInputMethod;
    private boolean mHasDragResized;
    private boolean mHasDragPositioningMoved;
    private boolean mIsResizingOrAnimatingResize;
    private int mCtrlType;
    @Nullable private IBinder mDragResizeEndTransition;
    @Surface.Rotation private int mRotation;
    private int mStartDisplayId;
    @ShellMainThread
    private final Handler mHandler;

    public FluidResizeTaskPositioner(ShellTaskOrganizer taskOrganizer, Transitions transitions,
            WindowDecorationWrapper windowDecoration, DisplayController displayController,
            DesktopState desktopState, InteractionJankMonitor interactionJankMonitor,
            @ShellMainThread Handler handler) {
        this(taskOrganizer, transitions, windowDecoration, displayController,
                SurfaceControl.Transaction::new, desktopState, interactionJankMonitor, handler);
    }

    public FluidResizeTaskPositioner(ShellTaskOrganizer taskOrganizer,
            Transitions transitions,
            WindowDecorationWrapper windowDecoration,
            DisplayController displayController,
            Supplier<SurfaceControl.Transaction> supplier,
            DesktopState desktopState, InteractionJankMonitor interactionJankMonitor,
            @ShellMainThread Handler handler) {
        mTaskOrganizer = taskOrganizer;
        mTransitions = transitions;
        mWindowDecoration = windowDecoration;
        mDisplayController = displayController;
        mTransactionSupplier = supplier;
        mDesktopState = desktopState;
        mInteractionJankMonitor = interactionJankMonitor;
        mHandler = handler;
    }

    @Override
    public Rect onDragPositioningStart(@CtrlType int ctrlType, int displayId, float x, float y,
            @InputMethodType int inputMethodType) {
        mCtrlType = ctrlType;
        mStartDisplayId = displayId;
        mTaskBoundsAtDragStart.set(
                mWindowDecoration.getTaskInfo().configuration.windowConfiguration.getBounds());
        mRepositionStartPoint.set(x, y);
        mHasDragPositioningMoved = false;
        if (isResizing()) {
            mResizeTrigger = (mCtrlType == CTRL_TYPE_BOTTOM
                    || mCtrlType == CTRL_TYPE_TOP
                    || mCtrlType == CTRL_TYPE_RIGHT
                    || mCtrlType == CTRL_TYPE_LEFT)
                    ? ResizeTrigger.EDGE : ResizeTrigger.CORNER;
            mInputMethod = getInputMethodType(inputMethodType);
            for (DragPositioningCallbackUtility.DragEventListener listener : mDragEventListeners) {
                listener.onDragResizeStarted(
                        mWindowDecoration.getTaskInfo().taskId,
                        mResizeTrigger,
                        mInputMethod,
                        new Rect(mTaskBoundsAtDragStart));
            }
            // Capture CUJ for re-sizing window in DW mode.
            final InteractionJankMonitor.Configuration.Builder builder =
                    createLongTimeoutJankConfigBuilder(CUJ_DESKTOP_MODE_RESIZE_WINDOW);
            if (builder != null) {
                mInteractionJankMonitor.begin(builder);
            }
        }
        mOnDragPositioningResult.repositionTaskBounds.set(mTaskBoundsAtDragStart);
        int rotation = mWindowDecoration
                .getTaskInfo().configuration.windowConfiguration.getDisplayRotation();
        if (mStableBounds.isEmpty() || mRotation != rotation) {
            mRotation = rotation;
            mDisplayController.getDisplayLayout(mWindowDecoration.getDisplay().getDisplayId())
                    .getStableBounds(mStableBounds);
        }
        return new Rect(mOnDragPositioningResult.repositionTaskBounds);
    }

    @Override
    public DragPositioningCallback.OnDragPositioningResult onDragPositioningMove(
            int displayId, float x, float y) {
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        PointF delta = DragPositioningCallbackUtility.calculateDelta(x, y, mRepositionStartPoint);
        DragPositioningCallbackUtility.changeBounds(mCtrlType,
                mOnDragPositioningResult.repositionTaskBounds,
                mTaskBoundsAtDragStart, mStableBounds, delta, mDisplayController, mWindowDecoration,
                mDesktopState.canEnterDesktopMode(), mChangeBoundsResult);
        if (isResizing() && mChangeBoundsResult.boundsChanged) {
            // The task is being resized, send the |dragResizing| hint to core with the first
            // bounds-change wct.
            if (!mHasDragResized) {
                for (DragPositioningCallbackUtility.DragEventListener listener :
                        mDragEventListeners) {
                    listener.onDragMove(mWindowDecoration.getTaskInfo().taskId);
                }
                // This is the first bounds change since drag resize operation started.
                wct.setDragResizing(mWindowDecoration.getTaskInfo().token, true /* dragResizing */);
            }
            wct.setBounds(mWindowDecoration.getTaskInfo().token,
                    mOnDragPositioningResult.repositionTaskBounds);
            mTaskOrganizer.applyTransaction(wct);
            mHasDragResized = true;
            mIsResizingOrAnimatingResize = true;
        } else if (mCtrlType == CTRL_TYPE_UNDEFINED) {
            if (!mHasDragPositioningMoved) {
                // Begin window drag CUJ instrumentation only when drag position moves.
                final InteractionJankMonitor.Configuration.Builder dragBuilder =
                        createLongTimeoutJankConfigBuilder(CUJ_DESKTOP_MODE_DRAG_WINDOW);
                if (dragBuilder != null) {
                    mInteractionJankMonitor.begin(dragBuilder);
                }
                final InteractionJankMonitor.Configuration.Builder crossDisplayBuilder =
                        createLongTimeoutJankConfigBuilder(
                                CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW);
                if (crossDisplayBuilder != null) {
                    mInteractionJankMonitor.begin(crossDisplayBuilder);
                }
                mHasDragPositioningMoved = true;
            }
            final SurfaceControl.Transaction t = mTransactionSupplier.get();
            DragPositioningCallbackUtility.setPositionOnDrag(mWindowDecoration,
                    mOnDragPositioningResult.repositionTaskBounds, mTaskBoundsAtDragStart,
                    mRepositionStartPoint, t, x, y);
            t.apply();
        }
        mOnDragPositioningResult.violatingSizeConstraints =
                mChangeBoundsResult.violatingSizeConstraints;
        return mOnDragPositioningResult;
    }

    @Override
    public Rect onDragPositioningEnd(int displayId, float x, float y) {
        // Reset violatingSizeConstraints at the end of the drag
        mOnDragPositioningResult.violatingSizeConstraints = false;

        // If task has been resized or task was dragged into area outside of
        // mDisallowedAreaForEndBounds, apply WCT to finish it.
        if (isResizing() && mHasDragResized) {
            final WindowContainerTransaction wct = new WindowContainerTransaction();
            wct.setDragResizing(mWindowDecoration.getTaskInfo().token, false /* dragResizing */);
            PointF delta = DragPositioningCallbackUtility.calculateDelta(x, y,
                    mRepositionStartPoint);
            DragPositioningCallbackUtility.changeBounds(mCtrlType,
                    mOnDragPositioningResult.repositionTaskBounds,
                    mTaskBoundsAtDragStart, mStableBounds, delta, mDisplayController,
                    mWindowDecoration, mDesktopState.canEnterDesktopMode(), mChangeBoundsResult);
            if (mChangeBoundsResult.boundsChanged) {
                wct.setBounds(mWindowDecoration.getTaskInfo().token,
                        mOnDragPositioningResult.repositionTaskBounds);
            }
            mDragResizeEndTransition = mTransitions.startTransition(TRANSIT_CHANGE, wct, this);
        } else if (mCtrlType == CTRL_TYPE_UNDEFINED) {
            DragPositioningCallbackUtility.updateTaskBounds(
                    mOnDragPositioningResult.repositionTaskBounds, mTaskBoundsAtDragStart,
                    mRepositionStartPoint, x, y);
            if (mStartDisplayId != displayId) {
                mInteractionJankMonitor.end(CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW);
                mInteractionJankMonitor.cancel(CUJ_DESKTOP_MODE_DRAG_WINDOW);
            } else {
                mInteractionJankMonitor.end(CUJ_DESKTOP_MODE_DRAG_WINDOW);
                mInteractionJankMonitor.cancel(CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW);
            }
        }

        mTaskBoundsAtDragStart.setEmpty();
        mRepositionStartPoint.set(0, 0);
        mCtrlType = CTRL_TYPE_UNDEFINED;
        mHasDragResized = false;
        mHasDragPositioningMoved = false;
        return new Rect(mOnDragPositioningResult.repositionTaskBounds);
    }

    @Override
    public void onDragCancelled() {
        if (isResizing()) {
            for (DragPositioningCallbackUtility.DragEventListener listener : mDragEventListeners) {
                listener.onDragResizeEnded(
                        mWindowDecoration.getTaskInfo().taskId,
                        mResizeTrigger,
                        mInputMethod,
                        new Rect(mTaskBoundsAtDragStart));
            }
            if (mHasDragResized) {
                final WindowContainerTransaction wct = new WindowContainerTransaction();
                wct.setDragResizing(mWindowDecoration.getTaskInfo().token,
                        false /* dragResizing */);
                wct.setBounds(mWindowDecoration.getTaskInfo().token, mTaskBoundsAtDragStart);
                mTaskOrganizer.applyTransaction(wct);
            }
            mInteractionJankMonitor.cancel(CUJ_DESKTOP_MODE_RESIZE_WINDOW);
        } else if (mHasDragPositioningMoved) {
            final SurfaceControl.Transaction t = mTransactionSupplier.get();
            t.setPosition(mWindowDecoration.getTaskSurface(),
                    mTaskBoundsAtDragStart.left, mTaskBoundsAtDragStart.top);
            t.apply();
            mInteractionJankMonitor.cancel(CUJ_DESKTOP_MODE_DRAG_WINDOW);
            mInteractionJankMonitor.cancel(CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW);
        }
        mTaskBoundsAtDragStart.setEmpty();
        mRepositionStartPoint.set(0, 0);
        mCtrlType = CTRL_TYPE_UNDEFINED;
        mHasDragResized = false;
        mHasDragPositioningMoved = false;
        mIsResizingOrAnimatingResize = false;
    }

    @Override
    public void close() {}

    private boolean isResizing() {
        return (mCtrlType & CTRL_TYPE_TOP) != 0 || (mCtrlType & CTRL_TYPE_BOTTOM) != 0
                || (mCtrlType & CTRL_TYPE_LEFT) != 0 || (mCtrlType & CTRL_TYPE_RIGHT) != 0;
    }

    @Nullable
    private InteractionJankMonitor.Configuration.Builder createLongTimeoutJankConfigBuilder(
            @Cuj.CujType int cujType) {
        return mWindowDecoration.createJankConfigBuilder(cujType, LONG_CUJ_TIMEOUT_MS, mHandler);
    }

    @Override
    public boolean startAnimation(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction,
            @NonNull Transitions.TransitionFinishCallback finishCallback) {
        for (TransitionInfo.Change change: info.getChanges()) {
            final SurfaceControl sc = change.getLeash();
            final Rect endBounds = change.getEndAbsBounds();
            final Point endPosition = change.getEndRelOffset();
            startTransaction.setWindowCrop(sc, endBounds.width(), endBounds.height())
                    .setPosition(sc, endPosition.x, endPosition.y);
            finishTransaction.setWindowCrop(sc, endBounds.width(), endBounds.height())
                    .setPosition(sc, endPosition.x, endPosition.y);
        }

        startTransaction.apply();
        if (transition.equals(mDragResizeEndTransition)) {
            mIsResizingOrAnimatingResize = false;
            mDragResizeEndTransition = null;
        }
        finishCallback.onTransitionFinished(null);
        // This is only called when drag resize ends as the class is working as the transition
        // handler of the drag resize end event only.
        mInteractionJankMonitor.end(CUJ_DESKTOP_MODE_RESIZE_WINDOW);
        return true;
    }

    /**
     * We should never reach this as this handler's transitions are only started from shell
     * explicitly.
     */
    @Nullable
    @Override
    public WindowContainerTransaction handleRequest(@NonNull IBinder transition,
            @NonNull TransitionRequestInfo request) {
        return null;
    }

    @Override
    public void onTransitionConsumed(@NonNull IBinder transition, boolean aborted,
            @Nullable SurfaceControl.Transaction finishTransaction) {
        if (transition.equals(mDragResizeEndTransition)) {
            mIsResizingOrAnimatingResize = false;
            mDragResizeEndTransition = null;
            mInteractionJankMonitor.end(CUJ_DESKTOP_MODE_RESIZE_WINDOW);
        }
    }

    @Override
    public boolean isResizingOrAnimating() {
        return mIsResizingOrAnimatingResize;
    }

    @Override
    public void addDragEventListener(
            DragPositioningCallbackUtility.DragEventListener dragEventListener) {
        mDragEventListeners.add(dragEventListener);
    }

    @Override
    public void removeDragEventListener(
            DragPositioningCallbackUtility.DragEventListener dragEventListener) {
        mDragEventListeners.remove(dragEventListener);
    }
}
