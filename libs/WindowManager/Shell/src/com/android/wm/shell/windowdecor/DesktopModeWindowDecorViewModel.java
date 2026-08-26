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

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.content.pm.ActivityInfo.ENABLE_FLUID_RESIZING;
import static android.view.MotionEvent.ACTION_CANCEL;
import static android.view.MotionEvent.ACTION_MOVE;
import static android.view.MotionEvent.ACTION_UP;
import static android.view.WindowInsets.Type.statusBars;

import static com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU;
import static com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_MOVE_FROM_SPLIT_SCREEN;
import static com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod;
import static com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.MinimizeReason;
import static com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_SPLIT_LEFT_INDICATOR;
import static com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType.TO_SPLIT_RIGHT_INDICATOR;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION;
import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_WINDOW_DECORATION_NOISY;
import static com.android.wm.shell.shared.multiinstance.ManageWindowsViewContainer.MANAGE_WINDOWS_MINIMUM_ADDITIONAL_INSTANCES;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT;
import static com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_UNDEFINED;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.IActivityManager;
import android.app.compat.CompatChanges;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.display.DisplayTopology;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.SparseArray;
import android.view.Choreographer;
import android.view.IWindowManager;
import android.view.InputChannel;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.InputMonitor;
import android.view.InsetsState;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.SurfaceControl.Transaction;
import android.window.DesktopExperienceFlags;
import android.window.DesktopModeFlags;
import android.window.TaskSnapshot;
import android.window.TaskSnapshotManager;
import android.window.TransitionInfo;
import android.window.WindowContainerTransaction;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.jank.Cuj;
import com.android.internal.jank.InteractionJankMonitor;
import com.android.internal.policy.DesktopModeCompatPolicy;
import com.android.internal.protolog.ProtoLog;
import com.android.internal.util.LatencyTracker;
import com.android.window.flags.Flags;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.apptoweb.AppToWebGenericLinksParser;
import com.android.wm.shell.apptoweb.AppToWebRepository;
import com.android.wm.shell.apptoweb.AssistContentRequester;
import com.android.wm.shell.bubbles.BubbleController;
import com.android.wm.shell.common.ComponentUtils;
import com.android.wm.shell.common.DisplayChangeController;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.DisplayLayout;
import com.android.wm.shell.common.LockTaskChangeListener;
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController;
import com.android.wm.shell.common.MultiInstanceHelper;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SyncTransactionQueue;
import com.android.wm.shell.common.UserProfileContexts;
import com.android.wm.shell.compatui.CompatUIController;
import com.android.wm.shell.compatui.api.CompatUIHandler;
import com.android.wm.shell.compatui.impl.CompatUIRequests;
import com.android.wm.shell.desktopmode.DesktopActivityOrientationChangeHandler;
import com.android.wm.shell.desktopmode.DesktopImmersiveController;
import com.android.wm.shell.desktopmode.DesktopModeEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger;
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum;
import com.android.wm.shell.desktopmode.DesktopModeUtils;
import com.android.wm.shell.desktopmode.DesktopModeVisualIndicator;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DesktopTasksController.SnapPosition;
import com.android.wm.shell.desktopmode.DesktopTransitionPlanner;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.ShellDesktopState;
import com.android.wm.shell.desktopmode.SnapController;
import com.android.wm.shell.desktopmode.WindowDecorCaptionRepository;
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeInteraction;
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeUtilsKt;
import com.android.wm.shell.desktopmode.data.DesktopRepository;
import com.android.wm.shell.desktopmode.desktopfirst.DesktopFirstListenerManager;
import com.android.wm.shell.desktopmode.education.AppHandleEducationController;
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer;
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter;
import com.android.wm.shell.gamecontrols.GameControlsHelper;
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController;
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerUiState;
import com.android.wm.shell.recents.PerDisplayRecentsTransitionStateListener;
import com.android.wm.shell.recents.RecentTasksController;
import com.android.wm.shell.recents.RecentsTransitionStateTracker;
import com.android.wm.shell.shared.FocusTransitionListener;
import com.android.wm.shell.shared.annotations.ShellBackgroundThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.shared.bubbles.BubbleFlagHelper;
import com.android.wm.shell.shared.desktopmode.DesktopConfig;
import com.android.wm.shell.shared.desktopmode.DesktopFirstListener;
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.splitscreen.SplitScreen;
import com.android.wm.shell.splitscreen.SplitScreenController;
import com.android.wm.shell.sysui.KeyguardChangeListener;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.sysui.StatusBarHoverListener;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleNotifier;
import com.android.wm.shell.windowdecor.caption.apphandle.AppHandleViewHolder;
import com.android.wm.shell.windowdecor.caption.appheader.AppHeaderViewHolder;
import com.android.wm.shell.windowdecor.common.CaptionVisibilityHelper;
import com.android.wm.shell.windowdecor.common.DecorThemeUtil;
import com.android.wm.shell.windowdecor.common.ExclusionRegionListener;
import com.android.wm.shell.windowdecor.common.InputPilfererImpl;
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader;
import com.android.wm.shell.windowdecor.common.WindowDecorationGestureExclusionTracker;
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHost;
import com.android.wm.shell.windowdecor.common.viewhost.WindowDecorViewHostSupplier;
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility;
import com.android.wm.shell.windowdecor.dragresize.FixedAspectRatioTaskPositionerDecorator;
import com.android.wm.shell.windowdecor.dragresize.FluidTaskResizer;
import com.android.wm.shell.windowdecor.dragresize.MultiDisplayTaskMover;
import com.android.wm.shell.windowdecor.dragresize.MultiDisplayVeiledResizeTaskPositioner;
import com.android.wm.shell.windowdecor.dragresize.ResizeTaskPositioner;
import com.android.wm.shell.windowdecor.dragresize.TaskPositioner;
import com.android.wm.shell.windowdecor.dragresize.VeiledTaskResizer;
import com.android.wm.shell.windowdecor.extension.InsetsStateKt;
import com.android.wm.shell.windowdecor.tiling.DesktopTilingDecorViewModel;
import com.android.wm.shell.windowdecor.tiling.OnAnimationStartListener;
import com.android.wm.shell.windowdecor.tiling.SnapEventHandler;

import kotlin.Pair;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.ExperimentalCoroutinesApi;
import kotlinx.coroutines.MainCoroutineDispatcher;

import org.jetbrains.annotations.NotNull;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * View model for the window decoration with a caption and shadows. Works with
 * {@link DesktopModeWindowDecoration}.
 */

