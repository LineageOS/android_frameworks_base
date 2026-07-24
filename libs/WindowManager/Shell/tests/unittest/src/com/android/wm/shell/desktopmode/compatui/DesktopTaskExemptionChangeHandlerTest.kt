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

package com.android.wm.shell.desktopmode.compatui

import android.app.ActivityManager.RunningTaskInfo
import android.content.pm.ActivityInfo
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.dx.mockito.inline.extended.StaticMockitoSession
import com.android.internal.policy.DesktopModeCompatPolicy
import com.android.window.flags.Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.desktopmode.DesktopTasksController
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFreeformTask
import com.android.wm.shell.desktopmode.DesktopTestHelpers.createFullscreenTask
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer
import com.android.wm.shell.shared.desktopmode.DesktopModeTransitionSource
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.android.wm.shell.sysui.ShellInit
import java.util.Optional
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

/**
 * Test class for {@link DesktopTaskExemptionChangeHandler}
 *
 * Usage: atest WMShellUnitTests:DesktopTaskExemptionChangeHandlerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
@EnableFlags(FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
class DesktopTaskExemptionChangeHandlerTest : ShellTestCase() {

    private val shellInit: ShellInit = mock()
    private val desksOrganizer: DesksOrganizer = mock()
    private val desktopState: DesktopState = mock()
    private val desktopTasksController: DesktopTasksController = mock()
    private val desktopModeCompatPolicy: DesktopModeCompatPolicy = mock()
    private val userRepositories: DesktopUserRepositories = mock()
    private val desktopRepository: DesktopRepository = mock()

    private lateinit var mockitoSession: StaticMockitoSession
    private lateinit var handler: DesktopTaskExemptionChangeHandler

    @Before
    fun setUp() {
        mockitoSession =
            mockitoSession().strictness(Strictness.LENIENT).initMocks(this).startMocking()

        whenever(desktopState.canEnterDesktopMode).thenReturn(true)
        whenever(userRepositories.current).thenReturn(desktopRepository)
        whenever(userRepositories.getProfile(anyInt())).thenReturn(desktopRepository)
        whenever(desktopRepository.isAnyDeskActive(anyInt())).thenReturn(true)
        whenever(desktopRepository.getActiveDeskId(anyInt())).thenReturn(10)

        handler =
            DesktopTaskExemptionChangeHandler(
                shellInit,
                desksOrganizer,
                { Optional.of(desktopTasksController) },
                userRepositories,
                desktopModeCompatPolicy,
                desktopState,
            )
    }

    @After
    fun tearDown() {
        mockitoSession.finishMocking()
    }

    private fun triggerExemptionChange(newTask: RunningTaskInfo) {
        if (
            newTask.isFreeform &&
                desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(newTask)
        ) {
            handler.handleExemptionChange(newTask)
        }
    }

    @Test
    fun handleExemptionChange_freeformExemptTask_movesToFullscreen() {
        val task = createFreeformTask()
        task.topActivityInfo = ActivityInfo().apply { name = "com.test.TransparentActivity" }
        whenever(desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task))
            .thenReturn(true)
        whenever(desktopModeCompatPolicy.isTransparentTask(task)).thenReturn(false)

        triggerExemptionChange(task)

        verify(desktopTasksController)
            .moveToFullscreen(
                eq(task.taskId),
                eq(DesktopModeTransitionSource.FULLSCREEN_EXEMPTION),
                anyOrNull(),
            )
    }

    @Test
    fun handleExemptionChange_freeformTransparentExemptTask_registersTransparentTaskAndMovesToFullscreen() {
        val task = createFreeformTask()
        task.topActivityInfo = ActivityInfo().apply { name = "com.test.TransparentActivity" }
        whenever(desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task))
            .thenReturn(true)
        whenever(desktopModeCompatPolicy.isTransparentTask(task)).thenReturn(true)

        triggerExemptionChange(task)

        verify(desktopRepository).setTopTransparentFullscreenTaskData(eq(10), eq(task))
        verify(desktopTasksController)
            .moveToFullscreen(
                eq(task.taskId),
                eq(DesktopModeTransitionSource.FULLSCREEN_EXEMPTION),
                anyOrNull(),
            )
    }

    @Test
    fun handleExemptionChange_nonFreeformTask_doesNotMoveToFullscreen() {
        val task = createFullscreenTask()
        task.topActivityInfo = ActivityInfo().apply { name = "com.test.TransparentActivity" }
        whenever(desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task))
            .thenReturn(true)

        triggerExemptionChange(task)

        verify(desktopTasksController, never()).moveToFullscreen(anyInt(), any(), anyOrNull())
    }

    @Test
    fun handleExemptionChange_nonExemptTask_doesNotMoveToFullscreen() {
        val task = createFreeformTask()
        task.topActivityInfo = ActivityInfo().apply { name = "com.test.StandardActivity" }
        whenever(desktopModeCompatPolicy.isTopActivityExemptFromDesktopWindowing(task))
            .thenReturn(false)

        triggerExemptionChange(task)

        verify(desktopTasksController, never()).moveToFullscreen(anyInt(), any(), anyOrNull())
    }
}
