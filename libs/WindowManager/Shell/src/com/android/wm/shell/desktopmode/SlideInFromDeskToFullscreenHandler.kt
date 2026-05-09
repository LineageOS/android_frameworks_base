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

import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.Rect
import android.os.IBinder
import android.view.Choreographer
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import androidx.dynamicanimation.animation.FloatPropertyCompat
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.desktopmode.multidesks.animation.DeskSwitchAnimationUtils
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.PhysicsAnimator
import com.android.wm.shell.shared.annotations.ShellAnimationThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.transition.Transitions
import javax.inject.Inject

/**
 * Animates the transition from a Desk to Fullscreen Task. The Fullscreen task slides in from the
 * left side and the desk slides out form the right.
 */
class SlideInFromDeskToFullscreenHandler
@Inject
constructor(
    private val displayController: DisplayController,
    private val transactionSupplier: TransactionSupplier,
    @param:DynamicOverride private val desksOrganizer: DesksOrganizer,
    @param:ShellAnimationThread private val animExecutor: ShellExecutor,
    @param:ShellMainThread private val mainExecutor: ShellExecutor,
) : Transitions.TransitionHandler {

    // This handler only animates and doesn't handle anything itself.
    override fun handleRequest(
        transition: IBinder,
        request: TransitionRequestInfo,
    ): WindowContainerTransaction? = null

    override fun startAnimation(
        transition: IBinder,
        info: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
        finishTransaction: SurfaceControl.Transaction,
        finishCallback: Transitions.TransitionFinishCallback,
    ): Boolean {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: startAnimation called", TAG)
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
            change.fullscreenChange.taskInfo?.displayId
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

        // Entering Fullscreen Task: Slides IN from the LEFT
        val fullscreenStartBounds = Rect(displayBounds).apply { offset(-width, 0) }
        val fullscreenEndBounds = Rect(displayBounds)

        // Exiting Desk: Slides OUT to the RIGHT
        val deskStartBounds = Rect(displayBounds)
        val deskEndBounds = Rect(displayBounds).apply { offset(width, 0) }

        val slideInConfig =
            SlideInConfig(change, Rect(fullscreenStartBounds), Rect(deskStartBounds))

        setupStartTransaction(startTransaction, slideInConfig)
        setupFinishTransaction(finishTransaction, slideInConfig, fullscreenEndBounds, deskEndBounds)

        var runningAnimationCount = 0
        val onAnimationEnd = {
            mainExecutor.execute {
                runningAnimationCount--
                if (runningAnimationCount <= 0) {
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: All animations finished", TAG)
                    finishCallback.onTransitionFinished(null)
                }
            }
        }

        val incrementAnimCount: () -> Unit = { runningAnimationCount++ }

        startPhysicsAnimation(
            config = slideInConfig,
            fullscreenStartBounds = fullscreenStartBounds,
            fullscreenEndBounds = fullscreenEndBounds,
            deskEndBounds = deskEndBounds,
            onAnimationEnd = onAnimationEnd,
            incrementAnimCount = incrementAnimCount,
        )

        return true
    }

    private fun setupStartTransaction(
        startTransaction: SurfaceControl.Transaction,
        config: SlideInConfig,
    ) {
        startTransaction.apply {
            setPosition(
                config.changes.fullscreenChange.leash,
                config.animatingFullscreenBounds.left.toFloat(),
                0f,
            )
            setAlpha(config.changes.fullscreenChange.leash, 0f)
            config.changes.deskChange?.let { deskChange ->
                setPosition(deskChange.leash, config.animatingDeskBounds.left.toFloat(), 0f)
                setAlpha(deskChange.leash, 1f)
            }
            config.changes.deskTasks.forEach { c -> setAlpha(c.leash, 1f) }
            apply()
        }
    }

    private fun setupFinishTransaction(
        finishTransaction: SurfaceControl.Transaction,
        config: SlideInConfig,
        fullscreenEndBounds: Rect,
        deskEndBounds: Rect,
    ) {
        finishTransaction.apply {
            setPosition(
                config.changes.fullscreenChange.leash,
                fullscreenEndBounds.left.toFloat(),
                0f,
            )
            setAlpha(config.changes.fullscreenChange.leash, 1f)
            config.changes.deskChange?.let { deskChange ->
                setPosition(deskChange.leash, deskEndBounds.left.toFloat(), 0f)
                setAlpha(deskChange.leash, 1f)
            }
        }
    }

    private fun startPhysicsAnimation(
        config: SlideInConfig,
        fullscreenStartBounds: Rect,
        fullscreenEndBounds: Rect,
        deskEndBounds: Rect,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        val tx = transactionSupplier.get()
        var isFadeOutStarted = false
        var isFadeInStarted = false

        incrementAnimCount()
        val animator =
            PhysicsAnimator.getInstance(config)
                .spring(
                    FULLSCREEN_X,
                    fullscreenEndBounds.left.toFloat(),
                    DeskSwitchAnimationUtils.LATERAL_MOVEMENT_SPRING_CONFIG,
                )
                .apply {
                    if (config.changes.deskChange != null) {
                        spring(
                            DESK_X,
                            deskEndBounds.left.toFloat(),
                            DeskSwitchAnimationUtils.LATERAL_MOVEMENT_SPRING_CONFIG,
                        )
                    }
                }
                .addUpdateListener { _, _ ->
                    applyPositionChange(tx, config)
                    val animFraction =
                        getAnimationFraction(
                            startBounds = fullscreenStartBounds,
                            endBounds = fullscreenEndBounds,
                            animBounds = config.animatingFullscreenBounds,
                        )

                    if (
                        config.changes.deskTasks.isNotEmpty() &&
                            animFraction >= DeskSwitchAnimationUtils.FADE_OUT_START_FRACTION &&
                            !isFadeOutStarted
                    ) {
                        isFadeOutStarted = true
                        val fadeOutTx = transactionSupplier.get()
                        startFadeOutAnimation(
                            config.changes,
                            fadeOutTx,
                            onAnimationEnd,
                            incrementAnimCount,
                        )
                    }

                    if (
                        animFraction >= DeskSwitchAnimationUtils.FADE_IN_START_FRACTION &&
                            !isFadeInStarted
                    ) {
                        isFadeInStarted = true
                        val fadeInTx = transactionSupplier.get()
                        startFadeInAnimation(
                            config.changes,
                            fadeInTx,
                            onAnimationEnd,
                            incrementAnimCount,
                        )
                    }
                }
                .withEndActions({
                    ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Main animation finished", TAG)
                    onAnimationEnd()
                })

        animExecutor.execute { animator.start() }
    }

    private fun getAnimationFraction(startBounds: Rect, endBounds: Rect, animBounds: Rect): Float {
        val totalDistance = (endBounds.left - startBounds.left).toFloat()
        if (totalDistance == 0f) return 0f
        val distanceTravelled = (animBounds.left - startBounds.left).toFloat()
        return (distanceTravelled / totalDistance).let { kotlin.math.abs(it) }
    }

    private fun applyPositionChange(tx: SurfaceControl.Transaction, config: SlideInConfig) {
        tx.apply {
            setPosition(
                config.changes.fullscreenChange.leash,
                config.animatingFullscreenBounds.left.toFloat(),
                0f,
            )
            config.changes.deskChange?.let { deskChange ->
                setPosition(deskChange.leash, config.animatingDeskBounds.left.toFloat(), 0f)
            }
            setFrameTimeline(Choreographer.getInstance().vsyncId)
            apply()
        }
    }

    private fun startFadeOutAnimation(
        change: DeskToFullscreenBoundsChange,
        fadeOutTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        PhysicsAnimator.getInstance(
                DeskSwitchAnimationUtils.DeskOpacityChange(
                    leashes = change.deskTasks.map { it.leash },
                    alpha = 1f,
                )
            )
            .spring(
                property = DeskSwitchAnimationUtils.DeskAlphaProperty(fadeOutTx),
                toPosition = 0f,
                config = DeskSwitchAnimationUtils.FADE_OUT_SPRING_CONFIG,
            )
            .withEndActions({
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade out animation finished", TAG)
                onAnimationEnd()
            })
            .apply {
                mainExecutor.execute { incrementAnimCount() }
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade out animation starting", TAG)
                start()
            }
    }

    private fun startFadeInAnimation(
        change: DeskToFullscreenBoundsChange,
        fadeInTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        incrementAnimCount: () -> Unit,
    ) {
        PhysicsAnimator.getInstance(
                DeskSwitchAnimationUtils.DeskOpacityChange(
                    leashes = listOf(change.fullscreenChange.leash),
                    alpha = 0f,
                )
            )
            .spring(
                property = DeskSwitchAnimationUtils.DeskAlphaProperty(fadeInTx),
                toPosition = 1f,
                config = DeskSwitchAnimationUtils.FADE_IN_SPRING_CONFIG,
            )
            .withEndActions({
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade in animation finished", TAG)
                onAnimationEnd()
            })
            .apply {
                mainExecutor.execute { incrementAnimCount() }
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: fade in animation starting", TAG)
                start()
            }
    }

    private fun extractTransitionChanges(info: TransitionInfo): DeskToFullscreenBoundsChange? {
        val fullscreenChange =
            info.changes.firstOrNull {
                it.taskInfo?.windowingMode == WINDOWING_MODE_FULLSCREEN &&
                    TransitionUtil.isOpeningType(it.mode)
            } ?: return null

        val deskChange = info.changes.find { c -> desksOrganizer.isDeskChange(c) }
        val deskId = deskChange?.let { desksOrganizer.getDeskIdFromChange(it) } ?: -1
        val deskTasks =
            if (deskId != -1) info.changes.filter { c -> desksOrganizer.getDeskAtEnd(c) == deskId }
            else emptyList()

        return DeskToFullscreenBoundsChange(
            fullscreenChange = fullscreenChange,
            deskChange = deskChange,
            deskTasks = deskTasks,
        )
    }

    private class SlideInConfig(
        val changes: DeskToFullscreenBoundsChange,
        val animatingFullscreenBounds: Rect,
        val animatingDeskBounds: Rect,
    )

    private class DeskToFullscreenBoundsChange(
        val fullscreenChange: TransitionInfo.Change,
        val deskChange: TransitionInfo.Change?,
        val deskTasks: List<TransitionInfo.Change> = emptyList(),
    )

    private companion object {
        const val TAG = "SlideInFromDeskToFullscreenHandler"

        val FULLSCREEN_X =
            object : FloatPropertyCompat<SlideInConfig>("FullscreenX") {
                override fun setValue(config: SlideInConfig, value: Float) {
                    config.animatingFullscreenBounds.offsetTo(
                        value.toInt(),
                        config.animatingFullscreenBounds.top,
                    )
                }

                override fun getValue(config: SlideInConfig?): Float =
                    config?.animatingFullscreenBounds?.left?.toFloat() ?: -Float.MAX_VALUE
            }

        val DESK_X =
            object : FloatPropertyCompat<SlideInConfig>("DeskX") {
                override fun setValue(config: SlideInConfig, value: Float) {
                    config.animatingDeskBounds.offsetTo(
                        value.toInt(),
                        config.animatingDeskBounds.top,
                    )
                }

                override fun getValue(config: SlideInConfig?): Float =
                    config?.animatingDeskBounds?.left?.toFloat() ?: -Float.MAX_VALUE
            }
    }
}
