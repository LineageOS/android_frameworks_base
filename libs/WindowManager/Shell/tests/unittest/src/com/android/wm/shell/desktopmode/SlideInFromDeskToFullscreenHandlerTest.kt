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

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.content.Context
import android.os.Handler
import android.testing.AndroidTestingRunner
import android.view.Display.DEFAULT_DISPLAY
import android.view.SurfaceControl
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.jank.Cuj.CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE
import com.android.internal.jank.InteractionJankMonitor
import com.android.testing.wm.util.MockToken
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestSyncExecutor
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.suppliers.TransactionSupplier
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Test class for [SlideInFromDeskToFullscreenHandler].
 *
 * Usage: atest WMShellUnitTests:SlideInFromDeskToFullscreenHandlerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class SlideInFromDeskToFullscreenHandlerTest : ShellTestCase() {

    private val mockDisplayLayout =
        mock<DisplayLayout> {
            on { width() } doReturn DISPLAY_WIDTH
            on { height() } doReturn DISPLAY_HEIGHT
        }
    private val mockContext = mock<Context>()
    private val mockDisplayController =
        mock<DisplayController> {
            on { it.getDisplayLayout(DEFAULT_DISPLAY) } doReturn mockDisplayLayout
            on { it.getDisplayContext(DEFAULT_DISPLAY) } doReturn mockContext
        }
    private val mockInteractionJankMonitor = mock<InteractionJankMonitor>()
    private val mockAnimHandler = mock<Handler>()
    private val mockStartTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val mockFinishTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val mockUpdateTransaction =
        mock<SurfaceControl.Transaction>(defaultAnswer = Answers.RETURNS_SELF)
    private val transactionProvider =
        mock<TransactionSupplier> { on { get() } doReturn mockUpdateTransaction }
    private val onAnimationEndedLatch = CountDownLatch(1)
    private val finishCallback =
        Transitions.TransitionFinishCallback { _ -> onAnimationEndedLatch.countDown() }
    private val mockDesksOrganizer = mock<DesksOrganizer>()
    private val testExecutor = TestSyncExecutor()

    private lateinit var handler: SlideInFromDeskToFullscreenHandler
    private lateinit var mockToken: WindowContainerToken

    @Before
    fun setUp() {
        handler =
            SlideInFromDeskToFullscreenHandler(
                displayController = mockDisplayController,
                transactionSupplier = transactionProvider,
                desksOrganizer = mockDesksOrganizer,
                animExecutor = testExecutor,
                mainExecutor = testExecutor,
                interactionJankMonitor = mockInteractionJankMonitor,
                animHandler = mockAnimHandler,
            )
        mockToken = MockToken.token()
    }

    @Test
    fun testStartAnimation_validDeskToFullscreen_returnsTrue() {
        val fullscreenTask = createFullscreenTask(WINDOWING_MODE_FULLSCREEN)
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val deskContainerChange = createDeskChange(taskId = 10, TRANSIT_TO_BACK)
        val desktopTask1Change =
            createDesktopChange(taskId = 11, parentTaskId = 10, TRANSIT_TO_BACK)
        val desktopTask2Change =
            createDesktopChange(taskId = 12, parentTaskId = 10, TRANSIT_TO_BACK)

        val info =
            TransitionInfo(TRANSIT_TO_FRONT, 0).apply {
                addChange(fullscreenChange)
                addChange(deskContainerChange)
                addChange(desktopTask1Change)
                addChange(desktopTask2Change)
            }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = finishCallback,
            )
        }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
    }

    @Test
    fun testStartAnimation_noFullscreenTask_returnsFalse() {
        val deskContainerChange = createDeskChange(taskId = 10, TRANSIT_TO_BACK)

        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(deskContainerChange) }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = {},
            )

        assertThat(result).isFalse()
    }

    @Test
    fun testStartAnimation_nonFullscreenWindowingMode_returnsFalse() {
        val nonFullscreenTask = createFullscreenTask(WINDOWING_MODE_FREEFORM)
        val change = createChange(nonFullscreenTask, TRANSIT_TO_FRONT)

        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(change) }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = {},
            )

        assertThat(result).isFalse()
    }

    @Test
    fun testStartAnimation_validTargets_appliesStartTransaction() {
        val fullscreenTask = createFullscreenTask(WINDOWING_MODE_FULLSCREEN)
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val deskContainerChange = createDeskChange(taskId = 10, TRANSIT_TO_BACK)
        val desktopTask1Change =
            createDesktopChange(taskId = 11, parentTaskId = 10, TRANSIT_TO_BACK)
        val desktopTask2Change =
            createDesktopChange(taskId = 12, parentTaskId = 10, TRANSIT_TO_BACK)

        val info =
            TransitionInfo(TRANSIT_TO_FRONT, 0).apply {
                addChange(fullscreenChange)
                addChange(deskContainerChange)
                addChange(desktopTask1Change)
                addChange(desktopTask2Change)
            }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = finishCallback,
            )
        }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockInteractionJankMonitor)
            .begin(
                fullscreenChange.leash,
                mockContext,
                mockAnimHandler,
                CUJ_DESKTOP_MODE_DESK_TO_FULLSCREEN_SLIDE,
            )
        verify(mockStartTransaction)
            .setPosition(fullscreenChange.leash, -mockDisplayLayout.width().toFloat(), 0f)
        verify(mockStartTransaction).setAlpha(fullscreenChange.leash, 0f)
        verify(mockStartTransaction).setPosition(deskContainerChange.leash, 0f, 0f)
        verify(mockStartTransaction).setAlpha(deskContainerChange.leash, 1f)
        verify(mockStartTransaction).setAlpha(desktopTask1Change.leash, 1f)
        verify(mockStartTransaction).setAlpha(desktopTask2Change.leash, 1f)
    }

    @Test
    fun testStartAnimation_validTargets_appliesFinishTransaction() {
        val fullscreenTask = createFullscreenTask(WINDOWING_MODE_FULLSCREEN)
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val deskContainerChange = createDeskChange(taskId = 10, TRANSIT_TO_BACK)
        val desktopTask1Change =
            createDesktopChange(taskId = 11, parentTaskId = 10, TRANSIT_TO_BACK)
        val desktopTask2Change =
            createDesktopChange(taskId = 12, parentTaskId = 10, TRANSIT_TO_BACK)

        val info =
            TransitionInfo(TRANSIT_TO_FRONT, 0).apply {
                addChange(fullscreenChange)
                addChange(deskContainerChange)
                addChange(desktopTask1Change)
                addChange(desktopTask2Change)
            }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = finishCallback,
            )
        }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockFinishTransaction).setPosition(fullscreenChange.leash, 0f, 0f)
        verify(mockFinishTransaction).setAlpha(fullscreenChange.leash, 1f)
        verify(mockFinishTransaction)
            .setPosition(deskContainerChange.leash, mockDisplayLayout.width().toFloat(), 0f)
        verify(mockFinishTransaction).setAlpha(deskContainerChange.leash, 1f)
    }

    @Test
    fun testStartAnimation_noDeskChange_returnsTrue() {
        val fullscreenTask = createFullscreenTask(WINDOWING_MODE_FULLSCREEN)
        val fullscreenChange = createChange(fullscreenTask, TRANSIT_TO_FRONT)

        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(fullscreenChange) }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = finishCallback,
            )
        }
        val isAnimationEnded = onAnimationEndedLatch.await(ANIMATION_DELAY, TimeUnit.SECONDS)

        assertThat(isAnimationEnded).isTrue()
        verify(mockStartTransaction)
            .setPosition(fullscreenChange.leash, -mockDisplayLayout.width().toFloat(), 0f)
        verify(mockStartTransaction).setAlpha(fullscreenChange.leash, 0f)
        verify(mockFinishTransaction).setPosition(fullscreenChange.leash, 0f, 0f)
        verify(mockFinishTransaction).setAlpha(fullscreenChange.leash, 1f)
    }

    @Test
    fun testStartAnimation_homeActivityTypeFullscreen_returnsFalse() {
        val homeTask = DesktopTestHelpers.createHomeTask()
        val change = createChange(homeTask, TRANSIT_TO_FRONT)

        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(change) }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = {},
            )

        assertThat(result).isFalse()
    }

    @Test
    fun testStartAnimation_wallpaperActivityFullscreen_returnsFalse() {
        val wallpaperTask = DesktopTestHelpers.createDesktopWallpaperActivityTask()
        val change = createChange(wallpaperTask, TRANSIT_TO_FRONT)

        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(change) }

        val result =
            handler.startAnimation(
                mockToken.asBinder(),
                info,
                startTransaction = mockStartTransaction,
                finishTransaction = mockFinishTransaction,
                finishCallback = {},
            )

        assertThat(result).isFalse()
    }

    private fun createFullscreenTask(windowingMode: Int): RunningTaskInfo {
        return DesktopTestHelpers.createFullscreenTaskBuilder(displayId = DEFAULT_DISPLAY)
            .setWindowingMode(windowingMode)
            .build()
    }

    private fun createDeskContainerTask(taskId: Int): RunningTaskInfo {
        return DesktopTestHelpers.createFreeformTask(displayId = DEFAULT_DISPLAY, taskId = taskId)
    }

    private fun createDesktopTask(taskId: Int, parentTaskId: Int): RunningTaskInfo {
        return DesktopTestHelpers.createFreeformTask(
            displayId = DEFAULT_DISPLAY,
            taskId = taskId,
            parentTaskId = parentTaskId,
        )
    }

    private fun createChange(taskInfo: RunningTaskInfo, mode: Int) =
        TransitionInfo.Change(MockToken.token(), mock()).apply {
            this.taskInfo = taskInfo
            this.mode = mode
        }

    private fun createDeskChange(taskId: Int, mode: Int): TransitionInfo.Change {
        val task = createDeskContainerTask(taskId)
        val change = createChange(task, mode)
        mockDesksOrganizer.stub {
            on { isDeskChange(change) } doReturn true
            on { getDeskIdFromChange(change) } doReturn taskId
        }
        return change
    }

    private fun createDesktopChange(
        taskId: Int,
        parentTaskId: Int,
        mode: Int,
    ): TransitionInfo.Change {
        val task = createDesktopTask(taskId, parentTaskId)
        val change = createChange(task, mode)
        mockDesksOrganizer.stub { on { getDeskAtEnd(change) } doReturn parentTaskId }
        return change
    }

    private companion object {
        const val ANIMATION_DELAY = 5L
        const val DISPLAY_WIDTH = 1920
        const val DISPLAY_HEIGHT = 1080
    }
}
