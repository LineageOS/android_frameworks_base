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

import android.app.ActivityManager
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import android.window.TransitionInfo.Change
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Test class for [SlideToDeskFromFullscreenTransitionHandler].
 *
 * Usage: atest WMShellUnitTests:SlideToDeskFromFullscreenTransitionHandlerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
class SlideToDeskFromFullscreenTransitionHandlerTest : ShellTestCase() {

    private val mockDisplayController = mock<DisplayController>()
    private val mockTransaction = mock<SurfaceControl.Transaction>()
    private val transactionProvider = mock<TransactionSupplier>()
    private val testExecutor = mock<ShellExecutor>()

    private lateinit var handler: SlideToDeskFromFullscreenTransitionHandler
    private lateinit var mockToken: WindowContainerToken

    @Before
    fun setUp() {
        handler =
            SlideToDeskFromFullscreenTransitionHandler(
                displayController = mockDisplayController,
                transactionProvider = transactionProvider,
                animExecutor = testExecutor,
                mainExecutor = testExecutor,
            )
        whenever(transactionProvider.get()).thenReturn(mockTransaction)
        mockToken = MockToken.token()

        val dl = mock<DisplayLayout>()
        whenever(dl.width()).thenReturn(2560)
        whenever(dl.height()).thenReturn(1600)
        whenever(mockDisplayController.getDisplayLayout(DEFAULT_DISPLAY)).thenReturn(dl)
    }

    @Test
    fun testStartAnimation_validFullscreenTask_returnsTrue() {
        val fullscreenTask = createFullscreenTask(DEFAULT_DISPLAY)
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_BACK)

        val deskTaskId = 7
        val deskChange =
            createChange(createFreeformTask(DEFAULT_DISPLAY, taskId = deskTaskId), TRANSIT_TO_FRONT)

        val deskTask = createFreeformTask(DEFAULT_DISPLAY, taskId = 8, parentTaskId = deskTaskId)
        val deskTaskChange = createChange(deskTask, TRANSIT_TO_FRONT)

        val info =
            TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply {
                addChange(fullscreenChange)
                addChange(deskChange)
                addChange(deskTaskChange)
            }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertThat(result).isTrue()
    }

    @Test
    fun testStartAnimation_noFullscreenTask_returnsFalse() {
        val deskTaskId = 7
        val deskChange =
            createChange(createFreeformTask(DEFAULT_DISPLAY, taskId = deskTaskId), TRANSIT_TO_FRONT)

        val info = TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply { addChange(deskChange) }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mock(),
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertThat(result).isFalse()
    }

    private fun createChange(taskInfo: ActivityManager.RunningTaskInfo, mode: Int) =
        Change(mockToken, mock()).apply {
            this.taskInfo = taskInfo
            this.mode = mode
        }
}
