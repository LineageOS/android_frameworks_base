/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.windowdecor;

import static android.os.statsd.desktopmode.DesktopModeEnums.UNKNOWN_INPUT_METHOD;
import static android.view.InputDevice.SOURCE_TOUCHSCREEN;
import static android.view.MotionEvent.ACTION_CANCEL;
import static android.view.MotionEvent.ACTION_HOVER_ENTER;
import static android.view.MotionEvent.ACTION_HOVER_EXIT;
import static android.view.MotionEvent.ACTION_MOVE;
import static android.view.MotionEvent.ACTION_UP;

import static com.android.wm.shell.desktopmode.DesktopModeEventLogger.getInputMethodType;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION_NOISY;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility.getInputMethodFromMotionEvent;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.input.InputManager;
import android.os.IBinder;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.android.internal.protolog.ProtoLog;
import com.android.window.flags.Flags;
import com.android.wm.shell.R;
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController;
import com.android.wm.shell.desktopmode.DesktopModeEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.ShellDesktopState;
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeInteraction;
import com.android.wm.shell.desktopmode.data.DesktopRepository;
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController;
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel.AppHandleMotionEventHandler;
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel.CaptionTouchStatusListener;
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder;
import com.android.wm.shell.windowdecor.common.InputPilferer;
import com.android.wm.shell.windowdecor.common.WindowDecorationGestureExclusionTracker;
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback;
import com.android.wm.shell.windowdecor.extension.TaskInfoKt;

import java.util.function.Function;
import java.util.function.Supplier;

