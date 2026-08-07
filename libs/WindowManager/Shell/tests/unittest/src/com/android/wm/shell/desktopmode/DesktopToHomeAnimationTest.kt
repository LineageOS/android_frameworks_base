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

import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.os.Binder
import android.os.Handler
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.recents.RecentTasksController
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class DesktopToHomeAnimationTest : ShellTestCase() {

    private lateinit var animation: DesktopToHomeAnimation
    private val displayController = mock<DisplayController>()
    private val interactionJankMonitor = mock<InteractionJankMonitor>()
    private val mainExecutor = TestShellExecutor()
    private val animExecutor = TestShellExecutor()
    private val animHandler = mock<Handler>()
    private val transactionSupplier = mock<TransactionSupplier>()
    private val desktopModeAnimationConfig = mock<DesktopModeAnimationConfig>()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val recentTasksController = mock<RecentTasksController>()
    private val startTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val finishTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val leash = mock<SurfaceControl>()

    @Before
    fun setUp() {
        whenever(transactionSupplier.get())
            .thenReturn(mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF))
        whenever(desktopModeAnimationConfig.getMinimizeWindowDuration(any()))
            .thenReturn(MINIMIZE_DURATION_MS)
        whenever(desktopModeAnimationConfig.getMinimizeWindowTaskbarOffsetDp(any()))
            .thenReturn(MINIMIZE_TASKBAR_OFFSET_DP)
        animation =
            DesktopToHomeAnimation(
                context = mContext,
                displayController = displayController,
                interactionJankMonitor = interactionJankMonitor,
                mainExecutor = mainExecutor,
                animExecutor = animExecutor,
                animHandler = animHandler,
                transactionSupplier = transactionSupplier,
                desktopModeAnimationConfig = desktopModeAnimationConfig,
                desksOrganizer = desksOrganizer,
                recentTasksController = Optional.of(recentTasksController),
            )
    }

    private fun createChange(
        mode: Int = TRANSIT_CHANGE,
        flags: Int = TransitionInfo.FLAG_NONE,
        isFreeform: Boolean = false,
        isHome: Boolean = false,
        customLeash: SurfaceControl? = null,
    ): TransitionInfo.Change {
        val change = TransitionInfo.Change(mock(), customLeash ?: leash)
        change.mode = mode
        change.flags = flags
        val taskInfoBuilder = TestRunningTaskInfoBuilder()
        if (isFreeform) {
            taskInfoBuilder.setWindowingMode(WINDOWING_MODE_FREEFORM)
        }
        if (isHome) {
            taskInfoBuilder.setActivityType(ACTIVITY_TYPE_HOME)
        }
        change.taskInfo = taskInfoBuilder.build()
        change.endAbsBounds.set(0, 0, 100, 100)
        return change
    }

    @Test
    fun handleTransition_executesAnimationAndDispatchesRemainingHome() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)
        info.addChange(homeChange)

        var dispatched = false
        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                dispatched = true
                true
            }

        animExecutor.flushAll()

        assertThat(result).isTrue()
        assertThat(dispatched).isTrue()
        verify(startTransaction).show(leash)
        // totalChanges = 2, zSplitLine = 3, baseLayer = 5, layer = 5 + (1 - 0) = 6
        verify(startTransaction).setLayer(leash, 6)
    }

    @Test
    fun handleTransition_multipleTasks_maintainsZOrderAboveHome() {
        val transition = Binder()
        val leash1 = mock<SurfaceControl>()
        val leash2 = mock<SurfaceControl>()
        val freeformChange1 =
            createChange(mode = TRANSIT_TO_BACK, isFreeform = true, customLeash = leash1)
        val freeformChange2 =
            createChange(mode = TRANSIT_TO_BACK, isFreeform = true, customLeash = leash2)
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange1)
        info.addChange(freeformChange2)
        info.addChange(homeChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        animExecutor.flushAll()

        assertThat(result).isTrue()
        // totalChanges = 3, zSplitLine = 4, baseLayer = 7
        // task1: baseLayer + (2 - 0) = 9
        // task2: baseLayer + (2 - 1) = 8
        verify(startTransaction).setLayer(leash1, 9)
        verify(startTransaction).setLayer(leash2, 8)
    }

    @Test
    fun handleTransition_multipleTasks_withHomeAtBeginning() {
        val transition = Binder()
        val leash1 = mock<SurfaceControl>()
        val leash2 = mock<SurfaceControl>()
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val freeformChange1 =
            createChange(mode = TRANSIT_TO_BACK, isFreeform = true, customLeash = leash1)
        val freeformChange2 =
            createChange(mode = TRANSIT_TO_BACK, isFreeform = true, customLeash = leash2)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(homeChange)
        info.addChange(freeformChange1)
        info.addChange(freeformChange2)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        animExecutor.flushAll()

        assertThat(result).isTrue()
        // totalChanges = 3, zSplitLine = 4, baseLayer = 7
        // task1: baseLayer + (2 - 0) = 9
        // task2: baseLayer + (2 - 1) = 8
        verify(startTransaction).setLayer(leash1, 9)
        verify(startTransaction).setLayer(leash2, 8)
    }

    @Test
    fun handleTransition_detectsAlreadyRunningHome() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val homeChange =
            createChange(
                mode = TRANSIT_CHANGE,
                flags = TransitionInfo.FLAG_MOVED_TO_TOP,
                isHome = true,
            )
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)
        info.addChange(homeChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        assertThat(result).isTrue()
    }

    @Test
    fun handleTransition_failsWithoutFreeform() {
        val transition = Binder()
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(homeChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        assertThat(result).isFalse()
    }

    @Test
    fun handleTransition_failsWithoutHome() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        assertThat(result).isFalse()
    }

    @Test
    fun handleTransition_excludesDeskChanges() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val deskLeash = mock<SurfaceControl>()
        val deskChange =
            createChange(mode = TRANSIT_TO_BACK, isFreeform = true, customLeash = deskLeash)
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)
        info.addChange(deskChange)
        info.addChange(homeChange)

        whenever(desksOrganizer.isDeskChange(deskChange)).thenReturn(true)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        animExecutor.flushAll()

        assertThat(result).isTrue()
        verify(startTransaction).show(leash)
        verify(startTransaction, never()).show(deskLeash)
        verify(startTransaction, never()).setLayer(eq(deskLeash), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_NOTIFY_RECENTS_MINIMIZE)
    fun handleTransition_flagEnabled_notifiesRecentTasksController() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)
        info.addChange(homeChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        assertThat(result).isTrue()
        verify(recentTasksController).notifyTaskMinimized(freeformChange.taskInfo)
    }

    @Test
    @DisableFlags(Flags.FLAG_NOTIFY_RECENTS_MINIMIZE)
    fun handleTransition_flagDisabled_doesNotNotifyRecentTasksController() {
        val transition = Binder()
        val freeformChange = createChange(mode = TRANSIT_TO_BACK, isFreeform = true)
        val homeChange = createChange(mode = TRANSIT_TO_FRONT, isHome = true)
        val info = TransitionInfo(TRANSIT_OPEN, /* flags= */ 0)
        info.addChange(freeformChange)
        info.addChange(homeChange)

        val result =
            animation.handleTransition(
                transition,
                info,
                startTransaction,
                finishTransaction,
                finishCallback = {},
            ) {
                true
            }

        assertThat(result).isTrue()
        verify(recentTasksController, never()).notifyTaskMinimized(any())
    }

    private companion object {
        const val MINIMIZE_DURATION_MS = 250L
        const val MINIMIZE_TASKBAR_OFFSET_DP = 50L
    }
}
