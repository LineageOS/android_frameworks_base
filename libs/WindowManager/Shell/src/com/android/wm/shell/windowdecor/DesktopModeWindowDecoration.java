/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.windowingModeToString;
import static android.content.pm.ActivityInfo.CONFIG_FONT_SCALE;
import static android.content.pm.ActivityInfo.CONFIG_LOCALE;
import static android.content.pm.ActivityInfo.CONFIG_UI_MODE;
import static android.view.InsetsSource.FLAG_FORCE_CONSUMING;
import static android.view.InsetsSource.FLAG_FORCE_CONSUMING_OPAQUE_CAPTION_BAR;
import static android.view.MotionEvent.ACTION_CANCEL;
import static android.view.MotionEvent.ACTION_DOWN;
import static android.view.MotionEvent.ACTION_UP;

import static com.android.internal.policy.SystemBarUtils.getDesktopViewAppHeaderHeightId;
import static com.android.wm.shell.common.split.SplitScreenUtils.shouldHideAppHandleInSplitPortrait;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT;
import static com.android.wm.shell.windowdecor.caption.apphandle.AppHandleIdentifier.AppHandleWindowingMode;
import static com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility.DragEventListener;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.DisabledEdge;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.DisabledEdge.NONE;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getFineResizeCornerSize;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getLargeResizeCornerSize;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getResizeEdgeHandleSize;
import static com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry.getResizeHandleEdgeInset;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.WindowConfiguration.WindowingMode;
import android.app.assist.AssistContent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.net.Uri;
import android.os.Handler;
import android.os.Trace;
import android.os.UserHandle;
import android.util.Size;
import android.view.Choreographer;
import android.view.Display;
import android.view.InsetsState;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.widget.ImageButton;
import android.window.DesktopExperienceFlags;
import android.window.DesktopModeFlags;
import android.window.TaskSnapshot;
import android.window.WindowContainerTransaction;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.policy.DesktopModeCompatPolicy;
import com.android.internal.policy.SystemBarUtils;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.Flags;
import com.android.wm.shell.R;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.apptoweb.AppToWebGenericLinksParser;
import com.android.wm.shell.apptoweb.AppToWebUtils;
import com.android.wm.shell.apptoweb.AssistContentRequester;
import com.android.wm.shell.apptoweb.DialogLifecycleListener;
import com.android.wm.shell.apptoweb.OpenByDefaultDialog;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayLayout;
import com.android.wm.shell.common.LockTaskChangeListener;
import com.android.wm.shell.common.MultiInstanceHelper;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.desktopmode.CaptionState;
import com.android.wm.shell.desktopmode.DesktopModeEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum;
import com.android.wm.shell.desktopmode.DesktopModeUtils;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository;
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController;
import com.android.wm.shell.shared.annotations.ShellBackgroundThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper;
import com.android.wm.shell.shared.desktopmode.DesktopConfig;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.shared.multiinstance.ManageWindowsViewContainer;
import com.android.wm.shell.splitscreen.SplitScreenController;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.caption.OccludingElement;
import com.android.wm.shell.windowdecor.caption.WindowDecorationViewHolder;
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleIdentifier;
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleViewHolder;
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder;
import com.android.wm.shell.windowdecor.caption.util.DefaultHeaderDimensions;
import com.android.wm.shell.windowdecor.common.DecorThemeUtil;
import com.android.wm.shell.windowdecor.common.ExclusionRegionListener;
import com.android.wm.shell.windowdecor.common.Theme;
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader;
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost;
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier;
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallback;
import com.android.wm.shell.windowdecor.dragresize.DragResizeInputListener;
import com.android.wm.shell.windowdecor.dragresize.DragResizeWindowGeometry;
import com.android.wm.shell.windowdecor.extension.TaskInfoKt;

import kotlin.Pair;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;

import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.MainCoroutineDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Defines visuals and behaviors of a window decoration of a caption bar and shadows. It works with
 * {@link DesktopModeWindowDecorViewModel}.
 *
 * The shadow's thickness is 20dp when the window is in focus and 5dp when the window isn't.
 *
 * @deprecated This class's logic is now split between {@link DefaultWindowDecoration},
 * {@link AppHeaderController}, and {@link AppHandleController}.
 */
