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

package com.android.wm.shell.desktopmode

import android.annotation.UserIdInt
import android.app.ActivityManager
import android.app.ActivityManager.RecentTaskInfo
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityOptions
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.AppOpsManager
import android.app.IActivityTaskManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.TaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.WindowingMode
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.RemoteException
import android.os.Trace
import android.os.UserHandle
import android.os.UserManager
import android.view.Display.DEFAULT_DISPLAY
import android.view.Display.INVALID_DISPLAY
import android.view.DragEvent
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.view.WindowManager
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_PIP
import android.view.WindowManager.TRANSIT_START_LOCK_TASK_MODE
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.view.WindowManager.transitTypeToString
import android.widget.Toast
import android.window.DesktopExperienceFlags
import android.window.DesktopExperienceFlags.DesktopExperienceFlag
import android.window.DesktopExperienceFlags.ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY
import android.window.DesktopExperienceFlags.ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX
import android.window.RemoteTransition
import android.window.SplashScreen.SPLASH_SCREEN_STYLE_ICON
import android.window.TaskSnapshotManager
import android.window.TransitionInfo
import android.window.TransitionInfo.Change
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_PENDING_INTENT
import androidx.annotation.BinderThread
import com.android.app.tracing.traceSection
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW_RELEASE
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DRAG_WINDOW_RELEASE
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_RELEASE
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_MOVE_FROM_SPLIT_SCREEN
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_SNAP_RESIZE
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.policy.DesktopModeCompatPolicy
import com.android.internal.protolog.ProtoLog
import com.android.internal.util.LatencyTracker
import com.android.window.flags.Flags
import com.android.window.flags.Flags.enableHomeScreenPeeking
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ExternalInterfaceBinder
import com.android.wm.shell.common.HomeIntentProvider
import com.android.wm.shell.common.LockTaskChangeListener
import com.android.wm.shell.common.MultiDisplayDragMoveBoundsCalculator
import com.android.wm.shell.common.MultiDisplayDragMoveIndicatorController
import com.android.wm.shell.common.MultiInstanceHelper
import com.android.wm.shell.common.MultiInstanceHelper.Companion.getComponent
import com.android.wm.shell.common.RemoteCallable
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SingleInstanceRemoteListener
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.common.UserProfileContexts
import com.android.wm.shell.desktopmode.DesktopMixedTransitionHandler.PendingMixedTransition
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.EnterReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ExitReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.InputMethod
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.MinimizeReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.ResizeTrigger
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.UnminimizeReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.getEnterReason
import com.android.wm.shell.desktopmode.DesktopModeEventLogger.Companion.getExitReason
import com.android.wm.shell.desktopmode.DesktopModeTransitionTypes.getEnterTransitionType
import com.android.wm.shell.desktopmode.DesktopModeUiEventLogger.DesktopUiEventEnum
import com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.DragStartState
import com.android.wm.shell.desktopmode.DesktopModeVisualIndicator.IndicatorType
import com.android.wm.shell.desktopmode.DesktopTransitionUtils.getToFrontTransitionTypeOrNone
import com.android.wm.shell.desktopmode.DragToDesktopTransitionHandler.Companion.DRAG_TO_DESKTOP_FINISH_ANIM_DURATION_MS
import com.android.wm.shell.desktopmode.DragToDesktopTransitionHandler.DragToDesktopStateListener
import com.android.wm.shell.desktopmode.ExitDesktopTaskTransitionHandler.FULLSCREEN_ANIMATION_DURATION
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.api.IDesktopMode
import com.android.wm.shell.desktopmode.api.ITaskbarIconPositionLocator
import com.android.wm.shell.desktopmode.clientfullscreenrequest.DesktopFullscreenRequestHandler
import com.android.wm.shell.desktopmode.common.ToggleTaskSizeInteraction
import com.android.wm.shell.desktopmode.common.formatted
import com.android.wm.shell.desktopmode.compatui.DesktopTaskExemptionChangeHandler
import com.android.wm.shell.desktopmode.data.DesktopDisplay
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.data.DesktopRepository.Companion.INVALID_DESK_ID
import com.android.wm.shell.desktopmode.data.DesktopRepository.DeskChangeListener
import com.android.wm.shell.desktopmode.data.DesktopRepository.VisibleTasksListener
import com.android.wm.shell.desktopmode.data.DesktopRepositoryInitializer
import com.android.wm.shell.desktopmode.data.persistence.DesktopTaskTilingState
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekController
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DeskExitAction
import com.android.wm.shell.desktopmode.multidesks.DeskExitPolicy
import com.android.wm.shell.desktopmode.multidesks.DeskSwitchTransitionHandler
import com.android.wm.shell.desktopmode.multidesks.DeskTransition
import com.android.wm.shell.desktopmode.multidesks.DesksController
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.DesksTransitionObserver
import com.android.wm.shell.desktopmode.multidesks.OnDeskRemovedListener
import com.android.wm.shell.desktopmode.multidesks.PreserveDisplayRequestHandler
import com.android.wm.shell.desktopmode.multidesks.isDeactivationAction
import com.android.wm.shell.draganddrop.DragAndDropController
import com.android.wm.shell.freeform.FreeformTaskTransitionStarter
import com.android.wm.shell.fullscreen.FullscreenHideAndRemoveTransitionHandler
import com.android.wm.shell.mixed.DragAppHandleTransition
import com.android.wm.shell.pinnedlayer.phone.PinnedLayerController
import com.android.wm.shell.pip2.phone.PipScheduler
import com.android.wm.shell.pip2.phone.PipTransitionState
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.recents.RecentsTransitionHandler
import com.android.wm.shell.recents.RecentsTransitionStateTracker
import com.android.wm.shell.shared.R as SharedR
import com.android.wm.shell.shared.TransactionPool
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.annotations.ShellDesktopThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import com.android.wm.shell.shared.bubbles.logging.EntryPoint
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.shared.desktopmode.DesktopTaskToFrontReason
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_BOTTOM_OR_RIGHT
import com.android.wm.shell.shared.split.SplitScreenConstants.SPLIT_POSITION_TOP_OR_LEFT
import com.android.wm.shell.splitscreen.SplitScreen
import com.android.wm.shell.splitscreen.SplitScreenController
import com.android.wm.shell.splitscreen.SplitScreenController.EXIT_REASON_DESKTOP_MODE
import com.android.wm.shell.sysui.OverviewVisibilityChangeListener
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.OneShotRemoteHandler
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionFinishCallback
import com.android.wm.shell.transition.Transitions.TransitionHandler
import com.android.wm.shell.windowdecor.MoveToDesktopAnimator
import com.android.wm.shell.windowdecor.OnTaskRepositionAnimationListener
import com.android.wm.shell.windowdecor.OnTaskResizeAnimationListener
import com.android.wm.shell.windowdecor.SurfaceControlPropertyValuesHolder
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTargetById
import com.android.wm.shell.windowdecor.dragresize.DragPositioningCallbackUtility
import com.android.wm.shell.windowdecor.extension.isFullscreen
import com.android.wm.shell.windowdecor.extension.isMultiWindow
import com.android.wm.shell.windowdecor.extension.requestingImmersive
import com.android.wm.shell.windowdecor.tiling.DesktopTilingWindowDecoration.Companion.getDividerBoundsForZombieSession
import com.android.wm.shell.windowdecor.tiling.OnAnimationStartListener
import com.android.wm.shell.windowdecor.tiling.TilingDisplayReconnectEventHandler
import java.io.PrintWriter
import java.util.Optional
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import kotlin.coroutines.suspendCoroutine
import kotlin.jvm.optionals.getOrNull
import kotlin.text.repeat
import kotlin.text.toFloat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * A callback to be invoked when a transition is started via |Transitions.startTransition| with the
 * transition binder token that it produces.
 *
 * Useful when multiple components are appending WCT operations to a single transition that is
 * started outside of their control, and each of them wants to track the transition lifecycle
 * independently by cross-referencing the transition token with future ready-transitions.
 */
fun interface RunOnTransitStart {
    operator fun invoke(binder: IBinder)
}

