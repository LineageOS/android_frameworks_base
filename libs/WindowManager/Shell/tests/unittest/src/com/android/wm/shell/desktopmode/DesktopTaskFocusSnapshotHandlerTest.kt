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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.window.TaskSnapshotManager
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.desktopmode.data.DesktopRepository
import com.android.wm.shell.shared.FocusTransitionListener
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.FocusTransitionObserver
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

/** Tests for {@link DesktopTaskFocusSnapshotHandler} */
@SmallTest
class DesktopTaskFocusSnapshotHandlerTest : ShellTestCase() {

    @Mock lateinit var userRepositories: DesktopUserRepositories
    @Mock lateinit var focusTransitionObserver: FocusTransitionObserver
    @Mock lateinit var taskSnapshotManager: TaskSnapshotManager
    @Mock lateinit var mainExecutor: ShellExecutor
    @Mock lateinit var shellInit: ShellInit
    @Mock lateinit var desktopRepository: DesktopRepository

    private lateinit var handler: DesktopTaskFocusSnapshotHandler
    private lateinit var mockitoSession: AutoCloseable

    @Before
    fun setUp() {
        mockitoSession = MockitoAnnotations.openMocks(this)
        whenever(userRepositories.getProfile(anyInt())).thenReturn(desktopRepository)

        handler =
            DesktopTaskFocusSnapshotHandler(
                userRepositories,
                focusTransitionObserver,
                taskSnapshotManager,
                mainExecutor,
                shellInit,
            )
    }

    @After
    fun tearDown() {
        mockitoSession.close()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DESKTOP_TASK_SNAPSHOT_ON_FOCUS_LOSS)
    fun init_flagEnabled_registersListener() {
        val initCallbackCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initCallbackCaptor.capture(), eq(handler))

        initCallbackCaptor.firstValue.run()

        verify(focusTransitionObserver)
            .setLocalFocusTransitionListener(eq(handler), eq(mainExecutor))
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DESKTOP_TASK_SNAPSHOT_ON_FOCUS_LOSS)
    fun init_flagDisabled_doesNotRegisterListener() {
        val initCallbackCaptor = argumentCaptor<Runnable>()
        verify(shellInit).addInitCallback(initCallbackCaptor.capture(), eq(handler))

        initCallbackCaptor.firstValue.run()

        verify(focusTransitionObserver, never())
            .setLocalFocusTransitionListener(
                anyOrNull<FocusTransitionListener>(),
                anyOrNull<ShellExecutor>(),
            )
    }

    @Test
    fun onFocusedTaskChanged_desktopTaskLosesFocus_takesSnapshot() {
        val task = TestRunningTaskInfoBuilder().build()
        task.userId = 0
        whenever(desktopRepository.isActiveTask(task.taskId)).thenReturn(true)

        handler.onFocusedTaskChanged(task, isFocusedOnDisplay = false, isFocusedGlobally = false)

        verify(taskSnapshotManager).takeTaskSnapshot(eq(task.taskId), eq(true))
    }

    @Test
    fun onFocusedTaskChanged_nonDesktopTaskLosesFocus_doesNotTakeSnapshot() {
        val task = TestRunningTaskInfoBuilder().build()
        task.userId = 0
        whenever(desktopRepository.isActiveTask(task.taskId)).thenReturn(false)

        handler.onFocusedTaskChanged(task, isFocusedOnDisplay = false, isFocusedGlobally = false)

        verify(taskSnapshotManager, never()).takeTaskSnapshot(anyInt(), anyBoolean())
    }

    @Test
    fun onFocusedTaskChanged_desktopTaskGainsFocus_doesNotTakeSnapshot() {
        val task = TestRunningTaskInfoBuilder().build()
        task.userId = 0
        whenever(desktopRepository.isActiveTask(task.taskId)).thenReturn(true)

        handler.onFocusedTaskChanged(task, isFocusedOnDisplay = true, isFocusedGlobally = true)

        verify(taskSnapshotManager, never()).takeTaskSnapshot(anyInt(), anyBoolean())
    }
}
