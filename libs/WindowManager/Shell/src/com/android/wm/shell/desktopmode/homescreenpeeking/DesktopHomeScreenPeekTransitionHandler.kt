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

package com.android.wm.shell.desktopmode.homescreenpeeking

import android.animation.ValueAnimator
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Trace
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.core.animation.addListener
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_HOME_SCREEN_PEEK
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_HOME_SCREEN_UNPEEK
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.Transitions
import java.util.function.Supplier

/** Class to manage home screen peeking transitions and animations in desktop mode. */
class DesktopHomeScreenPeekTransitionHandler(
    private val context: Context,
    private val desktopHomeScreenPeekState: DesktopHomeScreenPeekState,
    private val mainExecutor: ShellExecutor,
    private val transitions: Transitions,
    private val transactionSupplier: Supplier<SurfaceControl.Transaction>,
    private val desktopWallpaperActivityTokenProvider: DesktopWallpaperActivityTokenProvider,
    private val interactionJankMonitor: InteractionJankMonitor,
    private val desksOrganizer: DesksOrganizer,
    private val userRepositories: DesktopUserRepositories,
    private val shellController: ShellController,
    @ShellMainThread private val handler: Handler,
    shellInit: ShellInit,
) : Transitions.TransitionHandler {

    /**
     * Map to track the intent of active transitions. Entry is added when transition is requested
     * and removed in onTransitionFinished.
     */
    private val activeTransitions = mutableMapOf<IBinder, TransitionData>()

    init {
        shellInit.addInitCallback({ transitions.addHandler(this) }, this)
    }

    /**
     * Starts a TRANSIT_CHANGE transition for the provided WindowContainerTransaction, with an
     * optional callback to run when the transition animation is finished.
     */
    // TODO(b/496146839): Remove DEFAULT_DISPLAY defaults when callers provide per-display.
    fun startTransition(
        isPeek: Boolean,
        wct: WindowContainerTransaction,
        displayIds: Set<Int> = setOf(DEFAULT_DISPLAY),
    ): IBinder {
        val transition = transitions.startTransition(TRANSIT_CHANGE, wct, this)
        activeTransitions[transition] = TransitionData(isPeek, displayIds)
        return transition
    }

    /** Records the intent of a transition to identify it during animation. */
    // TODO(b/496146839): Remove DEFAULT_DISPLAY defaults when callers provide per-display.
    fun markTransition(
        transition: IBinder,
        isPeek: Boolean,
        displayIds: Set<Int> = setOf(DEFAULT_DISPLAY),
    ) {
        activeTransitions[transition] = TransitionData(isPeek, displayIds)
    }

    // Setting this as active handler directly in startTransition.
    @Deprecated("Use handleRequestOnly instead.", ReplaceWith("handleRequestOnly"))
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    /**
     * Animates the transition, handling the layering, dispatching to other handlers if necessary,
     * and starting the local animator for desktop tasks.
     */
    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean =
        startPeekAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCallback,
            dispatchRemaining = true,
        )

    /**
     * Animates the transition, handling layering, dispatching to other handlers if necessary, and
     * starting the local animator for desktop tasks.
     */
    fun startPeekAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        dispatchRemaining: Boolean,
    ): Boolean {
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: startAnimation", TAG)
        val transitionData = activeTransitions[transition] ?: return false
        val desktopChanges = getDesktopChanges(info)
        if (desktopChanges.isEmpty()) {
            ProtoLog.w(
                WM_SHELL_DESKTOP_MODE,
                "%s: delegating transition, as no desktop TransitionInfo.Change exists.",
                TAG,
            )
            resetTransition(transition)
            return false
        }
        val homeChanges = mutableMapOf<Int, TransitionInfo.Change>()
        val wallpaperChanges = mutableMapOf<Int, TransitionInfo.Change>()
        transitionData.displayIds.forEach { displayId ->
            getHomeChange(info, displayId)?.let { homeChanges[displayId] = it }
            getDesktopWallpaperActivityChange(info, displayId)?.let {
                wallpaperChanges[displayId] = it
            }
        }
        val isAnimatingToPeek = transitionData.isPeek
        val handledLocally = desktopChanges + homeChanges.values + wallpaperChanges.values
        info.changes.removeAll(handledLocally.toSet())
        if (info.changes.isNotEmpty()) {
            val zOrder =
                zOrderHandledChanges(
                    desktopChanges,
                    homeChanges.values,
                    wallpaperChanges.values,
                    startTransaction,
                )
            ensureLaunchedTaskAbovePeekingTasks(desktopChanges, info, startTransaction, zOrder)
        }
        val finishCb =
            info.changes
                .takeIf { it.isNotEmpty() && dispatchRemaining }
                ?.let {
                    val syncedFinishCb = createSyncedFinishCallback(finishCallback, transition)
                    transitions.dispatchTransition(
                        transition,
                        info,
                        startTransaction,
                        finishTransaction,
                        syncedFinishCb,
                        this,
                    )
                    syncedFinishCb
                } ?: createFinishCallback(finishCallback, transition)
        val animator =
            createPeekAnimator(
                finishCb,
                desktopChanges,
                homeChanges,
                wallpaperChanges,
                isAnimatingToPeek,
            )
        setStartAndFinishTransactionValues(
            startTransaction,
            finishTransaction,
            desktopChanges,
            homeChanges,
            wallpaperChanges,
            isAnimatingToPeek,
        )
        startTransaction.apply()
        mainExecutor.execute { animator.start() }
        return true
    }

    override fun onTransitionConsumed(
        transition: IBinder,
        aborted: Boolean,
        finishTransaction: SurfaceControl.Transaction?,
    ) {
        resetTransition(transition)
        ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: peek transition consumed", TAG)
    }

    /** Returns the list of changes that are handled by this handler. */
    fun getHandledChanges(info: TransitionInfo): List<TransitionInfo.Change> {
        val desktopChanges = getDesktopChanges(info)
        if (desktopChanges.isEmpty()) return emptyList()
        val displayIds = desktopChanges.mapNotNull { it.taskInfo?.displayId }.toSet()
        val homeChanges = displayIds.mapNotNull { getHomeChange(info, it) }
        val wallpaperChanges = displayIds.mapNotNull { getDesktopWallpaperActivityChange(info, it) }
        return desktopChanges + homeChanges + wallpaperChanges
    }

    /**
     * Returns the list of changes related to desktop tasks within a desk that should be peeked or
     * unpeeked.
     */
    private fun getDesktopChanges(info: TransitionInfo): List<TransitionInfo.Change> =
        info.changes.filter {
            it.taskInfo?.let { taskInfo ->
                val deskId =
                    desksOrganizer.getDeskIdFromTaskInfo(taskInfo)
                        ?: userRepositories
                            .getProfile(shellController.currentUserId)
                            .getActiveDeskId(taskInfo.displayId)
                        ?: return@filter false
                desktopHomeScreenPeekState.isTaskPeeked(deskId, taskInfo.taskId)
            } ?: false
        }

    /** Returns the change for the DesktopWallpaperActivity if it exists in the transition. */
    private fun getDesktopWallpaperActivityChange(
        info: TransitionInfo,
        displayId: Int,
    ): TransitionInfo.Change? =
        info.changes.find {
            it.taskInfo?.token == desktopWallpaperActivityTokenProvider.getToken(displayId)
        }

    /** Returns the change for the Home screen if it exists in the transition. */
    private fun getHomeChange(info: TransitionInfo, displayId: Int): TransitionInfo.Change? =
        info.changes.find {
            it.taskInfo?.activityType == ACTIVITY_TYPE_HOME && it.taskInfo?.displayId == displayId
        }

    /** Ensures handled changes are at a lower Z-order than any dispatched changes. */
    private fun zOrderHandledChanges(
        desktopChanges: List<TransitionInfo.Change>,
        homeChanges: Collection<TransitionInfo.Change>,
        wallpaperChanges: Collection<TransitionInfo.Change>,
        startTransaction: SurfaceControl.Transaction,
    ): Int {
        var zOrder = -(desktopChanges.size + homeChanges.size + wallpaperChanges.size)
        homeChanges.forEach { startTransaction.setLayer(it.leash, zOrder++) }
        wallpaperChanges.forEach { startTransaction.setLayer(it.leash, zOrder++) }
        desktopChanges.reversed().forEach { change ->
            startTransaction.setLayer(change.leash, zOrder++)
        }
        return zOrder
    }

    /**
     * Ensure the launched task is on top of unpeeking tasks, and that they share the same animation
     * root if unpeeking tasks exist.
     */
    private fun ensureLaunchedTaskAbovePeekingTasks(
        desktopChanges: List<TransitionInfo.Change>,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        zOrder: Int,
    ) {
        if (desktopChanges.isEmpty()) {
            return
        }
        val desktopRoot = TransitionUtil.getRootFor(desktopChanges.first(), info)
        var openingZOrder = zOrder
        val openingChangesBottomToTop =
            info.changes
                .filter { TransitionUtil.isOpeningMode(it.mode) && it.taskInfo != null }
                .reversed()
        openingChangesBottomToTop.forEach { openingChange ->
            val openingChangeRoot = TransitionUtil.getRootFor(openingChange, info)
            if (openingChangeRoot != desktopRoot) {
                startTransaction.reparent(openingChange.leash, desktopRoot.leash)
                // Adjust position relative to the new root
                startTransaction.setPosition(
                    openingChange.leash,
                    openingChange.startAbsBounds.left - desktopRoot.offset.x.toFloat(),
                    openingChange.startAbsBounds.top - desktopRoot.offset.y.toFloat(),
                )
            }
            startTransaction.setLayer(openingChange.leash, openingZOrder++)
        }
    }

    /**
     * Animates the desktop tasks between peek and unpeek states.
     *
     * Also animates the DesktopWallpaperActivity and home screen if they exist, to reveal home.
     */
    private fun createPeekAnimator(
        finishCallback: Transitions.TransitionFinishCallback,
        desktopChanges: List<TransitionInfo.Change>,
        homeChanges: Map<Int, TransitionInfo.Change>,
        wallpaperChanges: Map<Int, TransitionInfo.Change>,
        isAnimatingToPeek: Boolean,
    ): ValueAnimator {
        val transaction = transactionSupplier.get()
        return ValueAnimator.ofFloat(0f, 1f).apply {
            addUpdateListener { animation ->
                val fraction = animation.animatedFraction
                // Translate desktop tasks.
                desktopChanges.forEach { change ->
                    val start = getAnimationStartBoundsForTask(change, isAnimatingToPeek)
                    val end = change.endAbsBounds
                    val x = start.left + (end.left - start.left) * fraction
                    transaction.setPosition(change.leash, x, start.top.toFloat())
                }
                // Reveal or hide the home screen via alpha animation per display.
                homeChanges.forEach { (_, homeChange) ->
                    val alpha = if (isAnimatingToPeek) fraction else 1f - fraction
                    transaction.setAlpha(homeChange.leash, alpha)
                }
                // Reveal or hide the DesktopWallpaperActivity via alpha animation per display.
                wallpaperChanges.forEach { (_, wallpaperChange) ->
                    val alpha = if (isAnimatingToPeek) 1f - fraction else fraction
                    transaction.setAlpha(wallpaperChange.leash, alpha)
                }
                transaction.apply()
            }
            val cuj =
                if (isAnimatingToPeek) {
                    CUJ_DESKTOP_MODE_HOME_SCREEN_PEEK
                } else {
                    CUJ_DESKTOP_MODE_HOME_SCREEN_UNPEEK
                }
            val traceCookie = System.identityHashCode(this@apply)
            val traceName =
                "DesktopHomeScreenPeekTransitionHandler#" +
                    if (isAnimatingToPeek) "peek" else "unpeek"
            addListener(
                onStart = {
                    val jankConfig =
                        InteractionJankMonitor.Configuration.Builder.withSurface(
                            cuj,
                            context,
                            desktopChanges.first().leash,
                            handler,
                        )
                    Trace.beginAsyncSection(traceName, traceCookie)
                    interactionJankMonitor.begin(jankConfig)
                },
                onEnd = {
                    finishCallback.onTransitionFinished(/* wct= */ null)
                    Trace.endAsyncSection(traceName, traceCookie)
                    interactionJankMonitor.end(cuj)
                    ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: startAnimation finished", TAG)
                },
                onCancel = { interactionJankMonitor.cancel(cuj) },
            )
        }
    }

    /** Set start and finish transaction values for desktop, home, and wallpaper changes. */
    private fun setStartAndFinishTransactionValues(
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        desktopChanges: List<TransitionInfo.Change>,
        homeChanges: Map<Int, TransitionInfo.Change>,
        wallpaperChanges: Map<Int, TransitionInfo.Change>,
        isAnimatingToPeek: Boolean,
    ) {
        desktopChanges.forEach { change ->
            // Use stored task bounds instead of startAbsBounds to avoid issues where WM Core might
            // have reset the bounds before the Shell transition starts. (E.g. app restart attempts)
            val start = getAnimationStartBoundsForTask(change, isAnimatingToPeek)
            val end = change.endAbsBounds
            startTransaction.setPosition(change.leash, start.left.toFloat(), start.top.toFloat())
            finishTransaction.setPosition(change.leash, end.left.toFloat(), end.top.toFloat())
        }
        wallpaperChanges.forEach { (_, change) ->
            val leash = change.leash
            val alpha = if (isAnimatingToPeek) 1f else 0f
            startTransaction.setAlpha(leash, alpha)
            finishTransaction.setAlpha(leash, 1f - alpha)
        }
        homeChanges.forEach { (_, change) ->
            val leash = change.leash
            if (isAnimatingToPeek) {
                startTransaction.setAlpha(leash, 0f)
                finishTransaction.setAlpha(leash, 1f)
            }
        }
    }

    /**
     * Creates a finish callback that waits for both the local animation and the dispatched
     * transition to complete before calling the original finishCallback.
     */
    private fun createSyncedFinishCallback(
        finishCallback: Transitions.TransitionFinishCallback,
        transition: IBinder,
    ): Transitions.TransitionFinishCallback {
        var subAnimationCount = 2
        var combinedWct: WindowContainerTransaction? = null
        return Transitions.TransitionFinishCallback { wct ->
            subAnimationCount--
            wct?.let { combinedWct = combinedWct?.apply { merge(it, true) } ?: it }
            if (subAnimationCount == 0) {
                resetTransition(transition)
                ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: peek transition completed", TAG)
                finishCallback.onTransitionFinished(combinedWct ?: WindowContainerTransaction())
            }
        }
    }

    /**
     * Creates a finish callback that waits for the local animation to complete before resetting the
     * peek states and calling the original finishCallback.
     */
    private fun createFinishCallback(
        finishCallback: Transitions.TransitionFinishCallback,
        transition: IBinder,
    ): Transitions.TransitionFinishCallback {
        return Transitions.TransitionFinishCallback { wct ->
            resetTransition(transition)
            ProtoLog.v(WM_SHELL_DESKTOP_MODE, "%s: peek transition completed", TAG)
            finishCallback.onTransitionFinished(wct)
        }
    }

    /** Removes the transition from the active transitions and resets the peek state if required. */
    private fun resetTransition(transition: IBinder) {
        val transitionData = activeTransitions.remove(transition) ?: return
        transitionData.displayIds.forEach { displayId ->
            val activeDeskId =
                userRepositories
                    .getProfile(shellController.currentUserId)
                    .getActiveDeskId(displayId) ?: return@forEach
            if (transitionData.isPeek) {
                desktopHomeScreenPeekState.setPeekState(
                    activeDeskId,
                    DesktopHomeScreenPeekState.PeekState.PEEKING,
                )
            } else {
                desktopHomeScreenPeekState.clearPeekState(activeDeskId)
            }
        }
    }

    /** Returns the task's starting bounds for animating. */
    private fun getAnimationStartBoundsForTask(
        change: TransitionInfo.Change,
        isAnimatingToPeek: Boolean,
    ): Rect {
        val taskId = change.taskInfo?.taskId
        val deskId =
            change.taskInfo?.let { desksOrganizer.getDeskIdFromTaskInfo(it) }
                ?: change.taskInfo?.displayId?.let {
                    userRepositories.getProfile(shellController.currentUserId).getActiveDeskId(it)
                }
                ?: return change.startAbsBounds
        if (taskId != null && !isAnimatingToPeek) {
            if (desktopHomeScreenPeekState.isTaskPeeked(deskId, taskId)) {
                val bounds = desktopHomeScreenPeekState.getPeekedBoundsForTask(deskId, taskId)
                if (bounds != null) {
                    return bounds
                }
            }
        }
        return change.startAbsBounds
    }

    /**
     * Tracks the animation direction and target displays for an in-flight peeking transition.
     *
     * @property isPeek True if peeking, false if unpeeking.
     * @property displayIds Displays involved in the transition.
     */
    private data class TransitionData(val isPeek: Boolean, val displayIds: Set<Int>)

    companion object {
        private const val TAG = "DesktopHomeScreenPeekTransitionHandler"
    }
}