@Deprecated
public class DesktopModeWindowDecoration extends WindowDecoration<WindowDecorLinearLayout>
        implements HandleMenuController, ManageWindowsMenuController, LayoutMenuController {
    private static final String TAG = "DesktopModeWindowDecoration";

    @VisibleForTesting
    static final long CLOSE_LAYOUT_MENU_DELAY_MS = 150L;

    private final @ShellMainThread Handler mHandler;
    private final @ShellMainThread ShellExecutor mMainExecutor;
    private final @ShellMainThread MainCoroutineDispatcher mMainDispatcher;
    private final @ShellMainThread CoroutineScope mMainScope;
    private final Transitions mTransitions;
    private final Choreographer mChoreographer;
    private final SyncTransactionQueue mSyncQueue;
    private final SplitScreenController mSplitScreenController;
    private final WindowManagerWrapper mWindowManagerWrapper;
    private final @NonNull WindowDecorTaskResourceLoader mTaskResourceLoader;
    private final DesktopState mDesktopState;
    private final DesktopConfig mDesktopConfig;
    private final WindowDecorationActions mWindowDecorationActions;
    private final LockTaskChangeListener mLockTaskChangeListener;

    private WindowDecorationViewHolder mWindowDecorViewHolder;
    private View.OnClickListener mOnCaptionButtonClickListener;
    private WindowDecorLinearLayout.GestureInterceptor mGestureInterceptor;
    private View.OnLongClickListener mOnCaptionLongClickListener;
    private View.OnGenericMotionListener mOnCaptionGenericMotionListener;
    private DragPositioningCallback mDragPositioningCallback;
    private DragResizeInputListener mDragResizeListener;
    private RelayoutParams mRelayoutParams = new RelayoutParams();
    private DisabledEdge mDisabledResizingEdge =
            NONE;
    private final WindowDecoration.RelayoutResult<WindowDecorLinearLayout> mResult =
            new WindowDecoration.RelayoutResult<>();

    private final Point mPositionInParent = new Point();
    private HandleMenu mHandleMenu;
    private boolean mMinimumInstancesFound;
    private ManageWindowsViewContainer mManageWindowsMenu;

    private LayoutMenu mLayoutMenu;

    private OpenByDefaultDialog mOpenByDefaultDialog;

    private ResizeVeil mResizeVeil;

    private CapturedLink mCapturedLink;
    private long mAppToWebEducationRequestTimestamp;
    private Uri mGenericLink;
    private Uri mWebUri;

    private ExclusionRegionListener mExclusionRegionListener;

    private final AppHeaderViewHolder.Factory mAppHeaderViewHolderFactory;
    private final AppHandleViewHolder.Factory mAppHandleViewHolderFactory;
    private final RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    private final LayoutMenuFactory mLayoutMenuFactory;
    private final HandleMenu.HandleMenuFactory mHandleMenuFactory;
    private final AppToWebGenericLinksParser mGenericLinksParser;
    private final AssistContentRequester mAssistContentRequester;
    private final DesktopModeCompatPolicy mDesktopModeCompatPolicy;
    private final FocusTransitionObserver mFocusTransitionObserver;
    private final PinnedLayerController mPinnedLayerController;
    private final DesktopTasksController mDesktopTasksController;
    private final DecorThemeUtil.Factory mDecorThemeUtilFactory;
    private final BubbleFeatureConfig mBubbleFeatureConfig;

    // Hover state for the layout menu and button. The menu will remain open as long as either of
    // these is true. See {@link #onMaximizeHoverStateChanged()}.
    private boolean mIsHeaderMaximizeButtonHovered = false;
    private boolean mIsLayoutMenuHovered = false;
    // Used to schedule the closing of the layout menu when neither of the button or menu are
    // being hovered. There's a small delay after stopping the hover, to allow a quick reentry
    // to cancel the close.
    private final Runnable mCloseLayoutMenuRunnable = this::closeLayoutMenu;
    private final MultiInstanceHelper mMultiInstanceHelper;
    private final WindowDecorCaptionRepository mWindowDecorCaptionRepository;
    private final DesktopUserRepositories mDesktopUserRepositories;
    private final DesktopModeUiEventLogger mDesktopModeUiEventLogger;
    private boolean mIsRecentsTransitionRunning = false;
    private boolean mIsDragging = false;
    /** The last calculated valid drag area of the task. */
    private Rect mLastValidDragArea = null;

    /**
     * Whether we're receiving a gesture received from {@link DragResizeInputListener} started in
     * the root view.
     */
    private boolean mInjectingGestureOfInterest = false;

    private final Function0<Unit> mCloseLayoutMenuFunction = () -> {
        closeLayoutMenu();
        return Unit.INSTANCE;
    };

    private final Function0<Unit> mCloseHandleMenuFunction = () -> {
        closeHandleMenu();
        return Unit.INSTANCE;
    };

    public DesktopModeWindowDecoration(
            Context context,
            @NonNull Context userContext,
            DisplayController displayController,
            @NonNull WindowDecorTaskResourceLoader taskResourceLoader,
            SplitScreenController splitScreenController,
            DesktopUserRepositories desktopUserRepositories,
            ShellTaskOrganizer taskOrganizer,
            ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl taskSurface,
            @ShellMainThread Handler handler,
            @ShellMainThread ShellExecutor mainExecutor,
            @ShellMainThread MainCoroutineDispatcher mainDispatcher,
            @ShellMainThread CoroutineScope mainScope,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            Transitions transitions,
            Choreographer choreographer,
            SyncTransactionQueue syncQueue,
            AppHeaderViewHolder.Factory appHeaderViewHolderFactory,
            AppHandleViewHolder.Factory appHandleViewHolderFactory,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            AppToWebGenericLinksParser genericLinksParser,
            AssistContentRequester assistContentRequester,
            @NonNull WindowDecorViewHostSupplier<WindowDecorViewHost> windowDecorViewHostSupplier,
            MultiInstanceHelper multiInstanceHelper,
            WindowDecorCaptionRepository windowDecorCaptionRepository,
            DesktopModeEventLogger desktopModeEventLogger,
            DesktopModeUiEventLogger desktopModeUiEventLogger,
            DesktopModeCompatPolicy desktopModeCompatPolicy,
            DesktopState desktopState,
            DesktopConfig desktopConfig,
            WindowDecorationActions windowDecorationActions,
            LockTaskChangeListener lockTaskChangeListener,
            FocusTransitionObserver focusTransitionObserver,
            PinnedLayerController pinnedLayerController,
            DesktopTasksController desktopTasksController,
            DecorThemeUtil.Factory decorThemeUtilFactory,
            BubbleFeatureConfig bubbleFeatureConfig) {
        this (context, userContext, displayController, taskResourceLoader, splitScreenController,
                desktopUserRepositories, taskOrganizer, taskInfo, taskSurface, handler,
                mainExecutor, mainDispatcher, mainScope, bgExecutor, transitions,
                choreographer, syncQueue, appHeaderViewHolderFactory, appHandleViewHolderFactory,
                rootTaskDisplayAreaOrganizer, genericLinksParser, assistContentRequester,
                SurfaceControl.Builder::new, SurfaceControl.Transaction::new,
                WindowContainerTransaction::new, SurfaceControl::new, new WindowManagerWrapper(
                        context.getSystemService(WindowManager.class)),
                new SurfaceControlViewHostFactory() {},
                windowDecorViewHostSupplier,
                DefaultLayoutMenuFactory.INSTANCE,
                HandleMenu.HandleMenuFactory.INSTANCE, multiInstanceHelper,
                windowDecorCaptionRepository, desktopModeEventLogger,
                desktopModeUiEventLogger, desktopModeCompatPolicy,
                desktopState, desktopConfig, windowDecorationActions, lockTaskChangeListener,
                focusTransitionObserver, pinnedLayerController, desktopTasksController,
                decorThemeUtilFactory, bubbleFeatureConfig);
    }

    DesktopModeWindowDecoration(
            Context context,
            @NonNull Context userContext,
            DisplayController displayController,
            @NonNull WindowDecorTaskResourceLoader taskResourceLoader,
            SplitScreenController splitScreenController,
            DesktopUserRepositories desktopUserRepositories,
            ShellTaskOrganizer taskOrganizer,
            ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl taskSurface,
            @ShellMainThread Handler handler,
            @ShellMainThread ShellExecutor mainExecutor,
            @ShellMainThread MainCoroutineDispatcher mainDispatcher,
            @ShellMainThread CoroutineScope mainScope,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            Transitions transitions,
            Choreographer choreographer,
            SyncTransactionQueue syncQueue,
            AppHeaderViewHolder.Factory appHeaderViewHolderFactory,
            AppHandleViewHolder.Factory appHandleViewHolderFactory,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            AppToWebGenericLinksParser genericLinksParser,
            AssistContentRequester assistContentRequester,
            Supplier<SurfaceControl.Builder> surfaceControlBuilderSupplier,
            Supplier<SurfaceControl.Transaction> surfaceControlTransactionSupplier,
            Supplier<WindowContainerTransaction> windowContainerTransactionSupplier,
            Supplier<SurfaceControl> surfaceControlSupplier,
            WindowManagerWrapper windowManagerWrapper,
            SurfaceControlViewHostFactory surfaceControlViewHostFactory,
            @NonNull WindowDecorViewHostSupplier<WindowDecorViewHost> windowDecorViewHostSupplier,
            LayoutMenuFactory layoutMenuFactory,
            HandleMenu.HandleMenuFactory handleMenuFactory,
            MultiInstanceHelper multiInstanceHelper,
            WindowDecorCaptionRepository windowDecorCaptionRepository,
            DesktopModeEventLogger desktopModeEventLogger,
            DesktopModeUiEventLogger desktopModeUiEventLogger,
            DesktopModeCompatPolicy desktopModeCompatPolicy,
            DesktopState desktopState,
            DesktopConfig desktopConfig,
            WindowDecorationActions windowDecorationActions,
            LockTaskChangeListener lockTaskChangeListener,
            FocusTransitionObserver focusTransitionObserver,
            PinnedLayerController pinnedLayerController,
            DesktopTasksController desktopTasksController,
            DecorThemeUtil.Factory decorThemeUtilFactory,
            BubbleFeatureConfig bubbleFeatureConfig) {
        super(context, handler, transitions, userContext, displayController, taskOrganizer,
                taskInfo, taskSurface, surfaceControlBuilderSupplier,
                surfaceControlTransactionSupplier, windowContainerTransactionSupplier,
                surfaceControlSupplier, surfaceControlViewHostFactory, windowDecorViewHostSupplier,
                desktopModeEventLogger, bgExecutor);
        mSplitScreenController = splitScreenController;
        mHandler = handler;
        mMainExecutor = mainExecutor;
        mMainDispatcher = mainDispatcher;
        mMainScope = mainScope;
        mTransitions = transitions;
        mChoreographer = choreographer;
        mSyncQueue = syncQueue;
        mAppHeaderViewHolderFactory = appHeaderViewHolderFactory;
        mAppHandleViewHolderFactory = appHandleViewHolderFactory;
        mRootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer;
        mGenericLinksParser = genericLinksParser;
        mAssistContentRequester = assistContentRequester;
        mLayoutMenuFactory = layoutMenuFactory;
        mHandleMenuFactory = handleMenuFactory;
        mMultiInstanceHelper = multiInstanceHelper;
        mWindowManagerWrapper = windowManagerWrapper;
        mWindowDecorCaptionRepository = windowDecorCaptionRepository;
        mDesktopUserRepositories = desktopUserRepositories;
        mTaskResourceLoader = taskResourceLoader;
        mTaskResourceLoader.onWindowDecorCreated(taskInfo);
        mDesktopModeCompatPolicy = desktopModeCompatPolicy;
        mDesktopModeUiEventLogger = desktopModeUiEventLogger;
        mDesktopState = desktopState;
        mDesktopConfig = desktopConfig;
        mWindowDecorationActions = windowDecorationActions;
        mLockTaskChangeListener = lockTaskChangeListener;
        mFocusTransitionObserver = focusTransitionObserver;
        mPinnedLayerController = pinnedLayerController;
        mDesktopTasksController = desktopTasksController;
        mDecorThemeUtilFactory = decorThemeUtilFactory;
        mBubbleFeatureConfig = bubbleFeatureConfig;
    }

    /** Returns the last valid drag area of the task or null if the task cannot be dragged. */
    @Nullable
    public Rect getLastValidDragArea() {
        return mLastValidDragArea;
    }

    /** Returns the valid drag area of the task or null if not draggable. */
    @Nullable
    public Rect getValidDragArea() {
        return getValidDragArea(mTaskInfo.displayId);
    }

    /** Returns the valid drag area of the task for a specified display or null if not draggable. */
    @Nullable
    public Rect getValidDragArea(int displayId) {
        if (displayId == mTaskInfo.displayId) {
            return mLastValidDragArea;
        }
        return calculateValidDragArea(displayId);
    }


    /**
     * Adds a drag resize observer that gets notified on the task being drag resized.
     *
     * @param dragResizeListener The observing object to be added.
     */
    public void addDragResizeListener(DragEventListener dragResizeListener) {
        mTaskDragResizer.addDragEventListener(dragResizeListener);
    }

    /**
     * Removes an already existing drag resize observer.
     *
     * @param dragResizeListener observer to be removed.
     */
    public void removeDragResizeListener(DragEventListener dragResizeListener) {
        mTaskDragResizer.removeDragEventListener(dragResizeListener);
    }

    void setCaptionListeners(
            WindowDecorLinearLayout.GestureInterceptor gestureInterceptor,
            View.OnLongClickListener onLongClickListener,
            View.OnGenericMotionListener onGenericMotionListener) {
        mGestureInterceptor = gestureInterceptor;
        mOnCaptionLongClickListener = onLongClickListener;
        mOnCaptionGenericMotionListener = onGenericMotionListener;
    }

    void setExclusionRegionListener(ExclusionRegionListener exclusionRegionListener) {
        mExclusionRegionListener = exclusionRegionListener;
    }

    void setDragPositioningCallback(DragPositioningCallback dragPositioningCallback) {
        mDragPositioningCallback = dragPositioningCallback;
    }

    @Override
    void onExclusionRegionChanged(@NonNull Region exclusionRegion) {
        if (isAppHandle(mWindowDecorViewHolder)) {
            // Avoid unnecessary relayouts for app handle. See b/383672263
            return;
        }
        relayout(mTaskInfo, mHasGlobalFocus, exclusionRegion);
    }

    @Override
    void relayout(ActivityManager.RunningTaskInfo taskInfo, boolean hasGlobalFocus,
            @NonNull Region displayExclusionRegion) {
        final SurfaceControl.Transaction t = mSurfaceControlTransactionSupplier.get();
        // The visibility, crop and position of the task should only be set when a task is
        // fluid resizing. In all other cases, it is expected that the transition handler sets
        // those task properties to allow the handler time to animate with full control of the task
        // leash. In general, allowing the window decoration to set any of these is likely to cause
        // incorrect frames and flickering because relayouts from TaskListener#onTaskInfoChanged
        // aren't synchronized with shell transition callbacks, so if they come too early it
        // might show/hide or crop the task at a bad time.
        // Fluid resizing is exempt from this because it intentionally doesn't use shell
        // transitions to resize the task, so onTaskInfoChanged relayouts is the only way to make
        // sure the crop is set correctly.
        final boolean shouldSetTaskVisibilityPositionAndCrop =
                !mDesktopConfig.isVeiledResizeEnabled()
                        && mTaskDragResizer.isResizingOrAnimating();
        // For headers only (i.e. in freeform): use |applyStartTransactionOnDraw| so that the
        // transaction (that applies task crop) is synced with the buffer transaction (that draws
        // the View). Both will be shown on screen at the same, whereas applying them independently
        // causes flickering. See b/270202228.
        final boolean applyTransactionOnDraw = taskInfo.isFreeform();
        relayout(taskInfo, t, t, applyTransactionOnDraw, shouldSetTaskVisibilityPositionAndCrop,
                hasGlobalFocus, displayExclusionRegion, /* inSyncWithTransition= */ false,
                getLeash());
        if (!applyTransactionOnDraw) {
            t.apply();
        }
    }

    /**
     * Disables resizing for the given edge.
     *
     * @param disabledResizingEdge edge to disable.
     * @param shouldDelayUpdate whether the update should be executed immediately or delayed.
     */
    public void updateDisabledResizingEdge(
            DragResizeWindowGeometry.DisabledEdge disabledResizingEdge, boolean shouldDelayUpdate) {
        mDisabledResizingEdge = disabledResizingEdge;
        final boolean inFullImmersive = mDesktopUserRepositories.getCurrent()
                .isTaskInFullImmersiveState(mTaskInfo.taskId);
        if (shouldDelayUpdate) {
            return;
        }
        updateDragResizeListenerIfNeeded(mDecorationContainerSurface, inFullImmersive);
    }

    void relayout(ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl.Transaction startT, SurfaceControl.Transaction finishT,
            boolean applyStartTransactionOnDraw, boolean shouldSetTaskVisibilityPositionAndCrop,
            boolean hasGlobalFocus, @NonNull Region displayExclusionRegion,
            boolean inSyncWithTransition, SurfaceControl taskSurface) {
        Trace.beginSection("DesktopModeWindowDecoration#relayout");

        setCapturedLink(taskInfo.capturedLink, taskInfo.capturedLinkTimestamp);

        if (DesktopExperienceFlags.ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue()) {
            final Context dc = mDisplayController.getDisplayContext(taskInfo.displayId);
            if (dc != null) {
                mWindowManagerWrapper.updateWindowManager(dc.getSystemService(WindowManager.class));
            }
        }

        // If we get a relayout call while hovering over maximize button in the app header but
        // the task has lost focus, explicitly cancel the hover (since we don't get a HOVER_EXIT
        // signal in this case).
        if (!taskInfo.isFocused && mIsHeaderMaximizeButtonHovered) {
            setHeaderMaximizeButtonHovered(false);
            onLayoutButtonHoverExit();
        }

        if (isHandleMenuActive()) {
            mHandleMenu.relayout(
                    startT,
                    taskInfo.configuration,
                    mResult.mCaptionX,
                    // Add top padding to the caption Y so that the menu is shown over what is the
                    // actual contents of the caption, ignoring padding. This is currently relevant
                    // to the Header in desktop immersive.
                    mResult.mCaptionY + mResult.mCaptionTopPadding);
        }

        final Configuration oldConfig = mWindowDecorConfig;

        final boolean inFullImmersive = mDesktopUserRepositories.getProfile(taskInfo.userId)
                .isTaskInFullImmersiveState(taskInfo.taskId);
        updateRelayoutParams(mRelayoutParams, mContext, taskInfo, mSplitScreenController,
                applyStartTransactionOnDraw, shouldSetTaskVisibilityPositionAndCrop,
                mIsStatusBarVisible, mIsKeyguardVisibleAndOccluded, inFullImmersive,
                mIsDragging, mDisplayController.getInsetsState(taskInfo.displayId), hasGlobalFocus,
                displayExclusionRegion,
                /* shouldIgnoreCornerRadius= */ mIsRecentsTransitionRunning,
                mDesktopModeCompatPolicy.shouldExcludeCaptionFromAppBounds(taskInfo),
                mDesktopConfig, inSyncWithTransition,
                mLockTaskChangeListener.isTaskLocked(),
                /* occludingElementsCalculator = */ () -> getOccludingElements(),
                mDecorThemeUtilFactory);

        final Configuration newConfig = mRelayoutParams.mWindowDecorConfig;

        boolean configChanged = false;
        if (oldConfig != null && newConfig != null) {
            final int diff = newConfig.diff(oldConfig);
            configChanged = (diff & (CONFIG_UI_MODE | CONFIG_LOCALE | CONFIG_FONT_SCALE)) != 0;
        }

        if (isOpenByDefaultDialogActive()) {
            if (configChanged) {
                // Dismiss the old dialog and create a new one.
                // createOpenByDefaultDialog() will use the new mDecorWindowContext.
                mOpenByDefaultDialog.dismiss();
                createOpenByDefaultDialog();
            } else {
                // No config change, just update layout bounds.
                mOpenByDefaultDialog.relayout(taskInfo);
            }
        }

        final WindowDecorLinearLayout oldRootView = mResult.mRootView;
        final SurfaceControl oldDecorationSurface = mDecorationContainerSurface;
        final WindowContainerTransaction wct = new WindowContainerTransaction();

        relayout(mRelayoutParams, startT, finishT, wct, oldRootView, taskSurface, mResult);
        // After this line, mTaskInfo is up-to-date and should be used instead of taskInfo

        if (!wct.isEmpty()) {
            Trace.beginSection("DesktopModeWindowDecoration#relayout-applyWCT");
            mBgExecutor.execute(() -> mTaskOrganizer.applyTransaction(wct));
            Trace.endSection();
        }

        if (mResult.mRootView == null) {
            // This means something blocks the window decor from showing, e.g. the task is hidden.
            // Nothing is set up in this case including the decoration surface.
            notifyNoCaptionHandle();
            mExclusionRegionListener.onExclusionRegionDismissed(mTaskInfo.taskId);
            disposeStatusBarInputLayer();
            Trace.endSection(); // DesktopModeWindowDecoration#relayout
            return;
        }

        final boolean isNewView = oldRootView != mResult.mRootView && taskInfo.isVisibleRequested;
        if (isNewView) {
            disposeStatusBarInputLayer();
            mWindowDecorViewHolder = createViewHolder();
            loadTaskNameAndIconInBackground((name, icon) -> {
                final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
                if (appHeader != null) {
                    appHeader.setAppName(name);
                    appHeader.setAppIcon(icon);
                    notifyCaptionStateChanged();
                }
                return Unit.INSTANCE;
            });
        } else if (taskInfo.isVisibleRequested && asAppHeader(mWindowDecorViewHolder) != null) {
            mTaskResourceLoader.loadIfInvalid(mTaskInfo, (name, icon) -> {
                final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
                if (appHeader != null) {
                    appHeader.setAppName(name);
                    appHeader.setAppIcon(icon);
                    notifyCaptionStateChanged();
                }
                return Unit.INSTANCE;
            });
        }

        notifyCaptionStateChanged();
        Trace.beginSection("DesktopModeWindowDecoration#relayout-bindData");
        if (isAppHandle(mWindowDecorViewHolder)) {
            updateAppHandleViewHolder();
        } else {
            updateAppHeaderViewHolder(inFullImmersive, hasGlobalFocus);
        }
        Trace.endSection();

        mLastValidDragArea = calculateValidDragArea();

        if (!hasGlobalFocus || (Flags.hideAppHandleInSplitPortrait() && !isCaptionVisible())) {
            closeHandleMenu();
            closeManageWindowsMenu();
            closeLayoutMenu();
        }
        updateDragResizeListenerIfNeeded(oldDecorationSurface, inFullImmersive);
        updateLayoutMenu(startT, inFullImmersive);
        Trace.endSection(); // DesktopModeWindowDecoration#relayout
    }

    private List<OccludingElement> getOccludingElements() {
        final AppHeaderViewHolder header = asAppHeader(mWindowDecorViewHolder);
        final List<OccludingElement> elements;
        if (header == null) {
            elements = List.of();
        } else {
            elements = header.getOccludingElements();
        }
        return elements;
    }

    /**
     * Loads the task's name and icon in a background thread (if they are not cached) and posts the
     * results back in the main thread.
     */
    private void loadTaskNameAndIconInBackground(Function2<CharSequence, Bitmap, Unit> onResult) {
        if (mWindowDecorViewHolder == null) return;
        if (asAppHeader(mWindowDecorViewHolder) == null) {
            // Only needed when drawing a header.
            return;
        }
        mTaskResourceLoader.getNameAndHeaderIcon(mTaskInfo, onResult);
    }

    private boolean showInputLayer() {
        // Don't show the input layer during the recents transition, otherwise it could become
        // touchable while in overview, during quick-switch or even for a short moment after going
        // Home.
        return isCaptionVisible() && !mIsRecentsTransitionRunning;
    }

    private boolean isCaptionVisible() {
        return mTaskInfo.isVisible && mIsCaptionVisible;
    }

    private void setCapturedLink(Uri capturedLink, long timeStamp) {
        if (capturedLink == null
                || (mCapturedLink != null && mCapturedLink.mTimeStamp == timeStamp)) {
            return;
        }
        mCapturedLink = new CapturedLink(capturedLink, timeStamp);
    }

    /**
     * Updates last App-to-Web education request timestamp. Returns true if new request to show
     * education has been received.
     */
    Boolean updateAppToWebEducationRequestTimestamp(
            Long latestOpenInBrowserEducationTimestamp
    ) {
        if (latestOpenInBrowserEducationTimestamp == 0L
                || latestOpenInBrowserEducationTimestamp == mAppToWebEducationRequestTimestamp
        ) {
            return false;
        }
        mAppToWebEducationRequestTimestamp = latestOpenInBrowserEducationTimestamp;
        return true;
    }

    @Nullable
    private Intent getBrowserLink() {
        final Uri browserLink;
        if (mWebUri != null) {
            browserLink = mWebUri;
        } else if (isCapturedLinkAvailable()) {
            browserLink = mCapturedLink.mUri;
        } else {
            browserLink = mGenericLink;
        }

        if (browserLink == null) return null;
        return AppToWebUtils.getBrowserIntent(browserLink, mContext.getPackageManager(),
                mUserContext.getUserId());

    }

    @Nullable
    private Intent getAppLink() {
        return mWebUri == null ? null
                : AppToWebUtils.getAppIntent(mWebUri, mContext.getPackageManager(),
                        mUserContext.getUserId());
    }

    private boolean isBrowserApp() {
        final ComponentName baseActivity = mTaskInfo.baseActivity;
        return baseActivity != null && AppToWebUtils.isBrowserApp(mContext,
                baseActivity.getPackageName(), mUserContext.getUserId());
    }

    UserHandle getUser() {
        return mUserContext.getUser();
    }

    private void updateDragResizeListenerIfNeeded(@Nullable SurfaceControl containerSurface,
            boolean inFullImmersive) {
        final boolean taskPositionChanged = !mTaskInfo.positionInParent.equals(mPositionInParent);
        if (!isDragResizable(mTaskInfo, inFullImmersive)) {
            if (taskPositionChanged) {
                // We still want to track caption bar's exclusion region on a non-resizeable task.
                updateExclusionRegion(inFullImmersive);
            }
            closeDragResizeListener();
            return;
        }
        updateDragResizeListener(containerSurface,
                (geometryChanged) -> {
                    if (geometryChanged || taskPositionChanged) {
                        updateExclusionRegion(inFullImmersive);
                    }
                });
    }

    private void updateDragResizeListener(@Nullable SurfaceControl containerSurface,
            Consumer<Boolean> onUpdateFinished) {
        final boolean containerSurfaceChanged = containerSurface != mDecorationContainerSurface;
        final boolean isFirstDragResizeListener = mDragResizeListener == null;
        final boolean shouldCreateListener = containerSurfaceChanged || isFirstDragResizeListener;
        if (containerSurfaceChanged) {
            closeDragResizeListener();
        }
        if (shouldCreateListener) {
            mDragResizeListener = new DragResizeInputListener(
                    mContext,
                    WindowManagerGlobal.getWindowSession(),
                    mMainExecutor,
                    mBgExecutor,
                    mHandler,
                    mChoreographer,
                    mDisplay.getDisplayId(),
                    mDecorationContainerSurface,
                    mDragPositioningCallback,
                    mSurfaceControlBuilderSupplier,
                    event -> {
                        final boolean isDown = event.getAction() == ACTION_DOWN;
                        final boolean isUpOrCancel =
                                event.getAction() == ACTION_UP
                                        || event.getAction() == ACTION_CANCEL;
                        final float x = event.getX();
                        final float y = event.getY();
                        final View rootView = mResult.mRootView;
                        final float left = rootView.getLeft();
                        final float top = rootView.getTop();
                        event.offsetLocation(left, top);
                        if (isDown) {
                            mInjectingGestureOfInterest = x >= 0 && y >= 0
                                    && x < rootView.getWidth() && y < rootView.getHeight();
                        }
                        if (mInjectingGestureOfInterest) {
                            rootView.dispatchTouchEvent(event);
                        }
                        if (isUpOrCancel) {
                            mInjectingGestureOfInterest = false;
                        }
                        event.offsetLocation(-left, -top);
                    });
        }
        final DragResizeInputListener newListener = mDragResizeListener;
        final int touchSlop = ViewConfiguration.get(mResult.mRootView.getContext())
                .getScaledTouchSlop();
        final Resources res = mResult.mRootView.getResources();
        final DragResizeWindowGeometry newGeometry = new DragResizeWindowGeometry(
                mResult.mCornerRadius,
                new Size(mResult.mWidth, mResult.mHeight),
                getResizeEdgeHandleSize(res), getResizeHandleEdgeInset(res),
                getFineResizeCornerSize(res), getLargeResizeCornerSize(res),
                mDisabledResizingEdge);
        newListener.addInitializedCallback(() -> {
            onUpdateFinished.accept(newListener.setGeometry(newGeometry, touchSlop));
        });
    }

    private static boolean isDragResizable(ActivityManager.RunningTaskInfo taskInfo,
            boolean inFullImmersive) {
        if (inFullImmersive) {
            // Task cannot be resized in full immersive.
            return false;
        }
        return taskInfo.isFreeform();
    }

    private void notifyCaptionStateChanged() {
        if (!isCaptionVisible()) {
            notifyNoCaptionHandle();
        } else if (isAppHandle(mWindowDecorViewHolder)) {
            // App handle is visible since `mWindowDecorViewHolder` is of type
            // [AppHandleViewHolder].
            final CaptionState captionState = new CaptionState.AppHandle(
                    mTaskInfo,
                    isHandleMenuActive(),
                    getCurrentAppHandleBounds(),
                    getAppHandleIdentifier(),
                    mHasGlobalFocus);
            mWindowDecorCaptionRepository.notifyCaptionChanged(captionState);
        } else {
            // App header is visible since `mWindowDecorViewHolder` is of type
            // [AppHeaderViewHolder].
            final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
            if (appHeader != null) {
                appHeader.runOnAppChipGlobalLayout(
                        () -> {
                            notifyAppHeaderStateChanged();
                            return Unit.INSTANCE;
                        });
            }
        }
    }

    /**
     * Returns true if there is an available browser link and an available browser app that can
     * open the link.
     */
    boolean isBrowserSessionAvailable() {
        // Checks to see that there is a browser application that can open the link
        if (mDecorWindowContext.getPackageManager()
                .getDefaultBrowserPackageNameAsUser(mUserContext.getUserId()) == null) {
            return false;
        }
        return mWebUri != null || isCapturedLinkAvailable() || mGenericLink != null;
    }

    boolean isCapturedLinkAvailable() {
        return mCapturedLink != null && !mCapturedLink.mUsed;
    }

    private void onCapturedLinkUsed() {
        if (mCapturedLink != null) {
            mCapturedLink.setUsed();
        }
    }

    private void notifyNoCaptionHandle() {
        mWindowDecorCaptionRepository.notifyCaptionChanged(
                new CaptionState.NoCaption(mTaskInfo.taskId));
    }

    /**
     * Returns app handle bounds if app handle is visible. Otherwise, returns empty Rect.
     */
    private Rect getCurrentAppHandleBounds() {
        if (!isAppHandle(mWindowDecorViewHolder) || !isCaptionVisible()) {
            return new Rect();
        }

        final Rect handleBounds = new Rect(
                mResult.mCaptionX,
                mResult.mCaptionY,
                mResult.mCaptionX + mResult.mCaptionWidth,
                mResult.mCaptionY + mResult.mCaptionHeight);
        if (mSplitScreenController.getSplitPosition(mTaskInfo.taskId)
                == SPLIT_POSITION_BOTTOM_OR_RIGHT
        ) {
            if (mSplitScreenController.isLeftRightSplit()) {
                final Rect rightStageBounds = new Rect();
                mSplitScreenController.getStageBounds(new Rect(), rightStageBounds);
                handleBounds.offset(rightStageBounds.left, 0);
            } else {
                final Rect bottomStageBounds = new Rect();
                mSplitScreenController.getRefStageBounds(new Rect(), bottomStageBounds);
                handleBounds.offset(0, bottomStageBounds.top);
            }
        }

        return handleBounds;
    }

    private void notifyAppHeaderStateChanged() {
        final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
        if (appHeader == null) {
            return;
        }
        final Rect appChipPositionInWindow = appHeader.getAppChipLocationInWindow();
        final Rect taskBounds = mTaskInfo.configuration.windowConfiguration.getBounds();
        final Rect appChipGlobalPosition = new Rect(
                taskBounds.left + appChipPositionInWindow.left,
                taskBounds.top + appChipPositionInWindow.top,
                taskBounds.left + appChipPositionInWindow.right,
                taskBounds.top + appChipPositionInWindow.bottom);
        final CaptionState captionState = new CaptionState.AppHeader(
                mTaskInfo,
                isHandleMenuActive(),
                appChipGlobalPosition,
                mHasGlobalFocus
        );

        mWindowDecorCaptionRepository.notifyCaptionChanged(captionState);
    }

    /** Updates app handle position and notifies [AppHandleNotifier] of any changes. */
    private AppHandleIdentifier getAppHandleIdentifier() {
        return new AppHandleIdentifier(
                getCurrentAppHandleBounds(),
                mTaskInfo.displayId,
                mTaskInfo.taskId,
                getAppHandleIdentifierWindowingMode()
        );
    }

    /**
     * Returns the windowing mode of the App Handle. Throws an {@link IllegalArgumentException} if
     * task does not have an app handle
     */
    private AppHandleWindowingMode getAppHandleIdentifierWindowingMode() {
        if (BubbleFlagHelper.enableBubbleToFullscreen()
                && !mDesktopState.isDesktopModeSupportedOnDisplay(mDisplay)) {
            return AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_BUBBLE;
        }
        if (mSplitScreenController.isTaskInSplitScreen(mTaskInfo.taskId)) {
            return AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_SPLIT_SCREEN;
        }
        if (isAppHandle(mWindowDecorViewHolder)) {
            return AppHandleWindowingMode.APP_HANDLE_WINDOWING_MODE_FULLSCREEN;
        }
        throw new IllegalArgumentException("Attempting to get the AppHandleWindowingMode of a task "
                + "that does not have an app handle");
    }

    private void updateLayoutMenu(SurfaceControl.Transaction startT, boolean inFullImmersive) {
        if (!isDragResizable(mTaskInfo, inFullImmersive) || !isLayoutMenuActive()) {
            return;
        }
        if (!mTaskInfo.isVisible()) {
            closeLayoutMenu();
        } else {
            mLayoutMenu.positionMenu(startT);
        }
    }

    private Point determineHandlePosition() {
        final Point position = new Point(mResult.mCaptionX, 0);
        if (mSplitScreenController.getSplitPosition(mTaskInfo.taskId)
                == SPLIT_POSITION_BOTTOM_OR_RIGHT
        ) {
            if (mSplitScreenController.isLeftRightSplit()) {
                // If this is the right split task, add left stage's width.
                final Rect leftStageBounds = new Rect();
                mSplitScreenController.getStageBounds(leftStageBounds, new Rect());
                position.x += leftStageBounds.width();
            } else {
                final Rect bottomStageBounds = new Rect();
                mSplitScreenController.getRefStageBounds(new Rect(), bottomStageBounds);
                position.y += bottomStageBounds.top;
            }
        }
        return position;
    }

    /**
     * Dispose of the view used to forward inputs in status bar region. Intended to be
     * used any time handle is no longer visible.
     */
    void disposeStatusBarInputLayer() {
        if (!isAppHandle(mWindowDecorViewHolder)
                || !DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
            return;
        }
        asAppHandle(mWindowDecorViewHolder).disposeStatusBarInputLayer();
    }

    /** Update the view holder for app handle. */
    private void updateAppHandleViewHolder() {
        if (!isAppHandle(mWindowDecorViewHolder)) return;
        asAppHandle(mWindowDecorViewHolder).bindData(new AppHandleViewHolder.HandleData(
                mTaskInfo, determineHandlePosition(), mResult.mCaptionWidth,
                mResult.mCaptionHeight, /* showInputLayer= */ showInputLayer(),
                /* isCaptionVisible= */ isCaptionVisible()
        ));
    }

    /** Update the view holder for app header. */
    private void updateAppHeaderViewHolder(boolean inFullImmersive, boolean hasGlobalFocus) {
        if (!isAppHeader(mWindowDecorViewHolder)) return;
        final int displayId = mTaskInfo.displayId;
        final DisplayLayout displayLayout = mDisplayController.getDisplayLayout(displayId);
        if (displayLayout == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                    "%s: Display %d is not found, task displayId might be stale", TAG, displayId);
            return;
        }
        asAppHeader(mWindowDecorViewHolder).bindData(new AppHeaderViewHolder.HeaderData(
                mTaskInfo,
                DesktopModeUtils.isTaskMaximized(mTaskInfo, displayLayout),
                inFullImmersive,
                hasGlobalFocus,
                /* maximizeHoverEnabled= */ canOpenLayoutMenu(
                    /* animatingTaskResizeOrReposition= */ false),
                isCaptionVisible()
        ));
    }

    private WindowDecorationViewHolder createViewHolder() {
        if (mRelayoutParams.mLayoutResId == R.layout.desktop_mode_app_handle) {
            return mAppHandleViewHolderFactory.create(
                    mResult.mRootView,
                    mDecorWindowContext,
                    mWindowDecorationActions,
                    mGestureInterceptor,
                    mWindowManagerWrapper,
                    mHandler,
                    mDesktopModeUiEventLogger,
                    mDecorThemeUtilFactory
            );
        } else if (mRelayoutParams.mLayoutResId == R.layout.desktop_mode_app_header) {
            return mAppHeaderViewHolderFactory.create(
                    mResult.mRootView,
                    mDecorWindowContext,
                    mWindowDecorationActions,
                    mGestureInterceptor,
                    mOnCaptionLongClickListener,
                    mOnCaptionGenericMotionListener,
                    /* onMaximizeHoverAnimationFinishedListener= */ () -> {
                        createLayoutMenu();
                        return Unit.INSTANCE;
                    },
                    /* onOpenMenuClicked= */ () -> {
                        mWindowDecorationActions.onOpenHandleMenu(mTaskInfo.taskId);
                        return Unit.INSTANCE;
                    },
                    mDesktopModeUiEventLogger,
                    /* dimensions= */ new DefaultHeaderDimensions(
                            mDecorWindowContext.getResources()),
                    mFocusTransitionObserver,
                    mDecorThemeUtilFactory
                    );
        }
        throw new IllegalArgumentException("Unexpected layout resource id");
    }

    private boolean isAppHandle(WindowDecorationViewHolder viewHolder) {
        return viewHolder instanceof AppHandleViewHolder;
    }

    private boolean isAppHeader(WindowDecorationViewHolder viewHolder) {
        return viewHolder instanceof AppHeaderViewHolder;
    }

    @Nullable
    private AppHandleViewHolder asAppHandle(WindowDecorationViewHolder viewHolder) {
        if (viewHolder instanceof AppHandleViewHolder) {
            return (AppHandleViewHolder) viewHolder;
        }
        return null;
    }

    @Nullable
    private AppHeaderViewHolder asAppHeader(WindowDecorationViewHolder viewHolder) {
        if (viewHolder instanceof AppHeaderViewHolder) {
            return (AppHeaderViewHolder) viewHolder;
        }
        return null;
    }

    @VisibleForTesting
    static void updateRelayoutParams(
            RelayoutParams relayoutParams,
            Context context,
            ActivityManager.RunningTaskInfo taskInfo,
            SplitScreenController splitScreenController,
            boolean applyStartTransactionOnDraw,
            boolean shouldSetTaskVisibilityPositionAndCrop,
            boolean isStatusBarVisible,
            boolean isKeyguardVisibleAndOccluded,
            boolean inFullImmersiveMode,
            boolean isDragging,
            @NonNull InsetsState displayInsetsState,
            boolean hasGlobalFocus,
            @NonNull Region displayExclusionRegion,
            boolean shouldIgnoreCornerRadius,
            boolean shouldExcludeCaptionFromAppBounds,
            DesktopConfig desktopConfig,
            boolean inSyncWithTransition,
            boolean isTaskLocked,
            Supplier<List<OccludingElement>> occludingElementsCalculator,
            DecorThemeUtil.Factory decorThemeUtilFactory) {
        final int captionLayoutId = getDesktopModeWindowDecorLayoutId(taskInfo.getWindowingMode());
        final boolean isAppHeader =
                captionLayoutId == R.layout.desktop_mode_app_header;
        final boolean isAppHandle = captionLayoutId == R.layout.desktop_mode_app_handle;
        relayoutParams.reset();
        relayoutParams.mRunningTaskInfo = taskInfo;
        relayoutParams.mLayoutResId = captionLayoutId;
        relayoutParams.mCaptionHeightCalculator = getCaptionHeightCalculator(
                taskInfo.getWindowingMode());
        relayoutParams.mCaptionWidthId = getCaptionWidthId(relayoutParams.mLayoutResId);
        relayoutParams.mHasGlobalFocus = hasGlobalFocus;
        relayoutParams.mDisplayExclusionRegion.set(displayExclusionRegion);
        // Allow the handle view to be delayed since the handle is just a small addition to the
        // window, whereas the header cannot be delayed because it is expected to be visible from
        // the first frame.
        relayoutParams.mAsyncViewHost = isAppHandle;
        relayoutParams.mOccludingElementsCalculator = occludingElementsCalculator;

        boolean showCaption;
        if (isDragging) {
            // If the task is being dragged, the caption should not be hidden so that it continues
            // receiving input
            showCaption = true;
        } else {
            if (inFullImmersiveMode) {
                showCaption = (isStatusBarVisible && !isKeyguardVisibleAndOccluded);
            } else {
                showCaption = taskInfo.isFreeform()
                        || (isStatusBarVisible && !isKeyguardVisibleAndOccluded);
            }

            if (!taskInfo.isFreeform()) {
                showCaption = showCaption && !isTaskLocked;
            }
        }
        if (isAppHandle && shouldHideAppHandleInSplitPortrait(
                splitScreenController, taskInfo.taskId, null, context.getResources())) {
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "Hiding app handle for "
                    + "taskId=%d (large screen top/bottom split)", taskInfo.taskId);
            showCaption = false;
        }

        relayoutParams.mIsCaptionVisible = showCaption;
        final boolean isBottomSplit = !splitScreenController.isLeftRightSplit()
                && splitScreenController.getSplitPosition(taskInfo.taskId)
                == SPLIT_POSITION_BOTTOM_OR_RIGHT;
        relayoutParams.mIsInsetSource = !shouldExcludeCaptionFromAppBounds
                && ((isAppHeader && !inFullImmersiveMode) || isBottomSplit);
        if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            relayoutParams.mInputFeatures |=
                    WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH;
        }
        if (isAppHeader) {
            if (TaskInfoKt.isTransparentCaptionBarAppearance(taskInfo)) {
                // The app is requesting to customize the caption bar, which means input on
                // customizable/exclusion regions must go to the app instead of to the system.
                // Custom touchable regions OR spy windows are usually sufficient to satisfy this
                // requirement for the general case, but some edge cases make it so we actually
                // need both:
                // 1) Spy window by itself does not let a11y services "see" through the window and
                // focus the custom content. The touchable region carveout helps here.
                // 2) When the app has a modal window on top of the window that reports exclusion
                // regions, the modal window actually blocks the exclusion region from being
                // reported to SystemUI, which prevents the window decoration from correctly
                // setting the touchable region (of the caption) and thus touching the custom
                // region has the input consumed by the caption and makes it impossible for the
                // modal to be closed in this region, see b/414521306.

                // Set the touchable region of the caption to only the areas where input should
                // be handled by the system (i.e. non custom-excluded areas). The region will
                // be calculated based on occluding caption elements and exclusion areas
                // reported by the app.
                relayoutParams.mLimitTouchRegionToSystemAreas = true;
                // Also allow input to fall through to the windows below so that the app can
                // respond to input events on their custom content, but more precisely to allow
                // the first motion event over a modal window to fall through and dismiss the modal,
                // even when the caption touchable region is not being limited.
                relayoutParams.mInputFeatures |= WindowManager.LayoutParams.INPUT_FEATURE_SPY;
            } else {
                if (!shouldExcludeCaptionFromAppBounds) {
                    // Force-consume the caption bar insets when the app tries to hide the
                    // caption. This improves app compatibility of immersive apps.
                    relayoutParams.mInsetSourceFlags |= FLAG_FORCE_CONSUMING;
                }
            }
            if (!shouldExcludeCaptionFromAppBounds) {
                // Always force-consume the caption bar insets for maximum app compatibility,
                // including non-immersive apps that just don't handle caption insets properly.
                relayoutParams.mInsetSourceFlags |= FLAG_FORCE_CONSUMING_OPAQUE_CAPTION_BAR;
            }
            if (inFullImmersiveMode) {
                final Rect taskBounds = taskInfo.getConfiguration().windowConfiguration.getBounds();
                final Insets systemBarInsets = displayInsetsState.calculateInsets(
                        taskBounds, taskBounds,
                        WindowInsets.Type.systemBars() & ~WindowInsets.Type.captionBar(),
                        false /* ignoreVisibility */);
                relayoutParams.mCaptionTopPadding = systemBarInsets.top;
            }
            relayoutParams.mInputFeatures |=
                        WindowManager.LayoutParams.INPUT_FEATURE_DISPLAY_TOPOLOGY_AWARE;
        } else if (isAppHandle) {
            if (!DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
                // The focused decor (fullscreen/split) does not need to handle input because input
                // in the App Handle is handled by the InputMonitor in
                // DesktopModeWindowDecorViewModel.
                // Note: This does not apply with the above flag enabled as the status bar input
                // layer will forward events to the handle directly.
                relayoutParams.mInputFeatures
                        |= WindowManager.LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;
            }
            // Add input feature spy flag if caption is an app handle so that input is not
            // stolen when motion event exits caption view.
            relayoutParams.mInputFeatures |= WindowManager.LayoutParams.INPUT_FEATURE_SPY;
        }
        if (isAppHeader
                && desktopConfig.useWindowShadow(/* isFocusedWindow= */ hasGlobalFocus)) {
            if (DesktopExperienceFlags.ENABLE_FREEFORM_BOX_SHADOWS_V2.isTrue()) {
                // Shadows are same for light and dark theme.
                relayoutParams.mBoxShadowSettingsIds = hasGlobalFocus
                        ? new int[]{R.style.BoxShadowParamsKeyFocused,
                                    R.style.BoxShadowParamsAmbientFocused}
                        : new int[]{R.style.BoxShadowParamsKeyUnfocused,
                                    R.style.BoxShadowParamsAmbientUnfocused};

                final DecorThemeUtil decorThemeUtil = decorThemeUtilFactory.create(context);
                if (decorThemeUtil.getAppTheme(taskInfo) == Theme.DARK) {
                    relayoutParams.mBorderSettingsId = hasGlobalFocus
                            ? R.style.BorderSettingsFocusedDark
                            : R.style.BorderSettingsUnfocusedDark;
                } else  {
                    relayoutParams.mBorderSettingsId = hasGlobalFocus
                            ? R.style.BorderSettingsFocusedLight
                            : R.style.BorderSettingsUnfocusedLight;
                }
            } else {
                relayoutParams.mShadowRadiusId = hasGlobalFocus
                        ? R.dimen.freeform_decor_shadow_focused_thickness
                        : R.dimen.freeform_decor_shadow_unfocused_thickness;
            }
        } else {
            if (DesktopExperienceFlags.ENABLE_FREEFORM_BOX_SHADOWS_V2.isTrue()) {
                relayoutParams.mBoxShadowSettingsIds = null;
                relayoutParams.mBorderSettingsId = Resources.ID_NULL;
            } else {
                relayoutParams.mShadowRadiusId = Resources.ID_NULL;
            }
        }
        relayoutParams.mApplyStartTransactionOnDraw = applyStartTransactionOnDraw;
        relayoutParams.mSetTaskVisibilityPositionAndCrop = shouldSetTaskVisibilityPositionAndCrop;
        relayoutParams.mInSyncWithTransition = inSyncWithTransition;

        // The configuration used to layout the window decoration. A copy is made instead of using
        // the original reference so that the configuration isn't mutated on config changes and
        // diff checks can be made in WindowDecoration#relayout using the pre/post-relayout
        // configuration. See b/301119301.
        // TODO(b/301119301): consider moving the config data needed for diffs to relayout params
        // instead of using a whole Configuration as a parameter.
        final Configuration windowDecorConfig = new Configuration();
        if (isAppHeader) {
            // Should match the density of the task. The task may have had its density overridden
            // to be different that SysUI's.
            windowDecorConfig.setTo(taskInfo.configuration);
        } else if (desktopConfig.useDesktopOverrideDensity()) {
            // The task has had its density overridden, but keep using the system's density to
            // layout the header.
            windowDecorConfig.setTo(context.getResources().getConfiguration());
        } else {
            windowDecorConfig.setTo(taskInfo.configuration);
        }
        relayoutParams.mWindowDecorConfig = windowDecorConfig;

        if (desktopConfig.useRoundedCorners()) {
            relayoutParams.mCornerRadiusId = shouldIgnoreCornerRadius ? Resources.ID_NULL :
                    getCornerRadiusId(relayoutParams.mLayoutResId);
        }
        // Set opaque background for all freeform tasks to prevent freeform tasks below
        // from being visible if freeform task window above is translucent.
        // Otherwise if fluid resize is enabled, add a background to freeform tasks.
        relayoutParams.mShouldSetBackground = desktopConfig.shouldSetBackground(taskInfo);
    }

    private static int getCornerRadiusId(int layoutResId) {
        if (layoutResId == R.layout.desktop_mode_app_header) {
            return com.android.wm.shell.shared.R.dimen
                    .desktop_windowing_freeform_rounded_corner_radius;
        }
        return Resources.ID_NULL;
    }

    /**
     * If task has focused window decor, return the caption id of the fullscreen caption size
     * resource. Otherwise, return ID_NULL and caption width be set to task width.
     */
    private static int getCaptionWidthId(int layoutResId) {
        if (layoutResId == R.layout.desktop_mode_app_handle) {
            return R.dimen.desktop_mode_fullscreen_decor_caption_width;
        }
        return Resources.ID_NULL;
    }

    private Point calculateLayoutMenuPosition(int menuWidth, int menuHeight) {
        final Point position = new Point();
        final Resources resources = mContext.getResources();
        final DisplayLayout displayLayout =
                mDisplayController.getDisplayLayout(mTaskInfo.displayId);
        if (displayLayout == null) return position;

        final int displayWidth = displayLayout.width();
        final int displayHeight = displayLayout.height();
        final int captionHeight = getCaptionHeight(mTaskInfo.getWindowingMode());

        final ImageButton maximizeWindowButton =
                mResult.mRootView.findViewById(R.id.maximize_window);
        final int[] maximizeButtonLocation = new int[2];
        maximizeWindowButton.getLocationInWindow(maximizeButtonLocation);

        int menuLeft = (mPositionInParent.x + maximizeButtonLocation[0] - (menuWidth
                - maximizeWindowButton.getWidth()) / 2);
        int menuTop = (mPositionInParent.y + captionHeight);
        final int menuRight = menuLeft + menuWidth;
        final int menuBottom = menuTop + menuHeight;

        // If the menu is out of screen bounds, shift it as needed
        if (menuLeft < 0) {
            menuLeft = 0;
        } else if (menuRight > displayWidth) {
            menuLeft = (displayWidth - menuWidth);
        }
        if (menuBottom > displayHeight) {
            menuTop = (displayHeight - menuHeight);
        }

        return new Point(menuLeft, menuTop);
    }

    @Override
    public boolean isHandleMenuActive() {
        return mHandleMenu != null;
    }

    boolean isOpenByDefaultDialogActive() {
        return mOpenByDefaultDialog != null;
    }

    void createOpenByDefaultDialog() {
        if (isOpenByDefaultDialogActive()) return;
        mOpenByDefaultDialog = new OpenByDefaultDialog(
                mContext,
                mUserContext,
                mTransitions,
                mTaskInfo,
                getLeash(),
                mDisplayController,
                mTaskResourceLoader,
                mSurfaceControlTransactionSupplier,
                mMainScope,
                new DialogLifecycleListener() {
                    @Override
                    public void onDialogCreated() {
                        closeHandleMenu();
                    }

                    @Override
                    public void onDialogDismissed() {
                        mOpenByDefaultDialog = null;
                    }
                },
                mDesktopModeUiEventLogger
        );
    }

    boolean shouldResizeListenerHandleEvent(@NonNull MotionEvent e, @NonNull Point offset) {
        return mDragResizeListener != null && mDragResizeListener.shouldHandleEvent(e, offset);
    }

    boolean isHandlingDragResize() {
        return mDragResizeListener != null && mDragResizeListener.isHandlingDragResize();
    }

    private void closeDragResizeListener() {
        if (mDragResizeListener == null) {
            return;
        }
        mDragResizeListener.close();
        mDragResizeListener = null;
    }

    /**
     * Create the resize veil for this task. Note the veil's visibility is View.GONE by default
     * until a resize event calls showResizeVeil below.
     */
    private void createResizeVeilIfNeeded() {
        if (mResizeVeil != null) return;
        mResizeVeil = new ResizeVeil(mContext, mDisplayController, mTaskResourceLoader,
                mMainDispatcher, mMainScope, getLeash(),
                mSurfaceControlTransactionSupplier, mDecorThemeUtilFactory, mTaskInfo);
    }

    /**
     * Show the resize veil.
     */
    public void showResizeVeil(Rect taskBounds) {
        createResizeVeilIfNeeded();
        mResizeVeil.showVeil(getLeash(), taskBounds, mTaskInfo);
    }

    /**
     * Show the resize veil.
     */
    public void showResizeVeil(SurfaceControl.Transaction tx, Rect taskBounds) {
        createResizeVeilIfNeeded();
        mResizeVeil.showVeil(tx, getLeash(), taskBounds, mTaskInfo, false /* fadeIn */);
    }

    /**
     * Set new bounds for the resize veil
     */
    public void updateResizeVeil(Rect newBounds) {
        if (mResizeVeil == null) return;
        mResizeVeil.updateResizeVeil(newBounds);
    }

    /**
     * Set new bounds for the resize veil
     */
    public void updateResizeVeil(SurfaceControl.Transaction tx, Rect newBounds) {
        if (mResizeVeil == null) return;
        mResizeVeil.updateResizeVeil(tx, newBounds);
    }

    /**
     * Fade the resize veil out.
     */
    public void hideResizeVeil() {
        if (mResizeVeil == null) return;
        mResizeVeil.hideVeil();
    }

    /**
     * Cancels any active drag/resize session and cleans up veil and pointer icon states.
     */
    public void cancelDrag() {
        if (mDragResizeListener != null) {
            mDragResizeListener.cancelDrag();
        }
        if (mGestureInterceptor instanceof DesktopModeTouchEventListener touchListener) {
            touchListener.cancelDrag();
        }
    }

    private void disposeResizeVeil() {
        if (mResizeVeil == null) return;
        mResizeVeil.dispose();
        mResizeVeil = null;
    }

    /**
     * Determine valid drag area for this task based on elements in the app chip.
     */
    @Nullable
    private Rect calculateValidDragArea() {
        return calculateValidDragArea(mTaskInfo.displayId);
    }

    @Nullable
    private Rect calculateValidDragArea(int displayId) {
        // If task is not draggable, return null
        if (!isAppHeader(mWindowDecorViewHolder)) {
            return null;
        }
        final int appTextWidth = ((AppHeaderViewHolder)
                mWindowDecorViewHolder).getAppNameTextWidth();
        final int leftButtonsWidth = loadDimensionPixelSize(mContext.getResources(),
                R.dimen.desktop_mode_app_details_width_minus_text) + appTextWidth;
        final int requiredEmptySpace = loadDimensionPixelSize(mContext.getResources(),
                R.dimen.freeform_required_visible_empty_space_in_header);
        final int rightButtonsWidth = loadDimensionPixelSize(mContext.getResources(),
                R.dimen.desktop_mode_right_edge_buttons_width);
        final int taskWidth = mTaskInfo.configuration.windowConfiguration.getBounds().width();
        final DisplayLayout layout = mDisplayController.getDisplayLayout(displayId);
        if (layout == null) {
            return null;
        }
        final int displayWidth = layout.width();
        final Rect stableBounds = new Rect();
        layout.getStableBounds(stableBounds);
        return new Rect(
                determineMinX(leftButtonsWidth, rightButtonsWidth, requiredEmptySpace,
                        taskWidth),
                stableBounds.top,
                determineMaxX(leftButtonsWidth, rightButtonsWidth, requiredEmptySpace,
                        taskWidth, displayWidth),
                determineMaxY(requiredEmptySpace, stableBounds));
    }


    /**
     * Determine the lowest x coordinate of a freeform task. Used for restricting drag inputs.
     */
    private int determineMinX(int leftButtonsWidth, int rightButtonsWidth, int requiredEmptySpace,
            int taskWidth) {
        // Do not let apps with < 48dp empty header space go off the left edge at all.
        if (leftButtonsWidth + rightButtonsWidth + requiredEmptySpace > taskWidth) {
            return 0;
        }
        return -taskWidth + requiredEmptySpace + rightButtonsWidth;
    }

    /**
     * Determine the highest x coordinate of a freeform task. Used for restricting drag inputs.
     */
    private int determineMaxX(int leftButtonsWidth, int rightButtonsWidth, int requiredEmptySpace,
            int taskWidth, int displayWidth) {
        // Do not let apps with < 48dp empty header space go off the right edge at all.
        if (leftButtonsWidth + rightButtonsWidth + requiredEmptySpace > taskWidth) {
            return displayWidth - taskWidth;
        }
        return displayWidth - requiredEmptySpace - leftButtonsWidth;
    }

    /**
     * Determine the highest y coordinate of a freeform task. Used for restricting drag inputs.fmdra
     */
    private int determineMaxY(int requiredEmptySpace, Rect stableBounds) {
        return stableBounds.bottom - requiredEmptySpace;
    }


    /**
     * Create and display layout menu window
     */
    @Override
    public void createLayoutMenu() {
        if (isLayoutMenuActive()) return;
        mDesktopModeUiEventLogger.log(mTaskInfo,
                DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_REVEAL_MENU);
        mLayoutMenu = mLayoutMenuFactory.create(mSyncQueue, mRootTaskDisplayAreaOrganizer,
                mDisplayController, mWindowDecorationActions, mTaskInfo, mDecorWindowContext,
                (width, height) -> calculateLayoutMenuPosition(width, height),
                mSurfaceControlTransactionSupplier, mDesktopModeUiEventLogger,
                mSplitScreenController, mDecorThemeUtilFactory, mBubbleFeatureConfig);

        mLayoutMenu.show(
                /* isTaskInImmersiveMode= */
                mDesktopUserRepositories.getProfile(mTaskInfo.userId)
                            .isTaskInFullImmersiveState(mTaskInfo.taskId),
                /* showImmersiveOption= */
                TaskInfoKt.getRequestingImmersive(mTaskInfo),
                /* showSnapOptions= */ mTaskInfo.isResizeable,
                /* showSizeToggleOption= */ true,
                hovered -> {
                    mIsLayoutMenuHovered = hovered;
                    onLayoutButtonHoverStateChanged();
                    return null;
                },
                /* onOutsideTouchListener= */ mCloseLayoutMenuFunction,
                /* onLayoutMenuClickedListener= */ mCloseLayoutMenuFunction
        );
    }

    /** Set whether the header's maximize menu button is hovered. */
    @Override
    public void setHeaderMaximizeButtonHovered(boolean hovered) {
        mIsHeaderMaximizeButtonHovered = hovered;
        onLayoutButtonHoverStateChanged();
    }

    /**
     * Called when either one of the maximize menu button in the header or the layout menu has
     * changed its hover state.
     */
    @Override
    public void onLayoutButtonHoverStateChanged() {
        if (!mIsLayoutMenuHovered && !mIsHeaderMaximizeButtonHovered) {
            // Neither is hovered, close the menu.
            if (isLayoutMenuActive()) {
                mHandler.postDelayed(mCloseLayoutMenuRunnable, CLOSE_LAYOUT_MENU_DELAY_MS);
            }
            return;
        }
        // At least one of the two is hovered, cancel the close if needed.
        mHandler.removeCallbacks(mCloseLayoutMenuRunnable);
    }

    /**
     * Close the layout menu window
     */
    @Override
    public void closeLayoutMenu() {
        if (!isLayoutMenuActive()) return;
        mLayoutMenu.close(() -> {
            // Request the accessibility service to refocus on the maximize button after closing
            // the menu.
            a11yFocusMaximizeButton();
            return Unit.INSTANCE;
        });
        mLayoutMenu = null;
    }

    /**
     * Request direct a11y focus on the maximize button
     */
    void a11yFocusMaximizeButton() {
        final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
        if (appHeader != null) {
            appHeader.requestAccessibilityFocus();
        }
    }

    @Override
    public boolean isLayoutMenuActive() {
        return mLayoutMenu != null;
    }

    /**
     * Updates app info and creates and displays handle menu window.
     */
    @Override
    public void createHandleMenu(boolean minimumInstancesFound) {
        if (isHandleMenuActive()) return;
        mMinimumInstancesFound = minimumInstancesFound;
        if (AppToWebUtils.canShowAppLinks(mDisplay, mDesktopState)) {
            // Requests assist content. When content is received, calls
            // {@link #onAssistContentReceived} which sets app info and creates the handle menu.
            mAssistContentRequester.requestAssistContent(
                    mTaskInfo.taskId, this::onAssistContentReceived);
        } else {
            // Skip request for assist content as it is only used for links, which are not supported
            onAssistContentReceived(null);
        }
    }

    /**
     * Called when assist content is received. updates the saved links and creates the handle menu.
     */
    @VisibleForTesting
    void onAssistContentReceived(@Nullable AssistContent assistContent) {
        mWebUri = assistContent == null ? null : AppToWebUtils.getSessionWebUri(assistContent);
        updateGenericLink();
        final boolean supportsMultiInstance = mMultiInstanceHelper
                .supportsMultiInstanceSplit(mTaskInfo.baseActivity, mTaskInfo.userId);
        final boolean shouldShowManageWindowsButton = supportsMultiInstance
                && mMinimumInstancesFound;
        final boolean shouldShowChangeAspectRatioButton = HandleMenu.Companion
                .shouldShowChangeAspectRatioButton(mTaskInfo);
        final boolean shouldShowRestartButton = HandleMenu.Companion
                .shouldShowRestartButton(mTaskInfo);
        final boolean shouldShowGameControlsButton =
                HandleMenu.Companion.shouldShowGameControlsButton(mContext, mTaskInfo);
        final boolean inDesktopImmersive = mDesktopUserRepositories.getProfile(mTaskInfo.userId)
                .isTaskInFullImmersiveState(mTaskInfo.taskId);
        final boolean isBrowserApp;
        final Intent openInAppOrBrowserIntent;
        if (AppToWebUtils.canShowAppLinks(mDisplay, mDesktopState)) {
            isBrowserApp = isBrowserApp();
            openInAppOrBrowserIntent = isBrowserApp ? getAppLink() : getBrowserLink();
        } else {
            isBrowserApp = false;
            openInAppOrBrowserIntent = null;
        }
        final View captionView = isAppHandle(mWindowDecorViewHolder)
                ? asAppHandle(mWindowDecorViewHolder).getCaptionHandle()
                : asAppHeader(mWindowDecorViewHolder).getRootView();
        mHandleMenu = mHandleMenuFactory.create(
                mMainDispatcher,
                mMainScope,
                this,
                mWindowManagerWrapper,
                mWindowDecorationActions,
                mTaskResourceLoader,
                mRelayoutParams.mLayoutResId,
                mSplitScreenController,
                mDesktopState.canEnterDesktopModeOrShowAppHandle(),
                supportsMultiInstance,
                shouldShowManageWindowsButton,
                shouldShowChangeAspectRatioButton,
                shouldShowGameControlsButton,
                mDesktopState.isDesktopModeSupportedOnDisplay(mDisplay),
                shouldShowRestartButton,
                new HandleMenu.AppToWebData(isBrowserApp, openInAppOrBrowserIntent),
                mDesktopModeUiEventLogger,
                captionView,
                mResult.mCaptionWidth,
                mResult.mCaptionHeight,
                mResult.mCaptionX,
                // Add top padding to the caption Y so that the menu is shown over what is the
                // actual contents of the caption, ignoring padding. This is currently relevant
                // to the Header in desktop immersive.
                mResult.mCaptionY + mResult.mCaptionTopPadding,
                mDecorThemeUtilFactory,
                mBubbleFeatureConfig
        );
        mWindowDecorViewHolder.onHandleMenuOpened();
        mHandleMenu.show(
                /* openInBrowserClickListener= */ (intent) -> {
                    mWindowDecorationActions.onOpenInBrowser(mTaskInfo.taskId, intent);
                    onCapturedLinkUsed();
                    mWindowDecorCaptionRepository.onAppToWebUsage();
                    return Unit.INSTANCE;
                },
                /* onOpenByDefaultClickListener= */ () -> {
                    createOpenByDefaultDialog();
                    return Unit.INSTANCE;
                },
                /* onCloseMenuClickListener= */ mCloseHandleMenuFunction,
                /* onOutsideTouchListener= */ (x, y) -> {
                    mCloseHandleMenuFunction.invoke();
                    return Unit.INSTANCE;
                },
                /* onHandleMenuClickedListener= */ mCloseHandleMenuFunction,
                /* forceShowSystemBars= */ inDesktopImmersive
        );
        notifyCaptionStateChanged();
        mMinimumInstancesFound = false;
    }

    @Override
    public void createManageWindowsMenu(
            @NonNull ArrayList<Pair<Integer, TaskSnapshot>> snapshotList) {
        final Function1<Integer, Unit> onOpenInstanceListener = (requestedTaskId) -> {
            closeManageWindowsMenu();
            if (mTaskInfo.taskId != requestedTaskId) {
                mWindowDecorationActions.onOpenInstance(mTaskInfo, requestedTaskId);
            }
            return Unit.INSTANCE;
        };
        final Function1<Integer, Unit> onCloseInstanceListener = (requestedTaskId) -> {
            mWindowDecorationActions.onClose(requestedTaskId);
            return Unit.INSTANCE;
        };
        if (mTaskInfo.isFreeform()) {
            // The menu uses display-wide coordinates for positioning, so make position the sum
            // of task position and caption position.
            final Rect taskBounds = mTaskInfo.configuration.windowConfiguration.getBounds();
            mManageWindowsMenu = new DesktopHeaderManageWindowsMenu(
                    mTaskInfo,
                    /* captionX= */ taskBounds.left + mResult.mCaptionX,
                    /* captionY= */ taskBounds.top + mResult.mCaptionY + mResult.mCaptionTopPadding,
                    /* captionWidth= */ mResult.mCaptionWidth,
                    mDisplayController,
                    mRootTaskDisplayAreaOrganizer,
                    mContext,
                    mDesktopUserRepositories,
                    mSurfaceControlBuilderSupplier,
                    mSurfaceControlTransactionSupplier,
                    snapshotList,
                    onOpenInstanceListener,
                    /* onOutsideClickListener= */ () -> {
                        closeManageWindowsMenu();
                        return Unit.INSTANCE;
                    },
                    onCloseInstanceListener,
                    mDecorThemeUtilFactory
                    );
        } else {
            mManageWindowsMenu = new DesktopHandleManageWindowsMenu(
                    mTaskInfo,
                    mSplitScreenController,
                    getCaptionX(),
                    mResult.mCaptionWidth,
                    mWindowManagerWrapper,
                    mDesktopState,
                    mContext,
                    snapshotList,
                    onOpenInstanceListener,
                    /* onOutsideClickListener= */ () -> {
                        closeManageWindowsMenu();
                        return Unit.INSTANCE;
                    },
                    onCloseInstanceListener,
                    mDecorThemeUtilFactory
                    );
        }
    }

    void closeManageWindowsMenu() {
        if (mManageWindowsMenu != null) {
            mManageWindowsMenu.animateClose();
        }
        mManageWindowsMenu = null;
    }

    private void updateGenericLink() {
        final ComponentName baseActivity = mTaskInfo.baseActivity;
        if (baseActivity == null) {
            return;
        }

        final String genericLink =
                mGenericLinksParser.getGenericLink(baseActivity.getPackageName());
        mGenericLink = genericLink == null ? null : Uri.parse(genericLink);
    }

    /**
     * Close the handle menu window.
     */
    @VisibleForTesting
    void closeHandleMenu() {
        if (!isHandleMenuActive()) return;
        mWindowDecorViewHolder.onHandleMenuClosed();
        mHandleMenu.close();
        mHandleMenu = null;
        notifyCaptionStateChanged();
    }

    @Override
    void releaseViews(WindowContainerTransaction wct) {
        closeHandleMenu();
        closeManageWindowsMenu();
        closeLayoutMenu();
        super.releaseViews(wct);
    }

    /**
     * Close an open handle menu if input is outside of menu coordinates
     *
     * @param ev the tapped point to compare against
     */
    void closeHandleMenuIfNeeded(MotionEvent ev) {
        if (!isHandleMenuActive()) return;

        PointF inputPoint = offsetCaptionLocation(ev);

        // If this is called before open_menu_button's onClick, we don't want to close
        // the menu since it will just reopen in onClick.
        final boolean pointInOpenMenuButton = pointInView(
                mResult.mRootView.findViewById(R.id.open_menu_button),
                inputPoint.x,
                inputPoint.y);

        if (!mHandleMenu.isValidMenuInput(inputPoint) && !pointInOpenMenuButton) {
            closeHandleMenu();
        }
    }

    boolean isFocused() {
        return mHasGlobalFocus;
    }

    /**
     * Offset the coordinates of a {@link MotionEvent} to be in the same coordinate space as caption
     *
     * @param ev the {@link MotionEvent} to offset
     * @return the point of the input in local space
     */
    private PointF offsetCaptionLocation(MotionEvent ev) {
        final PointF result = new PointF(ev.getX(), ev.getY());
        final ActivityManager.RunningTaskInfo taskInfo =
                mTaskOrganizer.getRunningTaskInfo(mTaskInfo.taskId);
        if (taskInfo == null) return result;
        final Point positionInParent = taskInfo.positionInParent;
        result.offset(-positionInParent.x, -positionInParent.y);
        return result;
    }

    /**
     * Checks if motion event occurs in the caption handle area of a focused caption (the caption on
     * a task in fullscreen or in multi-windowing mode). This should be used in cases where
     * onTouchListener will not work (i.e. when caption is in status bar area).
     *
     * @param ev       the {@link MotionEvent} to check
     * @return {@code true} if event is inside caption handle view, {@code false} if not
     */
    boolean checkTouchEventInFocusedCaptionHandle(MotionEvent ev) {
        if (isHandleMenuActive() || !isAppHandle(mWindowDecorViewHolder)
                || DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
            return false;
        }
        // The status bar input layer can only receive input in handle coordinates to begin with,
        // so checking coordinates is unnecessary as input is always within handle bounds.
        if (isAppHandle(mWindowDecorViewHolder)
                && DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()
                && isCaptionVisible()) {
            return true;
        }

        return checkTouchEventInCaption(ev);
    }

    /**
     * Checks if touch event occurs in caption.
     *
     * @param ev       the {@link MotionEvent} to check
     * @return {@code true} if event is inside caption view, {@code false} if not
     */
    boolean checkTouchEventInCaption(MotionEvent ev) {
        final PointF inputPoint = offsetCaptionLocation(ev);
        return inputPoint.x >= mResult.mCaptionX
                && inputPoint.x <= mResult.mCaptionX + mResult.mCaptionWidth
                && inputPoint.y >= 0
                && inputPoint.y <= mResult.mCaptionHeight;
    }

    /**
     * Checks whether the touch event falls inside the customizable caption region.
     */
    boolean checkTouchEventInCustomizableRegion(MotionEvent ev) {
        return mResult.mCustomizableCaptionRegion.contains((int) ev.getRawX(), (int) ev.getRawY());
    }

    /**
     * Check a passed MotionEvent if it has occurred on any button related to this decor.
     * Note this should only be called when a regular onClick is not possible
     * (i.e. the button was clicked through status bar layer)
     *
     * @param ev the MotionEvent to compare
     */
    void checkTouchEvent(MotionEvent ev) {
        if (mResult.mRootView == null || DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) return;
        final View caption = mResult.mRootView.findViewById(R.id.desktop_mode_caption);
        final View handle = caption.findViewById(R.id.caption_handle);
        final boolean inHandle = !isHandleMenuActive()
                && checkTouchEventInFocusedCaptionHandle(ev);
        final int action = ev.getActionMasked();
        if (action == ACTION_UP && inHandle) {
            handle.performClick();
        }
        if (isHandleMenuActive()) {
            // If the whole handle menu can be touched directly, rely on FLAG_WATCH_OUTSIDE_TOUCH.
            // This is for the case that some of the handle menu is underneath the status bar.
            if (isAppHandle(mWindowDecorViewHolder)
                    && !DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
                mHandleMenu.checkMotionEvent(ev);
                closeHandleMenuIfNeeded(ev);
            }
        }
    }

    /**
     * Updates hover and pressed status of views in this decoration. Should only be called
     * when status cannot be updated normally (i.e. the button is hovered through status
     * bar layer).
     * @param ev the MotionEvent to compare against.
     */
    void updateHoverAndPressStatus(MotionEvent ev) {
        if (mResult.mRootView == null || DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) return;
        final View handle = mResult.mRootView.findViewById(R.id.caption_handle);
        final boolean inHandle = !isHandleMenuActive()
                && checkTouchEventInFocusedCaptionHandle(ev);
        final int action = ev.getActionMasked();
        // The comparison against ACTION_UP is needed for the cancel drag to desktop case.
        handle.setHovered(inHandle && action != ACTION_UP);
        // We want handle to remain pressed if the pointer moves outside of it during a drag.
        handle.setPressed((inHandle && action == ACTION_DOWN)
                || (handle.isPressed() && action != ACTION_UP && action != ACTION_CANCEL));
        if (isHandleMenuActive()) {
            mHandleMenu.checkMotionEvent(ev);
        }
    }

    /**
     * Indicates that an app handle drag has been interrupted, this can happen e.g. if we receive an
     * unknown transition during the drag-to-desktop transition.
     */
    void handleDragInterrupted() {
        if (mResult.mRootView == null) return;
        final View handle = mResult.mRootView.findViewById(R.id.caption_handle);
        handle.setHovered(false);
        handle.setPressed(false);
    }

    private boolean pointInView(View v, float x, float y) {
        return v != null && v.getLeft() <= x && v.getRight() >= x
                && v.getTop() <= y && v.getBottom() >= y;
    }

    @Override
    public void close() {
        mTaskResourceLoader.onWindowDecorClosed(mTaskInfo);
        closeDragResizeListener();
        closeHandleMenu();
        closeManageWindowsMenu();
        mExclusionRegionListener.onExclusionRegionDismissed(mTaskInfo.taskId);
        disposeResizeVeil();
        disposeStatusBarInputLayer();
        if (mWindowDecorViewHolder != null) {
            mWindowDecorViewHolder.close();
            mWindowDecorViewHolder = null;
        }
        notifyNoCaptionHandle();
        super.close();
    }

    private static int getDesktopModeWindowDecorLayoutId(@WindowingMode int windowingMode) {
        return windowingMode == WINDOWING_MODE_FREEFORM
                ? R.layout.desktop_mode_app_header
                : R.layout.desktop_mode_app_handle;
    }

    private void updatePositionInParent() {
        mPositionInParent.set(mTaskInfo.positionInParent);
    }

    private void updateExclusionRegion(boolean inFullImmersive) {
        // An outdated position in parent is one reason for this to be called; update it here.
        updatePositionInParent();
        mExclusionRegionListener
                .onExclusionRegionChanged(mTaskInfo.taskId,
                        getGlobalExclusionRegion(inFullImmersive));
    }

    /**
     * Create a new exclusion region from the corner rects (if resizeable) and caption bounds
     * of this task.
     */
    private Region getGlobalExclusionRegion(boolean inFullImmersive) {
        Region exclusionRegion;
        if (mDragResizeListener != null
                && isDragResizable(mTaskInfo, inFullImmersive)) {
            exclusionRegion = mDragResizeListener.getCornersRegion();
        } else {
            exclusionRegion = new Region();
        }
        if (inFullImmersive) {
            // Task can't be moved in full immersive, so skip excluding the caption region.
            return exclusionRegion;
        }
        exclusionRegion.union(new Rect(0, 0, mResult.mWidth,
                getCaptionHeight(mTaskInfo.getWindowingMode())));
        exclusionRegion.translate(mPositionInParent.x, mPositionInParent.y);
        return exclusionRegion;
    }

    int getCaptionX() {
        return mResult.mCaptionX;
    }

    @Override
    @Nullable
    View getRootView() {
        return mResult != null ? mResult.mRootView : null;
    }

    private static BiFunction<Context, Display, Integer> getCaptionHeightCalculator(
            @WindowingMode int windowingMode) {
        return (ctx, display) -> {
            if (windowingMode == WINDOWING_MODE_FULLSCREEN) {
                return SystemBarUtils.getStatusBarHeight(ctx.getResources(), display.getCutout());
            } else {
                return loadDimensionPixelSize(ctx.getResources(),
                        getDesktopViewAppHeaderHeightId());
            }
        };
    }

    @Override
    int getCaptionHeight(@WindowingMode int windowingMode) {
        return getCaptionHeightCalculator(windowingMode).apply(mContext, mDisplay);
    }

    @Override
    int getCaptionViewId() {
        return R.id.desktop_mode_caption;
    }

    void setAnimatingTaskResizeOrReposition(boolean animatingTaskResizeOrReposition) {
        if (!isAppHeader(mWindowDecorViewHolder)) return;
        final int displayId = mTaskInfo.displayId;
        final DisplayLayout displayLayout = mDisplayController.getDisplayLayout(displayId);
        if (displayLayout == null)  {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                    "%s: Display %d is not found, task displayId might be stale", TAG, displayId);
            return;
        }
        final boolean inFullImmersive =
                mDesktopUserRepositories.getProfile(mTaskInfo.userId)
                        .isTaskInFullImmersiveState(mTaskInfo.taskId);
        asAppHeader(mWindowDecorViewHolder).bindData(new AppHeaderViewHolder.HeaderData(
                mTaskInfo,
                DesktopModeUtils.isTaskMaximized(mTaskInfo, displayLayout),
                inFullImmersive,
                isFocused(),
                /* maximizeHoverEnabled= */ canOpenLayoutMenu(animatingTaskResizeOrReposition),
                isCaptionVisible()));
    }

    /**
     * Declares whether a Recents transition is currently active.
     *
     * <p> When a Recents transition is active we allow that transition to take ownership of the
     * corner radius of its task surfaces, so each window decoration should stop updating the corner
     * radius of its task surface during that time.
     */
    void setIsRecentsTransitionRunning(boolean isRecentsTransitionRunning) {
        mIsRecentsTransitionRunning = isRecentsTransitionRunning;
        // TODO (b/415631133): Update this to call on #relayout once b/415631133 is fixed
        if (isAppHandle(mWindowDecorViewHolder)) {
            updateAppHandleViewHolder();
        }
    }

    /**
     * Declares whether the window decoration is being dragged.
     */
    void setIsDragging(boolean isDragging) {
        mIsDragging = isDragging;
    }

    /** Returns whether the window decoration is being dragged. */
    boolean getIsDragging() {
        return mIsDragging;
    }

    /**
     * Called when there is a {@link MotionEvent#ACTION_HOVER_EXIT} on the maximize window button.
     */
    @Override
    public void onLayoutButtonHoverExit() {
        final AppHeaderViewHolder appHeader = asAppHeader(mWindowDecorViewHolder);
        if (appHeader != null) {
            appHeader.onMaximizeWindowHoverExit();
        }
    }

    /**
     * Called when there is a {@link MotionEvent#ACTION_HOVER_ENTER} on the maximize window button.
     */
    @Override
    public void onLayoutButtonHoverEnter() {
        if (!mTaskInfo.isFocused) return;
        asAppHeader(mWindowDecorViewHolder).onMaximizeWindowHoverEnter();
    }

    private boolean canOpenLayoutMenu(boolean animatingTaskResizeOrReposition) {
        final boolean inImmersiveAndRequesting =
                mDesktopUserRepositories.getProfile(mTaskInfo.userId)
                        .isTaskInFullImmersiveState(mTaskInfo.taskId)
                    && TaskInfoKt.getRequestingImmersive(mTaskInfo);
        return !animatingTaskResizeOrReposition && !inImmersiveAndRequesting;
    }

    @Override
    public String toString() {
        return "{"
                + "mPositionInParent=" + mPositionInParent + ", "
                + "taskId=" + mTaskInfo.taskId + ", "
                + "windowingMode=" + windowingModeToString(mTaskInfo.getWindowingMode()) + ", "
                + "isFocused=" + isFocused()
                + "}";
    }

    @VisibleForTesting
    static class CapturedLink {
        private final long mTimeStamp;
        private final Uri mUri;
        private boolean mUsed;

        CapturedLink(@NonNull Uri uri, long timeStamp) {
            mUri = uri;
            mTimeStamp = timeStamp;
        }

        private void setUsed() {
            mUsed = true;
        }
    }
}
