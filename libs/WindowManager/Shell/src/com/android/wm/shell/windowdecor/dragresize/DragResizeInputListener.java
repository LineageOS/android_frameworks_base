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

import static android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;

import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_BOTTOM;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_LEFT;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_RIGHT;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.CTRL_TYPE_TOP;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility.getInputMethodFromMotionEvent;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.isEdgeResizePermitted;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.isEventFromTouchscreen;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.drawable.Drawable;
import android.hardware.input.InputManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.SparseArray;
import android.view.Choreographer;
import android.view.ContextThemeWrapper;
import android.view.IWindowSession;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInputChannelParams;
import android.window.InputTransferToken;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;
import com.android.window.flags.Flags;
import com.android.wm.shell.R;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.annotations.ShellBackgroundThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.windowdecor.DragDetector;
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback.OnDragPositioningResult;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * An input event listener registered to InputDispatcher to receive input events on task edges and
 * corners. Converts them to drag resize requests.
 * Task edges are for resizing with a mouse.
 * Task corners are for resizing with touch input.
 */
public class DragResizeInputListener implements AutoCloseable {
    private static final String TAG = "DragResizeInputListener";
    private final IWindowSession mWindowSession;

    private final int mDisplayId;

    @VisibleForTesting
    final IBinder mClientToken;

    private final SurfaceControl mDecorationSurface;
    private @Nullable TaskResizeInputEventReceiver mInputEventReceiver;

    private final Context mContext;
    private final @ShellBackgroundThread ShellExecutor mBgExecutor;
    private final Handler mHandler;
    private final Choreographer mChoreographer;
    private final DragPositioningCallback mDragPositioningCallback;
    private final Region mTouchRegion = new Region();
    private final List<Runnable> mOnInitializedCallbacks = new ArrayList<>();

    private final Runnable mInitInputChannels;
    private boolean mClosed = false;

    public DragResizeInputListener(
            Context context,
            IWindowSession windowSession,
            @ShellMainThread ShellExecutor mainExecutor,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            Handler handler,
            Choreographer choreographer,
            int displayId,
            SurfaceControl decorationSurface,
            DragPositioningCallback callback,
            Supplier<SurfaceControl.Builder> surfaceControlBuilderSupplier,
            Consumer<MotionEvent> preDragEventConduit) {
        this(context, windowSession, mainExecutor, bgExecutor,
                handler, choreographer, displayId, decorationSurface, callback,
                surfaceControlBuilderSupplier, preDragEventConduit,
                null /* onInputEventReceiverDisposed */, null /* onReceiverCreated */);
    }

    @VisibleForTesting
    DragResizeInputListener(
            Context context,
            IWindowSession windowSession,
            @ShellMainThread ShellExecutor mainExecutor,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            Handler handler,
            Choreographer choreographer,
            int displayId,
            SurfaceControl decorationSurface,
            DragPositioningCallback callback,
            Supplier<SurfaceControl.Builder> surfaceControlBuilderSupplier,
            Consumer<MotionEvent> preDragEventConduit,
            @Nullable Runnable onInputEventReceiverDisposed,
            @Nullable Consumer<InputEventReceiver> onReceiverCreated) {
        mContext = context;
        mWindowSession = windowSession;
        mBgExecutor = bgExecutor;
        mHandler = handler;
        mChoreographer = choreographer;
        mDisplayId = displayId;
        // Creates a new SurfaceControl pointing the same underlying surface with decorationSurface
        // to ensure that mDecorationSurface will not be released while it's used on the background
        // thread. Note that the empty name will be overridden by the next copyFrom call.
        mDecorationSurface = surfaceControlBuilderSupplier.get().setName("").build();
        mDecorationSurface.copyFrom(decorationSurface, "DragResizeInputListener");
        mDragPositioningCallback = callback;
        mClientToken = new Binder();

        // Setting up the input channel for the resize listener requires a blocking binder call, so
        // it's moved to a bg thread to keep the shell.main thread free.
        // The input event receiver must be created back in the shell.main thread though because
        // its geometry and util methods are updated/queried from the shell.main thread.
        mInitInputChannels = () -> {
            final InputChannel channel =
                    setUpInputChannel(mDisplayId, mWindowSession, mDecorationSurface, mClientToken);
            mainExecutor.execute(() -> {
                if (mClosed) {
                    channel.dispose();
                    return;
                }
                Trace.beginSection("DragResizeInputListener#ctor-initReceiver");
                mInputEventReceiver = new TaskResizeInputEventReceiver(
                        mContext,
                        channel,
                        mDragPositioningCallback,
                        mHandler,
                        mChoreographer,
                        preDragEventConduit,
                        onInputEventReceiverDisposed);
                mInputEventReceiver.setTouchSlop(
                        ViewConfiguration.get(mContext).getScaledTouchSlop());
                for (Runnable initCallback : mOnInitializedCallbacks) {
                    initCallback.run();
                }
                mOnInitializedCallbacks.clear();
                if (onReceiverCreated != null) {
                    onReceiverCreated.accept(mInputEventReceiver);
                }
                Trace.endSection();
            });
        };
        bgExecutor.execute(mInitInputChannels);
    }

