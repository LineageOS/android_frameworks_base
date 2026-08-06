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

package com.android.wm.shell.splitscreen

import android.content.Context
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.view.Display
import android.view.SurfaceControl
import android.window.WindowContainerTransaction
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_LAUNCH_TASK
import android.window.WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_START_SHORTCUT
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.launcher3.icons.IconProvider
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.bubbles.BubbleHelper
import com.android.wm.shell.common.SyncTransactionQueue
import com.android.wm.shell.shared.split.SplitLaunchRequest
import com.android.wm.shell.windowdecor.WindowDecorViewModel
import java.util.Optional
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
class SplitLaunchRequestExecutorTest {

    @Mock lateinit var stageOrderOperator: StageOrderOperator
    @Mock lateinit var wct: WindowContainerTransaction
    @Mock lateinit var taskOrganizer: ShellTaskOrganizer
    @Mock lateinit var callbacks: StageTaskListener.StageListenerCallbacks
    @Mock lateinit var syncQueue: SyncTransactionQueue
    @Mock lateinit var iconProvider: IconProvider
    @Mock lateinit var windowDecorViewModel: WindowDecorViewModel
    @Mock lateinit var bubbleHelper: BubbleHelper
    @Mock lateinit var context: Context
    @Mock lateinit var surfaceControl: SurfaceControl

    private lateinit var executor: SplitLaunchRequestExecutor
    private val packageName = "com.android.wm.shell.test"

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        executor = SplitLaunchRequestExecutor(stageOrderOperator, packageName)
    }

    @Test
    fun testExecute_simpleBranch_callsCorrectWctMethods() {
        val shortcut = mock(ShortcutInfo::class.java)
        val taskId = 123
        val request =
            SplitLaunchRequest.Builder(0)
                .addLeafByShortcut(0.5f, shortcut)
                .addLeafByTaskId(0.5f, taskId)
                .build()

        val stage1 = createMockStageTaskListener()
        val stage2 = createMockStageTaskListener()
        stageOrderOperator.stub { on { allStages }.thenReturn(mutableListOf(stage1, stage2)) }

        executor.execute(request, wct)

        verify(wct).startShortcut(eq(packageName), eq(shortcut), any(Bundle::class.java))
        verify(wct).startTask(eq(taskId), any(Bundle::class.java))
    }

    @Test
    fun testExecute_rootIsLeaf_throwsException() {
        val shortcut = mock(ShortcutInfo::class.java)
        val request = SplitLaunchRequest.Leaf.ByShortcut(shortcut)

        assertThrows(IllegalArgumentException::class.java) {
            executor.execute(request, null /*wct*/)
        }
    }

    @Test
    fun testExecute_tooManyChildren_throwsException() {
        val request =
            SplitLaunchRequest.Builder(0)
                .addLeafByShortcut(0.5f, mock(ShortcutInfo::class.java))
                .addLeafByTaskId(0.5f, 123)
                .build()

        val mockListener = createMockStageTaskListener()
        stageOrderOperator.stub { on { allStages }.thenReturn(mutableListOf(mockListener)) }
        assertThrows(IllegalArgumentException::class.java) { executor.execute(request, wct) }
    }

    @Test
    fun testExecute_withNonNullWct_usesProvidedWct() {
        val shortcut = mock(ShortcutInfo::class.java)
        val taskId = 123
        val request =
            SplitLaunchRequest.Builder(0)
                .addLeafByShortcut(0.5f, shortcut)
                .addLeafByTaskId(0.5f, taskId)
                .build()

        val stage1 = createMockStageTaskListener()
        val stage2 = createMockStageTaskListener()
        stageOrderOperator.stub { on { allStages }.thenReturn(mutableListOf(stage1, stage2)) }

        val newWct = executor.execute(request, null /*wct*/)
        assertNotNull(newWct)
        assertEquals(2, newWct.hierarchyOps.size)
        assertEquals(HIERARCHY_OP_TYPE_START_SHORTCUT, newWct.hierarchyOps[0].type)
        assertEquals(HIERARCHY_OP_TYPE_LAUNCH_TASK, newWct.hierarchyOps[1].type)
    }

    private fun createMockStageTaskListener(): StageTaskListener {
        val listener =
            StageTaskListener(
                context,
                taskOrganizer,
                Display.DEFAULT_DISPLAY,
                callbacks,
                syncQueue,
                iconProvider,
                Optional.of(windowDecorViewModel),
                SplitScreen.STAGE_TYPE_UNDEFINED,
                Optional.of(bubbleHelper),
            )

        val rootTaskInfo = TestRunningTaskInfoBuilder().build()
        listener.onTaskAppeared(rootTaskInfo, surfaceControl)
        return listener
    }
}
