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
package com.android.wm.shell.splitscreen

import android.app.ActivityManager.RunningTaskInfo
import android.app.IActivityTaskManager
import android.content.Context
import android.os.Handler
import android.os.IBinder
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_OPEN
import android.window.RemoteTransition
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import com.android.internal.logging.InstanceId
import com.android.internal.protolog.ProtoLog
import com.android.launcher3.icons.IconProvider
import com.android.wm.shell.RootDisplayAreaOrganizer
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayImeController
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.LaunchAdjacentController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.common.split.SplitLayout
import com.android.wm.shell.common.split.SplitState
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.packageupdate.PackageUpdateController
import com.android.wm.shell.protolog.ShellProtoLogGroup
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.TransactionPool
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.shared.split.SplitLaunchRequest
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.WindowDecorViewModel
import com.google.android.msdl.domain.MSDLPlayer
import java.util.Optional

class StageCoordinator2 : StageCoordinator {
    private val DEBUG = false
    private val TAG = "2x1Split"

    private val layoutPolicy: LayoutPolicy = LayoutPolicy()
    private val layoutUtils: LayoutNodeUtils = LayoutNodeUtils()
    private var recursiveSplitLayout: RecursiveSplitLayout? = null
    private var splitRootTaskInfo: RunningTaskInfo? = null
    private var splitRootLeash: SurfaceControl? = null

    constructor(
        context: Context,
        displayId: Int,
        syncQueue: SyncTransactionQueue?,
        taskOrganizer: ShellTaskOrganizer?,
        displayController: DisplayController?,
        displayImeController: DisplayImeController?,
        displayInsetsController: DisplayInsetsController?,
        transitions: Transitions?,
        transactionPool: TransactionPool?,
        iconProvider: IconProvider?,
        mainExecutor: ShellExecutor?,
        mainHandler: Handler?,
        recentTasks: Optional<RecentTasksController?>?,
        launchAdjacentController: LaunchAdjacentController?,
        windowDecorViewModel: Optional<WindowDecorViewModel?>?,
        splitState: SplitState?,
        desktopTasksController: Optional<DesktopTasksController?>?,
        desktopUserRepositories: Optional<DesktopUserRepositories?>?,
        rootTDAOrganizer: RootTaskDisplayAreaOrganizer?,
        rootDisplayAreaOrganizer: RootDisplayAreaOrganizer?,
        desktopState: DesktopState?,
        activityTaskManager: IActivityTaskManager?,
        msdlPlayer: MSDLPlayer?,
        bubbleHelper: Optional<BubbleHelper?>?,
        packageUpdateController: Optional<PackageUpdateController?>?,
    ) : super(
        context,
        displayId,
        syncQueue,
        taskOrganizer,
        displayController,
        displayImeController,
        displayInsetsController,
        transitions,
        transactionPool,
        iconProvider,
        mainExecutor,
        mainHandler,
        recentTasks,
        launchAdjacentController,
        windowDecorViewModel,
        splitState,
        desktopTasksController,
        desktopUserRepositories,
        rootTDAOrganizer,
        rootDisplayAreaOrganizer,
        desktopState,
        activityTaskManager,
        msdlPlayer,
        bubbleHelper,
        packageUpdateController,
    ) {
        mStageOrderOperator =
            StageOrderOperator(
                mContext,
                mTaskOrganizer,
                mDisplayId,
                this, /*stageListenerCallbacks*/
                mSyncQueue,
                iconProvider!!,
                mWindowDecorViewModel,
                mBubbleHelper,
            )
    }

    internal constructor(
        context: Context?,
        displayId: Int,
        syncQueue: SyncTransactionQueue?,
        taskOrganizer: ShellTaskOrganizer?,
        mainStage: StageTaskListener?,
        sideStage: StageTaskListener?,
        displayController: DisplayController?,
        displayImeController: DisplayImeController?,
        displayInsetsController: DisplayInsetsController?,
        splitLayout: SplitLayout?,
        transitions: Transitions?,
        transactionPool: TransactionPool?,
        mainExecutor: ShellExecutor?,
        mainHandler: Handler?,
        recentTasks: Optional<RecentTasksController?>?,
        launchAdjacentController: LaunchAdjacentController?,
        windowDecorViewModel: Optional<WindowDecorViewModel?>?,
        splitState: SplitState?,
        desktopTasksController: Optional<DesktopTasksController?>?,
        desktopUserRepositories: Optional<DesktopUserRepositories?>?,
        rootTDAOrganizer: RootTaskDisplayAreaOrganizer?,
        rootDisplayAreaOrganizer: RootDisplayAreaOrganizer?,
        desktopState: DesktopState?,
        activityTaskManager: IActivityTaskManager?,
        msdlPlayer: MSDLPlayer?,
        bubbleHelper: Optional<BubbleHelper?>?,
        packageUpdateController: Optional<PackageUpdateController?>?,
    ) : super(
        context,
        displayId,
        syncQueue,
        taskOrganizer,
        mainStage,
        sideStage,
        displayController,
        displayImeController,
        displayInsetsController,
        splitLayout,
        transitions,
        transactionPool,
        mainExecutor,
        mainHandler,
        recentTasks,
        launchAdjacentController,
        windowDecorViewModel,
        splitState,
        desktopTasksController,
        desktopUserRepositories,
        rootTDAOrganizer,
        rootDisplayAreaOrganizer,
        desktopState,
        activityTaskManager,
        msdlPlayer,
        bubbleHelper,
        packageUpdateController,
    )