/** Handles moving tasks in and out of desktop */
class DesktopTasksController(
    private val context: Context,
    private val desktopAnimationConfiguration: DesktopModeAnimationConfig,
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler,
    private val shellController: ShellController,
    private val displayController: DisplayController,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val syncQueue: SyncTransactionQueue,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    private val dragAndDropController: DragAndDropController,
    private val transitions: Transitions,
    private val keyguardManager: KeyguardManager,
    private val returnToDragStartAnimator: ReturnToDragStartAnimator,
    private val desktopMixedTransitionHandler: DesktopMixedTransitionHandler,
    private val enterDesktopTaskTransitionHandler: EnterDesktopTaskTransitionHandler,
    private val moveTaskFromDeskToDeskTransitionHandler: MoveTaskFromDeskToDeskTransitionHandler,
    private val exitDesktopTaskTransitionHandler: ExitDesktopTaskTransitionHandler,
    private val desktopModeDragAndDropTransitionHandler: DesktopModeDragAndDropTransitionHandler,
    private val toggleResizeDesktopTaskTransitionHandler: ToggleResizeDesktopTaskTransitionHandler,
    private val dragToDesktopTransitionHandler: DragToDesktopTransitionHandler,
    private val dragAppHandleTransition: DragAppHandleTransition,
    private val desktopTransitionPlanner: DesktopTransitionPlanner,
    private val desktopImmersiveController: Optional<DesktopImmersiveController>,
    private val desktopFullscreenRequestHandler: DesktopFullscreenRequestHandler,
    private val userRepositories: DesktopUserRepositories,
    desktopRepositoryInitializer: DesktopRepositoryInitializer,
    private val recentsTransitionHandler: RecentsTransitionHandler,
    private val multiInstanceHelper: MultiInstanceHelper,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    @ShellMainThread private val mainScope: CoroutineScope,
    @ShellMainThreadImmediate private val mainScopeImmediate: CoroutineScope,
    @ShellDesktopThread private val desktopExecutor: ShellExecutor,
    private val desktopTasksLimiter: Optional<DesktopTasksLimiter>,
    private val recentTasksController: RecentTasksController?,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val handler: Handler,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val desktopModeEventLogger: DesktopModeEventLogger,
    private val desktopModeUiEventLogger: DesktopModeUiEventLogger,
    private val desktopWallpaperActivityTokenProvider: DesktopWallpaperActivityTokenProvider,
    private val bubbleController: Optional<BubbleController>,
    private val bubbleFeatureConfig: BubbleFeatureConfig,
    private val overviewToDesktopTransitionObserver: OverviewToDesktopTransitionObserver,
    private val desksOrganizer: DesksOrganizer,
    private val desksTransitionObserver: DesksTransitionObserver,
    private val userProfileContexts: UserProfileContexts,
    private val desktopModeCompatPolicy: DesktopModeCompatPolicy,
    private val windowDragTransitionHandler: WindowDragTransitionHandler,
    private val deskSwitchTransitionHandler: DeskSwitchTransitionHandler,
    private val moveToDisplayTransitionHandler: DesktopModeMoveToDisplayTransitionHandler,
    private val homeIntentProvider: HomeIntentProvider,
    private val desktopState: ShellDesktopState,
    private val desktopConfig: DesktopConfig,
    private val visualIndicatorUpdateScheduler: VisualIndicatorUpdateScheduler,
    private val taskSnapshotManager: TaskSnapshotManager,
    private val transactionPool: TransactionPool,
    private val pipTransitionState: Optional<PipTransitionState>,
    private val lockTaskChangeListener: LockTaskChangeListener,
    private val launcherApps: LauncherApps,
    private val recentsTransitionStateTracker: RecentsTransitionStateTracker,
    private val desksController: DesksController,
    private val deskExitPolicy: DeskExitPolicy,
    private val desktopTasksTransitionObserver: DesktopTasksTransitionObserver,
    private val snapController: SnapController,
    private val desktopRemoteListener: DesktopRemoteListener,
    private val desktopHomeScreenPeekController: DesktopHomeScreenPeekController,
    desktopHomeScreenPeekState: DesktopHomeScreenPeekState,
    private val desktopHomeScreenPeekTransitionHandler: DesktopHomeScreenPeekTransitionHandler,
    private val desktopScrimController: DesktopScrimController,
    private val indicatorController: MultiDisplayDragMoveIndicatorController,
    private val pinnedLayerController: Optional<PinnedLayerController>,
    private val desktopTaskExemptionChangeHandler: Optional<DesktopTaskExemptionChangeHandler> =
        Optional.empty(),
    private val activityTaskManager: IActivityTaskManager,
    private val fullscreenHideAndRemoveTransitionHandler: FullscreenHideAndRemoveTransitionHandler,
) :
    RemoteCallable<DesktopTasksController>,
    DragAndDropController.DragAndDropListener,
    UserChangeListener {

    private var visualIndicator: DesktopModeVisualIndicator? = null

    private val wallpaperTouchReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == DesktopWallpaperActivity.ACTION_WALLPAPER_TOUCH) {
                    val displayId =
                        intent.getIntExtra(
                            DesktopWallpaperActivity.WALLPAPER_TOUCH_EXTRA_DISPLAY_ID,
                            INVALID_DISPLAY,
                        )
                    val isSingleTap =
                        intent.getBooleanExtra(
                            DesktopWallpaperActivity.WALLPAPER_TOUCH_EXTRA_IS_SINGLE_TAP,
                            /* defaultValue= */ false,
                        )
                    if (displayId != INVALID_DISPLAY) {
                        onWallpaperTouch(displayId, isSingleTap)
                    }
                }
            }
        }
    private val latencyTracker: LatencyTracker
    private val mOnAnimationFinishedCallback = { releaseVisualIndicator() }
    private lateinit var mPipScheduler: PipScheduler

    private val dragToDesktopStateListener =
        object : DragToDesktopStateListener {
            override fun onCommitToDesktopAnimationStart() {
                removeVisualIndicator()
            }

            override fun onCancelToDesktopAnimationEnd() {
                removeVisualIndicator()
            }

            override fun onTransitionInterrupted() {
                removeVisualIndicator()
            }

            override fun onTransitionAborted() {
                removeVisualIndicator()
            }

            private fun removeVisualIndicator() {
                visualIndicator?.fadeOutIndicator { releaseVisualIndicator() }
            }
        }
    private val dragAppHandleEndCallback: () -> Unit = {
        visualIndicator?.fadeOutIndicator { releaseVisualIndicator() }
    }
    private val launcherAppsCallback =
        object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                val repository = userRepositories.getProfile(user.identifier)
                repository.clearRememberedBoundsRatio(packageName)
            }

            override fun onPackageAdded(packageName: String, user: UserHandle) {}

            override fun onPackageChanged(packageName: String, user: UserHandle) {}

            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {}

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {
                if (replacing) {
                    return
                }
                val repository = userRepositories.getProfile(user.identifier)
                packageNames.forEach { packageName ->
                    repository.clearRememberedBoundsRatio(packageName)
                }
            }
        }

    /** Task id of the task currently being dragged from fullscreen/split. */
    val draggingTaskId
        get() =
            if (useMixpatcher()) dragAppHandleTransition.draggingTaskId
            else dragToDesktopTransitionHandler.draggingTaskId

    private lateinit var splitScreenController: SplitScreenController
    lateinit var freeformTaskTransitionStarter: FreeformTaskTransitionStarter
    // Launch cookie used to identify a drag and drop transition to fullscreen after it has begun.
    // Used to prevent handleRequest from moving the new fullscreen task to freeform.
    private var dragAndDropFullscreenCookie: Binder? = null

    // A listener that is invoked after a desk has been remove from the system. */
    var onDeskRemovedListener: OnDeskRemovedListener? = null

    // A handler for requests to preserve a disconnected display to potentially restore later.
    var preserveDisplayRequestHandler: PreserveDisplayRequestHandler? = null

    private val deskDeactivationFromOverviewScheduler =
        DeskDeactivationFromOverviewScheduler(shellController, this, displayController)

    // The interface used to obtain the layer property handover target for a desktop task
    lateinit var taskLayerPropertyHandoverTargetById: TaskLayerPropertyHandoverTargetById
        private set

    init {
        if (desktopState.canEnterDesktopMode) {
            shellInit.addInitCallback({ onInit() }, this)
        }
        latencyTracker = LatencyTracker.getInstance(context)
        desktopRepositoryInitializer.deskRootHelper = desksController
    }

    private fun onInit() {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "onInit")
        // TODO(b/467367552): Remove when refactoring is completed.
        desksController.setBackDependency(this)
        if (Flags.enableRememberedBounds()) {
            launcherApps.registerCallback(launcherAppsCallback)
        }
        shellCommandHandler.addDumpCallback(this::dump, this)
        shellController.addUserChangeListener(this)
        context.registerReceiver(
            wallpaperTouchReceiver,
            IntentFilter(DesktopWallpaperActivity.ACTION_WALLPAPER_TOUCH),
            Context.RECEIVER_EXPORTED,
        )
        // Update the current user id again because it might be updated between init and onInit().
        updateCurrentUser(ActivityManager.getCurrentUser())
        desktopFullscreenRequestHandler.desktopTasksController = this
        if (useMixpatcher()) {
            dragAppHandleTransition.setDesktopController(this)
        } else {
            dragToDesktopTransitionHandler.dragToDesktopStateListener = dragToDesktopStateListener
        }
        dragAndDropController.addListener(this)
        desksOrganizer.addOnDesktopTaskInfoChangedListener { taskInfo ->
            onTaskInfoChanged(taskInfo)
        }
        desksOrganizer.setBackPressOnDeskListener { task ->
            minimizeTask(task, MinimizeReason.KEY_GESTURE)
        }
        desktopScrimController.onInit()
    }

    @VisibleForTesting
    fun getVisualIndicator(): DesktopModeVisualIndicator? {
        return visualIndicator
    }

    fun setOnTaskResizeAnimationListener(listener: OnTaskResizeAnimationListener) {
        val toggleResizeListener =
            if (Flags.desktopScrimAnimationDrivenMaximize()) {
                object : OnTaskResizeAnimationListener {
                    override fun onAnimationCreate(
                        taskId: Int,
                        startBounds: Rect,
                        endBounds: Rect,
                    ): SurfaceControlPropertyValuesHolder? {
                        return listener.onAnimationCreate(taskId, startBounds, endBounds)
                    }

                    override fun onAnimationStart(
                        change: TransitionInfo.Change,
                        t: SurfaceControl.Transaction,
                        bounds: Rect,
                    ) {
                        listener.onAnimationStart(change, t, bounds)
                    }

                    override fun onBoundsChange(
                        taskId: Int,
                        t: SurfaceControl.Transaction,
                        bounds: Rect,
                    ) {
                        desktopScrimController.onTaskAnimationBoundsChanged(taskId, bounds)
                        listener.onBoundsChange(taskId, t, bounds)
                    }

                    override fun onAnimationEnd(taskId: Int) {
                        desktopScrimController.onTaskAnimationFinished(taskId)
                        listener.onAnimationEnd(taskId)
                    }
                }
            } else {
                listener
            }
        toggleResizeDesktopTaskTransitionHandler.setOnTaskResizeAnimationListener(
            toggleResizeListener
        )
        enterDesktopTaskTransitionHandler.setOnTaskResizeAnimationListener(listener)
        exitDesktopTaskTransitionHandler.setOnTaskResizeAnimationListener(listener)
        if (useMixpatcher()) {
            dragAppHandleTransition.onTaskResizeAnimationListener = listener
            desktopTransitionPlanner.onTaskResizeAnimationListener = listener
        } else {
            dragToDesktopTransitionHandler.onTaskResizeAnimationListener = listener
        }
        if (!Flags.disableDesktopWindowingFullImmersive()) {
            desktopImmersiveController.ifPresent { it.onTaskResizeAnimationListener = listener }
        }
        desktopFullscreenRequestHandler.onTaskResizeAnimationListener = listener
    }

    fun setTaskLayerPropertyHandoverTargetById(
        targetLayerPropertyHandoverTargetById: TaskLayerPropertyHandoverTargetById
    ) {
        taskLayerPropertyHandoverTargetById = targetLayerPropertyHandoverTargetById
    }

    fun setOnTaskRepositionAnimationListener(listener: OnTaskRepositionAnimationListener) {
        returnToDragStartAnimator.setTaskRepositionAnimationListener(listener)
    }

    /** Setter needed to avoid cyclic dependency. */
    fun setSplitScreenController(controller: SplitScreenController) {
        splitScreenController = controller
        if (useMixpatcher()) {
            dragAppHandleTransition.setSplitScreenController(controller)
        } else {
            dragToDesktopTransitionHandler.setSplitScreenController(controller)
        }
    }

    /** Setter for PiP scheduler */
    fun setPipScheduler(pipScheduler: PipScheduler) {
        mPipScheduler = pipScheduler
    }

    /**
     * Shows all tasks, that are part of the desktop, on top of launcher. Brings the task with id
     * [taskIdToReorderToFront] to front if provided and is already on the default desk on the given
     * display.
     */
    @Deprecated("Use activateDesk() instead.", ReplaceWith("activateDesk()"))
    fun showDesktopApps(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        remoteTransition: RemoteTransition? = null,
        taskIdToReorderToFront: Int? = null,
        transitionSource: DesktopModeTransitionSource,
    ) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "showDesktopApps")
        activateDefaultDeskInDisplay(
            displayId,
            userId,
            remoteTransition,
            taskIdToReorderToFront,
            transitionSource,
        )
    }

    /** Returns whether the given display has an active desk. */
    @JvmOverloads
    @Deprecated(
        message = "",
        replaceWith = ReplaceWith("Use same method on DesksController instead."),
        level = DeprecationLevel.WARNING,
    )
    fun isAnyDeskActive(displayId: Int, userId: Int = shellController.currentUserId): Boolean =
        // TODO(b/467367552): Update client invocation to DesksController.
        desksController.isAnyDeskActive(displayId, userId)

    /** Returns the id of the active desk in [displayId]. */
    @JvmOverloads
    @Deprecated(
        message = "",
        replaceWith = ReplaceWith("Use same method on DesksController instead."),
        level = DeprecationLevel.WARNING,
    )
    fun getActiveDeskId(displayId: Int, userId: Int = shellController.currentUserId): Int? =
        // TODO(b/467367552): Update client invocation to DesksController.
        desksController.getActiveDeskId(displayId, userId)

    /**
     * Moves focused task to desktop mode for given [displayId].
     *
     * TODO(b/405381458): use focusTransitionObserver to get the focused task on a certain display
     */
    fun moveFocusedTaskToDesktop(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        transitionSource: DesktopModeTransitionSource,
    ) {
        val allFocusedTasks = getFocusedNonDesktopTasks(displayId = displayId, userId = userId)
        when (allFocusedTasks.size) {
            0 -> return
            // Full screen case
            1 -> {
                val task = allFocusedTasks.single()
                val isPinned = pinnedLayerController.getOrNull()?.isPinned(task.taskId) ?: false
                if (isPinned) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "DesktopTasksController: Task %d is pinned, not moving to desktop",
                        task.taskId,
                    )
                    return
                }
                moveFullscreenTaskToDesktop(task, transitionSource)
            }
            // Split-screen case where there are two focused tasks, then we find the child
            // task to move to desktop.
            2 -> {
                val focusedTask = getSplitFocusedTask(allFocusedTasks[0], allFocusedTasks[1])
                if (desktopModeCompatPolicy.shouldDisableDesktopEntryPoints(focusedTask)) {
                    return
                }
                moveTaskToDefaultDeskAndActivate(
                    focusedTask.taskId,
                    transitionSource = transitionSource,
                )
            }
            else ->
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "DesktopTasksController: Cannot enter desktop, expected less " +
                        "than 3 focused tasks but found %d",
                    allFocusedTasks.size,
                )
        }
    }

    /**
     * Toggles the focused task's fullscreen state. A desktop task or a split screen task is moved
     * into fullscreen mode, while a fullscreen task is moved into desktop mode.
     */
    fun toggleFocusedTaskFullscreenState(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        transitionSource: DesktopModeTransitionSource,
    ) {
        getFocusedDesktopTask(displayId = displayId, userId = userId)?.let {
            // Desktop -> Fullscreen.
            moveDesktopTaskToFullscreen(it, displayId, transitionSource)
            return
        }
        val allFocusedTasks = getFocusedNonDesktopTasks(displayId = displayId, userId = userId)
        when (allFocusedTasks.size) {
            0 -> {}
            // Fullscreen -> Desktop.
            1 -> {
                val focusedTask = allFocusedTasks.single()
                // No-op toggling to Desktop via keyboard shortcut if we are mid-dragging the same
                // task to Desktop
                if (
                    transitionSource == DesktopModeTransitionSource.KEYBOARD_SHORTCUT &&
                        focusedTask.taskId == draggingTaskId
                ) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "DesktopTasksController: Abandon keyboard shortcut attempt to toggle " +
                            "from fullscreen to Desktop because task with id=%d is mid-drag",
                        focusedTask.taskId,
                    )
                    return
                }
                if (focusedTask.windowingMode != WINDOWING_MODE_FULLSCREEN) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "DesktopTasksController: Abandon keyboard shortcut attempt to toggle " +
                            "fullscreen as the task with id=%d is not in fullscreen nor a " +
                            "Desktop task",
                        focusedTask.taskId,
                    )
                    return
                }
                moveFullscreenTaskToDesktop(focusedTask, transitionSource)
            }
            // Split screen -> Fullscreen (the active split screen app is moved into fullscreen).
            2 -> splitScreenController.goToFullscreenFromSplit()
            else ->
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "DesktopTasksController: Cannot toggle fullscreen state, expected less " +
                        "than 3 focused tasks but found %d",
                    allFocusedTasks.size,
                )
        }
    }

    /**
     * Returns all focused tasks in full screen or split screen mode in [displayId] excluding home
     * activity and desk roots.
     */
    fun getFocusedNonDesktopTasks(displayId: Int, userId: Int): List<RunningTaskInfo> {
        val repository = userRepositories.getProfile(userId)
        return shellTaskOrganizer.getRunningTasks(displayId).filter { taskInfo ->
            val focused = taskInfo.isFocused
            val isNotDesktop =
                !repository.isActiveTask(taskInfo.taskId) &&
                    !repository.getAllDeskIds().contains(taskInfo.taskId)
            val isHome = taskInfo.activityType == ACTIVITY_TYPE_HOME
            return@filter focused && isNotDesktop && !isHome
        }
    }

    private fun isInHomeWithoutActiveDesk(displayId: Int, userId: Int): Boolean {
        val repository = userRepositories.getProfile(userId)
        val activeDeskId = repository.getActiveDeskId(displayId)
        return activeDeskId == null && getFocusedNonDesktopTasks(displayId, userId).isEmpty()
    }

    /**
     * Returns a list of tasks that should be excluded from display restoration on a projected
     * display device. This ultimately ends up being focused non-desktop tasks and pipped task.
     */
    fun getExcludedFromProjectedRestoreTasks(displayId: Int, userId: Int): List<RunningTaskInfo> {
        val list = mutableListOf<RunningTaskInfo>()
        list.addAll(getFocusedNonDesktopTasks(displayId, userId))
        pipTransitionState.get().pipTaskInfo?.let { pipTaskInfo ->
            if (pipTaskInfo is RunningTaskInfo) list.add(pipTaskInfo)
        }
        return list
    }

    /** Moves a desktop task into fullscreen mode. */
    private fun moveDesktopTaskToFullscreen(
        task: RunningTaskInfo,
        displayId: Int,
        transitionSource: DesktopModeTransitionSource,
    ) {
        snapController.removeTaskIfTiled(displayId, task.taskId)
        moveToFullscreenWithAnimation(task, task.positionInParent, transitionSource)
    }

    /** Moves a fullscreen task into desktop mode. */
    private fun moveFullscreenTaskToDesktop(
        task: RunningTaskInfo,
        transitionSource: DesktopModeTransitionSource,
    ) {
        if (desktopModeCompatPolicy.shouldDisableDesktopEntryPoints(task)) return
        moveTaskToDefaultDeskAndActivate(task.taskId, transitionSource = transitionSource)
    }

    @Deprecated("Use isDisplayDesktopFirst() instead.", ReplaceWith("isDisplayDesktopFirst()"))
    private fun isDesktopFirstLegacy(displayId: Int): Boolean {
        if (DesktopExperienceFlags.ENABLE_DESKTOP_FIRST_BASED_DEFAULT_TO_DESKTOP_BUGFIX.isTrue) {
            return rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)
        }

        if (!desktopState.enterDesktopByDefaultOnFreeformDisplay) {
            return false
        }

        // Secondary displays are always desktop-first
        if (displayId != DEFAULT_DISPLAY) {
            return true
        }

        val tdaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)
        // A non-organized display (e.g., non-trusted virtual displays used in CTS) doesn't have
        // TDA.
        if (tdaInfo == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "isDesktopFirstLegacy cannot find DisplayAreaInfo for displayId=%d. This could happen" +
                    " when the display is a non-trusted virtual display.",
                displayId,
            )
            return false
        }
        val tdaWindowingMode = tdaInfo.configuration.windowConfiguration.windowingMode
        val isFreeformDisplay = tdaWindowingMode == WINDOWING_MODE_FREEFORM
        return isFreeformDisplay
    }

    /** Called when the recents transition that started while in desktop is finishing. */
    @JvmOverloads
    fun onRecentsInDesktopAnimationFinishing(
        transition: IBinder,
        finishWct: WindowContainerTransaction,
        returnToApp: Boolean,
        activeDeskIdOnRecentsStart: Int?,
        userId: Int = shellController.currentUserId,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onRecentsInDesktopAnimationFinishing returnToApp=%b activeDeskIdOnRecentsStart=%d",
            returnToApp,
            activeDeskIdOnRecentsStart,
        )

        if (returnToApp) {
            // Returning to the same desk, notify the snap event handler of recents animation
            // ending to the same desk.
            snapController.onRecentsAnimationEndedToSameDesk()
            return
        }
        val repository = userRepositories.getProfile(userId)
        if (
            activeDeskIdOnRecentsStart == null ||
                !repository.isDeskActive(activeDeskIdOnRecentsStart)
        ) {
            // No desk was active or it is already inactive.
            return
        }

        val displayId = repository.getDisplayForDesk(activeDeskIdOnRecentsStart)
        // If the display was disconnected, this Display will be null. In the event of a
        // disconnect, return here as we don't need to worry about handling desk
        // removal/deactivation.
        if (displayController.getDisplay(displayId) == null) return
        // At this point the recents transition is either finishing to home, to another non-desktop
        // task or to a different desk than the one that was active when recents started. For all
        // of those the desk that was active needs to be deactivated.
        if (shellController.isOverviewVisible(displayId)) {
            // Recents finishing doesn't necessarily mean overview was hidden or is being hidden
            // yet, such as when it switches from live->screenshot. Schedule the deactivation for
            // when overview actually hides.
            deskDeactivationFromOverviewScheduler.schedule(
                deskId = activeDeskIdOnRecentsStart,
                displayId = displayId,
                userId = userId,
            )
        } else {
            // Otherwise this is probably a quick switch or swipe-to-home, in which case it's ok to
            // exit desktop.
            val exitAction =
                deskExitPolicy.getDeskExitActionForRecentsFinish(activeDeskIdOnRecentsStart)
            val runOnTransitStart =
                performDesktopExitCleanUp(
                    wct = finishWct,
                    deskId = activeDeskIdOnRecentsStart,
                    displayId = displayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = null,
                    // No need to clean up the wallpaper / home when coming from a recents
                    // transition.
                    skipWallpaperAndHomeOrdering = true,
                    // This is a recents-finish, so taskbar animation on transit start does not
                    // apply.
                    skipUpdatingExitDesktopListener = true,
                    exitReason = ExitReason.RETURN_HOME_OR_OVERVIEW,
                )
            runOnTransitStart?.invoke(transition)
        }
    }

    /** Returns whether a new desk can be created. */
    @JvmOverloads
    @Deprecated(
        message = "",
        replaceWith = ReplaceWith("Use same method on DesksController instead."),
        level = DeprecationLevel.WARNING,
    )
    fun canCreateDesks(userId: Int = shellController.currentUserId): Boolean =
        // TODO(b/467367552): Update client invocation to DesksController.
        desksController.canCreateDesks(userId)

    /**
     * Adds a new desk to the given display for the given user and invokes [onResult] once the desk
     * is created, but necessarily activated.
     */
    @Deprecated(
        message = "",
        replaceWith = ReplaceWith("Use same method on DesksController instead."),
        level = DeprecationLevel.WARNING,
    )
    fun createDesk(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        enforceDeskLimit: Boolean = true,
        activateDesk: Boolean = false,
        enterReason: EnterReason = EnterReason.UNKNOWN_ENTER,
        onResult: ((Int) -> Unit) = {},
    ) {
        // TODO(b/467367552): Update client invocation to DesksController.
        desksController.createDesk(
            displayId,
            userId,
            enforceDeskLimit,
            activateDesk,
            enterReason,
            onResult,
        )
    }

    @Deprecated("Use createDeskSuspending() instead.", ReplaceWith("createDeskSuspending()"))
    private fun createDeskImmediate(displayId: Int, userId: Int): Int? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "createDeskImmediate displayId=%d, userId=%d",
            displayId,
            userId,
        )
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        val deskId = createDeskRootImmediate(displayId, parentUserId)
        if (deskId == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "Failed to add desk in displayId=%d for userId=%d",
                displayId,
                parentUserId,
            )
            return null
        }
        repository.addDesk(
            displayId = displayId,
            deskId = deskId,
            uniqueDisplayId = displayController.getDisplayUniqueId(displayId),
        )
        return deskId
    }

    /**
     * Creates a new desk in the given display for the given user.
     *
     * Note that the caller is expected to have verified desk creation is allowed before calling
     * this function using [DesksController.canCreateDeskInDisplay].
     */
    suspend fun createDeskSuspending(
        displayId: Int,
        userId: Int,
        enforceDeskLimit: Boolean = true,
    ): Int = suspendCoroutine { cont ->
        createDesk(displayId = displayId, userId = userId, enforceDeskLimit = enforceDeskLimit) {
            deskId ->
            cont.resumeWith(Result.success(deskId))
        }
    }

    @Deprecated(
        "Use createDeskRootSuspending() instead.",
        ReplaceWith("createDeskRootSuspending()"),
    )
    private fun createDeskRootImmediate(displayId: Int, userId: Int): Int? {
        if (displayId == INVALID_DISPLAY) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "createDeskRootImmediate attempt with invalid displayId=%d",
                displayId,
            )
            return null
        }
        if (UserManager.isHeadlessSystemUserMode() && UserHandle.USER_SYSTEM == userId) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "createDeskRootImmediate ignoring attempt for system user",
            )
            return null
        }
        return desksOrganizer.createDeskImmediate(displayId, userId)
    }

    /**
     * Returns a WindowContainerTransaction containing all the changes when a display is
     * disconnected.
     *
     * TODO: b/469817261 - Refactor all disconnect/reconnect logic into a separate controller.
     */
    fun onDisplayDisconnect(
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
        transition: IBinder,
        isDestinationDisplayDesktopFirst: Boolean,
    ): WindowContainerTransaction {
        val wct = WindowContainerTransaction()
        addOnDisplayDisconnectChanges(
                wct,
                disconnectedDisplayId,
                destinationDisplayId,
                isDestinationDisplayDesktopFirst,
            )
            .invoke(transition)
        // Ensure focus state does not get stuck disconnected display. Only update focus state after
        // wct has been correctly updated
        focusTransitionObserver.onDisplayDisconnected(disconnectedDisplayId, destinationDisplayId)
        try {
            userRepositories.current.getExpandedTasksOrdered(disconnectedDisplayId).forEach {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "addOnDisplayDisconnect: taking a snapshot of=%d before disconnect",
                    it,
                )
                taskSnapshotManager.takeTaskSnapshot(it, true)
            }
        } catch (e: RemoteException) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "addOnDisplayDisconnect: failed to take task snapshot: %s",
                e,
            )
        }

        return wct
    }

    private fun addOnDisplayDisconnectChanges(
        wct: WindowContainerTransaction,
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
        isDestinationDisplayDesktopFirst: Boolean,
    ): RunOnTransitStart {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "addOnDisplayDisconnectChanges: disconnectedDisplayId=%d, destinationDisplayId=%d",
            disconnectedDisplayId,
            destinationDisplayId,
        )
        val runOnTransitStartList = mutableListOf<RunOnTransitStart>()
        preserveDisplayRequestHandler?.requestPreserveDisplay(disconnectedDisplayId)
        // TODO: b/406320371 - Verify this works with non-system users once the underlying bug is
        //  resolved.
        // TODO: b/391652399 - Investigate why sometimes disconnect results in a black background.
        //  Additionally, investigate why wallpaper goes to front for inactive users.
        val desktopModeSupportedOnDisplay =
            desktopState.isDesktopModeSupportedOnDisplay(destinationDisplayId)
        val destDisplayLayout = displayController.getDisplayLayout(destinationDisplayId)
        if (destDisplayLayout == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "addOnDisplayDisconnectChanges: no display layout found for " +
                    "destinationDisplayId=%d",
                destinationDisplayId,
            )
        }
        snapController.onDisplayDisconnected(disconnectedDisplayId)
        removeHomeTask(wct, disconnectedDisplayId)
        userRepositories.forAllRepositories { desktopRepository ->
            val userId = desktopRepository.userId
            val deskIds = desktopRepository.getDeskIds(disconnectedDisplayId).toList()
            if (desktopModeSupportedOnDisplay) {
                handleExtendedModeDisconnect(
                    desktopRepository,
                    wct,
                    runOnTransitStartList,
                    deskIds,
                    disconnectedDisplayId,
                    destinationDisplayId,
                    destDisplayLayout,
                    userId,
                    isDestinationDisplayDesktopFirst,
                )
            } else {
                handleProjectedModeDisconnect(
                    desktopRepository,
                    wct,
                    runOnTransitStartList,
                    deskIds,
                    disconnectedDisplayId,
                    destinationDisplayId,
                    userId,
                )
            }
        }
        return RunOnTransitStart { transition ->
            for (runOnTransitStart in runOnTransitStartList) {
                runOnTransitStart(transition)
            }
        }
    }

    private fun handleExtendedModeDisconnect(
        desktopRepository: DesktopRepository,
        wct: WindowContainerTransaction,
        runOnTransitStartList: MutableList<RunOnTransitStart>,
        deskIds: List<Int>,
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
        destDisplayLayout: DisplayLayout?,
        userId: Int,
        isDestinationDisplayDesktopFirst: Boolean,
    ) {
        val disconnectedActiveDeskId = desktopRepository.getActiveDeskId(disconnectedDisplayId)
        val destinationDeskId =
            desktopRepository.getActiveDeskId(destinationDisplayId)
                ?: desktopRepository.getDefaultDeskId(destinationDisplayId)
                ?: INVALID_DESK_ID

        // The destination display's new active desk once this transition is applied.
        var newActiveDesk = desktopRepository.getActiveDeskId(destinationDisplayId)

        // Whether this disconnect creates a wct that will merge tasks into a desk.
        var hasPendingMerge = false

        // Desktop supported on display; reparent desks, focused desk on top.
        for (deskId in deskIds) {
            val deskTasks = desktopRepository.getActiveTaskIdsInDesk(deskId)
            val isDisconnectedActiveDesk = deskId == disconnectedActiveDeskId

            // Remove desk if it's empty.
            if (deskTasks.isEmpty()) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "handleExtendedModeDisconnect: removing empty desk=%d of user=%d",
                    deskId,
                    userId,
                )
                desksOrganizer.removeDesk(wct, deskId, userId)
                runOnTransitStartList.add { transition ->
                    desksTransitionObserver.addPendingTransition(
                        DeskTransition.RemoveDesk(
                            token = transition,
                            userId = userId,
                            displayId = disconnectedDisplayId,
                            deskId = deskId,
                            tasks = emptySet(),
                            onDeskRemovedListener = onDeskRemovedListener,
                            exitReason = ExitReason.DISPLAY_DISCONNECTED,
                            runOnTransitEnd = { snapController.onDeskRemoved(deskId) },
                        )
                    )
                }
                // Merge desks if this was the active desk and we have a valid destination.
            } else if (
                Flags.enableDisplayDisconnectMerge() &&
                    isDisconnectedActiveDesk &&
                    destinationDeskId != INVALID_DESK_ID
            ) {
                handleMergeDesks(
                    deskId,
                    deskTasks,
                    destinationDeskId,
                    disconnectedDisplayId,
                    destinationDisplayId,
                    destDisplayLayout,
                    userId,
                    wct,
                    desktopRepository,
                    runOnTransitStartList,
                )
                hasPendingMerge = true
            } else {
                if (
                    handleReparentDesk(
                        deskId,
                        destinationDisplayId,
                        destDisplayLayout,
                        deskTasks,
                        userId,
                        wct,
                        desktopRepository,
                        runOnTransitStartList,
                    )
                ) {
                    newActiveDesk = deskId
                }
            }
        }
        val destinationDeskActiveAndEmpty =
            newActiveDesk != null &&
                desktopRepository.getActiveTaskIdsInDesk(newActiveDesk).isEmpty()

        if (
            !isDestinationDisplayDesktopFirst && destinationDeskActiveAndEmpty && !hasPendingMerge
        ) {
            addDeskDeactivationChanges(
                    wct = wct,
                    deskId = newActiveDesk,
                    userId = userId,
                    displayId = destinationDisplayId,
                    exitReason = ExitReason.DISPLAY_DISCONNECTED,
                )
                ?.let { runOnTransitStartList.add(it) }
        }
    }

    // TODO(b/502694127): Handle cases where tasks are not running, i.e., only found by
    //  recentTasksController.
    private fun handleMergeDesks(
        deskId: Int,
        deskTasks: Set<Int>,
        destinationDeskId: Int,
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
        destDisplayLayout: DisplayLayout?,
        userId: Int,
        wct: WindowContainerTransaction,
        desktopRepository: DesktopRepository,
        runOnTransitStartList: MutableList<RunOnTransitStart>,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleMergeDesks: merging desk=%d into desk=%d for user=%d",
            deskId,
            destinationDeskId,
            userId,
        )
        val disconnectedDeskToTop =
            deskTasks.contains(focusTransitionObserver.globallyFocusedTaskId)
        val disconnectedVisibleTasks = desktopRepository.getExpandedTasksIdsInDeskOrdered(deskId)
        val disconnectedMinimizedTasks =
            desktopRepository.getMinimizedTaskIdsInDesk(deskId).toList()
        val destinationVisibleTasks =
            desktopRepository.getExpandedTasksIdsInDeskOrdered(destinationDeskId)

        val limit =
            if (desktopConfig.maxTaskLimit > 0) desktopConfig.maxTaskLimit else Int.MAX_VALUE

        // Visible tasks on the disconnected display to remain visible after merging desks.
        val visibleTasksToMove = mutableListOf<Int>()
        // Tasks from the disconnected display that should be minimized after merging desks.
        // This is primarily minimized tasks from the disconnected display, but can also include
        // visible tasks that exceed the task limit, depending on which desk is focused.
        val minimizedTasksToMove = mutableListOf<Int>()

        minimizedTasksToMove.addAll(disconnectedMinimizedTasks)

        if (disconnectedDeskToTop) {
            // If disconnected display's desk was focused, its tasks will be on top.
            // Then the other desks, up to the task limit. Beyond that will be minimized.
            val combined = disconnectedVisibleTasks + destinationVisibleTasks
            val tasksToKeepVisibleInOrder = combined.take(limit).toSet()
            val tasksToMinimizeInOrder = combined.drop(limit).toSet()

            visibleTasksToMove.addAll(tasksToKeepVisibleInOrder.take(limit))
            minimizedTasksToMove.addAll(
                disconnectedVisibleTasks.filter { tasksToMinimizeInOrder.contains(it) }
            )

            val destinationTasksToMinimize = destinationVisibleTasks.filter {
                tasksToMinimizeInOrder.contains(it)
            }
            for (taskId in destinationTasksToMinimize.reversed()) {
                val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
                desksOrganizer.minimizeTask(wct, destinationDeskId, task)
            }
        } else {
            // Otherwise, we move the disconnected desk's tasks, minimizing once the
            // task limit is reached.
            val remainingCapacity = (limit - destinationVisibleTasks.size).coerceAtLeast(0)
            visibleTasksToMove.addAll(disconnectedVisibleTasks.take(remainingCapacity))
            minimizedTasksToMove.addAll(disconnectedVisibleTasks.drop(remainingCapacity))
        }

        // The tasks from the disconnecting desk that need to be moved to the destination
        // desk, ordered bottom->top
        val tasksToMove = minimizedTasksToMove.reversed() + visibleTasksToMove.reversed()

        for (taskId in tasksToMove) {
            val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
            val minimized = minimizedTasksToMove.contains(taskId)
            desksOrganizer.moveTaskToDesk(
                wct,
                destinationDeskId,
                task,
                minimized = minimized,
                toTop = !minimized && disconnectedDeskToTop,
            )
            val taskTilingState =
                when (taskId) {
                    desktopRepository.getLeftTiledTask(deskId) -> DesktopTaskTilingState.LEFT

                    desktopRepository.getRightTiledTask(deskId) -> DesktopTaskTilingState.RIGHT

                    else -> DesktopTaskTilingState.NONE
                }
            val newBounds =
                applyPostDisconnectBounds(
                    task,
                    destDisplayLayout,
                    destinationDisplayId,
                    taskTilingState,
                    destinationDeskId,
                    wct,
                )
            runOnTransitStartList.add { transition ->
                desksTransitionObserver.addPendingTransition(
                    DeskTransition.AddTaskToDesk(
                        token = transition,
                        userId = userId,
                        displayId = destinationDisplayId,
                        deskId = destinationDeskId,
                        taskId = taskId,
                        taskBounds = newBounds,
                        minimized = minimized,
                    )
                )
            }
        }

        desksOrganizer.removeDesk(wct, deskId, userId)
        runOnTransitStartList.add { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.RemoveDesk(
                    token = transition,
                    userId = userId,
                    displayId = disconnectedDisplayId,
                    deskId = deskId,
                    tasks = emptySet(),
                    onDeskRemovedListener = onDeskRemovedListener,
                    exitReason = ExitReason.DISPLAY_DISCONNECTED,
                    runOnTransitEnd = { snapController.onDeskRemoved(deskId) },
                )
            )
        }
        updateDesksActivationOnDisconnectionForMerge(
                destinationDeskId = destinationDeskId,
                destinationDisplayId = destinationDisplayId,
                userId = userId,
                wct = wct,
                toTop = disconnectedDeskToTop,
                desktopRepository = desktopRepository,
            )
            ?.let { runOnTransitStartList.add(it) }
    }

    /**
     * Reparents desk from disconnected display to destination display; return whether the desk was
     * reparented to the top of the destination display.
     */
    private fun handleReparentDesk(
        deskId: Int,
        destinationDisplayId: Int,
        destDisplayLayout: DisplayLayout?,
        deskTasks: Set<Int>,
        userId: Int,
        wct: WindowContainerTransaction,
        desktopRepository: DesktopRepository,
        runOnTransitStartList: MutableList<RunOnTransitStart>,
    ): Boolean {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleReparentDesk: reparenting desk=%d to display=%d for user=%d",
            deskId,
            destinationDisplayId,
            userId,
        )
        // If reparented desk is active, it will be active post-disconnect
        val toTop = desktopRepository.isDeskActive(deskId)
        desksOrganizer.moveDeskToDisplay(wct, deskId, destinationDisplayId, toTop)
        val taskIds = desktopRepository.getActiveTaskIdsInDesk(deskId)
        for (taskId in taskIds) {
            val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
            val taskTilingState =
                when (taskId) {
                    desktopRepository.getLeftTiledTask(deskId) -> DesktopTaskTilingState.LEFT
                    desktopRepository.getRightTiledTask(deskId) -> DesktopTaskTilingState.RIGHT
                    else -> DesktopTaskTilingState.NONE
                }
            applyPostDisconnectBounds(
                task,
                destDisplayLayout,
                destinationDisplayId,
                taskTilingState,
                deskId,
                wct,
            )
        }
        runOnTransitStartList.add { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.ChangeDeskDisplay(
                    token = transition,
                    userId = userId,
                    deskId = deskId,
                    displayId = destinationDisplayId,
                    uniqueDisplayId = displayController.getDisplayUniqueId(destinationDisplayId),
                )
            )
        }
        updateDesksActivationOnDisconnectionForReparent(
                disconnectedDeskId = deskId,
                destinationDisplayId = destinationDisplayId,
                userId = userId,
                wct = wct,
                toTop = toTop,
            )
            ?.let { runOnTransitStartList.add(it) }
        return toTop
    }

    private fun applyPostDisconnectBounds(
        task: RunningTaskInfo,
        destLayout: DisplayLayout?,
        destinationDisplayId: Int,
        taskTilingState: DesktopTaskTilingState,
        destinationDeskId: Int,
        wct: WindowContainerTransaction,
    ): Rect {
        if (Flags.enableDisconnectResize()) {
            // Attempt to set bounds to last known bounds on the destination display.
            val repository = userRepositories.getProfile(task.userId)
            val lastKnownBounds = repository.getLastKnownBounds(task.taskId, destinationDisplayId)
            if (lastKnownBounds != null) {
                wct.setBounds(task.token, lastKnownBounds)
                return lastKnownBounds
            } else if (destLayout != null) {
                // If task has never been on this display, set bounds to initial bounds.
                val initialBounds = getInitialBounds(destLayout, task, destinationDeskId)
                val boundsToUse =
                    decideDesktopTaskPlacementBounds(
                        context,
                        repository,
                        shellTaskOrganizer,
                        displayController,
                        task,
                        destinationDisplayId,
                        destinationDeskId,
                        initialBounds,
                    ) ?: initialBounds
                wct.setBounds(task.token, boundsToUse)
                return boundsToUse
            }
            // If destLayout is null, prior resizing method will end up returning bounds,
            // so just do that here.
            return task.configuration.windowConfiguration.bounds
        }
        val sourceLayout = displayController.getDisplayLayout(task.displayId)
        var dividerBounds: Rect? = null
        if (sourceLayout != null && destLayout != null) {
            val newStableBounds = Rect()
            val oldStableBounds = Rect()
            destLayout.getStableBounds(newStableBounds)
            sourceLayout.getStableBounds(oldStableBounds)
            val newDisplayContext = displayController.getDisplayContext(destinationDisplayId)
            if (newDisplayContext != null) {
                val newToOldDpiRatio =
                    destLayout.densityDpi().toDouble() / sourceLayout.densityDpi().toDouble()
                dividerBounds =
                    when (taskTilingState) {
                        DesktopTaskTilingState.LEFT ->
                            getDividerBoundsForZombieSession(
                                task.configuration.windowConfiguration.bounds,
                                null,
                                newStableBounds,
                                oldStableBounds,
                                newToOldDpiRatio,
                                newDisplayContext,
                            )

                        DesktopTaskTilingState.RIGHT ->
                            getDividerBoundsForZombieSession(
                                null,
                                task.configuration.windowConfiguration.bounds,
                                newStableBounds,
                                oldStableBounds,
                                newToOldDpiRatio,
                                newDisplayContext,
                            )

                        else -> null
                    }
            }
        }
        return applyFreeformDisplayChange(
            wct,
            task,
            destLayout,
            sourceLayout,
            taskTilingState,
            destinationDeskId,
            dividerBounds,
        )
    }

    fun onDisplayLayoutChanging(
        displayId: Int,
        newConfig: Configuration?,
        oldDisplayLayout: DisplayLayout?,
    ) {
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue) return
        val newDisplayLayout = displayController.getDisplayLayout(displayId) ?: return
        // Check the display as well, as the DisplayLayout above may be cached for a
        // recently removed display.
        // TODO(b/534500741): This is a workaround for stale DisplayLayout cache.
        //  Remove this once we remove the cached DisplayLayout on disconnect.
        if (displayController.getDisplay(displayId) == null) return
        if (oldDisplayLayout == null) return
        if (
            Flags.desktopOverviewRotationTaskResizeBugfix() &&
                newDisplayLayout.isSameRotatedGeometry(oldDisplayLayout)
        )
            return
        val oldStableBounds = Rect()
        oldDisplayLayout.getStableBounds(oldStableBounds)
        val newToOldDpiRatio =
            newDisplayLayout.densityDpi().toDouble() / oldDisplayLayout.densityDpi()
        snapController.onDisplayLayoutChange(
            displayId,
            newConfig,
            oldStableBounds,
            newToOldDpiRatio,
        )
        val stableBounds = Rect()
        newDisplayLayout.getStableBounds(stableBounds)

        val wct = WindowContainerTransaction()
        val userId = userRepositories.current.userId
        userRepositories.forAllRepositories { userRepo ->
            if (userId == userRepo.userId) {
                val deskIds = userRepo.getDeskIds(displayId).toList()
                for (deskId in deskIds) {
                    val deskTasks = userRepo.getActiveTaskIdsInDesk(deskId)
                    if (deskTasks.isEmpty()) continue
                    for (taskId in deskTasks) {
                        val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
                        val taskTilingState =
                            when (taskId) {
                                userRepo.getLeftTiledTask(deskId) -> DesktopTaskTilingState.LEFT
                                userRepo.getRightTiledTask(deskId) -> DesktopTaskTilingState.RIGHT
                                else -> DesktopTaskTilingState.NONE
                            }
                        applyFreeformDisplayChange(
                            wct,
                            task,
                            newDisplayLayout,
                            oldDisplayLayout,
                            taskTilingState,
                            deskId,
                        )
                    }
                }
            }
        }
        val transition = transitions.startTransition(TRANSIT_CHANGE, wct, null)
        if (Flags.desktopScrimDisplayLayoutChangeTransitionBugfix()) {
            // The scrim effect needs to be re-evaluated even without any window change when the
            // display layout changed. Ignore the aborted flag will ensure the finish update.
            desktopScrimController.trackTransitionToUpdateScrim(transition, ignoreAborted = true)
        }
    }

    private fun handleProjectedModeDisconnect(
        desktopRepository: DesktopRepository,
        wct: WindowContainerTransaction,
        runOnTransitStartList: MutableList<RunOnTransitStart>,
        deskIds: List<Int>,
        disconnectedDisplayId: Int,
        destinationDisplayId: Int,
        userId: Int,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "handleProjectedModeDisconnect: moving tasks to non-desktop display",
        )
        // Desktop not supported on display; reparent tasks to display area, remove desk.
        val tdaInfo =
            checkNotNull(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(destinationDisplayId)) {
                "Expected to find displayAreaInfo for displayId=$destinationDisplayId"
            }
        for (deskId in deskIds) {
            val taskIds = desktopRepository.getActiveTaskIdsInDesk(deskId)
            for (taskId in taskIds) {
                val task = shellTaskOrganizer.getRunningTaskInfo(taskId) ?: continue
                wct.reparent(task.token, tdaInfo.token, /* onTop= */ false)
            }
            desksOrganizer.removeDesk(wct, deskId, userId)
            runOnTransitStartList.add { transition ->
                desksTransitionObserver.addPendingTransition(
                    DeskTransition.RemoveDesk(
                        token = transition,
                        userId = userId,
                        displayId = disconnectedDisplayId,
                        deskId = deskId,
                        tasks = emptySet(),
                        onDeskRemovedListener = onDeskRemovedListener,
                        exitReason = ExitReason.DISPLAY_DISCONNECTED,
                        runOnTransitEnd = { snapController.onDeskRemoved(deskId) },
                    )
                )
                desksTransitionObserver.addPendingTransition(
                    DeskTransition.RemoveDisplay(
                        token = transition,
                        userId = userId,
                        displayId = disconnectedDisplayId,
                    )
                )
            }
        }
    }

    /**
     * Restore a display based on info that was stored on disconnect.
     *
     * TODO: b/365873835 - Restore for all users, not just current.
     */
    fun restoreDisplay(displayId: Int, preservedDisplay: DesktopDisplay, userId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "restoreDisplay: displayId=%d former displayId=%d userId=%d",
            displayId,
            preservedDisplay.displayId,
            userId,
        )
        mainScopeImmediate.launch {
            // TODO: b/365873835 - Utilize DesktopTask data class once it is
            //  implemented in DesktopRepository.
            val repository = userRepositories.getProfile(userId)
            val preservedTaskIdsByDeskId =
                repository.getPreservedTasksByDeskIdInZOrder(preservedDisplay)
            val boundsByTaskId = repository.getPreservedTaskBounds(preservedDisplay)
            val activeDeskId = preservedDisplay.activeDeskId
            val wct = WindowContainerTransaction()
            val runOnTransitStartList = mutableListOf<RunOnTransitStart>()
            val tilingReconnectHandler =
                TilingDisplayReconnectEventHandler(
                    repository,
                    snapController,
                    transitions,
                    displayId,
                )
            // Exclude tasks from restore on projected devices.
            val excludedTasks =
                if (desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)) {
                    listOf()
                } else {
                    getExcludedFromProjectedRestoreTasks(DEFAULT_DISPLAY, userId).map { task ->
                        task.taskId
                    }
                }
            // Preserve focus state on reconnect, regardless if focused task is restored or not.
            val globallyFocusedTask =
                shellTaskOrganizer.getRunningTaskInfo(focusTransitionObserver.globallyFocusedTaskId)
            var focusedTaskRestoredToInactiveDesk = false
            val tasksPerDesk = repository.getTasksPerDesk()
            preservedTaskIdsByDeskId.forEach { (preservedDeskId, preservedTaskIds) ->
                val newDeskId =
                    createDeskSuspending(
                        displayId = displayId,
                        userId = userId,
                        enforceDeskLimit = false,
                    )
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "restoreDisplay: created new desk deskId=%d from preserved deskId=%d",
                    newDeskId,
                    preservedDeskId,
                )
                val isActiveDesk = preservedDeskId == activeDeskId
                if (isActiveDesk) {
                    runOnTransitStartList.add(
                        addDeskActivationChanges(
                            deskId = newDeskId,
                            wct = wct,
                            userId = userId,
                            enterReason = EnterReason.DISPLAY_CONNECT,
                        )
                    )
                }

                val pipTask = pipTransitionState.getOrNull()?.pipTaskInfo
                // If restore empties an active desk on another display, add it to this list.
                val emptiedActiveDeskIds = mutableListOf<Int>()
                // If any desk is emptied by this restore, add the deskId here.
                val emptiedDeskIds = mutableListOf<Int>()
                preservedTaskIds.asReversed().forEach { taskId ->
                    if (!excludedTasks.contains(taskId)) {
                        if (taskId == pipTask?.taskId) {
                            mPipScheduler.scheduleExitPipViaExpand(
                                /* wasVisible= */ true,
                                displayId,
                            )
                        }
                        val oldDeskId = repository.getDeskIdForTask(taskId)
                        addRestoreTaskToDeskChanges(
                                wct = wct,
                                deskId = newDeskId,
                                taskId = taskId,
                                userId = userId,
                                displayId = displayId,
                                preservedDisplay = preservedDisplay,
                                taskBounds = boundsByTaskId[taskId],
                            )
                            ?.let { runOnTransitStartList.add(it) }
                        // If this empties a desk, it may no longer be needed; remove it
                        // unless it is an active desk; those will be handled after other changes.
                        if (
                            oldDeskId != null &&
                                tasksPerDesk.computeIfPresent(oldDeskId) { _, count ->
                                    count - 1
                                } == 0
                        ) {
                            emptiedDeskIds.add(oldDeskId)
                            val displayIdForOldDesk = repository.getDisplayForDesk(oldDeskId)
                            val isOldDeskActive =
                                oldDeskId == repository.getActiveDeskId(displayIdForOldDesk)
                            if (isOldDeskActive) {
                                emptiedActiveDeskIds.add(oldDeskId)
                            } else {
                                val runOnTransitStart =
                                    performDesktopExitCleanUp(
                                        wct = wct,
                                        deskId = oldDeskId,
                                        displayId = displayIdForOldDesk,
                                        userId = userId,
                                        exitAction = DeskExitAction.DEACTIVATE_AND_REMOVE,
                                        removingLastTaskId = null,
                                        shouldEndUpAtHome = false,
                                        skipWallpaperAndHomeOrdering = true,
                                        exitReason = ExitReason.TASK_MOVED_FROM_DESK,
                                        removeTasks = false,
                                    )
                                if (runOnTransitStart != null) {
                                    runOnTransitStartList.add(runOnTransitStart)
                                }
                            }
                        }
                    }
                    if (!isActiveDesk && globallyFocusedTask?.taskId in preservedTaskIds) {
                        focusedTaskRestoredToInactiveDesk = true
                    }
                }
                // Once other tasks have been handled, take care of any active desks that were
                // emptied by this restore transition.
                emptiedActiveDeskIds.forEach { emptiedActiveDeskId ->
                    // Search for a non-emptied desk after we've performed all other changes.
                    // Failing that, settle for any other desk that wasn't emptied by this
                    // transition.
                    val deskIds =
                        repository.getDeskIds(repository.getDisplayForDesk(emptiedActiveDeskId))
                    val newActiveDeskId =
                        deskIds.firstOrNull { tasksPerDesk[it] != 0 }
                            ?: deskIds.firstOrNull { !emptiedDeskIds.contains(it) }
                    // If one is found, activate it and remove the emptied desk; otherwise,
                    // leave it alone.
                    // TODO(b/495354558): In the event no non-emptied desk is found, we may want
                    //  to return home rather than leave the empty desk active.
                    if (newActiveDeskId != null) {
                        runOnTransitStartList.add(
                            addDeskActivationChanges(
                                deskId = newActiveDeskId,
                                wct = wct,
                                userId = userId,
                                enterReason = EnterReason.DISPLAY_CONNECT,
                                shouldDeactivateCurrentDesk = false,
                            )
                        )
                        val runOnTransitStart =
                            performDesktopExitCleanUp(
                                wct = wct,
                                deskId = emptiedActiveDeskId,
                                displayId = repository.getDisplayForDesk(emptiedActiveDeskId),
                                userId = userId,
                                exitAction = DeskExitAction.DEACTIVATE_AND_REMOVE,
                                removingLastTaskId = null,
                                shouldEndUpAtHome = false,
                                skipWallpaperAndHomeOrdering = true,
                                exitReason = ExitReason.TASK_MOVED_FROM_DESK,
                                removeTasks = false,
                            )
                        if (runOnTransitStart != null) {
                            runOnTransitStartList.add(runOnTransitStart)
                        }
                    }
                }

                val preservedTilingData =
                    repository.getPreservedTilingData(preservedDisplay, preservedDeskId)
                if (preservedTilingData != null) {
                    tilingReconnectHandler.addTilingDisplayReconnectSession(
                        TilingDisplayReconnectEventHandler.TilingDisplayReconnectSession(
                            preservedTilingData.leftTiledTask,
                            preservedTilingData.rightTiledTask,
                            newDeskId,
                            isActiveDesk,
                        )
                    )
                }
            }
            // Globally focused task should retain focus unless it was restored to an
            // inactive desk.
            if (!focusedTaskRestoredToInactiveDesk) {
                globallyFocusedTask?.let {
                    wct.reorder(it.token, /* onTop= */ true, /* includingParents= */ true)
                }
            }
            val transition = transitions.startTransition(TRANSIT_CHANGE, wct, null)
            tilingReconnectHandler.activationBinder = transition
            runOnTransitStartList.forEach { it.invoke(transition) }
        }
    }

    private fun addRestoreTaskToDeskChanges(
        wct: WindowContainerTransaction,
        deskId: Int,
        taskId: Int,
        userId: Int,
        displayId: Int,
        preservedDisplay: DesktopDisplay,
        taskBounds: Rect?,
    ): RunOnTransitStart? {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "addRestoreTaskToDeskChanges: taskId=%d; deskId=%d; userId=%d; taskBounds=%s.",
            taskId,
            deskId,
            userId,
            taskBounds,
        )

        val minimized = preservedDisplay.orderedDesks.any { desk -> taskId in desk.minimizedTasks }
        val task =
            shellTaskOrganizer.getRunningTaskInfo(taskId)
                ?: recentTasksController?.findTaskInBackground(taskId)
        if (task == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "restoreDisplay: Could not find running task info for taskId=%d.",
                taskId,
            )
            return null
        }
        desksOrganizer.moveTaskToDesk(wct, deskId, task, minimized = minimized)
        taskBounds?.let { wct.setBounds(task.token, it) }

        return RunOnTransitStart { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.AddTaskToDesk(
                    token = transition,
                    userId = userId,
                    displayId = displayId,
                    deskId = deskId,
                    taskId = taskId,
                    taskBounds = taskBounds,
                    minimized = minimized,
                )
            )
        }
    }

    private fun handleUserChangeTransitionRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        val userChange = request.userChange ?: return null
        val previousRepo = userRepositories.getProfile(userChange.previousUserId)
        val newRepo = userRepositories.getProfile(userChange.newUserId)
        val wct = WindowContainerTransaction()
        // Deactivate desks of old user.
        rootTaskDisplayAreaOrganizer.displayIds
            .toList()
            .mapNotNull { displayId ->
                val deskId = previousRepo.getActiveDeskId(displayId) ?: return@mapNotNull null
                addDeskDeactivationChanges(
                    wct = wct,
                    deskId = deskId,
                    userId = userChange.previousUserId,
                    displayId = displayId,
                    switchingUser = true,
                    exitReason = ExitReason.UNKNOWN_EXIT,
                )
            }
            .forEach { runOnTransitStart -> runOnTransitStart(transition) }
        // Activate desks of new user.
        rootTaskDisplayAreaOrganizer.displayIds
            .toList()
            .mapNotNull { displayId -> newRepo.getActiveDeskId(displayId) }
            .map { deskId ->
                addDeskActivationChanges(
                    deskId = deskId,
                    wct = wct,
                    userId = userChange.newUserId,
                    switchingUser = true,
                    enterReason = EnterReason.UNKNOWN_ENTER,
                )
            }
            .forEach { runOnTransitStart -> runOnTransitStart(transition) }
        return if (wct.isEmpty()) null else wct
    }

    /**
     * Handle desk operations when disconnecting a display and all desks on that display are moving
     * to a display that supports desks. The previously focused display will determine which desk
     * will move to the front.
     *
     * @param disconnectedDeskId the id of the target desk on the disconnected display
     * @param destinationDisplayId the displayId of the display hosting the target desk
     * @param toTop whether this desk was reordered to the top
     */
    @VisibleForTesting
    fun updateDesksActivationOnDisconnectionForReparent(
        disconnectedDeskId: Int,
        destinationDisplayId: Int,
        userId: Int,
        wct: WindowContainerTransaction,
        toTop: Boolean,
    ): RunOnTransitStart? {
        val runOnTransitStart =
            if (toTop) {
                // The disconnected display's active desk was reparented to the top, activate it
                // here.
                addDeskActivationChanges(
                    deskId = disconnectedDeskId,
                    wct = wct,
                    displayId = destinationDisplayId,
                    userId = userId,
                    enterReason = EnterReason.DESK_REPARENT,
                )
            } else {
                // The disconnected display's active desk was reparented to the back, ensure it is
                // no longer an active launch root.
                addDeskDeactivationChanges(
                    wct = wct,
                    deskId = disconnectedDeskId,
                    userId = userId,
                    displayId = destinationDisplayId,
                    exitReason = ExitReason.DISPLAY_DISCONNECTED,
                )
            }
        return runOnTransitStart
    }

    /**
     * Handle desk operations when disconnecting a display and all desktop tasks are being merged
     * into a desk on the internal display.
     *
     * @param destinationDeskId the id of the target desk on the destination display
     * @param destinationDisplayId the displayId of the display hosting the target desk
     * @param toTop whether this desk was reordered to the top
     */
    private fun updateDesksActivationOnDisconnectionForMerge(
        destinationDeskId: Int,
        destinationDisplayId: Int,
        userId: Int,
        wct: WindowContainerTransaction,
        toTop: Boolean,
        desktopRepository: DesktopRepository,
    ): RunOnTransitStart? {
        return if (toTop && !desktopRepository.isDeskActive(destinationDeskId)) {
            // The destination desk is not active, activate it.
            addDeskActivationChanges(
                deskId = destinationDeskId,
                wct = wct,
                displayId = destinationDisplayId,
                userId = userId,
                enterReason = EnterReason.DESK_REPARENT,
            )
        } else {
            null
        }
    }

    private fun getDisplayIdForTaskOrDefault(task: TaskInfo?): Int {
        // First, try to get the display already associated with the task.
        if (
            task != null &&
                task.displayId != INVALID_DISPLAY &&
                desktopState.isDesktopModeSupportedOnDisplay(displayId = task.displayId)
        ) {
            return task.displayId
        }
        // Second, try to use the globally focused display.
        val globallyFocusedDisplayId = focusTransitionObserver.globallyFocusedDisplayId
        if (
            globallyFocusedDisplayId != INVALID_DISPLAY &&
                desktopState.isDesktopModeSupportedOnDisplay(displayId = globallyFocusedDisplayId)
        ) {
            return globallyFocusedDisplayId
        }
        // Fallback to any display that supports desktop.
        val supportedDisplayId =
            rootTaskDisplayAreaOrganizer.displayIds.firstOrNull { displayId ->
                desktopState.isDesktopModeSupportedOnDisplay(displayId)
            }
        if (supportedDisplayId != null) {
            return supportedDisplayId
        }
        // Use the default display as the last option even if it does not support desktop. Callers
        // should handle this case.
        return DEFAULT_DISPLAY
    }

    /**
     * Moves task to desktop mode if task is running, else launches it in desktop mode.
     *
     * Be aware this method blocks the calling thread.
     *
     * Returns the transition token or null if the operation isn't possible.
     */
    // TODO: b/406890311 - Add a non-blocking version for cases that don't need to be blocking
    @JvmOverloads
    fun moveTaskToDefaultDeskAndActivate(
        taskId: Int,
        wct: WindowContainerTransaction = WindowContainerTransaction(),
        transitionSource: DesktopModeTransitionSource,
        remoteTransition: RemoteTransition? = null,
    ): IBinder? = runBlocking {
        val task =
            shellTaskOrganizer.getRunningTaskInfo(taskId)
                ?: recentTasksController?.findTaskInBackground(taskId)
        if (task == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "moveTaskToDefaultDeskAndActivate taskId=%d not found",
                taskId,
            )
            return@runBlocking null
        }
        val displayId = getDisplayIdForTaskOrDefault(task)
        val userId = userRepositories.getUserIdForProfile(task.userId)
        if (
            DesktopExperienceFlags.ENABLE_PROJECTED_DISPLAY_DESKTOP_MODE.isTrue &&
                !desktopState.isDesktopModeSupportedOnDisplay(displayId) &&
                transitionSource != DesktopModeTransitionSource.ADB_COMMAND &&
                transitionSource != DesktopModeTransitionSource.OVERVIEW_TASK_MENU
        ) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "moveTaskToDefaultDeskAndActivate display=%d does not support desk",
                displayId,
            )
            return@runBlocking null
        }
        if (!DesktopExperienceFlags.ENABLE_DEFAULT_DESK_WITHOUT_WARMUP_MIGRATION.isTrue) {
            val deskId = getOrCreateDefaultDeskId(displayId, userId) ?: return@runBlocking null
            return@runBlocking moveTaskToDeskAndActivate(
                taskId = taskId,
                deskId = deskId,
                userId = userId,
                wct = wct,
                transitionSource = transitionSource,
                remoteTransition = remoteTransition,
            )
        }

        try {
            return@runBlocking moveTaskToDeskAndActivate(
                taskId = taskId,
                deskId = getOrCreateDefaultDeskIdSuspending(displayId, userId),
                userId = userId,
                wct = wct,
                transitionSource = transitionSource,
                remoteTransition = remoteTransition,
            )
        } catch (t: Throwable) {
            ProtoLog.e(WM_SHELL_DESKTOP_MODE, "Failed to move task to default desk: %s", t.message)
        }
        return@runBlocking null
    }

    /**
     * Moves task to desktop mode if task is running, else launches it in desktop mode. Then
     * activates the desk (ie. brings it to foreground along with tasks on the desk).
     */
    fun moveTaskToDeskAndActivate(
        taskId: Int,
        deskId: Int,
        userId: Int = shellController.currentUserId,
        wct: WindowContainerTransaction = WindowContainerTransaction(),
        transitionSource: DesktopModeTransitionSource,
        remoteTransition: RemoteTransition? = null,
    ): IBinder? {
        if (lockTaskChangeListener.isTaskLocked) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "moveTaskToDeskAndActivate device in lock task mode, not moving",
            )
            return null
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveTaskToDeskAndActivate taskId=%d deskId=%d source=%s",
            taskId,
            deskId,
            transitionSource,
        )
        val runningTask = shellTaskOrganizer.getRunningTaskInfo(taskId)
        val isRunning = runningTask != null
        val task: TaskInfo? =
            if (isRunning) runningTask else recentTasksController?.findTaskInBackground(taskId)
        if (task == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "moveTaskToDesk taskId=%d not found", taskId)
            return null
        }
        val runOnTransitStart =
            if (isRunning) {
                exitSplitIfApplicable(wct, runningTask)
                moveRunningTaskToDeskAndActivate(
                    task = runningTask,
                    deskId = deskId,
                    wct = wct,
                    transitionSource = transitionSource,
                )
            } else {
                moveBackgroundTaskToDeskAndActivate(
                    taskId = taskId,
                    deskId = deskId,
                    userId = userId,
                    wct = wct,
                    transitionSource = transitionSource,
                )
            }
        if (runOnTransitStart == null) return null

        val repository = userRepositories.getProfile(if (isRunning) task.userId else userId)
        val displayId = repository.getDisplayForDesk(deskId)
        val currentDesk = if (isRunning) repository.getDeskIdForTask(taskId) else null

        val transition: IBinder =
            when {
                remoteTransition != null -> {
                    val transitionType = getToFrontTransitionTypeOrNone(remoteTransition)
                    val leashManager = transitions.leashManager
                    val remoteTransitionHandler =
                        OneShotRemoteHandler(mainExecutor, leashManager, remoteTransition)
                    transitions.startTransition(transitionType, wct, remoteTransitionHandler).also {
                        remoteTransitionHandler.setTransition(it)
                    }
                }
                currentDesk != null && currentDesk != deskId ->
                    deskSwitchTransitionHandler.startTransition(
                        wct,
                        userId,
                        displayId,
                        currentDesk,
                        deskId,
                    )
                else ->
                    // TODO(343149901): Add DPI changes for task launch
                    if (useMixpatcher()) {
                        val type = transitionSource.getEnterTransitionType()
                        transitions.startMixpatcherTransition(type, wct, null /*interest*/)
                    } else {
                        enterDesktopTaskTransitionHandler.moveToDesktop(wct, transitionSource)
                    }
            }
        // Replaced by |IDesktopTaskListener#onActiveDeskChanged|.
        if (!desktopState.enableMultipleDesktops) {
            desktopRemoteListener.onEnterDesktopModeTransitionStarted(
                desktopAnimationConfiguration.getToDesktopDuration(displayId).toInt()
            )
        }
        runOnTransitStart.invoke(transition)
        return transition
    }

    /**
     * Moves task to desktop mode if task is running, else launches it in desktop mode. Does not
     * activate (bring forward) the desk so this can be done without interrupting the current
     * user-facing state.
     */
    fun moveTaskToDeskNoActivate(
        taskId: Int,
        deskId: Int,
        userId: Int,
        taskIdToMinimize: Int? = null,
    ): IBinder? {
        if (lockTaskChangeListener.isTaskLocked) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "moveTaskToDeskNoActivate device in lock task mode, not moving",
            )
            return null
        }
        val runningTask = shellTaskOrganizer.getRunningTaskInfo(taskId)
        val isRunning = runningTask != null
        val task: TaskInfo? =
            if (isRunning) runningTask else recentTasksController?.findTaskInBackground(taskId)
        if (task == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "moveTaskToDeskNoActivate taskId=%d not found",
                taskId,
            )
            return null
        }
        val repository = userRepositories.getProfile(userId)
        val displayId = repository.getDisplayForDesk(deskId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveTaskToDeskNoActivate %s taskId=%d deskId=%d, displayId=%d",
            if (isRunning) "running" else "background",
            taskId,
            deskId,
            displayId,
        )

        val wct = WindowContainerTransaction()
        val taskBounds: Rect?
        if (isRunning) {
            exitSplitIfApplicable(wct, runningTask)
            taskBounds = addMoveToDeskTaskChanges(wct, runningTask, deskId)
        } else {
            val displayLayout = displayController.getDisplayLayout(displayId) ?: return null
            taskBounds = getInitialBounds(displayLayout, task, deskId)
        }
        val runOnTransitStart =
            addDeskTransitionWithMovingTaskChanges(
                deskId = deskId,
                wct = wct,
                task = task,
                taskBounds = taskBounds,
                taskIdToMinimize = taskIdToMinimize,
            )
        val transition = moveTaskFromDeskToDeskTransitionHandler.startTransition(wct)
        runOnTransitStart.invoke(transition)
        return transition
    }

    /** Launches a background task into a desk and activates it. */
    private fun moveBackgroundTaskToDeskAndActivate(
        taskId: Int,
        deskId: Int,
        userId: Int,
        wct: WindowContainerTransaction,
        transitionSource: DesktopModeTransitionSource,
    ): ((IBinder) -> Unit)? {
        val repository = userRepositories.getProfile(userId)
        val targetDisplayId = repository.getDisplayForDesk(deskId)
        val displayLayout = displayController.getDisplayLayout(targetDisplayId) ?: return null
        val task = recentTasksController?.findTaskInBackground(taskId)
        if (task == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "moveBackgroundTaskToDeskAndActivate taskId=%d not found",
                taskId,
            )
            return null
        }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveBackgroundTaskToDeskAndActivate with taskId=%d to deskId=%d",
            taskId,
            deskId,
        )

        val initialBounds = getInitialBounds(displayLayout, task, deskId)
        val runOnTransitStart =
            addDeskActivationChanges(
                deskId = deskId,
                wct = wct,
                newTask = task,
                pendingTaskBounds = initialBounds,
                userId = userId,
                enterReason = transitionSource.getEnterReason(),
            )
        val exitResult =
            if (
                !Flags.disableDesktopWindowingFullImmersive() &&
                    desktopImmersiveController.isPresent
            ) {
                desktopImmersiveController
                    .get()
                    .exitImmersiveIfApplicable(
                        wct = wct,
                        displayId = DEFAULT_DISPLAY,
                        excludeTaskId = taskId,
                        reason = DesktopImmersiveController.ExitReason.TASK_LAUNCH,
                    )
            } else {
                null
            }

        wct.startTask(
            taskId,
            createActivityOptionsForStartTask(
                    deskId = deskId,
                    desksOrganizer = desksOrganizer,
                    launchBounds = initialBounds,
                )
                .toBundle(),
        )

        if (!Flags.desktopScrimAlwaysUseAlteredTaskBoundsBugfix()) {
            desktopScrimController.updateDesktopScrimIfNeeded(
                targetDisplayId,
                userId,
                excludeTaskId = taskId,
                targetDeskId = deskId,
                pendingTaskBounds = initialBounds,
            )
        }

        return { transition ->
            runOnTransitStart.invoke(transition)
            exitResult?.asExit()?.runOnTransitionStart?.invoke(transition)
        }
    }

    /** Moves a running task to desktop and activates it. */
    fun moveRunningTaskToDeskAndActivate(
        task: RunningTaskInfo,
        deskId: Int,
        wct: WindowContainerTransaction = WindowContainerTransaction(),
        transitionSource: DesktopModeTransitionSource,
    ): ((IBinder) -> Unit) {
        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val displayId = repository.getDisplayForDesk(deskId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveRunningTaskToDeskAndActivate taskId=%d deskId=%d displayId=%d",
            task.taskId,
            deskId,
            displayId,
        )
        val exitResult =
            if (
                !Flags.disableDesktopWindowingFullImmersive() &&
                    desktopImmersiveController.isPresent
            ) {
                desktopImmersiveController
                    .get()
                    .exitImmersiveIfApplicable(
                        wct = wct,
                        displayId = displayId,
                        excludeTaskId = task.taskId,
                        reason = DesktopImmersiveController.ExitReason.TASK_LAUNCH,
                    )
            } else {
                null
            }

        val runOnTransitStart =
            addDeskActivationWithMovingTaskChanges(deskId, wct, task, transitionSource)

        return { transition ->
            runOnTransitStart?.invoke(transition)
            exitResult?.asExit()?.runOnTransitionStart?.invoke(transition)
        }
    }

    private fun addPendingCallbackToOverview(
        transition: IBinder,
        moveToDesktopCallback: IMoveToDesktopCallback?,
    ) {
        // TODO: b/333524374 - Remove this later.
        // This is a temporary implementation for adding CUJ end and
        // should be removed when animation is moved to launcher through remote transition.
        if (moveToDesktopCallback != null) {
            overviewToDesktopTransitionObserver.addPendingOverviewTransition(
                transition,
                moveToDesktopCallback,
            )
        }
    }

    private fun addPendingCallbackToOverview(
        transition: IBinder,
        moveToDeskCallback: IMoveToDeskCallback,
        taskIdToMinimize: Int?,
    ) {
        val minimizedKeys =
            if (taskIdToMinimize != null) intArrayOf(taskIdToMinimize) else intArrayOf()
        overviewToDesktopTransitionObserver.addPendingMoveToDeskTransition(
            transition,
            moveToDeskCallback,
            minimizedKeys,
        )
    }

    /**
     * The first part of the animated drag to desktop transition. This is followed with a call to
     * [finalizeDragToDesktop] or [cancelDragToDesktop].
     */
    fun startDragToDesktop(
        taskInfo: RunningTaskInfo,
        dragToDesktopValueAnimator: MoveToDesktopAnimator,
        taskSurface: SurfaceControl,
        dragInterruptedCallback: Runnable,
    ) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "startDragToDesktop taskId=%d", taskInfo.taskId)
        if (useMixpatcher()) {
            dragAppHandleTransition.startDragTransition(
                taskInfo,
                taskSurface,
                dragToDesktopValueAnimator,
                visualIndicator,
                { dragInterruptedCallback.run() },
                dragAppHandleEndCallback,
            )
        } else {
            val jankConfigBuilder =
                InteractionJankMonitor.Configuration.Builder.withSurface(
                        CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD,
                        context,
                        taskSurface,
                        handler,
                    )
                    .setTimeout(APP_HANDLE_DRAG_CUJ_TIMEOUT_MS)
            interactionJankMonitor.begin(jankConfigBuilder)
            dragToDesktopTransitionHandler.startDragToDesktopTransition(
                taskInfo,
                dragToDesktopValueAnimator,
                visualIndicator,
                dragInterruptedCallback,
            )
        }
    }

    /**
     * The second part of the animated drag to desktop transition, called after
     * [startDragToDesktop].
     */
    private fun finalizeDragToDesktop(taskInfo: RunningTaskInfo) {
        if (useMixpatcher()) {
            throw IllegalStateException("Mixpatcher should use DragAppHandleTransition")
        }
        val deskId =
            getOrCreateDefaultDeskId(taskInfo.displayId, taskInfo.userId)
                ?: return.also {
                    ProtoLog.e(
                        WM_SHELL_DESKTOP_MODE,
                        "finalizeDragToDesktop: default desk not found for " +
                            "taskId=%d in displayId=%d of userId=%d",
                        taskInfo.taskId,
                        taskInfo.displayId,
                        taskInfo.userId,
                    )
                }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "finalizeDragToDesktop taskId=%d deskId=%d userId=%d",
            taskInfo.taskId,
            deskId,
            taskInfo.userId,
        )
        val wct = WindowContainerTransaction()
        exitSplitIfApplicable(wct, taskInfo)
        val runOnTransitStart =
            moveRunningTaskToDeskAndActivate(
                task = taskInfo,
                deskId = deskId,
                wct = wct,
                transitionSource = DesktopModeTransitionSource.TASK_DRAG,
            )
        val transition = dragToDesktopTransitionHandler.finishDragToDesktopTransition(wct)
        // Replaced by |IDesktopTaskListener#onActiveDeskChanged|.
        if (!desktopState.enableMultipleDesktops) {
            desktopRemoteListener.onEnterDesktopModeTransitionStarted(
                DRAG_TO_DESKTOP_FINISH_ANIM_DURATION_MS.toInt()
            )
        }
        if (transition != null) {
            runOnTransitStart.invoke(transition)
        } else {
            latencyTracker.onActionCancel(LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG)
        }
    }

    /**
     * Perform needed cleanup transaction once animation is complete. Bounds need to be set here
     * instead of initial wct to both avoid flicker and to have task bounds to use for the staging
     * animation.
     *
     * @param taskInfo task entering split that requires a bounds update
     */
    fun onDesktopSplitSelectChoice(taskInfo: RunningTaskInfo?) {
        if (taskInfo == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "onDesktopSplitSelectChoice: unexpectedly null taskInfo",
            )
            return
        }
        val wct = WindowContainerTransaction()
        wct.setBounds(taskInfo.token, Rect())
        shellTaskOrganizer.applyTransaction(wct)
    }

    /**
     * Notify the [DragToDesktopTransitionHandler] that the split select animation for the given
     * [taskId] has started for cases where the animation was triggered by canceling drag to desktop
     * into split.
     */
    fun onSplitSelectAnimationStarted(taskId: Int) {
        if (useMixpatcher()) {
            throw UnsupportedOperationException("Mixpatcher Desktop drag-to-split not supported.")
        }
        dragToDesktopTransitionHandler.onSplitSelectAnimationStarted(taskId)
    }

    /** Notify the [DesktopTasksController] that split selection has become active. */
    fun onSplitSelectionActive(displayId: Int) {
        val repository = userRepositories.getProfile(shellController.currentUserId)
        val activeDeskId = repository.getActiveDeskId(displayId)
        if (activeDeskId != null && activeDeskId != INVALID_DESK_ID) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "DesktopTasksController: Split selection active on display=%d, deactivating" +
                    " desk=%d",
                displayId,
                activeDeskId,
            )
            deactivateDesk(
                deskId = activeDeskId,
                userId = shellController.currentUserId,
                skipWallpaperAndHomeOrdering = true,
                exitReason = ExitReason.ENTER_SPLIT,
                skipReorder = Flags.enablePreserveDesktopZOrderOnExit(),
            )
        }
    }

    /**
     * Perform clean up of the desktop wallpaper activity if the closed window task is the last
     * active task.
     *
     * @param wct transaction to modify if the last active task is closed
     * @param displayId display id of the window that's being closed
     * @param taskInfo TaskInfo of the window that's being closed
     * @param forceKeepDesktop if true, prevents exiting desktop mode even if this is the last task
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PRIVATE)
    fun onDesktopWindowClose(
        wct: WindowContainerTransaction,
        displayId: Int,
        taskInfo: RunningTaskInfo,
        forceKeepDesktop: Boolean = false,
    ): ((IBinder) -> Unit)? {
        val taskId = taskInfo.taskId
        val userId = taskInfo.userId
        val repository = userRepositories.getProfile(userId)
        val deskId = repository.getDeskIdForTask(taskInfo.taskId)
        if (deskId == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "onDesktopWindowClose: desk not found for task: %d",
                taskId,
            )
            return null
        }
        snapController.removeTaskIfTiled(displayId, taskId)
        val exitAction =
            deskExitPolicy.getDeskExitAction(
                triggerTaskId = taskId,
                deskId = deskId,
                displayId = displayId,
                userId = userId,
                triggerSite = "onDesktopWindowClose",
                forceKeepDesk = forceKeepDesktop,
            )
        val isLastTask = deskId?.let { repository.isOnlyTaskInDesk(taskInfo.taskId, it) } ?: false
        val desktopExitRunnable =
            performDesktopExitCleanUp(
                wct = wct,
                deskId = deskId,
                displayId = displayId,
                userId = userId,
                exitAction = exitAction,
                removingLastTaskId = if (isLastTask) taskInfo.taskId else null,
                shouldEndUpAtHome = true,
                exitReason = ExitReason.TASK_FINISHED,
            )

        repository.addClosingTask(displayId = displayId, deskId = deskId, taskId = taskId)
        desktopScrimController.updateDesktopScrimIfNeeded(displayId, userId, taskId)

        val immersiveRunnable =
            if (
                !Flags.disableDesktopWindowingFullImmersive() &&
                    desktopImmersiveController.isPresent
            ) {
                desktopImmersiveController
                    .get()
                    .exitImmersiveIfApplicable(
                        wct = wct,
                        taskInfo = taskInfo,
                        reason = DesktopImmersiveController.ExitReason.CLOSED,
                    )
                    .asExit()
                    ?.runOnTransitionStart
            } else {
                null
            }
        return { transitionToken ->
            immersiveRunnable?.invoke(transitionToken)
            desktopExitRunnable?.invoke(transitionToken)
        }
    }

    /**
     * Returns the topmost task from the active desk on display [displayId] for user [userId].
     *
     * If the [excludingTaskId] parameter is not null, that task ID will never be returned --
     * instead the ID of the second topmost task from the same desk or [INVALID_TASK_ID] will be
     * returned.
     *
     * @param displayId the ID of a display.
     * @param userId the ID of a user.
     * @param excludingTaskId the ID of a task to exclude
     * @return the task ID of the topmost desktop task, or [INVALID_TASK_ID] if no task is found,
     *   minding optional omission of the task with ID [excludingTaskId].
     */
    fun getTopTask(displayId: Int, userId: Int, excludingTaskId: Int? = null): Int {
        val repository = userRepositories.getProfile(userId)
        val activeDesk = repository.getActiveDeskId(displayId) ?: return INVALID_TASK_ID
        return repository
            .getExpandedTasksIdsInDeskOrdered(activeDesk)
            .filterNot { it == excludingTaskId }
            .firstOrNull { !repository.isClosingTask(it) } ?: INVALID_TASK_ID
    }

    fun minimizeTask(taskInfo: RunningTaskInfo, minimizeReason: MinimizeReason) {
        val wct = WindowContainerTransaction()
        val taskId = taskInfo.taskId
        val displayId = taskInfo.displayId
        val userId = taskInfo.userId
        val repository = userRepositories.getProfile(userId)
        val deskId =
            repository.getDeskIdForTask(taskId)
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "minimizeTask: desk not found for task: %d",
                        taskId,
                    )
                    return
                }
        val isLastTask =
            repository.isOnlyVisibleNonClosingTaskInDesk(
                taskId = taskId,
                deskId = checkNotNull(deskId) { "Expected non-null deskId" },
                displayId = displayId,
            )
        if (!Flags.restoreTilingOnUnminimize()) {
            snapController.removeTaskIfTiled(displayId, taskId)
        }
        val isMinimizingToPip =
            (taskInfo.pictureInPictureParams?.isAutoEnterEnabled ?: false) &&
                isPipAllowedInAppOps(taskInfo)
        val isAutoEnterEnabled = (taskInfo.pictureInPictureParams?.isAutoEnterEnabled ?: false)
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "minimizeTask isMinimizingToPip=%b isAutoEnterEnabled=%b isPipAllowedInAppOps=%b",
            isMinimizingToPip,
            isAutoEnterEnabled,
            isPipAllowedInAppOps(taskInfo),
        )
        // If task is going to PiP, start a PiP transition instead of a minimize transition
        if (isMinimizingToPip) {
            val requestInfo =
                TransitionRequestInfo(
                    TRANSIT_PIP,
                    /* triggerTask= */ null,
                    taskInfo,
                    /* remoteTransition= */ null,
                    /* displayChange= */ null,
                    /* flags= */ 0,
                )
            val requestRes =
                transitions.dispatchRequest(SYNTHETIC_TRANSITION, requestInfo, /* skip= */ null)
            requestRes?.mWct?.let { wct.merge(it, true) }

            // In multi-activity case, we either explicitly minimize the parent task, or reorder the
            // parent task to the back so that it is not brought to the front and shown when the
            // child task breaks off into PiP.
            val isMultiActivityPip = taskInfo.numActivities > 1
            var minimizeMultiActivityRunnable: RunOnTransitStart? = null
            if (isMultiActivityPip) {
                minimizeMultiActivityRunnable =
                    minimizeMultiActivityPipTask(wct = wct, deskId = deskId, task = taskInfo)
            }
            desktopModeUiEventLogger.log(
                taskInfo,
                DesktopUiEventEnum.DESKTOP_WINDOWING_MINIMIZE_TO_PIP,
            )
            val transition = freeformTaskTransitionStarter.startPipTransition(wct)
            minimizeMultiActivityRunnable?.invoke(transition)
        } else {
            // Notify immersive handler as it might need to exit immersive state.
            val exitResult =
                if (
                    !Flags.disableDesktopWindowingFullImmersive() &&
                        desktopImmersiveController.isPresent
                ) {
                    desktopImmersiveController
                        .get()
                        .exitImmersiveIfApplicable(
                            wct = wct,
                            taskInfo = taskInfo,
                            reason = DesktopImmersiveController.ExitReason.MINIMIZED,
                        )
                } else {
                    null
                }
            desksOrganizer.minimizeTask(
                wct = wct,
                deskId = checkNotNull(deskId) { "Expected non-null deskId" },
                task = taskInfo,
            )
            val transition =
                freeformTaskTransitionStarter.startMinimizedModeTransition(wct, taskId, isLastTask)
            desktopTasksLimiter.ifPresent {
                it.addPendingMinimizeChange(
                    transition = transition,
                    displayId = displayId,
                    taskIds = listOf(taskId),
                    minimizeReason = minimizeReason,
                )
            }
            exitResult?.asExit()?.runOnTransitionStart?.invoke(transition)
        }
        desktopScrimController.updateDesktopScrimIfNeeded(displayId, userId, taskId)
    }

    /**
     * Called when a multi-activity PiP task needs to be minimized.
     *
     * @param wct WindowContainerTransaction that will apply minimization changes
     * @param deskId desk id that the multi-activity PiP is in
     * @param taskInfo of the task that is entering PiP
     * @return RunOnTransitStart runnable to be invoked after the transition has been started
     */
    fun minimizeMultiActivityPipTask(
        wct: WindowContainerTransaction,
        deskId: Int?,
        task: RunningTaskInfo,
    ): RunOnTransitStart {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "minimizeMultiActivityPipTask taskId=%d deskId=%d displayId=%d",
            task.taskId,
            deskId,
            task.displayId,
        )
        desksOrganizer.minimizeTask(
            wct = wct,
            deskId = checkNotNull(deskId) { "Expected non-null deskId" },
            task = task,
        )
        return RunOnTransitStart { transition ->
            desktopTasksLimiter.ifPresent {
                it.addPendingMinimizeChange(
                    transition = transition,
                    displayId = task.displayId,
                    taskIds = listOf(task.taskId),
                    minimizeReason = MinimizeReason.MULTI_ACTIVITY_PIP,
                )
            }
        }
    }

    private fun handleHideAndRemove(
        wct: WindowContainerTransaction,
        task: RunningTaskInfo,
    ): Boolean {
        if (task.windowingMode == WINDOWING_MODE_FULLSCREEN) {
            wct.reorder(task.token, /* toTop */ false)
            return true
        }

        val taskId = task.taskId
        val tdaInfo =
            rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(task.displayId)
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "hideAndRemove(taskId=%d): TDA not found for Display#%d, " +
                            "fall back to explicit removal",
                        taskId,
                        task.displayId,
                    )
                    return false
                }

        // We always send to back the closing task as an orphaned freeform task so that we don't
        // collide with the potential desk removal based on the desk policy's return value.
        wct.reparent(task.token, tdaInfo.token, /* onTop= */ false)
        wct.setWindowingMode(task.token, WINDOWING_MODE_FREEFORM)
        return true
    }

    /** The result of closing a task. */
    enum class CloseTaskResult {
        // Did not close task because the device is in lock task mode.
        NOT_CLOSED_TASK_LOCKED,
        // Did not close task because the task cannot enter desktop mode, implying the task cannot
        // be closed via the desktop mode decoration.
        NOT_CLOSED_DISABLED_DESKTOP_ENTRY,
        // Did not close task because the task is minimized.
        NOT_CLOSED_MINIMIZED,
        // Did not close task because the split screen divider is currently flinging, implying the
        // split screen is in the intermediate state.
        NOT_CLOSED_DIVIDER_FLINGING,
        // Did not close task because the task is in split screen but the task at the other side is
        // not found, implying the split screen is in the intermediate state.
        NOT_CLOSED_NO_OTHER_TASK,
        // Did not close task, because the task has unexpected properties, thus we don't know what
        // the task is.
        NOT_CLOSED_UNKNOWN_TASK,
        // Close request is sent to SplitScreenController.
        CLOSE_REQUESTED_SPLIT_SCREEN,
        // Closed task in fullscreen
        CLOSED_FULLSCREEN,
        // Closed task in desktop mode
        CLOSED_DESKTOP;

        /** Returns whether the task was closed or requested to close in splitscreen. */
        val isClosed: Boolean
            get() =
                when (this) {
                    CLOSED_DESKTOP,
                    CLOSED_FULLSCREEN,
                    CLOSE_REQUESTED_SPLIT_SCREEN -> true
                    NOT_CLOSED_TASK_LOCKED,
                    NOT_CLOSED_DISABLED_DESKTOP_ENTRY,
                    NOT_CLOSED_MINIMIZED,
                    NOT_CLOSED_DIVIDER_FLINGING,
                    NOT_CLOSED_NO_OTHER_TASK,
                    NOT_CLOSED_UNKNOWN_TASK -> false
                }
    }

    /**
     * Closes a task.
     *
     * If the method returns CloseTaskResult values having the 'CLOSED_' prefix, the task is closed.
     * If it returns CLOSE_REQUESTED_SPLIT_SCREEN, SplitScreenController determined if it closed the
     * task. Otherwise, the method should be no-op.
     */
    fun closeTask(task: RunningTaskInfo, forceKeepDesktop: Boolean = false): CloseTaskResult {
        val taskId = task.taskId
        if (lockTaskChangeListener.isTaskLocked) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "closeTask(taskId=%d): %s",
                taskId,
                CloseTaskResult.NOT_CLOSED_TASK_LOCKED,
            )
            return CloseTaskResult.NOT_CLOSED_TASK_LOCKED
        }
        val checkCloseTaskPolicy = Flags.enableCloseTaskPolicyCheckBugfix()
        if (!checkCloseTaskPolicy && splitScreenController.isTaskInSplitScreen(taskId)) {
            splitScreenController.closeTask(taskId)
            ProtoLog.i(
                WM_SHELL_DESKTOP_MODE,
                "closeTask(taskId=%d): %s",
                taskId,
                CloseTaskResult.CLOSE_REQUESTED_SPLIT_SCREEN,
            )
            return CloseTaskResult.CLOSE_REQUESTED_SPLIT_SCREEN
        }
        if (isDesktopTask(task)) {
            // TODO: b/445825181 - Remove this check once minimized tasks never get focused.
            if (userRepositories.getProfile(task.userId).isMinimizedTask(task.taskId)) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "closeTask(taskId=%d): %s",
                    taskId,
                    CloseTaskResult.NOT_CLOSED_MINIMIZED,
                )
                return CloseTaskResult.NOT_CLOSED_MINIMIZED
            }
            val wct = WindowContainerTransaction()
            val useHideAndRemove = Flags.desktopHideAndRemove() && handleHideAndRemove(wct, task)
            val runOnTransitionStart =
                onDesktopWindowClose(wct, task.displayId, task, forceKeepDesktop)
            if (!useHideAndRemove) {
                wct.removeTask(task.token)
            }
            val transition =
                freeformTaskTransitionStarter.startRemoveTransition(
                    wct,
                    taskId,
                    task.token,
                    useHideAndRemove,
                )
            if (transition != null && runOnTransitionStart != null) {
                runOnTransitionStart.invoke(transition)
            }
            ProtoLog.i(
                WM_SHELL_DESKTOP_MODE,
                "closeTask(taskId=%d): %s",
                taskId,
                CloseTaskResult.CLOSED_DESKTOP,
            )
            return CloseTaskResult.CLOSED_DESKTOP
        }
        if (checkCloseTaskPolicy) {
            // Avoid closing non-desktop tasks that cannot enter desktop mode.
            if (desktopModeCompatPolicy.shouldDisableDesktopEntryPoints(task)) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "closeTask(taskId=%d): %s",
                    taskId,
                    CloseTaskResult.NOT_CLOSED_DISABLED_DESKTOP_ENTRY,
                )
                return CloseTaskResult.NOT_CLOSED_DISABLED_DESKTOP_ENTRY
            }
            if (splitScreenController.isTaskInSplitScreen(taskId)) {
                splitScreenController.closeTask(taskId)
                ProtoLog.i(
                    WM_SHELL_DESKTOP_MODE,
                    "closeTask(taskId=%d): %s",
                    taskId,
                    CloseTaskResult.CLOSE_REQUESTED_SPLIT_SCREEN,
                )
                return CloseTaskResult.CLOSE_REQUESTED_SPLIT_SCREEN
            }
        }
        if (task.windowingMode == WINDOWING_MODE_FULLSCREEN) {
            val wct = WindowContainerTransaction()
            val useHideAndRemove = Flags.desktopHideAndRemove() && handleHideAndRemove(wct, task)
            if (!useHideAndRemove) {
                wct.removeTask(task.token)
                transitions.startTransition(TRANSIT_CLOSE, wct, /* handler= */ null)
            } else {
                fullscreenHideAndRemoveTransitionHandler.startHideAndRemoveTransition(
                    wct,
                    taskId,
                    task.token,
                )
            }
            ProtoLog.i(
                WM_SHELL_DESKTOP_MODE,
                "closeTask(taskId=%d): hideAndRemove=%b %s",
                taskId,
                useHideAndRemove,
                CloseTaskResult.CLOSED_FULLSCREEN,
            )
            return CloseTaskResult.CLOSED_FULLSCREEN
        }
        ProtoLog.w(
            WM_SHELL_DESKTOP_MODE,
            "closeTask(taskId=%d): %s",
            taskId,
            CloseTaskResult.NOT_CLOSED_UNKNOWN_TASK,
        )
        return CloseTaskResult.NOT_CLOSED_UNKNOWN_TASK
    }

    /** Checks whether the given [taskInfo] is allowed to enter PiP in AppOps. */
    private fun isPipAllowedInAppOps(taskInfo: RunningTaskInfo): Boolean {
        val packageName =
            taskInfo.baseActivity?.packageName
                ?: taskInfo.topActivity?.packageName
                ?: taskInfo.origActivity?.packageName
                ?: taskInfo.realActivity?.packageName
                ?: return false

        val appOpsManager =
            checkNotNull(context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager)
        try {
            val appInfo =
                context.packageManager.getApplicationInfoAsUser(
                    packageName,
                    /* flags= */ 0,
                    taskInfo.userId,
                )
            return appOpsManager.checkOpNoThrow(
                AppOpsManager.OP_PICTURE_IN_PICTURE,
                appInfo.uid,
                packageName,
            ) == AppOpsManager.MODE_ALLOWED
        } catch (_: PackageManager.NameNotFoundException) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "isPipAllowedInAppOps: Failed to find applicationInfo for packageName=%s " +
                    "and userId=%d",
                packageName,
                taskInfo.userId,
            )
        }
        return false
    }

    /** Move or launch a task with given [taskId] to fullscreen */
    @JvmOverloads
    fun moveToFullscreen(
        taskId: Int,
        transitionSource: DesktopModeTransitionSource,
        remoteTransition: RemoteTransition? = null,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveToFullscreen taskId=%d transitionSource=%s remoteTransition=%s",
            taskId,
            transitionSource,
            remoteTransition,
        )
        val taskInfo: TaskInfo? =
            shellTaskOrganizer.getRunningTaskInfo(taskId)
                ?: recentTasksController?.findTaskInBackground(taskId)
        taskInfo?.let { task ->
            snapController.removeTaskIfTiled(task.displayId, taskId)
            moveToFullscreenWithAnimation(
                task,
                task.positionInParent,
                transitionSource,
                remoteTransition,
            )
        }
    }

    /** Enter fullscreen by moving the focused freeform task in given `displayId` to fullscreen. */
    fun enterFullscreen(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        transitionSource: DesktopModeTransitionSource,
    ) {
        getFocusedDesktopTask(displayId = displayId, userId = userId)?.let {
            moveDesktopTaskToFullscreen(it, displayId, transitionSource)
        }
    }

    private fun exitSplitIfApplicable(wct: WindowContainerTransaction, taskInfo: RunningTaskInfo) {
        if (splitScreenController.isTaskInSplitScreen(taskInfo.taskId)) {
            splitScreenController.prepareExitSplitScreen(
                wct,
                splitScreenController.getStageOfTask(taskInfo.taskId),
                EXIT_REASON_DESKTOP_MODE,
            )
        }
    }

    /**
     * The second part of the animated drag to desktop transition, called after
     * [startDragToDesktop].
     */
    fun cancelDragToDesktop(task: RunningTaskInfo) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "cancelDragToDesktop taskId=%d", task.taskId)
        if (useMixpatcher()) {
            throw IllegalStateException("Use dragToWherever calls with mixpatcher")
        }
        val cancelState =
            if (splitScreenController.isTaskInSplitScreen(task.taskId)) {
                DragToDesktopTransitionHandler.CancelState.CANCEL_SPLIT_TO_FULLSCREEN
            } else {
                DragToDesktopTransitionHandler.CancelState.STANDARD_CANCEL
            }
        dragToDesktopTransitionHandler.cancelDragToDesktopTransition(cancelState)
    }

    private fun moveToFullscreenWithAnimation(
        task: TaskInfo,
        position: Point,
        transitionSource: DesktopModeTransitionSource,
        remoteTransition: RemoteTransition? = null,
    ) {
        val displayId =
            when {
                // May be invalid when the task info of a recent (non-running task).
                task.displayId != INVALID_DISPLAY -> task.displayId
                focusTransitionObserver.globallyFocusedDisplayId != INVALID_DISPLAY ->
                    focusTransitionObserver.globallyFocusedDisplayId
                else -> DEFAULT_DISPLAY
            }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveToFullscreenWithAnimation taskId=%d displayId=%d source=%s remoteTransition=%s",
            task.taskId,
            displayId,
            transitionSource,
            remoteTransition,
        )
        val wct = WindowContainerTransaction()

        // When a task is background, update wct to start task.
        if (shellTaskOrganizer.getRunningTaskInfo(task.taskId) == null && task is RecentTaskInfo) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "moveToFullscreenWithAnimation taskId=%d is in background, adding start WCT",
                task.taskId,
            )
            wct.startTask(
                task.taskId,
                // TODO(b/400817258): Use ActivityOptions Utils when available.
                ActivityOptions.makeBasic()
                    .apply {
                        launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                        launchDisplayId = displayId
                        pendingIntentBackgroundActivityStartMode =
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    }
                    .toBundle(),
            )
        }
        // Don't force exit desktop if the moving task is transparent and exempt as these tasks are
        // allowed to open on top of an active desk. This task will become the top transparent task
        // in desk, see
        // {@link com.android.wm.shell.desktopmode.data.TopTransparentFullscreenTaskData}.
        val isTransparentExemptTask =
            desktopModeCompatPolicy.isTransparentTask(task) &&
                desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task)
        val exitAction =
            getDeskExitAction(
                triggerTaskId = task.taskId,
                displayId = displayId,
                userId = task.userId,
                triggerSite = "moveToFullscreenWithAnimation",
                forceExitDesktop = !isTransparentExemptTask,
            )
        val deactivationRunnable = addMoveToFullscreenChanges(wct, task, exitAction, displayId)

        // If we are moving a freeform task to fullscreen and exiting desktop, put the home task
        // under the fullscreen task. A top transparent exempt task will not exit desktop so don't
        // move home task underneath to keep active desk visible.
        if (!isDesktopFirstLegacy(displayId) && !isTransparentExemptTask) {
            moveHomeTaskToTop(displayId, wct)
            wct.reorder(task.token, /* onTop= */ true)
        }

        val transition =
            if (remoteTransition != null) {
                val transitionType = getToFrontTransitionTypeOrNone(remoteTransition)
                val remoteTransitionHandler =
                    OneShotRemoteHandler(mainExecutor, transitions.leashManager, remoteTransition)
                transitions.startTransition(transitionType, wct, remoteTransitionHandler).also {
                    remoteTransitionHandler.setTransition(it)
                }
            } else {
                // If a task is not a desktop task, then use a slide animation to move to it.
                // Otherwise expand the existing desktop task.
                val repository = userRepositories.getProfile(task.userId)
                if (
                    Flags.enableAltTabDeskSwitchAnimationsInShell() &&
                        !repository.isActiveTask(task.taskId)
                ) {
                    val moveToFullscreenTransition =
                        transitions.startTransition(
                            TRANSIT_TO_FRONT,
                            wct,
                            desktopMixedTransitionHandler,
                        )
                    desktopMixedTransitionHandler.addPendingMixedTransition(
                        PendingMixedTransition.SlideFromDeskToFullscreen(moveToFullscreenTransition)
                    )
                    moveToFullscreenTransition
                } else {
                    exitDesktopTaskTransitionHandler.startTransition(
                        transitionSource,
                        wct,
                        position,
                        mOnAnimationFinishedCallback,
                        // Pass callback to synchronize visual indicator release/hide with the start
                        // of the custom exit animation to prevent visual flashing
                        { taskId, tx -> indicatorController.onDragEnd(taskId, tx) },
                    )
                }
            }
        deactivationRunnable?.invoke(transition)
    }

    /**
     * Move a task to the front, using [remoteTransition].
     *
     * Note: beyond moving a task to the front, this method will minimize a task if we reach the
     * Desktop task limit, so [remoteTransition] should also handle any such minimize change.
     */
    @JvmOverloads
    fun moveTaskToFront(
        taskId: Int,
        userId: Int = shellController.currentUserId,
        remoteTransition: RemoteTransition? = null,
        unminimizeReason: UnminimizeReason,
    ) {
        var task = shellTaskOrganizer.getRunningTaskInfo(taskId)
        if (task == null) {
            moveBackgroundTaskToFront(
                taskId = taskId,
                userId = userId,
                remoteTransition = remoteTransition,
                unminimizeReason = unminimizeReason,
            )
            task = shellTaskOrganizer.getRunningTaskInfo(taskId)
        } else {
            moveTaskToFront(task, remoteTransition, unminimizeReason)
        }
    }

    /**
     * Launch a background task in desktop. Note that this should be used when we are already in
     * desktop. If outside of desktop and want to move a background task to desk#n, use
     * [moveBackgroundTaskToDeskAndActivate] instead.
     */
    private fun moveBackgroundTaskToFront(
        taskId: Int,
        userId: Int,
        remoteTransition: RemoteTransition?,
        unminimizeReason: UnminimizeReason,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveBackgroundTaskToFront taskId=%d unminimizeReason=%s",
            taskId,
            unminimizeReason,
        )
        val repository = userRepositories.getProfile(userId)
        val wct = WindowContainerTransaction()
        val deskIdForTask = repository.getDeskIdForTask(taskId)
        val deskId =
            if (deskIdForTask != null) {
                deskIdForTask
            } else {
                val task = recentTasksController?.findTaskInBackground(taskId)
                val displayId = getDisplayIdForTaskOrDefault(task)
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "background taskId=%d did not have desk associated, " +
                        "using default desk of displayId=%d",
                    taskId,
                    displayId,
                )
                getOrCreateDefaultDeskId(displayId, userId) ?: return
            }
        val displayId =
            if (ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue) repository.getDisplayForDesk(deskId)
            else DEFAULT_DISPLAY
        val options =
            ActivityOptions.makeBasic().apply {
                launchWindowingMode = WINDOWING_MODE_FREEFORM
                launchDisplayId = displayId
            }
        wct.startTask(taskId, options.toBundle())
        startLaunchTransition(
            TRANSIT_OPEN,
            wct,
            taskId,
            deskId = deskId,
            displayId = displayId,
            userId = userId,
            remoteTransition = remoteTransition,
            unminimizeReason = unminimizeReason,
            requestedTaskBounds = options.getLaunchBounds(),
            flexibleLaunchSize = options.getFlexibleLaunchSize(),
        )
    }

    /**
     * Move a task to the front.
     *
     * Note: beyond moving a task to the front, this method will minimize a task if we reach the
     * Desktop task limit.
     */
    fun moveTaskToFront(taskInfo: RunningTaskInfo) {
        moveTaskToFront(taskInfo = taskInfo, remoteTransition = null)
    }

    /**
     * Move a task to the front, using [remoteTransition].
     *
     * Note: beyond moving a task to the front, this method will minimize a task if we reach the
     * Desktop task limit, so [remoteTransition] should also handle any such minimize change.
     */
    fun moveTaskToFront(
        taskInfo: RunningTaskInfo,
        remoteTransition: RemoteTransition? = null,
        unminimizeReason: UnminimizeReason = UnminimizeReason.UNKNOWN,
    ) {
        val repository = userRepositories.getProfile(taskInfo.userId)
        val deskId = repository.getDeskIdForTask(taskInfo.taskId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveTaskToFront taskId=%d deskId=%s",
            taskInfo.taskId,
            deskId?.toString(),
        )
        val wct = WindowContainerTransaction()
        if (addMoveTaskToFrontChanges(wct = wct, deskId = deskId, taskInfo = taskInfo)) {
            return
        }
        startLaunchTransition(
            transitionType = TRANSIT_TO_FRONT,
            wct = wct,
            launchingTaskId = taskInfo.taskId,
            remoteTransition = remoteTransition,
            deskId = deskId,
            displayId = taskInfo.displayId,
            userId = taskInfo.userId,
            unminimizeReason = unminimizeReason,
        )
    }

    /**
     * Applies the necessary [wct] changes to move [taskInfo] to front.
     *
     * @return true if the transition was handled by the tiling manager, false otherwise.
     */
    fun addMoveTaskToFrontChanges(
        wct: WindowContainerTransaction,
        deskId: Int?,
        taskInfo: RunningTaskInfo,
    ): Boolean {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addMoveTaskToFrontChanges taskId=%d deskId=%s",
            taskInfo.taskId,
            deskId?.toString(),
        )
        // TODO(b/524089998): Move transition logic out of this builder method to align with the
        //  convention of returning void or a runnable.
        // If a task is tiled, another task should be brought to foreground with it so let
        // tiling controller handle the request.
        if (snapController.moveTaskToFrontIfTiled(taskInfo)) {
            return true
        }
        if (deskId == null) {
            // Not a desktop task, just move to the front.
            wct.reorder(taskInfo.token, /* onTop= */ true, /* includingParents= */ true)
        } else {
            // A desktop task with multiple desks enabled, reorder it within its desk.
            desksOrganizer.reorderTaskToFront(wct, deskId, taskInfo)
        }
        return false
    }

    /**
     * Starts a launch transition with [transitionType] using [wct].
     *
     * @param transitionType the type of transition to start.
     * @param wct the wct to use in the transition, which may already container changes.
     * @param launchingTaskId the id of task launching, may be null if starting the task through an
     *   intent in the [wct].
     * @param remoteTransition the remote transition associated with this transition start.
     * @param deskId may be null if the launching task isn't launching into a desk, such as when
     *   fullscreen or split tasks are just moved to front or launching through the intent.
     * @param displayId the display in which the launch is happening.
     * @param unminimizeReason the reason to unminimize.
     * @param requestedTaskBounds the requested task bounds for the launching task. May be null.
     * @param flexibleLaunchSize if the requested task bounds can be overridden by core.
     */
    @VisibleForTesting
    fun startLaunchTransition(
        transitionType: Int,
        wct: WindowContainerTransaction,
        launchingTaskId: Int?,
        remoteTransition: RemoteTransition? = null,
        deskId: Int?,
        displayId: Int,
        userId: Int,
        unminimizeReason: UnminimizeReason = UnminimizeReason.UNKNOWN,
        dragEvent: DragEvent? = null,
        requestedTaskBounds: Rect? = null,
        flexibleLaunchSize: Boolean = false,
    ): IBinder {
        snapController.onTaskLaunchStarted()
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "startLaunchTransition type=%s launchingTaskId=%d deskId=%d displayId=%d" +
                " requestedTaskBounds=%s flexibleLaunchSize=%b",
            transitTypeToString(transitionType),
            launchingTaskId ?: INVALID_TASK_ID,
            deskId ?: INVALID_DESK_ID,
            displayId,
            requestedTaskBounds,
            flexibleLaunchSize,
        )
        val repository = userRepositories.getProfile(userId)
        // TODO: b/397619806 - Consolidate sharable logic with [handleFreeformTaskLaunch].
        val preLaunchWct = WindowContainerTransaction()
        val exitImmersiveResult =
            if (
                !Flags.disableDesktopWindowingFullImmersive() &&
                    desktopImmersiveController.isPresent
            ) {
                desktopImmersiveController
                    .get()
                    .exitImmersiveIfApplicable(
                        wct = preLaunchWct,
                        displayId = displayId,
                        excludeTaskId = launchingTaskId,
                        reason = DesktopImmersiveController.ExitReason.TASK_LAUNCH,
                    )
            } else {
                null
            }
        var activationRunOnTransitStart: RunOnTransitStart? = null
        var deactivationRunOnTransitStart: RunOnTransitStart? = null
        val activeDeskId = repository.getActiveDeskId(displayId)
        val isRequestedDeskActive = deskId != null && deskId == activeDeskId
        val shouldActivateDesk = deskId != null && !isRequestedDeskActive
        val isNonDeskLaunch = deskId == null // task not launching into a desk.
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "startLaunchTransition, activeDesk=%d, isRequestedDeskActive=%b, " +
                "shouldActivateDesk=%b, isNonDeskLaunch=%b",
            activeDeskId,
            isRequestedDeskActive,
            shouldActivateDesk,
            isNonDeskLaunch,
        )
        when {
            isRequestedDeskActive && !Flags.inactiveDesktopReparentTransitionFix() -> {
                // Even though the desk is already active, we still need to bring it to front in
                // case it was previously sent to back due to it being empty.
                desksOrganizer.activateDesk(preLaunchWct, deskId)
            }
            shouldActivateDesk -> {
                // TODO: b/391485148 - pass in the launching task here to apply task-limit policy,
                //  but make sure to not do it twice since it is also done at the start of this
                //  function.
                activationRunOnTransitStart =
                    addDeskActivationChanges(
                        deskId =
                            checkNotNull(deskId) { "Desk id must be non-null when activating" },
                        wct = preLaunchWct,
                        userId = userId,
                        enterReason = EnterReason.APP_FREEFORM_INTENT,
                        isDeskSwitch = repository.isAnyDeskActive(displayId),
                    )
                // Replaced by |IDesktopTaskListener#onActiveDeskChanged|.
                if (!desktopState.enableMultipleDesktops) {
                    desktopRemoteListener.onEnterDesktopModeTransitionStarted(
                        desktopAnimationConfiguration.getToDesktopDuration(displayId).toInt()
                    )
                }
            }
            isNonDeskLaunch &&
                activeDeskId != null &&
                Flags.checkDesktopExemptionsBeforeLaunchIntent() -> {
                deactivationRunOnTransitStart =
                    performDesktopExitCleanUp(
                        wct = preLaunchWct,
                        deskId = activeDeskId,
                        displayId = displayId,
                        userId = userId,
                        exitAction =
                            deskExitPolicy.getDeskExitAction(
                                triggerTaskId = launchingTaskId,
                                deskId = activeDeskId,
                                displayId = displayId,
                                userId = userId,
                                triggerSite = "startLaunchTransition",
                                forceExitDesktop = true,
                            ),
                        removingLastTaskId = null,
                        shouldEndUpAtHome = false,
                        exitReason = ExitReason.FULLSCREEN_LAUNCH,
                        skipReorder = Flags.enablePreserveDesktopZOrderOnExit(),
                    )
            }
        }

        val pipTaskInfo = pipTransitionState.getOrNull()?.pipTaskInfo
        val pipTaskComponent = pipTaskInfo?.baseIntent?.component
        // If a task was previously in PiP and is being launched in freeform in Desktop mode,
        // return early to let PipScheduler handle exiting PiP via expand in Shell.
        if (pipTaskInfo != null && pipTaskComponent != null) {
            for (op in wct.hierarchyOps) {
                if (
                    op.type == HIERARCHY_OP_TYPE_PENDING_INTENT &&
                        op.pendingIntent?.intent?.component == pipTaskComponent
                ) {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "Scheduling exit PiP via expand on app launch for %s",
                        pipTaskComponent,
                    )
                    mPipScheduler.scheduleExitPipViaExpand(/* wasVisible= */ true, displayId)
                    return Binder()
                }
            }
        }

        // Remove top transparent fullscreen task if needed.
        val closingTopTransparentTaskId = deskId?.let {
            closeTopTransparentFullscreenTask(
                wct = preLaunchWct,
                deskId = it,
                launchingTaskId = launchingTaskId,
                userId = userId,
            )
        }
        val isPeeking = desktopHomeScreenPeekController.isPeeking(displayId)
        if (isPeeking) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "startLaunchTransition: is peeking home screen, adding unpeek to wct",
            )
            desktopHomeScreenPeekController.addUnpeekToWct(preLaunchWct, displayId = displayId)
        }

        // Pre-launch operations (desk activation, deactivation, unpeek, etc.) must be handled
        // before app launch-related transactions.
        preLaunchWct.merge(wct, /* transfer= */ true)
        val launchTransaction = preLaunchWct
        val t =
            // If a desk is active and we are activating a new desk, start switch desk transition.
            if (repository.isAnyDeskActive(displayId) && shouldActivateDesk) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "startLaunchTransition, startSwitchDeskTransition, active desk=%d",
                    repository.getActiveDeskId(displayId),
                )
                desktopMixedTransitionHandler.startSwitchDeskTransition(
                    transitionType = transitionType,
                    wct = launchTransaction,
                    isPeeking = isPeeking,
                )
            } else if (remoteTransition == null) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "startLaunchTransition -- no remoteTransition -- wct = %s",
                    launchTransaction,
                )
                desktopMixedTransitionHandler.startLaunchTransition(
                    transitionType = transitionType,
                    wct = launchTransaction,
                    taskId = launchingTaskId,
                    closingTopTransparentTaskId = closingTopTransparentTaskId,
                    exitingImmersiveTask = exitImmersiveResult?.asExit()?.exitingTask,
                    dragEvent = dragEvent,
                )
            } else {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "startLaunchTransition, using OneShotRemoteHandler",
                )
                // TODO(b/412761429): Move OneShotRemoteHandler call to within
                //  DesktopMixedTransitionHandler.
                val remoteTransitionHandler =
                    OneShotRemoteHandler(mainExecutor, transitions.leashManager, remoteTransition)
                transitions
                    .startTransition(transitionType, launchTransaction, remoteTransitionHandler)
                    .also { remoteTransitionHandler.setTransition(it) }
            }
        if (desktopHomeScreenPeekController.isPeeking(displayId)) {
            desktopHomeScreenPeekController.markTransition(
                t,
                isPeek = false,
                displayIds = setOf(displayId),
            )
        }
        if (deskId != null) {
            addPendingTaskLimitTransition(t, deskId, launchingTaskId)

            // Update desktop scrim if the task bounds after launch can be predicted. This does not
            // cover all scenarios, but addresses issues like b/489912400.
            if (!flexibleLaunchSize) {
                val finalTaskBounds =
                    if (requestedTaskBounds != null && !requestedTaskBounds.isEmpty()) {
                        requestedTaskBounds
                    } else {
                        launchingTaskId?.let { taskId ->
                            shellTaskOrganizer
                                .getRunningTaskInfo(taskId)
                                ?.configuration
                                ?.windowConfiguration
                                ?.bounds
                        }
                    }
                if (finalTaskBounds != null) {
                    desktopScrimController.updateDesktopScrimIfNeeded(
                        displayId,
                        userId,
                        excludeTaskId = launchingTaskId,
                        targetDeskId = deskId,
                        pendingTaskBounds = finalTaskBounds,
                    )
                }
            }
        }
        if (launchingTaskId != null && repository.isMinimizedTask(launchingTaskId)) {
            addPendingUnminimizeTransition(t, displayId, launchingTaskId, unminimizeReason)
        }
        activationRunOnTransitStart?.invoke(t)
        deactivationRunOnTransitStart?.invoke(t)
        exitImmersiveResult?.asExit()?.runOnTransitionStart?.invoke(t)
        return t
    }

    /**
     * Move task to the next display.
     *
     * Queries all currently known display IDs and checks if they match the predicate. The check is
     * performed in an order such that display IDs greater than the passed task's displayId are
     * considered before display IDs less than or equal to the passed task's displayID. Within each
     * of these two groups, the check is performed in ascending order.
     *
     * If a display ID matches predicate is found, re-parents the task to that display. No-op if no
     * such display is found.
     */
    fun moveToNextDisplay(
        taskId: Int,
        enterReason: EnterReason,
        predicate: (Int) -> Boolean = { true },
    ) {
        val task = shellTaskOrganizer.getRunningTaskInfo(taskId)
        if (task == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "moveToNextDisplay: taskId=%d not found", taskId)
            return
        }

        val newDisplayId =
            rootTaskDisplayAreaOrganizer.displayIds
                .sortedBy { (it - task.displayId - 1).mod(Int.MAX_VALUE) }
                .find(predicate)
        if (newDisplayId == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "moveToNextDisplay: next display not found")
            return
        }
        // moveToDisplay is no-op if newDisplayId is same with task.displayId.
        moveToDisplay(task, newDisplayId, enterReason = enterReason)
    }

    /** Move task to the next display which can host desktop tasks. */
    fun moveToNextDesktopDisplay(taskId: Int, userId: Int, enterReason: EnterReason) =
        moveToNextDisplay(taskId, enterReason) { displayId ->
            if (desktopState.isProjectedMode() && displayId == DEFAULT_DISPLAY) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "moveToNextDesktopDisplay: Moving to default display during projected mode.",
                )
                return@moveToNextDisplay true
            }
            if (!desktopState.isDesktopModeSupportedOnDisplay(displayId)) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "moveToNextDesktopDisplay: Skip displayId=%d as desktop mode is not supported.",
                    displayId,
                )
                return@moveToNextDisplay false
            }
            val focusedNonDesktopTasks =
                getFocusedNonDesktopTasks(displayId, userId).filter {
                    !DesktopWallpaperActivity.isWallpaperTask(it)
                }
            if (!focusedNonDesktopTasks.isEmpty()) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "moveToNextDesktopDisplay: Skip displayId=%d as it has focused non desktop " +
                        "tasks %s",
                    displayId,
                    focusedNonDesktopTasks.joinToString(),
                )
                return@moveToNextDisplay false
            }
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "moveToNextDesktopDisplay: Choose displayId=%d for the next display.",
                displayId,
            )
            return@moveToNextDisplay true
        }

    private fun calculateRememberedBounds(
        repository: DesktopRepository,
        componentName: ComponentName?,
        displayLayout: DisplayLayout,
        taskInfo: TaskInfo?,
    ): Rect? {
        if (!Flags.enableRememberedBounds()) {
            return null
        }
        val taskId = taskInfo?.taskId
        if (taskId != null && repository.isTaskTiled(taskId)) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "calculateRememberedBounds: Not using remembered bounds for task#%d because " +
                    "the task is tiled.",
                taskId,
            )
            return null
        }
        if (taskInfo?.leafTaskBoundsFromOptions == true) {
            // ActivityOptions have a higher priority.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "calculateRememberedBounds: Not using remembered bounds for task#%d because " +
                    "leafTaskBoundsFromOptions is true.",
                taskInfo.taskId,
            )
            return null
        }
        val packageName =
            componentName?.resolvePackageNameForRememberedBounds(
                context,
                activityTaskManager,
                taskInfo?.userId ?: shellController.currentUserId,
            ) ?: return null
        // Check if an instance of the package already exits and is visible to the user. If the
        // instance is not visible it is safe to inherit its remembered bounds as no risk of
        // overlap.
        val hasExistingVisibleInstance =
            shellTaskOrganizer.runningTasks.any {
                it.baseActivity?.packageName == packageName &&
                    it.taskId != taskInfo?.taskId &&
                    it.isVisible
            }
        // Check is the exiting instance of the package is closing (specific to trampoline
        // launches). If the existing instance is closing it is safe to inherit its remembered
        // bounds.
        val isClosingExitingInstance =
            taskInfo?.baseIntent?.let {
                it.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0 ||
                    it.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK == 0
            } ?: false
        if (hasExistingVisibleInstance && !isClosingExitingInstance) {
            // Do not use remembered bounds when another (non-trampoline) visible instance of the
            // same package is active.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "calculateRememberedBounds: Not using remembered bounds for task#%d because " +
                    "another instance of the same package (%s) is active.",
                taskInfo?.taskId ?: INVALID_TASK_ID,
                packageName,
            )
            return null
        }
        // TODO: b/477848767 - Remember only position if the task is unresizable.
        if (taskInfo?.isResizeable == false) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "calculateRememberedBounds: Not using remembered bounds for task#%d (%s) because " +
                    " the task is unresizable.",
                taskInfo.taskId,
                packageName,
            )
            return null
        }
        if (taskInfo?.appCompatTaskInfo?.hasIsExcludeCaptionInsets() == true) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "calculateRememberedBounds: Not using remembered bounds for task#%d (%s) because " +
                    " the task has isExcludeCaptionInsets.",
                taskInfo.taskId,
                packageName,
            )
            return null
        }
        val ratio = repository.getRememberedBoundsRatio(packageName) ?: return null
        val clippedRatio =
            if (
                Flags.enableClippingRememberedBoundsBugfix() &&
                    (ratio.width() > 1f || ratio.height() > 1f)
            ) {
                RectF(
                    ratio.left,
                    ratio.top,
                    ratio.left + ratio.width().coerceAtMost(1f),
                    ratio.top + ratio.height().coerceAtMost(1f),
                )
            } else {
                ratio
            }
        val stableBounds = Rect().also { displayLayout.getStableBoundsForDesktopMode(it) }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "calculateRememberedBounds: Use clippedRatio=%s (original ratio=%s) in " +
                "stableBounds=%s for %s (task#%d)",
            clippedRatio,
            ratio,
            stableBounds,
            packageName,
            taskInfo?.taskId ?: INVALID_TASK_ID,
        )
        return Rect().apply {
            left = (stableBounds.left + stableBounds.width() * clippedRatio.left).toInt()
            top = (stableBounds.top + stableBounds.height() * clippedRatio.top).toInt()
            right = (stableBounds.left + stableBounds.width() * clippedRatio.right).toInt()
            bottom = (stableBounds.top + stableBounds.height() * clippedRatio.bottom).toInt()
        }
    }

    /**
     * Start an intent through a launch transition for starting tasks whose transition does not get
     * handled by [handleRequest]
     */
    fun startLaunchIntentTransition(
        pendingIntent: PendingIntent?,
        options: Bundle?,
        displayId: Int,
        userId: Int = shellController.currentUserId,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "startLaunchIntentTransition: displayId=%d userId=%d pendingIntent=%s options=%s",
            displayId,
            userId,
            pendingIntent,
            options,
        )
        if (pendingIntent == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "startLaunchIntentTransition: pendingIntent is null")
            return
        }
        if (lockTaskChangeListener.isTaskLocked) {
            if (isAnyDeskActive(displayId)) {
                error("Device is in locked task mode, but a desk is active on displayId=$displayId")
            }
            val wct = WindowContainerTransaction()
            val ops =
                ActivityOptions.fromBundle(options ?: Bundle()).apply {
                    pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                    launchDisplayId = displayId
                }

            wct.sendPendingIntent(pendingIntent, null, ops.toBundle())
            transitions.startTransition(TRANSIT_OPEN, wct, null)
            return
        }

        val repository = userRepositories.getProfile(userId)
        val packageManager = userProfileContexts.getOrCreate(userId).packageManager
        val resolveInfo =
            if (Flags.checkDesktopExemptionsBeforeLaunchIntent()) {
                pendingIntent.intent?.let { intent ->
                    packageManager.resolveActivityAsUser(intent, /* flags= */ 0, userId)
                }
            } else {
                null
            }
        val activityInfo = resolveInfo?.activityInfo
        val launchInFullscreen =
            Flags.checkDesktopExemptionsBeforeLaunchIntent() &&
                desktopModeCompatPolicy.isPackageLaunchInFullscreen(activityInfo)
        val wct = WindowContainerTransaction()

        if (launchInFullscreen) {
            // TODO (b/544004096): do the same for other types of desktop-exemptions like
            // transparent modals.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "startLaunchIntentTransition: launching task in fullscreen mode",
            )
            val ops =
                ActivityOptions.fromBundle(options ?: Bundle()).apply {
                    pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                    launchDisplayId = displayId
                }

            wct.sendPendingIntent(pendingIntent, null, ops.toBundle())
            startLaunchTransition(
                TRANSIT_OPEN,
                wct,
                launchingTaskId = null,
                deskId = null,
                displayId = displayId,
                userId = userId,
                requestedTaskBounds = null,
                flexibleLaunchSize = false,
            )
            return
        }

        val displayLayout = displayController.getDisplayLayout(displayId) ?: return
        val componentName =
            activityInfo?.let { ComponentName(it.packageName, it.name) }
                ?: pendingIntent.intent?.resolveActivity(packageManager)
        val rememberedBounds =
            calculateRememberedBounds(
                repository,
                componentName,
                displayLayout,
                /* taskInfo= */ null,
            )
        val bounds = rememberedBounds ?: calculateDefaultDesktopTaskBounds(displayLayout)
        val deskId = getOrCreateDefaultDeskId(displayId, userId) ?: return
        val stableBounds = Rect().also { displayLayout.getStableBounds(it) }
        cascadeWindow(
            context,
            repository,
            shellTaskOrganizer,
            bounds,
            displayLayout,
            deskId,
            stableBounds,
            isRememberedBounds = rememberedBounds != null,
        )
        val ops =
            ActivityOptions.fromBundle(options ?: Bundle()).apply {
                launchWindowingMode = WINDOWING_MODE_FREEFORM
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                launchBounds = bounds
                launchDisplayId = displayId
                // Set launch bounds size as flexible so core can recalculate.
                flexibleLaunchSize = rememberedBounds == null
            }

        wct.sendPendingIntent(pendingIntent, null, ops.toBundle())
        startLaunchTransition(
            TRANSIT_OPEN,
            wct,
            launchingTaskId = null,
            deskId = deskId,
            displayId = displayId,
            userId = userId,
            requestedTaskBounds = ops.getLaunchBounds(),
            flexibleLaunchSize = ops.getFlexibleLaunchSize(),
        )
    }

    /**
     * Move [task] to display with [displayId]. When [bounds] is not null, it will be used as the
     * bounds on the new display. When [transitionHandler] is not null, it will be used instead of
     * the default [DesktopModeMoveToDisplayTransitionHandler].
     *
     * No-op if task is already on that display per [RunningTaskInfo.displayId].
     *
     * TODO: b/399411604 - split this up into smaller functions.
     */
    fun moveToDisplay(
        task: RunningTaskInfo,
        displayId: Int,
        bounds: Rect? = null,
        transitionHandler: TransitionHandler? = null,
        enterReason: EnterReason,
    ): IBinder? {
        val wct = WindowContainerTransaction()
        return addMoveToDisplayChanges(
                wct = wct,
                task = task,
                displayId = displayId,
                bounds = bounds,
                enterReason = enterReason,
            )
            ?.let { runOnTransitStart ->
                val transition =
                    if (transitionHandler === windowDragTransitionHandler) {
                        windowDragTransitionHandler.startTransition(wct, task.taskId)
                    } else {
                        transitions.startTransition(
                            TRANSIT_CHANGE,
                            wct,
                            transitionHandler ?: moveToDisplayTransitionHandler,
                        )
                    }
                runOnTransitStart.invoke(transition)
                return transition
            }
    }

    /**
     * Similar to moveToDisplay, but only adds the changes needed to wct and relies on the caller to
     * start the transition. Returns null if there should be no transitions to be started.
     */
    fun addMoveToDisplayChanges(
        wct: WindowContainerTransaction,
        task: RunningTaskInfo,
        displayId: Int,
        bounds: Rect? = null,
        enterReason: EnterReason,
    ): RunOnTransitStart? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addMoveToDisplayChanges: taskId=%d displayId=%d",
            task.taskId,
            displayId,
        )
        if (task.displayId == displayId) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "addMoveToDisplayChanges: task already on display %d",
                displayId,
            )
            return null
        }

        if (splitScreenController.isTaskInSplitScreen(task.taskId)) {
            moveSplitPairToDisplay(task, displayId)
            return null
        }

        val displayAreaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)
        if (displayAreaInfo == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "addMoveToDisplayChanges: display not found")
            return null
        }

        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val activationRunnable: RunOnTransitStart?
        val deactivationRunnable: RunOnTransitStart?
        var newBounds: Rect? = null

        if (desktopState.isProjectedMode() && displayId == DEFAULT_DISPLAY) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "addMoveToDisplayChanges: moving task to default display during projected mode",
            )
            activationRunnable = null
            val exitAction =
                getDeskExitAction(
                    triggerTaskId = task.taskId,
                    displayId = task.displayId,
                    userId = userId,
                    triggerSite = "addMoveToDisplayChanges",
                    forceExitDesktop = false,
                )
            deactivationRunnable = addMoveToFullscreenChanges(wct, task, exitAction, displayId)
        } else {
            val destinationDeskId = repository.getDefaultDeskId(displayId)
            if (destinationDeskId == null) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "addMoveToDisplayChanges: desk not found for display: %d",
                    displayId,
                )
                return null
            }
            snapController.removeTaskIfTiled(task.displayId, task.taskId)
            // TODO: b/393977830 and b/397437641 - do not assume that freeform==desktop.
            if (!task.isFreeform) {
                if (desktopModeCompatPolicy.shouldDisableDesktopEntryPoints(task)) {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "addMoveToDisplayChanges: do nothing because the desktop entry points " +
                            "should be disabled for the focused task",
                    )
                    return null
                }
                addMoveToDeskTaskChanges(wct = wct, task = task, deskId = destinationDeskId)
            } else {
                desksOrganizer.moveTaskToDesk(wct, destinationDeskId, task)
                // Only necessary to set newBounds here. For all other cases, such as moving a
                // fullscreen window, or projected mode, the moved window should be ignored during
                // the scrim effect evaluation.
                newBounds =
                    if (bounds != null) {
                        wct.setBounds(task.token, bounds)
                        bounds
                    } else {
                        applyFreeformDisplayChange(
                            wct,
                            task,
                            displayController.getDisplayLayout(displayId),
                            displayController.getDisplayLayout(task.displayId),
                            // Tiling state will be broken if it exists when a task is moved to next
                            // display.
                            DesktopTaskTilingState.NONE,
                            destinationDeskId,
                        )
                    }
            }

            activationRunnable =
                addDeskActivationChanges(
                    deskId = destinationDeskId,
                    wct = wct,
                    newTask = task,
                    pendingTaskBounds =
                        if (com.android.window.flags.Flags.desktopScrimMoveToDisplayBugfix()) {
                            newBounds
                        } else {
                            bounds
                        },
                    userId = userId,
                    enterReason = enterReason,
                )
            val sourceDisplayId = task.displayId
            val sourceDeskId = repository.getDeskIdForTask(task.taskId)
            val isLastTask =
                sourceDeskId?.let { repository.isOnlyTaskInDesk(task.taskId, it) } ?: false
            val exitAction =
                getDeskExitAction(
                    triggerTaskId = task.taskId,
                    displayId = sourceDisplayId,
                    userId = userId,
                    triggerSite = "addMoveToDisplayChanges",
                    forceExitDesktop = false,
                )
            deactivationRunnable =
                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = sourceDeskId,
                    displayId = sourceDisplayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = if (isLastTask) task.taskId else null,
                    shouldEndUpAtHome = true,
                    exitReason = ExitReason.TASK_MOVED_FROM_DESK,
                )
        }
        // Bring the destination display to top with includingParents=true, so that the
        // destination display gains the display focus, which makes the top task in the display
        // gains the global focus. This must be done after performDesktopExitCleanupIfNeeded.
        // The method launches Launcher on the source display when the last task is moved, which
        // brings the source display to the top. Calling reorder after
        // performDesktopExitCleanupIfNeeded ensures that the destination display becomes the
        // top (focused) display.
        wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
        return RunOnTransitStart { transition ->
            deactivationRunnable?.invoke(transition)
            activationRunnable?.invoke(transition)
            if (com.android.window.flags.Flags.desktopScrimMoveToDisplayBugfix()) {
                desktopScrimController.updateDesktopScrimIfNeeded(
                    task.displayId,
                    task.userId,
                    excludeTaskId = task.taskId,
                )
            }
        }
    }

    /**
     * Move split pair associated with the [task] to display with [displayId].
     *
     * No-op if task is already on that display per [RunningTaskInfo.displayId].
     */
    private fun moveSplitPairToDisplay(task: RunningTaskInfo, displayId: Int) {
        if (!ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX.isTrue) {
            return
        }

        if (!splitScreenController.isTaskInSplitScreen(task.taskId)) {
            return
        }

        val wct = WindowContainerTransaction()
        splitScreenController.multiDisplayProvider.addMoveSplitPairToDisplayChanges(
            task.displayId,
            displayId,
            wct,
            true, /* onTop */
        )
        if (wct.isEmpty) {
            return
        }

        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val activeDeskId = repository.getActiveDeskId(displayId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveSplitPairToDisplay: moving split root to displayId=%d",
            displayId,
        )

        val deactivationRunnable =
            if (activeDeskId != null) {
                // Split is being placed on top of an existing desk in the target display. Make
                // sure it is cleaned up.
                val exitAction = deskExitPolicy.getDeskExitActionForSplitDisplayMove(activeDeskId)
                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = activeDeskId,
                    displayId = displayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = null,
                    shouldEndUpAtHome = false,
                    exitReason = ExitReason.TASK_MOVED_FROM_DESK,
                    skipReorder = true,
                )
            } else {
                null
            }
        val transition = transitions.startTransition(TRANSIT_CHANGE, wct, /* handler= */ null)
        deactivationRunnable?.invoke(transition)
        return
    }

    /**
     * Quick-resizes a desktop task, toggling between a fullscreen state (represented by the stable
     * bounds) and a free floating state (either the last saved bounds if available or the default
     * bounds otherwise).
     */
    fun toggleDesktopTaskSize(
        taskInfo: RunningTaskInfo,
        interaction: ToggleTaskSizeInteraction,
        onAnimationStart: OnAnimationStartListener? = null,
    ) {
        val repository = userRepositories.getProfile(taskInfo.userId)
        val currentTaskBounds = taskInfo.configuration.windowConfiguration.bounds
        val deskId = repository.getDeskIdForTask(taskInfo.taskId)
        desktopModeEventLogger.logTaskResizingStarted(
            interaction.resizeTrigger,
            interaction.inputMethod,
            taskInfo,
            currentTaskBounds.width(),
            currentTaskBounds.height(),
            displayController,
            deskId,
        )
        val displayLayout = displayController.getDisplayLayout(taskInfo.displayId) ?: return
        val destinationBounds = Rect()
        val isMaximized = interaction.direction == ToggleTaskSizeInteraction.Direction.RESTORE
        // If the task is currently maximized, we will toggle it not to be and vice versa. This is
        // helpful to eliminate the current task from logic to calculate taskbar corner rounding.
        val willMaximize = interaction.direction == ToggleTaskSizeInteraction.Direction.MAXIMIZE
        if (isMaximized) {
            // The desktop task is at the maximized width and/or height of the stable bounds.
            // If the task's pre-maximize stable bounds were saved, toggle the task to those bounds.
            // Otherwise, toggle to the default bounds.
            val taskBoundsBeforeMaximize =
                repository.removeBoundsBeforeSnapOrMaximize(taskInfo.taskId)
            if (taskBoundsBeforeMaximize != null) {
                destinationBounds.set(taskBoundsBeforeMaximize)
            } else {
                destinationBounds.set(calculateInitialBounds(displayLayout, taskInfo))
            }
        } else {
            // Save current bounds so that task can be restored back to original bounds if necessary
            // and toggle to the stable bounds.
            snapController.removeTaskIfTiled(taskInfo.displayId, taskInfo.taskId)
            repository.saveBoundsBeforeSnapOrMaximize(taskInfo.taskId, currentTaskBounds)
            destinationBounds.set(calculateMaximizeBounds(displayLayout, taskInfo))
        }

        val shouldRestoreToSnap =
            isMaximized && isTaskTiledToHalfScreen(displayLayout, destinationBounds)

        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "willMaximize = %b", willMaximize)
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "shouldRestoreToSnap = %b", shouldRestoreToSnap)

        desktopScrimController.handleToggleTaskSize(
            willMaximize,
            taskInfo,
            shouldRestoreToSnap,
            destinationBounds,
        )
        val wct = WindowContainerTransaction().setBounds(taskInfo.token, destinationBounds)
        interaction.uiEvent?.let { uiEvent -> desktopModeUiEventLogger.log(taskInfo, uiEvent) }
        desktopModeEventLogger.logTaskResizingEnded(
            interaction.resizeTrigger,
            interaction.inputMethod,
            taskInfo,
            destinationBounds.width(),
            destinationBounds.height(),
            displayController,
            deskId,
        )
        toggleResizeDesktopTaskTransitionHandler.startTransition(
            wct,
            taskInfo.taskId,
            interaction.animationStartBounds,
            isUserResize = true,
            onAnimationStartCallback = onAnimationStart,
        )
    }

    /** Returns whether the task is currently quick-resizing (maximizing/restoring/snapping). */
    fun isToggleResizing(taskId: Int): Boolean =
        toggleResizeDesktopTaskTransitionHandler.isTransitioning(taskId)

    private fun dragToMaximizeDesktopTask(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
        currentDragBounds: Rect,
        motionEvent: MotionEvent,
    ) {
        val displayId = taskInfo.displayId
        val displayLayout = displayController.getDisplayLayout(displayId)
        if (displayLayout == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "Display %d is not found, task displayId might be stale",
                displayId,
            )
            return
        }
        if (isTaskMaximized(taskInfo, displayLayout)) {
            // Handle the case where we attempt to drag-to-maximize when already maximized: the task
            // position won't need to change but we want to animate the surface going back to the
            // maximized position.
            val containerBounds = taskInfo.configuration.windowConfiguration.bounds
            if (containerBounds != currentDragBounds) {
                returnToDragStartAnimator.start(
                    taskInfo.taskId,
                    taskSurface,
                    startBounds = currentDragBounds,
                    endBounds = containerBounds,
                )
            }
            return
        }

        toggleDesktopTaskSize(
            taskInfo,
            ToggleTaskSizeInteraction(
                direction = ToggleTaskSizeInteraction.Direction.MAXIMIZE,
                source = ToggleTaskSizeInteraction.Source.HEADER_DRAG_TO_TOP,
                inputMethod = DesktopModeEventLogger.getInputMethodFromMotionEvent(motionEvent),
                animationStartBounds = currentDragBounds,
            ),
            onAnimationStart = { taskId, tx -> indicatorController.onDragEnd(taskId, tx) },
        )
    }

    /**
     * Quick-resize to the right or left half of the stable bounds.
     *
     * @param taskInfo current task that is being snap-resized via dragging or maximize menu button
     * @param taskSurface the leash of the task being dragged
     * @param currentDragBounds current position of the task leash being dragged (or current task
     *   bounds if being snapped resize via maximize menu button)
     * @param position the portion of the screen (RIGHT or LEFT) we want to snap the task to.
     * @return True if a snap-resize layout transition is successfully started (meaning the task is
     *   newly tiled), False if a transition is not started (e.g. because the task is non-resizable,
     *   or is already snapped to the target bounds)
     */
    fun snapToHalfScreen(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl?,
        currentDragBounds: Rect,
        position: SnapPosition,
        resizeTrigger: ResizeTrigger,
        inputMethod: InputMethod,
        destinationDisplayId: Int,
        onAnimationStart: OnAnimationStartListener? = null,
    ): Boolean {
        val repository = userRepositories.getProfile(taskInfo.userId)
        val deskId = repository.getDeskIdForTask(taskInfo.taskId)
        desktopModeEventLogger.logTaskResizingStarted(
            resizeTrigger,
            inputMethod,
            taskInfo,
            currentDragBounds.width(),
            currentDragBounds.height(),
            displayController,
            deskId,
        )

        val destinationBounds = getSnapBounds(destinationDisplayId, position)
        desktopModeEventLogger.logTaskResizingEnded(
            resizeTrigger,
            inputMethod,
            taskInfo,
            destinationBounds.width(),
            destinationBounds.height(),
            displayController,
            deskId,
        )

        val previousBounds = taskInfo.configuration.windowConfiguration.bounds
        repository.saveBoundsBeforeSnapOrMaximize(taskInfo.taskId, previousBounds)

        val isTiled =
            snapController.snapToHalfScreen(
                taskInfo,
                currentDragBounds,
                position,
                destinationDisplayId,
                onAnimationStart,
            )
        desktopScrimController.handleOnSnapped(isTiled, taskInfo, position)
        return isTiled
    }

    /**
     * Handles snap resizing a [taskInfo] to [position] instantaneously, for example when the
     * [resizeTrigger] is the snap resize menu using any [motionEvent] or a keyboard shortcut.
     */
    fun handleInstantSnapResizingTask(
        taskInfo: RunningTaskInfo,
        position: SnapPosition,
        resizeTrigger: ResizeTrigger,
        inputMethod: InputMethod,
    ) {
        if (!taskInfo.isResizeable) {
            val displayContext = displayController.getDisplayContext(taskInfo.displayId) ?: context
            Toast.makeText(
                    displayContext,
                    R.string.desktop_mode_non_resizable_snap_text,
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }

        snapToHalfScreen(
            taskInfo,
            null,
            taskInfo.configuration.windowConfiguration.bounds,
            position,
            resizeTrigger,
            inputMethod,
            taskInfo.displayId,
        )
    }

    /**
     * Handles snap resizing for a task being dragged.
     *
     * @return true if the snap resizing transition was successfully started; false if snap resizing
     *   was blocked (e.g., because the task is non-resizable) and the task was animated back to its
     *   starting bounds.
     */
    @VisibleForTesting
    fun handleSnapResizingTaskOnDrag(
        taskInfo: RunningTaskInfo,
        position: SnapPosition,
        taskSurface: SurfaceControl,
        currentDragBounds: Rect,
        dragStartBounds: Rect,
        motionEvent: MotionEvent,
    ): Boolean {
        releaseVisualIndicator()
        if (!taskInfo.isResizeable) {
            interactionJankMonitor.begin(
                taskSurface,
                context,
                handler,
                CUJ_DESKTOP_MODE_SNAP_RESIZE,
                "drag_non_resizable",
            )

            // reposition non-resizable app back to its original position before being dragged
            returnToDragStartAnimator.start(
                taskInfo.taskId,
                taskSurface,
                startBounds = currentDragBounds,
                endBounds = dragStartBounds,
                doOnEnd = {
                    val displayContext =
                        displayController.getDisplayContext(taskInfo.displayId) ?: context
                    Toast.makeText(
                            displayContext,
                            R.string.desktop_mode_non_resizable_snap_text,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                },
            )
            return false
        } else {
            val resizeTrigger =
                if (position == SnapPosition.LEFT) {
                    ResizeTrigger.DRAG_LEFT
                } else {
                    ResizeTrigger.DRAG_RIGHT
                }
            interactionJankMonitor.begin(
                taskSurface,
                context,
                handler,
                CUJ_DESKTOP_MODE_SNAP_RESIZE,
                "drag_resizable",
            )
            return snapToHalfScreen(
                taskInfo,
                taskSurface,
                currentDragBounds,
                position,
                resizeTrigger,
                DesktopModeEventLogger.getInputMethodFromMotionEvent(motionEvent),
                motionEvent.displayId,
                // Synchronize visual indicator release/hide with the custom snap animation start
                onAnimationStart = { taskId, tx -> indicatorController.onDragEnd(taskId, tx) },
            )
        }
    }

    private fun getSnapBounds(displayId: Int, position: SnapPosition): Rect {
        val displayLayout = displayController.getDisplayLayout(displayId) ?: return Rect()
        return getTiledBounds(displayLayout, position)
    }

    /**
     * Get windowing move for a given `taskId`
     *
     * @return [WindowingMode] for the task or [WINDOWING_MODE_UNDEFINED] if task is not found
     */
    @WindowingMode
    fun getTaskWindowingMode(taskId: Int): Int {
        return shellTaskOrganizer.getRunningTaskInfo(taskId)?.windowingMode
            ?: WINDOWING_MODE_UNDEFINED
    }

    private fun prepareForDeskActivation(displayId: Int, wct: WindowContainerTransaction) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "prepareForDeskActivation displayId=%d shouldShowHomeBehindDesktop=%b",
            displayId,
            desktopState.shouldShowHomeBehindDesktop(displayId),
        )
        // Move home to front, ensures that we go back home when all desktop windows are closed
        moveHomeTaskToTop(displayId = displayId, wct = wct)
        if (!desktopState.shouldShowHomeBehindDesktop(displayId)) {
            // Add translucent wallpaper activity to show the wallpaper underneath.
            addWallpaperActivity(displayId, wct)
        }
    }

    private fun moveHomeTaskToTop(displayId: Int, wct: WindowContainerTransaction) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "moveHomeTaskToTop in displayId=%d", displayId)
        getHomeTask(displayId)?.let { homeTask ->
            wct.reorder(homeTask.getToken(), /* onTop= */ true)
        }
    }

    private fun removeHomeTask(wct: WindowContainerTransaction, displayId: Int) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "removeHomeTask in displayId=%d", displayId)
        getHomeTask(displayId)?.let { homeTask -> wct.removeRootTask(homeTask.getToken()) }
    }

    private fun getHomeTask(displayId: Int): RunningTaskInfo? {
        return shellTaskOrganizer.getRunningTasks(displayId).firstOrNull { task ->
            task.activityType == ACTIVITY_TYPE_HOME
        }
    }

    private fun addLaunchHomePendingIntent(
        wct: WindowContainerTransaction,
        displayId: Int,
        userId: Int,
    ) {
        // In some cases the userId of the task might be the profile(e.g. work profile). When
        // launching home we should be launching it as the user that the profile belongs to.
        val realUserId = userRepositories.getUserIdForProfile(userId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addLaunchHomePendingIntent displayId=%d userId=%d",
            displayId,
            realUserId,
        )

        homeIntentProvider.addLaunchHomePendingIntent(wct, displayId, realUserId)
    }

    private fun addWallpaperActivity(displayId: Int, wct: WindowContainerTransaction) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "addWallpaperActivity")
        // If the wallpaper activity for this display already exists, let's reorder it to top.
        val wallpaperActivityToken = desktopWallpaperActivityTokenProvider.getToken(displayId)
        if (wallpaperActivityToken != null) {
            wct.reorder(wallpaperActivityToken, /* onTop= */ true)
            return
        }
        val intent =
            Intent(context, DesktopWallpaperActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
        val options =
            ActivityOptions.makeBasic().apply {
                launchWindowingMode = WINDOWING_MODE_FULLSCREEN
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                launchDisplayId = displayId
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                /* requestCode = */ 0,
                intent,
                PendingIntent.FLAG_IMMUTABLE,
            )
        wct.sendPendingIntent(pendingIntent, intent, options.toBundle())
    }

    private fun moveWallpaperActivityToBack(wct: WindowContainerTransaction, displayId: Int) {
        desktopWallpaperActivityTokenProvider.getToken(displayId)?.let { token ->
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "moveWallpaperActivityToBack")
            wct.reorder(token, /* onTop= */ false)
        }
    }

    private fun getDeskExitAction(
        triggerTaskId: Int,
        displayId: Int,
        userId: Int,
        triggerSite: String,
        forceExitDesktop: Boolean = false,
    ): DeskExitAction {
        return deskExitPolicy.getDeskExitAction(
            triggerTaskId = triggerTaskId,
            deskId = userRepositories.getProfile(userId).getDeskIdForTask(triggerTaskId),
            displayId = displayId,
            userId = userId,
            triggerSite = triggerSite,
            forceExitDesktop = forceExitDesktop,
            forceRemoveDesk = false,
        )
    }

    private fun willExitDesktop(
        triggerTaskId: Int,
        displayId: Int,
        userId: Int,
        triggerSite: String,
        forceExitDesktop: Boolean,
    ): Boolean {
        val action =
            getDeskExitAction(
                triggerTaskId = triggerTaskId,
                displayId = displayId,
                userId = userId,
                triggerSite = triggerSite,
                forceExitDesktop = forceExitDesktop,
            )
        return action.isDeactivationAction()
    }

    private fun performDesktopExitCleanupIfNeeded(
        taskId: Int,
        deskId: Int? = null,
        displayId: Int,
        userId: Int,
        triggerSite: String,
        wct: WindowContainerTransaction,
        removingLastTaskId: Int?,
        forceToFullscreen: Boolean,
        exitReason: ExitReason,
    ): RunOnTransitStart? {
        val exitAction =
            getDeskExitAction(
                triggerTaskId = taskId,
                displayId = displayId,
                userId = userId,
                triggerSite = triggerSite,
                forceExitDesktop = forceToFullscreen,
            )
        // TODO: b/394268248 - update remaining callers to pass in a |deskId| and apply the
        //  |RunOnTransitStart| when the transition is started.
        return performDesktopExitCleanUp(
            wct = wct,
            deskId = deskId,
            displayId = displayId,
            userId = userId,
            exitAction = exitAction,
            removingLastTaskId = removingLastTaskId,
            shouldEndUpAtHome = true,
            exitReason = exitReason,
        )
    }

    /** TODO: b/394268248 - update [deskId] to be non-null. */
    fun performDesktopExitCleanUp(
        wct: WindowContainerTransaction,
        deskId: Int?,
        displayId: Int,
        userId: Int,
        exitAction: DeskExitAction,
        removingLastTaskId: Int?,
        shouldEndUpAtHome: Boolean = true,
        skipWallpaperAndHomeOrdering: Boolean = false,
        skipUpdatingExitDesktopListener: Boolean = false,
        exitReason: ExitReason,
        removeTasks: Boolean = true,
        /**
         * Whether to skip reordering the desk task to the bottom of the stack. If true, the desk
         * task will be kept directly behind a fullscreen/split task to maintain a valid
         * back-navigation target.
         */
        skipReorder: Boolean = false,
    ): RunOnTransitStart? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "performDesktopExitCleanUp deskId=%d displayId=%d userId=%d exitAction=%s " +
                "removingLastTaskId=%d shouldEndUpAtHome=%b skipWallpaperAndHomeOrdering=%b " +
                "skipUpdatingExitDesktopListener=%b exitReason=%s, removeTasks=%b " +
                "skipReorder=%b",
            deskId ?: INVALID_DESK_ID,
            displayId,
            userId,
            exitAction,
            removingLastTaskId ?: INVALID_TASK_ID,
            shouldEndUpAtHome,
            skipWallpaperAndHomeOrdering,
            skipUpdatingExitDesktopListener,
            exitReason,
            removeTasks,
            skipReorder,
        )
        if (exitAction == DeskExitAction.KEEP_ACTIVE_AND_EMPTY) return null
        if (
            !skipUpdatingExitDesktopListener &&
                // Replaced by |IDesktopTaskListener#onActiveDeskChanged|.
                !desktopState.enableMultipleDesktops
        ) {
            desktopRemoteListener.onExitDesktopModeTransitionStarted(
                FULLSCREEN_ANIMATION_DURATION,
                shouldEndUpAtHome,
            )
        }
        desktopScrimController.handleExitCleanUp(displayId, shouldEndUpAtHome, exitReason)
        val shouldHandleWallpaperAndHome =
            !skipWallpaperAndHomeOrdering && !desktopState.shouldShowHomeBehindDesktop(displayId)
        if (shouldHandleWallpaperAndHome) {
            moveWallpaperActivityToBack(wct, displayId)
            if (shouldEndUpAtHome) {
                // If the transition should end up with user going to home, launch home with a
                // pending intent.
                addLaunchHomePendingIntent(wct, displayId, userId)
            }
        }
        return when (exitAction) {
            DeskExitAction.KEEP_ACTIVE_AND_EMPTY -> {
                error("Unexpected exit action: KEEP_ACTIVE_AND_EMPTY")
            }
            DeskExitAction.DEACTIVATE_AND_REMOVE ->
                addDeskRemovalChanges(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    excludingTaskId = removingLastTaskId,
                    exitReason = exitReason,
                    removeTasks = removeTasks,
                )
            DeskExitAction.DEACTIVATE ->
                addDeskDeactivationChanges(
                    wct = wct,
                    deskId = deskId,
                    userId = userId,
                    displayId = displayId,
                    exitReason = exitReason,
                    skipReorder = skipReorder,
                )
        }
    }

    fun releaseVisualIndicator() {
        visualIndicator?.releaseVisualIndicator()
        visualIndicator = null
    }

    override fun getContext(): Context = context

    override fun getRemoteCallExecutor(): ShellExecutor = mainExecutor

    private fun taskDisplaySupportDesktopMode(triggerTask: RunningTaskInfo) =
        desktopState.isDesktopModeSupportedOnDisplay(triggerTask.displayId)

    // TODO b/457313894: this class is no longer a TransitionHandler - move this method to
    // DesktopTasksTransitionHandler.
    /** Handles transition requests related to Desktop tasks. */
    fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? {
        val userChange = request.userChange
        if (userChange != null) {
            return handleUserChangeTransitionRequest(transition, request)
        }
        // Check if we should skip handling this transition
        var reason = ""
        val triggerTask = request.triggerTask
        // Skipping early if the trigger task is null
        if (triggerTask == null) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "skipping handleRequest reason=triggerTask is null")
            return null
        }
        val windowingLayerChange = request.windowingLayerChange
        val recentsTransitionState = recentsTransitionStateTracker.forDisplay(triggerTask.displayId)
        val nonSyntheticRecentsAnimationRunning =
            recentsTransitionState != null &&
                recentsTransitionState.isRecentsTransitionAnimating() &&
                !recentsTransitionState.isSyntheticTransition()
        val isDragAndDropFullscreenTransition = taskContainsDragAndDropCookie(triggerTask)
        val shouldHandleRequest =
            when {
                !taskDisplaySupportDesktopMode(triggerTask) -> {
                    reason = "triggerTask's display doesn't support desktop mode"
                    false
                }
                nonSyntheticRecentsAnimationRunning -> {
                    reason = "non synthetic recents animation is running"
                    false
                }
                request.flags.and(WindowManager.TRANSIT_FLAG_AVOID_MOVE_TO_FRONT) != 0 -> {
                    reason = "avoid move to front flag is set"
                    false
                }
                // Don't handle request if this was a tear to fullscreen transition.
                // handleFullscreenTaskLaunch moves fullscreen intents to freeform;
                // this is an exception to the rule
                isDragAndDropFullscreenTransition -> {
                    dragAndDropFullscreenCookie = null
                    false
                }
                // Handle task closing for the last window if wallpaper is available
                shouldHandleTaskClosing(request) -> true
                // Handle task moving requests
                request.requestedLocation != null -> true
                // Handle client requests to enter/exit fullscreen mode.
                desktopFullscreenRequestHandler.shouldHandleRequest(request) -> true
                // Only handle open or to front transitions
                request.type != TRANSIT_OPEN &&
                    request.type != TRANSIT_TO_FRONT &&
                    request.type != TRANSIT_START_LOCK_TASK_MODE -> {
                    reason = "transition type not handled (${request.type})"
                    false
                }

                // Only handle standard and home tasks types.
                triggerTask.activityType != ACTIVITY_TYPE_STANDARD &&
                    triggerTask.activityType != ACTIVITY_TYPE_HOME -> {
                    reason = "activityType not handled (${triggerTask.activityType})"
                    false
                }
                // Only handle fullscreen or freeform tasks
                !triggerTask.isFullscreen && !triggerTask.isFreeform -> {
                    reason = "windowingMode not handled (${triggerTask.windowingMode})"
                    false
                }
                // Ignore windowing layer requests.
                windowingLayerChange != null -> {
                    reason = "windowing lauyer requests are handled by other handlers"
                    false
                }
                // Otherwise process it
                else -> true
            }

        if (!shouldHandleRequest) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "skipping handleRequest reason=%s", reason)
            return null
        }

        val result =
            when {
                triggerTask.activityType == ACTIVITY_TYPE_HOME ->
                    handleHomeTaskLaunch(triggerTask, transition)
                request.type == TRANSIT_START_LOCK_TASK_MODE ->
                    handleLockTask(triggerTask, transition)
                // Check if the closing task needs to be handled
                TransitionUtil.isClosingType(request.type) ->
                    handleTaskClosing(triggerTask, transition, request.type)
                // Check if the top task shouldn't be allowed to enter desktop mode
                isIncompatibleTask(triggerTask) ->
                    handleIncompatibleTaskLaunch(triggerTask, transition)
                // Check if a desktop task was requested to enter/exit fullscreen from the client.
                desktopFullscreenRequestHandler.shouldHandleRequest(request) ->
                    desktopFullscreenRequestHandler.handleRequest(transition, request)
                // Check if fullscreen task should be updated
                triggerTask.isFullscreen ->
                    handleFullscreenTaskLaunch(
                        triggerTask,
                        transition,
                        request.type,
                        request.remoteTransition,
                    )
                // Check if the request is a task move request
                request.requestedLocation != null ->
                    handleTaskLocationRequest(
                        triggerTask,
                        transition,
                        request.requestedLocation!!.displayId,
                        request.requestedLocation!!.bounds,
                    )
                // Check if freeform task should be updated
                triggerTask.isFreeform ->
                    handleFreeformTaskLaunch(triggerTask, transition, request.type)
                else -> {
                    null
                }
            }
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "handleRequest result=%s", result)
        return result
    }

    /** Whether the given [change] in the [transition] is a known desktop change. */
    fun isDesktopChange(transition: IBinder, change: Change): Boolean {
        // Only the immersive controller is currently involved in mixed transitions.
        return if (
            !Flags.disableDesktopWindowingFullImmersive() && desktopImmersiveController.isPresent
        ) {
            desktopImmersiveController.get().isImmersiveChange(transition, change)
        } else {
            false
        }
    }

    /**
     * Whether the given transition [info] will potentially include a desktop change, in which case
     * the transition should be treated as mixed so that the change is in part animated by one of
     * the desktop transition handlers.
     */
    fun shouldPlayDesktopAnimation(info: TransitionRequestInfo): Boolean {
        // Only immersive mixed transition are currently supported.
        val triggerTask = info.triggerTask ?: return false
        val userId = triggerTask.userId
        val repository = userRepositories.getProfile(userId)
        if (!repository.isAnyDeskActive(triggerTask.displayId)) {
            return false
        }
        if (!TransitionUtil.isOpeningType(info.type)) {
            return false
        }
        repository.getTaskInFullImmersiveState(displayId = triggerTask.displayId) ?: return false
        return when {
            triggerTask.isFullscreen -> {
                // Trigger fullscreen task will enter desktop, so any existing immersive task
                // should exit.
                shouldFullscreenTaskLaunchSwitchToDesktop(triggerTask, info.type)
            }
            triggerTask.isFreeform -> {
                // Trigger freeform task will enter desktop, so any existing immersive task should
                // exit.
                !shouldFreeformTaskLaunchSwitchToFullscreen(triggerTask)
            }
            else -> false
        }
    }

    /** Animate a desktop change found in a mixed transitions. */
    fun animateDesktopChange(
        transition: IBinder,
        change: Change,
        startTransaction: Transaction,
        finishTransaction: Transaction,
        finishCallback: TransitionFinishCallback,
    ) {
        if (
            Flags.disableDesktopWindowingFullImmersive() ||
                !desktopImmersiveController.isPresent ||
                !desktopImmersiveController.get().isImmersiveChange(transition, change)
        ) {
            throw IllegalStateException("Only immersive changes support desktop mixed transitions")
        }
        desktopImmersiveController
            .get()
            .animateResizeChange(change, startTransaction, finishTransaction, finishCallback)
    }

    private fun taskContainsDragAndDropCookie(taskInfo: RunningTaskInfo) =
        taskInfo.launchCookies?.any { it == dragAndDropFullscreenCookie } ?: false

    /**
     * Applies the proper surface states (rounded corners) to tasks when desktop mode is active.
     * This is intended to be used when desktop mode is part of another animation but isn't, itself,
     * animating.
     */
    fun syncSurfaceState(info: TransitionInfo, finishTransaction: Transaction) {
        // Add rounded corners to freeform windows
        if (!desktopConfig.useRoundedCorners) {
            return
        }
        val cornerRadius =
            context.resources
                .getDimensionPixelSize(
                    SharedR.dimen.desktop_windowing_freeform_rounded_corner_radius
                )
                .toFloat()
        info.changes
            .filter { it.taskInfo?.windowingMode == WINDOWING_MODE_FREEFORM }
            .forEach { finishTransaction.setCornerRadius(it.leash, cornerRadius) }
    }

    /** Returns whether a fullscreen task is being relaunched on the same display or not. */
    private fun isFullscreenRelaunch(
        triggerTask: RunningTaskInfo,
        @WindowManager.TransitionType requestType: Int,
    ): Boolean {
        val repository = userRepositories.getProfile(triggerTask.userId)
        // Do not treat fullscreen-in-desktop as fullscreen.
        if (repository.isActiveTask(triggerTask.taskId)) return false

        val existingTask = shellTaskOrganizer.getRunningTaskInfo(triggerTask.taskId) ?: return false
        return triggerTask.isFullscreen &&
            TransitionUtil.isOpeningType(requestType) &&
            existingTask.isFullscreen &&
            existingTask.displayId == triggerTask.displayId
    }

    private fun isIncompatibleTask(task: RunningTaskInfo) =
        desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task)

    private fun shouldHandleTaskClosing(request: TransitionRequestInfo): Boolean =
        TransitionUtil.isClosingType(request.type) &&
            request.triggerTask != null &&
            request.triggerTask?.activityType != ACTIVITY_TYPE_HOME

    /** Open an existing instance of an app. */
    fun openInstance(callingTask: RunningTaskInfo, requestedTaskId: Int) {
        val deskId = getOrCreateDefaultDeskId(callingTask.displayId, callingTask.userId) ?: return
        if (callingTask.isFreeform) {
            val requestedTaskInfo = shellTaskOrganizer.getRunningTaskInfo(requestedTaskId)
            if (requestedTaskInfo?.isFreeform == true) {
                // If requested task is an already open freeform task, just move it to front.
                moveTaskToFront(
                    taskId = requestedTaskId,
                    userId = callingTask.userId,
                    unminimizeReason = UnminimizeReason.APP_HANDLE_MENU_BUTTON,
                )
            } else {
                moveTaskToDeskAndActivate(
                    taskId = requestedTaskId,
                    deskId = deskId,
                    userId = callingTask.userId,
                    wct = WindowContainerTransaction(),
                    transitionSource = DesktopModeTransitionSource.APP_HANDLE_MENU_BUTTON,
                )
            }
        } else {
            val options = createNewWindowOptions(callingTask, deskId)
            val splitPosition = splitScreenController.determineNewInstancePosition(callingTask)
            splitScreenController.startTask(
                requestedTaskId,
                splitPosition,
                options.toBundle(),
                /* hideTaskToken= */ null,
            )
        }
    }

    /** Create an Intent to open a new window of a task. */
    fun openNewWindow(callingTaskInfo: RunningTaskInfo) {
        // TODO(b/337915660): Add a transition handler for these; animations
        //  need updates in some cases.
        val userId = callingTaskInfo.userId
        val baseActivity = callingTaskInfo.baseActivity ?: return
        val userHandle = UserHandle.of(userId)
        val fillIn: Intent =
            userProfileContexts
                .getOrCreate(userId)
                .packageManager
                .getLaunchIntentForPackage(baseActivity.packageName) ?: return
        fillIn.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        val launchIntent =
            PendingIntent.getActivityAsUser(
                context,
                /* requestCode= */ 0,
                fillIn,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                /* options= */ null,
                userHandle,
            )
        val repository = userRepositories.getProfile(userId)
        val deskId =
            repository.getDeskIdForTask(callingTaskInfo.taskId)
                ?: getOrCreateDefaultDeskId(callingTaskInfo.displayId, userId)
                ?: return
        val options = createNewWindowOptions(callingTaskInfo, deskId)
        when (options.launchWindowingMode) {
            WINDOWING_MODE_MULTI_WINDOW -> {
                val wct = WindowContainerTransaction()
                wct.setWindowingMode(callingTaskInfo.token, WINDOWING_MODE_UNDEFINED)
                    .setBounds(callingTaskInfo.token, Rect())
                val splitPosition =
                    splitScreenController.determineNewInstancePosition(callingTaskInfo)
                // TODO(b/349828130) currently pass in index_undefined until we can revisit these
                //  specific cases in the future.
                splitScreenController.startIntent(
                    launchIntent,
                    context.userId,
                    fillIn,
                    splitPosition,
                    options.toBundle(),
                    /* hideTaskToken= */ null,
                    wct,
                    /* forceLaunchNewTask= */ true,
                    if (ENABLE_NON_DEFAULT_DISPLAY_SPLIT_BUGFIX.isTrue) callingTaskInfo.displayId
                    else DEFAULT_DISPLAY,
                )
            }
            WINDOWING_MODE_FREEFORM -> {
                val wct = WindowContainerTransaction()
                wct.sendPendingIntent(launchIntent, fillIn, options.toBundle())
                startLaunchTransition(
                    transitionType = TRANSIT_OPEN,
                    wct = wct,
                    launchingTaskId = null,
                    deskId = deskId,
                    displayId = callingTaskInfo.displayId,
                    userId = userId,
                    requestedTaskBounds = options.getLaunchBounds(),
                    flexibleLaunchSize = options.getFlexibleLaunchSize(),
                )
            }
        }
    }

    private fun createNewWindowOptions(callingTask: RunningTaskInfo, deskId: Int): ActivityOptions {
        val repository = userRepositories.getProfile(callingTask.userId)
        val newTaskWindowingMode =
            when {
                callingTask.isFreeform -> {
                    WINDOWING_MODE_FREEFORM
                }
                callingTask.isFullscreen || callingTask.isMultiWindow -> {
                    WINDOWING_MODE_MULTI_WINDOW
                }
                else -> {
                    error("Invalid windowing mode: ${callingTask.windowingMode}")
                }
            }
        val bounds =
            when (newTaskWindowingMode) {
                WINDOWING_MODE_FREEFORM -> {
                    displayController.getDisplayLayout(callingTask.displayId)?.let {
                        getInitialBounds(it, callingTask, deskId)
                    }
                }
                WINDOWING_MODE_MULTI_WINDOW -> {
                    Rect()
                }
                else -> {
                    error("Invalid windowing mode: $newTaskWindowingMode")
                }
            }
        val displayId =
            if (ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue) repository.getDisplayForDesk(deskId)
            else DEFAULT_DISPLAY
        return ActivityOptions.makeBasic().apply {
            launchWindowingMode = newTaskWindowingMode
            pendingIntentBackgroundActivityStartMode =
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            launchBounds = bounds
            launchDisplayId = displayId
        }
    }

    private fun handleLockTask(
        task: RunningTaskInfo,
        transition: IBinder,
    ): WindowContainerTransaction? {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "handleLockTask taskId=%d", task.taskId)
        if (!task.isFreeform) return null

        val wct = WindowContainerTransaction()
        val exitAction =
            getDeskExitAction(
                triggerTaskId = task.taskId,
                displayId = task.displayId,
                userId = task.userId,
                triggerSite = "handleLockTask",
                forceExitDesktop = true,
            )
        val runOnTransitStart =
            addMoveToFullscreenChanges(wct = wct, taskInfo = task, exitAction = exitAction)
        moveHomeTaskToTop(DEFAULT_DISPLAY, wct)
        wct.reorder(task.token, /* onTop= */ true)

        runOnTransitStart?.invoke(transition)
        return wct
    }

    private fun handleHomeTaskLaunch(
        task: RunningTaskInfo,
        transition: IBinder,
    ): WindowContainerTransaction? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "DesktopTasksController: handleHomeTaskLaunch taskId=%d userId=%d currentUserId=%d",
            task.taskId,
            task.userId,
            shellController.currentUserId,
        )
        // On user-switches, the home task is launched and the request is dispatched before the
        // user-switch is known by SysUI/Shell, so don't use the "current" repository.
        val repository = userRepositories.getProfile(task.userId)
        val activeDeskId = repository.getActiveDeskId(task.displayId) ?: return null
        val wct = WindowContainerTransaction()

        // Home task might be using a previously active desktop tasks taskId for the firs time it's
        // being launched. Let's clean the stale state if that's the case.
        if (repository.isActiveTask(task.taskId)) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "DesktopTasksController: home task is marked " +
                    "as active task in repo, removing it now.",
            )
            repository.removeTask(task.taskId)
        }

        if (
            desktopState.shouldShowHomeBehindDesktop(task.displayId) &&
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(task.displayId)
        ) {
            val taskIds = repository.getActiveTaskIdsInDesk(activeDeskId)
            val minimizedTaskIds = mutableListOf<Int>()
            for (taskId in taskIds) {
                val taskToMinimize = shellTaskOrganizer.getRunningTaskInfo(taskId)
                if (taskToMinimize != null) {
                    desksOrganizer.minimizeTask(
                        wct = wct,
                        deskId = checkNotNull(activeDeskId) { "Expected non-null deskId" },
                        task = taskToMinimize,
                    )
                    minimizedTaskIds.add(taskId)
                }
            }
            if (!minimizedTaskIds.isEmpty()) {
                desktopTasksLimiter.ifPresent {
                    it.addPendingMinimizeChange(
                        transition = transition,
                        displayId = task.displayId,
                        taskIds = minimizedTaskIds,
                        minimizeReason = MinimizeReason.HOME_GESTURE,
                    )
                }
            }
        } else {
            val exitAction = deskExitPolicy.getDeskExitActionForHomeLaunch(activeDeskId)
            val runOnTransitStart =
                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = activeDeskId,
                    displayId = task.displayId,
                    userId = task.userId,
                    exitAction = exitAction,
                    removingLastTaskId = null,
                    shouldEndUpAtHome = true,
                    // No need to clean up the wallpaper / home order if Home is launching directly.
                    skipWallpaperAndHomeOrdering = true,
                    exitReason = ExitReason.RETURN_HOME_OR_OVERVIEW,
                )
            runOnTransitStart?.invoke(transition)
        }
        return wct
    }

    private fun handleTaskLocationRequest(
        task: RunningTaskInfo,
        transition: IBinder,
        requestedDisplayId: Int,
        requestedTaskBounds: Rect,
    ): WindowContainerTransaction? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleTaskLocationRequest taskId=%d requestedDisplayId=%d requestedTaskBounds=%s",
            task.taskId,
            requestedDisplayId,
            requestedTaskBounds,
        )

        val repository = userRepositories.getProfile(task.userId)
        val deskId = repository.getDeskIdForTask(task.taskId)
        if (deskId == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handleTaskLocationRequest taskId=%d is not hosted by any desk, dropping " +
                    "the request",
                task.taskId,
            )
            return null
        }

        return handleFreeformTaskPlacement(
            task = task,
            transition = transition,
            targetDisplayId = requestedDisplayId,
            suggestedTargetDeskId = if (requestedDisplayId == task.displayId) deskId else null,
            requestedTaskBounds = requestedTaskBounds,
            requestType = TRANSIT_CHANGE,
            enterReason = EnterReason.APP_SELF_REPOSITION,
        )
    }

    private fun handleFreeformTaskLaunch(
        task: RunningTaskInfo,
        transition: IBinder,
        @WindowManager.TransitionType requestType: Int,
    ): WindowContainerTransaction? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleFreeformTaskLaunch taskId=%d displayId=%d",
            task.taskId,
            task.displayId,
        )
        if (keyguardManager.isKeyguardLocked) {
            // Do NOT handle freeform task launch when locked.
            // It will be launched in fullscreen windowing mode (Details: b/160925539)
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "skip keyguard is locked")
            return null
        }
        return handleFreeformTaskPlacement(
            task = task,
            transition = transition,
            targetDisplayId = task.displayId,
            requestedTaskBounds =
                if (!userRepositories.getProfile(task.userId).isActiveTask(task.taskId))
                    displayController.getDisplayLayout(task.displayId)?.let { displayLayout ->
                        calculateRememberedBounds(
                            userRepositories.getProfile(task.userId),
                            task.componentNameForRememberedBounds,
                            displayLayout,
                            task,
                        )
                    }
                else null,
            requestType = requestType,
            enterReason = EnterReason.TASK_LAUNCH,
            forceBringTaskToFront = true,
        )
    }

    /**
     * Handle the placement of a freeform task that is either launching as freeform or moving to
     * freeform.
     *
     * @param task the task to place in freeform
     * @param transition the transition requesting this placement
     * @param targetDisplayId the display in which to place this task
     * @param suggestedTargetDeskId the desk in which to place this task if valid, otherwise place
     *   in a default desk
     * @param requestType the transition request type
     */
    fun handleFreeformTaskPlacement(
        task: RunningTaskInfo,
        transition: IBinder,
        targetDisplayId: Int,
        suggestedTargetDeskId: Int? = null,
        requestedTaskBounds: Rect?,
        @WindowManager.TransitionType requestType: Int,
        enterReason: EnterReason,
        forceBringTaskToFront: Boolean = false,
    ): WindowContainerTransaction? {
        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val anyDeskActive = repository.isAnyDeskActive(targetDisplayId)
        val activeDeskId = repository.getActiveDeskId(targetDisplayId)
        val sourceDisplayId = task.displayId
        val sourceDeskId = repository.getDeskIdForTask(task.taskId)
        val targetDeskId =
            when {
                suggestedTargetDeskId in repository.getDeskIds(targetDisplayId) -> {
                    // Use the suggested desk if it exists in the target display.
                    suggestedTargetDeskId
                }
                sourceDeskId != null && sourceDeskId in repository.getDeskIds(targetDisplayId) -> {
                    // Use the source desk if it exists in the target display to prioritize
                    // keeping the task in the same desk, such as when relaunching a minimized
                    // task.
                    sourceDeskId
                }
                activeDeskId != null -> {
                    // Use the active desk if it exists in the target display.
                    activeDeskId
                }
                else -> {
                    // Otherwise, use the default desk.
                    getOrCreateDefaultDeskId(displayId = targetDisplayId, userId = userId)
                }
            }
        val isTargetDeskActive = activeDeskId != null && activeDeskId == targetDeskId
        val deskIdFromOrganizer = desksOrganizer.getDeskIdFromTaskInfo(task)

        val isKnownDesktopTask = repository.isActiveTask(task.taskId)
        val bringTaskToFront =
            forceBringTaskToFront ||
                sourceDisplayId != targetDisplayId ||
                requestedTaskBounds == null
        val shouldForceEnterDesktop =
            shouldForceEnterDesktopByDesktopFirstPolicy(task, requestType, targetDisplayId)

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleFreeformTaskPlacement taskId=%d sourceDisplayId=%d targetDisplayId=%d" +
                " sourceDeskId=%d targetDeskId=%d deskIdFromOrganizer=%d anyDeskActive=%b" +
                " isKnownDesktopTask=%b bringTaskToFront=%b shouldForceEnterDesktop=%b" +
                " requestedTaskBounds=%s suggestedTargetDeskId=%d requestType=%s isTaskLocked=%b",
            task.taskId,
            sourceDisplayId,
            targetDisplayId,
            sourceDeskId,
            targetDeskId,
            deskIdFromOrganizer,
            anyDeskActive,
            isKnownDesktopTask,
            bringTaskToFront,
            shouldForceEnterDesktop,
            requestedTaskBounds,
            suggestedTargetDeskId,
            Transitions.transitTypeToString(requestType),
            lockTaskChangeListener.isTaskLocked,
        )

        val placeAsDesktopTask =
            when {
                // If there is no desk on the target display, then it is not capable of handling
                // desktop tasks.
                targetDeskId == null -> false
                // TODO: b/456091097 - Check if we can remove this by merging TO_FRONT and lock task
                // transitions.
                Flags.enablePreventDesktopInLocktaskmodeBugfix() &&
                    lockTaskChangeListener.isTaskLocked -> false
                // If there is an active desk on the target display, then it is already in desktop
                // windowing so the new task should also be placed in desktop windowing.
                anyDeskActive -> true
                // Fully trust the LPM's decision under desktop-first mode.
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(targetDisplayId) -> true
                // In touch-first mode, new tasks should be forced into desktop, while known
                // desktop tasks should be moved outside of desktop.
                else -> !isKnownDesktopTask
            }

        val placeAsFullscreenTask = !placeAsDesktopTask

        val departFromCurrentDesk =
            when {
                // If the task is not a desktop task, then it could not have been on a desk before
                // the request.
                !isKnownDesktopTask -> false
                placeAsFullscreenTask -> true
                else -> sourceDeskId != targetDeskId
            }

        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleFreeformTaskPlacement taskId=%d placeAsFullscreenTask=%b placeAsDesktopTask=%b" +
                " departFromCurrentDesk=%b isTargetDeskActive=%b",
            task.taskId,
            placeAsFullscreenTask,
            placeAsDesktopTask,
            departFromCurrentDesk,
            isTargetDeskActive,
        )

        if (!placeAsFullscreenTask && !placeAsDesktopTask) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "handleFreeformTaskPlacement taskId=%d no available destination to handle the" +
                    " request, bailing out",
                task.taskId,
            )
            return null
        }

        // The overall departure and arrival strategy is decided at this point so we can start
        // constructing the |WindowContainerTransaction|.
        val wct = WindowContainerTransaction()

        if (departFromCurrentDesk) {
            // If the task in question is the last task of its original desk, then we may need to
            // clean up after this desk.
            val isLastTask =
                sourceDeskId?.let { repository.isOnlyTaskInDesk(task.taskId, it) } ?: false
            performDesktopExitCleanupIfNeeded(
                    taskId = task.taskId,
                    deskId = sourceDeskId,
                    displayId = sourceDisplayId,
                    userId = userId,
                    triggerSite = "handleFreeformTaskPlacement",
                    wct = wct,
                    removingLastTaskId = if (isLastTask) task.taskId else null,
                    forceToFullscreen = false,
                    exitReason = ExitReason.TASK_MOVED_FROM_DESK,
                )
                ?.invoke(transition)
        }

        if (placeAsFullscreenTask) {
            // Even though we may want to exit desktop mode on the source display throughout
            // execution of this method, we don't want [addMoveToFullscreenChanges] to clean up the
            // desk for us, hence |exitAction| parameter is |KEEP_ACTIVE_AND_EMPTY|.
            addMoveToFullscreenChanges(
                wct,
                task,
                exitAction = DeskExitAction.KEEP_ACTIVE_AND_EMPTY,
                targetDisplayId,
            )
            return wct
        }

        // From now on we can assume that we are placing the task on some desk.
        checkNotNull(targetDeskId) {
            "handleFreeformTaskPlacement decided to place task in desktop mode but the target" +
                " desk ID is null."
        }

        when {
            // Moving to a new or different desk, from a different desk organizer task
            sourceDeskId != targetDeskId && deskIdFromOrganizer != targetDeskId -> {
                desksOrganizer.moveTaskToDesk(wct, targetDeskId, task)
            }
            // The tracked source desk is the same as the target desk, but the actual desk is
            // different. This can happen when the existing task is relaunched when another desk is
            // active.
            // TODO: b/503116024 - Remove this workaround.
            Flags.enableTaskInAnotherDeskRelaunchBugfix() &&
                deskIdFromOrganizer != targetDeskId -> {
                desksOrganizer.moveTaskToDesk(wct, targetDeskId, task)
            }
            // Already in target desk, but minimized. Expand it.
            bringTaskToFront && repository.isMinimizedTask(task.taskId) -> {
                if (desksOrganizer.isTaskInDesk(task.taskId, targetDeskId)) {
                    desksOrganizer.unminimizeTask(wct, targetDeskId, task)
                } else {
                    // If the task is just appearing after a reboot, it may be known as a minimized
                    // task, but not actually be in the organizer's list of minimized tasks if it
                    // launched outside any desk. In that case, we should treat it as a new task
                    // and move it to the desk.
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "handleFreeformTaskPlacement minimized taskId=%d task not found " +
                            "in desk %d, moving it to the desk",
                        task.taskId,
                        targetDeskId,
                    )
                    desksOrganizer.moveTaskToDesk(wct, targetDeskId, task)
                }
            }
            // Already expanded in target desk, move it to front if needed.
            bringTaskToFront -> {
                desksOrganizer.reorderTaskToFront(wct, targetDeskId, task)
            }
        }

        val shouldActivateDesk =
            !isTargetDeskActive
            // It's possible that we don't need to activate the desk even though it's not
            // active now, for example, when the task requests repositining within an inactive
            // desk.
            && bringTaskToFront
        val bounds =
            decideDesktopTaskPlacementBounds(
                context,
                repository,
                shellTaskOrganizer,
                displayController,
                task,
                targetDisplayId,
                targetDeskId,
                requestedTaskBounds,
            )

        if (shouldActivateDesk) {
            val runOnTransitStart =
                addDeskActivationChanges(
                    deskId = targetDeskId,
                    wct = wct,
                    newTask = task,
                    pendingTaskBounds = bounds,
                    userId = userId,
                    enterReason = enterReason,
                    isDeskSwitch = anyDeskActive,
                )
            runOnTransitStart?.invoke(transition)
            wct.reorder(task.token, true)
            if (anyDeskActive) {
                // A desk in the target display is active, but it's not the target desk,
                // so we are switching desks.
                desktopMixedTransitionHandler.addPendingMixedTransition(
                    PendingMixedTransition.SwitchDesk(transition)
                )
            }
        } else if (isTargetDeskActive) {
            // The task is being placed in the desk that is already active. No need to activate,
            // but cancel any scheduled deactivations on overview hide for the case where overview
            // is active in screenshot mode (and hence a deactivation was scheduled), but we know
            // that launching a new task inside the desk means we want the desk to stay active.
            deskDeactivationFromOverviewScheduler.cancel(
                deskId = targetDeskId,
                displayId = targetDisplayId,
                userId = userId,
            )
            if (bringTaskToFront) {
                // Empty desks may sometimes be considered active despite not being in front
                // because WM Core brings to front the DesktopWallpaperActivity or Home task.
                desksOrganizer.activateDesk(wct, targetDeskId)
            }
            val runOnTransitStart =
                addDeskTransitionWithMovingTaskChanges(
                    deskId = targetDeskId,
                    wct = wct,
                    task = task,
                    taskBounds = bounds,
                )
            runOnTransitStart.invoke(transition)
        }

        if (desktopConfig.useDesktopOverrideDensity) {
            wct.setDensityDpi(task.token, desktopConfig.desktopDensityOverride)
        }

        if (bounds != null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "handleFreeformTaskPlacement decided placement bounds to be %s",
                bounds,
            )
            wct.setBounds(task.token, bounds)
        }

        // Reorder with including parents to make target display focused
        if (sourceDisplayId != targetDisplayId) {
            wct.reorder(task.token, /* onTop= */ true, /* includeParents= */ true)
        }

        if (bringTaskToFront) {
            // The task that is being focused might have been minimized before - in which case this
            // is an unminimize action.
            if (repository.isMinimizedTask(task.taskId)) {
                addPendingUnminimizeTransition(
                    transition,
                    targetDisplayId,
                    task.taskId,
                    UnminimizeReason.TASK_LAUNCH,
                )
            }
            if (
                !Flags.disableDesktopWindowingFullImmersive() &&
                    desktopImmersiveController.isPresent
            ) {
                desktopImmersiveController
                    .get()
                    .exitImmersiveIfApplicable(
                        transition = transition,
                        wct = wct,
                        displayId = targetDisplayId,
                        reason = DesktopImmersiveController.ExitReason.TASK_LAUNCH,
                    )
            }
            val changingTopTransparentTaskId =
                task.taskId.takeIf {
                    it == repository.getTopTransparentFullscreenTaskData(targetDeskId)?.taskId
                }

            if (changingTopTransparentTaskId != null) {
                // If the top transparent task is changing to freeform, apply independent position
                // and crop and new surface to sync with bounds change. This prevents a flicker when
                // transition from fullscreen to freeform bounds.
                // TODO(b/539408172): Consider alternative approach following deeper investigation.
                shellTaskOrganizer.setCropAndPositionedBoundsChangeTransaction(
                    wct,
                    task.token,
                    task.taskId,
                    bounds,
                )
            }

            val closingTopTransparentTaskId =
                closeTopTransparentFullscreenTask(
                    wct,
                    targetDeskId,
                    launchingTaskId = task.taskId,
                    userId,
                )
            if (enterReason == EnterReason.CLIENT_REQUEST_EXIT_FULLSCREEN) {
                addPendingClientExitFullscreenToDesktopTransition(
                    transition = transition,
                    taskId = task.taskId,
                    closingTopTransparentTaskId = closingTopTransparentTaskId,
                )
            } else {
                addPendingAppLaunchTransition(
                    transition = transition,
                    launchTaskId = task.taskId,
                    closingTopTransparentTaskId = closingTopTransparentTaskId,
                    changingTopTransparentTaskId = changingTopTransparentTaskId,
                )
            }
            addPendingTaskLimitTransition(transition, targetDeskId, task.taskId)

            if (!shouldActivateDesk || !Flags.desktopScrimAlwaysUseAlteredTaskBoundsBugfix()) {
                // If the desk is being activated, addDeskActivationChanges has already updated
                // the scrim with the pending task bounds, so we can skip it here.
                val finalTaskBounds = bounds ?: task.configuration.windowConfiguration.bounds
                desktopScrimController.updateDesktopScrimIfNeeded(
                    targetDisplayId,
                    userId,
                    excludeTaskId = task.taskId,
                    targetDeskId = targetDeskId,
                    pendingTaskBounds = finalTaskBounds,
                )
            }
        }

        if (desktopHomeScreenPeekController.isPeeking(targetDisplayId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "handleFreeformTaskPlacement, is peeking home screen, adding unpeek to wct.",
            )
            desktopHomeScreenPeekController.addUnpeekToWct(
                wct,
                launchingTask = task,
                existingTransition = transition,
                displayId = targetDisplayId,
            )
        }

        if (!wct.isEmpty) {
            return wct
        }
        return null
    }

    private fun handleFullscreenTaskLaunch(
        task: RunningTaskInfo,
        transition: IBinder,
        @WindowManager.TransitionType requestType: Int,
        remoteTransition: RemoteTransition? = null,
    ): WindowContainerTransaction? {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "handleFullscreenTaskLaunch")
        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        if (shouldFullscreenTaskLaunchSwitchToDesktop(task, requestType)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Switch fullscreen task to freeform on transition: taskId=%d",
                task.taskId,
            )
            return WindowContainerTransaction().also { wct ->
                val deskId = getOrCreateDefaultDeskId(task.displayId, userId) ?: return@also
                val taskBounds = addMoveToDeskTaskChanges(wct = wct, task = task, deskId = deskId)
                val runOnTransitStart: RunOnTransitStart? =
                    if (
                        task.baseIntent.flags.and(Intent.FLAG_ACTIVITY_TASK_ON_HOME) != 0 ||
                            !repository.isAnyDeskActive(task.displayId)
                    ) {
                        // In some launches home task is moved behind new task being launched. Make
                        // sure that's not the case for launches in desktop. Also, if this launch is
                        // the first one to trigger the desktop mode (e.g., when
                        // [shouldForceEnterDesktopByDesktopFirstPolicy()]), activate the desk here.
                        val activationRunnable =
                            addDeskActivationChanges(
                                deskId = deskId,
                                wct = wct,
                                newTask = task,
                                pendingTaskBounds = taskBounds,
                                addPendingLaunchTransition = true,
                                userId = userId,
                                enterReason = EnterReason.APP_FREEFORM_INTENT,
                            )
                        wct.reorder(task.token, true)
                        activationRunnable
                    } else {
                        RunOnTransitStart { transition: IBinder ->
                            // The desk was already showing and we're launching a new Task - we
                            // might need to minimize another Task.
                            addPendingTaskLimitTransition(transition, deskId, task.taskId)
                            // Remove top transparent fullscreen task if needed.
                            val closingTopTransparentTaskId =
                                closeTopTransparentFullscreenTask(
                                    wct,
                                    deskId,
                                    launchingTaskId = task.taskId,
                                    userId,
                                )
                            // Also track the pending launching task.
                            addPendingAppLaunchTransition(
                                transition,
                                task.taskId,
                                closingTopTransparentTaskId,
                            )
                        }
                    }
                runOnTransitStart?.invoke(transition)
                if (
                    !Flags.disableDesktopWindowingFullImmersive() &&
                        desktopImmersiveController.isPresent
                ) {
                    desktopImmersiveController
                        .get()
                        .exitImmersiveIfApplicable(
                            transition,
                            wct,
                            task.displayId,
                            reason = DesktopImmersiveController.ExitReason.TASK_LAUNCH,
                        )
                }
            }
        } else if (repository.isActiveTask(task.taskId)) {
            // If a freeform task receives a request for a fullscreen launch, apply the same
            // changes we do for similar transitions. The task not having WINDOWING_MODE_UNDEFINED
            // set when needed can interfere with future split / multi-instance transitions.
            val wct = WindowContainerTransaction()
            val exitAction =
                getDeskExitAction(
                    triggerTaskId = task.taskId,
                    displayId = task.displayId,
                    userId = userId,
                    triggerSite = "handleFullscreenTaskLaunch",
                    forceExitDesktop = true,
                )
            val runOnTransitStart =
                addMoveToFullscreenChanges(wct = wct, taskInfo = task, exitAction = exitAction)
            runOnTransitStart?.invoke(transition)
            return wct
        } else {
            // At this point we know the fullscreen task launch is not moving to desktop, and also
            // that it wasn't previously a desktop task. However it's possible a desk is active and
            // needs to be deactivated.
            val activeDeskId = repository.getActiveDeskId(task.displayId)
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "%s: handleFullscreenTaskLaunch: task is not moving to desktop, " +
                    "deactivating desk with activeDeskId=%d",
                TAG,
                activeDeskId,
            )
            val wct = WindowContainerTransaction()
            val runOnTransitStart: RunOnTransitStart? =
                if (activeDeskId != null) {
                    performDesktopExitCleanUp(
                        wct = wct,
                        deskId = activeDeskId,
                        displayId = repository.getDisplayForDesk(activeDeskId),
                        userId = userId,
                        exitAction = DeskExitAction.DEACTIVATE,
                        removingLastTaskId = null,
                        shouldEndUpAtHome = false,
                        exitReason = ExitReason.FULLSCREEN_LAUNCH,
                        // Keep desk behind the fullscreen task to maintain Back target.
                        skipReorder = Flags.enablePreserveDesktopZOrderOnExit(),
                    )
                } else {
                    null
                }
            if (
                enableHomeScreenPeeking() &&
                    desktopHomeScreenPeekController.isPeeking(task.displayId)
            ) {
                desktopHomeScreenPeekController.addUnpeekToWct(wct, displayId = task.displayId)
            }
            if (
                shouldAnimateSlideDeskToFullscreen(
                    triggerTask = task,
                    requestType = requestType,
                    isAnyDeskActive = activeDeskId != null,
                    remoteTransition = remoteTransition,
                )
            ) {
                // This branch is reached when a fullscreen task is opening and not a subject to
                // desktop-first policy, e.g. new or existing task launch desktop task into a
                // fullscreen one. The branch itself handles existing fullscreen task launches, all
                // other cases will be passed down to other handlers.
                desktopMixedTransitionHandler.addPendingMixedTransition(
                    PendingMixedTransition.SlideFromDeskToFullscreen(
                        transition = transition,
                        isPeeking = desktopHomeScreenPeekController.isPeeking(task.displayId),
                        displayId = task.displayId,
                        deskId = activeDeskId,
                    )
                )
            } else {
                // Otherwise the animation doesn't need to be handled by the mixed handler, it's
                // probably going to be animated by the remote.
            }
            runOnTransitStart?.invoke(transition)
            return if (wct.isEmpty()) null else wct
        }
    }

    private fun shouldAnimateSlideDeskToFullscreen(
        triggerTask: RunningTaskInfo,
        @WindowManager.TransitionType requestType: Int,
        isAnyDeskActive: Boolean,
        remoteTransition: RemoteTransition? = null,
    ): Boolean {
        if (!Flags.enableTaskbarDeskToFullscreenSwitch()) {
            return false
        }
        val isHomeVisible =
            shellTaskOrganizer.getRunningTasks(triggerTask.displayId).any {
                it.activityType == ACTIVITY_TYPE_HOME && it.isVisible
            }

        // To animate from a desk to fullscreen there must be a desk, either active or deactivated.
        // When we're at home in a desktop-first mode, we're in a state when the user sees an empty
        // desk.
        val isEmptyHomeDesk =
            isHomeVisible &&
                rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(triggerTask.displayId)
        val isDesktopShown = isAnyDeskActive || isEmptyHomeDesk
        val shouldAnimateSlide =
            triggerTask.isFullscreen &&
                TransitionUtil.isOpeningType(requestType) &&
                isDesktopShown &&
                remoteTransition == null
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "shouldAnimateSlideDeskToFullscreen: isHomeVisible=%b, isAnyDeskActive=%b, " +
                "isEmptyHomeDesk=%b -> shouldAnimateSlide=%b",
            isHomeVisible,
            isAnyDeskActive,
            isEmptyHomeDesk,
            shouldAnimateSlide,
        )
        return shouldAnimateSlide
    }

    private fun shouldFreeformTaskLaunchSwitchToFullscreen(task: RunningTaskInfo): Boolean =
        !isAnyDeskActive(task.displayId, task.userId)

    private fun shouldFullscreenTaskLaunchSwitchToDesktop(
        task: RunningTaskInfo,
        @WindowManager.TransitionType requestType: Int,
    ): Boolean {
        if (isDesktopFirstLegacy(task.displayId)) {
            // We're in desktop-first mode.
            val forceEnterDesktop = shouldForceEnterDesktopByDesktopFirstPolicy(task, requestType)
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldFullscreenTaskLaunchSwitchToDesktop, forceEnterDesktop=%b",
                forceEnterDesktop,
            )
            return forceEnterDesktop
        }

        // We're in touch-first mode.
        val isAnyDeskActive = isAnyDeskActive(task.displayId, task.userId)
        val launchInFullscreenByAllowlist =
            desktopModeCompatPolicy.isPackageLaunchInFullscreen(task.topActivityInfo)
        val isOverviewVisible = shellController.isOverviewVisible(task.displayId)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "shouldFullscreenTaskLaunchSwitchToDesktop, isAnyDeskActive=%b " +
                "fullscreenByAllowlist=%b isOverviewVisible=%b",
            isAnyDeskActive,
            launchInFullscreenByAllowlist,
            isOverviewVisible,
        )
        return isAnyDeskActive && !launchInFullscreenByAllowlist && !isOverviewVisible
    }

    /**
     * Returns `true` if `openingTask` should enter desktop mode because of desktop-first policy.
     * Note that this may return `false` even if the display is in desktop-first mode. To check the
     * state of the desktop-first mode use `isDisplayDesktopFirst()` instead.
     *
     * It is possible to explicitly specify the target display on which the task is to be placed.
     * Consequently the desktop-first policies will be checked on the display provided. By default
     * the target display is `openingTask.displayId`.
     */
    private fun shouldForceEnterDesktopByDesktopFirstPolicy(
        openingTask: RunningTaskInfo,
        @WindowManager.TransitionType requestType: Int,
        targetDisplayId: Int = openingTask.displayId,
    ): Boolean {
        if (!DesktopExperienceFlags.ENABLE_DESKTOP_FIRST_BASED_DEFAULT_TO_DESKTOP_BUGFIX.isTrue) {
            return isDesktopFirstLegacy(targetDisplayId)
        }

        val repository = userRepositories.getProfile(openingTask.userId)
        val isDesktopFirst = rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(targetDisplayId)
        if (isDesktopFirst) {
            // The desktop-first policy has to be considered already in
            // `DesktopModeLaunchParamsModifier`.
            return false
        }

        val anyDeskActive = repository.isAnyDeskActive(targetDisplayId)
        val focusedTask =
            shellTaskOrganizer.getRunningTaskInfo(
                focusTransitionObserver.getFocusedTaskIdOnDisplay(targetDisplayId)
            )
        val isFullscreenFocused = focusedTask?.isFullscreen == true
        val isNonHomeFocused = focusedTask?.activityType != ACTIVITY_TYPE_HOME
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "shouldForceEnterDesktopByDesktopFirstPolicy: anyDeskActive=%b " +
                "isFullscreenFocused=%b isNonHomeFocused=%b",
            anyDeskActive,
            isFullscreenFocused,
            isNonHomeFocused,
        )
        if (isDesktopFirst && !anyDeskActive && isFullscreenFocused && isNonHomeFocused) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldForceEnterDesktopByDesktopFirstPolicy: no switch as the other " +
                    "fullscreen task is focused on desktop-first display#%d",
                targetDisplayId,
            )
            return false
        }

        if (isDesktopFirst && isFullscreenRelaunch(openingTask, requestType)) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "shouldForceEnterDesktopByDesktopFirstPolicy: no switch as fullscreen relaunch on" +
                    " desktop-first display#%d",
                targetDisplayId,
            )
            return false
        }
        return isDesktopFirst
    }

    /**
     * If a task is not compatible with desktop mode freeform, it should always be launched in
     * fullscreen.
     */
    private fun handleIncompatibleTaskLaunch(
        task: RunningTaskInfo,
        transition: IBinder,
    ): WindowContainerTransaction? {
        val taskId = task.taskId
        val displayId = task.displayId
        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val inDesktop = repository.isAnyDeskActive(displayId)
        val isTransparentTask = desktopModeCompatPolicy.isTransparentTask(task)
        val isFreeform = task.isFreeform
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleIncompatibleTaskLaunch taskId=%d displayId=%d isTransparent=%b inDesktop=%b" +
                " isFreeform=%b",
            taskId,
            displayId,
            isTransparentTask,
            inDesktop,
            isFreeform,
        )
        if (!inDesktop && !isFreeform) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "handleIncompatibleTaskLaunch not in desktop, not a freeform task, nothing to do",
            )
            return null
        }
        if (isTransparentTask) {
            // Only update task repository for transparent task.
            val deskId = repository.getActiveDeskId(displayId)
            deskId?.let { repository.setTopTransparentFullscreenTaskData(it, task) }
        }
        // Both opaque and transparent incompatible tasks need to be forced to fullscreen, but
        // opaque ones force-exit the desktop while transparent ones are just shown on top of the
        // desktop while keeping it active.
        val willExitDesktop = inDesktop && !isTransparentTask
        if (willExitDesktop) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "handleIncompatibleTaskLaunch forcing task to fullscreen and exiting desktop",
            )
        } else {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "handleIncompatibleTaskLaunch forcing task to fullscreen and staying in desktop",
            )
        }
        val wct = WindowContainerTransaction()
        val forceExitDesktop =
            if (Flags.transparentFullscreenLaunchExitDesktopBugfix()) {
                willExitDesktop
            } else {
                true
            }
        val exitAction =
            getDeskExitAction(
                triggerTaskId = task.taskId,
                displayId = task.displayId,
                userId = task.userId,
                triggerSite = "handleIncompatibleTaskLaunch",
                forceExitDesktop = forceExitDesktop,
            )
        val runOnTransitStart =
            addMoveToFullscreenChanges(wct = wct, taskInfo = task, exitAction = exitAction)
        runOnTransitStart?.invoke(transition)
        return wct
    }

    /**
     * Handles a closing task. This usually means deactivating and cleaning up the desk if it was
     * the last task in it. It also handles to-back transitions of the last desktop task as a
     * minimize operation.
     */
    private fun handleTaskClosing(
        task: RunningTaskInfo,
        transition: IBinder,
        @WindowManager.TransitionType requestType: Int,
    ): WindowContainerTransaction? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "handleTaskClosing taskId=%d closingType=%s",
            task.taskId,
            transitTypeToString(requestType),
        )
        val repository = userRepositories.getProfile(task.userId)
        if (!repository.isAnyDeskActive(task.displayId)) return null
        val deskId = repository.getDeskIdForTask(task.taskId)
        if (deskId == null) return null
        val wct = WindowContainerTransaction()
        val isLastTask = repository.isOnlyTaskInDesk(task.taskId, task.displayId)
        if (requestType == TRANSIT_TO_BACK) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Handling to-back of taskId=%d (isLast=%b) as minimize in deskId=%d",
                task.taskId,
                isLastTask,
                deskId,
            )
            desksOrganizer.minimizeTask(
                wct = wct,
                deskId = checkNotNull(deskId) { "Expected non-null deskId" },
                task = task,
            )
        }

        desktopScrimController.updateDesktopScrimIfNeeded(task.displayId, task.userId, task.taskId)
        return if (wct.isEmpty) null else wct
    }

    /**
     * Applies the [wct] changes need when a task is first moving to a desk and the desk needs to be
     * activated.
     */
    private fun addDeskActivationWithMovingTaskChanges(
        deskId: Int,
        wct: WindowContainerTransaction,
        task: RunningTaskInfo,
        transitionSource: DesktopModeTransitionSource,
    ): RunOnTransitStart? {
        val taskBounds = addMoveToDeskTaskChanges(wct = wct, task = task, deskId = deskId)
        val runOnTransitStart =
            addDeskActivationChanges(
                deskId = deskId,
                wct = wct,
                newTask = task,
                pendingTaskBounds = taskBounds,
                userId = task.userId,
                enterReason = transitionSource.getEnterReason(),
            )
        wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
        if (taskBounds != null) {
            val repository = userRepositories.getProfile(task.userId)
            // Everything existing on the to be activated desk is hidden. Ignore the visibility to
            // ensure the correct final result.
            desktopScrimController.updateDesktopScrimIfNeeded(
                repository.getDisplayForDesk(deskId),
                task.userId,
                excludeTaskId = task.taskId,
                targetDeskId = deskId,
                pendingTaskBounds = taskBounds,
                ignoreVisibility = Flags.ignoreVisWhenDeskActivationBugfix(),
            )
        }
        return runOnTransitStart
    }

    /** Applies the [wct] changes needed when a task is moving to a desk without activating it. */
    private fun addDeskTransitionWithMovingTaskChanges(
        deskId: Int,
        wct: WindowContainerTransaction,
        task: TaskInfo,
        taskBounds: Rect?,
        taskIdToMinimize: Int? = null,
    ): RunOnTransitStart {
        val repository = userRepositories.getProfile(task.userId)
        val displayId = repository.getDisplayForDesk(deskId)
        if (taskIdToMinimize != null) {
            val taskToMinimize = shellTaskOrganizer.getRunningTaskInfo(taskIdToMinimize)
            // TODO(b/365725441): Handle non running task minimization
            if (taskToMinimize != null) {
                desksOrganizer.minimizeTask(wct, deskId, taskToMinimize)
            }
        }

        return RunOnTransitStart { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.AddTaskToDesk(
                    token = transition,
                    userId = task.userId,
                    displayId = displayId,
                    deskId = deskId,
                    taskId = task.taskId,
                    taskBounds = taskBounds,
                    minimized = taskIdToMinimize == task.taskId,
                )
            )
            if (taskIdToMinimize != null) {
                addPendingMinimizeTransition(
                    transition,
                    taskIdToMinimize,
                    MinimizeReason.TASK_LIMIT,
                )
            }
        }
    }

    /**
     * Applies the [wct] changes needed when a task is first moving to a desk.
     *
     * If the task is already on a desk and moving to another desk on the same display, it preserves
     * the current bounds. Otherwise, it calculates new initial bounds.
     *
     * TODO: b/362720497 - this should be improved to be reusable by even cross-display CUJs where
     *   [applyFreeformDisplayChange] needs to be called. Potentially by comparing source vs
     *   destination display ids, or adding extra arguments to the function.
     */
    fun addMoveToDeskTaskChanges(
        wct: WindowContainerTransaction,
        task: RunningTaskInfo,
        deskId: Int,
    ): Rect? {
        val repository = userRepositories.getProfile(task.userId)
        val targetDisplayId = repository.getDisplayForDesk(deskId)
        val displayLayout = displayController.getDisplayLayout(targetDisplayId) ?: return null
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addMoveToDeskTaskChanges taskId=%d deskId=%d displayId=%d",
            task.taskId,
            deskId,
            targetDisplayId,
        )

        val sourceDeskId = repository.getDeskIdForTask(task.taskId)
        val sourceDisplayId = task.displayId

        val taskBounds =
            if (sourceDeskId != null && sourceDisplayId == targetDisplayId) {
                // Desk-to-desk move on the same display: keep current bounds
                task.configuration.windowConfiguration.bounds
            } else {
                // First time moving to a desk, or cross-display move
                getInheritedExistingTaskBounds(repository, shellTaskOrganizer, task, deskId)
                    ?: getInitialBounds(displayLayout, task, deskId)
            }

        wct.setBounds(task.token, taskBounds)
        desksOrganizer.moveTaskToDesk(wct = wct, deskId = deskId, task = task)
        if (desktopConfig.useDesktopOverrideDensity) {
            wct.setDensityDpi(task.token, desktopConfig.desktopDensityOverride)
        }
        return taskBounds
    }

    /**
     * Apply changes to move a freeform task on display or it's setting changing, which includes
     * handling density changes between displays or on the same display.
     *
     * @return the bounds the task is set to
     */
    private fun applyFreeformDisplayChange(
        wct: WindowContainerTransaction,
        taskInfo: RunningTaskInfo,
        destLayout: DisplayLayout?,
        sourceLayout: DisplayLayout?,
        taskTilingState: DesktopTaskTilingState,
        deskId: Int,
        updatedDividerBounds: Rect? = null,
    ): Rect {
        val bounds = taskInfo.configuration.windowConfiguration.bounds
        if (sourceLayout == null || destLayout == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "applyFreeformDisplayChange: missing DisplayLayout")
            return bounds
        }
        val newToOldDpiRatio =
            destLayout.densityDpi().toDouble() / sourceLayout.densityDpi().toDouble()
        val scaledWidth = bounds.width() * newToOldDpiRatio
        val scaledHeight = bounds.height() * newToOldDpiRatio
        val sourceWidthMargin = sourceLayout.width() - bounds.width()
        val sourceHeightMargin = sourceLayout.height() - bounds.height()
        val destWidthMargin = destLayout.width() - scaledWidth
        val destHeightMargin = destLayout.height() - scaledHeight
        val scaledLeft =
            if (sourceWidthMargin != 0) {
                bounds.left * destWidthMargin / sourceWidthMargin
            } else {
                destWidthMargin / 2
            }
        val scaledTop =
            if (sourceHeightMargin != 0) {
                bounds.top * destHeightMargin / sourceHeightMargin
            } else {
                destHeightMargin / 2
            }
        val sourceStableBounds = Rect()
        val destStableBounds = Rect()
        sourceLayout.getStableBounds(sourceStableBounds)
        destLayout.getStableBounds(destStableBounds)
        val boundsWithinDisplay =
            if (taskTilingState == DesktopTaskTilingState.LEFT) {
                val dividerBounds = updatedDividerBounds ?: snapController.getDividerBounds(deskId)
                Rect(
                    destStableBounds.left,
                    destStableBounds.top,
                    dividerBounds.left,
                    destStableBounds.bottom,
                )
            } else if (taskTilingState == DesktopTaskTilingState.RIGHT) {
                val dividerBounds = updatedDividerBounds ?: snapController.getDividerBounds(deskId)
                Rect(
                    dividerBounds.right,
                    destStableBounds.top,
                    destStableBounds.right,
                    destStableBounds.bottom,
                )
            } else if (
                destWidthMargin >= 0 &&
                    destHeightMargin >= 0 &&
                    (bounds.width() < sourceStableBounds.width() ||
                        bounds.height() < sourceStableBounds.height())
            ) {
                Rect(0, 0, scaledWidth.toInt(), scaledHeight.toInt()).apply {
                    offsetTo(
                        scaledLeft.coerceIn(0.0, destWidthMargin).toInt(),
                        scaledTop.coerceIn(0.0, destHeightMargin).toInt(),
                    )
                }
            } else {
                calculateMaximizeBounds(destLayout, taskInfo)
            }
        wct.setBounds(taskInfo.token, boundsWithinDisplay)
        return boundsWithinDisplay
    }

    /**
     * Returns the initial bounds for a task when entering a desk. These can be restored bounds
     * based on a previous session or newly calculated based on the tasks and displays
     * configuration.
     */
    fun getInitialBounds(displayLayout: DisplayLayout, taskInfo: TaskInfo, deskId: Int): Rect {
        val repository = userRepositories.getProfile(taskInfo.userId)
        // If caption insets should be excluded from app bounds, ensure caption insets
        // are excluded from the ideal initial bounds when scaling non-resizeable apps.
        // Caption insets stay fixed and don't scale with bounds.
        val captionInsets = taskInfo.freeformCaptionInsets(displayLayout)
        val rememberedBounds =
            calculateRememberedBounds(
                repository,
                taskInfo.componentNameForRememberedBounds,
                displayLayout,
                taskInfo,
            )
        val bounds =
            rememberedBounds
                ?: calculateInitialBounds(displayLayout, taskInfo, captionInsets = captionInsets)
        var hasLayoutGravityApplied = false
        if (!repository.isActiveTask(taskInfo.taskId)) {
            // Only apply layout gravity to new tasks in desk.
            val stableBounds = Rect()
            displayLayout.getStableBoundsForDesktopMode(stableBounds)
            hasLayoutGravityApplied = applyLayoutGravityIfNeeded(taskInfo, bounds, stableBounds)
        }
        if (!hasLayoutGravityApplied) {
            cascadeWindow(
                context,
                repository,
                shellTaskOrganizer,
                bounds,
                displayLayout,
                deskId,
                isRememberedBounds = rememberedBounds != null,
            )
        }
        return bounds
    }

    /**
     * Applies the changes needed to enter fullscreen and clean up the desktop if needed.
     *
     * @param destinationDisplayId the destination display id for the task, which may be different
     *   from the task info's displayId when the task is also being moved across displays or when
     *   the task is a recents (non-running) task that was previously in [destinationDisplayId] but
     *   its info reports INVALID_DISPLAY.
     */
    fun addMoveToFullscreenChanges(
        wct: WindowContainerTransaction,
        taskInfo: TaskInfo,
        exitAction: DeskExitAction,
        destinationDisplayId: Int = taskInfo.displayId,
        skipSetWindowingMode: Boolean = false,
        exitReason: ExitReason = ExitReason.FULLSCREEN_LAUNCH,
    ): RunOnTransitStart? {
        val sourceDisplayId =
            if (taskInfo.displayId != INVALID_DISPLAY) {
                taskInfo.displayId
            } else {
                // This is possible when the task is a recent (non-running) task.
                destinationDisplayId
            }
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addMoveToFullscreenChanges taskId=%d sourceDisplayId=%d destinationDisplayId=%d " +
                "exitAction=%s",
            taskInfo.taskId,
            sourceDisplayId,
            destinationDisplayId,
            exitAction,
        )
        val tdaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(destinationDisplayId)!!
        if (!skipSetWindowingMode) {
            val tdaWindowingMode = tdaInfo.configuration.windowConfiguration.windowingMode
            val targetWindowingMode =
                if (tdaWindowingMode == WINDOWING_MODE_FULLSCREEN) {
                    // Display windowing is fullscreen, set to undefined and inherit it
                    WINDOWING_MODE_UNDEFINED
                } else {
                    WINDOWING_MODE_FULLSCREEN
                }
            wct.setWindowingMode(taskInfo.token, targetWindowingMode)
        }
        wct.setBounds(taskInfo.token, Rect())

        if (desktopConfig.useDesktopOverrideDensity) {
            wct.setDensityDpi(taskInfo.token, getDefaultDensityDpi())
        }
        wct.reparent(taskInfo.token, tdaInfo.token, /* onTop= */ true)
        // Reorder with including parents to make destination display focused
        if (sourceDisplayId != destinationDisplayId) {
            wct.reorder(taskInfo.token, /* onTop= */ true, /* includeParents= */ true)
        }
        if (
            enableHomeScreenPeeking() && desktopHomeScreenPeekController.isPeeking(sourceDisplayId)
        ) {
            desktopHomeScreenPeekController.addUnpeekToWct(wct, displayId = sourceDisplayId)
        }
        val userId = taskInfo.userId
        val repository = userRepositories.getProfile(userId)
        val sourceDeskId =
            // If the task moving to fullscreen was in a desk, then that's the desk to deactivate.
            repository.getDeskIdForTask(taskInfo.taskId)
                ?:
                // The task we're moving to might not be in a desk (for example, we might be
                // refocusing an already fullscreen task with Alt+Tab), so check if there's a
                // desk active and deactivate that one.
                repository.getActiveDeskId(destinationDisplayId)
        val deskCleanUpRunOnTransit =
            if (exitAction != DeskExitAction.KEEP_ACTIVE_AND_EMPTY) {
                val cleanupDisplayId =
                    // A desk is getting deactivated, so use that desk's display id.
                    sourceDeskId?.let { repository.getDisplayForDesk(it) }
                        // Use the source display ID for clean up when the bug fix flag is
                        // enabled.
                        ?: sourceDisplayId
                val isLastTask =
                    sourceDeskId?.let { repository.isOnlyTaskInDesk(taskInfo.taskId, it) } ?: false

                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = sourceDeskId,
                    displayId = cleanupDisplayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = if (isLastTask) taskInfo.taskId else null,
                    shouldEndUpAtHome =
                        // If the last task is moved from the display, it should go to home.
                        destinationDisplayId != sourceDisplayId,
                    exitReason = exitReason,
                    // Keep desk behind the fullscreen task to maintain Back target.
                    skipReorder =
                        Flags.enablePreserveDesktopZOrderOnExit() &&
                            cleanupDisplayId == destinationDisplayId,
                )
            } else {
                null
            }
        return RunOnTransitStart { transition ->
            deskCleanUpRunOnTransit?.invoke(transition)
            if (exitReason == ExitReason.CLIENT_REQUEST_ENTER_FULLSCREEN) {
                addPendingClientEnterFullscreenFromDesktopTransition(
                    transition = transition,
                    taskId = taskInfo.taskId,
                )
            }
        }
    }

    /**
     * Appends the transaction to move [task] from desktop mode to [wct] to enter a bubble, and
     * clean up the desktop if needed.
     *
     * @param wct the transaction to apply.
     * @param task the requested task to enter bubble from desktop mode.
     */
    fun addMoveToBubbleFromDesktopChange(
        wct: WindowContainerTransaction,
        task: RunningTaskInfo,
        transition: IBinder,
    ) {
        val taskId = task.taskId
        val displayId = task.displayId

        snapController.removeTaskIfTiled(displayId = displayId, taskId = taskId)

        if (desktopConfig.useDesktopOverrideDensity) {
            wct.setDensityDpi(task.token, getDefaultDensityDpi())
        }
        // We still want to reorder the task to top so that if the task is not on top we can
        // still switch to it using Alt+Tab.
        wct.reorder(task.token, /* onTop= */ true)
        val userId = task.userId
        val repository = userRepositories.getProfile(userId)
        val deskId =
            repository.getDeskIdForTask(task.taskId) ?: repository.getActiveDeskId(displayId)

        val willExitDesktop =
            willExitDesktop(
                triggerTaskId = task.taskId,
                displayId = displayId,
                userId = task.userId,
                triggerSite = "addMoveToBubbleFromDesktopChange",
                forceExitDesktop = false,
            )

        if (willExitDesktop) {
            val isLastTask = deskId?.let { repository.isOnlyTaskInDesk(task.taskId, it) } ?: false
            val exitAction =
                getDeskExitAction(
                    triggerTaskId = task.taskId,
                    displayId = displayId,
                    userId = task.userId,
                    triggerSite = "addMoveToBubbleFromDesktopChange",
                    forceExitDesktop = true,
                )
            performDesktopExitCleanUp(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = if (isLastTask) task.taskId else null,
                    shouldEndUpAtHome = false,
                    exitReason = ExitReason.ENTER_BUBBLE,
                )
                ?.invoke(transition)
        }
    }

    /**
     * Adds split screen changes to a transaction. Note that bounds are not reset here due to
     * animation; see {@link onDesktopSplitSelectChoice}
     */
    private fun addMoveToSplitChanges(wct: WindowContainerTransaction, taskInfo: RunningTaskInfo) {
        // The task's density may have been overridden in freeform; revert it here as we don't
        // want it overridden in multi-window.
        if (desktopConfig.useDesktopOverrideDensity) {
            wct.setDensityDpi(taskInfo.token, getDefaultDensityDpi())
        }
    }

    private fun getTaskIdToMinimize(deskId: Int, task: TaskInfo): Int? {
        val repository = userRepositories.getProfile(task.userId)
        val expandedTasksOrderedFrontToBack =
            repository.getExpandedTasksIdsInDeskOrdered(deskId = deskId)
        return getTaskIdToMinimize(
            expandedTasksOrderedFrontToBack,
            task.taskId,
            shouldMinimizeImmediately = true,
        )
    }

    private fun getTaskIdToMinimize(
        expandedTasksOrderedFrontToBack: List<Int>,
        newTaskIdInFront: Int?,
        shouldMinimizeImmediately: Boolean = false,
    ): Int? {
        // If shouldMinimizeImmediately is true, include the minimized task in the same transition.
        // E.g., when the user switches desks (shouldMinimizeImmediately = true), the desk has the
        // correct task minimized already. Otherwise, minimization will be handled in a separate
        // transition by DesktopTasksLimiter.
        if (!shouldMinimizeImmediately) return null
        val limiter = desktopTasksLimiter.getOrNull() ?: return null
        return limiter.getTaskIdToMinimize(expandedTasksOrderedFrontToBack, newTaskIdInFront)
    }

    private fun addPendingMinimizeTransition(
        transition: IBinder,
        taskIdToMinimize: Int,
        minimizeReason: MinimizeReason,
    ) {
        val taskToMinimize = shellTaskOrganizer.getRunningTaskInfo(taskIdToMinimize)
        desktopTasksLimiter.ifPresent {
            it.addPendingMinimizeChange(
                transition = transition,
                displayId = taskToMinimize?.displayId ?: DEFAULT_DISPLAY,
                taskIds = listOf(taskIdToMinimize),
                minimizeReason = minimizeReason,
            )
        }
    }

    private fun addPendingTaskLimitTransition(
        transition: IBinder,
        deskId: Int,
        launchTaskId: Int?,
    ) {
        desktopTasksLimiter.ifPresent {
            it.addPendingTaskLimitTransition(
                transition = transition,
                deskId = deskId,
                taskId = launchTaskId,
            )
        }
    }

    private fun addPendingUnminimizeTransition(
        transition: IBinder,
        displayId: Int,
        taskIdToUnminimize: Int,
        unminimizeReason: UnminimizeReason,
    ) {
        desktopTasksLimiter.ifPresent {
            it.addPendingUnminimizeChange(
                transition,
                displayId = displayId,
                taskId = taskIdToUnminimize,
                unminimizeReason,
            )
        }
    }

    private fun addPendingAppLaunchTransition(
        transition: IBinder,
        launchTaskId: Int,
        closingTopTransparentTaskId: Int?,
        changingTopTransparentTaskId: Int? = null,
    ) {
        // TODO: b/446995362 - pass immersive task here?
        desktopMixedTransitionHandler.addPendingMixedTransition(
            DesktopMixedTransitionHandler.PendingMixedTransition.Launch(
                transition = transition,
                launchingTask = launchTaskId,
                closingTopTransparentTask = closingTopTransparentTaskId,
                exitingImmersiveTask = null,
                changingTopTransparentTask = changingTopTransparentTaskId,
            )
        )
    }

    private fun addPendingClientEnterFullscreenFromDesktopTransition(
        transition: IBinder,
        taskId: Int,
    ) {
        // TODO: b/446995362 - pass immersive and/or top transparent task here?
        desktopMixedTransitionHandler.addPendingMixedTransition(
            PendingMixedTransition.ClientEnterFullscreenFromDesktop(
                transition = transition,
                fromDesktopTask = taskId,
            )
        )
    }

    private fun addPendingClientExitFullscreenToDesktopTransition(
        transition: IBinder,
        taskId: Int,
        closingTopTransparentTaskId: Int?,
    ) {
        // TODO: b/446995362 - pass immersive task here?
        desktopMixedTransitionHandler.addPendingMixedTransition(
            PendingMixedTransition.ClientExitFullscreenToDesktop(
                transition,
                taskId,
                closingTopTransparentTaskId,
            )
        )
    }

    private fun activateDefaultDeskInDisplay(
        displayId: Int,
        userId: Int,
        remoteTransition: RemoteTransition? = null,
        taskIdToReorderToFront: Int? = null,
        transitionSource: DesktopModeTransitionSource,
    ) {
        val deskId = getOrCreateDefaultDeskId(displayId, userId) ?: return
        activateDesk(
            deskId = deskId,
            userId = userId,
            remoteTransition = remoteTransition,
            taskIdToReorderToFront = taskIdToReorderToFront,
            enterReason = transitionSource.getEnterReason(),
        )
    }

    /**
     * Applies the necessary [wct] changes to activate the given desk.
     *
     * When a task is being brought into a desk together with the activation, then [newTask] is not
     * null and may be used to run other desktop policies, such as minimizing another task if the
     * task limit has been exceeded.
     */
    fun addDeskActivationChanges(
        deskId: Int,
        wct: WindowContainerTransaction,
        newTask: TaskInfo? = null,
        pendingTaskBounds: Rect? = null,
        // TODO: b/362720497 - should this be true in other places? Can it be calculated locally
        //  without having to specify the value?
        addPendingLaunchTransition: Boolean = false,
        userId: Int,
        switchingUser: Boolean = false,
        displayId: Int = userRepositories.getProfile(userId).getDisplayForDesk(deskId),
        enterReason: EnterReason,
        isDeskSwitch: Boolean = false,
        shouldDeactivateCurrentDesk: Boolean = true,
    ): RunOnTransitStart {
        val repository = userRepositories.getProfile(userId)
        val newTaskIdInFront = newTask?.taskId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "addDeskActivationChanges newTaskId=%d deskId=%d displayId=%d userId=%d",
            newTask?.taskId ?: INVALID_TASK_ID,
            deskId,
            displayId,
            userId,
        )
        prepareForDeskActivation(displayId, wct)
        // Make sure to cancel any scheduled deactivations.
        deskDeactivationFromOverviewScheduler.cancel(
            deskId = deskId,
            displayId = displayId,
            userId = userId,
        )
        desksOrganizer.activateDesk(wct, deskId)
        if (Flags.desktopScrimPassPendingTaskBoundsOnDeskActivation()) {
            desktopScrimController.updateDesktopScrimIfNeeded(
                displayId,
                userId,
                targetDeskId = deskId,
                excludeTaskId = newTask?.taskId,
                pendingTaskBounds =
                    if (Flags.desktopScrimAlwaysUseAlteredTaskBoundsBugfix()) {
                        pendingTaskBounds ?: newTask?.configuration?.windowConfiguration?.bounds
                    } else {
                        newTask?.configuration?.windowConfiguration?.bounds
                    },
            )
        } else {
            desktopScrimController.updateDesktopScrimIfNeeded(
                displayId,
                userId,
                targetDeskId = deskId,
            )
        }
        val expandedTasksOrderedFrontToBack =
            repository.getExpandedTasksIdsInDeskOrdered(deskId = deskId)
        // If we're adding a new Task we might need to minimize an old one
        val taskIdToMinimize =
            getTaskIdToMinimize(
                expandedTasksOrderedFrontToBack,
                newTaskIdInFront,
                shouldMinimizeImmediately = isDeskSwitch,
            )
        if (taskIdToMinimize != null) {
            val taskToMinimize = shellTaskOrganizer.getRunningTaskInfo(taskIdToMinimize)
            // TODO(b/365725441): Handle non running task minimization
            if (taskToMinimize != null) {
                desksOrganizer.minimizeTask(wct, deskId, taskToMinimize)
            }
        }
        expandedTasksOrderedFrontToBack
            .filter { taskId -> taskId != taskIdToMinimize }
            .reversed()
            .forEach { taskId ->
                val runningTaskInfo = shellTaskOrganizer.getRunningTaskInfo(taskId)
                if (runningTaskInfo == null) {
                    val prePeekBounds = repository.removeBoundsBeforePeek(taskId)
                    val options =
                        createActivityOptionsForStartTask(deskId, desksOrganizer, prePeekBounds)
                    wct.startTask(taskId, options.toBundle())
                } else {
                    desksOrganizer.reorderTaskToFront(wct, deskId, runningTaskInfo)
                }
            }
        val deactivatingDesk = repository.getActiveDeskId(displayId)?.takeIf { it != deskId }
        val deactivationRunnable =
            if (shouldDeactivateCurrentDesk) {
                addDeskDeactivationChanges(
                    wct = wct,
                    deskId = deactivatingDesk,
                    userId = userId,
                    displayId = displayId,
                    switchingUser = switchingUser,
                    ExitReason.RETURN_HOME_OR_OVERVIEW,
                )
            } else null
        return RunOnTransitStart { transition ->
            val activateDeskTransition =
                if (newTaskIdInFront != null) {
                    DeskTransition.ActivateDeskWithTask(
                        token = transition,
                        userId = userId,
                        displayId = displayId,
                        deskId = deskId,
                        enterTaskId = newTaskIdInFront,
                        enterReason = enterReason,
                        runOnTransitEnd = { snapController.onDeskActivated(deskId, displayId) },
                    )
                } else {
                    DeskTransition.ActivateDesk(
                        token = transition,
                        userId = userId,
                        displayId = displayId,
                        deskId = deskId,
                        enterReason = enterReason,
                        runOnTransitEnd = { snapController.onDeskActivated(deskId, displayId) },
                    )
                }
            desksTransitionObserver.addPendingTransition(activateDeskTransition)
            taskIdToMinimize?.let { minimizingTask ->
                addPendingMinimizeTransition(transition, minimizingTask, MinimizeReason.TASK_LIMIT)
            }
            addPendingTaskLimitTransition(transition, deskId, newTask?.taskId)
            deactivationRunnable?.invoke(transition)
        }
    }

    // returns the id of the task that was closed (if any)
    private fun closeTopTransparentFullscreenTask(
        wct: WindowContainerTransaction,
        deskId: Int,
        launchingTaskId: Int?,
        userId: Int,
    ): Int? {
        val repository = userRepositories.getProfile(userId)
        val data = repository.getTopTransparentFullscreenTaskData(deskId) ?: return null

        if (launchingTaskId != null && data.taskId == launchingTaskId) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "closeTopTransparentFullscreenTask: task relaunching as freeform, not closing" +
                    ", taskId=%d, deskId=%d",
                data.taskId,
                deskId,
            )
            repository.clearTopTransparentFullscreenTaskData(deskId)
            return null
        }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "closeTopTransparentFullscreenTask: taskId=%d, deskId=%d",
            data.taskId,
            deskId,
        )
        wct.removeTask(data.token)
        return data.taskId
    }

    /** Activates the desk at the given index if it exists. */
    fun activatePreviousDesk(displayId: Int, userId: Int, enterReason: EnterReason) {
        val validDisplay =
            when {
                displayId != INVALID_DISPLAY -> displayId
                focusTransitionObserver.globallyFocusedDisplayId != INVALID_DISPLAY ->
                    focusTransitionObserver.globallyFocusedDisplayId
                else -> {
                    ProtoLog.w(WM_SHELL_DESKTOP_MODE, "activatePreviousDesk no valid display found")
                    return
                }
            }
        val repository = userRepositories.getProfile(userId)
        val activeDeskId = repository.getActiveDeskId(validDisplay)
        val isFromHome =
            Flags.enableDeskSwitchKeyboardShortcutsFromHome() &&
                isInHomeWithoutActiveDesk(validDisplay, userId)
        val fromDeskId =
            if (isFromHome) {
                repository.getDefaultDeskId(validDisplay)
            } else {
                activeDeskId
            }
        if (fromDeskId == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "activatePreviousDesk no active desk in display=%d",
                validDisplay,
            )
            return
        }
        val destinationDeskId = repository.getPreviousDeskId(fromDeskId)
        if (destinationDeskId == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "activatePreviousDesk no previous desk before deskId=%d in display=%d",
                fromDeskId,
                validDisplay,
            )
            return
        }
        val wct = WindowContainerTransaction()
        val runOnTransitStart =
            addDeskActivationChanges(
                deskId = destinationDeskId,
                wct = wct,
                userId = userId,
                enterReason = enterReason,
            )
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "activatePreviousDesk from deskId=%d to deskId=%d (isFromHome=%b)",
            fromDeskId,
            destinationDeskId,
            isFromHome,
        )

        val transition =
            if (
                enableHomeScreenPeeking() && desktopHomeScreenPeekController.isPeeking(validDisplay)
            ) {
                desktopHomeScreenPeekController.addUnpeekToWct(wct, displayId = validDisplay)
                desktopMixedTransitionHandler.startSwitchDeskTransition(
                    transitionType = WindowManager.TRANSIT_NONE,
                    wct = wct,
                    isPeeking = true,
                )
            } else if (isFromHome) {
                deskSwitchTransitionHandler.startTransitionFromHome(
                    wct = wct,
                    userId = userId,
                    displayId = validDisplay,
                    syntheticFromDeskId = fromDeskId,
                    toDeskId = destinationDeskId,
                )
            } else {
                deskSwitchTransitionHandler.startTransition(
                    wct = wct,
                    userId = userId,
                    displayId = validDisplay,
                    fromDeskId = fromDeskId,
                    toDeskId = destinationDeskId,
                )
            }
        runOnTransitStart(transition)
    }

    /** Activates the desk at the given index if it exists. */
    fun activateNextDesk(displayId: Int, userId: Int, enterReason: EnterReason) {
        val validDisplay =
            when {
                displayId != INVALID_DISPLAY -> displayId
                focusTransitionObserver.globallyFocusedDisplayId != INVALID_DISPLAY ->
                    focusTransitionObserver.globallyFocusedDisplayId
                else -> {
                    ProtoLog.w(WM_SHELL_DESKTOP_MODE, "activateNextDesk no valid display found")
                    return
                }
            }
        val repository = userRepositories.getProfile(userId)
        val activeDeskId = repository.getActiveDeskId(validDisplay)
        val isFromHome =
            Flags.enableDeskSwitchKeyboardShortcutsFromHome() &&
                isInHomeWithoutActiveDesk(validDisplay, userId)
        val fromDeskId =
            if (isFromHome) {
                repository.getDefaultDeskId(validDisplay)
            } else {
                activeDeskId
            }
        if (fromDeskId == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "activateNextDesk no active desk in display=%d",
                validDisplay,
            )
            return
        }
        val destinationDeskId = repository.getNextDeskId(fromDeskId)
        if (destinationDeskId == null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "activateNextDesk no next desk before deskId=%d in display=%d",
                fromDeskId,
                validDisplay,
            )
            return
        }
        val wct = WindowContainerTransaction()
        val runOnTransitStart =
            addDeskActivationChanges(
                deskId = destinationDeskId,
                wct = wct,
                userId = userId,
                enterReason = enterReason,
            )
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "activateNextDesk from deskId=%d to deskId=%d (isFromHome=%b)",
            fromDeskId,
            destinationDeskId,
            isFromHome,
        )

        val transition =
            if (
                enableHomeScreenPeeking() && desktopHomeScreenPeekController.isPeeking(validDisplay)
            ) {
                desktopHomeScreenPeekController.addUnpeekToWct(wct, displayId = validDisplay)
                desktopMixedTransitionHandler.startSwitchDeskTransition(
                    transitionType = WindowManager.TRANSIT_NONE,
                    wct = wct,
                    isPeeking = true,
                )
            } else if (isFromHome) {
                deskSwitchTransitionHandler.startTransitionFromHome(
                    wct = wct,
                    userId = userId,
                    displayId = validDisplay,
                    syntheticFromDeskId = fromDeskId,
                    toDeskId = destinationDeskId,
                )
            } else {
                deskSwitchTransitionHandler.startTransition(
                    wct = wct,
                    userId = userId,
                    displayId = validDisplay,
                    fromDeskId = fromDeskId,
                    toDeskId = destinationDeskId,
                )
            }
        runOnTransitStart(transition)
    }

    /**
     * Activates the given desk and brings [taskIdToReorderToFront] to front if provided and is
     * already on the given desk.
     */
    fun activateDesk(
        deskId: Int,
        userId: Int = shellController.currentUserId,
        remoteTransition: RemoteTransition? = null,
        taskIdToReorderToFront: Int? = null,
        enterReason: EnterReason,
    ) =
        traceSection(
            Trace.TRACE_TAG_WINDOW_MANAGER,
            "DesktopTasksController#activateDesk: $deskId",
        ) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "activateDesk deskId=%d userId=%d taskIdToReorderToFront=%d remoteTransition=%s",
                deskId,
                userId,
                taskIdToReorderToFront ?: INVALID_TASK_ID,
                remoteTransition,
            )
            val repository = userRepositories.getProfile(userId)
            if (!repository.getAllDeskIds().contains(deskId)) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "Request to activate desk=%d but desk not found for user=%d",
                    deskId,
                    userId,
                )
                return
            }
            val displayId = repository.getDisplayForDesk(deskId)
            if (
                taskIdToReorderToFront != null &&
                    repository.getDeskIdForTask(taskIdToReorderToFront) != deskId
            ) {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "activeDesk taskIdToReorderToFront=%d not on the desk %d",
                    taskIdToReorderToFront,
                    deskId,
                )
                return
            }

            val newTaskInFront = taskIdToReorderToFront?.let { taskId ->
                shellTaskOrganizer.getRunningTaskInfo(taskId)
                    ?: recentTasksController?.findTaskInBackground(taskId)
            }

            val wct = WindowContainerTransaction()
            val runOnTransitStart =
                addDeskActivationChanges(
                    deskId = deskId,
                    wct = wct,
                    newTask = newTaskInFront,
                    userId = userId,
                    enterReason = enterReason,
                )
            // Put task with [taskIdToReorderToFront] to front.
            when (newTaskInFront) {
                is RunningTaskInfo -> {
                    // Task is running, reorder it.
                    desksOrganizer.reorderTaskToFront(wct, deskId, newTaskInFront)
                }
                is RecentTaskInfo -> {
                    // Task is not running, start it.
                    val prePeekBounds = repository.removeBoundsBeforePeek(taskIdToReorderToFront)
                    val options =
                        createActivityOptionsForStartTask(deskId, desksOrganizer, prePeekBounds)
                    wct.startTask(taskIdToReorderToFront, options.toBundle())
                }
                else -> {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "activateDesk taskIdToReorderToFront=%d not found",
                        taskIdToReorderToFront,
                    )
                }
            }

            // Exploded view is where tasks are exploded within a desktop on entering recents,
            // so if the user selects a tiled task to be in front, tiling should handle this
            // to bring all tiled tasks to front.
            if (taskIdToReorderToFront != INVALID_TASK_ID && taskIdToReorderToFront != null) {
                snapController.notifyTilingOfExplodedViewReorder(deskId, taskIdToReorderToFront)
            }
            val transitionType = getToFrontTransitionTypeOrNone(remoteTransition)
            val handler = remoteTransition?.let {
                OneShotRemoteHandler(
                    transitions.mainExecutor,
                    transitions.leashManager,
                    remoteTransition,
                )
            }

            val isPeeking =
                enableHomeScreenPeeking() && desktopHomeScreenPeekController.isPeeking(displayId)
            if (isPeeking) {
                desktopHomeScreenPeekController.addUnpeekToWct(wct, displayId = displayId)
            }

            // No remote handler for activation, use the mixed handler for animation.
            // TODO(b/482303451): Clean up startActivateDeskTransitionWithRemoteHandler once the
            // flag is removed and handler is guaranteed non-null.
            if (Flags.enableAltTabDeskSwitchAnimationsInShell() && handler == null) {
                startActivateDeskTransition(
                    taskIdToReorderToFront,
                    transitionType,
                    wct,
                    userId,
                    runOnTransitStart,
                    isPeeking,
                )
            } else {
                startActivateDeskTransitionWithRemoteHandler(
                    transitionType,
                    wct,
                    handler,
                    runOnTransitStart,
                    isPeeking,
                    displayId,
                )
            }

            // Replaced by |IDesktopTaskListener#onActiveDeskChanged|.
            if (!desktopState.enableMultipleDesktops) {
                desktopRemoteListener.onEnterDesktopModeTransitionStarted(
                    desktopAnimationConfiguration
                        .getToDesktopDuration(repository.getDisplayForDesk(deskId))
                        .toInt()
                )
            }
        }

    /** Picks the correct transition for activateDesk transition and starts it */
    private fun startActivateDeskTransition(
        taskIdToReorderToFront: Int?,
        transitionType: Int,
        wct: WindowContainerTransaction,
        userId: Int,
        runOnTransitStart: RunOnTransitStart,
        isPeeking: Boolean = false,
    ) {
        val displayId =
            taskIdToReorderToFront?.let { shellTaskOrganizer.getRunningTaskInfo(it)?.displayId }
                ?: focusTransitionObserver.globallyFocusedDisplayId
        if (displayId == INVALID_DISPLAY) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "activateDesk no valid display found")
        }

        val transition =
            transitions.startTransition(transitionType, wct, desktopMixedTransitionHandler)
        val activeDeskId = userRepositories.getProfile(userId).getActiveDeskId(displayId)

        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "startActivateDeskTransition taskIdToReorderToFront=%d activeDeskId=%d",
            taskIdToReorderToFront ?: INVALID_TASK_ID,
            activeDeskId ?: INVALID_DESK_ID,
        )

        // If there is no active desk, we are moving to a desk from outside desktop.
        // Otherwise, it's just a desk switch.
        val pendingTransition =
            if (activeDeskId == null) {
                PendingMixedTransition.SlideToDeskFromFullscreen(transition, taskIdToReorderToFront)
            } else {
                PendingMixedTransition.SwitchDesk(transition, isPeeking)
            }
        desktopMixedTransitionHandler.addPendingMixedTransition(pendingTransition)
        runOnTransitStart.invoke(transition)
    }

    /** Starts the activateDesk transition via remote handlers. */
    private fun startActivateDeskTransitionWithRemoteHandler(
        transitionType: Int,
        wct: WindowContainerTransaction,
        remoteHandler: OneShotRemoteHandler?,
        runOnTransitStart: RunOnTransitStart,
        isPeeking: Boolean,
        displayId: Int,
    ) {
        // Remote transition.
        if (!isPeeking) {
            val transition = transitions.startTransition(transitionType, wct, remoteHandler)
            remoteHandler?.setTransition(transition)
            runOnTransitStart.invoke(transition)
            return
        }
        // Peeking home screen transition without a remote handler.
        if (remoteHandler == null) {
            val transition =
                transitions.startTransition(
                    transitionType,
                    wct,
                    desktopHomeScreenPeekTransitionHandler,
                )
            desktopHomeScreenPeekController.markTransition(
                transition,
                isPeek = false,
                setOf(displayId),
            )
            runOnTransitStart.invoke(transition)
            return
        }
        // Peeking home screen transition with a remote handler for the leftover changes.
        val transition =
            transitions.startTransition(transitionType, wct, desktopMixedTransitionHandler)
        desktopMixedTransitionHandler.addPendingMixedTransition(
            PendingMixedTransition.RemoteUnpeekTransition(transition, remoteHandler)
        )
        remoteHandler.setTransition(transition)
        runOnTransitStart.invoke(transition)
    }

    private fun deactivateDesk(
        deskId: Int,
        userId: Int,
        skipWallpaperAndHomeOrdering: Boolean,
        exitReason: ExitReason,
        skipReorder: Boolean = false,
    ) {
        val repository = userRepositories.getProfile(userId)
        if (deskId !in repository.getAllDeskIds()) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "deactivateDesk deskId=%d not found, skipping",
                deskId,
            )
            return
        }
        val displayId = repository.getDisplayForDesk(deskId)
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "deactivateDesk deskId=%d displayId=%d userId=%d",
            deskId,
            displayId,
            userId,
        )
        val wct = WindowContainerTransaction()
        val exitAction =
            deskExitPolicy.getDeskExitAction(
                triggerTaskId = null,
                deskId = deskId,
                displayId = displayId,
                userId = userId,
                triggerSite = "deactivateDesk",
                forceExitDesktop = true,
            )
        val runOnTransitStart =
            performDesktopExitCleanUp(
                wct = wct,
                deskId = deskId,
                displayId = displayId,
                userId = userId,
                exitAction = exitAction,
                removingLastTaskId = null,
                skipWallpaperAndHomeOrdering = skipWallpaperAndHomeOrdering,
                exitReason = exitReason,
                skipReorder = skipReorder,
            )
        val transition = transitions.startTransition(TRANSIT_TO_BACK, wct, /* handler= */ null)
        runOnTransitStart?.invoke(transition)
    }

    private fun addDeskRemovalChanges(
        wct: WindowContainerTransaction,
        deskId: Int?,
        displayId: Int,
        userId: Int,
        excludingTaskId: Int? = null,
        exitReason: ExitReason,
        removeTasks: Boolean = true,
    ): RunOnTransitStart? {
        if (deskId == null) return null
        val repository = userRepositories.getProfile(userId)
        val tasksToRemove =
            // In some situations (i.e., restoreDisplay), we may want to reparent tasks rather
            // than remove them. In this case, the caller is responsible for reparent destination.
            if (!removeTasks) {
                emptySet()
            } else {
                repository
                    .getActiveTaskIdsInDesk(deskId)
                    .filterNot { taskId -> taskId == excludingTaskId }
                    .toSet()
            }
        tasksToRemove.forEach {
            // TODO: b/404595635 - consider moving this block into [DesksOrganizer].
            val task = shellTaskOrganizer.getRunningTaskInfo(it)
            if (task != null) {
                wct.removeTask(task.token)
            } else {
                recentTasksController?.removeBackgroundTask(it)
            }
        }
        desksOrganizer.removeDesk(wct, deskId, userId)
        return RunOnTransitStart { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.RemoveDesk(
                    token = transition,
                    userId = userId,
                    displayId = displayId,
                    deskId = deskId,
                    tasks = tasksToRemove,
                    onDeskRemovedListener = onDeskRemovedListener,
                    exitReason = exitReason,
                    runOnTransitEnd = { snapController.onDeskRemoved(deskId) },
                )
            )
        }
    }

    /**
     * TODO: b/393978539 - Deactivation should not happen in desktop-first devices when going home.
     */
    private fun addDeskDeactivationChanges(
        wct: WindowContainerTransaction,
        deskId: Int?,
        userId: Int,
        displayId: Int,
        switchingUser: Boolean = false,
        exitReason: ExitReason,
        skipReorder: Boolean = false,
    ): RunOnTransitStart? {
        if (deskId == null) return null
        // Make sure to cancel any scheduled deactivations.
        deskDeactivationFromOverviewScheduler.cancel(
            deskId = deskId,
            displayId = displayId,
            userId = userId,
        )
        desksOrganizer.deactivateDesk(wct, deskId, skipReorder)
        return RunOnTransitStart { transition ->
            desksTransitionObserver.addPendingTransition(
                DeskTransition.DeactivateDesk(
                    token = transition,
                    userId = userId,
                    deskId = deskId,
                    displayId = displayId,
                    switchingUser = switchingUser,
                    exitReason = exitReason,
                    runOnTransitEnd = { snapController.onDeskDeactivated(deskId) },
                )
            )
        }
    }

    /** Removes the default desk in the given display. */
    @Deprecated("Deprecated with multi-desks.", ReplaceWith("removeDesk()"))
    fun removeDefaultDeskInDisplay(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        exitReason: ExitReason,
    ) {
        val deskId = getOrCreateDefaultDeskId(displayId, userId) ?: return
        removeDesk(
            displayId = displayId,
            deskId = deskId,
            userId = userId,
            exitReason = exitReason,
            skipWallpaperAndHomeOrdering = true,
            shouldEndUpAtHome = false,
        )
    }

    /**
     * Returns the default desk if it exists, or creates it if needed.
     *
     * Note: [DesktopDisplayEventHandler] is responsible for creating a default desk in
     * desktop-first displays or warming up a desk-root in touch-first displays. This guarantees
     * that a non-null desk can be returned by this function because even if one does not exist yet,
     * [createDeskImmediate] should succeed.
     *
     * TODO: b/406890311 - replace callers with [getOrCreateDefaultDeskIdSuspending], which is safer
     *   because it does not depend on pre-creating desk roots.
     */
    @Deprecated(
        "Use getOrCreateDefaultDeskIdSuspending() instead",
        ReplaceWith("getOrCreateDefaultDeskIdSuspending()"),
    )
    fun getOrCreateDefaultDeskId(displayId: Int, userId: Int): Int? {
        val repository = userRepositories.getProfile(userId)
        val existingDefaultDeskId = repository.getDefaultDeskId(displayId)
        if (existingDefaultDeskId != null) {
            return existingDefaultDeskId
        }
        val parentUserId = repository.userId
        val immediateDeskId = createDeskImmediate(displayId, parentUserId)
        if (immediateDeskId == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Failed to create immediate desk in displayId=%d for userId=%d:\n%s",
                displayId,
                parentUserId,
                Throwable().stackTraceToString(),
            )
        }
        return immediateDeskId
    }

    private suspend fun getOrCreateDefaultDeskIdSuspending(displayId: Int, userId: Int): Int {
        val repository = userRepositories.getProfile(userId)
        val parentUserId = repository.userId
        return repository.getDefaultDeskId(displayId)
            ?: createDeskSuspending(displayId, parentUserId, enforceDeskLimit = false)
    }

    /** Removes the given desk. */
    fun removeDesk(
        deskId: Int,
        userId: Int = shellController.currentUserId,
        exitReason: ExitReason,
        shouldEndUpAtHome: Boolean = false,
        skipWallpaperAndHomeOrdering: Boolean = false,
        removeTasks: Boolean = true,
    ) {
        val repository = userRepositories.getProfile(userId)
        if (!repository.getAllDeskIds().contains(deskId)) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "Request to remove desk=%d but desk not found for user=%d",
                deskId,
                userId,
            )
            return
        }
        val displayId = repository.getDisplayForDesk(deskId)
        removeDesk(
            displayId = displayId,
            deskId = deskId,
            userId = userId,
            exitReason = exitReason,
            shouldEndUpAtHome = shouldEndUpAtHome,
            skipWallpaperAndHomeOrdering = skipWallpaperAndHomeOrdering,
            removeTasks = removeTasks,
        )
    }

    /** Removes all the available desks on all displays. */
    fun removeAllDesks(
        userId: Int = shellController.currentUserId,
        exitReason: ExitReason,
        shouldEndUpAtHome: Boolean = false,
        skipWallpaperAndHomeOrdering: Boolean = false,
    ) {
        val repository = userRepositories.getProfile(userId)
        val deskIds = repository.getAllDeskIds()
        val activeDesks =
            repository.getAllDeskIds().filter { deskId ->
                val display = repository.getDisplayForDesk(deskId)
                repository.getActiveDeskId(display) == deskId
            }
        val inactiveDesks = deskIds.subtract(activeDesks)
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "removeAllDesks userId=%d reason=%s deskIds=%s active=%s inactive=%s " +
                "shouldEndUpAtHome=%b skipWallpaperAndHomeOrdering=%b",
            userId,
            exitReason,
            deskIds,
            activeDesks,
            inactiveDesks,
            shouldEndUpAtHome,
            skipWallpaperAndHomeOrdering,
        )

        val wct = WindowContainerTransaction()
        val runOnTransitStartList = mutableListOf<RunOnTransitStart>()
        // Active desks need to go through clean up so that they get deactivated and Home/wallpaper
        // are brought to front.
        activeDesks
            .mapNotNull { deskId ->
                val displayId = repository.getDisplayForDesk(deskId)
                val exitAction =
                    deskExitPolicy.getDeskExitAction(
                        triggerTaskId = null,
                        deskId = deskId,
                        displayId = displayId,
                        userId = userId,
                        triggerSite = "removeAllDesks",
                        forceRemoveDesk = true,
                    )
                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = null,
                    shouldEndUpAtHome = shouldEndUpAtHome,
                    skipWallpaperAndHomeOrdering = skipWallpaperAndHomeOrdering,
                    exitReason = exitReason,
                )
            }
            .toCollection(runOnTransitStartList)
        // Inactive desks just need to be removed.
        inactiveDesks
            .mapNotNull { deskId ->
                val displayId = repository.getDisplayForDesk(deskId)
                addDeskRemovalChanges(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    exitReason = exitReason,
                )
            }
            .toCollection(runOnTransitStartList)

        val transition = transitions.startTransition(TRANSIT_CLOSE, wct, /* handler= */ null)
        runOnTransitStartList.forEach { runOnTransitStart -> runOnTransitStart(transition) }
    }

    private fun removeDesk(
        displayId: Int,
        deskId: Int,
        userId: Int,
        exitReason: ExitReason,
        shouldEndUpAtHome: Boolean = false,
        skipWallpaperAndHomeOrdering: Boolean = false,
        removeTasks: Boolean = true,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "removeDesk deskId=%d from displayId=%d of userId=%d " +
                "shouldEndUpAtHome=%b skipWallpaperAndHomeOrdering=%b, removeTasks=%b",
            deskId,
            displayId,
            userId,
            shouldEndUpAtHome,
            skipWallpaperAndHomeOrdering,
            removeTasks,
        )
        val repository = userRepositories.getProfile(userId)

        val wct = WindowContainerTransaction()
        val runOnTransitStart =
            if (repository.isDeskActive(deskId)) {
                val exitAction =
                    deskExitPolicy.getDeskExitAction(
                        triggerTaskId = null,
                        deskId = deskId,
                        displayId = displayId,
                        userId = userId,
                        triggerSite = "removeDesk",
                        forceRemoveDesk = true,
                    )
                performDesktopExitCleanUp(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    exitAction = exitAction,
                    removingLastTaskId = null,
                    shouldEndUpAtHome = shouldEndUpAtHome,
                    skipWallpaperAndHomeOrdering = skipWallpaperAndHomeOrdering,
                    exitReason = exitReason,
                    removeTasks = removeTasks,
                )
            } else {
                addDeskRemovalChanges(
                    wct = wct,
                    deskId = deskId,
                    displayId = displayId,
                    userId = userId,
                    exitReason = exitReason,
                    removeTasks = removeTasks,
                )
            }

        val transition = transitions.startTransition(TRANSIT_CLOSE, wct, /* handler= */ null)
        runOnTransitStart?.invoke(transition)
    }

    /** Enter split by using the focused desktop task in given `displayId`. */
    fun enterSplit(
        displayId: Int,
        userId: Int = shellController.currentUserId,
        leftOrTop: Boolean,
    ) {
        getFocusedDesktopTask(displayId, userId)?.let { requestSplit(it, leftOrTop) }
    }

    private fun getFocusedDesktopTask(displayId: Int, userId: Int): RunningTaskInfo? {
        val repository = userRepositories.getProfile(userId)
        val deskId = repository.getActiveDeskId(displayId) ?: return null
        return shellTaskOrganizer.getRunningTasks(displayId).find { taskInfo ->
            taskInfo.isFocused && repository.isActiveTaskInDesk(taskInfo.taskId, deskId)
        }
    }

    /** Returns `true` if the given [task] is a desktop task. */
    fun isDesktopTask(task: RunningTaskInfo): Boolean =
        userRepositories.getProfile(task.userId).isActiveTask(task.taskId)

    /** Returns the rounded corner radius for a desktop task on the given display context. */
    fun getCornerRadius(taskInfo: RunningTaskInfo, context: Context): Float {
        if (!isDesktopTask(taskInfo)) {
            return 0f
        }
        if (!desktopConfig.useRoundedCorners) {
            return 0f
        }
        return context.resources
            .getDimensionPixelSize(SharedR.dimen.desktop_windowing_freeform_rounded_corner_radius)
            .toFloat()
    }

    /**
     * Requests a task be transitioned from desktop to split select. Applies needed windowing
     * changes if this transition is enabled.
     */
    @JvmOverloads
    fun requestSplit(taskInfo: RunningTaskInfo, leftOrTop: Boolean = false) {
        val repository = userRepositories.getProfile(taskInfo.userId)
        // If a drag to desktop is in progress, we want to enter split select
        // even if the requesting task is already in split.
        val isDragging = dragToDesktopTransitionHandler.inProgress
        val shouldRequestSplit = taskInfo.isFullscreen || taskInfo.isFreeform || isDragging
        if (shouldRequestSplit) {
            if (isDragging) {
                releaseVisualIndicator()
                if (useMixpatcher()) {
                    val stage =
                        if (leftOrTop) SplitScreen.STAGE_TYPE_MAIN else SplitScreen.STAGE_TYPE_SIDE
                    dragAppHandleTransition.finishDragToSplit(stage)
                } else {
                    val cancelState =
                        if (leftOrTop) {
                            DragToDesktopTransitionHandler.CancelState.CANCEL_SPLIT_LEFT
                        } else {
                            DragToDesktopTransitionHandler.CancelState.CANCEL_SPLIT_RIGHT
                        }
                    dragToDesktopTransitionHandler.cancelDragToDesktopTransition(cancelState)
                }
            } else {
                val deskId = repository.getDeskIdForTask(taskInfo.taskId)
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Split requested for task=%d in desk=%d",
                    taskInfo.taskId,
                    deskId,
                )
                val wct = WindowContainerTransaction()
                addMoveToSplitChanges(wct, taskInfo)
                splitScreenController.requestEnterSplitSelect(
                    taskInfo,
                    if (leftOrTop) SPLIT_POSITION_TOP_OR_LEFT else SPLIT_POSITION_BOTTOM_OR_RIGHT,
                    taskInfo.configuration.windowConfiguration.bounds,
                    /* startRecents = */ true,
                    /* withRecentsWct = */ wct,
                )
            }
        }
    }

    /** Requests a task be transitioned from whatever mode it's in to a bubble. */
    @JvmOverloads
    fun requestFloat(taskInfo: RunningTaskInfo, left: Boolean? = null) {
        val isDragging = dragToDesktopTransitionHandler.inProgress
        val shouldRequestFloat =
            (taskInfo.isFullscreen ||
                taskInfo.isFreeform ||
                isDragging ||
                taskInfo.isMultiWindow) && bubbleFeatureConfig.areAppBubblesSupported()
        if (!shouldRequestFloat) return
        if (isDragging) {
            releaseVisualIndicator()
            if (useMixpatcher()) {
                dragAppHandleTransition.finishDragToBubble(left == true)
            } else {
                val cancelState =
                    if (left == true) DragToDesktopTransitionHandler.CancelState.CANCEL_BUBBLE_LEFT
                    else DragToDesktopTransitionHandler.CancelState.CANCEL_BUBBLE_RIGHT
                dragToDesktopTransitionHandler.cancelDragToDesktopTransition(cancelState)
            }
        } else {
            bubbleController.ifPresent {
                BubbleLog.d("DesktopTaskController.requestFloat() via menu taskInfo=%s", taskInfo)
                it.expandStackAndSelectBubble(
                    taskInfo,
                    /* dragData= */ null,
                    EntryPoint.APP_HANDLE_MENU,
                )
            }
        }
    }

    private fun getDefaultDensityDpi(): Int = context.resources.displayMetrics.densityDpi

    // TODO: b/457313894 - remove this method once IDesktopModeImpl is moved to a separate class.
    /** Creates a new instance of the external interface to pass to another process. */
    @VisibleForTesting
    public fun createExternalInterface(
        callingUserIdProvider: () -> Int = { Binder.getCallingUserHandle().identifier }
    ): ExternalInterfaceBinder =
        IDesktopModeImpl(
            shellController,
            recentsTransitionStateTracker,
            this,
            desktopRemoteListener,
            callingUserIdProvider,
        )

    /**
     * Perform checks required on drag move. Create/release fullscreen indicator as needed.
     * Different sources for x and y coordinates are used due to different needs for each: We want
     * split transitions to be based on input coordinates but fullscreen transition to be based on
     * task edge coordinate.
     *
     * @param taskInfo the task being dragged.
     * @param taskSurface SurfaceControl of dragged task.
     * @param displayId displayId of the input event.
     * @param inputX x coordinate of input. Used for checks against left/right edge of screen.
     * @param inputY y coordinate of input. Used for checks about cross display drag.
     * @param taskBounds bounds of dragged task. Used for checks against status bar height.
     */
    fun onDragPositioningMove(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
        displayId: Int,
        inputX: Float,
        inputY: Float,
        taskBounds: Rect,
    ) {
        if (taskInfo.windowingMode != WINDOWING_MODE_FREEFORM) return
        snapController.removeTaskIfTiled(taskInfo.displayId, taskInfo.taskId)

        val indicator =
            getOrCreateVisualIndicator(
                taskInfo,
                taskSurface,
                displayId,
                DragStartState.FROM_FREEFORM,
            )
        // If it's a cross display drag, the taskBounds need to be converted to local coordinate.
        val taskTop =
            if (taskInfo.displayId != displayId) {
                val taskDisplayLayout = displayController.getDisplayLayout(taskInfo.displayId)
                val currentDisplayLayout = displayController.getDisplayLayout(displayId)
                if (taskDisplayLayout != null && currentDisplayLayout != null) {
                    val taskBoundsGlobalDp =
                        taskDisplayLayout.localPxToGlobalDp(taskBounds.left, taskBounds.top)
                    currentDisplayLayout
                        .globalDpToLocalPx(taskBoundsGlobalDp.x, taskBoundsGlobalDp.y)
                        .y
                } else {
                    // Failed to do the conversion, fallback to use cursor position.
                    ProtoLog.e(
                        WM_SHELL_DESKTOP_MODE,
                        "onDragPositioningMove: Failed to get display layout for displayId=%d" +
                            " or taskInfo.displayId=%d, fallback to use cursor coordinate.",
                        displayId,
                        taskInfo.displayId,
                    )
                    inputY
                }
            } else {
                taskBounds.top.toFloat()
            }
        val indicatorType = indicator.calculateIndicatorType(PointF(inputX, taskTop))
        visualIndicatorUpdateScheduler.schedule(
            displayId,
            indicatorType,
            inputX,
            inputY,
            taskBounds,
            indicator,
        )
    }

    fun updateVisualIndicator(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl?,
        displayId: Int,
        inputX: Float,
        taskTop: Float,
        dragStartState: DragStartState,
    ): IndicatorType {
        return getOrCreateVisualIndicator(taskInfo, taskSurface, displayId, dragStartState)
            .updateIndicatorType(PointF(inputX, taskTop))
    }

    fun getDesktopScrimController(): DesktopScrimController {
        return desktopScrimController
    }

    @VisibleForTesting
    fun getOrCreateVisualIndicator(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl?,
        displayId: Int,
        dragStartState: DragStartState,
    ): DesktopModeVisualIndicator {
        // If the visual indicator has the wrong start state, it was never cleared from a previous
        // drag event and needs to be cleared
        if (visualIndicator != null && visualIndicator?.dragStartState != dragStartState) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Visual indicator from previous motion event was never released",
            )
            releaseVisualIndicator()
        }
        if (visualIndicator != null && displayId != visualIndicator?.displayId) {
            releaseVisualIndicator()
        }
        // If the visual indicator does not exist, create it.
        val indicator =
            visualIndicator
                ?: DesktopModeVisualIndicator(
                    desktopExecutor,
                    mainExecutor,
                    syncQueue,
                    taskInfo,
                    displayController,
                    if (ENABLE_BUG_FIXES_FOR_SECONDARY_DISPLAY.isTrue) {
                        displayController.getDisplayContext(displayId)
                    } else {
                        context
                    },
                    taskSurface,
                    rootTaskDisplayAreaOrganizer,
                    dragStartState,
                    bubbleController.getOrNull()?.bubbleDropTargetBoundsProvider,
                    bubbleFeatureConfig,
                    snapController,
                    displayId,
                )
        if (visualIndicator == null) visualIndicator = indicator
        return indicator
    }

    /**
     * Perform checks required on drag end. If indicator indicates a windowing mode change, perform
     * that change. Otherwise, ensure bounds are up to date.
     *
     * @param taskInfo the task being dragged.
     * @param taskSurface the leash of the task being dragged.
     * @param inputCoordinate the coordinates of the motion event
     * @param currentDragBounds the current bounds of where the visible task is (might be actual
     *   task bounds or just task leash)
     * @param validDragArea the bounds of where the task can be dragged within the display.
     * @param dragStartBounds the bounds of the task before starting dragging.
     * @return true if caller needs to clear the window drag indicators by itself.
     */
    fun onDragPositioningEnd(
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
        inputCoordinate: PointF,
        currentDragBounds: Rect,
        validDragArea: Rect,
        dragStartBounds: Rect,
        motionEvent: MotionEvent,
    ): Boolean {
        if (taskInfo.configuration.windowConfiguration.windowingMode != WINDOWING_MODE_FREEFORM) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "onDragPositioningEnd: taskId=%d not in freeform mode, returning early",
                taskInfo.taskId,
            )
            return true
        }

        val indicator =
            getVisualIndicator()
                ?: run {
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "onDragPositioningEnd: taskId=%d indicator is null, returning early",
                        taskInfo.taskId,
                    )
                    return true
                }
        val indicatorType =
            indicator.updateIndicatorType(
                PointF(inputCoordinate.x, currentDragBounds.top.toFloat())
            )

        var needDragIndicatorCleanup = true
        when (indicatorType) {
            IndicatorType.TO_FULLSCREEN_INDICATOR -> {
                val shouldMaximizeWhenDragToTopEdge =
                    rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(motionEvent.displayId)
                if (shouldMaximizeWhenDragToTopEdge) {
                    dragToMaximizeDesktopTask(taskInfo, taskSurface, currentDragBounds, motionEvent)
                } else {
                    desktopModeUiEventLogger.log(
                        taskInfo,
                        DesktopUiEventEnum.DESKTOP_WINDOW_APP_HEADER_DRAG_TO_FULL_SCREEN,
                    )
                    moveToFullscreenWithAnimation(
                        taskInfo,
                        Point(currentDragBounds.left, currentDragBounds.top),
                        DesktopModeTransitionSource.TASK_DRAG,
                    )
                }
                if (Flags.enableTaskVisibilityDuringVeiledResize()) {
                    // Cleanup is suppressed because the custom transition takes responsibility
                    // for hiding/releasing the visual indicator at the coordinated start frame
                    needDragIndicatorCleanup = false
                }
            }
            IndicatorType.TO_SPLIT_LEFT_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HEADER_DRAG_TO_TILE_TO_LEFT,
                )
                val snapped =
                    handleSnapResizingTaskOnDrag(
                        taskInfo,
                        SnapPosition.LEFT,
                        taskSurface,
                        currentDragBounds,
                        dragStartBounds,
                        motionEvent,
                    )
                if (Flags.enableTaskVisibilityDuringVeiledResize() && snapped) {
                    // Cleanup is suppressed because the custom transition takes responsibility
                    // for hiding/releasing the visual indicator at the coordinated start frame
                    needDragIndicatorCleanup = false
                }
            }
            IndicatorType.TO_SPLIT_RIGHT_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HEADER_DRAG_TO_TILE_TO_RIGHT,
                )
                val snapped =
                    handleSnapResizingTaskOnDrag(
                        taskInfo,
                        SnapPosition.RIGHT,
                        taskSurface,
                        currentDragBounds,
                        dragStartBounds,
                        motionEvent,
                    )
                if (Flags.enableTaskVisibilityDuringVeiledResize() && snapped) {
                    // Cleanup is suppressed because the custom transition takes responsibility
                    // for hiding/releasing the visual indicator at the coordinated start frame
                    needDragIndicatorCleanup = false
                }
            }
            IndicatorType.NO_INDICATOR,
            IndicatorType.TO_BUBBLE_LEFT_INDICATOR,
            IndicatorType.TO_BUBBLE_RIGHT_INDICATOR -> {
                // TODO(b/391928049): add support fof dragging desktop apps to a bubble
                // TODO: b/391928049 - Explore coexistence between restoring bounds and bubbles
                val repository = userRepositories.getProfile(taskInfo.userId)
                repository.removeBoundsBeforeSnapOrMaximize(taskInfo.taskId)
                if (
                    !desktopState.isEligibleWindowDropTarget(motionEvent.displayId, taskInfo.taskId)
                ) {
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "onDragPositioningEnd: taskId=%d ineligible drop target displayId=%d, " +
                            "resetting surface to %s",
                        taskInfo.taskId,
                        motionEvent.displayId,
                        dragStartBounds,
                    )
                    // The task surface was moved off-screen during the drag operation.
                    // If the window is dropped on an ineligible display, this resets
                    // the surface to its original position.
                    val t = transactionPool.acquire()
                    t.setPosition(
                        taskSurface,
                        dragStartBounds.left.toFloat(),
                        dragStartBounds.top.toFloat(),
                    )
                    t.apply()
                    transactionPool.release(t)
                    releaseVisualIndicator()
                    return true
                }

                // Create a copy so that we can animate from the current bounds if we end up having
                // to snap the surface back without a WCT change.
                val destinationBounds = Rect(currentDragBounds)
                // If task bounds are outside valid drag area, snap them inward
                DragPositioningCallbackUtility.snapTaskBoundsIfNecessary(
                    destinationBounds,
                    validDragArea,
                )
                val newDisplayId = motionEvent.displayId
                val displayAreaInfo = rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(newDisplayId)
                val isCrossDisplayDrag =
                    newDisplayId != taskInfo.getDisplayId() && displayAreaInfo != null

                if (!isCrossDisplayDrag && destinationBounds == dragStartBounds) {
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "onDragPositioningEnd: taskId=%d no change in bounds and same display, " +
                            "resetting to original location %s",
                        taskInfo.taskId,
                        dragStartBounds,
                    )
                    // There's no actual difference between the start and end bounds, so while a
                    // WCT change isn't needed, the dragged surface still needs to be snapped back
                    // to its original location.
                    if (destinationBounds != currentDragBounds) {
                        // If task's position needs to be changed from the current bounds, animate
                        // the bounds change
                        returnToDragStartAnimator.start(
                            taskInfo.taskId,
                            taskSurface,
                            startBounds = currentDragBounds,
                            endBounds = dragStartBounds,
                        )
                    } else {
                        // Set the task bounds even if there is no difference between the current
                        // bounds and destination bounds in case that task surface was moved off
                        // screen during the drag
                        val t = transactionPool.acquire()
                        t.setPosition(
                            taskSurface,
                            destinationBounds.left.toFloat(),
                            destinationBounds.top.toFloat(),
                        )
                        t.apply()
                        transactionPool.release(t)
                    }
                    releaseVisualIndicator()
                    return true
                }

                val prevDisplayLayout = displayController.getDisplayLayout(taskInfo.getDisplayId())
                val prevCaptionInsets =
                    prevDisplayLayout?.let { taskInfo.freeformCaptionInsets(prevDisplayLayout) }
                        ?: 0
                var transition: IBinder? = null
                val cuj =
                    if (isCrossDisplayDrag) {
                        CUJ_DESKTOP_MODE_CROSS_DISPLAY_DRAG_WINDOW_RELEASE
                    } else {
                        CUJ_DESKTOP_MODE_DRAG_WINDOW_RELEASE
                    }
                interactionJankMonitor.begin(taskSurface, context, handler, cuj, "drag_release")
                if (isCrossDisplayDrag) {
                    val captionInsetsDp = prevDisplayLayout?.pxToDp(prevCaptionInsets)?.toInt() ?: 0
                    val destDisplayLayout = displayController.getDisplayLayout(newDisplayId)
                    val captionInsets = destDisplayLayout?.dpToPx(captionInsetsDp)?.toInt() ?: 0
                    val constrainedBounds =
                        MultiDisplayDragMoveBoundsCalculator.constrainBoundsForDisplay(
                            destinationBounds,
                            destDisplayLayout,
                            taskInfo.isResizeable,
                            inputCoordinate.x,
                            captionInsets,
                        )
                    transition =
                        moveToDisplay(
                            taskInfo,
                            newDisplayId,
                            constrainedBounds,
                            windowDragTransitionHandler,
                            enterReason = EnterReason.APP_HANDLE_DRAG,
                        )
                } else {
                    // Update task bounds so that the task position will match the position of its
                    // leash
                    val wct = WindowContainerTransaction()
                    wct.setBounds(taskInfo.token, destinationBounds)

                    transition = windowDragTransitionHandler.startTransition(wct, taskInfo.taskId)
                }
                transition?.let {
                    desktopTasksTransitionObserver.addPendingUserBoundsChangeTransition(it)
                }
                releaseVisualIndicator()
                needDragIndicatorCleanup = false
            }
            IndicatorType.TO_DESKTOP_INDICATOR -> {
                throw IllegalArgumentException(
                    "Should not be receiving TO_DESKTOP_INDICATOR for " + "a freeform task."
                )
            }
        }
        // A freeform drag-move ended, remove the indicator immediately.
        releaseVisualIndicator()

        // We don't update the taskbar corner rounding of the new display as it's done each resize
        // operation method (e.g., [toggleDesktopTaskSize]) accordingly.
        if (taskInfo.displayId != motionEvent.displayId) {
            // The window has moved to a new display, both of the display needs to be updated
            desktopScrimController.updateDesktopScrimIfNeeded(
                motionEvent.displayId,
                taskInfo.userId,
            )
        }
        return needDragIndicatorCleanup
    }

    /**
     * Cancel the drag-to-desktop transition.
     *
     * @param taskInfo the task being dragged.
     */
    fun onDragPositioningCancelThroughStatusBar(taskInfo: RunningTaskInfo) {
        if (useMixpatcher()) {
            dragAppHandleTransition.cancelDrag()
        } else {
            interactionJankMonitor.cancel(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
            cancelDragToDesktop(taskInfo)
        }
    }

    /**
     * Perform checks required when drag ends under status bar area.
     *
     * @param displayId the displayId of the input event.
     * @param taskInfo the task being dragged.
     * @param y height of drag, to be checked against status bar height.
     * @return the [IndicatorType] used for the resulting transition
     */
    fun onDragPositioningEndThroughStatusBar(
        displayId: Int,
        inputCoordinates: PointF,
        taskInfo: RunningTaskInfo,
        taskSurface: SurfaceControl,
    ): IndicatorType {
        // End the drag_hold CUJ interaction.
        if (!useMixpatcher()) {
            interactionJankMonitor.end(CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD)
        }
        val indicator = getVisualIndicator() ?: return IndicatorType.NO_INDICATOR
        val indicatorType = indicator.updateIndicatorType(inputCoordinates)
        when (indicatorType) {
            IndicatorType.TO_DESKTOP_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_DRAG_TO_DESKTOP_MODE,
                )
                if (useMixpatcher()) {
                    dragAppHandleTransition.finishDragToDesktop(taskInfo)
                } else {
                    latencyTracker.onActionStart(
                        LatencyTracker.ACTION_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG
                    )
                    if (
                        taskInfo.configuration.windowConfiguration.windowingMode ==
                            WINDOWING_MODE_MULTI_WINDOW
                    ) {
                        interactionJankMonitor.begin(
                            taskSurface,
                            context,
                            handler,
                            CUJ_DESKTOP_MODE_MOVE_FROM_SPLIT_SCREEN,
                        )
                    } else {
                        // Start a new jank interaction for the drag release to desktop window
                        // animation.
                        val jankConfigBuilder =
                            InteractionJankMonitor.Configuration.Builder.withSurface(
                                    CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_RELEASE,
                                    context,
                                    taskSurface,
                                    handler,
                                )
                                .setTimeout(APP_HANDLE_DRAG_CUJ_TIMEOUT_MS)
                                .setTag("to_desktop")
                        interactionJankMonitor.begin(jankConfigBuilder)
                    }
                    finalizeDragToDesktop(taskInfo)
                }
            }
            IndicatorType.NO_INDICATOR,
            IndicatorType.TO_FULLSCREEN_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_DRAG_TO_FULL_SCREEN,
                )
                if (useMixpatcher()) {
                    dragAppHandleTransition.finishDragToFullscreen()
                } else {
                    cancelDragToDesktop(taskInfo)
                }
            }
            IndicatorType.TO_SPLIT_LEFT_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_DRAG_TO_SPLIT_SCREEN,
                )
                requestSplit(taskInfo, leftOrTop = true)
            }
            IndicatorType.TO_SPLIT_RIGHT_INDICATOR -> {
                desktopModeUiEventLogger.log(
                    taskInfo,
                    DesktopUiEventEnum.DESKTOP_WINDOW_APP_HANDLE_DRAG_TO_SPLIT_SCREEN,
                )
                requestSplit(taskInfo, leftOrTop = false)
            }
            IndicatorType.TO_BUBBLE_LEFT_INDICATOR -> {
                requestFloat(taskInfo, left = true)
            }
            IndicatorType.TO_BUBBLE_RIGHT_INDICATOR -> {
                requestFloat(taskInfo, left = false)
            }
        }
        return indicatorType
    }

    /**
     * Notifies the controller that a transition for a drag resize operation has started.
     *
     * @param transition the transition of a drag resize operation.
     * @param taskId the ID of the task being resized.
     */
    fun onDragResizeTransitionStarted(transition: IBinder, taskId: Int) {
        desktopTasksTransitionObserver.addPendingUserBoundsChangeTransition(transition, taskId)
    }

    /** Update the exclusion region for a specified task */
    fun onExclusionRegionChanged(taskId: Int, exclusionRegion: Region) {
        userRepositories.current.updateTaskExclusionRegions(taskId, exclusionRegion)
    }

    /** Remove a previously tracked exclusion region for a specified task. */
    fun removeExclusionRegionForTask(taskId: Int) {
        userRepositories.current.removeExclusionRegion(taskId)
    }

    /**
     * Adds a listener to find out about changes in the visibility of freeform tasks.
     *
     * @param listener the listener to add.
     * @param callbackExecutor the executor to call the listener on.
     */
    fun addVisibleTasksListener(listener: VisibleTasksListener, callbackExecutor: Executor) {
        userRepositories.current.addVisibleTasksListener(listener, callbackExecutor)
    }

    /**
     * Adds a listener to find out about desk changes.
     *
     * @param listener the listener to add.
     * @param callbackExecutor the executor to call the listener on.
     */
    fun addDeskChangeListener(listener: DeskChangeListener, callbackExecutor: Executor) {
        userRepositories.current.addDeskChangeListener(listener, callbackExecutor)
    }

    /**
     * Remove a listener to find out about desk changes.
     *
     * @param listener the listener to remove.
     */
    fun removeDeskChangeListener(listener: DeskChangeListener) {
        userRepositories.current.removeDeskChangeListener(listener)
    }

    /**
     * Adds a listener to track changes to desktop task gesture exclusion regions
     *
     * @param listener the listener to add.
     * @param callbackExecutor the executor to call the listener on.
     */
    fun setTaskRegionListener(listener: Consumer<Region>, callbackExecutor: Executor) {
        userRepositories.current.setExclusionRegionListener(listener, callbackExecutor)
    }

    // TODO(b/358114479): Move this implementation into a separate class.
    override fun onUnhandledDrag(
        launchIntent: PendingIntent,
        @UserIdInt userId: Int,
        dragEvent: DragEvent,
        onFinishCallback: Consumer<Boolean>,
    ): Boolean {
        val destinationDisplay = dragEvent.displayId
        if (
            !desktopState.isDesktopModeSupportedOnDisplay(destinationDisplay) ||
                // Ignore DesktopWallpaperActivity because it can be a focused fullscreen activity
                // in an empty desk, where we should handle the drag and drop request.
                getFocusedNonDesktopTasks(destinationDisplay, userId).any {
                    !DesktopWallpaperActivity.isWallpaperTask(it)
                }
        ) {
            // Destination display does not support desktop or has focused
            // non-freeform task; ignore the drop.
            return false
        }

        val launchComponent = getComponent(launchIntent)
        if (!multiInstanceHelper.supportsMultiInstanceSplit(launchComponent, userId)) {
            // TODO(b/320797628): Should only return early if there is an existing running task, and
            //                    notify the user as well. But for now, just ignore the drop.
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Dropped intent does not support multi-instance")
            return false
        }
        val taskInfo =
            shellTaskOrganizer.getRunningTaskInfo(focusTransitionObserver.globallyFocusedTaskId)
                ?: return false
        // TODO(b/358114479): Update drag and drop handling to give us visibility into when another
        //  window will accept a drag event. This way, we can hide the indicator when we won't
        //  be handling the transition here, allowing us to display the indicator accurately.
        //  For now, we create the indicator only on drag end and immediately dispose it.
        val indicatorType =
            updateVisualIndicator(
                taskInfo,
                dragEvent.dragSurface,
                destinationDisplay,
                dragEvent.x,
                dragEvent.y,
                DragStartState.DRAGGED_INTENT,
            )
        releaseVisualIndicator()
        val windowingMode =
            when (indicatorType) {
                IndicatorType.TO_FULLSCREEN_INDICATOR -> {
                    WINDOWING_MODE_FULLSCREEN
                }
                // NO_INDICATOR can result from a cross-display drag.
                IndicatorType.TO_SPLIT_LEFT_INDICATOR,
                IndicatorType.TO_SPLIT_RIGHT_INDICATOR,
                IndicatorType.TO_DESKTOP_INDICATOR,
                IndicatorType.NO_INDICATOR -> {
                    WINDOWING_MODE_FREEFORM
                }
                else -> error("Invalid indicator type: $indicatorType")
            }
        val displayLayout = displayController.getDisplayLayout(destinationDisplay) ?: return false

        val newWindowBounds = Rect()
        when (indicatorType) {
            IndicatorType.TO_DESKTOP_INDICATOR,
            IndicatorType.NO_INDICATOR -> {
                // Inherit parent's bounds.
                newWindowBounds.set(taskInfo.configuration.windowConfiguration.bounds)
                positionDragAndDropBounds(newWindowBounds, dragEvent)
            }
            IndicatorType.TO_SPLIT_RIGHT_INDICATOR -> {
                newWindowBounds.set(getSnapBounds(destinationDisplay, SnapPosition.RIGHT))
            }
            IndicatorType.TO_SPLIT_LEFT_INDICATOR -> {
                newWindowBounds.set(getSnapBounds(destinationDisplay, SnapPosition.LEFT))
            }
            else -> {
                // Use empty bounds for the fullscreen case.
            }
        }
        // Start a new transition to launch the app
        val opts =
            ActivityOptions.makeBasic().apply {
                launchWindowingMode = windowingMode
                launchBounds = newWindowBounds
                pendingIntentBackgroundActivityStartMode =
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                pendingIntentLaunchFlags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                splashScreenStyle = SPLASH_SCREEN_STYLE_ICON
                launchDisplayId = destinationDisplay
            }
        if (windowingMode == WINDOWING_MODE_FULLSCREEN) {
            dragAndDropFullscreenCookie = Binder()
            opts.setLaunchCookie(dragAndDropFullscreenCookie)
        }
        val wct = WindowContainerTransaction()
        wct.sendPendingIntent(launchIntent, null, opts.toBundle())
        if (windowingMode == WINDOWING_MODE_FREEFORM) {
            val deskId = getOrCreateDefaultDeskId(destinationDisplay, userId) ?: return false
            startLaunchTransition(
                TRANSIT_OPEN,
                wct,
                launchingTaskId = null,
                deskId = deskId,
                displayId = destinationDisplay,
                userId = userId,
                dragEvent = dragEvent,
                requestedTaskBounds = opts.getLaunchBounds(),
                flexibleLaunchSize = opts.getFlexibleLaunchSize(),
            )
        } else {
            transitions.startTransition(TRANSIT_OPEN, wct, null)
        }

        // Report that this is handled by the listener
        onFinishCallback.accept(true)

        // We've assumed responsibility of cleaning up the drag surface, so do that now
        // TODO(b/320797628): Do an actual animation here for the drag surface
        val t = transactionPool.acquire()
        t.remove(dragEvent.dragSurface)
        t.apply()
        transactionPool.release(t)
        return true
    }

    private fun onWallpaperTouch(displayId: Int, isSingleTap: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "onWallpaperTouch: displayId=%d, isSingleTap=%b",
            displayId,
            isSingleTap,
        )
        if (isSingleTap) {
            peekHomeScreen(displayId)
        } else {
            moveFocusedTaskToFront(displayId)
        }
    }

    private fun moveFocusedTaskToFront(displayId: Int) {
        // Moving a focused app or a wallpaper window on the touched display to front to make
        // the display focused. (b/440655802)
        mainScopeImmediate.launch {
            val focusedTaskId = focusTransitionObserver.getFocusedTaskIdOnDisplay(displayId)
            if (focusedTaskId != INVALID_TASK_ID) {
                val taskInfo = shellTaskOrganizer.getRunningTaskInfo(focusedTaskId)
                if (taskInfo != null) {
                    ProtoLog.v(
                        WM_SHELL_DESKTOP_MODE,
                        "onWallpaperTouch: reordering focused task to front, displayId=%d",
                        displayId,
                    )
                    val wct = WindowContainerTransaction()
                    wct.reorder(taskInfo.token, true /* onTop */, true /* includingParents */)
                    transitions.startTransition(TRANSIT_TO_FRONT, wct, null)
                }
            }
        }
    }

    private fun peekHomeScreen(displayId: Int) {
        mainScopeImmediate.launch {
            if (
                enableHomeScreenPeeking() && !desktopHomeScreenPeekController.isPeeking(displayId)
            ) {
                desktopHomeScreenPeekController.peek(displayId)
            }
        }
    }

    override fun onUserChanged(newUserId: Int, userContext: Context) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onUserChanged previousUserId=%d, newUserId=%d",
            shellController.currentUserId,
            newUserId,
        )
        updateCurrentUser(newUserId)
    }

    private fun updateCurrentUser(newUserId: Int) {
        snapController.onUserChange(newUserId)
    }

    /** Called when a task's info changes. */
    fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
        if (Flags.disableDesktopWindowingFullImmersive()) {
            return
        }
        val repository = userRepositories.getProfile(taskInfo.userId)
        val inImmersive = repository.isTaskInFullImmersiveState(taskInfo.taskId)
        val requestingImmersive = taskInfo.requestingImmersive
        val isRecentsTransitionRunning =
            recentsTransitionStateTracker
                .forDisplay(taskInfo.displayId)
                ?.isRecentsTransitionRunning() ?: false
        if (inImmersive && !requestingImmersive && !isRecentsTransitionRunning) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "onTaskInfoChanged taskId=%d stopped requesting immersive," +
                    " breaking out of desktop-immersive mode",
                taskInfo.taskId,
            )
            // Exit immersive if the app is no longer requesting it.
            val reason = DesktopImmersiveController.ExitReason.APP_NOT_IMMERSIVE
            desktopImmersiveController.ifPresent { it.moveTaskToNonImmersive(taskInfo, reason) }
        }
    }

    private fun dump(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix  "
        pw.println("${prefix}DesktopTasksController")
        desktopConfig.dump(pw, innerPrefix)
        userRepositories.dump(pw, innerPrefix)
        if (Flags.showDesktopExperienceDevOption()) {
            dumpFlags(pw, prefix)
        }
    }

    private fun dumpFlags(pw: PrintWriter, prefix: String) {
        val flagPrefix = "$prefix  "
        fun dumpFlag(
            name: String,
            flagNameWidth: Int,
            value: Boolean,
            flagValue: Boolean,
            overridable: Boolean,
        ) {
            val spaces = " ".repeat(flagNameWidth - name.length)
            pw.println(
                "${flagPrefix}Flag $name$spaces - $value (default: $flagValue, overridable: $overridable)"
            )
        }

        fun dumpFlag(flag: DesktopExperienceFlags, flagNameWidth: Int) {
            dumpFlag(flag.flagName, flagNameWidth, flag.isTrue, flag.flagValue, flag.isOverridable)
        }

        fun dumpFlag(flag: DesktopExperienceFlag, flagNameWidth: Int) {
            dumpFlag(flag.flagName, flagNameWidth, flag.isTrue, flag.flagValue, flag.isOverridable)
        }
        pw.println("${prefix}DesktopExperienceFlags")
        pw.println(
            "$prefix  Status: ${if (DesktopExperienceFlags.getToggleOverride()) "enabled" else "disabled"}"
        )
        val maxEnumFlagName = DesktopExperienceFlags.entries.maxOf { it.flagName.length }
        for (flag in DesktopExperienceFlags.entries) {
            dumpFlag(flag, maxEnumFlagName + 1)
        }
        val registeredFlags = DesktopExperienceFlags.getRegisteredFlags()
        val maxRegisteredFlagName = registeredFlags.maxOf { it.flagName.length }
        pw.println("${prefix}DesktopExperienceFlags.DesktopExperienceFlag")
        for (flag in registeredFlags) {
            dumpFlag(flag, maxRegisteredFlagName + 1)
        }
    }

    /** Returns whether the given display is in Desktop Mode. */
    fun isDisplayInDesktopMode(displayId: Int): Boolean =
        desktopState.isDesktopModeSupportedOnDisplay(displayId) &&
            // TODO: b/440645027 - Simplify this call.
            userRepositories.current.getDeskDisplayStateForRemote().any {
                it.displayId == displayId && it.activeDeskId != INVALID_DISPLAY
            }

    @VisibleForTesting
    fun setTaskbarIconPositionLocator(taskbarIconPositionLocator: ITaskbarIconPositionLocator?) =
        desktopMixedTransitionHandler.setTaskbarIconPositionLocator(taskbarIconPositionLocator)

    /**
     * Called when keyguard occluded task changed.
     *
     * @return necessary actions needed before the transition start. That is necessary to ensure the
     *   cleanup to exit a desktop is executed first.
     */
    fun onKeyguardOccludingTaskChanged(
        taskInfo: RunningTaskInfo,
        wct: WindowContainerTransaction,
    ): RunOnTransitStart? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "onKeyguardOccludingTaskChanged: displayId=%d taskId=%d",
            taskInfo.displayId,
            taskInfo.taskId,
        )

        val forceExitDesktop = Flags.exitDesktopOnKeyguardOccludeBugfix()
        val exitAction =
            getDeskExitAction(
                triggerTaskId = taskInfo.taskId,
                displayId = taskInfo.displayId,
                userId = taskInfo.userId,
                triggerSite = "onKeyguardOccludingTaskChanged",
                forceExitDesktop = forceExitDesktop,
            )
        return addMoveToFullscreenChanges(
            wct = wct,
            taskInfo = taskInfo,
            exitAction = exitAction,
            destinationDisplayId = DEFAULT_DISPLAY,
        )
    }

    /** The interface for calls from outside the host process. */
    @BinderThread
    private class IDesktopModeImpl(
        private var shellController: ShellController?,
        private var recentsTransitionStateTracker: RecentsTransitionStateTracker?,
        private var controller: DesktopTasksController?,
        private val desktopRemoteListener: DesktopRemoteListener,
        private val callingUserIdProvider: () -> Int = { Binder.getCallingUserHandle().identifier },
    ) : IDesktopMode.Stub(), ExternalInterfaceBinder {

        private lateinit var remoteListener:
            SingleInstanceRemoteListener<DesktopTasksController, IDesktopTaskListener>
        // The user id of the user who set the latest [IDesktopTaskListener].
        private var taskListenerUserId: Int? = null

        init {
            remoteListener =
                SingleInstanceRemoteListener<DesktopTasksController, IDesktopTaskListener>(
                    controller,
                    { c ->
                        run {
                            val userId = taskListenerUserId
                            if (userId == null) {
                                ProtoLog.wtf(
                                    WM_SHELL_DESKTOP_MODE,
                                    "IDesktopModeImpl: register: null taskListenerUserId",
                                )
                                return@run
                            }
                            syncInitialState(c, userId)
                            registerListeners(userId)
                        }
                    },
                    { c ->
                        run {
                            val userId = taskListenerUserId
                            if (userId == null) {
                                ProtoLog.wtf(
                                    WM_SHELL_DESKTOP_MODE,
                                    "IDesktopModeImpl: unregister: null taskListenerUserId",
                                )
                                return@run
                            }
                            unregisterListeners(userId)
                        }
                    },
                )
        }

        /** Invalidates this instance, preventing future calls from updating the controller. */
        override fun invalidate() {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "IDesktopModeImpl: invalidate, taskListenerUserId=%d",
                taskListenerUserId,
            )
            if (taskListenerUserId != null) {
                remoteListener.unregister()
            }
            taskListenerUserId = null
            controller = null
            shellController = null
            recentsTransitionStateTracker = null
        }

        override fun createDesk(displayId: Int) {
            executeRemoteCallWithTaskPermission(controller, "createDesk") { c ->
                c.createDesk(displayId)
            }
        }

        override fun removeDesk(deskId: Int, transitionSource: DesktopModeTransitionSource) {
            executeRemoteCallWithTaskPermission(controller, "removeDesk") { c ->
                c.removeDesk(
                    deskId = deskId,
                    exitReason = transitionSource.getExitReason(),
                    shouldEndUpAtHome = false,
                    skipWallpaperAndHomeOrdering = true,
                )
            }
        }

        override fun removeAllDesks(transitionSource: DesktopModeTransitionSource) {
            executeRemoteCallWithTaskPermission(controller, "removeAllDesks") { c ->
                c.removeAllDesks(
                    exitReason = transitionSource.getExitReason(),
                    shouldEndUpAtHome = false,
                    skipWallpaperAndHomeOrdering = true,
                )
            }
        }

        override fun activateDesk(
            deskId: Int,
            remoteTransition: RemoteTransition?,
            taskIdInFront: Int,
            transitionSource: DesktopModeTransitionSource,
        ) {
            executeRemoteCallWithTaskPermission(controller, "activateDesk") { c ->
                c.activateDesk(
                    deskId = deskId,
                    remoteTransition = remoteTransition,
                    taskIdToReorderToFront =
                        if (taskIdInFront != INVALID_TASK_ID) taskIdInFront else null,
                    enterReason = transitionSource.getEnterReason(),
                )
            }
        }

        override fun showDesktopApps(
            displayId: Int,
            remoteTransition: RemoteTransition?,
            taskIdInFront: Int,
            transitionSource: DesktopModeTransitionSource,
        ) {
            executeRemoteCallWithTaskPermission(controller, "showDesktopApps") { c ->
                c.showDesktopApps(
                    displayId = displayId,
                    remoteTransition = remoteTransition,
                    taskIdToReorderToFront =
                        if (taskIdInFront != INVALID_TASK_ID) taskIdInFront else null,
                    transitionSource = transitionSource,
                )
            }
        }

        override fun showDesktopApp(
            taskId: Int,
            remoteTransition: RemoteTransition?,
            toFrontReason: DesktopTaskToFrontReason,
        ) {
            executeRemoteCallWithTaskPermission(controller, "showDesktopApp") { c ->
                c.moveTaskToFront(
                    taskId = taskId,
                    remoteTransition = remoteTransition,
                    unminimizeReason = toFrontReason.toUnminimizeReason(),
                )
            }
        }

        override fun minimizeDesktopApp(taskId: Int) {
            executeRemoteCallWithTaskPermission(controller, "minimizeDesktopApp") { c ->
                val taskInfo = c.shellTaskOrganizer.getRunningTaskInfo(taskId)
                if (taskInfo != null) {
                    c.minimizeTask(taskInfo, MinimizeReason.TASKBAR_ICON_TAP)
                }
            }
        }

        override fun moveToFullscreen(
            taskId: Int,
            transitionSource: DesktopModeTransitionSource,
            remoteTransition: RemoteTransition?,
        ) {
            executeRemoteCallWithTaskPermission(controller, "moveToFullscreen") { c ->
                c.moveToFullscreen(taskId, transitionSource, remoteTransition)
            }
        }

        override fun stashDesktopApps(displayId: Int) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "IDesktopModeImpl: stashDesktopApps is deprecated")
        }

        override fun hideStashedDesktopApps(displayId: Int) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "IDesktopModeImpl: hideStashedDesktopApps is deprecated",
            )
        }

        override fun onDesktopSplitSelectChoice(taskInfo: RunningTaskInfo?) {
            executeRemoteCallWithTaskPermission(controller, "onDesktopSplitSelectChoice") { c ->
                c.onDesktopSplitSelectChoice(taskInfo)
            }
        }

        override fun onSplitSelectAnimationStarted(taskId: Int) {
            executeRemoteCallWithTaskPermission(controller, "onSplitSelectAnimationStarted") { c ->
                c.onSplitSelectAnimationStarted(taskId)
            }
        }

        override fun onSplitSelectionActive(displayId: Int) {
            executeRemoteCallWithTaskPermission(controller, "onSplitSelectionActive") { c ->
                c.onSplitSelectionActive(displayId)
            }
        }

        override fun setTaskListener(listener: IDesktopTaskListener?) {
            val callingUserId = callingUserIdProvider()
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "IDesktopModeImpl: set task listener=%s callingUserId=%d taskListenerUserId=%d",
                listener,
                callingUserId,
                taskListenerUserId,
            )
            executeRemoteCallWithTaskPermission(controller, "setTaskListener") { _ ->
                if (listener != null) {
                    if (taskListenerUserId != null) {
                        remoteListener.unregister()
                    }
                    taskListenerUserId = callingUserId
                    remoteListener.register(listener)
                } else {
                    remoteListener.unregister()
                    taskListenerUserId = null
                }
            }
        }

        override fun moveToDesktop(
            taskId: Int,
            transitionSource: DesktopModeTransitionSource,
            remoteTransition: RemoteTransition?,
            callback: IMoveToDesktopCallback?,
        ) {
            executeRemoteCallWithTaskPermission(controller, "moveTaskToDesktop") { c ->
                val transition =
                    c.moveTaskToDefaultDeskAndActivate(
                        taskId,
                        transitionSource = transitionSource,
                        remoteTransition = remoteTransition,
                    )
                if (remoteTransition == null && transition != null) {
                    c.addPendingCallbackToOverview(transition, callback)
                }
            }
        }

        override fun moveToDesk(
            taskId: Int,
            deskId: Int,
            transitionSource: DesktopModeTransitionSource,
            callback: IMoveToDeskCallback?,
        ) {
            executeRemoteCallWithTaskPermission(controller, "moveTaskToDesk") { c ->
                val task =
                    c.shellTaskOrganizer.getRunningTaskInfo(taskId)
                        ?: c.recentTasksController?.findTaskInBackground(taskId)

                if (task == null) {
                    val result =
                        MoveToDeskResult().apply {
                            type = MoveToDeskResultType.FAILURE_TASK_NOT_FOUND
                        }
                    callback?.onMoveToDeskResult(result)
                    return@executeRemoteCallWithTaskPermission
                }

                val userId = task.userId
                val repository = c.userRepositories.getProfile(userId)

                // Check if desk exists
                if (!repository.getAllDeskIds().contains(deskId)) {
                    ProtoLog.w(WM_SHELL_DESKTOP_MODE, "moveToDesk: Desk does not exist")
                    val result =
                        MoveToDeskResult().apply {
                            type = MoveToDeskResultType.FAILURE_DESK_NOT_FOUND
                        }
                    callback?.onMoveToDeskResult(result)
                    return@executeRemoteCallWithTaskPermission
                }

                val isOverviewVisible =
                    c.shellController.isOverviewVisible(repository.getDisplayForDesk(deskId))
                val isDragAndDrop =
                    com.android.launcher3.Flags.enableTasksDragAndDropInOverview() &&
                        isOverviewVisible

                val activatesDesk = !isDragAndDrop
                if (activatesDesk && callback != null) {
                    // We don't support moveToDeskCallback for activateDesk = true (normal
                    // activation)
                    val result = MoveToDeskResult().apply { type = MoveToDeskResultType.FAILURE }
                    callback.onMoveToDeskResult(result)
                } else if (activatesDesk) {
                    c.moveTaskToDeskAndActivate(
                        taskId = taskId,
                        deskId = deskId,
                        userId = userId,
                        transitionSource = transitionSource,
                    )
                } else {
                    val taskIdToMinimize = c.getTaskIdToMinimize(deskId, task)
                    val started =
                        c.moveTaskToDeskNoActivate(
                            taskId = taskId,
                            deskId = deskId,
                            userId = userId,
                            taskIdToMinimize = taskIdToMinimize,
                        )
                    if (started == null) {
                        val result =
                            MoveToDeskResult().apply { type = MoveToDeskResultType.FAILURE }
                        callback?.onMoveToDeskResult(result)
                    } else if (callback != null) {
                        c.addPendingCallbackToOverview(started, callback, taskIdToMinimize)
                    }
                }
            }
        }

        override fun removeDefaultDeskInDisplay(
            displayId: Int,
            transitionSource: DesktopModeTransitionSource,
        ) {
            executeRemoteCallWithTaskPermission(controller, "removeDefaultDeskInDisplay") { c ->
                c.removeDefaultDeskInDisplay(
                    displayId = displayId,
                    exitReason = transitionSource.getExitReason(),
                )
            }
        }

        override fun moveToExternalDisplay(
            taskId: Int,
            transitionSource: DesktopModeTransitionSource,
        ) {
            executeRemoteCallWithTaskPermission(controller, "moveTaskToExternalDisplay") { c ->
                c.moveToNextDisplay(taskId, enterReason = transitionSource.getEnterReason())
            }
        }

        override fun startLaunchIntentTransition(
            pendingIntent: PendingIntent?,
            options: Bundle?,
            displayId: Int,
        ) {
            executeRemoteCallWithTaskPermission(controller, "startLaunchIntentTransition") { c ->
                c.startLaunchIntentTransition(pendingIntent, options, displayId)
            }
        }

        override fun setTaskbarIconPositionLocator(
            iconPositionLocator: ITaskbarIconPositionLocator?
        ) {
            executeRemoteCallWithTaskPermission(controller, "setTaskbarIconPositionLocator") { c ->
                c.setTaskbarIconPositionLocator(iconPositionLocator)
            }
        }

        private fun syncInitialState(c: DesktopTasksController, userId: Int) {
            remoteListener.call { l ->
                val displayState =
                    c.userRepositories.getProfile(userId).getDeskDisplayStateForRemote()
                val canCreateDesks = c.canCreateDesks(userId)

                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "IDesktopModeImpl: syncInitialState displayState=%s canCreateDesks=%b",
                    displayState.map { it.formatted() }.joinToString(", "),
                    canCreateDesks,
                )
                l.onListenerConnected(displayState, canCreateDesks)
            }
        }

        private fun registerListeners(userId: Int) {
            desktopRemoteListener.register(remoteListener, userId)
        }

        private fun unregisterListeners(userId: Int) {
            desktopRemoteListener.unregister(userId)
        }
    }

    companion object {
        // Timeout used for CUJ_DESKTOP_MODE_ENTER_APP_HANDLE_DRAG_HOLD/RELEASE, this is longer than
        // the default timeout to avoid timing out in the middle of a drag action.
        private val APP_HANDLE_DRAG_CUJ_TIMEOUT_MS: Long = TimeUnit.SECONDS.toMillis(10L)

        private const val TAG = "DesktopTasksController"

        fun useMixpatcher() = Flags.transitMixpatcherBase() && Flags.transitMixpatcherDesktop()

        private fun DesktopTaskToFrontReason.toUnminimizeReason(): UnminimizeReason =
            when (this) {
                DesktopTaskToFrontReason.UNKNOWN -> UnminimizeReason.UNKNOWN
                DesktopTaskToFrontReason.TASKBAR_TAP -> UnminimizeReason.TASKBAR_TAP
                DesktopTaskToFrontReason.ALT_TAB -> UnminimizeReason.ALT_TAB
                DesktopTaskToFrontReason.TASKBAR_MANAGE_WINDOW ->
                    UnminimizeReason.TASKBAR_MANAGE_WINDOW
            }

        /** Returns child task from two focused tasks in split screen mode. */
        fun getSplitFocusedTask(task1: RunningTaskInfo, task2: RunningTaskInfo) =
            if (task1.taskId == task2.parentTaskId) task2 else task1

        @JvmField
        /**
         * A placeholder for a synthetic transition that isn't backed by a true system transition.
         */
        val SYNTHETIC_TRANSITION: IBinder = Binder()
    }

    /**
     * A utility to schedule a desk deactivation to be executed when Overview hides. Used when the
     * recents transition ends but overview isn't hidden yet.
     */
    private class DeskDeactivationFromOverviewScheduler(
        shellController: ShellController,
        private val controller: DesktopTasksController,
        private val displayController: DisplayController,
    ) {
        private val displayIdToScheduledDeactivations = mutableMapOf<Int, MutableList<Request>>()

        init {
            shellController.addOverviewVisibilityChangeListener(
                object : OverviewVisibilityChangeListener {
                    override fun onOverviewHidden(displayId: Int) {
                        if (displayController.getDisplay(displayId) == null) {
                            // If request was the result of disconnect, disconnect will handle
                            // desk removal/deactivation; just clear the request below.
                            ProtoLog.i(
                                WM_SHELL_DESKTOP_MODE,
                                "onOverviewHidden: deactivation request for displayId=%d" +
                                    "ignored because display does not exist",
                                displayId,
                            )
                            displayIdToScheduledDeactivations[displayId]?.clear()
                            return
                        }
                        displayIdToScheduledDeactivations[displayId]?.forEach { request ->
                            ProtoLog.v(
                                WM_SHELL_DESKTOP_MODE,
                                "onOverviewHidden: deactivating desk request=%s",
                                request,
                            )
                            controller.deactivateDesk(
                                deskId = request.deskId,
                                userId = request.userId,
                                // No need to clean up the wallpaper / home when coming
                                // from Overview.
                                skipWallpaperAndHomeOrdering = true,
                                exitReason = ExitReason.RETURN_HOME_OR_OVERVIEW,
                            )
                        }
                        displayIdToScheduledDeactivations[displayId]?.clear()
                    }
                }
            )
        }

        /** Schedule a deactivation for [deskId]. */
        fun schedule(deskId: Int, displayId: Int, userId: Int) {
            if (displayId !in displayIdToScheduledDeactivations) {
                displayIdToScheduledDeactivations[displayId] = mutableListOf()
            }
            displayIdToScheduledDeactivations[displayId]?.add(Request(deskId, userId))
        }

        /** Cancel any scheduled deactivations for [deskId]. */
        fun cancel(deskId: Int, displayId: Int, userId: Int) {
            displayIdToScheduledDeactivations[displayId]?.removeIf { request ->
                request.deskId == deskId && request.userId == userId
            }
        }

        private data class Request(val deskId: Int, val userId: Int)
    }

    /** The positions on a screen that a task can snap to. */
    enum class SnapPosition {
        RIGHT,
        LEFT,
    }
}
