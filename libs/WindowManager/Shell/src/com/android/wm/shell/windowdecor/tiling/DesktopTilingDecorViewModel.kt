/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.windowdecor.tiling

import android.app.ActivityManager
import android.app.ActivityManager.RunningTaskInfo
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.util.SparseArray
import android.window.DisplayAreaInfo
import android.window.WindowContainerTransaction
import androidx.core.util.getOrElse
import androidx.core.util.keyIterator
import androidx.core.util.valueIterator
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.common.DisplayChangeController
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.desktopmode.DesktopModeEventLogger
import com.android.wm.shell.desktopmode.DesktopScrimController
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.ReturnToDragStartAnimator
import com.android.wm.shell.desktopmode.ToggleResizeDesktopTaskTransitionHandler
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.shared.annotations.ShellMainThreadImmediate
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.WindowDecorationWrapper
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainCoroutineDispatcher

/** Manages tiling for each displayId/userId independently. */
class DesktopTilingDecorViewModel(
    private val context: Context,
    @ShellMainThread private val mainDispatcher: MainCoroutineDispatcher,
    @ShellMainThreadImmediate private val mainImmediateScope: CoroutineScope,
    @ShellBackgroundThread private val bgScope: CoroutineScope,
    private val displayController: DisplayController,
    private val rootTdaOrganizer: RootTaskDisplayAreaOrganizer,
    private val syncQueue: SyncTransactionQueue,
    private val transitions: Transitions,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val toggleResizeDesktopTaskTransitionHandler: ToggleResizeDesktopTaskTransitionHandler,
    private val returnToDragStartAnimator: ReturnToDragStartAnimator,
    private val desktopUserRepositories: DesktopUserRepositories,
    private val desktopModeEventLogger: DesktopModeEventLogger,
    private val taskResourceLoader: WindowDecorTaskResourceLoader,
    private val focusTransitionObserver: FocusTransitionObserver,
    private val mainExecutor: ShellExecutor,
    private val desktopState: DesktopState,
    shellInit: ShellInit,
    private val shellController: ShellController,
    private val interactionJankMonitor: InteractionJankMonitor,
    private val decorThemeUtilFactory: DecorThemeUtil.Factory,
    private val desksOrganizer: DesksOrganizer,
    private val desktopHomeScreenPeekState: DesktopHomeScreenPeekState,
    private val desktopScrimController: DesktopScrimController,
) :
    DisplayChangeController.OnDisplayChangingListener,
    DesktopHomeScreenPeekState.OnPeekStateChangeListener {
    @VisibleForTesting
    var tilingHandlerByUserAndDeskId = SparseArray<SparseArray<DesktopTilingWindowDecoration>>()
    var currentUserId: Int = -1

    init {
        // TODO(b/374309287): Move this interface implementation to
        // [DesktopModeWindowDecorViewModel] when the migration is done.
        shellInit.addInitCallback(
            {
                displayController.addDisplayChangingController(this)
                desktopHomeScreenPeekState.addListener(this)
            },
            this,
        )
    }

    fun snapToHalfScreen(
        taskInfo: ActivityManager.RunningTaskInfo,
        windowDecoration: WindowDecorationWrapper,
        position: DesktopTasksController.SnapPosition,
        currentBounds: Rect,
        destinationDisplayId: Int,
        destinationBounds: Rect? = null,
        onAnimationStart: OnAnimationStartListener? = null,
    ): Boolean {
        val deskId = getCurrentActiveOrDefaultDeskForDisplay(destinationDisplayId) ?: return false
        val handler =
            tilingHandlerByUserAndDeskId
                .getOrElse(currentUserId) {
                    SparseArray<DesktopTilingWindowDecoration>().also {
                        tilingHandlerByUserAndDeskId[currentUserId] = it
                    }
                }
                .getOrElse(deskId) {
                    val userHandlerList = tilingHandlerByUserAndDeskId[currentUserId]
                    DesktopTilingWindowDecoration(
                            context,
                            mainDispatcher,
                            mainImmediateScope,
                            bgScope,
                            syncQueue,
                            displayController,
                            taskResourceLoader,
                            destinationDisplayId,
                            deskId,
                            rootTdaOrganizer,
                            transitions,
                            shellTaskOrganizer,
                            toggleResizeDesktopTaskTransitionHandler,
                            returnToDragStartAnimator,
                            desktopUserRepositories,
                            desktopModeEventLogger,
                            focusTransitionObserver,
                            mainExecutor,
                            desktopState,
                            shellController,
                            interactionJankMonitor,
                            decorThemeUtilFactory = decorThemeUtilFactory,
                            desksOrganizer = desksOrganizer,
                            desktopScrimController = desktopScrimController,
                        )
                        .also { userHandlerList[deskId] = it }
                }
        transitions.registerObserver(handler)
        return handler.onAppTiled(
            taskInfo,
            windowDecoration,
            position,
            currentBounds,
            destinationBounds,
            onAnimationStart,
        )
    }

    fun removeTaskIfTiled(displayId: Int, taskId: Int) {
        val deskId = getCurrentActiveOrDefaultDeskForDisplay(displayId) ?: return
        tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)?.removeTaskIfTiled(taskId)
    }

    fun moveTaskToFrontIfTiled(taskInfo: RunningTaskInfo): Boolean {
        val deskId = getCurrentActiveOrDefaultDeskForDisplay(taskInfo.displayId) ?: return false
        // Always pass focus=true because taskInfo.isFocused is not updated yet.
        return tilingHandlerByUserAndDeskId[currentUserId]
            ?.get(deskId)
            ?.moveTiledPairToFront(taskInfo.taskId, isFocusedOnDisplay = true) ?: false
    }

    fun onTaskLaunchStarted() {
        val activeUserHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        for (tilingHandler in activeUserHandlers.valueIterator()) {
            tilingHandler.onTaskLaunchStarted()
        }
    }

    fun onDeskSwitchAnimationStarting(displayId: Int, fromDeskId: Int, toDeskId: Int) {
        val userHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        userHandlers[fromDeskId]?.hideDividerBar()
        userHandlers[toDeskId]?.hideDividerBar()
    }

    fun onDeskSwitchAnimationEnded(displayId: Int, deskId: Int) {
        val userHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        userHandlers[deskId]?.showDividerBar(isTilingVisibleAfterRecents = false)
    }

    fun onOverviewAnimationEndedToSameDesk() {
        val activeUserHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        for (tilingHandler in activeUserHandlers.valueIterator()) {
            tilingHandler.onRecentsAnimationEndedToSameDesk()
        }
    }

    override fun onPeekStarted(displayId: Int) {
        if (!Flags.enableHomeScreenPeeking()) {
            return
        }
        val activeUserHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        for (tilingHandler in activeUserHandlers.valueIterator()) {
            if (tilingHandler.displayId == displayId) {
                tilingHandler.hideDividerBar()
            }
        }
    }

    override fun onUnpeekFinished(displayId: Int) {
        if (!Flags.enableHomeScreenPeeking()) {
            return
        }
        val activeUserHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        for (tilingHandler in activeUserHandlers.valueIterator()) {
            if (tilingHandler.displayId == displayId) {
                tilingHandler.showDividerBar(isTilingVisibleAfterRecents = false)
            }
        }
    }

    fun getDividerBounds(deskId: Int): Rect =
        tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)?.getDividerBounds() ?: Rect()

    fun onDisplayLayoutChange(
        displayId: Int,
        newConfig: Configuration?,
        oldStableBounds: Rect,
        newToOldDpiRatio: Double,
    ) {
        val handlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
        for (handler in handlers.valueIterator()) {
            if (handler.displayId == displayId)
                handler.onDisplayLayoutChanged(newConfig, oldStableBounds, newToOldDpiRatio)
        }
    }

    fun onUserChange(userId: Int) {
        if (userId == currentUserId) return
        try {
            val activeUserHandlers = tilingHandlerByUserAndDeskId[currentUserId] ?: return
            for (tilingHandler in activeUserHandlers.valueIterator()) {
                tilingHandler.hideDividerBar()
            }
        } finally {
            currentUserId = userId
        }
    }

    override fun onDisplayChange(
        displayId: Int,
        fromRotation: Int,
        toRotation: Int,
        newDisplayAreaInfo: DisplayAreaInfo?,
        t: WindowContainerTransaction?,
    ) {
        // Exit if the rotation hasn't changed or is changed by 180 degrees. [fromRotation] and
        // [toRotation] can be one of the [@Surface.Rotation] values.
        if ((fromRotation % 2 == toRotation % 2)) return
        resetAllDesksWithDisplayId(displayId)
    }

    /**
     * Resets tiling sessions for all desks on the disconnected display and retains tiling data if
     * the destination display supports desktop mode, otherwise erases all tiling data.
     */
    fun onDisplayDisconnected(disconnectedDisplayId: Int) {
        // Reset the tiling session but keep the persistence data for when the moved desks
        // are activated again.
        for (userHandlerList in tilingHandlerByUserAndDeskId.valueIterator()) {
            val desksToRemove = ArrayList<Int>()
            for (desk in userHandlerList.keyIterator()) {
                val handler = userHandlerList[desk]
                if (disconnectedDisplayId == handler.displayId) {
                    handler.resetTilingSession(shouldPersistTilingData = true)
                    desksToRemove.add(desk)
                }
            }
            desksToRemove.forEach { desk -> userHandlerList.remove(desk) }
        }
    }

    private fun resetAllDesksWithDisplayId(displayId: Int) {
        for (userHandlerList in tilingHandlerByUserAndDeskId.valueIterator()) {
            for (handler in userHandlerList.valueIterator()) {
                if (displayId == handler.displayId) {
                    handler.resetTilingSession()
                }
            }
        }
    }

    fun getRightSnapBoundsIfTiled(displayId: Int): Rect {
        val displayLayout = displayController.getDisplayLayout(displayId)
        val displayContext = displayController.getDisplayContext(displayId) ?: return Rect()
        val stableBounds = Rect()
        displayLayout?.getStableBounds(stableBounds)
        val snapBounds =
            Rect(
                stableBounds.left +
                    stableBounds.width() / 2 +
                    displayContext.resources.getDimensionPixelSize(
                        R.dimen.split_divider_bar_width
                    ) / 2,
                stableBounds.top,
                stableBounds.right,
                stableBounds.bottom,
            )

        val deskId = getCurrentActiveOrDefaultDeskForDisplay(displayId) ?: return snapBounds
        val tilingHandler = tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)
        return tilingHandler?.getRightSnapBoundsIfTiled() ?: snapBounds
    }

    fun getLeftSnapBoundsIfTiled(displayId: Int): Rect {
        val displayLayout = displayController.getDisplayLayout(displayId)
        val displayContext = displayController.getDisplayContext(displayId) ?: return Rect()
        val stableBounds = Rect()
        displayLayout?.getStableBounds(stableBounds)
        val snapBounds =
            Rect(
                stableBounds.left,
                stableBounds.top,
                stableBounds.left + stableBounds.width() / 2 -
                    displayContext.resources.getDimensionPixelSize(
                        R.dimen.split_divider_bar_width
                    ) / 2,
                stableBounds.bottom,
            )

        val deskId = getCurrentActiveOrDefaultDeskForDisplay(displayId) ?: return snapBounds
        val tilingHandler = tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)
        return tilingHandler?.getLeftSnapBoundsIfTiled() ?: snapBounds
    }

    /** Notifies tiling of a desk being deactivated. */
    fun onDeskDeactivated(deskId: Int) {
        tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)?.hideDividerBar()
    }

    /** Returns whether [deskId] already exists and active or needs initialization. */
    fun tilingDeskActive(deskId: Int): Boolean =
        tilingHandlerByUserAndDeskId[currentUserId]?.contains(deskId) ?: false

    /** Destroys a tiling session for a removed desk. */
    fun onDeskRemoved(deskId: Int) {
        tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)?.resetTilingSession()
        tilingHandlerByUserAndDeskId[currentUserId]?.remove(deskId)
    }

    fun onExplodedViewReorder(deskId: Int, topTaskId: Int) {
        tilingHandlerByUserAndDeskId[currentUserId]?.get(deskId)?.onExplodedViewReorder(topTaskId)
    }

    fun getCurrentActiveOrDefaultDeskForDisplay(displayId: Int): Int? =
        desktopUserRepositories.current.getActiveDeskId(displayId)
            ?: desktopUserRepositories.current.getDefaultDeskId(displayId)

    // TODO(b/478792808): Remove suppression
    @SuppressWarnings("ProtoLogNonConstantFormat")
    private fun logW(msg: String, vararg arguments: Any?) {
        // protolog:skip-transform
        ProtoLog.w(WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
    }

    // TODO(b/478792808): Remove suppression
    @SuppressWarnings("ProtoLogNonConstantFormat")
    private fun logE(msg: String, vararg arguments: Any?) {
        // protolog:skip-transform
        ProtoLog.e(WM_SHELL_DESKTOP_MODE, "%s: $msg", TAG, *arguments)
    }

    companion object {
        private const val TAG = "DesktopTilingDecorViewModel"
    }
}