    @Suppress("UnusedParameter")
    fun startSplitIntents(
        splitLaunchRequest: SplitLaunchRequest,
        instanceId: InstanceId,
        remoteTransition: RemoteTransition,
    ) {
        if (splitLaunchRequest !is SplitLaunchRequest.Branch) {
            throw IllegalArgumentException("Root of SplitLaunchRequest must be a Branch.")
        }

        // TODO: Use [layoutPolicy] to validate the request coming in is sensible
        //  layoutPolicy.isValid(splitLaunchRequest)

        // Create a provisional LayoutNode tree for what we're trying to enter
        val provisionalLayoutNode =
            layoutUtils.convertToProvisionalLayoutNode(splitLaunchRequest, mStageOrderOperator)
        recursiveSplitLayout?.setLayout(provisionalLayoutNode)
        val layoutResult = recursiveSplitLayout?.calculateLayout()
        val executor = SplitLaunchRequestExecutor(mStageOrderOperator, mContext.packageName)
        val wct = WindowContainerTransaction()
        executor.execute(splitLaunchRequest, wct)

        if (layoutResult != null) {
            prepareLeavesForSplit(provisionalLayoutNode, layoutResult, wct)
        }

        mSplitTransitions.startEnterTransition(
            TRANSIT_OPEN,
            wct,
            this /* handler */,
            splitLaunchRequest,
            remoteTransition,
        )
    }

    /**
     * Sets the wct bounds for the stages in the leaves that are part of the given layout tree in
     * [proposedTree]. This should have been run through [LayoutEngine] prior to calling this.
     */
    private fun prepareLeavesForSplit(
        proposedTree: LayoutNode,
        layoutResult: CalculatedBounds,
        wct: WindowContainerTransaction,
    ) {
        when (proposedTree) {
            is BranchNode -> {
                proposedTree.children.forEach { prepareLeavesForSplit(it, layoutResult, wct) }
            }
            is LeafNode -> {
                val stage = proposedTree.stageTaskListener
                val bounds = layoutResult.leafNodeBounds[proposedTree]
                if (bounds != null) {
                    wct.setBounds(stage.mRootTaskInfo.token, bounds)
                }
            }
        }
    }

    /** Called when the overall split root task is created. */
    override fun onTaskAppeared(taskInfo: RunningTaskInfo, rootTaskLeash: SurfaceControl) {
        super.onTaskAppeared(taskInfo, rootTaskLeash)
        if (splitRootTaskInfo != null || taskInfo.hasParentTask()) {
            throw java.lang.IllegalArgumentException("$this\n Unknown task appeared: $taskInfo")
        }
        splitRootTaskInfo = taskInfo
        splitRootLeash = rootTaskLeash
        if (recursiveSplitLayout == null) {
            recursiveSplitLayout = RecursiveSplitLayout(taskInfo.configuration)
        }
    }

    override fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
        super.onTaskInfoChanged(taskInfo)
        if (taskInfo.taskId == splitRootTaskInfo?.taskId) {
            recursiveSplitLayout?.onConfigurationChanged(taskInfo.configuration)
        }
    }

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        if (DEBUG) {
            for (change in info.changes) {
                ProtoLog.d(
                    ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                    "SC2#startAnimation: %s",
                    change,
                )
            }
        }
        if (!mSplitTransitions.isPendingTransition(transition)) {
            // TODO: Copy over whatever we're doing from StageCoordinator
        } else if (mSplitTransitions.isPendingEnter(transition)) {
            // The final bounds are already set, so here we just need to handle the animation.
            // For now, just apply the start transaction and finish.
            startTransaction.apply()
            finishCallback.onTransitionFinished(null)
            mSplitTransitions.mPendingEnter = null
            notifySplitAnimationStatus(false)
            return true
        }
        return super.startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCallback,
        )
    }
}