    /**
     * Registers a callback to be invoked when the input listener has finished initializing. If
     * already finished, the callback will be invoked immediately.
     */
    public void addInitializedCallback(Runnable onReady) {
        if (mInputEventReceiver != null) {
            onReady.run();
            return;
        }
        mOnInitializedCallbacks.add(onReady);
    }

    @ShellBackgroundThread
    private static InputChannel setUpInputChannel(
            int displayId,
            @NonNull IWindowSession windowSession,
            @NonNull SurfaceControl decorationSurface,
            @NonNull IBinder clientToken) {
        Trace.beginSection("DragResizeInputListener#setUpInputChannels");
        InputChannel inputChannel;
        final InputTransferToken inputTransferToken = new InputTransferToken();
        try {
            final WindowInputChannelParams params = new WindowInputChannelParams();
            params.displayId = displayId;
            params.surface = decorationSurface;
            params.clientToken = clientToken;
            params.inputTransferToken = inputTransferToken;
            params.type = TYPE_APPLICATION;
            params.flags = FLAG_NOT_FOCUSABLE;
            params.privateFlags = PRIVATE_FLAG_TRUSTED_OVERLAY;
            params.inputHandleName = TAG + " of " + decorationSurface;
            inputChannel = windowSession.grantInputChannel(params);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        Trace.endSection();
        return inputChannel;
    }

    /**
     * Updates the geometry (the touch region) of this drag resize handler.
     *
     * @param incomingGeometry The geometry update to apply for this task's drag resize regions.
     * @param touchSlop        The distance in pixels user has to drag with touch for it to register
     *                         as a resize action.
     * @return whether the geometry has changed or not
     */
    public boolean setGeometry(@NonNull DragResizeWindowGeometry incomingGeometry, int touchSlop) {
        DragResizeWindowGeometry geometry = mInputEventReceiver.getGeometry();
        if (incomingGeometry.equals(geometry)) {
            // Geometry hasn't changed size so skip all updates.
            return false;
        } else {
            geometry = incomingGeometry;
        }
        mInputEventReceiver.setTouchSlop(touchSlop);

        mTouchRegion.setEmpty();
        // Apply the geometry to the touch region.
        geometry.union(mTouchRegion);
        mInputEventReceiver.setGeometry(geometry);

        try {
            final WindowInputChannelParams params = new WindowInputChannelParams();
            params.displayId = mDisplayId;
            params.channelToken = mInputEventReceiver.getToken();
            params.surface = mDecorationSurface;
            params.flags = FLAG_NOT_FOCUSABLE;
            params.privateFlags = PRIVATE_FLAG_TRUSTED_OVERLAY;
            params.region = mTouchRegion;
            mWindowSession.updateInputChannel(params);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
        return true;
    }

    /**
     * Generate a Region that encapsulates all 4 corner handles and window edges.
     */
    @NonNull public Region getCornersRegion() {
        return mInputEventReceiver.getCornersRegion();
    }

    /** Returns true if the drag event should be handled by this listener. */
    public boolean shouldHandleEvent(@NonNull MotionEvent e, @NonNull Point offset) {
        return mInputEventReceiver != null && mInputEventReceiver.shouldHandleEvent(e, offset);
    }

    /** Returns true if drag resize is handled by this listener. */
    public boolean isHandlingDragResize() {
        return mInputEventReceiver != null && mInputEventReceiver.isHandlingEvents();
    }

    /** Cancels any active drag resize session and resets pointer icon state. */
    public void cancelDrag() {
        if (mInputEventReceiver != null) {
            mInputEventReceiver.cancelDrag();
        }
    }

    @Override
    public void close() {
        mClosed = true;
        if (mInitInputChannels != null) {
            mBgExecutor.removeCallbacks(mInitInputChannels);
        }
        if (mInputEventReceiver != null) {
            mInputEventReceiver.dispose();
            mInputEventReceiver = null;
        }

        mBgExecutor.execute(() -> {
            try {
                mWindowSession.remove(mClientToken);
            } catch (RemoteException e) {
                e.rethrowFromSystemServer();
            }
            // Removing this surface on the background thread to ensure that mInitInputChannels has
            // already been finished.
            // Do not |remove| the surface, the decoration might still be needed even if
            // drag-resizing isn't.
            mDecorationSurface.release();
        });
    }

    /**
     * An input event receiver to handle motion events on the task's corners and edges for
     * drag-resizing, as well as keeping the input sink updated.
     */
    @VisibleForTesting
    class TaskResizeInputEventReceiver extends InputEventReceiver
            implements DragDetector.MotionEventHandler {
        @NonNull private final Context mContext;
        private final InputManager mInputManager;
        @NonNull private final DragPositioningCallback mCallback;
        @NonNull private final Choreographer mChoreographer;
        @NonNull private final Choreographer.VsyncCallback mConsumeBatchEventCallback;
        @NonNull private final DragDetector mDragDetector;
        @NonNull private final Consumer<MotionEvent> mPreDragEventConduit;
        @Nullable private final Runnable mOnDisposed;
        private final MotionEvent.PointerProperties mTmpPointerProperties =
                new MotionEvent.PointerProperties();
        private boolean mConsumeBatchEventScheduled;
        private DragResizeWindowGeometry mDragResizeWindowGeometry;
        private boolean mShouldHandleEvents;

        /**
         * The type of the last system cursor icon set, usually during a hover event.
         *
         * This value is only updated in {@link #updateCursorForHover(MotionEvent)} and remains
         * constant during a drag move. It represents a standard system icon type (e.g.,
         * {@link PointerIcon#TYPE_DEFAULT} or a resize double-arrow), never a custom
         * "no-resize" icon.
         */
        private int mLastCursorType = PointerIcon.TYPE_DEFAULT;

        /**
         * Manager for custom "no-resize" {@link PointerIcon} objects. It listens for system pointer
         * settings changes and refreshes the themed icons accordingly.
         */
        private final ThemedCustomPointerIconManager mThemedCustomPointerIconManager;

        /**
         * Whether the current task bounds during a drag-resize operation violate any size
         * constraints (e.g., reaching minimum or maximum width or height). This state is used
         * to decide whether to show a "no-resize" cursor icon.
         */
        private boolean mIsViolatingSizeConstraints;

        // The id of the particular pointer in a MotionEvent that we are listening to for drag
        // resize events. For example, if multiple fingers are touching the screen, then each one
        // has a separate pointer id, but we only accept drag input from one.
        private int mDragPointerId = -1;
        private boolean mDragStarted;
        private int mLastDeviceId = 0;
        private int mLastPointerId = 0;

        private TaskResizeInputEventReceiver(@NonNull Context context,
                @NonNull InputChannel inputChannel,
                @NonNull DragPositioningCallback callback, @NonNull Handler handler,
                @NonNull Choreographer choreographer,
                @NonNull Consumer<MotionEvent> preDragEventConduit,
                @Nullable Runnable onDisposed) {
            super(inputChannel, handler.getLooper());
            mContext = context;
            mInputManager = context.getSystemService(InputManager.class);
            mCallback = callback;
            mChoreographer = choreographer;

            mConsumeBatchEventCallback = frameData -> {
                mConsumeBatchEventScheduled = false;
                if (consumeBatchedInputEvents(frameData.getFrameTimeNanos())) {
                    // If we consumed a batch here, we want to go ahead and schedule the
                    // consumption of batched input events on the next frame. Otherwise, we would
                    // wait until we have more input events pending and might get starved by other
                    // things occurring in the process.
                    scheduleConsumeBatchEvent();
                }
            };

            mDragDetector = new DragDetector(this, 0 /* holdToDragMinDurationMs */,
                    ViewConfiguration.get(mContext).getScaledTouchSlop());
            mPreDragEventConduit = preDragEventConduit;

            mThemedCustomPointerIconManager = new ThemedCustomPointerIconManager(mContext, handler);

            mOnDisposed = onDisposed;
        }

        /**
         * Returns the geometry of the areas to drag resize.
         */
        DragResizeWindowGeometry getGeometry() {
            return mDragResizeWindowGeometry;
        }

        /**
         * Updates the geometry of the areas to drag resize.
         */
        void setGeometry(@NonNull DragResizeWindowGeometry dragResizeWindowGeometry) {
            mDragResizeWindowGeometry = dragResizeWindowGeometry;
        }

        /**
         * Sets how much slop to allow for touches.
         */
        void setTouchSlop(int touchSlop) {
            mDragDetector.setTouchSlop(touchSlop);
        }

        /**
         * Returns the union of all regions that can be touched for drag resizing; the corners and
         * window edges.
         */
        @NonNull Region getCornersRegion() {
            Region region = new Region();
            mDragResizeWindowGeometry.union(region);
            return region;
        }

        @Override
        public void onBatchedInputEventPending(int source) {
            scheduleConsumeBatchEvent();
        }

        private void scheduleConsumeBatchEvent() {
            if (mConsumeBatchEventScheduled) {
                return;
            }
            mChoreographer.postVsyncCallback(
                    Choreographer.CALLBACK_INPUT, mConsumeBatchEventCallback);
            mConsumeBatchEventScheduled = true;
        }

        @Override
        public void onInputEvent(InputEvent inputEvent) {
            finishInputEvent(inputEvent, handleInputEvent(inputEvent));
        }

        boolean isHandlingEvents() {
            return mShouldHandleEvents;
        }

        private boolean handleInputEvent(InputEvent inputEvent) {
            if (!(inputEvent instanceof MotionEvent motionEvent)) {
                return false;
            }
            final boolean dragHasStarted = mDragStarted;
            final boolean result = mDragDetector.onMotionEvent(motionEvent);

            // The logic below sends input events before the drag detector determines that this is a
            // drag gesture. This is necessary because after the drag resize handles aren't spy
            // windows anymore, the app header buttons can't automatically receive touches/clicks in
            // the overlapping area with the drag handles at the top two corners. This conduit
            // sends those events explicitly. See b/450722440 for more details.

            // Up and cancel conclude the gesture, so mDragStarted is reset back to false at this
            // point. We should use the state before we call the drag detector to decide if they
            // should be redispatched.
            final boolean isUpOrCancel = motionEvent.getAction() == MotionEvent.ACTION_UP
                            || motionEvent.getAction() == MotionEvent.ACTION_CANCEL;
            final boolean dragStarted = isUpOrCancel ? dragHasStarted : mDragStarted;
            if (!dragStarted) {
                mPreDragEventConduit.accept(motionEvent);
            }
            if (!dragHasStarted && mDragStarted) {
                // This is the first time when a gesture is determined to be a drag. We should send
                // a cancel event to the conduit so the caption buttons get a result of the gesture
                // and without acting upon it.
                final int oldAction = motionEvent.getAction();
                motionEvent.setAction(MotionEvent.ACTION_CANCEL);
                mPreDragEventConduit.accept(motionEvent);
                motionEvent.setAction(oldAction);
            }

            return result;
        }

        @Override
        public boolean handleMotionEvent(View v, MotionEvent e) {
            boolean result = false;

            // Check if this is a touch event vs mouse event.
            // Touch events are tracked in four corners. Other events are tracked in resize edges.
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    mShouldHandleEvents = shouldHandleEvent(e, new Point() /* offset */);
                    if (mShouldHandleEvents) {
                        // Save the id of the pointer for this drag interaction; we will use the
                        // same pointer for all subsequent MotionEvents in this interaction.
                        mDragPointerId = e.getPointerId(0);
                        float x = e.getX(0);
                        float y = e.getY(0);
                        float rawX = e.getRawX(0);
                        float rawY = e.getRawY(0);
                        final int ctrlType = mDragResizeWindowGeometry.calculateCtrlType(
                                isEventFromTouchscreen(e), isEdgeResizePermitted(e), x,
                                y);
                        ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                                "%s: Handling action down, update ctrlType to %d", TAG, ctrlType);
                        mCallback.onDragPositioningStart(ctrlType, e.getDisplayId(), rawX, rawY,
                                getInputMethodFromMotionEvent(e));
                        result = true;
                    } else {
                        ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                                "%s: Handling action down, but ignore event", TAG);
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (!mShouldHandleEvents) {
                        break;
                    }
                    final int dragPointerIndex = e.findPointerIndex(mDragPointerId);
                    if (dragPointerIndex < 0) {
                        ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                                "%s: Handling action move, but ignore event due to invalid "
                                        + "pointer index",
                                TAG);
                        break;
                    }
                    mDragStarted = true;
                    final float rawX = e.getRawX(dragPointerIndex);
                    final float rawY = e.getRawY(dragPointerIndex);
                    final OnDragPositioningResult onDragPositioningResult =
                            mCallback.onDragPositioningMove(e.getDisplayId(), rawX, rawY);
                    final boolean violatingSizeConstraints =
                            onDragPositioningResult.violatingSizeConstraints;
                    if (Flags.enableNoResizeCursor()
                            && mIsViolatingSizeConstraints != violatingSizeConstraints) {
                        ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                                "%s: Size constraint violation state changed to %b",
                                TAG, violatingSizeConstraints);
                        mIsViolatingSizeConstraints = violatingSizeConstraints;
                        updateCursorForMove(e);
                    }
                    result = true;
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (mShouldHandleEvents) {
                        final int dragPointerIndex = e.findPointerIndex(mDragPointerId);
                        if (dragPointerIndex < 0) {
                            ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                                    "%s: Handling action %d, but ignore event due to invalid "
                                            + "pointer index",
                                    TAG, e.getActionMasked());
                            break;
                        }
                        final Rect taskBounds = mCallback.onDragPositioningEnd(e.getDisplayId(),
                                e.getRawX(dragPointerIndex), e.getRawY(dragPointerIndex));
                    }
                    mShouldHandleEvents = false;
                    mDragPointerId = -1;
                    mDragStarted = false;
                    mIsViolatingSizeConstraints = false;
                    result = true;
                    break;
                }
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_MOVE: {
                    updateCursorForHover(e);
                    result = true;
                    break;
                }
                case MotionEvent.ACTION_HOVER_EXIT:
                    result = true;
                    break;
            }
            return result;
        }

        void cancelDrag() {
            mCallback.onDragCancelled();
            if (mLastCursorType != PointerIcon.TYPE_DEFAULT) {
                final PointerIcon icon =
                        PointerIcon.getSystemIcon(mContext, PointerIcon.TYPE_DEFAULT);
                mInputManager.setPointerIcon(
                        icon, mDisplayId, mLastDeviceId, mLastPointerId, getToken());
                mLastCursorType = PointerIcon.TYPE_DEFAULT;
            }
            mShouldHandleEvents = false;
            mDragPointerId = -1;
            mDragStarted = false;
            mIsViolatingSizeConstraints = false;
        }

        /**
         * Updates the cursor icon during a hover event.
         *
         * Based on the hover position, determines the appropriate cursor type
         * (e.g., horizontal, vertical, diagonal double arrow, or a default icon).
         *
         * @param e the motion event
         */
        private void updateCursorForHover(MotionEvent e) {
            final float x = e.getX();
            final float y = e.getY();

            // Since we are handling cursor, we know that this is not a touchscreen event, and
            // that edge resizing should always be allowed.
            @DragPositioningCallback.CtrlType int ctrlType =
                    mDragResizeWindowGeometry.calculateCtrlType(/* isTouchscreen= */ false,
                            /* isEdgeResizePermitted= */ true, x, y);

            int cursorType = PointerIcon.TYPE_DEFAULT;
            switch (ctrlType) {
                case CTRL_TYPE_LEFT:
                case CTRL_TYPE_RIGHT:
                    cursorType = PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW;
                    break;
                case CTRL_TYPE_TOP:
                case CTRL_TYPE_BOTTOM:
                    cursorType = PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW;
                    break;
                case CTRL_TYPE_LEFT | CTRL_TYPE_TOP:
                case CTRL_TYPE_RIGHT | CTRL_TYPE_BOTTOM:
                    cursorType = PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW;
                    break;
                case CTRL_TYPE_LEFT | CTRL_TYPE_BOTTOM:
                case CTRL_TYPE_RIGHT | CTRL_TYPE_TOP:
                    cursorType = PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW;
                    break;
            }

            final PointerIcon icon = PointerIcon.getSystemIcon(mContext, cursorType);
            updatePointerIcon(e, 0 /* pointerIndex */, icon, cursorType);
        }

        /**
         * Updates the cursor icon during a drag-resize move.
         *
         * If the task size violates its constraints (e.g., reaches minimum or maximum size),
         * a "no-resize" cursor icon is shown to indicate that further resizing in that
         * direction is not possible.
         *
         * @param e the motion event
         */
        private void updateCursorForMove(MotionEvent e) {
            if (!Flags.enableNoResizeCursor()) {
                return;
            }

            PointerIcon icon = null;
            if (mIsViolatingSizeConstraints) {
                // If size constraints are violated, use a "no-resize" version of the current cursor
                final int iconResId = switch (mLastCursorType) {
                    case PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW ->
                            R.drawable.pointer_no_resize_horizontal_double_arrow_vector;
                    case PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW ->
                            R.drawable.pointer_no_resize_vertical_double_arrow_vector;
                    case PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW ->
                            R.drawable.pointer_no_resize_top_left_diagonal_double_arrow_vector;
                    case PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW ->
                            R.drawable.pointer_no_resize_top_right_diagonal_double_arrow_vector;
                    default -> Resources.ID_NULL;
                };

                if (iconResId != Resources.ID_NULL) {
                    icon = mThemedCustomPointerIconManager.getThemedPointerIcon(iconResId);
                }
            }

            if (icon == null) {
                // If size constraints are not violated or no specific "no-resize" icon is
                // available, use the normal resize cursor.
                icon = PointerIcon.getSystemIcon(mContext, mLastCursorType);
            }

            updatePointerIcon(e, e.findPointerIndex(mDragPointerId), icon, mLastCursorType);
        }

        private void updatePointerIcon(MotionEvent e, int pointerIndex, PointerIcon icon,
                int cursorType) {
            if ((e.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0) {
                return;
            }

            if (pointerIndex < 0) {
                return;
            }

            e.getPointerProperties(pointerIndex, mTmpPointerProperties);
            if (mTmpPointerProperties.toolType != MotionEvent.TOOL_TYPE_MOUSE
                    && mTmpPointerProperties.toolType != MotionEvent.TOOL_TYPE_FINGER) {
                // We're deciding if we should update the mouse cursor, so we shouldn't respond to
                // events from styli or erasers. Fingers are in scope because they are used on
                // touchpads.
                return;
            }

            mLastDeviceId = e.getDeviceId();
            mLastPointerId = mTmpPointerProperties.id;

            // Only update the cursor type to default once so that views behind the decor container
            // layer that aren't in the active resizing regions have chances to update the cursor
            // type. We would like to enforce the cursor type by setting the cursor type multiple
            // times in active regions because we shouldn't allow the views behind to change it, as
            // we'll pilfer the gesture initiated in this area. This is necessary because 1) we
            // should allow the views behind regions only for touches to set the cursor type; and 2)
            // there is a small region out of each rounded corner that's inside the task bounds,
            // where views in the task can receive input events because we can't set touch regions
            // of input sinks to have rounded corners.
            if (mLastCursorType != cursorType || cursorType != PointerIcon.TYPE_DEFAULT) {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: update pointer icon from %d to %d",
                        TAG, mLastCursorType, cursorType);
                mInputManager.setPointerIcon(icon, e.getDisplayId(), e.getDeviceId(),
                        mTmpPointerProperties.id, getToken());
                mLastCursorType = cursorType;
            }
        }

        private boolean shouldHandleEvent(MotionEvent e, Point offset) {
            return mDragResizeWindowGeometry.shouldHandleEvent(e, offset);
        }

        @Override
        public void dispose() {
            super.dispose();
            mThemedCustomPointerIconManager.dispose();
            if (mOnDisposed != null) {
                mOnDisposed.run();
            }
        }

        /**
         * Manager for custom {@link PointerIcon}s that supports system theming and scaling.
         * It listens for pointer settings changes and manages a cache of themed icons.
         */
        @VisibleForTesting
        static class ThemedCustomPointerIconManager {
            private final Context mContext;
            private final Handler mHandler;
            private final SparseArray<PointerIcon> mCustomPointerIconCache = new SparseArray<>(4);

            /**
             * Observer that watches for changes to the system settings of pointer icons (scale,
             * fill style and stroke style) and clears the icon cache when they change.
             */
            private final ContentObserver mSettingsObserver;

            private float mPointerScale;
            private int mPointerFillStyle;
            private int mPointerStrokeStyle;

            ThemedCustomPointerIconManager(@NonNull Context context, @NonNull Handler handler) {
                mContext = context;
                mHandler = handler;
                mSettingsObserver = new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                                "%s: Pointer settings changed, clearing cache", TAG);
                        // Refresh the settings and clear the cache when system settings change.
                        updateSettingsValue();
                        mCustomPointerIconCache.clear();
                    }
                };
                mContext.getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(Settings.System.POINTER_SCALE),
                        /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
                mContext.getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(Settings.System.POINTER_FILL_STYLE),
                        /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
                mContext.getContentResolver().registerContentObserver(
                        Settings.System.getUriFor(Settings.System.POINTER_STROKE_STYLE),
                        /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
                updateSettingsValue();
            }

            /**
             * Updates the cached pointer settings from {@link Settings.System}.
             */
            private void updateSettingsValue() {
                if (!Flags.enableNoResizeCursor()) {
                    return;
                }

                mPointerScale = Settings.System.getFloatForUser(mContext.getContentResolver(),
                        Settings.System.POINTER_SCALE, 1f, UserHandle.USER_CURRENT);
                mPointerFillStyle = Settings.System.getIntForUser(mContext.getContentResolver(),
                        Settings.System.POINTER_FILL_STYLE, 0, UserHandle.USER_CURRENT);
                mPointerStrokeStyle = Settings.System.getIntForUser(mContext.getContentResolver(),
                        Settings.System.POINTER_STROKE_STYLE, 0, UserHandle.USER_CURRENT);
                ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                        "%s: Pointer settings updated: scale=%f, fillStyle=%d, strokeStyle=%d",
                        TAG, mPointerScale, mPointerFillStyle, mPointerStrokeStyle);
            }

            /**
             * Generates a themed and scaled {@link PointerIcon} from the given vector resource.
             *
             * @param vectorResId the resource ID of the vector drawable.
             * @return the themed and scaled {@link PointerIcon}.
             */
            @NonNull
            PointerIcon getThemedPointerIcon(int vectorResId) {
                PointerIcon icon = mCustomPointerIconCache.get(vectorResId);
                if (icon != null) {
                    return icon;
                }

                ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                        "%s: Generating themed pointer icon for resId %d", TAG, vectorResId);
                int fillStyleResId = PointerIcon.vectorFillStyleToResource(mPointerFillStyle);
                int strokeStyleResId = PointerIcon.vectorStrokeStyleToResource(mPointerStrokeStyle);

                // Create a themed context to apply pointer icon styles.
                final Context themedContext = new ContextThemeWrapper(mContext,
                        mContext.getTheme());
                themedContext.getTheme().applyStyle(fillStyleResId, /* force= */ true);
                themedContext.getTheme().applyStyle(strokeStyleResId, /* force= */ true);

                Drawable drawable;
                try (android.content.res.XmlResourceParser parser =
                             themedContext.getResources().getXml(vectorResId)) {
                    drawable = Drawable.createFromXml(themedContext.getResources(), parser,
                            themedContext.getTheme());
                } catch (Exception e) {
                    ProtoLog.e(WM_SHELL_DESKTOP_MODE, "%s: Failed to load drawable from XML: %d",
                            TAG, vectorResId);
                    // Fallback to cached version if XML loading fails
                    drawable = themedContext.getResources().getDrawable(vectorResId,
                            themedContext.getTheme());
                }
                final int width = (int) (drawable.getIntrinsicWidth() * mPointerScale);
                final int height = (int) (drawable.getIntrinsicHeight() * mPointerScale);

                // Draw the vector into a bitmap with the applied scale.
                final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                final Canvas canvas = new Canvas(bitmap);
                drawable.setBounds(0, 0, width, height);
                drawable.draw(canvas);

                // Hotspot is at the center of the icon.
                final float hotSpotX = width / 2.0f;
                final float hotSpotY = height / 2.0f;

                icon = PointerIcon.create(bitmap, hotSpotX, hotSpotY);
                mCustomPointerIconCache.put(vectorResId, icon);
                return icon;
            }

            /**
             * Returns whether the custom pointer icon cache is empty.
             */
            @VisibleForTesting
            boolean isCacheEmpty() {
                return mCustomPointerIconCache.size() == 0;
            }

            /**
             * Disposes of the manager by unregistering the settings observer and clearing the
             * icon cache.
             */
            void dispose() {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Disposing ThemedCustomPointerIconManager",
                        TAG);
                mContext.getContentResolver().unregisterContentObserver(mSettingsObserver);
                mCustomPointerIconCache.clear();
            }
        }
    }
}
