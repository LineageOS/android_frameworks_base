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

package com.android.wm.shell.desktopmode.data

import android.app.ActivityManager
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.UserManager
import android.util.ArrayMap
import android.util.ArraySet
import android.util.Slog
import android.util.SparseArray
import android.view.Display.DEFAULT_DISPLAY
import android.view.Display.INVALID_DISPLAY
import androidx.core.util.forEach
import androidx.core.util.valueIterator
import androidx.tracing.Trace
import com.android.app.tracing.traceSection
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.common.WorkSerializer
import com.android.wm.shell.desktopmode.DisplayDeskState
import com.android.wm.shell.desktopmode.data.persistence.DesktopPersistentRepository
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.desktopmode.DesktopConfig
import java.io.PrintWriter
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope

/** Tracks desktop data for Android Desktop Windowing. */
class DesktopRepository(
    private val persistentRepository: DesktopPersistentRepository,
    @ShellMainThread private val mainCoroutineScope: CoroutineScope,
    @ShellBackgroundThread private val bgCoroutineScope: CoroutineScope,
    private val userManager: UserManager,
    val userId: Int,
    val desktopConfig: DesktopConfig,
) {
    /** Tiling data preserved after a display got disconnected. */
    data class PreservedTiledAppData(val leftTiledTask: Int?, val rightTiledTask: Int?)

    private val deskChangeListeners = ArrayMap<DeskChangeListener, Executor>()
    private val activeTasksListeners = ArraySet<ActiveTasksListener>()
    private val visibleTasksListeners = ArrayMap<VisibleTasksListener, Executor>()

    private val persistentUpdateQueue =
        WorkSerializer(
            if (Flags.repositoryBasedPersistenceBgThread()) {
                bgCoroutineScope
            } else {
                mainCoroutineScope
            }
        )
    /* Tracks corner/caption regions of desktop tasks, used to determine gesture exclusion. */
    private val desktopExclusionRegions = SparseArray<Region>()

    /* Tracks previous bounds of the task right before being snapped or maximized. */
    private val boundsBeforeSnapOrMaximizeByTaskId = SparseArray<Rect>()

    /* Tracks previous bounds of the task right before being peeked. */
    private val boundsBeforePeekByTaskId = SparseArray<Rect>()

    /* Tracks last bounds of task before it is minimized. */
    private val boundsBeforeMinimizeByTaskId = SparseArray<Rect>()

    /* Tracks last bounds of task before toggled to immersive state. */
    private val boundsBeforeFullImmersiveByTaskId = SparseArray<Rect>()

    /* Tracks last known bounds of task per display. */
    @VisibleForTesting val lastKnownBoundsByTaskPerDisplay = ArrayMap<Int, MutableMap<Int, Rect>>()

    private var desktopGestureExclusionListener: Consumer<Region>? = null
    private var desktopGestureExclusionExecutor: Executor? = null

    private val rememberedBoundsRatioByPackageName = ArrayMap<String, RectF>()

    // TODO - b/365873835: Add this to persistent repository.
    private val preservedDisplaysByUniqueId = ArrayMap<String, DesktopDisplay>()

    private val desktopData: DesktopData = MultiDesktopData()

    /** Adds a listener to be notified of updates about desk changes. */
    fun addDeskChangeListener(listener: DeskChangeListener, executor: Executor) {
        deskChangeListeners[listener] = executor
    }

    /** Adds [activeTasksListener] to be notified of updates to active tasks. */
    fun addActiveTaskListener(activeTasksListener: ActiveTasksListener) {
        activeTasksListeners.add(activeTasksListener)
    }

    /** Adds [visibleTasksListener] to be notified of updates to visible tasks. */
    fun addVisibleTasksListener(visibleTasksListener: VisibleTasksListener, executor: Executor) {
        visibleTasksListeners[visibleTasksListener] = executor
        desktopData
            .desksSequence()
            .groupBy { it.displayId }
            .keys
            .forEach { displayId ->
                val visibleTaskCount = getVisibleTaskCount(displayId)
                executor.execute {
                    visibleTasksListener.onTasksVisibilityChanged(displayId, visibleTaskCount)
                }
            }
    }

    /** Returns true if the task has previous bounds. */
    fun hasBoundsBeforeSnapOrMaximize(taskInfo: ActivityManager.RunningTaskInfo): Boolean =
        taskInfo.taskId in boundsBeforeSnapOrMaximizeByTaskId

    /** Updates tasks changes on all the active task listeners for given display id. */
    private fun updateActiveTasksListeners(displayId: Int) {
        activeTasksListeners.onEach { it.onActiveTasksChanged(displayId) }
    }

    private fun updateTaskAppearedInDeskListeners(taskId: Int, displayId: Int, deskId: Int) {
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                listener.onTaskAppearingInDesk(
                    taskId = taskId,
                    displayId = displayId,
                    deskId = deskId,
                )
            }
        }
    }

    /** Stores the last state of the given display, along with the bounds of the tasks on it. */
    fun preserveDisplay(displayId: Int, uniqueDisplayId: String) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): preserveDisplay for displayId=%d, uniqueId=%s",
            userId,
            displayId,
            uniqueDisplayId,
        )
        if (preservedDisplaysByUniqueId.containsKey(uniqueDisplayId)) {
            // Prevents multiple preserve requests from overwriting the previously
            // preserved display. Occurs during boot where we see display disabled
            // + display becoming desktop ineligible both requesting preserve.
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): Display already preserved; aborting.", userId)
            return
        }
        val orderedDesks = desktopData.getOrderedDesks(displayId)
        // Do not preserve the display if there are no active tasks on it.
        if (!orderedDesks.any { it.activeTasks.isNotEmpty() }) {
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): No active tasks on display; aborting.", userId)
            return
        }
        val preservedDisplay = DesktopDisplay(INVALID_DISPLAY)
        orderedDesks.mapTo(preservedDisplay.orderedDesks) { it.deepCopy() }
        preservedDisplay.activeDeskId = desktopData.getActiveDesk(displayId)?.deskId
        preservedDisplaysByUniqueId[uniqueDisplayId] = preservedDisplay
    }

    /** Stores the last state of a single desk, creating a new PreservedDisplay if needed. */
    fun preserveDesk(deskId: Int, uniqueDisplayId: String, preserveAsActive: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): preserveDesk for deskId=%d, uniqueDisplayId=%s, preserveAsActive=%b",
            userId,
            deskId,
            uniqueDisplayId,
            preserveAsActive,
        )
        val desk = desktopData.getDesk(deskId) ?: return
        if (desk.activeTasks.isEmpty()) return
        val preservedDisplay =
            preservedDisplaysByUniqueId[uniqueDisplayId]
                ?: DesktopDisplay(INVALID_DISPLAY).also {
                    preservedDisplaysByUniqueId[uniqueDisplayId] = it
                }
        preservedDisplay.orderedDesks.add(desk)
        if (preserveAsActive) preservedDisplay.activeDeskId = deskId
    }

    /** Removes the specified preserved display. */
    fun removePreservedDisplay(uniqueDisplayId: String) =
        preservedDisplaysByUniqueId.remove(uniqueDisplayId)

    /** Returns all active tasks on the preserved display separated by desk. */
    fun getPreservedTasksByDeskIdInZOrder(preservedDisplay: DesktopDisplay): Map<Int, List<Int>> {
        val tasksByDeskId = mutableMapOf<Int, List<Int>>()
        for (desk in preservedDisplay.orderedDesks) {
            tasksByDeskId[desk.deskId] = desk.freeformTasksInZOrder
        }
        return tasksByDeskId
    }

    /**
     * Returns all preserved tasks for the preserved display regardless of what desk they appear in.
     */
    fun getPreservedTasks(preservedDisplay: DesktopDisplay): List<Int> {
        val preservedTasks = mutableListOf<Int>()
        for (desk in preservedDisplay.orderedDesks) {
            desk.freeformTasksInZOrder.forEach { taskId -> preservedTasks.add(taskId) }
        }
        return preservedTasks
    }

    /** Returns a preserved desk data post a display reconnect event. */
    fun getPreservedTilingData(
        preservedDisplay: DesktopDisplay,
        preservedDeskId: Int?,
    ): PreservedTiledAppData? =
        preservedDisplay.orderedDesks
            .firstOrNull { desk -> desk.deskId == preservedDeskId }
            ?.let { PreservedTiledAppData(it.leftTiledTaskId, it.rightTiledTaskId) }
            ?.takeIf { it.leftTiledTask != null || it.rightTiledTask != null }

    /**
     * Checks if the provided task is minimized on the preserved display with the provided
     * uniqueDisplayId.
     */
    fun isPreservedTaskMinimized(uniqueDisplayId: String, taskId: Int): Boolean =
        preservedDisplaysByUniqueId[uniqueDisplayId]?.orderedDesks?.any { desk ->
            desk.minimizedTasks.contains(taskId)
        } ?: false

    /** Returns the bounds of all tasks in all desks of the preserved display. */
    fun getPreservedTaskBounds(preservedDisplay: DesktopDisplay): Map<Int, Rect> {
        val combinedBoundsMap = mutableMapOf<Int, Rect>()
        for (desk in preservedDisplay.orderedDesks) {
            combinedBoundsMap.putAll(desk.boundsByTaskId)
        }
        return combinedBoundsMap
    }

    @VisibleForTesting
    fun getPreservedDeskIds(preservedDisplay: DesktopDisplay): List<Int> =
        preservedDisplay.orderedDesks.map { it.deskId }

    /** Returns a list of all [Desk]s in the repository. */
    private fun desksSequence(): Sequence<Desk> = desktopData.desksSequence()

    /** Returns the number of desks across all displays. */
    fun getNumberOfDesks() = desktopData.getNumberOfDesks()

    /** Returns the number of desks in the given display. */
    fun getNumberOfDesks(displayId: Int) = desktopData.getNumberOfDesks(displayId)

    /** Returns the display the given desk is in. */
    fun getDisplayForDesk(deskId: Int) = desktopData.getDisplayForDesk(deskId)

    /** Adds [regionListener] to inform about changes to exclusion regions for all Desktop tasks. */
    fun setExclusionRegionListener(regionListener: Consumer<Region>, executor: Executor) {
        desktopGestureExclusionListener = regionListener
        desktopGestureExclusionExecutor = executor
        notifyDesktopGestureExclusionListener()
    }

    /**
     * Calculates the desktop gesture exclusion region and notifies
     * [desktopGestureExclusionListener] if set.
     */
    private fun notifyDesktopGestureExclusionListener() {
        val executor = desktopGestureExclusionExecutor
        val listener = desktopGestureExclusionListener
        if (executor == null || listener == null) {
            return
        }

        val desktopExclusionRegion = calculateDesktopExclusionRegion()
        executor.execute { listener.accept(desktopExclusionRegion) }
    }

    /** Creates a new merged region representative of all exclusion regions in all desktop tasks. */
    private fun calculateDesktopExclusionRegion(): Region {
        // TODO: b/457129297 - Remove log once bug is fixed
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): calculateDesktopExclusionRegion: desktopExclusionRegions=%s",
            userId,
            desktopExclusionRegions,
        )
        val desktopExclusionRegion = Region()
        // TODO: b/466443921 - Investigate why a non-Region object is in desktopExclusionRegions
        desktopExclusionRegions.valueIterator().asSequence().filterIsInstance<Region>().forEach {
            taskExclusionRegion ->
            desktopExclusionRegion.op(taskExclusionRegion, Region.Op.UNION)
        }
        return desktopExclusionRegion
    }

    /** Removes the previously registered listener. */
    fun removeDeskChangeListener(listener: DeskChangeListener) {
        deskChangeListeners.remove(listener)
    }

    /** Remove the previously registered [activeTasksListener] */
    fun removeActiveTasksListener(activeTasksListener: ActiveTasksListener) {
        activeTasksListeners.remove(activeTasksListener)
    }

    /** Removes the previously registered [visibleTasksListener]. */
    fun removeVisibleTasksListener(visibleTasksListener: VisibleTasksListener) {
        visibleTasksListeners.remove(visibleTasksListener)
    }

    /** Adds the given desk under the given display. */
    // TODO: b/441764871 - Extract transientDesk logic into desk-creating vs desk-saving functions.
    //  To avoid ifs in order to dodge listener execution on transient desks, we should create
    //  the desk fully before deciding to either commit it to DesktopData or preserve it.
    fun addDesk(
        displayId: Int,
        deskId: Int,
        uniqueDisplayId: String? = null,
        transientDesk: Boolean = false,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): addDesk for displayId=%d and deskId=%d",
            userId,
            displayId,
            deskId,
        )
        val couldCreateDesk = canCreateDesks()
        val oldDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        desktopData.createDesk(displayId, deskId, uniqueDisplayId, transientDesk)
        if (transientDesk) return
        val canCreateDesk = canCreateDesks()
        val newDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                listener.onDeskAdded(displayId = displayId, deskId = deskId)
                if (oldDefaultDeskId != newDefaultDeskId) {
                    listener.onDefaultDeskChanged(displayId, newDefaultDeskId, oldDefaultDeskId)
                }
                if (couldCreateDesk != canCreateDesk) {
                    listener.onCanCreateDesksChanged(canCreateDesk)
                }
            }
        }
    }

    /** Update the data to reflect a desk changing displays. */
    fun onDeskDisplayChanged(deskId: Int, newDisplayId: Int, newUniqueDisplayId: String?) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): onDeskDisplayChanged for deskId=%d, newDisplayId=%d, and newUniqueDisplayId=%s",
            userId,
            deskId,
            newDisplayId,
            newUniqueDisplayId,
        )
        val oldDefaultDeskIdNewDisplay = getDefaultDeskId(newDisplayId) ?: INVALID_DESK_ID
        val couldCreateDesk = canCreateDesks()
        val desk =
            desktopData.getDesk(deskId)?.deepCopy()
                ?: error("Expected to find desk with id: $deskId")
        desk.displayId = newDisplayId
        desk.uniqueDisplayId = newUniqueDisplayId
        removeDesk(deskId = deskId, checkCanCreateDesksChanged = false)
        desktopData.addDesk(newDisplayId, desk)
        val canCreateDesk = canCreateDesks()
        val newDefaultDeskIdNewDisplay = getDefaultDeskId(newDisplayId) ?: INVALID_DESK_ID
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                listener.onDeskAdded(displayId = newDisplayId, deskId = deskId)
                if (oldDefaultDeskIdNewDisplay != newDefaultDeskIdNewDisplay) {
                    listener.onDefaultDeskChanged(
                        newDisplayId,
                        newDefaultDeskIdNewDisplay,
                        oldDefaultDeskIdNewDisplay,
                    )
                }
            }
            if (couldCreateDesk != canCreateDesk) {
                listener.onCanCreateDesksChanged(canCreateDesk)
            }
        }
    }

    /** Removes any references to the removed display. */
    fun removeDisplay(displayId: Int) {
        val deskIdsToRemove =
            getAllDeskIds().filter { deskId -> getDisplayForDesk(deskId) == displayId }
        deskIdsToRemove.forEach { deskId -> removeDesk(deskId) }
        desktopData.removeDisplay(displayId)
    }

    /** Returns the ids of the existing desks in the given display. */
    fun getDeskIds(displayId: Int): Set<Int> =
        desktopData.desksSequence(displayId).map { desk -> desk.deskId }.toSet()

    /** Returns all the ids of all desks in all displays. */
    fun getAllDeskIds(): Set<Int> = desktopData.desksSequence().map { desk -> desk.deskId }.toSet()

    /** Returns all the desks in all displays. */
    @VisibleForTesting fun getAllDesks(): List<Desk> = desktopData.desksSequence().toList()

    /** Returns the id of the default desk in the given display. */
    fun getDefaultDeskId(displayId: Int): Int? = getDefaultDesk(displayId)?.deskId

    /** Returns the default desk in the given display. */
    private fun getDefaultDesk(displayId: Int): Desk? = desktopData.getDefaultDesk(displayId)

    /** Returns the index of the given desk in the ordered list of desks. */
    fun getDeskPosition(deskId: Int): Int? {
        val desks = desktopData.getOrderedDesks(getDisplayForDesk(deskId))
        val index = desks.indexOfFirst { it.deskId == deskId }
        if (index < 0) return null
        return index
    }

    /** Returns the id of the desk ordered previous to the given one, or null if there isn't one. */
    fun getPreviousDeskId(deskId: Int): Int? {
        val desks = desktopData.getOrderedDesks(getDisplayForDesk(deskId))
        val index = desks.indexOfFirst { it.deskId == deskId }
        if (index <= 0) return null
        return desks[index - 1].deskId
    }

    /** Returns the id of the desk ordered next to the given one, or null if there isn't one. */
    fun getNextDeskId(deskId: Int): Int? {
        val desks = desktopData.getOrderedDesks(getDisplayForDesk(deskId))
        val index = desks.indexOfFirst { it.deskId == deskId }
        return if (index >= 0 && index < desks.size - 1) {
            desks[index + 1].deskId
        } else {
            null
        }
    }

    /** Returns whether the given desk is active in its display. */
    fun isDeskActive(deskId: Int): Boolean =
        desktopData.getAllActiveDesks().any { desk -> desk.deskId == deskId }

    /** Sets the given desk as the active one in the given display. */
    fun setActiveDesk(displayId: Int, deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): setActiveDesk for displayId=%d and deskId=%d",
            userId,
            displayId,
            deskId,
        )
        val oldActiveDeskId = desktopData.getActiveDesk(displayId)?.deskId ?: INVALID_DESK_ID
        if (deskId == INVALID_DESK_ID || deskId == oldActiveDeskId) {
            return
        }
        val oldDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        desktopData.setActiveDesk(displayId = displayId, deskId = deskId)
        if (desktopData.getDesk(deskId)?.transientDesk == true) return
        val newDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                listener.onActiveDeskChanged(
                    displayId = displayId,
                    newActiveDeskId = deskId,
                    oldActiveDeskId = oldActiveDeskId,
                )
                if (oldDefaultDeskId != newDefaultDeskId) {
                    listener.onDefaultDeskChanged(displayId, newDefaultDeskId, oldDefaultDeskId)
                }
            }
        }
    }

    /** Sets the given desk as inactive if it was active. */
    fun setDeskInactive(deskId: Int) {
        if (Flags.taskRestorationOnSignIn() && !userManager.isUserRunning(userId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Skips setting desk#%d inactive due to inactive user",
                userId,
                deskId,
            )
            return
        }
        val displayId = desktopData.getDisplayForDesk(deskId)
        val activeDeskId = desktopData.getActiveDesk(displayId)?.deskId ?: INVALID_DESK_ID
        if (activeDeskId == INVALID_DESK_ID || activeDeskId != deskId) {
            // Desk wasn't active.
            return
        }
        val oldDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        desktopData.setDeskInactive(deskId)
        val newDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                listener.onActiveDeskChanged(
                    displayId = displayId,
                    newActiveDeskId = INVALID_DESK_ID,
                    oldActiveDeskId = deskId,
                )
                if (oldDefaultDeskId != newDefaultDeskId) {
                    listener.onDefaultDeskChanged(displayId, newDefaultDeskId, oldDefaultDeskId)
                }
            }
        }
    }

    fun addLeftTiledTaskToDesk(displayId: Int, taskId: Int, deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): addLeftTiledTaskToDesk for displayId=%d, taskId=%d, deskId=%d",
            userId,
            displayId,
            taskId,
            deskId,
        )
        val desk = checkNotNull(desktopData.getDesk(deskId)) { "Did not find desk: $deskId" }
        desk.leftTiledTaskId = taskId
        if (!desk.transientDesk) {
            updatePersistentRepository(displayId)
        }
    }

    fun addRightTiledTaskToDesk(displayId: Int, taskId: Int, deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): addRightTiledTaskToDesk for displayId=%d, taskId=%d, deskId=%d",
            userId,
            displayId,
            taskId,
            deskId,
        )
        val desk = checkNotNull(desktopData.getDesk(deskId)) { "Did not find desk: $deskId" }
        desk.rightTiledTaskId = taskId
        if (!desk.transientDesk) {
            updatePersistentRepository(displayId)
        }
    }

    /** Gets a registered left tiled task to desktop state or returns null. */
    fun getLeftTiledTask(deskId: Int): Int? {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): getLeftTiledTask for deskId=%d", userId, deskId)
        return desktopData.getDesk(deskId)?.leftTiledTaskId
    }

    /** gets a registered right tiled task to desktop state or returns null. */
    fun getRightTiledTask(deskId: Int): Int? {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): getRightTiledTask for deskId=%d", userId, deskId)
        return desktopData.getDesk(deskId)?.rightTiledTaskId
    }

    fun removeLeftTiledTaskFromDesk(displayId: Int, deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): removeLeftTiledTaskFromDesk for displayId=%d",
            userId,
            displayId,
        )
        val desk = desktopData.getDesk(deskId)
        if (desk == null) return
        desk.leftTiledTaskId = null
        updatePersistentRepository(displayId)
    }

    fun removeRightTiledTaskFromDesk(displayId: Int, deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): removeRightTiledTaskFromDesk for displayId=%d",
            userId,
            displayId,
        )
        val desk = desktopData.getDesk(deskId)
        if (desk == null) return
        desk.rightTiledTaskId = null
        updatePersistentRepository(displayId)
    }

    /** Returns the id of the active desk in the given display, if any. */
    fun getActiveDeskId(displayId: Int): Int? = desktopData.getActiveDesk(displayId)?.deskId

    /** Returns the id of the desk to which this task belongs. */
    fun getDeskIdForTask(taskId: Int): Int? =
        desktopData.desksSequence().find { desk -> desk.activeTasks.contains(taskId) }?.deskId

    /** Returns the desk to which this task belongs. */
    private fun getDeskForTask(taskId: Int): Desk? {
        val deskId = getDeskIdForTask(taskId) ?: return null
        return desktopData.getDesk(deskId)
    }

    /** Returns whether the given task is currently tiled on its desk. */
    fun isTaskTiled(taskId: Int): Boolean {
        val deskId = getDeskIdForTask(taskId) ?: return false
        return getLeftTiledTask(deskId) == taskId || getRightTiledTask(deskId) == taskId
    }

    /**
     * Adds task with [taskId] to the list of freeform tasks on [displayId]'s active desk.
     *
     * TODO: b/389960283 - add explicit [deskId] argument.
     */
    @Deprecated("Use addTaskToDesk() instead.", ReplaceWith("addTaskToDesk()"))
    fun addTask(displayId: Int, taskId: Int, isVisible: Boolean, taskBounds: Rect) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): addTask for displayId=%d, taskId=%d, isVisible=%b," + "taskBounds=%s",
            userId,
            displayId,
            taskId,
            isVisible,
            taskBounds,
        )
        val activeDesk =
            checkNotNull(desktopData.getDefaultDesk(displayId)) {
                "Expected desk in display: $displayId"
            }
        addTaskToDesk(
            displayId = displayId,
            deskId = activeDesk.deskId,
            taskId = taskId,
            isVisible = isVisible,
            taskBounds = taskBounds,
        )
    }

    fun addTaskToDesk(
        displayId: Int,
        deskId: Int,
        taskId: Int,
        isVisible: Boolean,
        taskBounds: Rect?,
    ) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): addTaskToDesk for displayId=%d, deskId=%d, taskId=%d, isVisible=%b, " +
                "taskBounds=%s",
            userId,
            displayId,
            deskId,
            taskId,
            isVisible,
            taskBounds,
        )
        if (deskId == taskId) {
            Slog.e(TAG, "Adding desk to itself: deskId=$deskId", Exception())
        }
        addOrMoveTaskToTopOfDesk(displayId = displayId, deskId = deskId, taskId = taskId)
        addActiveTaskToDesk(displayId = displayId, deskId = deskId, taskId = taskId)
        updateTaskInDesk(
            displayId = displayId,
            deskId = deskId,
            taskId = taskId,
            isVisible = isVisible,
            taskBounds = taskBounds,
        )
    }

    private fun addActiveTaskToDesk(displayId: Int, deskId: Int, taskId: Int) {
        val desk = checkNotNull(desktopData.getDesk(deskId)) { "Did not find desk: $deskId" }

        // Removes task if it is active on another desk excluding this desk.
        removeActiveTask(taskId, excludedDeskId = deskId)
        if (desk.activeTasks.add(taskId)) {
            if (desk.transientDesk) return
            updateActiveTasksListeners(displayId)
            updateTaskAppearedInDeskListeners(
                taskId = taskId,
                displayId = displayId,
                deskId = deskId,
            )
        } else {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Active task=%d already added, displayId=%d, deskId=%d",
                userId,
                taskId,
                displayId,
                deskId,
            )
        }
    }

    /** Removes task from active task list of desks excluding the [excludedDeskId]. */
    @VisibleForTesting
    fun removeActiveTask(taskId: Int, excludedDeskId: Int? = null) {
        val affectedDisplays = mutableSetOf<Int>()
        desktopData
            .desksSequence()
            .filter { desk -> desk.deskId != excludedDeskId }
            .forEach { desk ->
                val removed = removeActiveTaskFromDesk(desk.deskId, taskId, notifyListeners = false)
                if (removed) {
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "(%d): Removed active task=%d displayId=%d deskId=%d",
                        userId,
                        taskId,
                        desk.displayId,
                        desk.deskId,
                    )
                    if (!desk.transientDesk) affectedDisplays.add(desk.displayId)
                }
            }
        affectedDisplays.forEach { displayId -> updateActiveTasksListeners(displayId) }
    }

    private fun removeActiveTaskFromDesk(
        deskId: Int,
        taskId: Int,
        notifyListeners: Boolean = true,
    ): Boolean {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): removeActiveTaskFromDesk for deskId=%d, taskId=%d",
            userId,
            deskId,
            taskId,
        )
        val desk = desktopData.getDesk(deskId) ?: return false
        if (desk.activeTasks.remove(taskId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Removed active task=%d from deskId=%d",
                userId,
                taskId,
                desk.deskId,
            )
            if (notifyListeners) {
                updateActiveTasksListeners(desk.displayId)
            }
            return true
        }
        return false
    }

    /** Adds given task to the closing task list of its desk. */
    fun addClosingTask(displayId: Int, deskId: Int?, taskId: Int) {
        val desk =
            deskId?.let { desktopData.getDesk(it) }
                ?: checkNotNull(desktopData.getActiveDesk(displayId)) {
                    "Expected active desk in display: $displayId"
                }
        if (desk.closingTasks.add(taskId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Added closing task=%d displayId=%d deskId=%d",
                userId,
                taskId,
                displayId,
                desk.deskId,
            )
        } else {
            // If the task hasn't been removed from closing list after it disappeared.
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Task with taskId=%d displayId=%d deskId=%d is already closing",
                userId,
                taskId,
                displayId,
                desk.deskId,
            )
        }
    }

    /** Removes task from the list of closing tasks for all desks. */
    fun removeClosingTask(taskId: Int) {
        desktopData.forAllDesks { desk ->
            if (desk.closingTasks.remove(taskId)) {
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "(%d): Removed closing task=%d deskId=%d",
                    userId,
                    taskId,
                    desk.deskId,
                )
            }
        }
    }

    /** Removes the last known bounds per display data for the specified task */
    fun removeKnownBounds(taskId: Int) {
        lastKnownBoundsByTaskPerDisplay.remove(taskId)
    }

    /** Returns the last known bounds for a task on a specific display, or null if not found. */
    fun getLastKnownBounds(taskId: Int, displayId: Int): Rect? {
        val bounds = lastKnownBoundsByTaskPerDisplay[taskId]?.get(displayId)
        if (bounds != null) return Rect(bounds) else return null
    }

    fun isActiveTask(taskId: Int) = desksSequence().any { taskId in it.activeTasks }

    /** Returns whether the given task is active in the given desk. */
    fun isActiveTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return taskId in desk.activeTasks
    }

    fun isClosingTask(taskId: Int) = desksSequence().any { taskId in it.closingTasks }

    /** Returns whether the given task is in the closing task list of the given desk. */
    fun isClosingTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return taskId in desk.closingTasks
    }

    fun isVisibleTask(taskId: Int) = desksSequence().any { taskId in it.visibleTasks }

    /** Returns whether the given task is visible in the given desk. */
    fun isVisibleTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return taskId in desk.visibleTasks
    }

    fun isMinimizedTask(taskId: Int) = desksSequence().any { taskId in it.minimizedTasks }

    /** Returns whether the given task is minimized in the given desk. */
    fun isMinimizedTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return taskId in desk.minimizedTasks
    }

    /**
     * Returns whether the given task should ignore full removal (e.g. it is being minimized via a
     * backnav action that closed the task). This prevents the task from being fully removed when we
     * receive either its onTaskVanished() callback or a Shell transition for the removal of an
     * invisible container.
     */
    fun shouldTaskIgnoreNextRemoval(taskId: Int) =
        desksSequence().any { taskId in it.shouldIgnoreNextRemovalTasks }

    /**
     * Checks if a task is the only visible, non-closing, non-minimized task on the active desk of
     * the given display, or any display's active desk if [displayId] is [INVALID_DISPLAY].
     *
     * TODO: b/389960283 - consider forcing callers to use [isOnlyVisibleNonClosingTaskInDesk] with
     *   an explicit desk id instead of using this function and defaulting to the active one.
     */
    fun isOnlyVisibleNonClosingTask(taskId: Int, displayId: Int = INVALID_DISPLAY): Boolean {
        val activeDesks =
            if (displayId != INVALID_DISPLAY) {
                setOfNotNull(desktopData.getActiveDesk(displayId))
            } else {
                desktopData.getAllActiveDesks()
            }
        return activeDesks.any { desk ->
            isOnlyVisibleNonClosingTaskInDesk(
                taskId = taskId,
                deskId = desk.deskId,
                displayId = desk.displayId,
            )
        }
    }

    /**
     * Checks if a task is the only visible, non-closing, non-minimized task on the given desk of
     * the given display.
     */
    fun isOnlyVisibleNonClosingTaskInDesk(taskId: Int, deskId: Int, displayId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return desk.visibleTasks
            .subtract(desk.closingTasks)
            .subtract(desk.minimizedTasks)
            .singleOrNull() == taskId
    }

    /**
     * Whether the task is the only task in the desk, regardless of its visibility or minimized
     * state.
     */
    fun isOnlyTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return desk.activeTasks.size == 1 && desk.activeTasks.single() == taskId
    }

    /** Returns the number of tasks in each desk mapped by deskId. */
    fun getTasksPerDesk(): MutableMap<Int, Int> {
        val tasksPerDesk = mutableMapOf<Int, Int>()
        desktopData.desksSequence().forEach { desk ->
            tasksPerDesk[desk.deskId] = desk.activeTasks.size
        }
        return tasksPerDesk
    }

    /** Whether the task is the only visible desktop task in the display. */
    fun isOnlyVisibleTask(taskId: Int, displayId: Int): Boolean {
        val desk = desktopData.getActiveDesk(displayId) ?: return false
        return isOnlyVisibleTaskInDesk(taskId = taskId, deskId = desk.deskId)
    }

    /** Whether the task is the only visible task in the desk. */
    fun isOnlyVisibleTaskInDesk(taskId: Int, deskId: Int): Boolean {
        val desk = desktopData.getDesk(deskId) ?: return false
        return desk.visibleTasks.size == 1 && desk.visibleTasks.single() == taskId
    }

    /** Whether the display has only one visible desktop task. */
    fun hasOnlyOneVisibleTask(displayId: Int): Boolean = getVisibleTaskCount(displayId) == 1

    /** Get all taskIds of the active desktop tasks in the given display. */
    fun getActiveTasks(displayId: Int): ArraySet<Int> =
        ArraySet(desktopData.getActiveDesk(displayId)?.activeTasks)

    /**
     * Returns the minimized tasks in the given display's active desk.
     *
     * TODO: b/389960283 - migrate callers to [getMinimizedTaskIdsInDesk].
     */
    fun getMinimizedTasks(displayId: Int): ArraySet<Int> =
        ArraySet(desktopData.getActiveDesk(displayId)?.minimizedTasks)

    @VisibleForTesting
    fun getMinimizedTaskIdsInDesk(deskId: Int): ArraySet<Int> =
        ArraySet(desktopData.getDesk(deskId)?.minimizedTasks)

    /**
     * Returns all active non-minimized tasks for [displayId] ordered from top to bottom.
     *
     * TODO: b/389960283 - migrate callers to [getExpandedTasksIdsInDeskOrdered].
     */
    fun getExpandedTasksOrdered(displayId: Int): List<Int> =
        getFreeformTasksInZOrder(displayId).filter { !isMinimizedTask(it) }

    /** Returns all active non-minimized tasks for [deskId] ordered from top to bottom. */
    fun getExpandedTasksIdsInDeskOrdered(deskId: Int): List<Int> =
        getFreeformTasksIdsInDeskInZOrder(deskId).filter { !isMinimizedTask(it) }

    /**
     * Returns the count of active non-minimized tasks for [displayId].
     *
     * TODO: b/389960283 - add explicit [deskId] argument.
     */
    fun getExpandedTaskCount(displayId: Int): Int {
        return getActiveTasks(displayId).count { !isMinimizedTask(it) }
    }

    /**
     * Returns a list of freeform tasks, ordered from top-bottom (top at index 0).
     *
     * TODO: b/389960283 - migrate callers to [getFreeformTasksIdsInDeskInZOrder].
     */
    @VisibleForTesting
    fun getFreeformTasksInZOrder(displayId: Int): ArrayList<Int> =
        ArrayList(desktopData.getDefaultDesk(displayId)?.freeformTasksInZOrder ?: emptyList())

    @VisibleForTesting
    fun getFreeformTasksIdsInDeskInZOrder(deskId: Int): ArrayList<Int> =
        ArrayList(desktopData.getDesk(deskId)?.freeformTasksInZOrder ?: emptyList())

    /** Returns the tasks inside the given desk. */
    fun getActiveTaskIdsInDesk(deskId: Int): Set<Int> =
        desktopData.getDesk(deskId)?.activeTasks?.toSet()
            ?: run {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "(%d): getTasksInDesk: could not find desk: deskId=%d",
                    userId,
                    deskId,
                )
                emptySet()
            }

    /** Removes task from visible tasks of all desks except [excludedDeskId]. */
    private fun removeVisibleTask(taskId: Int, excludedDeskId: Int? = null) {
        desktopData.forAllDesks { _, desk ->
            if (desk.deskId != excludedDeskId) {
                removeVisibleTaskFromDesk(deskId = desk.deskId, taskId = taskId)
            }
        }
    }

    private fun removeVisibleTaskFromDesk(deskId: Int, taskId: Int) {
        val desk = desktopData.getDesk(deskId) ?: return
        if (desk.visibleTasks.remove(taskId)) {
            notifyVisibleTaskListeners(desk.displayId, desk.visibleTasks.size)
        }
    }

    /**
     * Updates visibility of a freeform task with [taskId] on [displayId] and notifies listeners.
     *
     * If task was visible on a different display with a different [displayId], removes from the set
     * of visible tasks on that display and notifies listeners.
     *
     * TODO: b/389960283 - add explicit [deskId] argument.
     */
    fun updateTask(displayId: Int, taskId: Int, isVisible: Boolean, taskBounds: Rect?) {
        val validDisplayId =
            if (displayId == INVALID_DISPLAY) {
                // When a task vanishes it doesn't have a displayId. Find the display of the task.
                getDisplayIdForTask(taskId)
            } else {
                displayId
            }
        if (validDisplayId == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "(%d): No display id found for task: taskId=%d",
                userId,
                taskId,
            )
            return
        }
        val desk =
            checkNotNull(desktopData.getDefaultDesk(validDisplayId)) {
                "Expected a desk in display: $validDisplayId"
            }
        updateTaskInDesk(
            displayId = validDisplayId,
            deskId = desk.deskId,
            taskId = taskId,
            isVisible = isVisible,
            taskBounds = taskBounds,
        )
    }

    private fun updateTaskInDesk(
        displayId: Int,
        deskId: Int,
        taskId: Int,
        isVisible: Boolean,
        taskBounds: Rect?,
    ) {
        check(displayId != INVALID_DISPLAY) { "Display must be valid" }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): updateTaskInDesk taskId=%d, deskId=%d, displayId=%d, isVisible=%b, " +
                "taskBounds=%s",
            userId,
            taskId,
            deskId,
            displayId,
            isVisible,
            taskBounds,
        )

        if (isVisible) {
            // If task is visible, remove it from any other desk besides [deskId].
            removeVisibleTask(taskId, excludedDeskId = deskId)
        }
        val desk = checkNotNull(desktopData.getDesk(deskId)) { "Did not find desk: $deskId" }
        val prevCount = getVisibleTaskCountInDesk(deskId)
        if (isVisible) {
            desk.visibleTasks.add(taskId)
            unminimizeTask(displayId, taskId)
        } else {
            desk.visibleTasks.remove(taskId)
        }
        taskBounds?.let {
            desk.boundsByTaskId[taskId] = it
            if (Flags.enableDisconnectResize()) {
                lastKnownBoundsByTaskPerDisplay.getOrPut(taskId) { ArrayMap() }[displayId] =
                    Rect(it)
            }
        }
        boundsBeforeSnapOrMaximizeByTaskId.get(taskId)?.let {
            desk.boundsBeforeSnapOrMaximizeByTaskId[taskId] = it
        }
        if (Flags.enableHomeScreenPeeking()) {
            boundsBeforePeekByTaskId.get(taskId)?.let { desk.boundsBeforePeekByTaskId[taskId] = it }
        }
        if (desk.transientDesk) return
        val newCount = getVisibleTaskCountInDesk(deskId)
        if (prevCount != newCount) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): VisibleTaskCount in deskId=%d has changed from %d to %d, visible tasks=%s",
                userId,
                deskId,
                prevCount,
                newCount,
                desk.visibleTasks,
            )
            notifyVisibleTaskListeners(displayId, newCount)
            updatePersistentRepository(displayId)
        }
    }

    /**
     * Set whether the given task is the full-immersive task in this display's active desk.
     *
     * TODO: b/389960283 - consider forcing callers to use [setTaskInFullImmersiveStateInDesk] with
     *   an explicit desk id instead of using this function and defaulting to the active one.
     */
    fun setTaskInFullImmersiveState(displayId: Int, taskId: Int, immersive: Boolean) {
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) return
        val activeDesk = desktopData.getActiveDesk(displayId) ?: return
        setTaskInFullImmersiveStateInDesk(
            deskId = activeDesk.deskId,
            taskId = taskId,
            immersive = immersive,
        )
    }

    /** Sets whether the given task is the full-immersive task in the given desk. */
    fun setTaskInFullImmersiveStateInDesk(deskId: Int, taskId: Int, immersive: Boolean) {
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) return
        val desk = desktopData.getDesk(deskId) ?: return
        if (immersive) {
            desk.fullImmersiveTaskId = taskId
        } else {
            if (desk.fullImmersiveTaskId == taskId) {
                desk.fullImmersiveTaskId = null
            }
        }
    }

    /* Whether the task is in full-immersive state. */
    fun isTaskInFullImmersiveState(taskId: Int): Boolean {
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) return false
        return desksSequence().any { taskId == it.fullImmersiveTaskId }
    }

    /**
     * Returns the task that is currently in immersive mode in this display, or null.
     *
     * TODO: b/389960283 - add explicit [deskId] argument.
     */
    fun getTaskInFullImmersiveState(displayId: Int): Int? =
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) null
        else desktopData.getActiveDesk(displayId)?.fullImmersiveTaskId

    /** Sets the top transparent fullscreen task data for a given desk. */
    fun setTopTransparentFullscreenTaskData(deskId: Int, task: ActivityManager.RunningTaskInfo) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): Top transparent fullscreen task set for desk: taskId=%d, deskId=%d",
            userId,
            task.taskId,
            deskId,
        )
        desktopData.getDesk(deskId)?.topTransparentFullscreenTaskData =
            TopTransparentFullscreenTaskData(task.taskId, task.token)
    }

    /** Returns the top transparent fullscreen task data for a given desk, or null. */
    fun getTopTransparentFullscreenTaskData(deskId: Int): TopTransparentFullscreenTaskData? =
        desktopData.getDesk(deskId)?.topTransparentFullscreenTaskData

    /** Clears the top transparent fullscreen task data for a given desk. */
    fun clearTopTransparentFullscreenTaskData(deskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): Top transparent fullscreen task cleared for desk: taskId=%d, deskId=%d",
            userId,
            desktopData.getDesk(deskId)?.topTransparentFullscreenTaskData?.taskId,
            deskId,
        )
        desktopData.getDesk(deskId)?.topTransparentFullscreenTaskData = null
    }

    @VisibleForTesting
    public fun notifyVisibleTaskListeners(displayId: Int, visibleTasksCount: Int) {
        visibleTasksListeners.forEach { (listener, executor) ->
            executor.execute { listener.onTasksVisibilityChanged(displayId, visibleTasksCount) }
        }
    }

    /** Whether the display is currently showing any desk. */
    fun isAnyDeskActive(displayId: Int): Boolean {
        return desktopData.getActiveDesk(displayId) != null
    }

    /** Gets number of visible freeform tasks on given [displayId]'s active desk. */
    @Deprecated("Use isAnyDeskActive() instead.", ReplaceWith("isAnyDeskActive()"))
    @VisibleForTesting
    fun getVisibleTaskCount(displayId: Int): Int =
        (desktopData.getActiveDesk(displayId)?.visibleTasks?.size ?: 0).also {
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): getVisibleTaskCount=%d", userId, it)
        }

    /** Gets the number of visible tasks on the given desk. */
    private fun getVisibleTaskCountInDesk(deskId: Int): Int =
        desktopData.getDesk(deskId)?.visibleTasks?.size ?: 0

    /**
     * Adds task (or moves if it already exists) to the top of the ordered list.
     *
     * Unminimizes the task if it is minimized.
     */
    private fun addOrMoveTaskToTopOfDesk(displayId: Int, deskId: Int, taskId: Int) {
        val desk = desktopData.getDesk(deskId) ?: error("Could not find desk: $deskId")
        val bounds = Rect()
        // If the desk is transient, don't remove from a nontransient desk as this
        // functionally won't be a duplicate; the transient desk will be removed once finished.
        if (!desk.transientDesk) {
            desktopData.forAllDesks { _, desk1 ->
                desk1.freeformTasksInZOrder.remove(taskId)
                desk1.boundsByTaskId[taskId]?.let { bounds.set(it) }
            }
        }
        desk.freeformTasksInZOrder.add(0, taskId)
        if (!bounds.isEmpty) desk.boundsByTaskId[taskId] = bounds
        if (desk.transientDesk) return
        // TODO: can probably just update the desk.
        updatePersistentRepository(displayId)
    }

    /**
     * Minimizes the task for [taskId] and [displayId]'s active display.
     *
     * TODO: b/389960283 - consider forcing callers to use [minimizeTaskInDesk] with an explicit
     *   desk id instead of using this function and defaulting to the active one.
     */
    fun minimizeTask(displayId: Int, taskId: Int) {
        if (displayId == INVALID_DISPLAY) {
            // When a task vanishes it doesn't have a displayId. Find the display of the task and
            // mark it as minimized.
            val displayForTask = getDisplayIdForTask(taskId)
            if (displayForTask != null) {
                minimizeTask(displayForTask, taskId)
            } else {
                ProtoLog.w(
                    WM_SHELL_DESKTOP_MODE,
                    "(%d): Minimize task: No display id found for task: taskId=%d",
                    userId,
                    taskId,
                )
            }
            return
        }
        val deskId = desktopData.getActiveDesk(displayId)?.deskId
        if (deskId == null) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Minimize task: No active desk found for task: taskId=%d",
                userId,
                taskId,
            )
            return
        }
        minimizeTaskInDesk(displayId, deskId, taskId)
    }

    /** Minimizes the task in its desk. */
    fun minimizeTaskInDesk(displayId: Int, deskId: Int, taskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): MinimizeTaskInDesk: displayId=%d deskId=%d, task=%d",
            userId,
            displayId,
            deskId,
            taskId,
        )
        val desk = desktopData.getDesk(deskId)
        if (desk != null) {
            desk.minimizedTasks.add(taskId)
        } else {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Minimize task: No active desk found for task: taskId=%d",
                userId,
                taskId,
            )
        }
        updateTaskInDesk(displayId, deskId, taskId, isVisible = false, taskBounds = null)
        if (desk?.transientDesk == true) return
        updatePersistentRepository(displayId)
    }

    /**
     * Unminimizes the task for [taskId] and [displayId].
     *
     * TODO: b/389960283 - consider using [unminimizeTaskFromDesk] instead.
     */
    fun unminimizeTask(displayId: Int, taskId: Int) {
        desktopData.forAllDesks(displayId) { desk -> unminimizeTaskFromDesk(desk.deskId, taskId) }
    }

    private fun unminimizeTaskFromDesk(deskId: Int, taskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): Unminimize Task from desk: deskId=%d, taskId=%d",
            userId,
            deskId,
            taskId,
        )
        if (desktopData.getDesk(deskId)?.minimizedTasks?.remove(taskId) != true) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Unminimize Task: deskId=%d, taskId=%d, no task data",
                userId,
                deskId,
                taskId,
            )
        }
        // clear flag for ignoring removal
        setShouldTaskIgnoreNextRemoval(taskId, false)
    }

    /**
     * Mark if the given task should prevent removal or if it is ready for removal.
     *
     * This should only be used for tasks minimized as the result of a (back-navigation) task
     * removal, see [shouldTaskIgnoreNextRemoval].
     */
    fun setShouldTaskIgnoreNextRemoval(taskId: Int, shouldIgnore: Boolean) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): Should task ignore next removal: taskId=%d shouldIgnore=%b",
            userId,
            taskId,
            shouldIgnore,
        )
        val desk = getDeskForTask(taskId)
        if (desk == null) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): No desk found for task: taskId=%d",
                userId,
                taskId,
            )
            return
        }
        if (shouldIgnore) {
            desk.shouldIgnoreNextRemovalTasks.add(taskId)
        } else {
            desk.shouldIgnoreNextRemovalTasks.remove(taskId)
        }
    }

    private fun getDisplayIdForTask(taskId: Int): Int? {
        var displayForTask: Int? = null
        desktopData.forAllDesks { displayId, desk ->
            if (taskId in desk.activeTasks) {
                displayForTask = displayId
            }
        }
        if (displayForTask == null) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "(%d): No display id found for task: taskId=%d",
                userId,
                taskId,
            )
        }
        return displayForTask
    }

    /**
     * Removes [taskId] from the respective display. If [INVALID_DISPLAY], the original display id
     * will be looked up from the task id.
     *
     * TODO: b/389960283 - consider using [removeTaskFromDesk] instead.
     */
    fun removeTask(taskId: Int) {
        if (Flags.taskRestorationOnSignIn() && !userManager.isUserRunning(userId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Skips removing freeform task#%d due to inactive user",
                userId,
                taskId,
            )
            return
        }
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): Removes freeform task: taskId=%d", userId, taskId)
        // Removes the original display id of the task.
        getDisplayIdForTask(taskId)?.let { removeTaskFromDisplay(it, taskId) }
    }

    /** Removes given task from a valid [displayId] and updates the repository state. */
    private fun removeTaskFromDisplay(displayId: Int, taskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): Removes freeform task: taskId=%d, displayId=%d",
            userId,
            taskId,
            displayId,
        )
        desktopData.forAllDesks(displayId) { desk ->
            removeTaskFromDesk(deskId = desk.deskId, taskId = taskId)
        }
    }

    /** Removes the given task from the given desk. */
    fun removeTaskFromDesk(deskId: Int, taskId: Int) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "(%d): removeTaskFromDesk: deskId=%d, taskId=%d",
            userId,
            deskId,
            taskId,
        )
        // TODO: b/362720497 - consider not clearing bounds on any removal, such as when moving
        //  it between desks. It might be better to allow restoring to the previous bounds as long
        //  as they're valid (probably valid if in the same display).
        boundsBeforeSnapOrMaximizeByTaskId.remove(taskId)
        boundsBeforePeekByTaskId.remove(taskId)
        boundsBeforeFullImmersiveByTaskId.remove(taskId)
        val desk = desktopData.getDesk(deskId) ?: return
        if (desk.freeformTasksInZOrder.remove(taskId)) {
            desk.boundsByTaskId.remove(taskId)
            desk.boundsBeforeSnapOrMaximizeByTaskId.remove(taskId)
            desk.boundsBeforePeekByTaskId.remove(taskId)
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): Remaining freeform tasks in desk: %d, tasks: %s",
                userId,
                desk.deskId,
                desk.freeformTasksInZOrder.toDumpString(),
            )
        }
        unminimizeTaskFromDesk(deskId, taskId)
        // Mark task as not in immersive if it was immersive.
        setTaskInFullImmersiveStateInDesk(deskId = deskId, taskId = taskId, immersive = false)
        removeActiveTaskFromDesk(deskId = deskId, taskId = taskId)
        removeVisibleTaskFromDesk(deskId = deskId, taskId = taskId)
        if (!desk.transientDesk) updatePersistentRepository(desk.displayId)
    }

    /** Removes the given desk and returns the active tasks in that desk. */
    fun removeDesk(deskId: Int, checkCanCreateDesksChanged: Boolean = true): Set<Int> {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "(%d): removeDesk %d", userId, deskId)
        val couldCreateDesks = canCreateDesks()
        val desk =
            desktopData.getDesk(deskId)
                ?: return emptySet<Int>().also {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "(%d): Could not find desk to remove: deskId=%d",
                        userId,
                        deskId,
                    )
                }
        val displayId = desk.displayId
        val oldDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        val wasActive = desktopData.getActiveDesk(displayId)?.deskId == desk.deskId
        val activeTasks = ArraySet(desk.activeTasks)
        desktopData.remove(desk.deskId)
        if (desk.transientDesk) {
            // No need to inform listeners; just return active tasks.
            return activeTasks
        }
        val canCreateDesks = canCreateDesks()
        val newDefaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
        notifyVisibleTaskListeners(displayId, getVisibleTaskCount(displayId = displayId))
        deskChangeListeners.forEach { (listener, executor) ->
            executor.execute {
                if (wasActive) {
                    listener.onActiveDeskChanged(
                        displayId = displayId,
                        newActiveDeskId = INVALID_DESK_ID,
                        oldActiveDeskId = desk.deskId,
                    )
                }
                listener.onDeskRemoved(displayId = displayId, deskId = desk.deskId)
                if (oldDefaultDeskId != newDefaultDeskId) {
                    listener.onDefaultDeskChanged(displayId, newDefaultDeskId, oldDefaultDeskId)
                }
                if (checkCanCreateDesksChanged && couldCreateDesks != canCreateDesks) {
                    listener.onCanCreateDesksChanged(canCreateDesks)
                }
            }
        }
        updatePersistentRepository(displayId)
        return activeTasks
    }

    /**
     * Updates active desktop gesture exclusion regions.
     *
     * If [desktopExclusionRegions] is accepted by [desktopGestureExclusionListener], updates it in
     * appropriate classes.
     */
    fun updateTaskExclusionRegions(taskId: Int, taskExclusionRegions: Region) {
        val exclusionRegion = Region.obtain(taskExclusionRegions)
        desktopExclusionRegions.put(taskId, exclusionRegion)
        notifyDesktopGestureExclusionListener()
    }

    /**
     * Removes desktop gesture exclusion region for the specified task.
     *
     * If [desktopExclusionRegions] is accepted by [desktopGestureExclusionListener], updates it in
     * appropriate classes.
     */
    fun removeExclusionRegion(taskId: Int) {
        desktopExclusionRegions.delete(taskId)
        notifyDesktopGestureExclusionListener()
    }

    /** Returns the bounds saved before snapping or maximizing the given task. */
    fun getBoundsBeforeSnapOrMaximize(taskId: Int): Rect? =
        boundsBeforeSnapOrMaximizeByTaskId.get(taskId)

    /** Removes and returns the bounds saved before snapping or maximizing the given task. */
    fun removeBoundsBeforeSnapOrMaximize(taskId: Int): Rect? =
        boundsBeforeSnapOrMaximizeByTaskId.removeReturnOld(taskId)

    /**
     * Saves the bounds of the given task before snapping or maximizing if there is no existence for
     * the given taskId.
     *
     * This prevents unwanted overwrites.
     */
    fun saveBoundsBeforeSnapOrMaximize(taskId: Int, bounds: Rect) {
        if (taskId !in boundsBeforeSnapOrMaximizeByTaskId) {
            boundsBeforeSnapOrMaximizeByTaskId.set(taskId, Rect(bounds))
        }
    }

    /** Returns the bounds saved before peeking the given task. */
    fun getBoundsBeforePeek(taskId: Int): Rect? {
        if (!Flags.enableHomeScreenPeeking()) {
            return null
        }
        return boundsBeforePeekByTaskId.get(taskId)
    }

    /** Removes and returns the bounds saved before peeking the given task. */
    fun removeBoundsBeforePeek(taskId: Int): Rect? {
        if (!Flags.enableHomeScreenPeeking()) {
            return null
        }
        val bounds = boundsBeforePeekByTaskId.removeReturnOld(taskId) ?: return null
        getDeskIdForTask(taskId)?.let { deskId ->
            desktopData.getDesk(deskId)?.let { desk ->
                desk.boundsBeforePeekByTaskId.remove(taskId)
                if (!desk.transientDesk) {
                    updatePersistentRepository(desk.displayId)
                }
            }
        }
        return bounds
    }

    /** Saves the bounds of the given task before peeking. */
    fun saveBoundsBeforePeek(taskId: Int, bounds: Rect) {
        if (!Flags.enableHomeScreenPeeking()) {
            return
        }
        if (taskId !in boundsBeforePeekByTaskId) {
            val rect = Rect(bounds)
            boundsBeforePeekByTaskId.set(taskId, rect)
            getDeskIdForTask(taskId)?.let { deskId ->
                desktopData.getDesk(deskId)?.let { desk ->
                    desk.boundsBeforePeekByTaskId[taskId] = rect
                    if (!desk.transientDesk) {
                        updatePersistentRepository(desk.displayId)
                    }
                }
            }
        }
    }

    /** Removes and returns the bounds saved before minimizing the given task. */
    fun removeBoundsBeforeMinimize(taskId: Int): Rect? =
        boundsBeforeMinimizeByTaskId.removeReturnOld(taskId)

    /** Saves the bounds of the given task before minimizing. */
    fun saveBoundsBeforeMinimize(taskId: Int, bounds: Rect?) =
        boundsBeforeMinimizeByTaskId.set(taskId, Rect(bounds))

    /** Removes and returns the bounds saved before entering immersive with the given task. */
    fun removeBoundsBeforeFullImmersive(taskId: Int): Rect? =
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) null
        else boundsBeforeFullImmersiveByTaskId.removeReturnOld(taskId)

    /** Saves the bounds of the given task before entering immersive. */
    fun saveBoundsBeforeFullImmersive(taskId: Int, bounds: Rect) {
        if (com.android.window.flags.Flags.disableDesktopWindowingFullImmersive()) return
        boundsBeforeFullImmersiveByTaskId.set(taskId, Rect(bounds))
    }

    /** Returns the current state of the desktop, formatted for usage by remote clients. */
    fun getDeskDisplayStateForRemote(): Array<DisplayDeskState> =
        desktopData
            .desksSequence()
            .groupBy { it.displayId }
            .map { (displayId, desks) ->
                val activeDeskId = desktopData.getActiveDesk(displayId)?.deskId
                DisplayDeskState().apply {
                    this.displayId = displayId
                    this.activeDeskId = activeDeskId ?: INVALID_DESK_ID
                    this.deskIds = desks.map { it.deskId }.toIntArray()
                    this.defaultDeskId = getDefaultDeskId(displayId) ?: INVALID_DESK_ID
                }
            }
            .toTypedArray()

    /** Returns the remembered bounds ratio for the given package. */
    fun getRememberedBoundsRatio(packageName: String): RectF? {
        if (!Flags.enableRememberedBounds()) {
            return null
        }
        return rememberedBoundsRatioByPackageName[packageName]
    }

    /** Sets the remembered bounds ratio for the given package. */
    fun setRememberedBoundsRatio(packageName: String, bounds: RectF) {
        if (!Flags.enableRememberedBounds()) {
            return
        }
        rememberedBoundsRatioByPackageName[packageName] = bounds
    }

    /** Clears the remembered bounds ratio for the given package. */
    fun clearRememberedBoundsRatio(packageName: String) {
        if (!Flags.enableRememberedBounds()) {
            return
        }
        rememberedBoundsRatioByPackageName.remove(packageName)?.let {
            // The display ID doesn't matter actually because only
            // [rememberedBoundsRatioByPackageName] needs to be updated.
            updatePersistentRepository(DEFAULT_DISPLAY)
        }
    }

    /** Clears the remembered bounds ratio for all package. */
    fun clearAllRememberedBoundsRatio() {
        if (!Flags.enableRememberedBounds()) {
            return
        }
        rememberedBoundsRatioByPackageName.clear()
        // The display ID doesn't matter actually because only [rememberedBoundsRatioByPackageName]
        // needs to be updated.
        updatePersistentRepository(DEFAULT_DISPLAY)
    }

    fun restoreRememberedBoundsRatioByPackageName(source: ArrayMap<String, RectF>) {
        if (!Flags.enableRememberedBounds()) {
            return
        }
        rememberedBoundsRatioByPackageName.putAll(
            source.filterKeys { it !in rememberedBoundsRatioByPackageName }
        )
    }

    private fun updatePersistentRepository(displayId: Int): Unit =
        traceSection("DesktopRepository#updatePersistentRepository") {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "(%d): updatePersistentRepository: displayId=%d",
                userId,
                displayId,
            )
            if (displayId == INVALID_DISPLAY) return

            val desks = desktopData.desksSequence().map { it.deepCopy() }.toList()
            persistentUpdateQueue.post {
                Trace.beginSection("DesktopRepository#UpdateRepoWork")
                ProtoLog.d(
                    WM_SHELL_DESKTOP_MODE,
                    "(%d): updatePersistentRepository user=%d",
                    userId,
                    userId,
                )
                try {
                    persistentRepository.addOrUpdateRepository(
                        userId,
                        desks,
                        desktopData
                            .getAllActiveDesks()
                            .map { desk -> desk.uniqueDisplayId to desk.deskId }
                            .toMap(),
                        preservedDisplaysByUniqueId,
                        rememberedBoundsRatioByPackageName,
                    )
                } catch (exception: Exception) {
                    ProtoLog.e(
                        WM_SHELL_DESKTOP_MODE,
                        "(%d): An exception occurred while updating the persistent repository \n%s",
                        userId,
                        exception.stackTraceToString(),
                    )
                } finally {
                    Trace.endSection()
                }
            }
        }

    private fun canCreateDesks(): Boolean {
        val deskLimit = desktopConfig.maxDeskLimit
        if (deskLimit == 0) return true
        return deskLimit > desktopData.getNumberOfDesks()
    }

    internal fun dump(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix  "
        pw.println("${prefix}DesktopRepository")
        pw.println("${innerPrefix}userId=$userId")
        dumpDesktopTaskData(pw, innerPrefix)
        pw.println("${innerPrefix}activeTasksListeners=${activeTasksListeners.size}")
        pw.println("${innerPrefix}visibleTasksListeners=${visibleTasksListeners.size}")
        pw.println("${innerPrefix}deskChangeListeners=${deskChangeListeners.size}")
        if (Flags.enableRememberedBounds()) {
            pw.println("${innerPrefix}rememberedBoundsRatioByPackageName:")
            rememberedBoundsRatioByPackageName.forEach { (packageName, bounds) ->
                pw.println("$innerPrefix  $packageName -> $bounds")
            }
        }
    }

    private fun dumpDesktopTaskData(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix  "
        desktopData
            .desksSequence()
            .groupBy { it.displayId }
            .map { (displayId, desks) ->
                Triple(displayId, desktopData.getActiveDesk(displayId)?.deskId, desks)
            }
            .forEach { (displayId, activeDeskId, desks) ->
                pw.println("${prefix}Display #$displayId:")
                pw.println("${innerPrefix}numOfDesks=${desks.size}")
                pw.println("${innerPrefix}activeDesk=$activeDeskId")
                pw.println("${innerPrefix}desks:")
                val desksPrefix = "$innerPrefix  "
                desks.forEach { desk ->
                    pw.println("${desksPrefix}Desk #${desk.deskId}:")
                    pw.print("$desksPrefix  activeTasks=")
                    pw.println(desk.activeTasks.toDumpString())
                    pw.print("$desksPrefix  visibleTasks=")
                    pw.println(desk.visibleTasks.toDumpString())
                    pw.print("$desksPrefix  freeformTasksInZOrder=")
                    pw.println(desk.freeformTasksInZOrder.toDumpString())
                    pw.print("$desksPrefix  minimizedTasks=")
                    pw.println(desk.minimizedTasks.toDumpString())
                    pw.print("$desksPrefix  shouldIgnoreNextRemovalTasks=")
                    pw.println(desk.shouldIgnoreNextRemovalTasks.toDumpString())
                    pw.print("$desksPrefix  fullImmersiveTaskId=")
                    pw.println(desk.fullImmersiveTaskId)
                    pw.print("$desksPrefix  topTransparentFullscreenTaskData=")
                    pw.println(desk.topTransparentFullscreenTaskData)
                }
            }
    }

    /** Listens to changes of desks state. */
    interface DeskChangeListener {
        /** Called when a new desk is added to a display. */
        fun onDeskAdded(displayId: Int, deskId: Int)

        /** Called when a desk is removed from a display. */
        fun onDeskRemoved(displayId: Int, deskId: Int)

        /** Called when the active desk in a display has changed. */
        fun onActiveDeskChanged(displayId: Int, newActiveDeskId: Int, oldActiveDeskId: Int)

        /** Called when the default desk in a display has changed. */
        fun onDefaultDeskChanged(displayId: Int, newDefaultDeskId: Int, oldDefaultDeskId: Int) {}

        /** Called when the conditions that allow the creation of a new desk change. */
        fun onCanCreateDesksChanged(canCreateDesks: Boolean)

        /** Called when a task is appearing in a desk. */
        fun onTaskAppearingInDesk(taskId: Int, displayId: Int, deskId: Int)
    }

    /** Listens to changes for active tasks in desktop mode. */
    interface ActiveTasksListener {
        fun onActiveTasksChanged(displayId: Int) {}
    }

    /** Listens to changes for visible tasks in desktop mode. */
    interface VisibleTasksListener {
        fun onTasksVisibilityChanged(displayId: Int, visibleTasksCount: Int) {}
    }

    /** An interface for the desktop hierarchy's data managed by this repository. */
    private interface DesktopData {
        /** Creates a desk record. */
        fun createDesk(
            displayId: Int,
            deskId: Int,
            uniqueDisplayId: String?,
            transientDesk: Boolean,
        )

        /** Adds an existing desk to a specific display */
        fun addDesk(displayId: Int, desk: Desk)

        /** Returns the desk with the given id, or null if it does not exist. */
        fun getDesk(deskId: Int): Desk?

        /** Returns the active desk in this display, or null if none are active. */
        fun getActiveDesk(displayId: Int): Desk?

        /** Sets the given desk as the active desk in the given display. */
        fun setActiveDesk(displayId: Int, deskId: Int)

        /** Sets the desk as inactive if it was active. */
        fun setDeskInactive(deskId: Int)

        /**
         * Returns the default desk in the given display. Useful when the system wants to activate a
         * desk but doesn't care about which one it activates (e.g. when putting a window into a
         * desk using the App Handle). May return null if the display does not support desks.
         *
         * TODO: 389787966 - consider removing or renaming. In practice, this is needed for
         *   soon-to-be deprecated IDesktopMode APIs, adb commands or entry-points into the only
         *   desk (single-desk devices) or the most-recent desk (multi-desk devices).
         */
        fun getDefaultDesk(displayId: Int): Desk?

        /** Returns all the active desks of all displays. */
        fun getAllActiveDesks(): Set<Desk>

        /** Returns the number of desks across all displays. */
        fun getNumberOfDesks(): Int

        /** Returns the number of desks in the given display. */
        fun getNumberOfDesks(displayId: Int): Int

        /** Returns a list of ordered desks in a given display. */
        fun getOrderedDesks(displayId: Int): List<Desk>

        /** Applies a function to all desks. */
        fun forAllDesks(consumer: (Desk) -> Unit)

        /** Applies a function to all desks. */
        fun forAllDesks(consumer: (displayId: Int, Desk) -> Unit)

        /** Applies a function to all desks under the given display. */
        fun forAllDesks(displayId: Int, consumer: (Desk) -> Unit)

        /** Returns a sequence of all desks. */
        fun desksSequence(): Sequence<Desk>

        /** Returns a sequence of all desks under the given display. */
        fun desksSequence(displayId: Int): Sequence<Desk>

        /** Remove an existing desk if it exists. */
        fun remove(deskId: Int)

        /** Returns the id of the display where the given desk is located. */
        fun getDisplayForDesk(deskId: Int): Int

        /** Perform needed cleanup when a display is removed. */
        fun removeDisplay(displayId: Int)
    }

    /** A [DesktopData] implementation that supports multiple desks. */
    private class MultiDesktopData : DesktopData {
        private val desktopDisplays = SparseArray<DesktopDisplay>()

        override fun createDesk(
            displayId: Int,
            deskId: Int,
            uniqueDisplayId: String?,
            transientDesk: Boolean,
        ) {
            val display =
                desktopDisplays[displayId]
                    ?: DesktopDisplay(displayId).also { desktopDisplays[displayId] = it }
            check(display.orderedDesks.none { desk -> desk.deskId == deskId }) {
                "Attempting to create desk#$deskId that already exists in display#$displayId"
            }
            display.orderedDesks.add(
                Desk(
                    deskId = deskId,
                    displayId = displayId,
                    uniqueDisplayId = uniqueDisplayId,
                    transientDesk = transientDesk,
                )
            )
        }

        override fun addDesk(displayId: Int, desk: Desk) {
            val display =
                desktopDisplays[displayId]
                    ?: DesktopDisplay(displayId).also { desktopDisplays[displayId] = it }
            check(
                display.orderedDesks.none { existingDesk -> desk.deskId == existingDesk.deskId }
            ) {
                "Attempting to add desk#${desk.deskId} that already exists in display#$displayId"
            }
            display.orderedDesks.add(desk)
        }

        override fun getDesk(deskId: Int): Desk? {
            desktopDisplays.forEach { _, display ->
                val desk = display.orderedDesks.find { desk -> desk.deskId == deskId }
                if (desk != null) {
                    return desk
                }
            }
            return null
        }

        override fun getActiveDesk(displayId: Int): Desk? {
            val display = desktopDisplays[displayId] ?: return null
            if (display.activeDeskId == null) return null
            return display.orderedDesks.find { it.deskId == display.activeDeskId }
        }

        override fun setActiveDesk(displayId: Int, deskId: Int) {
            val display =
                desktopDisplays[displayId] ?: error("Expected display#$displayId to exist")
            val desk = display.orderedDesks.single { it.deskId == deskId }
            display.activeDeskId = desk.deskId
        }

        override fun setDeskInactive(deskId: Int) {
            desktopDisplays.forEach { id, display ->
                if (display.activeDeskId == deskId) {
                    display.activeDeskId = null
                }
            }
        }

        override fun getDefaultDesk(displayId: Int): Desk? {
            val display = desktopDisplays[displayId] ?: return null
            return display.orderedDesks.find { it.deskId == display.activeDeskId }
                ?: display.orderedDesks.firstOrNull()
        }

        override fun getOrderedDesks(displayId: Int): List<Desk> =
            desktopDisplays[displayId]?.orderedDesks?.toList() ?: emptyList()

        override fun getAllActiveDesks(): Set<Desk> {
            return desktopDisplays
                .valueIterator()
                .asSequence()
                .filter { display -> display.activeDeskId != null }
                .map { display ->
                    display.orderedDesks.single { it.deskId == display.activeDeskId }
                }
                .toSet()
        }

        override fun getNumberOfDesks(): Int =
            desktopDisplays.valueIterator().asSequence().sumOf { display ->
                display.orderedDesks.size
            }

        override fun getNumberOfDesks(displayId: Int): Int =
            desktopDisplays[displayId]?.orderedDesks?.size ?: 0

        override fun forAllDesks(consumer: (Desk) -> Unit) {
            desktopDisplays.forEach { _, display -> display.orderedDesks.forEach { consumer(it) } }
        }

        override fun forAllDesks(consumer: (Int, Desk) -> Unit) {
            desktopDisplays.forEach { _, display ->
                display.orderedDesks.forEach { consumer(display.displayId, it) }
            }
        }

        override fun forAllDesks(displayId: Int, consumer: (Desk) -> Unit) {
            desktopDisplays
                .valueIterator()
                .asSequence()
                .filter { display -> display.displayId == displayId }
                .flatMap { display -> display.orderedDesks.asSequence() }
                .forEach { desk -> consumer(desk) }
        }

        override fun desksSequence(): Sequence<Desk> =
            desktopDisplays.valueIterator().asSequence().flatMap { display ->
                display.orderedDesks.asSequence()
            }

        override fun desksSequence(displayId: Int): Sequence<Desk> =
            desktopDisplays[displayId]?.orderedDesks?.asSequence() ?: emptySequence()

        override fun remove(deskId: Int) {
            setDeskInactive(deskId)
            desktopDisplays.forEach { _, display ->
                display.orderedDesks.removeIf { it.deskId == deskId }
            }
        }

        override fun getDisplayForDesk(deskId: Int): Int =
            desksSequence().find { it.deskId == deskId }?.displayId
                ?: error("Display for desk=$deskId not found")

        override fun removeDisplay(displayId: Int) {
            desktopDisplays.remove(displayId)
        }
    }

    companion object {
        private const val TAG = "DesktopRepository"

        const val INVALID_DESK_ID = -1
    }
}

private fun <T> Iterable<T>.toDumpString(): String =
    joinToString(separator = ", ", prefix = "[", postfix = "]")
