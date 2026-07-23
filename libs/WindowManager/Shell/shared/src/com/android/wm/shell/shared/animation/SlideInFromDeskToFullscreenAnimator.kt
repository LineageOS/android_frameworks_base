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

package com.android.wm.shell.shared.animation

import android.graphics.Rect
import android.view.Choreographer
import android.view.SurfaceControl
import android.window.TransitionInfo
import androidx.dynamicanimation.animation.FloatPropertyCompat
import com.android.internal.jank.InteractionJankMonitor
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.DeskAlphaProperty
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.DeskOpacityChange
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.FADE_IN_SPRING_CONFIG
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.FADE_IN_START_FRACTION
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.FADE_OUT_SPRING_CONFIG
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.FADE_OUT_START_FRACTION
import com.android.wm.shell.shared.animation.DeskSwitchAnimationConfig.LATERAL_MOVEMENT_SPRING_CONFIG

/**
 * Animates the transition when a fullscreen task replaces a desk.
 *
 * The incoming fullscreen task slides in from the left side while the outgoing desk slides out to
 * the right side.
 */
object SlideInFromDeskToFullscreenAnimator {

    /**
     * Stores [TransitionInfo.Change]s that the animator will animate.
     *
     * [TransitionInfo.Change]s include a fullscreen [android.app.TaskInfo], desk and its children
     * that will be animated simultaneously with the desk. The animator allows to skip the desk
     * change in cases when the desk is empty.
     */
    data class DeskToFullscreenBoundsChange(
        val fullscreenChange: TransitionInfo.Change,
        val deskChange: TransitionInfo.Change?,
        val deskTasks: List<TransitionInfo.Change> = emptyList(),
    )

    /**
     * An animation configuration that describe start and end animation states.
     *
     * The config contains [DeskToFullscreenBoundsChange]s animation targets and their start, end,
     * and animating [Rect] bounds.
     */
    data class SlideInConfig(
        val changes: DeskToFullscreenBoundsChange,
        val fullscreenStartBounds: Rect,
        val fullscreenEndBounds: Rect,
        val deskStartBounds: Rect,
        val deskEndBounds: Rect,
    ) {
        val animatingFullscreenBounds = Rect(fullscreenStartBounds)
        val animatingDeskBounds = Rect(deskStartBounds)
    }

    private val FULLSCREEN_X =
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

    private val DESK_X =
        object : FloatPropertyCompat<SlideInConfig>("DeskX") {
            override fun setValue(config: SlideInConfig, value: Float) {
                config.animatingDeskBounds.offsetTo(value.toInt(), config.animatingDeskBounds.top)
            }

            override fun getValue(config: SlideInConfig?): Float =
                config?.animatingDeskBounds?.left?.toFloat() ?: -Float.MAX_VALUE
        }