public class DesktopModeWindowDecorViewModel implements WindowDecorViewModel,
        FocusTransitionListener, SnapEventHandler,
        LockTaskChangeListener.LockTaskModeChangedListener,
        AppToWebRepository, StatusBarHoverListener,
        DesktopFirstListener {
    private static final String TAG = "DesktopModeWindowDecorViewModel";

    private final WindowDecorationWrapper.Factory mWindowDecoratioWrapperFactory;
    private final IWindowManager mWindowManager;
    private final ShellExecutor mMainExecutor;
    private final ActivityTaskManager mActivityTaskManager;
    private final ShellCommandHandler mShellCommandHandler;
    private final ShellTaskOrganizer mTaskOrganizer;
    private final DesktopUserRepositories mDesktopUserRepositories;
    private final ShellController mShellController;
    private final Context mContext;
    private final @ShellMainThread Handler mMainHandler;
    private final @ShellMainThread MainCoroutineDispatcher mMainDispatcher;
    private final @ShellMainThread CoroutineScope mMainScope;
    private final @ShellMainThreadImmediate CoroutineScope mMainImmediateScope;
    private final @ShellBackgroundThread CoroutineScope mBgScope;
    private final @ShellBackgroundThread ShellExecutor mBgExecutor;
    private final Choreographer mMainChoreographer;
    private final DisplayController mDisplayController;
    private final SyncTransactionQueue mSyncQueue;
    private final DesktopTasksController mDesktopTasksController;
    private final DesktopTransitionPlanner mDesktopTransitionPlanner;
    private final Optional<DesktopImmersiveController> mDesktopImmersiveController;
    private final InputManager mInputManager;
    private final InteractionJankMonitor mInteractionJankMonitor;
    private final MultiInstanceHelper mMultiInstanceHelper;
    private final WindowDecorCaptionRepository mWindowDecorCaptionRepository;
    private final AppHandleEducationController mAppHandleEducationController;
    private final CaptionVisibilityHelper mCaptionVisibilityHelper;
    private final AppHeaderViewHolder.Factory mAppHeaderViewHolderFactory;
    private final AppHandleViewHolder.Factory mAppHandleViewHolderFactory;
    private final DesksOrganizer mDesksOrganizer;
    private final ShellDesktopState mShellDesktopState;
    private final DesktopConfig mDesktopConfig;
    private final @Nullable PinnedLayerController mPinnedLayerController;
    private final DecorThemeUtil.Factory mDecorThemeUtilFactory;
    private final BubbleFeatureConfig mBubbleFeatureConfig;
    private final @Nullable PinnedLayerUiState mPinnedLayerUiState;
    private final FluidTaskResizer mFluidTaskResizer;
    private final VeiledTaskResizer mVeiledTaskResizer;
    private final MultiDisplayTaskMover mMultiDisplayTaskMover;
    private final SparseArray<PointF> mStatusBarHoverPositionByDisplayId = new SparseArray<>();
    private boolean mTransitionDragActive;

    private SparseArray<EventReceiver> mEventReceiversByDisplay = new SparseArray<>();

    private final ExclusionRegionListener mExclusionRegionListener =
            new ExclusionRegionListenerImpl();
    private final DragPositioningCallbackUtility.DragEventListener mDragEventListener =
            new DesktopModeDragEventListener();

    private final SparseArray<WindowDecorationWrapper> mWindowDecorByTaskId;
    private final Function<Integer, WindowDecorationWrapper> mWindowDecorationFinder =
            new Function<>() {
                @Override
                public WindowDecorationWrapper apply(Integer taskId) {
                    return mWindowDecorByTaskId.get(taskId);
                }
            };

    private final AppHandleMotionEventHandler mAppHandleMotionEventHandler =
            this::handleCaptionThroughStatusBar;

    private final InputMonitorFactory mInputMonitorFactory;
    private TaskOperations mTaskOperations;
    private final Supplier<SurfaceControl.Transaction> mTransactionFactory;
    private final Transitions mTransitions;
    private final Optional<DesktopActivityOrientationChangeHandler>
            mActivityOrientationChangeHandler;

    private SplitScreenController mSplitScreenController;
    private @Nullable SplitScreen.SplitScreenListener mSplitScreenListener;

    private MoveToDesktopAnimator mMoveToDesktopAnimator;
    private final Rect mDragToDesktopAnimationStartBounds = new Rect();
    private final DesktopModeKeyguardChangeListener mDesktopModeKeyguardChangeListener =
            new DesktopModeKeyguardChangeListener();
    private final RootTaskDisplayAreaOrganizer mRootTaskDisplayAreaOrganizer;
    private final AppToWebGenericLinksParser mGenericLinksParser;
    private final AppToWebRepository mAppToWebRepository;
    private final DisplayInsetsController mDisplayInsetsController;

    private final WindowDecorationGestureExclusionTracker mGestureExclusionTracker;
    private boolean mInImmersiveMode;
    private final String mSysUIPackageName;
    private final AssistContentRequester mAssistContentRequester;
    private final WindowDecorViewHostSupplier<WindowDecorViewHost> mWindowDecorViewHostSupplier;

    private final DisplayChangeController.OnDisplayChangingListener mOnDisplayChangingListener;
    private final DisplayController.OnDisplaysChangedListener mOnDisplaysChangedListener =
            new DisplayController.OnDisplaysChangedListener() {
                @Override
                public void onTopologyChanged(DisplayTopology topology) {
                    forAllWindowDecorations(WindowDecorationWrapper::cancelDrag);
                }
            };
    private final WindowDecorationActions mWindowDecorationActions;
    private final TaskPositionerFactory mTaskPositionerFactory;
    private final FocusTransitionObserver mFocusTransitionObserver;
    private final Optional<RecentTasksController> mRecentTasksController;
    private final RecentsTransitionStateTracker mRecentsTransitionStateTracker;
    private final DesktopModeEventLogger mDesktopModeEventLogger;
    private final DesktopModeUiEventLogger mDesktopModeUiEventLogger;
    private final WindowDecorTaskResourceLoader mTaskResourceLoader;
    private final DesktopModeCompatPolicy mDesktopModeCompatPolicy;
    private final DesktopTilingDecorViewModel mDesktopTilingDecorViewModel;
    private final MultiDisplayDragMoveIndicatorController mMultiDisplayDragMoveIndicatorController;
    private final LatencyTracker mLatencyTracker;
    private final CompatUIHandler mCompatUI;
    private final UserProfileContexts mUserProfileContexts;
    private CaptionTouchStatusListener mCaptionTouchStatusListener;
    private final WindowDecorationsImpl mWindowDecorations;
    private Optional<BubbleController> mBubbleController;

    private final LockTaskChangeListener mLockTaskChangeListener;

    private OnTaskCornerRadiusChangeListener mOnTargetCornerRadiusChangedListener;

    public DesktopModeWindowDecorViewModel(
            Context context,
            ShellExecutor shellExecutor,
            @ShellMainThread Handler mainHandler,
            Choreographer mainChoreographer,
            @ShellMainThread MainCoroutineDispatcher mainDispatcher,
            @ShellMainThread CoroutineScope mainScope,
            @ShellMainThreadImmediate CoroutineScope mainImmediateScope,
            @ShellBackgroundThread CoroutineScope bgScope,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            ShellInit shellInit,
            ShellCommandHandler shellCommandHandler,
            IWindowManager windowManager,
            ShellTaskOrganizer taskOrganizer,
            DesktopUserRepositories desktopUserRepositories,
            DisplayController displayController,
            ShellController shellController,
            AppHandleNotifier appHandleNotifier,
            DisplayInsetsController displayInsetsController,
            SyncTransactionQueue syncQueue,
            Transitions transitions,
            Optional<DesktopTasksController> desktopTasksController,
            DesktopTransitionPlanner desktopTransitionPlanner,
            Optional<DesktopImmersiveController> desktopImmersiveController,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            InteractionJankMonitor interactionJankMonitor,
            AppToWebGenericLinksParser genericLinksParser,
            AppToWebRepository appToWebRepository,
            AssistContentRequester assistContentRequester,
            @NonNull WindowDecorViewHostSupplier<WindowDecorViewHost> windowDecorViewHostSupplier,
            MultiInstanceHelper multiInstanceHelper,
            AppHandleEducationController appHandleEducationController,
            CaptionVisibilityHelper captionVisibilityHelper,
            WindowDecorCaptionRepository windowDecorCaptionRepository,
            Optional<DesktopActivityOrientationChangeHandler> activityOrientationChangeHandler,
            FocusTransitionObserver focusTransitionObserver,
            DesktopModeEventLogger desktopModeEventLogger,
            DesktopModeUiEventLogger desktopModeUiEventLogger,
            WindowDecorTaskResourceLoader taskResourceLoader,
            Optional<RecentTasksController> recentTasksController,
            RecentsTransitionStateTracker recentsTransitionStateTracker,
            DesktopModeCompatPolicy desktopModeCompatPolicy,
            DesktopTilingDecorViewModel desktopTilingDecorViewModel,
            MultiDisplayDragMoveIndicatorController multiDisplayDragMoveIndicatorController,
            CompatUIHandler compatUI,
            DesksOrganizer desksOrganizer,
            ShellDesktopState shellDesktopState,
            DesktopConfig desktopConfig,
            UserProfileContexts userProfileContexts,
            LockTaskChangeListener lockTaskChangeListener,
            PinnedLayerController pinnedLayerController,
            PinnedLayerUiState pinnedLayerUiState,
            FluidTaskResizer fluidTaskResizer,
            VeiledTaskResizer veiledTaskResizer,
            MultiDisplayTaskMover multiDisplayTaskMover,
            SnapController snapController,
            DecorThemeUtil.Factory decorThemeUtilFactory,
            Optional<BubbleController> bubbleController,
            BubbleFeatureConfig bubbleFeatureConfig,
            Optional<DesktopFirstListenerManager> desktopFirstListenerManager) {
        this(
                context,
                shellExecutor,
                mainHandler,
                mainChoreographer,
                mainDispatcher,
                mainScope,
                mainImmediateScope,
                bgScope,
                bgExecutor,
                shellInit,
                shellCommandHandler,
                windowManager,
                taskOrganizer,
                desktopUserRepositories,
                displayController,
                shellController,
                appHandleNotifier,
                displayInsetsController,
                syncQueue,
                transitions,
                desktopTasksController,
                desktopTransitionPlanner,
                desktopImmersiveController,
                genericLinksParser,
                appToWebRepository,
                assistContentRequester,
                windowDecorViewHostSupplier,
                multiInstanceHelper,
                new WindowDecorationWrapper.Factory(),
                new InputMonitorFactory(),
                SurfaceControl.Transaction::new,
                new AppHeaderViewHolder.DefaultFactory(),
                new AppHandleViewHolder.Factory(),
                rootTaskDisplayAreaOrganizer,
                new SparseArray<>(),
                interactionJankMonitor,
                appHandleEducationController,
                captionVisibilityHelper,
                windowDecorCaptionRepository,
                activityOrientationChangeHandler,
                new TaskPositionerFactory(),
                focusTransitionObserver,
                desktopModeEventLogger,
                desktopModeUiEventLogger,
                taskResourceLoader,
                recentTasksController,
                recentsTransitionStateTracker,
                desktopModeCompatPolicy,
                desktopTilingDecorViewModel,
                multiDisplayDragMoveIndicatorController,
                compatUI,
                desksOrganizer,
                shellDesktopState,
                desktopConfig,
                userProfileContexts,
                lockTaskChangeListener,
                pinnedLayerController,
                pinnedLayerUiState,
                fluidTaskResizer,
                veiledTaskResizer,
                multiDisplayTaskMover,
                snapController,
                decorThemeUtilFactory,
                bubbleController,
                bubbleFeatureConfig,
                desktopFirstListenerManager);
    }

    @VisibleForTesting
    DesktopModeWindowDecorViewModel(
            Context context,
            ShellExecutor shellExecutor,
            @ShellMainThread Handler mainHandler,
            Choreographer mainChoreographer,
            @ShellMainThread MainCoroutineDispatcher mainDispatcher,
            @ShellMainThread CoroutineScope mainScope,
            @ShellMainThreadImmediate CoroutineScope mainImmediateScope,
            @ShellBackgroundThread CoroutineScope bgScope,
            @ShellBackgroundThread ShellExecutor bgExecutor,
            ShellInit shellInit,
            ShellCommandHandler shellCommandHandler,
            IWindowManager windowManager,
            ShellTaskOrganizer taskOrganizer,
            DesktopUserRepositories desktopUserRepositories,
            DisplayController displayController,
            ShellController shellController,
            AppHandleNotifier appHandleNotifier,
            DisplayInsetsController displayInsetsController,
            SyncTransactionQueue syncQueue,
            Transitions transitions,
            Optional<DesktopTasksController> desktopTasksController,
            DesktopTransitionPlanner desktopTransitionPlanner,
            Optional<DesktopImmersiveController> desktopImmersiveController,
            AppToWebGenericLinksParser genericLinksParser,
            AppToWebRepository appToWebRepository,
            AssistContentRequester assistContentRequester,
            @NonNull WindowDecorViewHostSupplier<WindowDecorViewHost> windowDecorViewHostSupplier,
            MultiInstanceHelper multiInstanceHelper,
            WindowDecorationWrapper.Factory windowDecoratioWrapperFactory,
            InputMonitorFactory inputMonitorFactory,
            Supplier<SurfaceControl.Transaction> transactionFactory,
            AppHeaderViewHolder.Factory appHeaderViewHolderFactory,
            AppHandleViewHolder.Factory appHandleViewHolderFactory,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            SparseArray<WindowDecorationWrapper> decorationByTaskId,
            InteractionJankMonitor interactionJankMonitor,
            AppHandleEducationController appHandleEducationController,
            CaptionVisibilityHelper captionVisibilityHelper,
            WindowDecorCaptionRepository windowDecorCaptionRepository,
            Optional<DesktopActivityOrientationChangeHandler> activityOrientationChangeHandler,
            TaskPositionerFactory taskPositionerFactory,
            FocusTransitionObserver focusTransitionObserver,
            DesktopModeEventLogger desktopModeEventLogger,
            DesktopModeUiEventLogger desktopModeUiEventLogger,
            WindowDecorTaskResourceLoader taskResourceLoader,
            Optional<RecentTasksController> recentTasksController,
            RecentsTransitionStateTracker recentsTransitionStateTracker,
            DesktopModeCompatPolicy desktopModeCompatPolicy,
            DesktopTilingDecorViewModel desktopTilingDecorViewModel,
            MultiDisplayDragMoveIndicatorController multiDisplayDragMoveIndicatorController,
            CompatUIHandler compatUI,
            DesksOrganizer desksOrganizer,
            ShellDesktopState shellDesktopState,
            DesktopConfig desktopConfig,
            UserProfileContexts userProfileContexts,
            LockTaskChangeListener lockTaskChangeListener,
            PinnedLayerController pinnedLayerController,
            PinnedLayerUiState pinnedLayerUiState,
            FluidTaskResizer fluidTaskResizer,
            VeiledTaskResizer veiledTaskResizer,
            MultiDisplayTaskMover multiDisplayTaskMover,
            SnapController snapController,
            DecorThemeUtil.Factory decorThemeUtilFactory,
            Optional<BubbleController> bubbleController,
            BubbleFeatureConfig bubbleFeatureConfig,
            Optional<DesktopFirstListenerManager> desktopFirstListenerManager) {
        mContext = context;
        mMainExecutor = shellExecutor;
        mMainHandler = mainHandler;
        mMainChoreographer = mainChoreographer;
        mMainDispatcher = mainDispatcher;
        mMainScope = mainScope;
        mMainImmediateScope = mainImmediateScope;
        mBgScope = bgScope;
        mBgExecutor = bgExecutor;
        mActivityTaskManager = mContext.getSystemService(ActivityTaskManager.class);
        mTaskOrganizer = taskOrganizer;
        mDesktopUserRepositories = desktopUserRepositories;
        mShellController = shellController;
        mDisplayController = displayController;
        mDisplayInsetsController = displayInsetsController;
        mSyncQueue = syncQueue;
        mTransitions = transitions;
        mDesktopTasksController = desktopTasksController.get();
        mDesktopTransitionPlanner = desktopTransitionPlanner;
        mDesktopImmersiveController = desktopImmersiveController;
        mMultiInstanceHelper = multiInstanceHelper;
        mShellCommandHandler = shellCommandHandler;
        mWindowManager = windowManager;
        mWindowDecoratioWrapperFactory = windowDecoratioWrapperFactory;
        mInputMonitorFactory = inputMonitorFactory;
        mTransactionFactory = transactionFactory;
        mAppHeaderViewHolderFactory = appHeaderViewHolderFactory;
        mAppHandleViewHolderFactory = appHandleViewHolderFactory;
        mRootTaskDisplayAreaOrganizer = rootTaskDisplayAreaOrganizer;
        mGenericLinksParser = genericLinksParser;
        mAppToWebRepository = appToWebRepository;
        mInputManager = mContext.getSystemService(InputManager.class);
        mWindowDecorByTaskId = decorationByTaskId;
        mSysUIPackageName = mContext.getResources().getString(
                com.android.internal.R.string.config_systemUi);
        mInteractionJankMonitor = interactionJankMonitor;
        mAppHandleEducationController = appHandleEducationController;
        mCaptionVisibilityHelper = captionVisibilityHelper;
        mWindowDecorCaptionRepository = windowDecorCaptionRepository;
        mActivityOrientationChangeHandler = activityOrientationChangeHandler;
        mAssistContentRequester = assistContentRequester;
        mWindowDecorViewHostSupplier = windowDecorViewHostSupplier;
        mCompatUI = compatUI;
        mUserProfileContexts = userProfileContexts;
        mOnDisplayChangingListener = (displayId, fromRotation, toRotation, displayAreaInfo, t) -> {
            WindowDecorationWrapper decoration;
            RunningTaskInfo taskInfo;
            for (int i = 0; i < mWindowDecorByTaskId.size(); i++) {
                decoration = mWindowDecorByTaskId.valueAt(i);
                if (decoration == null) {
                    continue;
                } else {
                    taskInfo = decoration.getTaskInfo();
                }

                // Check if display has been rotated between portrait & landscape
                if (displayId == taskInfo.displayId && (fromRotation % 2 != toRotation % 2)) {
                    final Rect validDragArea = decoration.getValidDragArea();
                    // If not draggable, return
                    if (validDragArea == null) return;
                    // Check if the task bounds on the rotated display will be out of bounds.
                    // If so, then update task bounds to be within reachable area.
                    final Rect taskBounds = new Rect(
                            taskInfo.configuration.windowConfiguration.getBounds());
                    if (DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(
                            taskBounds, validDragArea)) {
                        t.setBounds(taskInfo.token, taskBounds);
                    }
                }
            }
        };
        mTaskPositionerFactory = taskPositionerFactory;
        mFocusTransitionObserver = focusTransitionObserver;
        mDesktopModeEventLogger = desktopModeEventLogger;
        mDesktopModeUiEventLogger = desktopModeUiEventLogger;
        mTaskResourceLoader = taskResourceLoader;
        mDesktopModeCompatPolicy = desktopModeCompatPolicy;
        mDesktopTilingDecorViewModel = desktopTilingDecorViewModel;
        // TODO(b/467367552): Remove handling dependency in Dagger.
        snapController.start(this);
        mMultiDisplayDragMoveIndicatorController = multiDisplayDragMoveIndicatorController;
        mLatencyTracker = LatencyTracker.getInstance(mContext);
        mDesksOrganizer = desksOrganizer;
        mShellDesktopState = shellDesktopState;
        mDesktopConfig = desktopConfig;
        mWindowDecorationActions =
                new DefaultWindowDecorationActions(this, mDesktopTasksController,
                        mContext, mDesktopModeUiEventLogger, mCompatUI);
        mGestureExclusionTracker =
                new WindowDecorationGestureExclusionTracker(mContext, mWindowManager,
                        mDisplayController, mMainExecutor, shellInit, (displayId, region) -> {
                    onExclusionRegionChanged(displayId, region);
                    return Unit.INSTANCE;
                });
        mLockTaskChangeListener = lockTaskChangeListener;
        mPinnedLayerController = pinnedLayerController;
        mPinnedLayerUiState = pinnedLayerUiState;
        mDecorThemeUtilFactory = decorThemeUtilFactory;
        mBubbleFeatureConfig = bubbleFeatureConfig;
        mFluidTaskResizer = fluidTaskResizer;
        mVeiledTaskResizer = veiledTaskResizer;
        mMultiDisplayTaskMover = multiDisplayTaskMover;
        mRecentTasksController = recentTasksController;
        mRecentsTransitionStateTracker = recentsTransitionStateTracker;
        mWindowDecorations = new WindowDecorationsImpl(
                this, appHandleNotifier, mMainImmediateScope);
        mShellController.addStatusBarHoverListener(this);
        mBubbleController = bubbleController;
        desktopFirstListenerManager.ifPresent(manager -> manager.registerListener(this));
        shellInit.addInitCallback(this::onInit, this);
    }

    @OptIn(markerClass = ExperimentalCoroutinesApi.class)
    private void onInit() {
        mShellController.addKeyguardChangeListener(mDesktopModeKeyguardChangeListener);
        mShellCommandHandler.addDumpCallback(this::dump, this);
        mDisplayInsetsController.addGlobalInsetsChangedListener(
                new DesktopModeOnInsetsChangedListener());
        mDesktopTasksController.setOnTaskResizeAnimationListener(
                new DesktopModeOnTaskResizeAnimationListener());
        mDesktopTasksController.setOnTaskRepositionAnimationListener(
                new DesktopModeOnTaskRepositionAnimationListener());
        final TaskLayerPropertyHandoverTargetByIdImpl handoverTargetById =
                new TaskLayerPropertyHandoverTargetByIdImpl();
        mOnTargetCornerRadiusChangedListener =
                handoverTargetById::notifyOnTargetCornerRadiusChanged;
        mDesktopTasksController.setTaskLayerPropertyHandoverTargetById(handoverTargetById);
        mRecentTasksController.ifPresent(
                c -> c.getDeskLayerPropertyTargetHelper()
                        .setTaskLayerPropertyHandoverTargetById(handoverTargetById)
        );
        if (mPinnedLayerController != null) {
            mPinnedLayerController.setOnTaskRepositionAnimationListener(
                    new DesktopModeOnTaskRepositionAnimationListener()
            );
        }
        if (mPinnedLayerUiState != null) {
            mPinnedLayerUiState.setOnTaskResizeAnimationListener(
                    new DesktopModeOnTaskResizeAnimationListener()
            );
        }
        mDisplayController.addDisplayChangingController(mOnDisplayChangingListener);
        mDisplayController.addDisplayWindowListener(mOnDisplaysChangedListener);
        if (mShellDesktopState.canEnterDesktopModeOrShowAppHandle()
                && (Flags.enableDesktopWindowingAppHandleEducation()
                        || com.android.wm.shell.Flags.enableAppHandleEduPopup())) {
            mAppHandleEducationController.setAppHandleEducationTooltipCallbacks(
                    /* appHandleTooltipClickCallback= */(taskId) -> {
                        mWindowDecorationActions.onOpenHandleMenu(taskId);
                        return Unit.INSTANCE;
                    },
                    /* onToDesktopClickCallback= */(taskId, desktopModeTransitionSource) -> {
                        moveToDesktop(taskId, desktopModeTransitionSource);
                        return Unit.INSTANCE;
                    });
        }
        mFocusTransitionObserver.setLocalFocusTransitionListener(this, mMainExecutor);
        mDesksOrganizer.addOnDesktopTaskInfoChangedListener((taskInfo) -> {
            onTaskInfoChanged(taskInfo);
            return Unit.INSTANCE;
        });
        mDesksOrganizer.addOnDesktopTaskVanishedListener((taskInfo) -> {
            onTaskVanished(taskInfo);
            return Unit.INSTANCE;
        });
        mLockTaskChangeListener.addListener(this);
    }

    @Override
    public void onFocusedTaskChanged(RunningTaskInfo taskInfo, boolean isFocusedOnDisplay,
            boolean isFocusedGlobally) {
        final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decor == null) {
            return;
        }
        if (!isFocusedGlobally) {
            decor.cancelDrag();
        }
        decor.relayout(decor.getTaskInfo(), isFocusedGlobally, decor.getExclusionRegion());
    }

    @Override
    public void setFreeformTaskTransitionStarter(FreeformTaskTransitionStarter transitionStarter) {
        mTaskOperations = new TaskOperations(transitionStarter, mContext);
        mDesktopTasksController.setFreeformTaskTransitionStarter(transitionStarter);
    }

    @Override
    public void setSplitScreenController(SplitScreenController splitScreenController) {
        if (mSplitScreenController != null && mSplitScreenListener != null) {
            mSplitScreenController.unregisterSplitScreenListener(mSplitScreenListener);
            mSplitScreenListener = null;
        }
        mSplitScreenController = splitScreenController;
        mCaptionVisibilityHelper.setSplitScreenController(splitScreenController);
        if (mSplitScreenController != null) {
            mSplitScreenListener = new SplitScreen.SplitScreenListener() {
                private boolean mWasDividerMoving = false;

                @Override
                public void onSplitBoundsChangeFinished(Rect rootBounds, Rect mainBounds,
                        Rect sideBounds, boolean changed) {
                    mWasDividerMoving = false;
                    relayoutSplitScreenWindowDecorations("onSplitBoundsChangeFinished");
                }

                @Override
                public void onSplitBoundsChanging() {
                    if (mSplitScreenController == null) return;
                    final boolean isMoving = mSplitScreenController.isDividerMoving();
                    if (isMoving != mWasDividerMoving) {
                        mWasDividerMoving = isMoving;
                        relayoutSplitScreenWindowDecorations("onSplitBoundsChanging");
                    }
                }
            };
            mSplitScreenController.registerSplitScreenListener(mSplitScreenListener);
        }
    }

    private void relayoutSplitScreenWindowDecorations(String reason) {
        if (mSplitScreenController == null) return;
        ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                "relayoutSplitScreenWindowDecorations called by %s", reason);
        for (int i = 0; i < mWindowDecorByTaskId.size(); ++i) {
            final WindowDecorationWrapper decor = mWindowDecorByTaskId.valueAt(i);
            final int taskId = decor.getTaskInfo().taskId;
            if (mSplitScreenController.isTaskInAppHandleImmersiveSplitScreen(taskId)) {
                decor.relayout(
                        decor.getTaskInfo(),
                        decor.getHasGlobalFocus(),
                        decor.getExclusionRegion());
            }
        }
    }

    @Override
    public boolean onTaskOpening(
            ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl taskSurface,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        final WindowDecorationWrapper existingDecor = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (!shouldCreateWindowDecor(taskInfo)) {
            if (DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()
                    && existingDecor != null) {
                destroyWindowDecoration(taskInfo);
            }
            return false;
        }

        boolean createdDecoration = false;
        if (!DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()
                || existingDecor == null) {
            createWindowDecoration(taskInfo, taskSurface, startT, finishT);
            createdDecoration = true;
        }
        if (Flags.enableRectMaximizedWindows()) {
            final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskInfo.taskId);
            decor.commitTaskCornerRadius(
                    startT,
                    /* onlyCommitWhenChanged= */ false,
                    /* displayId= */ null,
                    /* taskBounds= */ null,
                    /* cornerRadius= */ null);
        }
        return createdDecoration;
    }

    @Override
    public void onTaskInfoChanged(RunningTaskInfo taskInfo) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decoration == null) return;
        final RunningTaskInfo oldTaskInfo = decoration.getTaskInfo();

        if (taskInfo.displayId != oldTaskInfo.displayId
                && !DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
            removeTaskFromEventReceiver(oldTaskInfo.displayId);
            incrementEventReceiverTasks(taskInfo.displayId);
        }

        if (Flags.deferWindowDecorRelayoutDuringToggleResize()
                && mDesktopTasksController.isToggleResizing(taskInfo.taskId)) {
            // Defer relayout until the transition finishes to avoid flickering/glitches.
            // During a toggle-resize transition (maximize/restore/snap), if we relayout the
            // decoration immediately in response to onTaskInfoChanged, it will render the new
            // decoration state at the target bounds before the transition animation starts, causing
            // it to leak on screen. By deferring, we keep the decoration in its start state, so it
            // is correctly hidden with the leash, and only update it when the transition ends.
            ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                    "deferWindowDecorRelayoutDuringToggleResize: Deferring relayout for taskId=%d",
                    taskInfo.taskId);
            decoration.updateTaskInfo(taskInfo);
            return;
        }

        // Pass the current global focus status to avoid updates outside of a ShellTransition.
        decoration.relayout(
                taskInfo, decoration.getHasGlobalFocus(), decoration.getExclusionRegion());
        mActivityOrientationChangeHandler.ifPresent(handler ->
                handler.handleActivityOrientationChange(oldTaskInfo, taskInfo));
    }

    @Override
    public void onTaskVanished(RunningTaskInfo taskInfo) {
        // A task vanishing doesn't necessarily mean the task was closed, it could also mean its
        // windowing mode changed. We're only interested in closing tasks so checking whether
        // its info still exists in the task organizer is one way to disambiguate.
        final boolean closed = mTaskOrganizer.getRunningTaskInfo(taskInfo.taskId) == null;
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Task Vanished: #%d closed=%b", taskInfo.taskId, closed);
        if (closed) {
            // Destroying the window decoration is usually handled when a TRANSIT_CLOSE transition
            // changes happen, but there are certain cases in which closing tasks aren't included
            // in transitions, such as when a non-visible task is closed. See b/296921167.
            // Destroy the decoration here in case the lack of transition missed it.
            destroyWindowDecoration(taskInfo);
        }
    }

    @Override
    public void onTaskChanging(
            RunningTaskInfo taskInfo,
            SurfaceControl taskSurface,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (!shouldCreateWindowDecor(taskInfo)) {
            if (decoration != null) {
                destroyWindowDecoration(taskInfo);
            }
            return;
        }

        if (decoration == null) {
            createWindowDecoration(taskInfo, taskSurface, startT, finishT);
        } else {
            decoration.relayout(taskInfo, startT, finishT, false /* applyStartTransactionOnDraw */,
                    false /* shouldSetTaskPositionAndCrop */,
                    mFocusTransitionObserver.hasGlobalFocus(taskInfo),
                    mGestureExclusionTracker.getExclusionRegion(taskInfo.displayId),
                    /* inSyncWithTransition= */ true, taskSurface);
        }
    }

    @Override
    public void onLockTaskModeChanged(int mode) {
        forAllWindowDecorations(decoration -> {
            final RunningTaskInfo taskInfo = decoration.getTaskInfo();
            decoration.relayout(taskInfo, decoration.getHasGlobalFocus(),
                    decoration.getExclusionRegion());
        });
    }

    /**
     * Creates an {@link InteractionJankMonitor.Configuration.Builder} for the given task and CUJ,
     * or {@code null} if no window decoration exists for the task.
     */
    @Nullable
    public InteractionJankMonitor.Configuration.Builder createJankConfigBuilder(
            int taskId, int cujType, long timeoutMs, Handler handler) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return null;
        }
        return decoration.createJankConfigBuilder(cujType, timeoutMs, handler);
    }

    private void forAllWindowDecorations(Consumer<WindowDecorationWrapper> callback) {
        forAllWindowDecorations(callback, /* reverseOrder= */ false);
    }

    private void forAllWindowDecorations(Consumer<WindowDecorationWrapper> callback,
            boolean reverseOrder) {
        final int decorSize = mWindowDecorByTaskId.size();
        if (reverseOrder) {
            for (int i = decorSize - 1; i >= 0; i--) {
                final WindowDecorationWrapper decoration = mWindowDecorByTaskId.valueAt(i);
                if (decoration == null) continue;
                callback.accept(decoration);
            }
        } else {
            for (int i = 0; i < decorSize; i++) {
                final WindowDecorationWrapper decoration = mWindowDecorByTaskId.valueAt(i);
                if (decoration == null) continue;
                callback.accept(decoration);
            }
        }
    }

    private void initializeTiling(RunningTaskInfo taskInfo) {
        DesktopRepository taskRepository = mDesktopUserRepositories.getCurrent();
        Integer deskId = taskRepository.getActiveDeskId(taskInfo.displayId);
        if (deskId == null) {
            return;
        }
        Integer leftTiledTaskId = taskRepository.getLeftTiledTask(deskId);
        Integer rightTiledTaskId = taskRepository.getRightTiledTask(deskId);
        if (leftTiledTaskId != null && leftTiledTaskId == taskInfo.taskId) {
            snapPersistedTaskToHalfScreen(
                    taskInfo,
                    taskInfo.configuration.windowConfiguration.getBounds(),
                    SnapPosition.LEFT
            );
        }
        if (rightTiledTaskId != null && rightTiledTaskId == taskInfo.taskId) {
            snapPersistedTaskToHalfScreen(
                    taskInfo,
                    taskInfo.configuration.windowConfiguration.getBounds(),
                    SnapPosition.RIGHT
            );
        }
    }

    @Override
    public void onTaskClosing(
            RunningTaskInfo taskInfo,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decoration == null) return;

        decoration.relayout(taskInfo, startT, finishT, false /* applyStartTransactionOnDraw */,
                false /* shouldSetTaskPositionAndCrop */,
                mFocusTransitionObserver.hasGlobalFocus(taskInfo),
                mGestureExclusionTracker.getExclusionRegion(taskInfo.displayId),
                /* inSyncWithTransition= */ true, /* taskSurface */ null);
    }

    @Override
    public void destroy() {
        mShellController.removeStatusBarHoverListener(this);
    }

    @Override
    public void destroyWindowDecoration(RunningTaskInfo taskInfo) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decoration == null) return;

        decoration.removeOnTargetCornerRadiusChangedListener(mOnTargetCornerRadiusChangedListener);
        decoration.close();
        final int displayId = taskInfo.displayId;
        if (mEventReceiversByDisplay.contains(displayId)
                && !DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
            removeTaskFromEventReceiver(displayId);
        }
        // Remove the decoration from the cache last because WindowDecoration#close could still
        // issue CANCEL MotionEvents to touch listeners before its view host is released.
        // See b/327664694.
        mWindowDecorByTaskId.remove(taskInfo.taskId);
    }

    /**
     * Handles a hover event change in the status bar for a specific display.
     *
     * This method is called when the status bar's hover state changes (e.g., a mouse pointer
     * enters or exits the status bar area). It iterates through all active window
     * decorations on the given display and notifies them of the hover state change,
     * which may trigger the visibility of fullscreen window controls (such as the
     * FullscreenHeader).
     *
     * @param displayId the ID of the display where the status bar hover event occurred
     * @param hovered {@code true} if the status bar is currently being hovered;
     *                {@code false} otherwise
     */
    public void onStatusBarHoverChanged(int displayId, boolean hovered, float x, float y) {
        ProtoLog.d(WM_SHELL_WINDOW_DECORATION,
                "onStatusBarHoverChanged displayId=%d hovered=%b x=%f y=%f",
                displayId, hovered, x, y);
        if (hovered) {
            mStatusBarHoverPositionByDisplayId.put(displayId, new PointF(x, y));
        } else {
            mStatusBarHoverPositionByDisplayId.remove(displayId);
        }
        forAllWindowDecorations((decoration) -> {
            if (decoration.getTaskInfo().displayId == displayId) {
                decoration.onStatusBarHoverChanged(hovered, x, y);
            }
        });
    }

    private void onCaptionHoveredChanged(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        decoration.onCaptionHoveredChanged();
    }

    private void onOpenAppInfo(RunningTaskInfo taskInfo) {
        final String packageName = ComponentUtils.getPackageName(taskInfo);
        if (packageName == null) {
            return;
        }
        final Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", packageName, null))
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        final ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(
                taskInfo.displayId);
        mContext.startActivityAsUser(intent, options.toBundle(), UserHandle.of(taskInfo.userId));

    }

    @Override
    @Nullable
    public WindowDecorations asWindowDecorations() {
        return mWindowDecorations;
    }

    private Optional<PointF> getStatusBarHoverPosition(int displayId) {
        return Optional.ofNullable(mStatusBarHoverPositionByDisplayId.get(displayId));
    }

    private void onExclusionRegionChanged(int displayId, @NonNull Region exclusionRegion) {
        forAllWindowDecorations(decoration -> {
            if (decoration.getTaskInfo().displayId == displayId) {
                decoration.onExclusionRegionChanged(exclusionRegion);
            }
        });
    }

    private void openHandleMenu(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                    "openHandleMenu: decoration is null for taskId=%d", taskId);
            return;
        }
        // TODO(b/379873022): Run the instance check and the AssistContent request in
        //  createHandleMenu on the same bg thread dispatch.
        mBgExecutor.execute(() -> {
            if (decoration.getTaskInfo() == null) {
                ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                        "openHandleMenu: taskInfo is null on bg thread for taskId=%d", taskId);
                return;
            }
            final int numOfInstances = checkNumberOfOtherInstances(decoration.getTaskInfo());
            mMainExecutor.execute(() -> {
                if (decoration.getHandleMenuController() == null) return;
                decoration.getHandleMenuController().createHandleMenu(
                        numOfInstances >= MANAGE_WINDOWS_MINIMUM_ADDITIONAL_INSTANCES);
            });
        });
    }

    private void onToggleSizeInteraction(
            int taskId, @NonNull ToggleTaskSizeInteraction.AmbiguousSource source,
            @Nullable InputMethod inputMethod) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        if (mPinnedLayerController != null && mPinnedLayerController.isPinned(taskId)) {
            return;
        }
        final ToggleTaskSizeInteraction interaction =
                createToggleSizeInteraction(decoration, source, inputMethod);
        if (interaction == null) {
            return;
        }
        if (interaction.getCujTracing() != null) {
            mInteractionJankMonitor.begin(
                    decoration.getTaskSurface(), mContext, mMainHandler,
                    interaction.getCujTracing(), interaction.getJankTag());
        }
        mDesktopTasksController.toggleDesktopTaskSize(decoration.getTaskInfo(), interaction, null);
    }

    @Nullable
    private ToggleTaskSizeInteraction createToggleSizeInteraction(
            @NonNull WindowDecorationWrapper decoration,
            @NonNull ToggleTaskSizeInteraction.AmbiguousSource source,
            @Nullable InputMethod inputMethod) {
        final RunningTaskInfo taskInfo = decoration.getTaskInfo();

        final DisplayLayout displayLayout = mDisplayController.getDisplayLayout(taskInfo.displayId);
        if (displayLayout == null) {
            return null;
        }
        boolean isMaximized = DesktopModeUtils.isTaskMaximized(taskInfo, displayLayout);

        return new ToggleTaskSizeInteraction(
                isMaximized
                        ? ToggleTaskSizeInteraction.Direction.RESTORE
                        : ToggleTaskSizeInteraction.Direction.MAXIMIZE,
                ToggleTaskSizeUtilsKt.toSource(source, isMaximized),
                inputMethod
        );
    }

    private void onEnterOrExitImmersive(RunningTaskInfo taskInfo) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decoration == null) {
            return;
        }
        final DesktopRepository desktopRepository = mDesktopUserRepositories.getProfile(
                taskInfo.userId);
        if (Flags.disableDesktopWindowingFullImmersive()
                || !mDesktopImmersiveController.isPresent()) {
            return;
        }
        if (desktopRepository.isTaskInFullImmersiveState(taskInfo.taskId)) {
            mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                    DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_MENU_TAP_TO_RESTORE);
            mDesktopImmersiveController.get().moveTaskToNonImmersive(decoration.getTaskInfo(),
                    DesktopImmersiveController.ExitReason.USER_INTERACTION);
        } else {
            mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                    DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_MENU_TAP_TO_IMMERSIVE);
            removeTaskIfTiled(decoration.getTaskInfo().displayId, decoration.getTaskInfo().taskId);
            mDesktopImmersiveController.get().moveTaskToImmersive(decoration.getTaskInfo());
        }
    }

    /** Snap-resize a task to the left or right side of the desktop. */
    public void onSnapResize(int taskId, boolean left, InputMethod inputMethod, boolean fromMenu) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }

        if (fromMenu) {
            final DesktopModeUiEventLogger.DesktopUiEventEnum event = left
                    ? DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_MENU_TAP_TO_TILE_TO_LEFT
                    : DesktopUiEventEnum.DESKTOP_WINDOW_MAXIMIZE_BUTTON_MENU_TAP_TO_TILE_TO_RIGHT;
            mDesktopModeUiEventLogger.log(decoration.getTaskInfo(), event);
        }

        mInteractionJankMonitor.begin(decoration.getTaskSurface(), mContext, mMainHandler,
                Cuj.CUJ_DESKTOP_MODE_SNAP_RESIZE, "maximize_menu_resizable");
        mDesktopTasksController.handleInstantSnapResizingTask(
                decoration.getTaskInfo(),
                left ? SnapPosition.LEFT : SnapPosition.RIGHT,
                left ? ResizeTrigger.SNAP_LEFT_MENU : ResizeTrigger.SNAP_RIGHT_MENU,
                inputMethod);
    }

    private void openInBrowser(int taskId, @NonNull Intent intent) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        openInBrowser(intent, decoration.getUser(), decoration.getTaskInfo().displayId);
    }

    private void openInBrowser(
            @NonNull Intent intent, @NonNull UserHandle userHandle, int displayId) {
        final ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId);
        mContext.startActivityAsUser(intent, options.toBundle(), userHandle);
    }

    /**
     * Opens the pinned settings for the task.
     */
    private void openPinnedSettings(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        final RunningTaskInfo taskInfo = decoration.getTaskInfo();
        final String packageName = ComponentUtils.getPackageName(taskInfo);
        if (packageName == null) {
            return;
        }
        final Intent intent = new Intent(Settings.ACTION_PICTURE_IN_PICTURE_SETTINGS)
                .setData(Uri.fromParts("package", packageName, null))
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        mContext.startActivityAsUser(intent, decoration.getUser());
    }

    private void moveToDesktop(int taskId, DesktopModeTransitionSource source) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        if (!DesktopTasksController.Companion.useMixpatcher()) {
            if (decoration.getTaskInfo().configuration.windowConfiguration.getWindowingMode()
                    == WINDOWING_MODE_MULTI_WINDOW) {
                mInteractionJankMonitor.begin(decoration.getTaskSurface(), mContext, mMainHandler,
                        CUJ_DESKTOP_MODE_MOVE_FROM_SPLIT_SCREEN);
            } else {
                mInteractionJankMonitor.begin(decoration.getTaskSurface(), mContext, mMainHandler,
                        CUJ_DESKTOP_MODE_ENTER_MODE_APP_HANDLE_MENU);
            }
        }
        mLatencyTracker.onActionStart(LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU);
        final IBinder transition = mDesktopTasksController.moveTaskToDefaultDeskAndActivate(
                taskId, wct, source, /* remoteTransition= */ null);
        if (transition == null) {
            mLatencyTracker.onActionCancel(
                    LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU);
        } else if (DesktopTasksController.Companion.useMixpatcher()) {
            mDesktopTransitionPlanner.trackLatency(transition,
                    LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_MENU);
        }

        if (source == DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON) {
            mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_MENU_TAP_TO_DESKTOP_MODE);
        }
    }

    private void onManageWindows(int taskId) {
        final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskId);
        if (decor == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                    "onManageWindows: decor is null for taskId=%d", taskId);
            return;
        }
        mBgExecutor.execute(() -> {
            if (decor.getTaskInfo() == null) {
                ProtoLog.w(WM_SHELL_DESKTOP_MODE,
                        "onManageWindows: taskInfo is null on bg thread for taskId=%d", taskId);
                return;
            }
            final ArrayList<Pair<Integer, TaskSnapshot>> snapshotList =
                    getTaskSnapshots(decor.getTaskInfo());
            if (!snapshotList.isEmpty()) {
                mMainExecutor.execute(() -> {
                    if (decor.getManageWindowsMenuController() == null) return;
                    decor.getManageWindowsMenuController()
                            .createManageWindowsMenu(snapshotList);
                });
            }
        });
    }

    private void moveToFullscreen(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        if (isTaskInSplitScreen(taskId)) {
            mSplitScreenController.moveTaskToFullscreen(taskId,
                    SplitScreenController.EXIT_REASON_DESKTOP_MODE);
        } else {
            mDesktopTasksController.moveToFullscreen(taskId,
                    DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON,
                    /* remoteTransition= */ null);
        }
        mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_MENU_TAP_TO_FULL_SCREEN);
    }

    private void moveToSplit(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }

        int displayId = decoration.getTaskInfo().displayId;
        final int orientation = mDisplayController.getDisplayContext(displayId).getResources()
                .getConfiguration().orientation;

        // Set leftOrTop as True to split to the top in portrait mode.
        // Set leftOrTop as False to split to the right in landscape mode.
        boolean leftOrTop = orientation == Configuration.ORIENTATION_PORTRAIT;

        mDesktopTasksController.requestSplit(decoration.getTaskInfo(), leftOrTop);
        mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_MENU_TAP_TO_SPLIT_SCREEN);
    }

    private void moveToFloat(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        // When the app enters float, the handle will no longer be visible, meaning
        // we shouldn't receive input for it any longer.
        decoration.disposeStatusBarInputLayer();
        mDesktopTasksController.requestFloat(decoration.getTaskInfo());
    }

    private void launchNewWindow(int taskId) {
        final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
        if (decoration == null) {
            return;
        }
        mDesktopTasksController.openNewWindow(decoration.getTaskInfo());
        mDesktopModeUiEventLogger.log(decoration.getTaskInfo(),
                DesktopUiEventEnum.DESKTOP_WINDOW_MULTI_INSTANCE_NEW_WINDOW_CLICK);
    }

    private ArrayList<Pair<Integer, TaskSnapshot>> getTaskSnapshots(
            @NonNull RunningTaskInfo callerTaskInfo
    ) {
        final ArrayList<Pair<Integer, TaskSnapshot>> snapshotList = new ArrayList<>();
        final IActivityManager activityManager = ActivityManager.getService();
        final List<ActivityManager.RecentTaskInfo> recentTasks;
        try {
            recentTasks = mActivityTaskManager.getRecentTasks(
                    Integer.MAX_VALUE,
                    ActivityManager.RECENT_WITH_EXCLUDED,
                    activityManager.getCurrentUser().id);
        } catch (RemoteException e) {
            ProtoLog.e(WM_SHELL_DESKTOP_MODE,
                    "%s: Error getting recent tasks: %s", TAG, e);
            return new ArrayList<>();
        }
        final String callerPackageName = ComponentUtils.getPackageName(callerTaskInfo);
        if (callerPackageName == null) {
            ProtoLog.e(WM_SHELL_DESKTOP_MODE,
                    "%s: Error getting package name for task: %d", TAG,
                    callerTaskInfo.taskId);
            return new ArrayList<>();
        }
        for (ActivityManager.RecentTaskInfo info : recentTasks) {
            final String packageName = ComponentUtils.getPackageName(info);
            if (!callerPackageName.equals(packageName)) {
                continue;
            }
            // TODO(b/337903443): Fix this returning null for freeform tasks.
            try {
                TaskSnapshot screenshot = TaskSnapshotManager.getInstance().getTaskSnapshot(
                        info.taskId, TaskSnapshotManager.RESOLUTION_HIGH);
                if (screenshot == null) {
                    screenshot = TaskSnapshotManager.getInstance().takeTaskSnapshot(
                            info.taskId, false /* updateCache */);
                }
                snapshotList.add(new Pair(info.taskId, screenshot));
            } catch (RemoteException e) {
                ProtoLog.e(WM_SHELL_DESKTOP_MODE,
                        "%s: Error getting task snapshot for task %d: %s", TAG, info.taskId, e);
                return new ArrayList<>();
            }
        }
        return snapshotList;
    }

    /** Returns true if the task has a window decoration. */
    public boolean hasWindowDecoration(int taskId) {
        return mWindowDecorByTaskId.get(taskId) != null;
    }

    @Override
    public boolean snapToHalfScreen(@NonNull RunningTaskInfo taskInfo,
            @NonNull Rect currentDragBounds, @NonNull SnapPosition position,
            int destinationDisplayId, @Nullable OnAnimationStartListener onAnimationStart) {
        return mDesktopTilingDecorViewModel.snapToHalfScreen(taskInfo,
                mWindowDecorByTaskId.get(taskInfo.taskId), position, currentDragBounds,
                destinationDisplayId, /* destinationBoundsOverride= */ null, onAnimationStart);
    }

    @Override
    public boolean snapPersistedTaskToHalfScreen(@NotNull RunningTaskInfo taskInfo,
            @NotNull Rect currentDragBounds, @NotNull SnapPosition position) {
        return mDesktopTilingDecorViewModel.snapToHalfScreen(taskInfo,
                mWindowDecorByTaskId.get(taskInfo.taskId), position, currentDragBounds,
                taskInfo.displayId, currentDragBounds, /* onAnimationStart= */ null);
    }

    @Override
    public void notifyTilingOfExplodedViewReorder(int deskId, int topTaskId) {
        mDesktopTilingDecorViewModel.onExplodedViewReorder(deskId, topTaskId);
    }

    @Override
    public void onDisplayLayoutChange(int displayId, Configuration config,
            @NonNull Rect oldStableBounds, double newToOldDpiRatio) {
        mDesktopTilingDecorViewModel.onDisplayLayoutChange(displayId, config, oldStableBounds,
                newToOldDpiRatio);
    }

    @Override
    public @NonNull Rect getDividerBounds(int deskId) {
        return mDesktopTilingDecorViewModel.getDividerBounds(deskId);
    }

    @Override
    public void onDeskActivated(int deskId, int displayId) {
        if (mDesktopTilingDecorViewModel.tilingDeskActive(deskId)) {
            return;
        }
        final DesktopRepository repository = mDesktopUserRepositories.getCurrent();
        final Integer leftTaskId = repository.getLeftTiledTask(deskId);
        final Integer rightTaskId = repository.getRightTiledTask(deskId);
        // if the decor wrapper is null, tiling will be initialised when the decor is created.
        if (leftTaskId != null && mWindowDecorByTaskId.get(leftTaskId) != null) {
            final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(leftTaskId);
            final RunningTaskInfo taskInfo = decor.getTaskInfo();
            final Rect currentBounds = taskInfo.configuration.windowConfiguration.getBounds();
            snapPersistedTaskToHalfScreen(taskInfo, currentBounds, SnapPosition.LEFT);
        }

        if (rightTaskId != null && mWindowDecorByTaskId.get(rightTaskId) != null) {
            final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(rightTaskId);
            final RunningTaskInfo taskInfo = decor.getTaskInfo();
            final Rect currentBounds = taskInfo.configuration.windowConfiguration.getBounds();
            snapPersistedTaskToHalfScreen(taskInfo, currentBounds, SnapPosition.RIGHT);
        }
    }

    /**
     * @deprecated will be removed once window decoration refactor is turned on
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public boolean updateAppToWebEducationRequestTimestamp(int taskId,
            long latestOpenInBrowserEducationTimestamp) {
        final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskId);
        if (decor == null) return false;
        return decor.updateAppToWebEducationRequestTimestamp(latestOpenInBrowserEducationTimestamp);
    }

    /**
     * @deprecated will be removed once window decoration refactor is turned on
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public Object isBrowserSessionAvailable(RunningTaskInfo taskInfo,
            @NonNull Continuation<? super Boolean> completion) {
        final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (decor == null) return false;
        return decor.isBrowserSessionAvailable();
    }

    /**
     * @deprecated will be removed once window decoration refactor is turned on
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public boolean isCapturedLinkAvailable(int taskId) {
        final WindowDecorationWrapper decor = mWindowDecorByTaskId.get(taskId);
        if (decor == null) return false;
        return decor.isCapturedLinkAvailable();
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void setCapturedLink(int taskId, @NonNull Uri link,
            long timeStamp) {
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void onCapturedLinkUsed(int taskId) {

    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    @Nullable
    public Object getAppToWebIntent(@NonNull RunningTaskInfo taskInfo,
            boolean isBrowserApp, @NonNull Continuation<? super Intent> completion) {
        return null;
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public boolean shouldShowFirstRunPrompt(RunningTaskInfo taskInfo) {
        return false;
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public boolean isFirstRunPromptShown(RunningTaskInfo taskInfo) {
        return false;
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void onFirstRunPromptShown(RunningTaskInfo taskInfo) {
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void clearFirstRunPromptAckedPackages(int userId, String packageName) {
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void clearAllFirstRunPromptAckedPackages(int userId) {
    }

    /**
     * @deprecated Actual implementation within {@link WindowDecoration}
     * TODO: b/409648813 : to be removed when [WindowDecoration] is deprecated.
     */
    @Deprecated
    @Override
    public void onFirstRunPromptAcked(RunningTaskInfo taskInfo) {
    }

    @Override
    public void removeTaskIfTiled(int displayId, int taskId) {
        mDesktopTilingDecorViewModel.removeTaskIfTiled(displayId, taskId);
    }

    @Override
    public void onUserChange(int userId) {
        mDesktopTilingDecorViewModel.onUserChange(userId);
    }

    @Override
    public void onRecentsAnimationEndedToSameDesk() {
        mDesktopTilingDecorViewModel.onOverviewAnimationEndedToSameDesk();
    }

    @Override
    public boolean moveTaskToFrontIfTiled(@NonNull RunningTaskInfo taskInfo) {
        return mDesktopTilingDecorViewModel.moveTaskToFrontIfTiled(taskInfo);
    }

    @Override
    @NotNull
    public Rect getLeftSnapBoundsIfTiled(int displayId) {
        return mDesktopTilingDecorViewModel.getLeftSnapBoundsIfTiled(displayId);
    }

    @Override
    @NotNull
    public Rect getRightSnapBoundsIfTiled(int displayId) {
        return mDesktopTilingDecorViewModel.getRightSnapBoundsIfTiled(displayId);
    }

    @Override
    public void onTaskLaunchStarted() {
        mDesktopTilingDecorViewModel.onTaskLaunchStarted();
    }

    @Override
    public void onDeskSwitchAnimationStarting(int displayId, int fromDeskId, int toDeskId) {
        mDesktopTilingDecorViewModel.onDeskSwitchAnimationStarting(displayId, fromDeskId, toDeskId);
    }

    @Override
    public void onDeskSwitchAnimationEnded(int displayId, int deskId) {
        mDesktopTilingDecorViewModel.onDeskSwitchAnimationEnded(displayId, deskId);
    }

    @Override
    public void onDeskDeactivated(int deskId) {
        mDesktopTilingDecorViewModel.onDeskDeactivated(deskId);
    }

    @Override
    public void onDisplayDisconnected(int disconnectedDisplayId) {
        mDesktopTilingDecorViewModel.onDisplayDisconnected(disconnectedDisplayId);
    }

    @Override
    public void onDeskRemoved(int deskId) {
        mDesktopTilingDecorViewModel.onDeskRemoved(deskId);
    }

    /** Registers a {@link CaptionTouchStatusListener}. */
    public void registerCaptionTouchStatusListener(CaptionTouchStatusListener l) {
        mCaptionTouchStatusListener = l;
    }

    private void closeTask(int taskId, Boolean forceKeepDesktop) {
        final RunningTaskInfo taskInfo = mTaskOrganizer.getRunningTaskInfo(taskId);
        if (taskInfo == null) {
            ProtoLog.d(WM_SHELL_WINDOW_DECORATION, "closeTask: Task=%d not found", taskId);
            return;
        }
        closeTask(taskInfo, forceKeepDesktop);
    }

    private void closeTask(RunningTaskInfo task) {
        closeTask(task, /* forceKeepDesktop= */ false);
    }

    private void closeTask(RunningTaskInfo task, Boolean forceKeepDesktop) {
        if (mPinnedLayerController != null && mPinnedLayerController.isPinned(task.taskId)) {
            closePinnedTask(task);
        } else {
            closeDesktopTask(task, forceKeepDesktop);
        }
    }

    /**
     * Closes a task.
     * This method requests DesktopTasksController to close a task and announce a new focus window
     * if it closes a desktop task.
     * Must call the method on the shell main executor.
     * @param task Task to be closed.
     */
    private void closeDesktopTask(RunningTaskInfo task, Boolean forceKeepDesktop) {
        mDesktopTasksController.closeTask(task, forceKeepDesktop);
    }

    /**
     * Closes a pinned task and announces the new focused window if the task has been closed.
     *
     * @param task The pinned task to be closed.
     */
    private void closePinnedTask(RunningTaskInfo task) {
        mPinnedLayerController.closeTask(task);
    }

    private void moveTaskToFront(ActivityManager.RunningTaskInfo taskInfo) {
        // TODO(b/356962065): during a drag-move, this shouldn't be a WCT - just move the
        //  task surface to the top of other tasks and reorder once the user releases the
        //  gesture together with the bounds' WCT. This is probably still valid for other
        //  gestures like simple clicks.
        final int taskId = taskInfo.taskId;
        if (!mFocusTransitionObserver.hasGlobalFocus(taskInfo)) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "(taskId=%d) moveTaskToFront display=%d globallyFocusedTaskId=%d "
                            + "globallyFocusedDisplayId=%d",
                    taskId,
                    taskInfo.displayId,
                    mFocusTransitionObserver.getGloballyFocusedTaskId(),
                    mFocusTransitionObserver.getGloballyFocusedDisplayId());
            final boolean isPinned =
                    mPinnedLayerController != null && mPinnedLayerController.isPinned(taskId);
            if (isPinned) {
                mPinnedLayerController.requestFocus(taskInfo);
            } else {
                mDesktopModeUiEventLogger.log(taskInfo,
                        DesktopUiEventEnum.DESKTOP_WINDOW_HEADER_TAP_TO_REFOCUS);
                mDesktopTasksController.moveTaskToFront(taskInfo);
            }
        } else {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION_NOISY,
                    "(taskId=%d) moveTaskToFront already had global focus, skipping "
                            + "display=%d globallyFocusedTaskId=%d globallyFocusedDisplayId=%d",
                    taskId,
                    taskInfo.displayId,
                    mFocusTransitionObserver.getGloballyFocusedTaskId(),
                    mFocusTransitionObserver.getGloballyFocusedDisplayId());
        }
    }

    @Override
    public void onStateChanged(int displayId, boolean isDesktopFirstEnabled) {
        forAllWindowDecorations(decoration -> {
            if (decoration.getDisplay() != null
                    && decoration.getDisplay().getDisplayId() == displayId) {
                decoration.relayout(decoration.getTaskInfo(), decoration.getHasGlobalFocus(),
                        decoration.getExclusionRegion());
            }
        });
    }

    /** Listener for caption touch events. */
    public interface CaptionTouchStatusListener {
        /** Called when the caption is pressed. */
        void onCaptionPressed();
        /** Called when the caption is released. */
        void onCaptionReleased();
    }

    /** Handler of motion events on the app handle. */
    public interface AppHandleMotionEventHandler {
        /**
         * Handles motion events coming from the decor's app handle.
         *
         * @param ev the event to handle
         * @param relevantDecor the window decoration from which the event originates
         * @param interruptDragCallback a callback to invoke when the drag is interrupted
         **/
        void onMotionEvent(MotionEvent ev, WindowDecorationWrapper relevantDecor,
                Runnable interruptDragCallback);
    }


    // InputEventReceiver to listen for touch input outside of caption bounds
    class EventReceiver extends InputEventReceiver {
        private InputMonitor mInputMonitor;
        private int mTasksOnDisplay;

        EventReceiver(InputMonitor inputMonitor, InputChannel channel, Looper looper) {
            super(channel, looper);
            mInputMonitor = inputMonitor;
            mTasksOnDisplay = 1;
        }

        @Override
        public void onInputEvent(InputEvent event) {
            boolean handled = false;
            if (event instanceof MotionEvent) {
                handled = true;
                DesktopModeWindowDecorViewModel.this
                        .handleReceivedMotionEvent((MotionEvent) event, getToken());
            }
            finishInputEvent(event, handled);
        }

        @Override
        public void dispose() {
            if (mInputMonitor != null) {
                mInputMonitor.dispose();
                mInputMonitor = null;
            }
            super.dispose();
        }

        @Override
        public String toString() {
            return "EventReceiver"
                    + "{"
                    + "tasksOnDisplay="
                    + mTasksOnDisplay
                    + "}";
        }

        private void incrementTaskNumber() {
            mTasksOnDisplay++;
        }

        private void decrementTaskNumber() {
            mTasksOnDisplay--;
        }

        private int getTasksOnDisplay() {
            return mTasksOnDisplay;
        }
    }

    /**
     * Check if an EventReceiver exists on a particular display.
     * If it does, increment its task count. Otherwise, create one for that display.
     *
     * @param displayId the display to check against
     */
    private void incrementEventReceiverTasks(int displayId) {
        if (mEventReceiversByDisplay.contains(displayId)) {
            final EventReceiver eventReceiver = mEventReceiversByDisplay.get(displayId);
            eventReceiver.incrementTaskNumber();
        } else {
            createInputChannel(displayId);
        }
    }

    // If all tasks on this display are gone, we don't need to monitor its input.
    private void removeTaskFromEventReceiver(int displayId) {
        if (!mEventReceiversByDisplay.contains(displayId)) return;
        final EventReceiver eventReceiver = mEventReceiversByDisplay.get(displayId);
        if (eventReceiver == null) return;
        eventReceiver.decrementTaskNumber();
        if (eventReceiver.getTasksOnDisplay() == 0) {
            disposeInputChannel(displayId);
        }
    }

    /**
     * Handle MotionEvents relevant to focused task's caption that don't directly touch it
     *
     * @param ev the {@link MotionEvent} received by {@link EventReceiver}
     */
    private void handleReceivedMotionEvent(MotionEvent ev, IBinder inputChannelToken) {
        final WindowDecorationWrapper relevantDecor = getRelevantWindowDecor(ev);
        if (mShellDesktopState.canEnterDesktopMode()) {
            if (!mInImmersiveMode && (relevantDecor == null
                    || relevantDecor.getTaskInfo().getWindowingMode() != WINDOWING_MODE_FREEFORM
                    || mTransitionDragActive)) {
                handleCaptionThroughStatusBar(ev, relevantDecor,
                        /* interruptDragCallback= */ () -> {});
            }
        }
        handleEventOutsideCaption(ev, relevantDecor);
        // Prevent status bar from reacting to a caption drag.
        if (mShellDesktopState.canEnterDesktopMode()) {
            if (mTransitionDragActive) {
                final InputManager inputManager = mContext.getSystemService(InputManager.class);
                inputManager.pilferPointers(inputChannelToken);
            }
        }
    }

    /**
     * If an UP/CANCEL action is received outside of the caption bounds, close the handle and
     * maximize the menu.
     *
     * @param relevantDecor the window decoration of the focused task's caption. This method only
     *                      handles motion events outside this caption's bounds.
     */
    private void handleEventOutsideCaption(MotionEvent ev, WindowDecorationWrapper relevantDecor) {
        // Returns if event occurs within caption
        if (relevantDecor == null || relevantDecor.checkTouchEventInCaption(ev)) {
            return;
        }
        relevantDecor.updateHoverAndPressStatus(ev);
    }

    /**
     * Perform caption actions if not able to through normal means.
     * Turn on desktop mode if handle is dragged below status bar.
     */
    private void handleCaptionThroughStatusBar(MotionEvent ev,
            WindowDecorationWrapper relevantDecor, Runnable interruptDragCallback) {
        if (relevantDecor == null) {
            if (ev.getActionMasked() == ACTION_UP) {
                mMoveToDesktopAnimator = null;
                mTransitionDragActive = false;
            }
            return;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_EXIT:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_ENTER: {
                relevantDecor.updateHoverAndPressStatus(ev);
                break;
            }
            case MotionEvent.ACTION_DOWN: {
                // Begin drag through status bar if applicable.
                relevantDecor.checkTouchEvent(ev);
                relevantDecor.updateHoverAndPressStatus(ev);
                mDragToDesktopAnimationStartBounds.set(
                        relevantDecor.getTaskInfo().configuration.windowConfiguration.getBounds());
                boolean dragFromStatusBarAllowed = false;
                final int windowingMode = relevantDecor.getTaskInfo().getWindowingMode();
                if (mShellDesktopState.canEnterDesktopMode()
                        || BubbleFlagHelper.enableBubbleToFullscreen()) {
                    // In proto2 any full screen or multi-window task can be dragged to
                    // freeform.
                    dragFromStatusBarAllowed = windowingMode == WINDOWING_MODE_FULLSCREEN
                            || windowingMode == WINDOWING_MODE_MULTI_WINDOW;
                }
                final boolean shouldStartTransitionDrag =
                        relevantDecor.checkTouchEventInFocusedCaptionHandle(ev)
                                || DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue();
                if (dragFromStatusBarAllowed && shouldStartTransitionDrag) {
                    mTransitionDragActive = true;
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                if (mTransitionDragActive) {
                    final DesktopModeVisualIndicator.DragStartState dragStartState =
                            DesktopModeVisualIndicator.DragStartState
                                    .getDragStartState(relevantDecor.getTaskInfo());
                    if (dragStartState == null) return;
                    mDesktopTasksController.updateVisualIndicator(relevantDecor.getTaskInfo(),
                            relevantDecor.getTaskSurface(), ev.getDisplayId(), ev.getRawX(),
                            ev.getRawY(), dragStartState);
                    mTransitionDragActive = false;
                    if (mMoveToDesktopAnimator != null) {
                        // Though this isn't a hover event, we need to update handle's hover state
                        // as it likely will change.
                        relevantDecor.updateHoverAndPressStatus(ev);
                        if (ev.getActionMasked() == ACTION_CANCEL) {
                            mDesktopTasksController.onDragPositioningCancelThroughStatusBar(
                                    relevantDecor.getTaskInfo());
                        } else {
                            endDragToDesktop(ev, relevantDecor);
                        }
                        mMoveToDesktopAnimator = null;
                        return;
                    } else {
                        // In cases where we create an indicator but do not start the
                        // move-to-desktop animation, we need to dismiss it.
                        mDesktopTasksController.releaseVisualIndicator();
                    }
                }
                relevantDecor.checkTouchEvent(ev);
                break;
            }
            case ACTION_MOVE: {
                if (relevantDecor == null) {
                    return;
                }
                if (mTransitionDragActive) {
                    // Do not create an indicator at all if we're not past transition height.
                    DisplayLayout layout = mDisplayController
                            .getDisplayLayout(relevantDecor.getTaskInfo().displayId);
                    // It's possible task is not at the top of the screen (e.g. bottom of vertical
                    // Splitscreen)
                    final int taskTop = relevantDecor.getTaskInfo().configuration
                            .windowConfiguration.getBounds().top;
                    if (ev.getRawY() < 2 * layout.stableInsets().top + taskTop
                            && mMoveToDesktopAnimator == null) {
                        return;
                    }
                    final DesktopModeVisualIndicator.DragStartState dragStartState =
                            DesktopModeVisualIndicator.DragStartState
                                    .getDragStartState(relevantDecor.getTaskInfo());
                    if (dragStartState == null) return;
                    mDesktopTasksController.updateVisualIndicator(
                            relevantDecor.getTaskInfo(), relevantDecor.getTaskSurface(),
                            ev.getDisplayId(), ev.getRawX(), ev.getRawY(),
                            dragStartState);
                    if (mMoveToDesktopAnimator == null) {
                        Context displayContext = mDisplayController.getDisplayContext(
                                ev.getDisplayId());
                        Context animatorContext =
                                displayContext != null ? displayContext : mContext;
                        mMoveToDesktopAnimator = new MoveToDesktopAnimator(
                                animatorContext, mDragToDesktopAnimationStartBounds, relevantDecor);
                        mDesktopTasksController.startDragToDesktop(relevantDecor.getTaskInfo(),
                                mMoveToDesktopAnimator, relevantDecor.getTaskSurface(),
                                /* dragInterruptedCallback= */ () -> {
                                    // Don't call into DesktopTasksController to cancel the
                                    // transition here - the transition handler already handles
                                    // that (including removing the visual indicator).
                                    mTransitionDragActive = false;
                                    mMoveToDesktopAnimator = null;
                                    relevantDecor.handleDragInterrupted();
                                    interruptDragCallback.run();
                                });
                    }
                    if (mMoveToDesktopAnimator != null) {
                        mMoveToDesktopAnimator.updatePosition(ev);
                    }
                }
                break;
            }
        }
    }

    private void endDragToDesktop(MotionEvent ev, WindowDecorationWrapper relevantDecor) {
        DesktopModeVisualIndicator.IndicatorType resultType =
                mDesktopTasksController.onDragPositioningEndThroughStatusBar(
                        new PointF(ev.getRawX(), ev.getRawY()),
                        relevantDecor.getTaskInfo(),
                        relevantDecor.getTaskSurface());
        // If we are entering split select, handle will no longer be visible and
        // should not be receiving any input.
        if (resultType == TO_SPLIT_LEFT_INDICATOR
                || resultType == TO_SPLIT_RIGHT_INDICATOR) {
            relevantDecor.disposeStatusBarInputLayer();
            // We should also dispose the other split task's input layer if
            // applicable.
            final int splitPosition = mSplitScreenController
                    .getSplitPosition(relevantDecor.getTaskInfo().taskId);
            if (splitPosition != SPLIT_POSITION_UNDEFINED) {
                final int oppositePosition =
                        splitPosition == SPLIT_POSITION_TOP_OR_LEFT
                                ? SPLIT_POSITION_BOTTOM_OR_RIGHT
                                : SPLIT_POSITION_TOP_OR_LEFT;
                final RunningTaskInfo oppositeTaskInfo =
                        mSplitScreenController.getTaskInfo(oppositePosition);
                if (oppositeTaskInfo != null) {
                    mWindowDecorByTaskId.get(oppositeTaskInfo.taskId)
                            .disposeStatusBarInputLayer();
                }
            }
        }
    }

    @Nullable
    private WindowDecorationWrapper getRelevantWindowDecor(MotionEvent ev) {
        // If we are mid-transition, dragged task's decor is always relevant.
        final int draggedTaskId = mDesktopTasksController.getDraggingTaskId();
        if (draggedTaskId != INVALID_TASK_ID) {
            return mWindowDecorByTaskId.get(draggedTaskId);
        }
        final WindowDecorationWrapper focusedDecor = getFocusedDecor();
        if (focusedDecor == null) {
            return null;
        }
        final boolean splitScreenVisible = mSplitScreenController != null
                && mSplitScreenController.isSplitScreenVisible();
        // It's possible that split tasks are visible but neither is focused, such as when there's
        // a fullscreen translucent window on top of them. In that case, the relevant decor should
        // just be that translucent focused window.
        final boolean focusedTaskInSplit = mSplitScreenController != null
                && mSplitScreenController.isTaskInSplitScreen(focusedDecor.getTaskInfo().taskId);
        if (splitScreenVisible && focusedTaskInSplit) {
            // We can't look at focused task here as only one task will have focus.
            WindowDecorationWrapper splitTaskDecor = getSplitScreenDecor(ev);
            return splitTaskDecor == null ? getFocusedDecor() : splitTaskDecor;
        } else {
            return getFocusedDecor();
        }
    }

    @Nullable
    private WindowDecorationWrapper getSplitScreenDecor(MotionEvent ev) {
        ActivityManager.RunningTaskInfo topOrLeftTask =
                mSplitScreenController.getTaskInfo(SPLIT_POSITION_TOP_OR_LEFT);
        ActivityManager.RunningTaskInfo bottomOrRightTask =
                mSplitScreenController.getTaskInfo(SPLIT_POSITION_BOTTOM_OR_RIGHT);
        if (topOrLeftTask != null && topOrLeftTask.getConfiguration()
                .windowConfiguration.getBounds().contains((int) ev.getX(), (int) ev.getY())) {
            return mWindowDecorByTaskId.get(topOrLeftTask.taskId);
        } else if (bottomOrRightTask != null && bottomOrRightTask.getConfiguration()
                .windowConfiguration.getBounds().contains((int) ev.getX(), (int) ev.getY())) {
            Rect bottomOrRightBounds = bottomOrRightTask.getConfiguration().windowConfiguration
                    .getBounds();
            ev.offsetLocation(-bottomOrRightBounds.left, -bottomOrRightBounds.top);
            return mWindowDecorByTaskId.get(bottomOrRightTask.taskId);
        } else {
            return null;
        }

    }

    @Nullable
    private WindowDecorationWrapper getFocusedDecor() {
        final int size = mWindowDecorByTaskId.size();
        WindowDecorationWrapper focusedDecor = null;
        // TODO(b/323251951): We need to iterate this in reverse to avoid potentially getting
        //  a decor for a closed task. This is a short term fix while the core issue is addressed,
        //  which involves refactoring the window decor lifecycle to be visibility based.
        for (int i = size - 1; i >= 0; i--) {
            final WindowDecorationWrapper decor = mWindowDecorByTaskId.valueAt(i);
            if (decor != null && decor.isFocused()) {
                focusedDecor = decor;
                break;
            }
        }
        return focusedDecor;
    }

    private int getStatusBarHeight(int displayId) {
        return mDisplayController.getDisplayLayout(displayId).stableInsets().top;
    }

    private void createInputChannel(int displayId) {
        final InputManager inputManager = mContext.getSystemService(InputManager.class);
        final InputMonitor inputMonitor =
                mInputMonitorFactory.create(inputManager, displayId);
        final EventReceiver eventReceiver = new EventReceiver(inputMonitor,
                inputMonitor.getInputChannel(), Looper.myLooper());
        mEventReceiversByDisplay.put(displayId, eventReceiver);
    }

    private void disposeInputChannel(int displayId) {
        final EventReceiver eventReceiver = mEventReceiversByDisplay.removeReturnOld(displayId);
        if (eventReceiver != null) {
            eventReceiver.dispose();
        }
    }

    private boolean shouldCreateWindowDecor(RunningTaskInfo taskInfo) {
        if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue()
                && DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()) {
            // TODO b/515173357 - Enable window decoration on bubbles
            return !isBubblesTask(taskInfo);
        }
        return mCaptionVisibilityHelper.shouldCreateCaption(taskInfo,
                /* isKeyguardVisAndOccluded */ false);
    }

    private boolean isBubblesTask(ActivityManager.RunningTaskInfo taskInfo) {
        if (mBubbleController.isEmpty()) {
            return false;
        }
        // The app bubbles that are organized by the bubble root task are not alwaysOnTop, and
        // the other bubble tasks (e.g. chat bubbles) reset alwaysOnTop when reordering its task
        // to the bottom to hide its task view. So, we need to explicitly check here to prevent
        // showing app handles for bubbles.
        final BubbleController controller = mBubbleController.get();
        return controller.hasStableBubbleForTask(taskInfo.taskId)
                || controller.getBubbleHelper().isAppBubbleTask(taskInfo);
    }

    private void createWindowDecoration(
            ActivityManager.RunningTaskInfo taskInfo,
            SurfaceControl taskSurface,
            SurfaceControl.Transaction startT,
            SurfaceControl.Transaction finishT) {
        final WindowDecorationWrapper oldDecoration = mWindowDecorByTaskId.get(taskInfo.taskId);
        if (oldDecoration != null) {
            // close the old decoration if it exists to avoid two window decorations being added
            oldDecoration.close();
        }
        final WindowDecorationWrapper windowDecoration;
        final Context context;
        if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue()
                && DesktopExperienceFlags.ENABLE_ADD_WINDOW_DECORATION_TO_ALL_TASKS.isTrue()) {
            // Display context should be pulled and used inside WindowDecoration class instead of
            // passing in the system context here.
            context = null;
        } else if (DesktopExperienceFlags.ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue()) {
            context = getDisplayContext(taskInfo);
        } else {
            context = mContext;
        }
        if (DesktopExperienceFlags.ENABLE_WINDOW_DECORATION_REFACTOR.isTrue()) {
            final DefaultWindowDecoration defaultWindowDecoration = new DefaultWindowDecoration(
                    taskInfo,
                    taskSurface,
                    context,
                    mContext.createContextAsUser(UserHandle.of(taskInfo.userId),
                            0 /* flags */),
                    mDisplayController,
                    mTaskResourceLoader,
                    mSplitScreenController,
                    mDesktopUserRepositories,
                    mTaskOrganizer,
                    mMainHandler,
                    mMainExecutor,
                    mMainDispatcher,
                    mMainScope,
                    mMainImmediateScope,
                    mBgExecutor,
                    mBgScope,
                    mTransitions,
                    mMainChoreographer,
                    mSyncQueue,
                    mRootTaskDisplayAreaOrganizer,
                    mWindowDecorViewHostSupplier,
                    mMultiInstanceHelper,
                    mWindowDecorCaptionRepository,
                    mDesktopModeUiEventLogger,
                    mDesktopModeCompatPolicy,
                    mShellDesktopState,
                    mDesktopConfig,
                    mWindowDecorationActions,
                    mAppToWebRepository,
                    mCaptionVisibilityHelper,
                    mFocusTransitionObserver,
                    mRecentsTransitionStateTracker,
                    (displayId) -> getStatusBarHoverPosition(displayId),
                    this::shouldLatchCurrentFocusState,
                    mLockTaskChangeListener,
                    mPinnedLayerController,
                    mDesktopTasksController,
                    mDecorThemeUtilFactory,
                    mBubbleFeatureConfig);
            windowDecoration =
                    mWindowDecoratioWrapperFactory.fromDefaultDecoration(
                            defaultWindowDecoration);
        } else {
            final DesktopModeWindowDecoration desktopModeWindowDecoration =
                    new DesktopModeWindowDecoration(
                            context,
                            mUserProfileContexts.getOrCreate(taskInfo.userId),
                            mDisplayController,
                            mTaskResourceLoader,
                            mSplitScreenController,
                            mDesktopUserRepositories,
                            mTaskOrganizer,
                            taskInfo,
                            taskSurface,
                            mMainHandler,
                            mMainExecutor,
                            mMainDispatcher,
                            mMainScope,
                            mBgExecutor,
                            mTransitions,
                            mMainChoreographer,
                            mSyncQueue,
                            mAppHeaderViewHolderFactory,
                            mAppHandleViewHolderFactory,
                            mRootTaskDisplayAreaOrganizer,
                            mGenericLinksParser,
                            mAssistContentRequester,
                            mWindowDecorViewHostSupplier,
                            mMultiInstanceHelper,
                            mWindowDecorCaptionRepository,
                            mDesktopModeEventLogger,
                            mDesktopModeUiEventLogger,
                            mDesktopModeCompatPolicy,
                            mShellDesktopState,
                            mDesktopConfig,
                            mWindowDecorationActions,
                            mLockTaskChangeListener,
                            mFocusTransitionObserver,
                            mPinnedLayerController,
                            mDesktopTasksController,
                            mDecorThemeUtilFactory,
                            mBubbleFeatureConfig);
            windowDecoration = mWindowDecoratioWrapperFactory
                    .fromDesktopDecoration(desktopModeWindowDecoration);
        }
        mWindowDecorByTaskId.put(taskInfo.taskId, windowDecoration);

        final TaskPositioner taskPositioner = mTaskPositionerFactory.create(
                mTaskOrganizer,
                windowDecoration,
                mDisplayController,
                mTransitions,
                mInteractionJankMonitor,
                mTransactionFactory,
                mMainHandler,
                mMultiDisplayDragMoveIndicatorController,
                mShellDesktopState,
                mDesktopConfig,
                mDesktopTasksController,
                mDesktopUserRepositories,
                mFluidTaskResizer,
                mVeiledTaskResizer,
                mMultiDisplayTaskMover);
        windowDecoration.setTaskDragResizer(taskPositioner);

        final DesktopModeTouchEventListener touchEventListener =
                new DesktopModeTouchEventListener(mContext, taskInfo, taskPositioner,
                        mWindowDecorationFinder, mDesktopTasksController, mTaskOperations,
                        mDesktopModeUiEventLogger, mWindowDecorationActions,
                        mDesktopUserRepositories, mGestureExclusionTracker,
                        new InputPilfererImpl(mInputManager), mInputManager,
                        mShellDesktopState, mMultiDisplayDragMoveIndicatorController,
                        mTransactionFactory, mCaptionTouchStatusListener,
                        mAppHandleMotionEventHandler, mPinnedLayerController);
        windowDecoration.setCaptionListeners(
                touchEventListener, touchEventListener, touchEventListener, touchEventListener);
        windowDecoration.setExclusionRegionListener(mExclusionRegionListener);
        windowDecoration.setDragPositioningCallback(taskPositioner);
        windowDecoration.addDragResizeListener(mDragEventListener);
        windowDecoration.relayout(taskInfo, startT, finishT,
                false /* applyStartTransactionOnDraw */, false /* shouldSetTaskPositionAndCrop */,
                mFocusTransitionObserver.hasGlobalFocus(taskInfo),
                mGestureExclusionTracker.getExclusionRegion(taskInfo.displayId),
                /* inSyncWithTransition= */ true, taskSurface);
        if (!DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
            incrementEventReceiverTasks(taskInfo.displayId);
        }
        windowDecoration.addOnTargetCornerRadiusChangedListener(
                mOnTargetCornerRadiusChangedListener);
        initializeTiling(taskInfo);
    }

    private boolean shouldLatchCurrentFocusState(RunningTaskInfo taskInfo) {
        final PerDisplayRecentsTransitionStateListener displayRecentsTransitionTracker =
                mRecentsTransitionStateTracker.forDisplay(taskInfo.displayId);
        // if real recents transition is not running, task focus state does not need to be latched
        if (displayRecentsTransitionTracker == null
                || !displayRecentsTransitionTracker.isRecentsTransitionRunning()
                || displayRecentsTransitionTracker.isSyntheticTransition()) {
            return false;
        }
        // If another task has come into focus, task focus no longer needs to be latched
        final int globallyFocusedTask = mFocusTransitionObserver.getGloballyFocusedTaskId();
        final WindowDecorationWrapper focusedDecor = mWindowDecorByTaskId.get(globallyFocusedTask);
        return globallyFocusedTask == taskInfo.taskId || focusedDecor == null;
    }

    private Context getDisplayContext(RunningTaskInfo taskInfo) {
        final Context displayContext = mDisplayController.getDisplayContext(taskInfo.displayId);
        if (displayContext != null) return displayContext;
        ProtoLog.w(WM_SHELL_WINDOW_DECORATION,
                "%s: Unable to retrieve display context from DisplayController."
                        + "Creating context from DisplayManager instead.", TAG);
        return mContext.createDisplayContext(mDisplayController.getDisplay(taskInfo.displayId));
    }

    private boolean isTaskInSplitScreen(int taskId) {
        return mSplitScreenController != null
                && mSplitScreenController.isTaskInSplitScreen(taskId);
    }

    private void dump(PrintWriter pw, String prefix) {
        final String innerPrefix = prefix + "  ";
        pw.println(prefix + "DesktopModeWindowDecorViewModel");
        pw.println(innerPrefix + "DesktopModeStatus="
                + mShellDesktopState.canEnterDesktopMode());
        pw.println(innerPrefix + "mTransitionDragActive=" + mTransitionDragActive);
        pw.println(innerPrefix + "mEventReceiversByDisplay=" + mEventReceiversByDisplay);
        pw.println(innerPrefix + "mGestureExclusionTracker="
                + mGestureExclusionTracker);
    }

    private class DesktopModeOnTaskRepositionAnimationListener
            implements OnTaskRepositionAnimationListener {
        @Override
        public void onAnimationStart(int taskId) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration != null) {
                decoration.setAnimatingTaskResizeOrReposition(true);
            }
        }

        @Override
        public void onAnimationEnd(int taskId) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration != null) {
                decoration.setAnimatingTaskResizeOrReposition(false);
            }
        }
    }

    private class DesktopModeOnTaskResizeAnimationListener
            implements OnTaskResizeAnimationListener {

        @Override
        public @Nullable SurfaceControlPropertyValuesHolder onAnimationCreate(
                int taskId, Rect startBounds, Rect endBounds) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration == null) {
                return null;
            }
            return decoration.createPropertyValuesHolderForAnimation();
        }

        /**
         * Notifies that the task resize animation is starting.
         */
        @Override
        public void onAnimationStart(TransitionInfo.Change change, Transaction t, Rect bounds) {
            final ActivityManager.RunningTaskInfo taskInfo = change.getTaskInfo();
            if (taskInfo == null) return;
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskInfo.taskId);
            if (decoration == null) return;
            final boolean isVeilLess = DesktopModeUtils.isVeilLessResizeAnimationEnabled(
                    change.getTaskInfo(), mDesktopConfig);
            final boolean sizeChanged =
                    change.getStartAbsBounds().width() != change.getEndAbsBounds().width()
                    || change.getStartAbsBounds().height() != change.getEndAbsBounds().height();
            // Show the solid resize veil if:
            // 1. The app is not veil-less enabled (we keep the existing solid veil).
            // 2. The size actually changed during the transition, but we don't have a snapshot to
            //    perform a veil-less animation.
            // If the size is unchanged (e.g. repositioning a snapped window to the opposite side),
            // we bypass the veil for veil-less enabled apps and do a live-leash slide animation.
            if (!isVeilLess || (sizeChanged && change.getSnapshot() == null)) {
                decoration.showResizeVeil(t, bounds);
            }
            decoration.setAnimatingTaskResizeOrReposition(true);
        }

        /**
         * Notifies that the task bounds changed during the resize animation.
         */
        @Override
        public void onBoundsChange(int taskId, Transaction t, Rect bounds) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration == null) return;
            // Safe to call even if the veil is not showing, as it will no-op.
            decoration.updateResizeVeil(t, bounds);
        }

        @Override
        public void onAnimationEnd(int taskId) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration == null) return;
            // Trigger the deferred relayout now that the transition is finished and the task
            // is at its final bounds.
            if (Flags.deferWindowDecorRelayoutDuringToggleResize()) {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                        "deferWindowDecorRelayoutDuringToggleResize: Triggering deferred relayout"
                                + " for taskId=%d", taskId);
                decoration.relayout(
                        decoration.getTaskInfo(),
                        decoration.getHasGlobalFocus(),
                        decoration.getExclusionRegion());
            }
            // Safe to call even if the veil is not showing, as it will no-op.
            decoration.hideResizeVeil();
            decoration.setAnimatingTaskResizeOrReposition(false);
            decoration.requestFocusMaximizeButton();
        }

        @Override
        public void onTransitionConsumed(int taskId) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration == null) return;
            decoration.setAnimatingTaskResizeOrReposition(false);
            // Trigger the deferred relayout now that the transition is finished.
            if (Flags.deferWindowDecorRelayoutDuringToggleResize()) {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE,
                        "deferWindowDecorRelayoutDuringToggleResize: Triggering deferred relayout"
                                + " for taskId=%d due to transition consumed", taskId);
                decoration.relayout(
                        decoration.getTaskInfo(),
                        decoration.getHasGlobalFocus(),
                        decoration.getExclusionRegion());
            }
        }
    }

    private class TaskLayerPropertyHandoverTargetByIdImpl implements
            TaskLayerPropertyHandoverTargetById {
        private final List<OnTaskCornerRadiusChangeListener> mOnTargetCornerRadiusChangedListeners =
                new ArrayList<>();

        @Override
        public @Nullable TaskLayerPropertyHandoverTarget getTarget(int taskId) {
            final WindowDecorationWrapper decoration = mWindowDecorByTaskId.get(taskId);
            if (decoration == null) return null;
            return decoration.getTaskLayerPropertyHandoverTarget();
        }

        @Override
        public void addOnTaskCornerRadiusChangeListener(OnTaskCornerRadiusChangeListener listener) {
            if (mOnTargetCornerRadiusChangedListeners.contains(listener)) {
                return;
            }
            mOnTargetCornerRadiusChangedListeners.add(listener);
        }

        @Override
        public void removeOnTaskCornerRadiusChangeListener(
                OnTaskCornerRadiusChangeListener listener) {
            mOnTargetCornerRadiusChangedListeners.remove(listener);
        }

        private void notifyOnTargetCornerRadiusChanged(int taskId) {
            for (OnTaskCornerRadiusChangeListener listener
                    : mOnTargetCornerRadiusChangedListeners) {
                listener.onTaskCornerRadiusChanged(taskId);
            }
        }
    }

    /**
     * Gets the number of instances of a task running, not including the specified task itself.
     */
    private int checkNumberOfOtherInstances(@NonNull RunningTaskInfo info) {
        // TODO(b/336289597): Rather than returning number of instances, return a list of valid
        //  instances, then refer to the list's size and reuse the list for Manage Windows menu.
        // TODO(b/389184897): Move the following into a helper method of
        //  RecentsTasksController, similar to #findTaskInBackground.
        final String packageName = ComponentUtils.getPackageName(info);
        return mActivityTaskManager.getRecentTasks(
                Integer.MAX_VALUE,
                ActivityManager.RECENT_WITH_EXCLUDED,
                info.userId
        ).stream().filter(
                recentTaskInfo -> {
                    if (recentTaskInfo.taskId == info.taskId) {
                        return false;
                    }
                    final String recentTaskPackageName =
                            ComponentUtils.getPackageName(recentTaskInfo);
                    return packageName != null
                            && packageName.equals(recentTaskPackageName);
                }
        ).toList().size();
    }

    static class InputMonitorFactory {
        InputMonitor create(InputManager inputManager, int displayId) {
            return inputManager.monitorGestureInput("caption-touch", displayId);
        }
    }

    private class ExclusionRegionListenerImpl implements ExclusionRegionListener {

        @Override
        public void onExclusionRegionChanged(int taskId, Region region) {
            mDesktopTasksController.onExclusionRegionChanged(taskId, region);
        }

        @Override
        public void onExclusionRegionDismissed(int taskId) {
            mDesktopTasksController.removeExclusionRegionForTask(taskId);
        }
    }

    private class DesktopModeDragEventListener implements
            DragPositioningCallbackUtility.DragEventListener {

        @Override
        public void onDragMove(int taskId) {
            // Do nothing.
        }

        @Override
        public void onDragResizeStarted(int taskId,
                @NonNull ResizeTrigger resizeTrigger,
                @NonNull InputMethod inputMethod,
                @NonNull Rect startTaskBounds) {
            final WindowDecorationWrapper winDecor = mWindowDecorByTaskId.get(taskId);
            final RunningTaskInfo currTaskInfo = winDecor.getTaskInfo();
            final DesktopRepository desktopRepository =
                    mDesktopUserRepositories.getProfile(currTaskInfo.userId);
            final Integer deskId = desktopRepository.getDeskIdForTask(taskId);
            mDesktopModeEventLogger.logTaskResizingStarted(resizeTrigger, inputMethod,
                    currTaskInfo, startTaskBounds.width(),
                    startTaskBounds.height(), mDisplayController, deskId);
        }

        @Override
        public void onDragResizeEnded(int taskId,
                @NonNull ResizeTrigger resizeTrigger,
                @NonNull InputMethod inputMethod,
                @NonNull Rect endTaskBounds) {
            final WindowDecorationWrapper winDecor = mWindowDecorByTaskId.get(taskId);
            final RunningTaskInfo currTaskInfo = winDecor.getTaskInfo();
            final DesktopRepository desktopRepository =
                    mDesktopUserRepositories.getProfile(currTaskInfo.userId);
            final Integer deskId = desktopRepository.getDeskIdForTask(taskId);
            mDesktopModeEventLogger.logTaskResizingEnded(resizeTrigger, inputMethod,
                    winDecor.getTaskInfo(), endTaskBounds.width(),
                    endTaskBounds.height(), mDisplayController, deskId);
        }
    }

    class DesktopModeKeyguardChangeListener implements KeyguardChangeListener {
        @Override
        public void onKeyguardVisibilityChanged(boolean visible, boolean occluded,
                boolean animatingDismiss) {
            forAllWindowDecorations(decor -> {
                if (visible) {
                    decor.cancelDrag();
                }
                decor.onKeyguardStateChanged(visible, occluded);
            }, /* reverseOrder= */ true);
        }
    }

    @VisibleForTesting
    class DesktopModeOnInsetsChangedListener implements
            DisplayInsetsController.OnInsetsChangedListener {
        @Override
        public void insetsChanged(int displayId, @NonNull InsetsState insetsState) {
            final int size = mWindowDecorByTaskId.size();
            for (int i = size - 1; i >= 0; i--) {
                final WindowDecorationWrapper decor = mWindowDecorByTaskId.valueAt(i);
                if (decor == null) {
                    continue;
                }
                if (decor.getTaskInfo().displayId == displayId) {
                    decor.onInsetsStateChanged(insetsState);
                }
                if (!DesktopModeFlags.ENABLE_HANDLE_INPUT_FIX.isTrue()) {
                    // If status bar inset is visible, top task is not in immersive mode.
                    // This value is only needed when the App Handle input is being handled
                    // through the global input monitor (hence the flag check) to ignore gestures
                    // when the app is in immersive mode. When disabled, the view itself handles
                    // input, and since it's removed when in immersive there's no need to track
                    // this here.
                    mInImmersiveMode = !InsetsStateKt.isVisible(insetsState, statusBars());
                }
            }
        }

        @Override
        public void onSwipeFromTop(int displayId) {
            if (!com.android.window.flags.Flags.enableSwipeDownToShowFullscreenHeader()) {
                return;
            }
            forAllWindowDecorations(decor -> {
                if (decor.getTaskInfo().displayId == displayId) {
                    decor.onSwipeFromTop();
                }
            });
        }
    }

    @VisibleForTesting
    static class DefaultWindowDecorationActions implements WindowDecorationActions {
        private final DesktopModeWindowDecorViewModel mViewModel;
        private final DesktopTasksController mDesktopTasksController;
        private final DesktopModeUiEventLogger mDesktopModeUiEventLogger;
        private final CompatUIHandler mCompatUI;
        private final Context mContext;

        DefaultWindowDecorationActions(
                @NonNull DesktopModeWindowDecorViewModel viewModel,
                @NonNull DesktopTasksController desktopTasksController,
                @NonNull Context context,
                @NonNull DesktopModeUiEventLogger desktopModeUiEventLogger,
                @NonNull CompatUIHandler compatUI
        ) {
            mViewModel = viewModel;
            mDesktopTasksController = desktopTasksController;
            mDesktopModeUiEventLogger = desktopModeUiEventLogger;
            mCompatUI = compatUI;
            mContext = context;
        }

        @Override
        public void onMaximizeOrRestore(int taskId,
                @NotNull ToggleTaskSizeInteraction.AmbiguousSource ambiguousSource,
                @NotNull InputMethod inputMethod) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to maximize or restore task=%d",
                    taskId);
            mViewModel.onToggleSizeInteraction(taskId, ambiguousSource, inputMethod);
        }

        @Override
        public void onMinimize(@NonNull RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to minimize task=%d",
                    taskInfo.taskId);
            mDesktopTasksController.minimizeTask(taskInfo, MinimizeReason.MINIMIZE_BUTTON);
        }

        @Override
        public void onOpenPinnedSettings(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to open pinned settings for task=%d",
                    taskId);
            mViewModel.openPinnedSettings(taskId);
        }

        @Override
        public void onClose(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to close task=%d",
                    taskId);
            mViewModel.closeTask(taskId, /* forceKeepDesktop= */ false);
        }

        @Override
        public void onClose(@NonNull RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to close task=%d",
                    taskInfo.taskId);
            mViewModel.closeTask(taskInfo, /* forceKeepDesktop= */ false);
        }

        @Override
        public void onClose(@NonNull RunningTaskInfo taskInfo, boolean forceKeepDesktop) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to close task=%d with "
                            + "forceKeepDesktop=%b",
                    taskInfo.taskId,
                    forceKeepDesktop);
            mViewModel.closeTask(taskInfo, forceKeepDesktop);
        }

        @Override
        public void onCaptionViewReceivedInteraction(@NonNull RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to bring task=%d to front",
                    taskInfo.taskId);
            mViewModel.moveTaskToFront(taskInfo);
        }

        @Override
        public void onImmersiveOrRestore(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to enter or restore from "
                            + "immersive for task=%d",
                    taskInfo.taskId);
            mViewModel.onEnterOrExitImmersive(taskInfo);
        }

        @Override
        public void onLeftSnap(int taskId,
                @NonNull DesktopModeEventLogger.Companion.InputMethod inputMethod) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to snap left task=%d",
                    taskId);
            mViewModel.onSnapResize(taskId, /* isLeft= */ true, inputMethod, /* fromMenu= */ true);
        }

        @Override
        public void onRightSnap(int taskId,
                @NonNull DesktopModeEventLogger.Companion.InputMethod inputMethod) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to snap right task=%d",
                    taskId);
            mViewModel.onSnapResize(taskId, /* isLeft= */ false, inputMethod, /* fromMenu= */ true);
        }

        @Override
        public void onToFullscreen(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to enter fullscreen for task=%d",
                    taskId);
            mViewModel.moveToFullscreen(taskId);
        }

        @Override
        public void onToSplitScreen(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to enter split for task=%d",
                    taskId);
            mViewModel.moveToSplit(taskId);
        }

        @Override
        public void onToDesktop(int taskId, @NonNull DesktopModeTransitionSource transitionSource) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to enter desktop for task=%d",
                    taskId);
            mViewModel.moveToDesktop(taskId, transitionSource);
        }

        @Override
        public void onToFloat(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to enter float for task=%d",
                    taskId);
            mViewModel.moveToFloat(taskId);
        }

        @Override
        public void onOpenInBrowser(int taskId, @NonNull Intent intent) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to open in browser for task=%d "
                            + "using intent=%s",
                    taskId,
                    intent.toString());
            mViewModel.openInBrowser(taskId, intent);
        }

        @Override
        public void onSwitchToBrowser(@NonNull RunningTaskInfo taskInfo, @NonNull Intent intent) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to switch to browser for "
                            + "task=%d using intent=%s",
                    taskInfo.taskId,
                    intent.toString());
            onOpenInBrowser(taskInfo.taskId, intent);
            // Launching a browser happens asynchronously, so there can be a race between the
            // browser launch vs. the app close. We here forcefully keep the current desktop
            // even if the app is the only task visible. Otherwise, if the launch transition delays,
            // DTC#closeTask considers the native app as the last task on the desk so cleans up the
            // desktop. Because the clean-up transition is queued, it can be applied after the
            // launch transition is fully played and can close the just launched browser app
            // unexpectedly.
            onClose(taskInfo, /* forceKeepDesktop= */ true);
        }

        @Override
        public void onOpenInstance(@NonNull ActivityManager.RunningTaskInfo taskInfo,
                int requestedTaskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to open new instance for task=%d",
                    taskInfo.taskId);
            mDesktopTasksController.openInstance(taskInfo, requestedTaskId);
            mDesktopModeUiEventLogger.log(taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_MULTI_INSTANCE_MANAGE_WINDOWS_ICON_CLICK);
        }

        @Override
        public void onManageWindows(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to opening manage windows for task=%d",
                    taskId);
            mViewModel.onManageWindows(taskId);
        }

        @Override
        public void onRestart(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to show restart dialog for task=%d",
                    taskId);
            mCompatUI.sendCompatUIRequest(new CompatUIRequests.DisplayCompatShowRestartDialog(
                    taskId));
        }

        @Override
        public void onChangeAspectRatio(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to launch aspect ratio "
                            + "settings for task=%d",
                    taskInfo.taskId);
            CompatUIController.launchUserAspectRatioSettingsNoAnimation(mContext, taskInfo);
        }

        @Override
        public void onLaunchGameControls(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to launch game controls for task=%d",
                    taskInfo.taskId);
            GameControlsHelper.onLaunchGameControls(mContext, taskInfo);
        }

        @Override
        public void onNewWindow(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to launch new window for task=%d",
                    taskId);
            mViewModel.launchNewWindow(taskId);
        }

        @Override
        public void onOpenHandleMenu(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to open handle menu for task=%d",
                    taskId);
            mViewModel.openHandleMenu(taskId);
        }

        @Override
        public void onCaptionHoveredChanged(int taskId) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to update caption hover "
                            + "state for task=%d",
                    taskId);
            mViewModel.onCaptionHoveredChanged(taskId);
        }

        @Override
        public void onOpenAppInfo(@NonNull ActivityManager.RunningTaskInfo taskInfo) {
            ProtoLog.d(
                    WM_SHELL_WINDOW_DECORATION,
                    "Using DefaultWindowDecorationActions to open app settings page for task=%d",
                    taskInfo.taskId);
            mViewModel.onOpenAppInfo(taskInfo);
        }

    }

    @VisibleForTesting
    static class TaskPositionerFactory {
        TaskPositioner create(
                ShellTaskOrganizer taskOrganizer,
                WindowDecorationWrapper windowDecoration,
                DisplayController displayController,
                Transitions transitions,
                InteractionJankMonitor interactionJankMonitor,
                Supplier<SurfaceControl.Transaction> transactionFactory,
                Handler handler,
                MultiDisplayDragMoveIndicatorController multiDisplayDragMoveIndicatorController,
                DesktopState desktopState,
                DesktopConfig desktopConfig,
                DesktopTasksController desktopTasksController,
                DesktopUserRepositories desktopUserRepositories,
                FluidTaskResizer fluidTaskResizer,
                VeiledTaskResizer veiledTaskResizer,
                MultiDisplayTaskMover multiDisplayTaskMover) {
            final RunningTaskInfo taskInfo = windowDecoration.getTaskInfo();
            final String packageName = ComponentUtils.getPackageName(taskInfo);
            final UserHandle user = windowDecoration.getUser();
            final boolean isFluidResizeEnabledPerApp = packageName != null
                    && Flags.enableFluidResizingForListedApps()
                    && CompatChanges.isChangeEnabled(ENABLE_FLUID_RESIZING, packageName, user);
            final boolean veiledResizing =
                    desktopConfig.isVeiledResizeEnabled() && !isFluidResizeEnabledPerApp;
            final TaskPositioner taskPositioner =
                    (veiledResizing && !Flags.enableTaskPositionerRefactor())
                            ? new MultiDisplayVeiledResizeTaskPositioner(
                                    taskOrganizer,
                                    windowDecoration,
                                    displayController,
                                    transitions,
                                    interactionJankMonitor,
                                    handler,
                                    multiDisplayDragMoveIndicatorController,
                                    desktopState,
                                    desktopTasksController,
                                    desktopUserRepositories)
                            : new ResizeTaskPositioner(
                                    windowDecoration,
                                    displayController,
                                    multiDisplayTaskMover,
                                    veiledResizing ? veiledTaskResizer : fluidTaskResizer,
                                    transitions,
                                    handler,
                                    desktopTasksController,
                                    desktopUserRepositories,
                                    interactionJankMonitor);

            return new FixedAspectRatioTaskPositionerDecorator(windowDecoration,
                        taskPositioner);
        }
    }
}