public class DesktopModeTouchEventListener
        extends GestureDetector.SimpleOnGestureListener
        implements View.OnClickListener, WindowDecorLinearLayout.GestureInterceptor,
        View.OnLongClickListener, View.OnGenericMotionListener, DragDetector.MotionEventHandler {
    private static final String TAG = "DesktopModeTouchEventListener";
    private static final long APP_HANDLE_HOLD_TO_DRAG_DURATION_MS = 100;
    private static final long APP_HEADER_HOLD_TO_DRAG_DURATION_MS = 0;

    private final @NonNull Context mContext;
    private final int mTaskId;
    private final @NonNull DragPositioningCallback mDragPositioningCallback;
    private final @NonNull Function<Integer, WindowDecorationWrapper> mWindowDecorationFinder;
    private final @NonNull DesktopTasksController mDesktopTasksController;
    private final @NonNull TaskOperations mTaskOperations;
    private final @NonNull DesktopModeUiEventLogger mDesktopModeUiEventLogger;
    private final @NonNull WindowDecorationActions mWindowDecorationActions;
    private final @NonNull DesktopUserRepositories mDesktopUserRepositories;
    private final @NonNull WindowDecorationGestureExclusionTracker mGestureExclusionTracker;
    private final @NonNull InputPilferer mInputPilferer;
    private final @Nullable InputManager mInputManager;
    private final @NonNull ShellDesktopState mShellDesktopState;
    private final @NonNull MultiDisplayDragMoveIndicatorController
            mMultiDisplayDragMoveIndicatorController;
    private final @NonNull Supplier<SurfaceControl.Transaction> mTransactionFactory;
    private final @Nullable CaptionTouchStatusListener
            mCaptionTouchStatusListener;
    private final @NonNull AppHandleMotionEventHandler
            mAppHandleMotionEventHandler;
    private final @Nullable PinnedLayerController mPinnedLayerController;

    private final DragDetector mHandleDragDetector;
    private final DragDetector mHeaderDragDetector;
    private final GestureDetector mGestureDetector;
    private final Rect mOnDragStartInitialBounds = new Rect();
    private final Rect mCurrentBounds = new Rect();

    /**
     * Whether to pilfer the next motion event to send cancellations to the windows below.
     * Useful when the caption window is spy and the gesture should be handled by the system
     * instead of by the app for their custom header content.
     */
    private boolean mIsCustomHeaderGesture;
    private boolean mIsResizeGesture;
    private boolean mIsDragging;
    private boolean mDragInterrupted;
    private boolean mLongClickDisabled;
    private int mDragPointerId = -1;
    private int mLastIneligibleDisplayLogged = android.view.Display.INVALID_DISPLAY;
    private DesktopModeEventLogger.Companion.InputMethod mInputMethod =
            getInputMethodType(UNKNOWN_INPUT_METHOD);
    private int mCurrentPointerIconType = PointerIcon.TYPE_ARROW;

    public DesktopModeTouchEventListener(
            @NonNull Context context,
            @NonNull ActivityManager.RunningTaskInfo taskInfo,
            @NonNull DragPositioningCallback dragPositioningCallback,
            @NonNull Function<Integer, WindowDecorationWrapper> windowDecorationFinder,
            @NonNull DesktopTasksController desktopTasksController,
            @NonNull TaskOperations taskOperations,
            @NonNull DesktopModeUiEventLogger desktopModeUiEventLogger,
            @NonNull WindowDecorationActions windowDecorationActions,
            @NonNull DesktopUserRepositories desktopUserRepositories,
            @NonNull WindowDecorationGestureExclusionTracker gestureExclusionTracker,
            @NonNull InputPilferer inputPilferer,
            @Nullable InputManager inputManager,
            @NonNull ShellDesktopState shellDesktopState,
            @NonNull
            MultiDisplayDragMoveIndicatorController multiDisplayDragMoveIndicatorController,
            @NonNull Supplier<SurfaceControl.Transaction> transactionFactory,
            @Nullable CaptionTouchStatusListener captionTouchStatusListener,
            @NonNull AppHandleMotionEventHandler appHandleMotionEventHandler,
            @Nullable PinnedLayerController pinnedLayerController) {
        mContext = context;
        mDragPositioningCallback = dragPositioningCallback;
        mWindowDecorationFinder = windowDecorationFinder;
        mDesktopTasksController = desktopTasksController;
        mTaskOperations = taskOperations;
        mDesktopModeUiEventLogger = desktopModeUiEventLogger;
        mWindowDecorationActions = windowDecorationActions;
        mDesktopUserRepositories = desktopUserRepositories;
        mGestureExclusionTracker = gestureExclusionTracker;
        mInputPilferer = inputPilferer;
        mInputManager = inputManager;
        mShellDesktopState = shellDesktopState;
        mMultiDisplayDragMoveIndicatorController = multiDisplayDragMoveIndicatorController;
        mTransactionFactory = transactionFactory;
        mCaptionTouchStatusListener = captionTouchStatusListener;
        mAppHandleMotionEventHandler = appHandleMotionEventHandler;
        mPinnedLayerController = pinnedLayerController;

        mTaskId = taskInfo.taskId;
        final int touchSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        final long appHandleHoldToDragDuration = APP_HANDLE_HOLD_TO_DRAG_DURATION_MS;
        mHandleDragDetector = new DragDetector(this, appHandleHoldToDragDuration,
                touchSlop);
        mHeaderDragDetector = new DragDetector(this, APP_HEADER_HOLD_TO_DRAG_DURATION_MS,
                touchSlop);
        mGestureDetector = new GestureDetector(mContext, this);
    }

    @NonNull
    private String getResourceName(@Nullable View view) {
        if (view == null) return "null";
        final int id = view.getId();
        if (id == R.id.back_button) return "back_button";
        if (id == R.id.caption_handle) return "caption_handle";
        if (id == R.id.close_window) return "close_window";
        if (id == R.id.desktop_mode_caption) return "desktop_mode_caption";
        if (id == R.id.maximize_window) return "maximize_window";
        if (id == R.id.minimize_window) return "minimize_window";
        if (id == R.id.open_menu_button) return "open_menu_button";
        return "unknown";
    }

    @Override
    public void onClick(View v) {
        final String viewName = getResourceName(v);
        ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "(taskId=%d) onClick(%s)", mTaskId, viewName);
        if (mIsDragging) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onClick(%s) while dragging in progress, ignoring",
                    mTaskId,
                    viewName);
            mIsDragging = false;
            return;
        }
        final WindowDecorationWrapper decoration = mWindowDecorationFinder.apply(mTaskId);
        if (decoration == null) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onClick(%s) but decoration is null, ignoring",
                    mTaskId,
                    viewName);
            return;
        }
        final int id = v.getId();
        if (id == R.id.close_window) {
            mWindowDecorationActions.onClose(decoration.getTaskInfo());
        } else if (id == R.id.back_button) {
            mTaskOperations.injectBackKey(decoration.getTaskInfo().displayId);
        } else if (id == R.id.caption_handle || id == R.id.open_menu_button) {
            if (id == R.id.caption_handle && !decoration.getTaskInfo().isFreeform()) {
                // Clicking the App Handle.
                mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                        DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_TAP);
            }
            if (decoration.getHandleMenuController() != null
                    && !decoration.getHandleMenuController().isHandleMenuActive()) {
                mWindowDecorationActions.onCaptionViewReceivedInteraction(decoration.getTaskInfo());
                mWindowDecorationActions.onOpenHandleMenu(mTaskId);
            }
        } else if (id == R.id.maximize_window) {
            // TODO(b/346441962): move click detection logic into the decor's
            //  {@link AppHeaderViewHolder}. Let it encapsulate the that and have it report
            //  back to the decoration using
            //  {@link DesktopModeWindowDecoration#setOnMaximizeOrRestoreClickListener}, which
            //  should shared with the layout menu's maximize/restore actions.
            final DesktopRepository desktopRepository = mDesktopUserRepositories.getProfile(
                    decoration.getTaskInfo().userId);
            if (desktopRepository.isTaskInFullImmersiveState(decoration.getTaskInfo().taskId)) {
                // Task is in immersive and should exit.
                mWindowDecorationActions.onImmersiveOrRestore(decoration.getTaskInfo());
            } else {
                // Just toggle between maximize/restore states.
                mWindowDecorationActions.onMaximizeOrRestore(decoration.getTaskInfo().taskId,
                        ToggleTaskSizeInteraction.AmbiguousSource.HEADER_BUTTON, mInputMethod);
            }
        } else if (id == R.id.minimize_window) {
            mWindowDecorationActions.onMinimize(decoration.getTaskInfo());
        }
    }

    /**
     * Updates internal states on touch events, and uses the return value to guide the caller on
     * whether they should pipe the event into any drag detectors.
     *
     * @param v the view that received the event
     * @param e the event
     * @param tag the tag used for Protolog
     * @return the {@link WindowDecorationWrapper} of the affected task if the event should be piped
     *         into drag detectors; or {@code null} if the event shouldn't be handled by us.
     */
    private WindowDecorationWrapper updateStateOnTouchEvent(View v, MotionEvent e, String tag) {
        mInputMethod = getInputMethod(e);
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) %s(%s) action=%s",
                mTaskId,
                tag,
                viewName,
                MotionEvent.actionToString(e.getAction()));
        final int id = v.getId();
        final WindowDecorationWrapper decoration = mWindowDecorationFinder.apply(mTaskId);
        if (decoration == null) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) %s(%s) but decoration is null, ignoring",
                    mTaskId,
                    tag,
                    viewName);
            return null;
        }
        final boolean touchscreenSource =
                (e.getSource() & SOURCE_TOUCHSCREEN) == SOURCE_TOUCHSCREEN;
        // Disable long click during events from a non-touchscreen source
        mLongClickDisabled = !touchscreenSource && e.getActionMasked() != ACTION_UP
                && e.getActionMasked() != ACTION_CANCEL;
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) %s(%s) isTouchscreen=%b longClickDisabled=%b",
                mTaskId,
                tag,
                viewName,
                touchscreenSource,
                mLongClickDisabled);

        final boolean isPinnedViewTouched =
                Flags.useGestureInterceptorForPinnedWindows()
                    && (id == R.id.settings_button || id == R.id.pinned_caption);
        if (id != R.id.caption_handle && id != R.id.desktop_mode_caption
                && id != R.id.open_menu_button && id != R.id.close_window
                && id != R.id.maximize_window && id != R.id.minimize_window
                && !isPinnedViewTouched) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) %s(%s) unsupported view, ignoring",
                    mTaskId,
                    tag,
                    viewName);
            return null;
        }
        if (e.isSynthesizedTouchpadGesture()) {
            // Touchpad finger gestures are ignored.
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) %s(%s) but is touchpad gesture, ignoring",
                    mTaskId,
                    tag,
                    viewName);
            return null;
        }

        final int actionMasked = e.getActionMasked();
        final boolean isDown = actionMasked == MotionEvent.ACTION_DOWN;
        final boolean isUpOrCancel = actionMasked == MotionEvent.ACTION_CANCEL
                || actionMasked == MotionEvent.ACTION_UP;
        if (isDown) {
            final int rawX = (int) e.getRawX();
            final int rawY = (int) e.getRawY();
            final boolean downInCustomizableCaptionRegion =
                    decoration.checkTouchEventInCustomizableRegion(e);
            final Region exclusionRegion = mGestureExclusionTracker
                    .getExclusionRegion(e.getDisplayId());
            final boolean downInExclusionRegion = exclusionRegion.contains(rawX, rawY);
            final boolean isTransparentCaption =
                    TaskInfoKt.isTransparentCaptionBarAppearance(decoration.getTaskInfo());
            // MotionEvent's coordinates are relative to view, we want location in window
            // to offset position relative to caption as a whole.
            int[] viewLocation = new int[2];
            v.getLocationInWindow(viewLocation);
            mIsResizeGesture = decoration.shouldResizeListenerHandleEvent(e,
                    new Point(viewLocation[0], viewLocation[1]));
            // The caption window may be a spy window when the caption background is
            // transparent, which means events will fall through to the app window. Make
            // sure to cancel these events if they do not happen in the intersection of the
            // customizable region and what the app reported as exclusion areas, because
            // the drag-move or other caption gestures should take priority outside those
            // regions.
            mIsCustomHeaderGesture = downInCustomizableCaptionRegion
                    && downInExclusionRegion && isTransparentCaption;

            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) %s(%s) handling DOWN(%d, %d) - mIsCustomHeaderGesture=%b, "
                            + "downInCustomizableCaptionRegion=%b, downInExclusionRegion=%b, "
                            + "isTransparentCaption=%b, mIsResizeGesture=%b",
                    mTaskId,
                    tag,
                    viewName,
                    rawX,
                    rawY,
                    mIsCustomHeaderGesture,
                    downInCustomizableCaptionRegion,
                    downInExclusionRegion,
                    isTransparentCaption,
                    mIsResizeGesture);
        }
        if (isUpOrCancel) {
            // Gesture is finished, reset state.
            mIsCustomHeaderGesture = false;
            mIsResizeGesture = false;
        }
        return decoration;
    }

    @Override
    public boolean onInterceptTouchEvent(ViewGroup v, MotionEvent e) {
        final WindowDecorationWrapper decoration =
                updateStateOnTouchEvent(v, e, "onInterceptTouchEvent");
        if (decoration == null) {
            return false;
        }
        final String viewName = getResourceName(v);
        if (mIsCustomHeaderGesture || mIsResizeGesture) {
            // The event will be handled by the custom window below or intercepted by resize
            // handler.
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) onInterceptTouchEvent(%s) but mIsCustomHeaderGesture=%b "
                            + "IsResizeGesture=%b, ignoring",
                    mTaskId,
                    viewName,
                    mIsCustomHeaderGesture,
                    mIsResizeGesture);
            return false;
        }
        final boolean intercepted =
                isHeader(decoration)
                        ? mHeaderDragDetector.onInterceptTouchEvent(v, e)
                        : mHandleDragDetector.onInterceptTouchEvent(v, e);
        if (intercepted) {
            mInputPilferer.pilferPointers(v);
        }
        return intercepted;
    }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        final WindowDecorationWrapper decoration = updateStateOnTouchEvent(v, e, "onTouch");
        if (decoration == null) {
            return false;
        }
        final boolean isDown = e.getActionMasked() == MotionEvent.ACTION_DOWN;
        final ActivityManager.RunningTaskInfo taskInfo = decoration.getTaskInfo();
        if (isDown) {
            // Only move to front on down to prevent 2+ tasks from fighting
            // (and thus flickering) for front status when drag-moving them simultaneously with
            // two pointers.
            mWindowDecorationActions.onCaptionViewReceivedInteraction(taskInfo);

        }
        final String viewName = getResourceName(v);
        if (mIsCustomHeaderGesture || mIsResizeGesture) {
            // The event will be handled by the custom window below or intercepted by resize
            // handler.
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) onTouch(%s) but mIsCustomHeaderGesture=%b "
                            + "mIsResizeGesture=%b, ignoring",
                    mTaskId,
                    viewName,
                    mIsCustomHeaderGesture,
                    mIsResizeGesture);
            return false;
        }
        if (isDown) {
            // Pilfer once (on down) so that windows below receive cancellations for this gesture.
            mInputPilferer.pilferPointers(v);
        }
        if (isHeader(decoration)) {
            return mHeaderDragDetector.onMotionEvent(v, e);
        } else {
            return mHandleDragDetector.onMotionEvent(v, e);
        }
    }

    @Override
    public boolean onLongClick(View v) {
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) onLongClick(%s)",
                mTaskId,
                viewName);
        final int id = v.getId();
        if (id != R.id.maximize_window) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onLongClick(%s) but view is unsupported, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        if (mLongClickDisabled) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onLongClick(%s) but long click is disabled, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        final WindowDecorationWrapper decoration = mWindowDecorationFinder.apply(mTaskId);
        if (decoration == null) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onLongClick(%s) but decoration is null, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        mWindowDecorationActions.onCaptionViewReceivedInteraction(decoration.getTaskInfo());
        if (decoration.getIsDragging()) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onLongClick(%s) but is dragging, skip creating layout menu",
                    mTaskId,
                    viewName);
            return true;
        }
        if (decoration.getLayoutMenuController() != null
                && !decoration.getLayoutMenuController().isLayoutMenuActive()) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) onLongClick(%s) creating layout menu",
                    mTaskId,
                    viewName);
            decoration.getLayoutMenuController().createLayoutMenu();
        }
        return true;
    }

    /**
     * TODO(b/346441962): move this hover detection logic into the decor's
     * {@link AppHeaderViewHolder}.
     */
    @Override
    public boolean onGenericMotion(View v, MotionEvent ev) {
        mInputMethod = getInputMethod(ev);
        final WindowDecorationWrapper decoration = mWindowDecorationFinder.apply(mTaskId);
        if (decoration == null) {
            return false;
        }
        final int id = v.getId();
        if (ev.getAction() == ACTION_HOVER_ENTER && id == R.id.maximize_window) {
            if (decoration.getLayoutMenuController() == null) return false;
            decoration.getLayoutMenuController().setHeaderMaximizeButtonHovered(true);
            if (!decoration.getLayoutMenuController().isLayoutMenuActive()) {
                decoration.getLayoutMenuController().onLayoutButtonHoverEnter();
            }
            return true;
        }
        if (ev.getAction() == ACTION_HOVER_EXIT && id == R.id.maximize_window) {
            if (decoration.getLayoutMenuController() == null) return false;
            decoration.getLayoutMenuController().setHeaderMaximizeButtonHovered(false);
            decoration.getLayoutMenuController().onLayoutButtonHoverStateChanged();
            if (!decoration.getLayoutMenuController().isLayoutMenuActive()) {
                decoration.getLayoutMenuController().onLayoutButtonHoverExit();
            }
            return true;
        }
        return false;
    }

    /**
     * @param e {@link MotionEvent} to process
     * @return {@code true} if the motion event is handled.
     */
    @Override
    public boolean handleMotionEvent(@Nullable View v, MotionEvent e) {
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleMotionEvent(%s) action=%s",
                mTaskId,
                viewName,
                MotionEvent.actionToString(e.getAction()));
        if (v == null) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) handleMotionEvent(%s) but view is null, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        final WindowDecorationWrapper decoration = mWindowDecorationFinder.apply(mTaskId);
        if (decoration == null) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) handleMotionEvent(%s) but decoration is null, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        final ActivityManager.RunningTaskInfo taskInfo = decoration.getTaskInfo();
        if (decoration.isAppHeader() || decoration.isAppPinned()) {
            return handleAppHeaderOrAppPinnedMotionEvent(decoration, taskInfo, v, e);
        }
        if (Flags.enableNoDropCursorOnFullscreenCaptionDrag()
                && decoration.isFullscreenHeader()) {
            return handleFullscreenHeaderMotionEvent(decoration, v, e);
        }
        if (mShellDesktopState.canEnterDesktopModeOrShowAppHandle()) {
            return handleAppHandleMotionEvent(decoration, v, e);
        }
        return false;
    }

    private boolean handleFullscreenHeaderMotionEvent(WindowDecorationWrapper decoration,
            View v, MotionEvent e) {
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleFullscreenHeaderMotionEvent(%s)",
                mTaskId,
                viewName);

        if (!(v instanceof WindowDecorLinearLayout)) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) handleFullscreenHeaderMotionEvent(%s) unsupported view, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        WindowDecorLinearLayout wdll = (WindowDecorLinearLayout) v;

        updateDragStatus(decoration, e);
        final boolean upOrCancel = e.getActionMasked() == ACTION_UP
                || e.getActionMasked() == ACTION_CANCEL;
        final boolean isNoDropCursorActive = mCurrentPointerIconType == PointerIcon.TYPE_NO_DROP;
        if (mIsDragging && !isNoDropCursorActive) {
            final PointerIcon icon = PointerIcon.getSystemIcon(mContext, PointerIcon.TYPE_NO_DROP);
            applyPointerIconToWindowDecorAndSystem(wdll, e, PointerIcon.TYPE_NO_DROP, icon);
        } else if (upOrCancel && isNoDropCursorActive) {
            applyPointerIconToWindowDecorAndSystem(wdll, e, PointerIcon.TYPE_ARROW, null);
        }
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleFullscreenHeaderMotionEvent(%s) isDragging=%b "
                        + "upOrCancel=%b isNoDropCursorActive=%b",
                mTaskId,
                viewName,
                mIsDragging,
                upOrCancel,
                isNoDropCursorActive);
        return true;
    }

    private void applyPointerIconToWindowDecorAndSystem(
            @NonNull WindowDecorLinearLayout wdll, MotionEvent e,
            int systemIconType, @Nullable PointerIcon icon) {
        // We must set the pointer icon both at the View level and via InputManager:
        // * InputManager alone is insufficient: The icon is overridden when the pointer moves over
        //   a View that defines its own custom icon (such as an ImageButton).
        // * View-level alone is insufficient: Although a drag starts inside the View, it is only
        //   detected after the pointer moves a certain distance. If the drag is detected outside
        //   the View's bounds, the icon won't update until the pointer enters the View's region
        //   again.
        wdll.setPointerIconOverride(icon);

        int dragPointerIdx = e.findPointerIndex(mDragPointerId);
        if (dragPointerIdx == -1) {
            dragPointerIdx = 0;
            mDragPointerId = e.getPointerId(dragPointerIdx);
        }
        final IBinder inputToken = wdll.getViewRootImpl() != null
                ? wdll.getViewRootImpl().getInputToken() : null;
        updatePointerIcon(e, dragPointerIdx, inputToken, systemIconType);
    }

    private boolean handleAppHandleMotionEvent(WindowDecorationWrapper decoration,
            View v, MotionEvent e) {
        final int id = v.getId();
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleAppHandleMotionEvent(%s)",
                mTaskId,
                viewName);
        if (id != R.id.caption_handle) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) handleAppHandleMotionEvent(%s) unsupported view, ignoring",
                    mTaskId,
                    viewName);
            return false;
        }
        mAppHandleMotionEventHandler.onMotionEvent(e, decoration,
                /* interruptDragCallback= */
                () -> {
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) handleAppHandleMotionEvent(%s) drag interrupted",
                            mTaskId,
                            viewName);
                    mDragInterrupted = true;
                    setIsDragging(decoration, /* isDragging= */ false);
                });
        final boolean wasDragging = mIsDragging;
        updateDragStatus(decoration, e);
        final boolean upOrCancel = e.getActionMasked() == ACTION_UP
                || e.getActionMasked() == ACTION_CANCEL;
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleAppHandleMotionEvent(%s) wasDragging=%b "
                        + "isDragging=%b upOrCancel=%b",
                mTaskId,
                viewName,
                wasDragging,
                mIsDragging,
                upOrCancel);
        if (wasDragging && upOrCancel) {
            // When finishing a drag the event will be consumed, which means the pressed
            // state of the App Handle must be manually reset to scale its drawable back to
            // its original shape. This is necessary for drag gestures of the Handle that
            // result in a cancellation (dragging back to the top).
            v.setPressed(false);
        }
        // Only prevent onClick from receiving this event if it's a drag.
        return wasDragging;
    }

    private void setIsDragging(@Nullable WindowDecorationWrapper decor, boolean isDragging) {
        if (mIsDragging != isDragging) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) setIsDragging: %b -> %b",
                    mTaskId,
                    mIsDragging,
                    isDragging);
        }
        mIsDragging = isDragging;
        if (decor == null) return;
        decor.setIsDragging(isDragging);
    }

    private boolean handleAppHeaderOrAppPinnedMotionEvent(WindowDecorationWrapper decoration,
            ActivityManager.RunningTaskInfo taskInfo, View v, MotionEvent e) {
        final String viewName = getResourceName(v);
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s)",
                mTaskId,
                viewName);
        updateTouchStatus(e);
        final int id = v.getId();
        if (mGestureDetector.onTouchEvent(e)) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) handled by "
                            + "gesture detector",
                    mTaskId,
                    viewName);
            return true;
        }

        final boolean touchingButton = (id == R.id.close_window || id == R.id.maximize_window
                || id == R.id.open_menu_button || id == R.id.minimize_window);
        final DesktopRepository desktopRepository = mDesktopUserRepositories.getProfile(
                taskInfo.userId);
        final boolean dragAllowed =
                !desktopRepository.isTaskInFullImmersiveState(taskInfo.taskId);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (dragAllowed) {
                    mDragPointerId = e.getPointerId(0);
                    mLastIneligibleDisplayLogged = android.view.Display.INVALID_DISPLAY;
                    final Rect initialBounds = mDragPositioningCallback.onDragPositioningStart(
                            0 /* ctrlType */, e.getDisplayId(), e.getRawX(0),
                            e.getRawY(0), getInputMethodFromMotionEvent(e));
                    updateDragStatus(decoration, e);
                    mOnDragStartInitialBounds.set(initialBounds);
                    mCurrentBounds.set(initialBounds);
                }
                ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION,
                        "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) "
                                + "action=%s dispatched |onDragPositioningStart| "
                                + "dragAllowed=%b isDragging=%b mOnDragStartInitialBounds=%s "
                                + "mCurrentBounds=%s touchingButton=%b",
                        mTaskId,
                        viewName,
                        MotionEvent.actionToString(e.getAction()),
                        dragAllowed,
                        mIsDragging,
                        mOnDragStartInitialBounds,
                        mCurrentBounds,
                        touchingButton);
                // Do not consume input event if a button is touched, otherwise it would
                // prevent the button's ripple effect from showing.
                return !touchingButton;
            }
            case ACTION_MOVE: {
                // If a decor's resize drag zone is active, don't also try to reposition it.
                if (decoration.isHandlingDragResize()) {
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s "
                                    + "handling drag resize, ignore",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()));
                    break;
                }

                // Dragging the header isn't allowed, so skip the positioning work.
                if (!dragAllowed) {
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s drag "
                                    + "is not allowed, ignore",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()));
                    break;
                }


                if (e.findPointerIndex(mDragPointerId) == -1) {
                    mDragPointerId = e.getPointerId(0);
                }
                final int dragPointerIdx = e.findPointerIndex(mDragPointerId);

                final boolean inDesktopModeDisplay = mShellDesktopState
                        .isEligibleWindowDropTarget(e.getDisplayId(), taskInfo.taskId);
                // TODO: b/418651425 - Use a more specific pointer icon when available.
                final IBinder inputToken = v.getViewRootImpl() != null
                        ? v.getViewRootImpl().getInputToken() : null;
                updatePointerIcon(e, dragPointerIdx, inputToken,
                        inDesktopModeDisplay ? PointerIcon.TYPE_ARROW
                                : PointerIcon.TYPE_NO_DROP);
                // Allow bounds update only when cursor is on desktop-mode displays.
                // Otherwise, ignore the MOVE event and the window holds its current bounds.
                if (inDesktopModeDisplay) {
                    mLastIneligibleDisplayLogged = android.view.Display.INVALID_DISPLAY;
                    mCurrentBounds.set(mDragPositioningCallback.onDragPositioningMove(
                            e.getDisplayId(),
                            e.getRawX(dragPointerIdx),
                            e.getRawY(dragPointerIdx)).repositionTaskBounds);
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION_NOISY,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s "
                                    + "inDesktopModeDisplay=%b dispatched |onDragPositioningMove| "
                                    + "mCurrentBounds=%s",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()),
                            inDesktopModeDisplay,
                            mCurrentBounds);
                } else {
                    if (mLastIneligibleDisplayLogged != e.getDisplayId()) {
                        ProtoLog.d(
                                WM_SHELL_WINDOW_DECORATION,
                                "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s "
                                        + "displayId=%d is not an eligible drop target, ignoring "
                                        + "move",
                                mTaskId,
                                viewName,
                                MotionEvent.actionToString(e.getAction()),
                                e.getDisplayId());
                        mLastIneligibleDisplayLogged = e.getDisplayId();
                    }
                }

                if (!isPinned(taskInfo)) {
                    mDesktopTasksController.onDragPositioningMove(
                            taskInfo,
                            decoration.getTaskSurface(),
                            e.getDisplayId(),
                            e.getRawX(dragPointerIdx),
                            e.getRawY(dragPointerIdx),
                            mCurrentBounds);
                }
                ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION_NOISY,
                        "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s updated "
                                + "controller mIsDragging=%b mCurrentBounds=%s "
                                + "mOnDragStartInitialBounds=%s",
                        mTaskId,
                        viewName,
                        MotionEvent.actionToString(e.getAction()),
                        mIsDragging,
                        mCurrentBounds,
                        mOnDragStartInitialBounds);
                //  Flip mIsDragging only if the bounds actually changed.
                if (mIsDragging || !mCurrentBounds.equals(mOnDragStartInitialBounds)) {
                    updateDragStatus(decoration, e);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                final boolean wasDragging = mIsDragging;
                if (wasDragging) {
                    mDesktopModeUiEventLogger.log(taskInfo,
                            DesktopUiEventEnum.DESKTOP_WINDOW_MOVE_BY_HEADER_DRAG);
                }
                if (e.findPointerIndex(mDragPointerId) == -1) {
                    mDragPointerId = e.getPointerId(0);
                }
                final int dragPointerIdx = e.findPointerIndex(mDragPointerId);
                if (!dragAllowed) {
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION_NOISY,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s drag "
                                    + "is not allowed, ignore",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()));
                    return false;
                }

                final Rect newTaskBounds = mDragPositioningCallback.onDragPositioningEnd(
                        e.getDisplayId(),
                        e.getRawX(dragPointerIdx), e.getRawY(dragPointerIdx));
                ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION,
                        "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s "
                                + "dispatched |onDragPositioningEnd| newTaskBounds=%s",
                        mTaskId,
                        viewName,
                        MotionEvent.actionToString(e.getAction()),
                        newTaskBounds);

                final IBinder inputToken = v.getViewRootImpl() != null
                        ? v.getViewRootImpl().getInputToken() : null;
                updatePointerIcon(e, dragPointerIdx, inputToken,
                        PointerIcon.TYPE_ARROW);
                // Tasks bounds haven't actually been updated (only its leash), so pass them to
                // window's managing controller to allow secondary transformations (i.e. snap
                // resizing or transforming to fullscreen) before setting new task bounds.
                final Rect validDragArea = decoration.getValidDragArea(e.getDisplayId());
                final boolean needDragIndicatorCleanup;
                if (isPinned(taskInfo)) {
                    needDragIndicatorCleanup =
                            mPinnedLayerController.onDragEnded(
                                    decoration.getTaskSurface(),
                                    taskInfo,
                                    new Rect(mOnDragStartInitialBounds),
                                    newTaskBounds,
                                    e.getDisplayId());
                } else {
                    needDragIndicatorCleanup =
                            mDesktopTasksController.onDragPositioningEnd(
                                    taskInfo,
                                    decoration.getTaskSurface(),
                                    new PointF(
                                            e.getRawX(dragPointerIdx),
                                            e.getRawY(dragPointerIdx)),
                                    newTaskBounds,
                                    validDragArea,
                                    new Rect(mOnDragStartInitialBounds),
                                    e);
                }
                ProtoLog.d(
                        WM_SHELL_WINDOW_DECORATION,
                        "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s updated "
                                + "controller newTaskBounds=%s validDragArea=%s "
                                + "mOnDragStartInitialBounds=%s touchingButton=%b "
                                + "needDragIndicatorCleanup=%b",
                        mTaskId,
                        viewName,
                        MotionEvent.actionToString(e.getAction()),
                        newTaskBounds,
                        validDragArea,
                        mOnDragStartInitialBounds,
                        touchingButton,
                        needDragIndicatorCleanup);
                if (needDragIndicatorCleanup) {
                    SurfaceControl.Transaction t = mTransactionFactory.get();
                    mMultiDisplayDragMoveIndicatorController.onDragEnd(taskInfo.taskId, t);
                    t.apply();
                }
                if (!wasDragging) {
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s was "
                                    + "not dragging, ignore",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()));
                    return false;
                }
                if (touchingButton) {
                    // We need the input event to not be consumed here to end the ripple
                    // effect on the touched button. We will reset drag state in the ensuing
                    // onClick call that results.
                    ProtoLog.d(
                            WM_SHELL_WINDOW_DECORATION,
                            "(taskId=%d) handleAppHeaderOrAppPinnedMotionEvent(%s) action=%s "
                                    + "touching button, ignore",
                            mTaskId,
                            viewName,
                            MotionEvent.actionToString(e.getAction()));
                    return false;
                }
                updateDragStatus(decoration, e);
                return true;
            }
        }
        return true;
    }

    private void updatePointerIcon(MotionEvent e, int dragPointerIdx, @Nullable IBinder inputToken,
            int iconType) {
        if (mCurrentPointerIconType == iconType) {
            return;
        }
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION,
                "(taskId=%d) updatePointerIcon: iconType=%d, displayId=%d",
                mTaskId,
                iconType,
                e.getDisplayId());
        mInputManager.setPointerIcon(PointerIcon.getSystemIcon(mContext, iconType),
                e.getDisplayId(), e.getDeviceId(), e.getPointerId(dragPointerIdx), inputToken);
        mCurrentPointerIconType = iconType;
    }

    void cancelDrag() {
        if (mDragPositioningCallback != null) {
            mDragPositioningCallback.onDragCancelled();
        }
        mIsDragging = false;
        mDragInterrupted = true;
        mDragPointerId = -1;
    }

    private void updateDragStatus(WindowDecorationWrapper decor, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                mDragInterrupted = false;
                setIsDragging(decor, false /* isDragging */);
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!mDragInterrupted) {
                    setIsDragging(decor, true /* isDragging */);
                }
                break;
            }
        }
        ProtoLog.d(
                WM_SHELL_WINDOW_DECORATION_NOISY,
                "(taskId=%d) updateDragStatus action=%s updated mIsDragging=%b mDragInterrupted=%b",
                mTaskId,
                MotionEvent.actionToString(e.getAction()),
                mIsDragging,
                mDragInterrupted);
    }

    private void updateTouchStatus(MotionEvent e) {
        if (mCaptionTouchStatusListener == null) {
            return;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mCaptionTouchStatusListener.onCaptionPressed();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                mCaptionTouchStatusListener.onCaptionReleased();
                break;
            }
        }
    }

    /**
     * Perform a task size toggle on release of the double-tap, assuming no drag event
     * was handled during the double-tap.
     *
     * @param e The motion event that occurred during the double-tap gesture.
     * @return true if the event should be consumed, false if not
     */
    @Override
    public boolean onDoubleTapEvent(@NonNull MotionEvent e) {
        final int action = e.getActionMasked();
        if (mIsDragging || (action != MotionEvent.ACTION_UP
                && action != MotionEvent.ACTION_CANCEL)) {
            return false;
        }
        final DesktopRepository desktopRepository = mDesktopUserRepositories.getCurrent();
        if (desktopRepository.isTaskInFullImmersiveState(mTaskId)) {
            // Disallow double-tap to resize when in full immersive.
            return false;
        }
        mWindowDecorationActions.onMaximizeOrRestore(mTaskId,
                ToggleTaskSizeInteraction.AmbiguousSource.DOUBLE_TAP, mInputMethod);
        return true;
    }

    private DesktopModeEventLogger.Companion.InputMethod getInputMethod(MotionEvent ev) {
        return DesktopModeEventLogger.getInputMethodFromMotionEvent(ev);
    }

    private boolean isPinned(ActivityManager.RunningTaskInfo taskInfo) {
        return mPinnedLayerController != null && mPinnedLayerController.isPinned(taskInfo.taskId);
    }

    private static boolean isHeader(WindowDecorationWrapper decoration) {
        return decoration.isAppHeader() || decoration.isAppPinned()
                || decoration.isFullscreenHeader();
    }
}
