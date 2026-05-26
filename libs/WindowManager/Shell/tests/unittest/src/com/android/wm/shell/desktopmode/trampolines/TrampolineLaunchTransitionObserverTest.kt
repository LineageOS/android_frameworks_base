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

package com.android.wm.shell.trampolines

import android.app.ActivityManager.RunningTaskInfo
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
import android.testing.AndroidTestingRunner
import android.view.WindowManager
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.suppliers.WindowContainerTransactionSupplier
import com.android.wm.shell.desktopmode.CloseDesktopTaskTransitionHandler
import com.android.wm.shell.desktopmode.DesktopUserRepositories
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.desktopmode.trampolines.TrampolineLaunchTransitionObserver
import com.android.wm.shell.transition.Transitions
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.doAnswer
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [TrampolineLaunchTransitionObserver]
 *
 * Build/Install/Run: atest WMShellUnitTests:TrampolineLaunchCleanupTransitionObserverTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class TrampolineLaunchTransitionObserverTest : ShellTestCase() {
    private val transitions = mock<Transitions>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val desktopUserRepositories = mock<DesktopUserRepositories>()
    private val desktopRepository = mock<DesktopRepository>()
    private val closeDesktopTaskTransitionHandler = mock<CloseDesktopTaskTransitionHandler>()
    private val wct = mock<WindowContainerTransaction>()
    private val wctSupplier = mock<WindowContainerTransactionSupplier>()
    private val observer =
        TrampolineLaunchTransitionObserver(
            transitions,
            shellTaskOrganizer,
            desktopUserRepositories,
            closeDesktopTaskTransitionHandler,
            wctSupplier,
        )

    @Before
    fun setUp() {
        doAnswer { invocation ->
                val runnable = invocation.getArgument<Runnable>(0)
                runnable.run()
            }
            .whenever(transitions)
            .runOnIdle(any())
        whenever(desktopUserRepositories.getProfile(anyInt())).thenReturn(desktopRepository)
        whenever(wctSupplier.get()).thenReturn(wct)
    }

    @Test
    fun onTransitionReady_noOpeningFreeformTasks_doesntStartCloseTransition() {
        val transitionInfo =
            TransitionInfo(TRANSIT_OPEN, /* flags= */ 0).apply {
                addChange(createTaskChange(TRANSIT_CLOSE, createFreeformTask()))
            }

        observer.onTransitionReady(transitionInfo)

        verify(transitions, never()).runOnIdle(any())
        verify(transitions, never()).startTransition(anyInt(), any(), any())
    }

    @Test
    fun onTransitionReady_noTasksToRemove_doesntStartCloseTransition() {
        val transitionInfo =
            TransitionInfo(TRANSIT_OPEN, /* flags= */ 0).apply {
                addChange(createTaskChange(TRANSIT_OPEN, createFreeformTask()))
            }

        observer.onTransitionReady(transitionInfo)

        verify(transitions, never()).startTransition(anyInt(), any(), any())
    }

    @Test
    fun onTransitionReady_excludeFromRecentsTaskFromSamePackage_startsCloseTransition() {
        val deskId = 1
        val trampolinePackage = "trampolinePackage"
        val windowContainerToken = mock<WindowContainerToken>()
        val trampolineTask =
            createFreeformTask(
                packageName = trampolinePackage,
                excludeFromRecents = true,
                windowContainerToken = windowContainerToken,
            )
        val launchingTask = createFreeformTask(packageName = trampolinePackage)
        whenever(shellTaskOrganizer.getRunningTasks())
            .thenReturn(arrayListOf(launchingTask, trampolineTask))
        whenever(desktopRepository.getDeskIdForTask(any())).thenReturn(deskId)
        whenever(desktopRepository.getExpandedTasksIdsInDeskOrdered(deskId))
            .thenReturn(listOf(trampolineTask.taskId))
        val transitionInfo =
            TransitionInfo(TRANSIT_OPEN, /* flags= */ 0).apply {
                addChange(createTaskChange(TRANSIT_OPEN, launchingTask))
            }

        observer.onTransitionReady(transitionInfo)

        verify(transitions)
            .startTransition(eq(TRANSIT_CLOSE), eq(wct), eq(closeDesktopTaskTransitionHandler))
        verify(wct).removeTask(windowContainerToken)
    }

    private fun createTaskChange(
        changeMode: Int = WindowManager.TRANSIT_CLOSE,
        task: RunningTaskInfo,
    ) =
        TransitionInfo.Change(/* container= */ mock(), /* leash= */ mock()).apply {
            mode = changeMode
            taskInfo = task
        }

    private fun createFreeformTask(
        packageName: String? = null,
        excludeFromRecents: Boolean = false,
        windowContainerToken: WindowContainerToken? = null,
    ): RunningTaskInfo =
        TestRunningTaskInfoBuilder()
            .setActivityType(ACTIVITY_TYPE_STANDARD)
            .setWindowingMode(WINDOWING_MODE_FREEFORM)
            .setToken(windowContainerToken)
            .setBaseIntent(
                Intent().apply {
                    if (packageName != null) `package` = packageName
                    if (excludeFromRecents) flags = FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                }
            )
            .build()
}
