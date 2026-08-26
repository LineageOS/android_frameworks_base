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
package com.android.wm.shell.desktopmode.multidesks

import android.annotation.SuppressLint
import android.app.ActivityManager.RecentTaskInfo
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityOptions
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.FullscreenRequestHandler.REQUEST_ALLOW_MODE_ENTER
import android.app.TaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.windowingModeToString
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Trace
import android.util.SparseArray
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.DesktopExperienceFlags
import android.window.TaskCreationParams
import android.window.TaskPropertiesRequest
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.core.util.forEach
import androidx.core.util.valueIterator
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.LaunchAdjacentController
import com.android.wm.shell.desktopmode.createActivityOptionsForStartTask
import com.android.wm.shell.desktopmode.desktopfirst.isDisplayDesktopFirst
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer.OnCreateCallback
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter

/**
 * A [DesksOrganizer] that uses root tasks as the container of each desk.
 *
 * Note that root tasks are reusable between multiple users at the same time, and may also be
 * pre-created to have one ready for the first entry to the default desk, so root-task existence
 * does not imply a formal desk exists to the user.
 */
class RootTaskDesksOrganizer(
    shellInit: ShellInit,
    shellCommandHandler: ShellCommandHandler,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val launchAdjacentController: LaunchAdjacentController,
    private val rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
) : DesksOrganizer, ShellTaskOrganizer.TaskListener {

    private val createDeskRootRequests = mutableListOf<CreateDeskRequest>()
    @VisibleForTesting val deskRootsByDeskId = SparseArray<DeskRoot>()
    private val createDeskMinimizationRootRequests =
        mutableListOf<CreateDeskMinimizationRootRequest>()
    @VisibleForTesting
    val deskMinimizationRootsByDeskId: MutableMap<Int, DeskMinimizationRoot> = mutableMapOf()
    private val removeDeskRootRequests = mutableSetOf<Int>()
    @VisibleForTesting val childLeashes = SparseArray<SurfaceControl>()
    private val onTaskInfoChangedListeners = mutableListOf<(RunningTaskInfo) -> Unit>()
    private val onTaskVanishedListeners = mutableListOf<(RunningTaskInfo) -> Unit>()
    private var backPressedOnDeskListener: ((task: RunningTaskInfo) -> Unit)? = null

    init {
        shellInit.addInitCallback({ shellCommandHandler.addDumpCallback(this::dump, this) }, this)
    }

    override fun isDeskCreationInProgress(displayId: Int, userId: Int): Boolean {
        return createDeskRootRequests.any { request ->
            request.displayId == displayId &&
                (!Flags.uniqueGlobalDeskIds() || request.userId == userId)
        }
    }

    override fun warmUpDefaultDesk(displayId: Int, userId: Int) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "warmUpDefaultDesk in displayId=%d userId=%d",
            displayId,
            userId,
        )
        // Check if a desk in this display is already created.
        deskRootsByDeskId.forEach { deskId, root ->
            val matchesDisplay =
                root.taskInfo.displayId == displayId && deskId !in removeDeskRootRequests
            val matchesUser = !Flags.uniqueGlobalDeskIds() || root.userId == userId
            if (matchesDisplay && matchesUser) {
                // A desk already exists.
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "warmUpDefaultDesk found existing desk root: %d, ignoring",
                    deskId,
                )
                return
            }
        }
        if (isDeskCreationInProgress(displayId, userId)) {
            // There isn't one ready yet, but a request for one is already in progress.
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "warmUpDefaultDesk found existing request in progress, ignoring",
            )
            return
        }
        if (Flags.uniqueGlobalDeskIds()) {
            createDeskRoot(displayId, userId = userId, isWarmupRequest = true) { deskId ->
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "warmUpDefaultDesk created new desk root: %d",
                    deskId,
                )
            }
        } else {
            // Request a new one, but do not associate to the user.
            createDeskRoot(displayId, userId = null, isWarmupRequest = true) { deskId ->
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "warmUpDefaultDesk created new desk root: %d",
                    deskId,
                )
            }
        }
    }

    override fun createDesk(displayId: Int, userId: Int, callback: OnCreateCallback) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "createDesk in displayId=%d userId=%d", displayId, userId)
        // Find an existing desk that is not yet used by this user.
        val unassignedDesk = firstUnassignedDesk(displayId, userId)
        if (unassignedDesk != null) {
            if (Flags.uniqueGlobalDeskIds()) {
                unassignedDesk.userId = userId
                unassignedDesk.isClaimed = true
            } else {
                unassignedDesk.users.add(userId)
            }
            callback.onCreated(unassignedDesk.deskId)
            return
        }
        val unassignedRequest =
            if (Flags.uniqueGlobalDeskIds()) {
                // Find an in-progress warm-up request for this user, so we can attach to it
                // immediately.
                createDeskRootRequests.firstOrNull { it.userId == userId && it.isWarmupRequest }
            } else {
                // When there is an in-progress request without a user (as would be the case for a
                // warm up request), use that for this create request instead of creating another
                // root.
                createDeskRootRequests.firstOrNull { it.userId == null }
            }
        if (unassignedRequest != null) {
            createDeskRootRequests.remove(unassignedRequest)
            createDeskRootRequests +=
                unassignedRequest.copy(
                    userId = userId,
                    isWarmupRequest = false,
                    onCreateCallback = { deskId ->
                        unassignedRequest.onCreateCallback.onCreated(deskId)
                        callback.onCreated(deskId)
                    },
                )
            return
        }
        // Must request a new root.
        createDeskRoot(displayId, userId, isWarmupRequest = false, callback)
    }

    @Deprecated("Use createDesk() instead.", replaceWith = ReplaceWith("createDesk()"))
    override fun createDeskImmediate(displayId: Int, userId: Int): Int? {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "createDeskImmediate in displayId=%d userId=%d",
            displayId,
            userId,
        )
        // Find an existing desk that is not yet used by this user.
        val unassignedDesk = firstUnassignedDesk(displayId, userId)
        if (unassignedDesk != null) {
            if (Flags.uniqueGlobalDeskIds()) {
                unassignedDesk.userId = userId
                unassignedDesk.isClaimed = true
            } else {
                unassignedDesk.users.add(userId)
            }
            return unassignedDesk.deskId
        }
        return null
    }

    private fun firstUnassignedDesk(displayId: Int, userId: Int): DeskRoot? {
        if (!Flags.uniqueGlobalDeskIds()) {
            return deskRootsByDeskId
                .valueIterator()
                .asSequence()
                .filterNot { desk -> userId in desk.users }
                .filterNot { desk -> desk.deskId in removeDeskRootRequests }
                .firstOrNull { desk -> desk.taskInfo.displayId == displayId }
        }
        return deskRootsByDeskId
            .valueIterator()
            .asSequence()
            .filter { desk -> desk.userId == userId && !desk.isClaimed }
            .filterNot { desk -> desk.deskId in removeDeskRootRequests }
            .firstOrNull { desk -> desk.taskInfo.displayId == displayId }
    }

    private fun createDeskRoot(
        displayId: Int,
        userId: Int?,
        isWarmupRequest: Boolean = false,
        callback: OnCreateCallback,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "createDeskRoot in display: %d for user: %d",
            displayId,
            userId,
        )
        val taskProperties =
            TaskPropertiesRequest()
                .setReparentOnDisplayRemoval(
                    DesktopExperienceFlags.ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue
                )
        if (Flags.freeformDeprecationEnabled()) {
            taskProperties.setCanLeafTasksResizeFreely(true)
            taskProperties.setIsTaskMoveAllowed(true)
        }
        val params =
            TaskCreationParams.Builder()
                .setName("Desk")
                .setDisplayId(displayId)
                .setWindowingMode(WINDOWING_MODE_FREEFORM)
                .setTaskPropertiesRequest(taskProperties)
                .build()
        val taskAppearedInfo = shellTaskOrganizer.createTask(params, this)
        if (taskAppearedInfo == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "createDeskRoot failed to create task for displayId=%d userId=%d",
                displayId,
                userId,
            )
            return
        }
        val deskId = taskAppearedInfo.taskInfo.taskId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "createDeskRoot created desk root using taskId=%d",
            deskId,
        )
        createDeskRootRequests +=
            CreateDeskRequest(
                deskId = deskId,
                displayId = displayId,
                userId = userId,
                onCreateCallback = callback,
                isWarmupRequest = isWarmupRequest,
            )
        val token = taskAppearedInfo.taskInfo.token
        val wct = WindowContainerTransaction()
        wct.setInterceptBackPressedOnTaskRoot(token, /* interceptBackPressed= */ true)
        if (Flags.delegateRequestFullscreenHandlingToShell()) {
            // Let any desktop task request to enter fullscreen mode.
            wct.setFullscreenRequestAllowMode(token, REQUEST_ALLOW_MODE_ENTER)
        }
        wct.setHandlePackageUpdateForRootContainer(token, /* handlePackageUpdate= */ true)
        if (Flags.disallowOverrideBoundsForOrganizedLeafTasksByDefault()) {
            wct.setAllowOverrideBoundsForOrganizedChildTasks(token, true)
        }
        if (!wct.isEmpty) {
            shellTaskOrganizer.applyTransaction(wct)
        }
    }

    override fun removeDesk(wct: WindowContainerTransaction, deskId: Int, userId: Int) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "removeDesk %d for userId=%d", deskId, userId)
        val deskRoot = deskRootsByDeskId[deskId]
        if (deskRoot == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "removeDesk attempted to remove non-existent desk=%d",
                deskId,
            )
            return
        }
        updateLaunchRoot(wct, deskId, enabled = false)
        if (!Flags.uniqueGlobalDeskIds()) {
            deskRoot.users.remove(userId)
            if (deskRoot.users.isEmpty()) {
                // No longer in use by any users, remove it completely.
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "removeDesk %d is no longer used by any users, removing it completely",
                    deskId,
                )
                removeDeskRootRequests.add(deskId)
                wct.removeRootTask(deskRoot.token)
                deskMinimizationRootsByDeskId[deskId]?.let { root ->
                    wct.removeRootTask(root.token)
                }
            }
            return
        }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "removeDesk %d removing it completely for user %d",
            deskId,
            userId,
        )
        removeDeskRootRequests.add(deskId)
        wct.removeRootTask(deskRoot.token)
        deskMinimizationRootsByDeskId[deskId]?.let { root -> wct.removeRootTask(root.token) }
    }

    override fun moveDeskToDisplay(
        wct: WindowContainerTransaction,
        deskId: Int,
        displayId: Int,
        onTop: Boolean,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveDeskToDisplay deskId=%d, displayId=%d, toTop=%b",
            deskId,
            displayId,
            onTop,
        )
        val displayAreaInfo =
            checkNotNull(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)) {
                "DisplayAreaInfo not found for displayId=$displayId"
            }
        val root = checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        wct.reparent(root.token, displayAreaInfo.token, onTop)

        val minimizationRoot =
            deskMinimizationRootsByDeskId[deskId]
                ?: error("Minimization root not found for desk: $deskId")
        wct.reparent(minimizationRoot.token, displayAreaInfo.token, /* onTop= */ false)
        // Core display policy will change the desk's windowing mode to UNDEFINED, causing desk
        // (and children) to become fullscreen via inheritance. Set the desk to FREEFORM explicitly
        // to prevent this when the changes merge.
        // TODO: b/491858802 - add policy to set the windowing mode on reparent so that this
        // correction isn't needed.
        wct.setWindowingMode(root.token, WINDOWING_MODE_FREEFORM)
        wct.setWindowingMode(minimizationRoot.token, WINDOWING_MODE_FREEFORM)
        wct.setDensityDpi(root.token, Configuration.DENSITY_DPI_UNDEFINED)
        wct.setDensityDpi(minimizationRoot.token, Configuration.DENSITY_DPI_UNDEFINED)
    }

    override fun activateDesk(wct: WindowContainerTransaction, deskId: Int, skipReorder: Boolean) {
        Trace.instant(
            Trace.TRACE_TAG_WINDOW_MANAGER,
            "RootTaskDesksOrganizer#activateDesk: $deskId",
        )
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "activateDesk %d", deskId)
        val root = checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        if (!skipReorder) wct.reorder(root.token, /* onTop= */ true)
        updateLaunchRoot(wct, deskId, enabled = true)
        updateTaskMoveAllowed(wct, root.taskInfo.displayId, deskActivated = true)
        wct.setReparentLeafTaskIfRelaunch(root.token, /* reparentLeafTaskIfRelaunch */ false)
    }

    override fun deactivateDesk(
        wct: WindowContainerTransaction,
        deskId: Int,
        skipReorder: Boolean,
    ) {
        Trace.instant(
            Trace.TRACE_TAG_WINDOW_MANAGER,
            "RootTaskDesksOrganizer#deactivateDesk: $deskId",
        )
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "deactivateDesk %d", deskId)
        val root = deskRootsByDeskId[deskId]
        if (root == null) {
            // This is possible because a deactivation might be requested soon after a removal as
            // part of the same two-part recents transition (so not the same WCT), so if the
            // removal (all the way through onTaskVanish) is faster than the second part of the
            // transition, the desk root will have been removed already. See b/427563407.
            // No-op in this case, since the desk is already gone anyway it doesn't matter whether
            // it is deactivated.
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "Attempted to deactivate non-existent desk=%d",
                deskId,
            )
            return
        }
        if (!skipReorder) wct.reorder(root.taskInfo.token, /* onTop= */ false)
        updateLaunchRoot(wct, deskId, enabled = false)
        updateTaskMoveAllowed(wct, root.taskInfo.displayId, deskActivated = false)
        wct.setReparentLeafTaskIfRelaunch(root.token, /* reparentLeafTaskIfRelaunch */ true)
    }

    override fun addLaunchDeskToActivityOptions(activityOptions: ActivityOptions, deskId: Int) {
        val root = checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        activityOptions.launchRootTask = root.token
    }

    override fun showDesk(deskId: Int, transaction: SurfaceControl.Transaction) {
        val root = deskRootsByDeskId[deskId]
        if (root != null) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "showDesk: deskId=%d", deskId)
            transaction.show(root.leash)
        } else {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "showDesk: desk not found: %d", deskId)
        }
    }

    override fun hideDesk(deskId: Int, transaction: SurfaceControl.Transaction) {
        val root = deskRootsByDeskId[deskId]
        if (root != null) {
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "hideDesk: deskId=%d", deskId)
            transaction.hide(root.leash)
        } else {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "hideDesk: desk not found: %d", deskId)
        }
    }

    override fun reparentToDesk(
        deskId: Int,
        sc: SurfaceControl,
        t: SurfaceControl.Transaction,
    ): Boolean {
        val root = deskRootsByDeskId[deskId]
        return if (root != null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "reparentToDesk: surface reparented to desk %d",
                deskId,
            )
            t.reparent(sc, root.leash)
            true
        } else {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "reparentToDesk: desk not found: %d", deskId)
            false
        }
    }

    private fun updateLaunchRoot(wct: WindowContainerTransaction, deskId: Int, enabled: Boolean) {
        val root = checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        if (root.isLaunchRootRequested == enabled) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "updateLaunchRoot desk=%d launch root already set to enabled=%b",
                deskId,
                enabled,
            )
            return
        }
        root.isLaunchRootRequested = enabled
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "updateLaunchRoot changing desk=%d launch root to enabled=%b",
            deskId,
            enabled,
        )
        if (enabled) {
            wct.setLaunchRoot(
                /* container= */ root.taskInfo.token,
                /* windowingModes= */ intArrayOf(WINDOWING_MODE_FREEFORM, WINDOWING_MODE_UNDEFINED),
                /* activityTypes= */ intArrayOf(ACTIVITY_TYPE_UNDEFINED, ACTIVITY_TYPE_STANDARD),
            )
        } else {
            wct.setLaunchRoot(
                /* container= */ root.taskInfo.token,
                /* windowingModes= */ null,
                /* activityTypes= */ null,
            )
        }
    }

    private fun updateTaskMoveAllowed(
        wct: WindowContainerTransaction,
        displayId: Int,
        deskActivated: Boolean,
    ) {
        // If the display is desktop-first, we want to keep TDA#isTaskMoveAllowed true.
        // LINT.IfChange(updateTaskMoveAllowed)
        if (rootTaskDisplayAreaOrganizer.isDisplayDesktopFirst(displayId)) {
            return
        }
        // LINT.ThenChange(/libs/WindowManager/Shell/src/com/android/wm/shell/desktopmode/desktopfirst/DesktopDisplayModeController.kt:setIsTaskMoveAllowed)
        val displayAreaInfo =
            checkNotNull(rootTaskDisplayAreaOrganizer.getDisplayAreaInfo(displayId)) {
                "DisplayAreaInfo not found for displayId=$displayId"
            }
        wct.setIsTaskMoveAllowed(displayAreaInfo.token, deskActivated)
    }

    override fun moveTaskToDesk(
        wct: WindowContainerTransaction,
        deskId: Int,
        task: TaskInfo,
        minimized: Boolean,
        toTop: Boolean,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "moveTaskToDesk task=%d desk=%d minimized=%b",
            task.taskId,
            deskId,
            minimized,
        )
        val root = deskRootsByDeskId[deskId] ?: error("Root not found for desk: $deskId")
        if (task is RecentTaskInfo) {
            wct.startTask(task.taskId, createActivityOptionsForStartTask(deskId, this).toBundle())
        }
        wct.setWindowingMode(task.token, WINDOWING_MODE_UNDEFINED)
        if (!minimized) {
            wct.reparent(task.token, root.taskInfo.token, toTop)
        } else {
            minimizeTaskInner(
                wct = wct,
                deskId = deskId,
                task = task,
                // It's ok to move a task directly into the minimization root.
                enforceTaskInDesk = false,
            )
        }
    }

    override fun reorderTaskToFront(
        wct: WindowContainerTransaction,
        deskId: Int,
        task: RunningTaskInfo,
    ) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "reorderTaskToFront task=%d desk=%d", task.taskId, deskId)
        val root = deskRootsByDeskId[deskId] ?: error("Root not found for desk: $deskId")
        if (task.taskId in root.children) {
            wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
            return
        }
        val minimizationRoot =
            checkNotNull(deskMinimizationRootsByDeskId[deskId]) {
                "Minimization root not found for desk: $deskId"
            }
        if (task.taskId in minimizationRoot.children) {
            unminimizeTask(wct, deskId, task)
            wct.reorder(task.token, /* onTop= */ true, /* includingParents= */ true)
            return
        }
        ProtoLog.e(
            WM_SHELL_DESKTOP_MODE,
            "Attempted to reorder task=%d in desk=%d but it was not a child",
            task.taskId,
            deskId,
        )
    }

    override fun minimizeTask(wct: WindowContainerTransaction, deskId: Int, task: RunningTaskInfo) {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "minimizeTask task=%d desk=%d", task.taskId, deskId)
        minimizeTaskInner(wct, deskId, task, enforceTaskInDesk = true)
    }

    private fun minimizeTaskInner(
        wct: WindowContainerTransaction,
        deskId: Int,
        task: TaskInfo,
        enforceTaskInDesk: Boolean = true,
    ) {
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "minimizeTaskInner task=%d desk=%d enforceTaskInDesk=%b",
            task.taskId,
            deskId,
            enforceTaskInDesk,
        )
        val deskRoot =
            checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        val minimizationRoot =
            checkNotNull(deskMinimizationRootsByDeskId[deskId]) {
                "Minimization root not found for desk: $deskId"
            }
        val taskId = task.taskId
        if (taskId in minimizationRoot.children) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Task #%d is already minimized in desk #%d",
                taskId,
                deskId,
            )
            return
        }
        if (enforceTaskInDesk && taskId !in deskRoot.children) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Attempted to minimize task=%d in desk=%d but it was not a child",
                task.taskId,
                deskId,
            )
            return
        }
        wct.reparent(task.token, minimizationRoot.token, /* onTop= */ true)
    }

    override fun unminimizeTask(
        wct: WindowContainerTransaction,
        deskId: Int,
        task: RunningTaskInfo,
    ) {
        val taskId = task.taskId
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "unminimizeTask task=%d desk=%d", taskId, deskId)
        val deskRoot =
            checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        val minimizationRoot =
            checkNotNull(deskMinimizationRootsByDeskId[deskId]) {
                "Minimization root not found for desk: $deskId"
            }
        if (taskId in deskRoot.children) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Task #%d is already unminimized in desk=%d",
                taskId,
                deskId,
            )
            return
        }
        if (taskId !in minimizationRoot.children) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Attempted to unminimize task=%d in desk=%d but it was not a child",
                taskId,
                deskId,
            )
            return
        }
        wct.reparent(task.token, deskRoot.token, /* onTop= */ true)
    }

    override fun isDeskChange(change: TransitionInfo.Change, deskId: Int): Boolean =
        (isDeskRootChange(change) && change.taskId == deskId) ||
            (getDeskMinimizationRootInChange(change)?.deskId == deskId)

    override fun isDeskChange(change: TransitionInfo.Change): Boolean =
        isDeskRootChange(change) || getDeskMinimizationRootInChange(change) != null

    override fun getDeskIdFromChange(change: TransitionInfo.Change): Int? =
        change.takeIf { isDeskRootChange(it) }?.taskId

    override fun getDeskIdFromTaskInfo(taskInfo: TaskInfo): Int? {
        val parentTaskId = taskInfo.parentTaskId
        if (parentTaskId == INVALID_TASK_ID) return null
        if (parentTaskId in deskRootsByDeskId) return parentTaskId
        return deskMinimizationRootsByDeskId.values.find { it.rootId == parentTaskId }?.deskId
    }

    private fun isDeskRootChange(change: TransitionInfo.Change): Boolean =
        change.taskId in deskRootsByDeskId

    private fun getDeskMinimizationRootInChange(
        change: TransitionInfo.Change
    ): DeskMinimizationRoot? =
        deskMinimizationRootsByDeskId.values.find { it.rootId == change.taskId }

    private val TransitionInfo.Change.taskId: Int
        get() = taskInfo?.taskId ?: INVALID_TASK_ID

    override fun getDeskAtEnd(change: TransitionInfo.Change): Int? {
        val parentTaskId = change.taskInfo?.parentTaskId ?: return null
        if (parentTaskId in deskRootsByDeskId) {
            return parentTaskId
        }
        val deskMinimizationRoot =
            deskMinimizationRootsByDeskId.values.find { root -> root.rootId == parentTaskId }
                ?: return null
        return deskMinimizationRoot.deskId
    }

    override fun isMinimizedInDeskAtEnd(change: TransitionInfo.Change): Boolean {
        val parentTaskId = change.taskInfo?.parentTaskId ?: return false
        return deskMinimizationRootsByDeskId.values.any { root -> root.rootId == parentTaskId }
    }

    override fun isDeskActiveAtEnd(change: TransitionInfo.Change, deskId: Int): Boolean =
        change.taskInfo?.taskId == deskId &&
            change.taskInfo?.isVisibleRequested == true &&
            change.mode == TRANSIT_TO_FRONT

    override fun isTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val deskRoot =
            checkNotNull(deskRootsByDeskId[deskId]) { "Root not found for desk: $deskId" }
        val minimizationRoot =
            checkNotNull(deskMinimizationRootsByDeskId[deskId]) {
                "Minimization root not found for desk: $deskId"
            }
        return taskId in deskRoot.children || taskId in minimizationRoot.children
    }

    override fun isMinimizedInDesk(taskId: Int, deskId: Int): Boolean {
        val minimizationRoot =
            checkNotNull(deskMinimizationRootsByDeskId[deskId]) {
                "Minimization root not found for desk: $deskId"
            }
        return taskId in minimizationRoot.children
    }

    override fun addOnDesktopTaskInfoChangedListener(listener: (RunningTaskInfo) -> Unit) {
        if (listener in onTaskInfoChangedListeners) return
        onTaskInfoChangedListeners += listener
    }

    override fun addOnDesktopTaskVanishedListener(listener: (RunningTaskInfo) -> Unit) {
        if (listener in onTaskVanishedListeners) return
        onTaskVanishedListeners += listener
    }

    override fun setBackPressOnDeskListener(listener: (task: RunningTaskInfo) -> Unit) {
        backPressedOnDeskListener = listener
    }

    override fun onTaskAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
        handleTaskAppeared(taskInfo, leash)
        updateLaunchAdjacentController()
    }

    override fun onTaskInfoChanged(taskInfo: RunningTaskInfo) {
        handleTaskInfoChanged(taskInfo)
        if (
            taskInfo.taskId !in deskRootsByDeskId &&
                deskMinimizationRootsByDeskId.values.none { it.rootId == taskInfo.taskId }
        ) {
            onTaskInfoChangedListeners.forEach { onTaskInfoChangedListener ->
                onTaskInfoChangedListener(taskInfo)
            }
        }
        updateLaunchAdjacentController()
    }

    override fun onTaskVanished(taskInfo: RunningTaskInfo) {
        handleTaskVanished(taskInfo)
        if (
            taskInfo.taskId !in deskRootsByDeskId &&
                deskMinimizationRootsByDeskId.values.none { it.rootId == taskInfo.taskId }
        ) {
            onTaskVanishedListeners.forEach { onTaskVanishedListener ->
                onTaskVanishedListener(taskInfo)
            }
        }
        updateLaunchAdjacentController()
    }

    override fun onBackOnTaskRoot(
        taskInfo: RunningTaskInfo,
        isFromBackPress: Boolean,
        isOptInOnBackInvoked: Boolean,
        hasOpaqueSibling: Boolean,
    ) {
        if (!isOptInOnBackInvoked) {
            backPressedOnDeskListener?.invoke(taskInfo)
        }
    }

    // TODO(b/525152579): Needed to apply crop and position in cases where task is not
    // collected in transition changes. Can be removed once missing task resolved.
    override fun findLeashAndApplyCropAndPosition(
        taskId: Int,
        targetBounds: Rect,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
    ) {
        val leash = childLeashes.get(taskId)
        if (leash != null && !targetBounds.isEmpty) {
            val width = targetBounds.width()
            val height = targetBounds.height()
            val posX = targetBounds.left.toFloat()
            val posY = targetBounds.top.toFloat()

            startTransaction.setPosition(leash, posX, posY)
            startTransaction.setWindowCrop(leash, width, height)

            finishTransaction.setPosition(leash, posX, posY)
            finishTransaction.setWindowCrop(leash, width, height)
        }
    }

    override fun attachChildSurfaceToTask(taskId: Int, b: SurfaceControl.Builder) {
        childLeashes.get(taskId)?.let { b.setParent(it) }
    }

    private fun handleTaskAppeared(taskInfo: RunningTaskInfo, leash: SurfaceControl) {
        // Check whether this task is appearing inside a desk.
        if (taskInfo.parentTaskId in deskRootsByDeskId) {
            val deskId = taskInfo.parentTaskId
            val taskId = taskInfo.taskId
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Task #%d appeared in desk #%d", taskId, deskId)
            childLeashes.put(taskId, leash)
            addChildToDesk(taskId = taskId, deskId = deskId)
            return
        }
        // Check whether this task is appearing in a minimization root.
        val minimizationRoot =
            deskMinimizationRootsByDeskId.values.singleOrNull { it.rootId == taskInfo.parentTaskId }
        if (minimizationRoot != null) {
            val deskId = minimizationRoot.deskId
            val taskId = taskInfo.taskId
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Task #%d was minimized in desk #%d", taskId, deskId)
            childLeashes.put(taskId, leash)
            addChildToMinimizationRoot(taskId = taskId, deskId = deskId)
            return
        }
        // The appearing task is a root (either a desk or a minimization root), it should not exist
        // already.
        check(taskInfo.taskId !in deskRootsByDeskId) {
            "A root already exists for desk: ${taskInfo.taskId}"
        }
        check(deskMinimizationRootsByDeskId.values.none { it.rootId == taskInfo.taskId }) {
            "A minimization root already exists with rootId: ${taskInfo.taskId}"
        }

        val appearingInDisplayId = taskInfo.displayId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Task #%d appeared in display #%d, deskRootRequests=%s minimizationRootRequests=%s",
            taskInfo.taskId,
            appearingInDisplayId,
            createDeskRootRequests,
            createDeskMinimizationRootRequests,
        )
        // Check if there's any pending desk creation requests under this display.
        val deskRequest = createDeskRootRequests.firstOrNull {
            it.deskId == taskInfo.taskId && it.displayId == appearingInDisplayId
        }
        if (deskRequest != null) {
            // Appearing root matches desk request.
            val deskId = taskInfo.taskId
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "Desk #%d appeared", deskId)
            if (taskInfo.windowingMode != WINDOWING_MODE_FREEFORM) {
                ProtoLog.wtf(
                    WM_SHELL_DESKTOP_MODE,
                    "Desk is not in FREEFORM mode: %s. This is illegal state. Please file a bug.",
                    windowingModeToString(taskInfo.windowingMode),
                )
            }
            deskRootsByDeskId[deskId] =
                if (Flags.uniqueGlobalDeskIds()) {
                    DeskRoot(
                        deskId = deskId,
                        taskInfo = taskInfo,
                        leash = leash,
                        userId = deskRequest.userId,
                        isClaimed = !deskRequest.isWarmupRequest,
                    )
                } else {
                    DeskRoot(
                        deskId = deskId,
                        taskInfo = taskInfo,
                        leash = leash,
                        users =
                            if (deskRequest.userId != null) {
                                mutableSetOf(deskRequest.userId)
                            } else {
                                mutableSetOf()
                            },
                    )
                }
            createDeskRootRequests.remove(deskRequest)
            createDeskMinimizationRoot(
                displayId = appearingInDisplayId,
                deskId = deskId,
                callback = deskRequest.onCreateCallback,
            )
            return
        }
        // Check if there's any pending minimization container creation requests under this display.
        val deskMinimizationRootRequest = createDeskMinimizationRootRequests.firstOrNull {
            it.rootId == taskInfo.taskId && it.displayId == appearingInDisplayId
        }
        if (deskMinimizationRootRequest == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Did not find a matching desk minimization root request for task#%d in display#%d",
                taskInfo.taskId,
                taskInfo.displayId,
            )
            return
        }
        val deskId = deskMinimizationRootRequest.deskId
        ProtoLog.v(
            WM_SHELL_DESKTOP_MODE,
            "Minimization container for desk #%d appeared with id=%d",
            deskId,
            taskInfo.taskId,
        )
        val deskMinimizationRoot = DeskMinimizationRoot(deskId, taskInfo, leash)
        deskMinimizationRootsByDeskId[deskId] = deskMinimizationRoot
        createDeskMinimizationRootRequests.remove(deskMinimizationRootRequest)
        deskMinimizationRootRequest.callback.onCreated(deskId)
        hideMinimizationRoot(deskMinimizationRoot)
    }

    private fun handleTaskInfoChanged(taskInfo: RunningTaskInfo) {
        if (deskRootsByDeskId.contains(taskInfo.taskId)) {
            val deskId = taskInfo.taskId
            val previousDeskDisplayId = deskRootsByDeskId[deskId].taskInfo.displayId
            deskRootsByDeskId[deskId] = deskRootsByDeskId[deskId].copy(taskInfo = taskInfo)
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Desk #%d's task info changed in display#%d visible=%b children=%s",
                deskId,
                taskInfo.displayId,
                taskInfo.isVisible,
                deskRootsByDeskId[deskId].children,
            )
            if (taskInfo.windowingMode != WINDOWING_MODE_FREEFORM) {
                ProtoLog.wtf(
                    WM_SHELL_DESKTOP_MODE,
                    "Desk is not in FREEFORM mode: %s. This is illegal state. Please file a bug.",
                    windowingModeToString(taskInfo.windowingMode),
                )
            }
            if (previousDeskDisplayId != taskInfo.displayId) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "Desk moved from display #%d to display #%d.",
                    previousDeskDisplayId,
                    taskInfo.displayId,
                )
            }
            return
        }
        val minimizationRoot =
            deskMinimizationRootsByDeskId.values.find { root -> root.rootId == taskInfo.taskId }
        if (minimizationRoot != null) {
            deskMinimizationRootsByDeskId.remove(minimizationRoot.deskId)
            deskMinimizationRootsByDeskId[minimizationRoot.deskId] =
                minimizationRoot.copy(taskInfo = taskInfo)
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Minimization root for desk#%d task info changed",
                minimizationRoot.deskId,
            )
            return
        }

        val parentTaskId = taskInfo.parentTaskId
        if (parentTaskId in deskRootsByDeskId) {
            val deskId = taskInfo.parentTaskId
            val taskId = taskInfo.taskId
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "onTaskInfoChanged: Task #%d (visible=%b) appeared in desk #%d",
                taskId,
                taskInfo.isVisible,
                deskId,
            )
            addChildToDesk(taskId = taskId, deskId = deskId)
            return
        }
        // Check whether this task is appearing in a minimization root.
        val parentMinimizationRoot =
            deskMinimizationRootsByDeskId.values.singleOrNull { it.rootId == parentTaskId }
        if (parentMinimizationRoot != null) {
            val deskId = parentMinimizationRoot.deskId
            val taskId = taskInfo.taskId
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "onTaskInfoChanged: Task #%d was minimized in desk #%d",
                taskId,
                deskId,
            )
            addChildToMinimizationRoot(taskId = taskId, deskId = deskId)
            return
        }
        ProtoLog.e(WM_SHELL_DESKTOP_MODE, "onTaskInfoChanged: unknown task: %d", taskInfo.taskId)
    }

    private fun handleTaskVanished(taskInfo: RunningTaskInfo) {
        if (deskRootsByDeskId.contains(taskInfo.taskId)) {
            val deskId = taskInfo.taskId
            val deskRoot = deskRootsByDeskId[deskId]
            // Use the last saved taskInfo to obtain the displayId. Using the local one here will
            // return -1 since the task is not unassociated with a display.
            val displayId = deskRoot.taskInfo.displayId
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Desk #%d vanished from display #%d",
                deskId,
                displayId,
            )
            deskRootsByDeskId.remove(deskId)
            removeDeskRootRequests.remove(deskId)
            return
        }
        val deskMinimizationRoot =
            deskMinimizationRootsByDeskId.values.singleOrNull { it.rootId == taskInfo.taskId }
        if (deskMinimizationRoot != null) {
            ProtoLog.v(
                WM_SHELL_DESKTOP_MODE,
                "Minimization root for desk %d vanished",
                deskMinimizationRoot.deskId,
            )
            deskMinimizationRootsByDeskId.remove(deskMinimizationRoot.deskId)
            return
        }

        // Check whether the vanishing task was a child of any desk.
        // At this point, [parentTaskId] may be unset even if this is a task vanishing from a desk,
        // so search through each root to remove this if it's a child.
        deskRootsByDeskId.forEach { deskId, deskRoot ->
            if (deskRoot.children.remove(taskInfo.taskId)) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Task #%d vanished from desk #%d",
                    taskInfo.taskId,
                    deskId,
                )
                cleanUpChildTask(taskInfo)
                return
            }
        }
        // Check whether the vanishing task was a child of the minimized root and remove it.
        deskMinimizationRootsByDeskId.values.forEach { root ->
            val taskId = taskInfo.taskId
            if (root.children.remove(taskId)) {
                ProtoLog.v(
                    WM_SHELL_DESKTOP_MODE,
                    "Task #%d vanished from minimization root of desk #%d",
                    taskId,
                    root.deskId,
                )
                cleanUpChildTask(taskInfo)
                return
            }
        }
    }

    private fun cleanUpChildTask(taskInfo: RunningTaskInfo) {
        childLeashes.remove(taskInfo.taskId)
    }

    private fun createDeskMinimizationRoot(
        displayId: Int,
        deskId: Int,
        callback: OnCreateCallback,
    ) {
        val taskProperties =
            TaskPropertiesRequest()
                .setReparentOnDisplayRemoval(
                    DesktopExperienceFlags.ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue
                )
        val params =
            TaskCreationParams.Builder()
                .setName("MinimizedDesk_$deskId")
                .setDisplayId(displayId)
                .setWindowingMode(WINDOWING_MODE_FREEFORM)
                .setTaskPropertiesRequest(taskProperties)
                .build()
        val taskAppearedInfo = shellTaskOrganizer.createTask(params, this)
        if (taskAppearedInfo == null) {
            ProtoLog.e(
                WM_SHELL_DESKTOP_MODE,
                "Failed to create minimization root for desk #%d",
                deskId,
            )
            return
        }
        createDeskMinimizationRootRequests +=
            CreateDeskMinimizationRootRequest(
                rootId = taskAppearedInfo.taskInfo.taskId,
                displayId = displayId,
                deskId = deskId,
                callback = callback,
            )
    }

    @SuppressLint("MissingPermission")
    private fun hideMinimizationRoot(root: DeskMinimizationRoot) {
        shellTaskOrganizer.applyTransaction(
            WindowContainerTransaction().apply { setHidden(root.token, /* hidden= */ true) }
        )
    }

    private fun addChildToDesk(taskId: Int, deskId: Int) {
        deskRootsByDeskId.forEach { _, deskRoot ->
            if (deskRoot.deskId == deskId) {
                deskRoot.children.add(taskId)
            } else {
                deskRoot.children.remove(taskId)
            }
        }
        // A task cannot be in both a desk root and a minimization root at the same time, so make
        // sure to remove them if needed.
        deskMinimizationRootsByDeskId.values.forEach { root -> root.children.remove(taskId) }
    }

    private fun addChildToMinimizationRoot(taskId: Int, deskId: Int) {
        deskMinimizationRootsByDeskId.forEach { _, minimizationRoot ->
            if (minimizationRoot.deskId == deskId) {
                minimizationRoot.children += taskId
            } else {
                minimizationRoot.children -= taskId
            }
        }
        // A task cannot be in both a desk root and a minimization root at the same time, so make
        // sure to remove them if needed.
        deskRootsByDeskId.forEach { _, deskRoot -> deskRoot.children -= taskId }
    }

    private fun updateLaunchAdjacentController() {
        deskRootsByDeskId.forEach { deskId, root ->
            if (root.taskInfo.isVisible) {
                // Disable launch adjacent handling if any desk is active, otherwise the split
                // launch root and the desk root will both be eligible to take launching tasks.
                launchAdjacentController.launchAdjacentEnabled = false
                return
            }
        }
        launchAdjacentController.launchAdjacentEnabled = true
    }

    @VisibleForTesting
    data class DeskRoot(
        val deskId: Int,
        val taskInfo: RunningTaskInfo,
        val leash: SurfaceControl,
        val children: MutableSet<Int> = mutableSetOf(),
        @Deprecated("Replaced by userId when Flags.uniqueGlobalDeskIds() is true.")
        val users: MutableSet<Int> = mutableSetOf(),
        var isLaunchRootRequested: Boolean = false,
        var isTaskMoveAllowed: Boolean = false,
        var userId: Int? = null,
        var isClaimed: Boolean = false,
    ) {
        val token: WindowContainerToken = taskInfo.token
    }

    @VisibleForTesting
    data class DeskMinimizationRoot(
        val deskId: Int,
        val taskInfo: RunningTaskInfo,
        val leash: SurfaceControl,
        val children: MutableSet<Int> = mutableSetOf(),
    ) {
        val rootId: Int
            get() = taskInfo.taskId

        val token: WindowContainerToken = taskInfo.token
    }

    private data class CreateDeskRequest(
        val deskId: Int,
        val displayId: Int,
        val userId: Int?,
        val onCreateCallback: OnCreateCallback,
        val isWarmupRequest: Boolean = false,
    )

    private data class CreateDeskMinimizationRootRequest(
        val rootId: Int,
        val displayId: Int,
        val deskId: Int,
        val callback: OnCreateCallback,
    )

    override fun dump(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix  "
        pw.println("$prefix$TAG")
        pw.println(
            "${innerPrefix}launchAdjacentEnabled=" + launchAdjacentController.launchAdjacentEnabled
        )
        pw.println("${innerPrefix}createDeskRootRequests=$createDeskRootRequests")
        pw.println("${innerPrefix}removeDeskRootRequests=$removeDeskRootRequests")
        pw.println("${innerPrefix}numOfDeskRoots=${deskRootsByDeskId.size()}")
        pw.println("${innerPrefix}Desk Roots:")
        deskRootsByDeskId.forEach { deskId, root ->
            val minimizationRoot = deskMinimizationRootsByDeskId[deskId]
            pw.println("$innerPrefix  #$deskId visible=${root.taskInfo.isVisible}")
            pw.println("$innerPrefix    displayId=${root.taskInfo.displayId}")
            pw.println(
                "$innerPrefix    winMode=" + windowingModeToString(root.taskInfo.windowingMode)
            )
            pw.println("$innerPrefix    isLaunchRootRequested=${root.isLaunchRootRequested}")
            pw.println("$innerPrefix    children=${root.children}")
            if (Flags.uniqueGlobalDeskIds()) {
                pw.println("$innerPrefix    userId=${root.userId}")
                pw.println("$innerPrefix    isClaimed=${root.isClaimed}")
            } else {
                pw.println("$innerPrefix    users=${root.users}")
            }
            if (minimizationRoot != null) {
                pw.println("$innerPrefix    minimization root:")
                pw.println("$innerPrefix      rootId=${minimizationRoot.rootId}")
                pw.println(
                    "$innerPrefix      winMode=" +
                        windowingModeToString(minimizationRoot.taskInfo.windowingMode)
                )
                pw.println("$innerPrefix      children=${minimizationRoot.children}")
            } else {
                pw.println("$innerPrefix    minimization root=null")
            }
        }
    }

    companion object {
        private const val TAG = "RootTaskDesksOrganizer"
    }
}
