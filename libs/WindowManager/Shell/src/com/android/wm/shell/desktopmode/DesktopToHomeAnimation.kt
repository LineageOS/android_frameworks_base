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

package com.android.wm.shell.desktopmode

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.content.Context
import android.graphics.PointF
import android.os.Handler
import android.os.IBinder
import android.util.TypedValue
import android.view.Display
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import com.android.internal.jank.InteractionJankMonitor
import com.android.window.flags.Flags
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.recents.RecentTasksController
import com.android.wm.shell.shared.animation.MinimizeAnimator
import com.android.wm.shell.shared.annotations.ShellAnimationThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.transition.Transitions
import java.util.Optional
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Handles the animation for transitioning from Desktop mode to the Home screen, fading out freeform
 * tasks.
 */
class DesktopToHomeAnimation
@Inject
constructor(
    private val context: Context,
    private val displayController: DisplayController,
    private val interactionJankMonitor: InteractionJankMonitor,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    @ShellAnimationThread private val animExecutor: ShellExecutor,
    @ShellAnimationThread private val animHandler: Handler,
    private val transactionSupplier: TransactionSupplier,
    private val desktopModeAnimationConfig: DesktopModeAnimationConfig,
    @param:DynamicOverride private val desksOrganizer: DesksOrganizer,
    private val recentTasksController: Optional<RecentTasksController>,
) {

    /**
     * Checks if the transition represents a Desktop-to-Home transition and returns the list of
     * freeform changes that should be faded out.
     *
     * @param info the transition information.
     * @return the list of freeform task changes to fade out, or null if this transition should not
     *   be handled by this animation.
     */
    private fun getFadingChanges(info: TransitionInfo): List<TransitionInfo.Change>? {
        val freeformToBackChanges =
            info.changes.filter { change ->
                change.mode == WindowManager.TRANSIT_TO_BACK &&
                    change.taskInfo?.isFreeform == true &&
                    !desksOrganizer.isDeskChange(change)
            }

        val homeToFrontChange =
            info.changes.any { change ->
                val isHome = change.taskInfo?.activityType == ACTIVITY_TYPE_HOME
                val isToFront = change.mode == WindowManager.TRANSIT_TO_FRONT
                val isMoveToTop =
                    change.mode == WindowManager.TRANSIT_CHANGE &&
                        change.hasAnyFlag(TransitionInfo.FLAG_MOVED_TO_TOP)
                isHome && (isToFront || isMoveToTop)
            }

        return if (freeformToBackChanges.isNotEmpty() && homeToFrontChange) {
            freeformToBackChanges
        } else {
            null
        }
    }

    /**
     * Intercepts external Desktop-to-Home transitions, managing secure reference counting, final
     * transaction mutations, and leftover dispatch validation internally.
     */
    fun handleTransition(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        leftoverDispatcher: (Transitions.TransitionFinishCallback) -> Boolean,
    ): Boolean {
        val fadingChanges = getFadingChanges(info)
        if (fadingChanges.isNullOrEmpty()) {
            return false
        }
        val totalChanges = info.changes.size
        // Note: Launcher's Home screen bring-to-front layer remains in the transition bundle and
        // must be dispatched concurrently to the leftover handler so Launcher can animate the Home
        // wallpaper reveal in parallel.
        info.changes.removeAll(fadingChanges)

        // This is a workaround to an issue where launching Overview fails after tasks are minimized
        // when home behind desktop is enabled. See b/529376109 for more details.
        // TODO(b/549859591): Remove this workaround.
        if (Flags.notifyRecentsMinimize() && recentTasksController.isPresent) {
            for (change in fadingChanges) {
                recentTasksController.get().notifyTaskMinimized(change.taskInfo)
            }
        }

        val hasRemainingChanges = info.changes.isNotEmpty()
        val subAnimationCount = AtomicInteger(if (hasRemainingChanges) 2 else 1)
        val finishCb = Transitions.TransitionFinishCallback { _ ->
            if (subAnimationCount.decrementAndGet() == 0) {
                mainExecutor.execute { finishCallback.onTransitionFinished(null) }
            }
        }

        startAnimation(
            fadingChanges,
            totalChanges,
            startTransaction,
            finishTransaction,
            onAnimationFinished = { finishCb.onTransitionFinished(null) },
        )

        if (hasRemainingChanges) {
            val dispatched = leftoverDispatcher(finishCb)
            if (!dispatched) {
                finishCb.onTransitionFinished(null)
            }
        }
        return true
    }

    private fun startAnimation(
        fadingChanges: List<TransitionInfo.Change>,
        totalChanges: Int,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        onAnimationFinished: () -> Unit,
    ) {
        val animators = mutableListOf<Animator>()
        val tx = transactionSupplier.get()
        val displayId =
            fadingChanges.firstOrNull()?.endDisplayId?.takeIf { it != Display.INVALID_DISPLAY }
                ?: Display.DEFAULT_DISPLAY
        val duration = desktopModeAnimationConfig.getMinimizeWindowDuration(displayId)
        val offsetDp =
            desktopModeAnimationConfig.getMinimizeWindowTaskbarOffsetDp(displayId).toFloat()

        // In Transitions.setupAnimHierarchy / TransitionUtil.calculateAnimLayer, the maximum layer
        // assigned to an opening change (e.g. Home) is zSplitLine + totalChanges. By setting
        // baseLayer = zSplitLine + totalChanges and adding (fadingChanges.size - index), we ensure
        // minimizing desktop tasks render strictly above Home while preserving their relative
        // top-to-bottom stacking order.
        val zSplitLine = totalChanges + 1
        val baseLayer = zSplitLine + totalChanges
        fadingChanges.forEachIndexed { index, change ->
            val leash = change.leash
            val layer = baseLayer + (fadingChanges.size - index)
            startTransaction.show(leash).setAlpha(leash, 1.0f).setLayer(leash, layer)
            finishTransaction.setAlpha(leash, 0.0f)

            val displayContext = displayController.getDisplayContext(change.endDisplayId) ?: context
            val metrics = displayContext.resources.displayMetrics
            val offsetPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, offsetDp, metrics)
            val displayLayout = displayController.getDisplayLayout(change.endDisplayId)
            val targetPosition =
                if (displayLayout != null) {
                    PointF(displayLayout.width() / 2f, displayLayout.height() - offsetPx)
                } else {
                    PointF(metrics.widthPixels / 2f, metrics.heightPixels - offsetPx)
                }

            val minimizeAnim =
                MinimizeAnimator.create(
                    context = context,
                    change = change,
                    transaction = tx,
                    onAnimFinish = {},
                    interactionJankMonitor = interactionJankMonitor,
                    animationHandler = animHandler,
                    targetPosition = targetPosition,
                    durationOverrideMs = duration,
                )
            animators.add(minimizeAnim)
        }

        val animatorSet = AnimatorSet()
        animatorSet.playTogether(animators)
        animatorSet.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    tx.close()
                    mainExecutor.execute { onAnimationFinished() }
                }
            }
        )

        animExecutor.execute { animatorSet.start() }
    }
}
