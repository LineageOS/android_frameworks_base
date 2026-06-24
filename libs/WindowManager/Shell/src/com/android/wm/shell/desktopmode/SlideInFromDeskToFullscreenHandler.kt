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

import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.TransitionRequestInfo
import android.window.WindowContainerTransaction
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.dagger.DynamicOverride
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.animation.SlideInFromDeskToFullscreenAnimator
import com.android.wm.shell.shared.animation.SlideInFromDeskToFullscreenAnimator.DeskToFullscreenBoundsChange
import com.android.wm.shell.shared.animation.SlideInFromDeskToFullscreenAnimator.SlideInConfig
import com.android.wm.shell.shared.animation.start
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
    private val interactionJankMonitor: InteractionJankMonitor,
    @param:ShellAnimationThread private val animHandler: Handler,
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
        val changes =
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
            changes.fullscreenChange.taskInfo?.displayId
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: startAnimation aborted: displayId is null",
                        TAG,
                    )
                    return false
                }

        val displayContext =
            displayController.getDisplayContext(displayId)
                ?: run {
                    ProtoLog.w(
                        WM_SHELL_DESKTOP_MODE,
                        "%s: startAnimation aborted: displayContext is null for displayId=%d",
                        TAG,
                        displayId,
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
            SlideInConfig(
                changes = changes,
                fullscreenStartBounds = fullscreenStartBounds,
                fullscreenEndBounds = fullscreenEndBounds,
                deskStartBounds = deskStartBounds,
                deskEndBounds = deskEndBounds,
            )

        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "%s: startAnimation: staring an animation with a config=%s",
            TAG,
            slideInConfig,
        )

        interactionJankMonitor.begin(
            changes.fullscreenChange.leash,
            displayContext,
            animHandler,
            CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE,
        )
        setupStartTransaction(startTransaction, slideInConfig)
        setupFinishTransaction(finishTransaction, slideInConfig, fullscreenEndBounds, deskEndBounds)

        val onAnimationEnd = {
            mainExecutor.execute {
                ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: All animations finished", TAG)
                finishCallback.onTransitionFinished(/* wct= */ null)
            }
        }

        val logDebug: (String) -> Unit = { msg ->
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: %s", TAG, msg)
        }

        val animator =
            SlideInFromDeskToFullscreenAnimator.createAnimator(
                config = slideInConfig,
                transactionSupplier = transactionSupplier::get,
                onAnimationEnd = onAnimationEnd,
                logger = logDebug,
            )

        animExecutor.execute { animator.start(interactionJankMonitor) }

        return true
    }

    private fun setupStartTransaction(
        startTransaction: SurfaceControl.Transaction,
        config: SlideInConfig,
    ) {
        startTransaction.apply {
            setPosition(
                config.changes.fullscreenChange.leash,
                config.fullscreenStartBounds.left.toFloat(),
                0f,
            )
            setAlpha(config.changes.fullscreenChange.leash, 0f)
            config.changes.deskChange?.let { deskChange ->
                setPosition(deskChange.leash, config.deskStartBounds.left.toFloat(), 0f)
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

    private fun extractTransitionChanges(info: TransitionInfo): DeskToFullscreenBoundsChange? {
        val fullscreenChange =
            info.changes.firstOrNull { change ->
                val taskInfo = change.taskInfo ?: return@firstOrNull false
                taskInfo.windowingMode == WINDOWING_MODE_FULLSCREEN &&
                    taskInfo.activityType == ACTIVITY_TYPE_STANDARD &&
                    TransitionUtil.isOpeningType(change.mode) &&
                    !DesktopWallpaperActivity.isWallpaperTask(taskInfo)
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

    private companion object {
        const val TAG = "SlideInFromDeskToFullscreenHandler"
    }
}
