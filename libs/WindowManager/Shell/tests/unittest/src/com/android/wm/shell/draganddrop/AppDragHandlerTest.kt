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

package com.android.wm.shell.draganddrop

import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityTaskManager
import android.content.ClipDescription.EXTRA_HIDE_DRAG_SOURCE_TASK_ID
import android.content.ClipDescription.MIMETYPE_APPLICATION_SHORTCUT
import android.content.Context
import android.os.PersistableBundle
import android.view.DragEvent
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.WindowContainerToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.InstanceId
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.draganddrop.DragAndDropController.PerDisplay
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppDragHandlerTest : ShellTestCase() {
    private val context = mock<Context>()
    private val windowManager = mock<WindowManager>()
    private val rootView = mock<FrameLayout>()
    private val dragLayout = mock<DragLayoutProvider>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val logger = mock<DragAndDropEventLogger>()
    private val activityTaskManager = mock<ActivityTaskManager>()

    private lateinit var perDisplay: PerDisplay
    private lateinit var dragHandler: AppDragHandler

    @Before
    fun setUp() {
        perDisplay = PerDisplay(0, context, windowManager, rootView, dragLayout)
        dragHandler = AppDragHandler(perDisplay, shellTaskOrganizer, logger)
    }

    @Test
    fun onDragStart_noHideDragSourceTaskId() {
        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)

        val instanceId = mock<InstanceId>()
        whenever(logger.logStart(perDisplay.dragSession)).thenReturn(instanceId)

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragStart(dragEvent)

        // Verify task surface isn't updated if there's no taskId to hide
        verify(shellTaskOrganizer, never()).setTaskSurfaceVisibility(any(), any())

        // Verify layout is prepared and set visible
        verify(dragLayout).prepare(perDisplay.dragSession, instanceId)
        verify(rootView).visibility = View.VISIBLE
    }

    @Test
    fun onDragStart_withHideDragSourceTaskId() {
        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        data.description.extras =
            PersistableBundle().apply { putInt(EXTRA_HIDE_DRAG_SOURCE_TASK_ID, 12345) }
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)

        val instanceId = mock<InstanceId>()
        whenever(logger.logStart(perDisplay.dragSession)).thenReturn(instanceId)

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragStart(dragEvent)

        // Verify task surface is updated
        verify(shellTaskOrganizer).setTaskSurfaceVisibility(12345, false)

        // Verify layout is prepared and set visible
        verify(dragLayout).prepare(perDisplay.dragSession, instanceId)
        verify(rootView).visibility = View.VISIBLE
    }

    @Test
    fun onDragEntered_showsDragLayout() {
        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEntered(dragEvent)

        verify(dragLayout).show()
    }

    @Test
    fun onDragLocation_updatesDragLayout() {
        val dragEvent = mock<DragEvent>()
        dragHandler.onDragLocation(dragEvent)

        verify(dragLayout).update(dragEvent)
    }

    @Test
    fun onDragExited() {
        val dragEvent = mock<DragEvent>()
        dragHandler.onDragExited(dragEvent)

        verify(dragLayout).hide(eq(dragEvent), eq(null))
    }

    @Test
    fun onDragEnded_hasDropped() {
        whenever(dragLayout.hasDropped()).thenReturn(true)
        perDisplay.activeDragCount = 1

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEnded(dragEvent)

        // Verify logging
        verify(logger).logDrop()
        verify(logger).logEnd()

        // Dropping handles reducing drag count so it shouldn't have changed for ended
        assertEquals(perDisplay.activeDragCount, 1)

        // Dropping hides the layout so it shouldn't happen for ended
        verify(dragLayout, never()).hide(any(), any())
    }

    @Test
    fun onDragEnded_notDropped_noMoreActiveDrags() {
        whenever(dragLayout.hasDropped()).thenReturn(false)

        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)
        perDisplay.activeDragCount = 1

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEnded(dragEvent)

        // Verify logging
        verify(logger, never()).logDrop()
        verify(logger).logEnd()

        // No drop so on ended needs to reduce the drag count
        assertEquals(perDisplay.activeDragCount, 0)

        // No drop so on ended needs to hide the layout
        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(dragLayout).hide(eq(dragEvent), runnableCaptor.capture())
        runnableCaptor.value.run()
        // No active drags so root is invisible
        verify(rootView).visibility = View.INVISIBLE
    }

    @Test
    fun onDragEnded_notDropped_otherDragsActive() {
        whenever(dragLayout.hasDropped()).thenReturn(false)

        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)
        perDisplay.activeDragCount = 2

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEnded(dragEvent)

        // Verify logging
        verify(logger, never()).logDrop()
        verify(logger).logEnd()

        // No drop so on ended needs to reduce the drag count
        assertEquals(1, perDisplay.activeDragCount)

        // No drop so on ended needs to hide the layout
        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(dragLayout).hide(eq(dragEvent), runnableCaptor.capture())
        runnableCaptor.value.run()
        // Still have active drags so root shouldn't be set invisible
        verify(rootView, never()).visibility = View.INVISIBLE
    }

    @Test
    fun onDragEnded_notDropped_hasHideTaskId_updatesTaskSurface() {
        whenever(dragLayout.hasDropped()).thenReturn(false)

        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        data.description.extras =
            PersistableBundle().apply { putInt(EXTRA_HIDE_DRAG_SOURCE_TASK_ID, 12345) }
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEnded(dragEvent)

        verify(shellTaskOrganizer).setTaskSurfaceVisibility(12345, true)
    }

    @Test
    fun onDragEnded_notDropped_noHideTaskId_doesntUpdateTaskSurface() {
        whenever(dragLayout.hasDropped()).thenReturn(false)

        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)

        val dragEvent = mock<DragEvent>()
        dragHandler.onDragEnded(dragEvent)

        verify(shellTaskOrganizer, never()).setTaskSurfaceVisibility(any(), any())
    }

    @Test
    fun onDrop_noMoreActiveDrags() {
        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)
        perDisplay.activeDragCount = 1

        val dragEvent = mock<DragEvent>()
        val dragSurface = mock<SurfaceControl>()
        doReturn(dragSurface).whenever(dragEvent).dragSurface

        dragHandler.onDrop(dragEvent)

        // onDrop reduces active drag count
        assertEquals(perDisplay.activeDragCount, 0)
        verify(perDisplay.dragLayout).update(eq(dragEvent))

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(dragLayout).drop(eq(dragEvent), eq(dragSurface), eq(null), runnableCaptor.capture())
        // onDrop hides the root view
        runnableCaptor.value.run()
        verify(rootView).visibility = View.INVISIBLE
    }

    @Test
    fun onDrop_otherDragsActive() {
        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)
        perDisplay.activeDragCount = 2

        val dragEvent = mock<DragEvent>()
        val dragSurface = mock<SurfaceControl>()
        doReturn(dragSurface).whenever(dragEvent).dragSurface

        dragHandler.onDrop(dragEvent)

        // onDrop reduces active drag count
        assertEquals(perDisplay.activeDragCount, 1)
        verify(perDisplay.dragLayout).update(eq(dragEvent))

        val runnableCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(dragLayout).drop(eq(dragEvent), eq(dragSurface), eq(null), runnableCaptor.capture())
        // Still have active drags so root view shouldn't get hidden
        runnableCaptor.value.run()
        verify(rootView, never()).visibility = View.INVISIBLE
    }

    @Test
    fun onDrop_hasHideTaskId_passesTokenToDrop() {
        val data = DragTestUtils.createAppClipData(MIMETYPE_APPLICATION_SHORTCUT)
        data.description.extras =
            PersistableBundle().apply { putInt(EXTRA_HIDE_DRAG_SOURCE_TASK_ID, 12345) }
        perDisplay.dragSession = DragSession(activityTaskManager, null, data, 0)

        val taskToken = mock<WindowContainerToken>()
        val taskInfo = RunningTaskInfo().apply { token = taskToken }
        whenever(shellTaskOrganizer.getRunningTaskInfo(12345)).thenReturn(taskInfo)

        val dragEvent = mock<DragEvent>()
        val dragSurface = mock<SurfaceControl>()
        doReturn(dragSurface).whenever(dragEvent).dragSurface

        dragHandler.onDrop(dragEvent)

        verify(dragLayout).drop(eq(dragEvent), eq(dragSurface), eq(taskToken), any())
    }
}
