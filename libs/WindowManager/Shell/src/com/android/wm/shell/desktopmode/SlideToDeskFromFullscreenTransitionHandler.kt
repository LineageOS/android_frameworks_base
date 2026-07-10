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

import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.Context
import android.graphics.Rect
import android.os.IBinder
import android.view.Choreographer
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.dynamicanimation.animation.FloatPropertyCompat
import com.android.internal.protolog.ProtoLog
import com.android.window.flags.Flags
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.R as SharedR
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.FADE_OUT_START_FRACTION
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.shared.annotations.ShellAnimationThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.transition.Transitions

/**
 * A transition handler to animate a transition from a Fullscreen Task to a Desk. The Desk slides in
 * from the right side while the fullscreen task slides out to the left side.
 */
class SlideToDeskFromFullscreenTransitionHandler(
    private val displayController: DisplayController,
    private val transactionProvider: TransactionSupplier,
    @param:ShellAnimationThread private val animExecutor: ShellExecutor,
    @param:ShellMainThread private val mainExecutor: ShellExecutor,
    context: Context,
) : Transitions.TransitionHandler {

    val cornerRadius: Float =
        context.resources
            .getDimensionPixelSize(SharedR.dimen.desktop_windowing_freeform_rounded_corner_radius)
            .toFloat()

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: startAnimation: info=%s", TAG, info)
        val change =
            extractTransitionChanges(info)
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: startAnimation aborted: transition changes are null",
                        TAG,
                    )
                    return false
                }

        val displayId =
            change.fullscreenChange?.taskInfo?.displayId
                ?: change.deskChange?.taskInfo?.displayId
                ?: change.homeChange?.taskInfo?.displayId
                ?: change.wallpaperChange?.taskInfo?.displayId
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: startAnimation aborted: displayId is null",
                        TAG,
                    )
                    return false
                }

        val displayLayout =
            displayController.getDisplayLayout(displayId)
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: startAnimation aborted: displayLayout is null for displayId=%d",
                        TAG,
                        displayId,
                    )
                    return false
                }

        val displayBounds = Rect(0, 0, displayLayout.width(), displayLayout.height())
        val width = displayBounds.width()

        // Fullscreen task slides out to the left.
        val fullscreenStartBounds = Rect(displayBounds)
        val fullscreenEndBounds = Rect(displayBounds).apply { offset(-width, 0) }

        // Desk slides in from the right.
        val deskStartBounds = Rect(displayBounds).apply { offset(width, 0) }
        val deskEndBounds = Rect(displayBounds)
        // Apply the same offset applied to start bounds so the animating bounds are same as start
        // bounds.
        change.animatingDeskBounds.offset(width, 0)

        setupStartTransaction(startTransaction, change, fullscreenStartBounds, deskStartBounds)
        setupFinishTransaction(finishTransaction, change, fullscreenEndBounds)

        var runningAnimationCount = 0
        val onAnimationEnd = {
            mainExecutor.execute {
                runningAnimationCount--
                if (runningAnimationCount <= 0) {
                    ProtoLog.d(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: All animations finished, finishing transition",
                        TAG,
                    )

                    finishCallback.onTransitionFinished(null)
                }
            }
        }

        startPhysicsAnimation(
            change = change,
            fullscreenStartBounds = fullscreenStartBounds,
            fullscreenEndBounds = fullscreenEndBounds,
            deskStartBounds = deskStartBounds,
            deskEndBounds = deskEndBounds,
            onAnimationEnd = onAnimationEnd,
            incrementAnimCount = { runningAnimationCount++ },
        )

        return true
    }

    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    private fun getAnimationFraction(startBounds: Rect, endBounds: Rect, animBounds: Rect): Float {
        val totalDistance = (endBounds.left - startBounds.left).toFloat()
        if (totalDistance == 0f) return 0f
        val distanceTravelled = (animBounds.left - startBounds.left).toFloat()
        return (distanceTravelled / totalDistance).let { kotlin.math.abs(it) }
    }

    private fun setupStartTransaction(
        startTransaction: SurfaceControl.Transaction,
        change: FullscreenToDeskBoundsChange,
        fullscreenStartBounds: Rect,
        deskStartBounds: Rect,
    ) =
        startTransaction.apply {
            change.fullscreenChange?.let { fc ->
                setPosition(
                    fc.leash,
                    fullscreenStartBounds.left.toFloat(),
                    fullscreenStartBounds.top.toFloat(),
                )
            }
            change.deskChange?.let {
                setPosition(it.leash, deskStartBounds.left.toFloat(), deskStartBounds.top.toFloat())
            }
            change.deskTasks.forEach { c ->
                setPosition(c.leash, c.endRelOffset.x.toFloat(), c.endRelOffset.y.toFloat())
                setCornerRadius(c.leash, cornerRadius)
                setAlpha(c.leash, 0f)
            }

            if (Flags.enableSlideToDeskWallpaperFix()) {
                change.wallpaperChange?.let {
                    show(it.leash)
                    setAlpha(it.leash, 1f)
                    setPosition(it.leash, 0f, 0f)
                }
                change.homeChange?.let {
                    show(it.leash)
                    setAlpha(it.leash, 1f)
                    setPosition(it.leash, 0f, 0f)
                }
            }
            apply()
        }

    private fun setupFinishTransaction(
        finishTransaction: SurfaceControl.Transaction,
        change: FullscreenToDeskBoundsChange,
        fullscreenEndBounds: Rect,
    ) =
        finishTransaction.apply {
            change.fullscreenChange?.let { fc ->
                setPosition(
                    fc.leash,
                    fullscreenEndBounds.left.toFloat(),
                    fullscreenEndBounds.top.toFloat(),
                )
            }
            change.deskTasks.forEach { c -> setAlpha(c.leash, 1f) }
        }

    private fun startPhysicsAnimation(
        change: FullscreenToDeskBoundsChange,
        fullscreenStartBounds: Rect,
        fullscreenEndBounds: Rect,
        deskStartBounds: Rect,
        deskEndBounds: Rect,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        val tx = transactionProvider.get()
        var isFadeOutStarted = false
        var isFadeInStarted = false

        incrementAnimCount()
        val animator =
            PhysicsAnimator.getInstance(change)
                .apply {
                    if (change.fullscreenChange != null) {
                        spring(
                            FULLSCREEN_X,
                            fullscreenEndBounds.left.toFloat(),
                            DeskSwitchAnimationConfig.LATERAL_MOVEMENT_SPRING_CONFIG,
                        )
                    }
                }
                .spring(
                    DESK_X,
                    deskEndBounds.left.toFloat(),
                    DeskSwitchAnimationConfig.LATERAL_MOVEMENT_SPRING_CONFIG,
                )
                .addUpdateListener { _, _ ->
                    applyPositionChange(tx, change)
                    val animFraction =
                        if (change.animatingFullscreenBounds != null) {
                            getAnimationFraction(
                                startBounds = fullscreenStartBounds,
                                endBounds = fullscreenEndBounds,
                                animBounds = change.animatingFullscreenBounds,
                            )
                        } else {
                            getAnimationFraction(
                                startBounds = deskStartBounds,
                                endBounds = deskEndBounds,
                                animBounds = change.animatingDeskBounds,
                            )
                        }

                    if (
                        change.fullscreenChange != null &&
                            animFraction >= FADE_OUT_START_FRACTION &&
                            !isFadeOutStarted
                    ) {
                        isFadeOutStarted = true
                        val fadeOutTx = transactionProvider.get()
                        startFadeOutAnimation(change, fadeOutTx, onAnimationEnd, incrementAnimCount)
                    }

                    if (
                        animFraction >= DeskSwitchAnimationConfig.FADE_IN_START_FRACTION &&
                            !isFadeInStarted
                    ) {
                        isFadeInStarted = true
                        val fadeInTx = transactionProvider.get()
                        startFadeInAnimation(change, fadeInTx, onAnimationEnd, incrementAnimCount)
                    }
                }
                .withEndActions({
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Animation finished", TAG)
                    onAnimationEnd()
                })
        animExecutor.execute { animator.start() }
    }

    private fun applyPositionChange(
        tx: SurfaceControl.Transaction,
        change: FullscreenToDeskBoundsChange,
    ) {
        tx.apply {
            change.fullscreenChange?.let { fc ->
                change.animatingFullscreenBounds?.let { afb ->
                    setPosition(fc.leash, afb.left.toFloat(), afb.top.toFloat())
                }
            }
            change.deskChange?.leash?.let { leash ->
                setPosition(
                    leash,
                    change.animatingDeskBounds.left.toFloat(),
                    change.animatingDeskBounds.top.toFloat(),
                )
            }
            setFrameTimeline(Choreographer.getInstance().vsyncId)
            apply()
        }
    }

    private fun startFadeInAnimation(
        change: FullscreenToDeskBoundsChange,
        fadeInTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        PhysicsAnimator.getInstance(
                DeskSwitchAnimationConfig.DeskOpacityChange(
                    leashes = change.deskTasks.map { it.leash },
                    alpha = 0f,
                )
            )
            .spring(
                property = DeskSwitchAnimationConfig.DeskAlphaProperty(fadeInTx),
                toPosition = 1f,
                config = DeskSwitchAnimationConfig.FADE_IN_SPRING_CONFIG,
            )
            .withEndActions({
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade in animation finished", TAG)
                onAnimationEnd()
            })
            .apply {
                incrementAnimCount()
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade in animation starting", TAG)
                // Set the desk alpha to 1 so its children can be shown. A better way to do this
                // would be to add a startAction for the animator that would set this before
                // animating the other properties. Otherwise, there is a risk that fade-in animation
                // doesn't happen for few frames after we show the desk.
                fadeInTx.apply {
                    change.deskChange?.leash?.let { leash -> setAlpha(leash, 1f) }
                    apply()
                }
                start()
            }
    }

    private fun startFadeOutAnimation(
        change: FullscreenToDeskBoundsChange,
        fadeOutTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        val fullscreenLeash = change.fullscreenChange?.leash ?: return
        PhysicsAnimator.getInstance(
                DeskSwitchAnimationConfig.DeskOpacityChange(
                    leashes = listOf(fullscreenLeash),
                    alpha = 1f,
                )
            )
            .spring(
                property = DeskSwitchAnimationConfig.DeskAlphaProperty(fadeOutTx),
                toPosition = 0f,
                config = DeskSwitchAnimationConfig.FADE_OUT_SPRING_CONFIG,
            )
            .withEndActions({
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade out animation finished", TAG)
                onAnimationEnd()
            })
            .apply {
                incrementAnimCount()
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade out animation starting", TAG)
                start()
            }
    }

    private fun extractTransitionChanges(info: TransitionInfo): FullscreenToDeskBoundsChange? {
        val fullscreenChange =
            info.changes.firstOrNull {
                it.taskInfo?.windowingMode == WINDOWING_MODE_FULLSCREEN &&
                    TransitionUtil.isClosingType(it.mode)
            }
        if (fullscreenChange == null) {
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: No fullscreen task found in transition", TAG)
        }

        val parentIds = info.changes.mapNotNull { it.taskInfo?.parentTaskId }.toSet()
        val deskChange = info.changes.find { c -> c.taskInfo?.taskId in parentIds }
        val deskId = deskChange?.taskInfo?.taskId ?: -1
        val deskTasks = info.changes.filter { c -> c.taskInfo?.parentTaskId == deskId }
        val homeChange = info.changes.find { TransitionUtil.isHomeOrRecentsTask(it.taskInfo) }
        val wallpaperChange = info.changes.find { TransitionUtil.isWallpaper(it) }

        if (deskChange == null && deskTasks.isEmpty() && homeChange == null) {
            ProtoLog.w(WM_SHELL_DESKTOP_MODE, "%s: No relevant changes found for SlideToDesk", TAG)
            return null
        }

        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "%s: Fullscreen task: %s",
            TAG,
            fullscreenChange?.taskInfo,
        )
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Desk container: %d", TAG, deskId)
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "%s: Desk tasks: %s",
            TAG,
            deskTasks.map { it.taskInfo?.taskId }.toString(),
        )
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "%s: Home task: %d",
            TAG,
            homeChange?.taskInfo?.taskId ?: INVALID_TASK_ID,
        )
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Wallpaper found = %b", TAG, wallpaperChange != null)

        return FullscreenToDeskBoundsChange(
            fullscreenChange = fullscreenChange,
            deskChange = deskChange,
            deskTasks = deskTasks,
            homeChange = homeChange,
            wallpaperChange = wallpaperChange,
        )
    }

    class FullscreenToDeskBoundsChange(
        val fullscreenChange: TransitionInfo.Change?,
        val deskChange: TransitionInfo.Change?,
        val deskTasks: List<TransitionInfo.Change>,
        val homeChange: TransitionInfo.Change?,
        val wallpaperChange: TransitionInfo.Change?,
    ) {
        val animatingFullscreenBounds = fullscreenChange?.startAbsBounds?.let { Rect(it) }
        val animatingDeskBounds = Rect(deskChange?.startAbsBounds ?: Rect())
    }

    private companion object {
        private const val TAG = "SlideToDeskFromFullscreenTransitionHandler"

        val FULLSCREEN_X =
            object : FloatPropertyCompat<FullscreenToDeskBoundsChange>("FullscreenX") {
                override fun setValue(change: FullscreenToDeskBoundsChange, value: Float) {
                    change.animatingFullscreenBounds?.let { bounds ->
                        bounds.offsetTo(value.toInt(), bounds.top)
                    }
                }

                override fun getValue(change: FullscreenToDeskBoundsChange?): Float =
                    change?.animatingFullscreenBounds?.left?.toFloat() ?: -Float.MAX_VALUE
            }

        val DESK_X =
            object : FloatPropertyCompat<FullscreenToDeskBoundsChange>("DeskX") {
                override fun setValue(change: FullscreenToDeskBoundsChange, value: Float) {
                    change.animatingDeskBounds.offsetTo(
                        value.toInt(),
                        change.animatingDeskBounds.top,
                    )
                }

                override fun getValue(change: FullscreenToDeskBoundsChange?): Float =
                    change?.animatingDeskBounds?.left?.toFloat() ?: -Float.MAX_VALUE
            }
    }
}
