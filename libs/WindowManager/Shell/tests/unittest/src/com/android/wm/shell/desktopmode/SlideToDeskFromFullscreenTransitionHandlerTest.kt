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
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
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
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.verification.VerificationMode

/**
 * Test class for [SlideToDeskFromFullscreenTransitionHandler].
 *
 * Usage: atest WMShellUnitTests:SlideToDeskFromFullscreenTransitionHandlerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
class SlideToDeskFromFullscreenTransitionHandlerTest : ShellTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val mockDisplayController = mock<DisplayController>()
    private val mockTransaction = mock<SurfaceControl.Transaction>()
    private val transactionProvider = mock<TransactionSupplier>()
    private val testExecutor = mock<ShellExecutor>()

    private lateinit var handler: SlideToDeskFromFullscreenTransitionHandler
    private lateinit var mockToken: WindowContainerToken
    private lateinit var homeChange: Change
    private lateinit var wallpaperChange: Change

    @Before
    fun setUp() {
        handler =
            SlideToDeskFromFullscreenTransitionHandler(
                displayController = mockDisplayController,
                transactionProvider = transactionProvider,
                animExecutor = testExecutor,
                mainExecutor = testExecutor,
                context = mContext,
            )
        whenever(transactionProvider.get()).thenReturn(mockTransaction)
        mockToken = MockToken.token()

        val homeTask = DesktopTestHelpers.createHomeTask(DEFAULT_DISPLAY)
        homeChange = createChange(homeTask, TRANSIT_TO_FRONT)
        wallpaperChange =
            Change(/* token= */ null, mock<SurfaceControl>()).apply {
                this.mode = TRANSIT_TO_FRONT
                this.flags = TransitionInfo.FLAG_IS_WALLPAPER
            }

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

    @Test
    fun testStartAnimation_noFullscreenTask_withDesk_returnsTrue() {
        val deskTaskId = 7
        val deskChange =
            createChange(createFreeformTask(DEFAULT_DISPLAY, taskId = deskTaskId), TRANSIT_TO_FRONT)

        val deskTask = createFreeformTask(DEFAULT_DISPLAY, taskId = 8, parentTaskId = deskTaskId)
        val deskTaskChange = createChange(deskTask, TRANSIT_TO_FRONT)

        val info =
            TransitionInfo(TRANSIT_TO_FRONT, /* flags= */ 0).apply {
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
    @EnableFlags(Flags.FLAG_ENABLE_SLIDE_TO_DESK_WALLPAPER_FIX)
    fun testStartAnimation_withHomeAndWallpaper_showsAndOrdersThem() {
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
                addChange(homeChange)
                addChange(wallpaperChange)
            }

        val startTransaction = mock<SurfaceControl.Transaction>()

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertThat(result).isTrue()

        verifyTransitionSetup(startTransaction, fullscreenChange, deskChange)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SLIDE_TO_DESK_WALLPAPER_FIX)
    fun testStartAnimation_withHomeAndWallpaper_flagDisabled_doesNotShowOrOrderThem() {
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
                addChange(homeChange)
                addChange(wallpaperChange)
            }

        val startTransaction = mock<SurfaceControl.Transaction>()

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = startTransaction,
                finishTransaction = mock(),
                finishCallback = {},
            )

        assertThat(result).isTrue()

        verifyTransitionSetup(startTransaction, fullscreenChange, deskChange, never())
    }

    private fun verifyTransitionSetup(
        transaction: SurfaceControl.Transaction,
        fullscreenChange: Change,
        deskChange: Change,
        mode: VerificationMode = times(1),
    ) {
        verify(transaction, mode).show(wallpaperChange.leash)
        verify(transaction, mode).setAlpha(wallpaperChange.leash, 1f)
        verify(transaction, mode).setPosition(wallpaperChange.leash, 0f, 0f)

        verify(transaction, mode).show(homeChange.leash)
        verify(transaction, mode).setAlpha(homeChange.leash, 1f)
        verify(transaction, mode).setPosition(homeChange.leash, 0f, 0f)
    }

    private fun createChange(taskInfo: ActivityManager.RunningTaskInfo, mode: Int) =
        Change(mockToken, mock()).apply {
            this.taskInfo = taskInfo
            this.mode = mode
        }
}
