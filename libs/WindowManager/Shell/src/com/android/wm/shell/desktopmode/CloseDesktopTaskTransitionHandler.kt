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

package com.android.wm.shell.desktopmode

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.content.Context
import android.os.Handler
import android.os.IBinder
import android.view.SurfaceControl.Transaction
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.core.animation.addListener
import com.android.app.animation.Interpolators
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_CLOSE_TASK
import com.android.internal.jank.InteractionJankMonitor
import com.android.window.flags.Flags
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.animation.WindowAnimator
import com.android.wm.shell.shared.animation.WindowAnimator.BoundsAnimationParams.AnimationTiming
import com.android.wm.shell.shared.annotations.ShellAnimationThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel
import dagger.Lazy
import java.util.Optional
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** The [Transitions.TransitionHandler] that handles transitions for closing desktop mode tasks. */
@WMSingleton
class CloseDesktopTaskTransitionHandler
@Inject
constructor(
    private val context: Context,
    @param:ShellMainThread private val mainExecutor: ShellExecutor,
    @param:ShellAnimationThread private val animExecutor: ShellExecutor,
    private val transactionSupplier: TransactionSupplier,
    @param:ShellAnimationThread private val animHandler: Handler,
    private val displayController: DisplayController,
    @param:DynamicOverride private val desksOrganizer: DesksOrganizer,
    private val desktopModeWindowDecorViewModelLazy:
        Lazy<Optional<DesktopModeWindowDecorViewModel>>,
    private val interactionJankMonitor: InteractionJankMonitor =
        InteractionJankMonitor.getInstance(),
) : Transitions.TransitionHandler {

    private val runningAnimations = mutableMapOf<IBinder, List<Animator>>()

    /** Returns null, as it only handles transitions started from Shell. */
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: Transaction,
        finishTransaction: Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ) =
        startAnimation(
            transition,
            info,
            startTransaction,
            finishTransaction,
            finishCallback,
            isHideAndRemove = false,
        )

    /**
     * Starts an animation for closing a task transition with additional information about whether
     * this transition is a hide-and-remove (vs regular close).
     */
    fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: Transaction,
        finishTransaction: Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
        isHideAndRemove: Boolean,
    ): Boolean {
        if (info.type != WindowManager.TRANSIT_CLOSE) {
            return false
        }
        val animations = mutableListOf<Animator>()
        val onAnimFinish: (Animator) -> Unit = { animator ->
            mainExecutor.execute {
                // Animation completed
                animations.remove(animator)
                if (animations.isEmpty()) {
                    // All animations completed, finish the transition
                    runningAnimations.remove(transition)
                    // End Jank monitoring before finishCallback.onTransitionFinished() so that the
                    // CUJ end timestamp is recorded before transition cleanup dismantles and
                    // destroys the window decoration view used for anchoring.
                    // Only end if no other close transitions are still running.
                    if (runningAnimations.isEmpty()) {
                        interactionJankMonitor.end(CUJ_DESKTOP_MODE_CLOSE_TASK)
                    }
                    finishCallback.onTransitionFinished(/* wct= */ null)
                }
            }
        }
        val closingChanges = getCloseChanges(isHideAndRemove, info.changes)
        animations += closingChanges.mapNotNull {
            createCloseAnimationIfNeeded(it, finishTransaction, onAnimFinish)
        }
        if (animations.isEmpty()) return false
        closingChanges.forEach { change ->
            // BLAST requires non-empty startTransaction (b/513068420)
            startTransaction
                .setPosition(
                    change.leash,
                    change.endRelOffset.x.toFloat(),
                    change.endRelOffset.y.toFloat(),
                )
                .setWindowCrop(
                    change.leash,
                    change.endAbsBounds.width(),
                    change.endAbsBounds.height(),
                )
                .show(change.leash)
        }
        startTransaction.apply()
        runningAnimations[transition] = animations
        closingChanges.lastOrNull()?.let { lastChange -> startJankMonitoring(lastChange) }
        animExecutor.execute { animations.forEach(Animator::start) }
        return true
    }

    /**
     * Starts tracking [CUJ_DESKTOP_MODE_CLOSE_TASK] for the closing task transition.
     *
     * Anchors the CUJ to the window decoration's root [View] (via
     * [DesktopModeWindowDecorViewModel.createJankConfigBuilder]) so that [InteractionJankMonitor]
     * attaches to SystemUI's [ViewRootImpl]. This ensures continuous HWUI/VSYNC frame presentation
     * callbacks are received even after the closing task leash is hidden and destroyed at the end
     * of the transition (b/548031516).
     */
    private fun startJankMonitoring(lastChange: TransitionInfo.Change) {
        val taskId = lastChange.taskInfo?.taskId ?: return
        val jankConfigBuilder =
            desktopModeWindowDecorViewModelLazy
                .get()
                .orElse(null)
                ?.createJankConfigBuilder(
                    taskId,
                    CUJ_DESKTOP_MODE_CLOSE_TASK,
                    CLOSE_TASK_CUJ_TIMEOUT_MS,
                    animHandler,
                ) ?: return
        interactionJankMonitor.begin(jankConfigBuilder)
    }

    fun getCloseChanges(isHideAndRemove: Boolean, changes: List<TransitionInfo.Change>) =
        changes.filter {
            isCloseChange(isHideAndRemove, it) &&
                it.taskInfo?.windowingMode == WINDOWING_MODE_FREEFORM
        }

    private fun isCloseChange(isHideAndRemove: Boolean, change: TransitionInfo.Change): Boolean {
        if (change.mode == WindowManager.TRANSIT_CLOSE) {
            return true
        }
        return Flags.desktopHideAndRemove() &&
            isHideAndRemove &&
            change.mode == WindowManager.TRANSIT_TO_BACK
    }

    private fun createCloseAnimationIfNeeded(
        change: TransitionInfo.Change,
        finishTransaction: Transaction,
        onAnimFinish: (Animator) -> Unit,
    ): Animator? {
        finishTransaction.hide(change.leash)
        if (desksOrganizer.isDeskChange(change)) {
            // There is no need to create an animation for desk deactivation when a task is closing.
            // Just hide them at the end of everything.
            return null
        }
        return AnimatorSet().apply {
            if (Flags.newAppWindowAnimationsFullOpacity()) {
                play(createBoundsCloseAnimation(change, fullOpacityBoundsAnimDef))
            } else {
                playTogether(
                    createBoundsCloseAnimation(change, defaultBoundsAnimDef),
                    createAlphaCloseAnimation(change),
                )
            }
            addListener(onEnd = onAnimFinish)
        }
    }

    private fun getDisplayContext(change: TransitionInfo.Change): Context =
        change.taskInfo?.let { displayController.getDisplayContext(it.displayId) } ?: context

    private fun createBoundsCloseAnimation(
        change: TransitionInfo.Change,
        boundsAnimDef: WindowAnimator.BoundsAnimationParams,
    ): Animator =
        WindowAnimator.createBoundsAnimator(
            getDisplayContext(change).resources.displayMetrics,
            boundsAnimDef = boundsAnimDef,
            change,
            transactionSupplier.get(),
        )

    private fun createAlphaCloseAnimation(change: TransitionInfo.Change): Animator =
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = CLOSE_ANIM_DURATION_ALPHA
            interpolator = Interpolators.LINEAR
            addUpdateListener { animation ->
                transactionSupplier
                    .get()
                    .setAlpha(change.leash, animation.animatedValue as Float)
                    .apply()
            }
        }

    private companion object {
        const val CLOSE_ANIM_DURATION_ALPHA = 100L
        private val CLOSE_TASK_CUJ_TIMEOUT_MS: Long = TimeUnit.SECONDS.toMillis(2L)

        private val defaultBoundsAnimDef =
            WindowAnimator.BoundsAnimationParams(
                durationMs = 200,
                targetOffsetYDp = 36f,
                targetScale = 0.95f,
                interpolator = Interpolators.STANDARD_ACCELERATE,
                windowPositionTiming = AnimationTiming.START,
            )

        private val fullOpacityBoundsAnimDef =
            WindowAnimator.BoundsAnimationParams(
                // TODO: b/487283132 - Migrate to ConfigProvider
                durationMs = 100,
                targetScale = 0.99f,
                interpolator = Interpolators.EMPHASIZED_ACCELERATE,
                windowPositionTiming = AnimationTiming.START,
            )
    }
}
