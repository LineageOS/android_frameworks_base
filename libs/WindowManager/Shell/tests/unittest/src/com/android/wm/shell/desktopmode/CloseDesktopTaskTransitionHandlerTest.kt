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

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WindowingMode
import android.os.Handler
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper.RunWithLooper
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.windowdecor.DesktopModeWindowDecorViewModel
import java.util.Optional
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Test class for [CloseDesktopTaskTransitionHandler]
 *
 * Usage: atest WMShellUnitTests:CloseDesktopTaskTransitionHandlerTest
 */
@SmallTest
@RunWithLooper
@RunWith(AndroidTestingRunner::class)
class CloseDesktopTaskTransitionHandlerTest : ShellTestCase() {

    private val testExecutor = mock<ShellExecutor>()
    private val closingTaskLeash = mock<SurfaceControl>()
    private val mockHandler = mock<Handler>()
    private val displayController = mock<DisplayController>()
    private val desksOrganizer = mock<DesksOrganizer>()
    private val desktopModeWindowDecorViewModel = mock<DesktopModeWindowDecorViewModel>()
    private val interactionJankMonitor = mock<InteractionJankMonitor>()

    private val transactionSupplier =
        mock<TransactionSupplier> { on { get() } doReturn mock<SurfaceControl.Transaction>() }

    private lateinit var handler: CloseDesktopTaskTransitionHandler

    @Before
    fun setUp() {
        val mockJankBuilder = mock<InteractionJankMonitor.Configuration.Builder>()
        whenever(
                desktopModeWindowDecorViewModel.createJankConfigBuilder(any(), any(), any(), any())
            )
            .thenReturn(mockJankBuilder)
        handler =
            CloseDesktopTaskTransitionHandler(
                context,
                testExecutor,
                testExecutor,
                transactionSupplier,
                mockHandler,
                displayController,
                desksOrganizer,
                { Optional.of(desktopModeWindowDecorViewModel) },
                interactionJankMonitor,
            )
    }

    @Test
    fun handleRequest_returnsNull() {
        assertNull(handler.handleRequest(mock(), mock()))
    }

    @Test
    fun startAnimation_openTransition_returnsFalse() {
        val animates =
            handler.startAnimation(
                transition = mock(),
                info =
                    createTransitionInfo(
                        type = WindowManager.TRANSIT_OPEN,
                        task = createTask(WINDOWING_MODE_FREEFORM),
                    ),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertFalse("Should not animate open transition", animates)
    }

    @Test
    fun startAnimation_closeTransitionFullscreenTask_returnsFalseAndDoesNotApplyTransaction() {
        val startTransaction = mock<SurfaceControl.Transaction>()
        val animates =
            handler.startAnimation(
                transition = mock(),
                info = createTransitionInfo(task = createTask(WINDOWING_MODE_FULLSCREEN)),
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertFalse("Should not animate fullscreen task close transition", animates)
        // Verifies that startTransaction is not applied when the transition is not handled
        verify(startTransaction, never()).apply()
    }

    @Test
    fun startAnimation_closeTransitionOpeningFreeformTask_returnsFalse() {
        val animates =
            handler.startAnimation(
                transition = mock(),
                info =
                    createTransitionInfo(
                        changeMode = WindowManager.TRANSIT_OPEN,
                        task = createTask(WINDOWING_MODE_FREEFORM),
                    ),
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertFalse("Should not animate opening freeform task close transition", animates)
    }

    @Test
    fun startAnimation_closeTransitionClosingFreeformTask_returnsTrueAndAppliesTransaction() {
        val startTransaction =
            mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
        val info = createTransitionInfo(task = createTask(WINDOWING_MODE_FREEFORM))
        val animates =
            handler.startAnimation(
                transition = mock(),
                info,
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should animate closing freeform task close transition", animates)
        verify(startTransaction).setPosition(closingTaskLeash, 0f, 0f)
        verify(startTransaction).setWindowCrop(closingTaskLeash, 0, 0)
        verify(startTransaction).show(closingTaskLeash)
        // Verifies that startTransaction is applied to prevent leaks when the transition is handled
        verify(startTransaction).apply()
        verify(interactionJankMonitor).begin(any<InteractionJankMonitor.Configuration.Builder>())
    }

    @Test
    @EnableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startAnimation_hideAndRemoveTransition_flagEnabled_toBackChange_returnsTrue() {
        val startTransaction =
            mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
        val info =
            createTransitionInfo(
                type = WindowManager.TRANSIT_CLOSE,
                changeMode = WindowManager.TRANSIT_TO_BACK,
                task = createTask(WINDOWING_MODE_FREEFORM),
            )
        val animates =
            handler.startAnimation(
                transition = mock(),
                info = info,
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
                isHideAndRemove = true,
            )

        assertTrue("Should animate hide and remove transition for toBack change", animates)
        verify(startTransaction).apply()
    }

    @Test
    @DisableFlags(Flags.FLAG_DESKTOP_HIDE_AND_REMOVE)
    fun startAnimation_hideAndRemoveTransition_flagDisabled_toBackChange_returnsFalse() {
        val startTransaction = mock<SurfaceControl.Transaction>()
        val info =
            createTransitionInfo(
                type = WindowManager.TRANSIT_CLOSE,
                changeMode = WindowManager.TRANSIT_TO_BACK,
                task = createTask(WINDOWING_MODE_FREEFORM),
            )
        val animates =
            handler.startAnimation(
                transition = mock(),
                info = info,
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
                isHideAndRemove = true,
            )

        assertFalse("Should not animate toBack change when flag is disabled", animates)
        verify(startTransaction, never()).apply()
    }

    @Test
    fun startAnimation_deskChange_doesNotCreateAnimation() {
        val finishTransaction = mock<SurfaceControl.Transaction>()
        val info = createTransitionInfo(task = createTask(WINDOWING_MODE_FREEFORM))
        whenever(desksOrganizer.isDeskChange(info.changes[0])).thenReturn(true)

        val animates =
            handler.startAnimation(
                transition = mock(),
                info = info,
                startTransaction = mock(),
                finishTransaction = finishTransaction,
                finishCallback = {},
            )

        assertFalse("Should not animate desk change", animates)
        verify(finishTransaction).hide(closingTaskLeash)
    }

    @Test
    fun startAnimation_noWindowDecoration_doesNotBeginJankMonitoring() {
        whenever(
                desktopModeWindowDecorViewModel.createJankConfigBuilder(any(), any(), any(), any())
            )
            .thenReturn(null)
        val info = createTransitionInfo(task = createTask(WINDOWING_MODE_FREEFORM))
        val animates =
            handler.startAnimation(
                transition = mock(),
                info,
                startTransaction = mock(defaultAnswer = Answers.RETURNS_SELF),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertTrue("Should animate closing freeform task", animates)
        verify(interactionJankMonitor, never())
            .begin(any<InteractionJankMonitor.Configuration.Builder>())
    }

    private fun createTransitionInfo(
        type: Int = WindowManager.TRANSIT_CLOSE,
        changeMode: Int = WindowManager.TRANSIT_CLOSE,
        task: RunningTaskInfo,
    ): TransitionInfo =
        TransitionInfo(type, /* flags= */ 0).apply {
            addChange(
                TransitionInfo.Change(mock(), closingTaskLeash).apply {
                    mode = changeMode
                    parent = null
                    taskInfo = task
                }
            )
        }

    private fun createTask(@WindowingMode windowingMode: Int): RunningTaskInfo =
        TestRunningTaskInfoBuilder()
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setWindowingMode(windowingMode)
            .build()
}