    /**
     * Creates an animator with provided [SlideInFromDeskToFullscreenAnimator.SlideInConfig].
     *
     * @param transactionSupplier creates a [SurfaceControl.Transaction]s to update the surface on
     *   each animation frame.
     * @param onAnimationEnd is called when the animation is finished.
     * @param logger logs animation events.
     */
    fun createAnimator(
        config: SlideInConfig,
        transactionSupplier: () -> SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        logger: (String) -> Unit,
    ): PhysicsAnimator<SlideInConfig> {
        val tx = transactionSupplier()
        var isFadeOutStarted = false
        var isFadeInStarted = false
        // Count the root animator immediately.
        var runningAnimationCount = 1

        val onAnimationEndWrapper = {
            runningAnimationCount--
            if (runningAnimationCount <= 0) {
                logger("All animations finished.")
                onAnimationEnd()
            }
        }

        return PhysicsAnimator.getInstance(config)
            .spring(
                FULLSCREEN_X,
                config.fullscreenEndBounds.left.toFloat(),
                LATERAL_MOVEMENT_SPRING_CONFIG,
            )
            .apply {
                if (config.changes.deskChange != null) {
                    spring(
                        DESK_X,
                        config.deskEndBounds.left.toFloat(),
                        LATERAL_MOVEMENT_SPRING_CONFIG,
                    )
                }
            }
            .addUpdateListener { _, _ ->
                applyPositionChange(tx, config)
                val animFraction =
                    getAnimationFraction(
                        startBounds = config.fullscreenStartBounds,
                        endBounds = config.fullscreenEndBounds,
                        animBounds = config.animatingFullscreenBounds,
                    )

                if (
                    config.changes.deskTasks.isNotEmpty() &&
                        animFraction >= FADE_OUT_START_FRACTION &&
                        !isFadeOutStarted
                ) {
                    isFadeOutStarted = true
                    val fadeOutTx = transactionSupplier()
                    runningAnimationCount++
                    startFadeOutAnimation(config.changes, fadeOutTx, onAnimationEndWrapper, logger)
                }

                if (animFraction >= FADE_IN_START_FRACTION && !isFadeInStarted) {
                    isFadeInStarted = true
                    val fadeInTx = transactionSupplier()
                    runningAnimationCount++
                    startFadeInAnimation(config.changes, fadeInTx, onAnimationEndWrapper, logger)
                }
            }
            .withEndActions({
                logger("Main animation finished")
                onAnimationEndWrapper()
            })
    }

    private fun getAnimationFraction(startBounds: Rect, endBounds: Rect, animBounds: Rect): Float {
        val totalDistance = (endBounds.left - startBounds.left).toFloat()
        if (totalDistance == 0f) return 0f
        val distanceTravelled = (animBounds.left - startBounds.left).toFloat()
        return (distanceTravelled / totalDistance).let { kotlin.math.abs(it) }
    }

    private fun applyPositionChange(tx: SurfaceControl.Transaction, config: SlideInConfig) =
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

    private fun startFadeOutAnimation(
        change: DeskToFullscreenBoundsChange,
        fadeOutTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        logDebug: (String) -> Unit,
    ) =
        PhysicsAnimator.getInstance(
                DeskOpacityChange(leashes = change.deskTasks.map { it.leash }, alpha = 1f)
            )
            .spring(
                property = DeskAlphaProperty(fadeOutTx),
                toPosition = 0f,
                config = FADE_OUT_SPRING_CONFIG,
            )
            .withEndActions({
                logDebug("fade out animation finished")
                onAnimationEnd()
            })
            .apply {
                logDebug("fade out animation starting")
                start()
            }

    private fun startFadeInAnimation(
        change: DeskToFullscreenBoundsChange,
        fadeInTx: SurfaceControl.Transaction,
        onAnimationEnd: () -> Unit,
        logDebug: (String) -> Unit,
    ) =
        PhysicsAnimator.getInstance(
                DeskOpacityChange(leashes = listOf(change.fullscreenChange.leash), alpha = 0f)
            )
            .spring(
                property = DeskAlphaProperty(fadeInTx),
                toPosition = 1f,
                config = FADE_IN_SPRING_CONFIG,
            )
            .withEndActions({
                logDebug("fade in animation finished")
                onAnimationEnd()
            })
            .apply {
                logDebug("fade in animation starting")
                start()
            }
}

/**
 * Ends the relevant instrumentation marker at the end of the animation, if [interactionJankMonitor]
 * is non-null.
 */
fun PhysicsAnimator<SlideInFromDeskToFullscreenAnimator.SlideInConfig>.start(
    interactionJankMonitor: InteractionJankMonitor? = null,
    cuj: Int = com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE,
) {
    if (interactionJankMonitor != null) {
        addEndListener { _, _, _, canceled, _, _, allRelevantPropertyAnimsEnded ->
            if (allRelevantPropertyAnimsEnded) {
                if (canceled) {
                    interactionJankMonitor.cancel(cuj)
                } else {
                    interactionJankMonitor.end(cuj)
                }
            }
        }
    }
    start()
}
