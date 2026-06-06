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

import android.app.ActivityManager
import android.view.DragEvent
import android.view.View
import android.window.WindowContainerToken
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.protolog.ShellProtoLogGroup

/**
 * Drag handler used when a launchable item (e.g. task, shortcut) is being dragged. Notifies the
 * drag layout of events so it may update its UI.
 */
class AppDragHandler(
    val pd: DragAndDropController.PerDisplay,
    val shellTaskOrganizer: ShellTaskOrganizer,
    val logger: DragAndDropEventLogger,
) : DragHandler {

    override fun onDragStart(event: DragEvent) {
        pd.dragLayout.prepare(pd.dragSession, logger.logStart(pd.dragSession))
        if (pd.dragSession.hideDragSourceTaskId != -1) {
            ProtoLog.v(
                ShellProtoLogGroup.WM_SHELL_DRAG_AND_DROP,
                "Hiding task surface: taskId=%d",
                pd.dragSession.hideDragSourceTaskId,
            )
            shellTaskOrganizer.setTaskSurfaceVisibility(
                pd.dragSession.hideDragSourceTaskId,
                false, /* visible */
            )
        }
        pd.setWindowVisibility(View.VISIBLE)
    }

    override fun onDragEntered(event: DragEvent) {
        pd.dragLayout.show()
    }

    override fun onDragLocation(event: DragEvent) {
        pd.dragLayout.update(event)
    }

    override fun onDrop(event: DragEvent): Boolean {
        pd.dragLayout.update(event)
        pd.activeDragCount--
        return handleDrop(event, pd)
    }

    override fun onDragExited(event: DragEvent) {
        // Either one of DROP or EXITED will happen, and when EXITED we won't consume
        // the drag surface
        pd.dragLayout.hide(event, null)
    }

    override fun onDragEnded(event: DragEvent) {
        if (pd.dragLayout.hasDropped()) {
            logger.logDrop()
        } else {
            if (pd.dragSession.hideDragSourceTaskId != -1) {
                ProtoLog.v(
                    ShellProtoLogGroup.WM_SHELL_DRAG_AND_DROP,
                    "Re-showing task surface: taskId=%d",
                    pd.dragSession.hideDragSourceTaskId,
                )
                shellTaskOrganizer.setTaskSurfaceVisibility(
                    pd.dragSession.hideDragSourceTaskId,
                    true, /* visible */
                )
            }
            pd.activeDragCount--
            pd.dragLayout.hide(
                event,
                Runnable {
                    if (pd.activeDragCount == 0) {
                        // Hide the window if another drag hasn't been started while animating
                        // the drag-end
                        pd.setWindowVisibility(View.INVISIBLE)
                    }
                },
            )
        }
        logger.logEnd()
    }

    /** Handles dropping on the drop target. */
    private fun handleDrop(event: DragEvent, pd: DragAndDropController.PerDisplay): Boolean {
        val dragSurface = event.getDragSurface()
        // Find the token of the task to hide as a part of entering split
        var hideTaskToken: WindowContainerToken? = null
        if (pd.dragSession.hideDragSourceTaskId != -1) {
            val info: ActivityManager.RunningTaskInfo? =
                shellTaskOrganizer.getRunningTaskInfo(pd.dragSession.hideDragSourceTaskId)
            if (info != null) {
                hideTaskToken = info.token
            }
        }
        return pd.dragLayout.drop(
            event,
            dragSurface,
            hideTaskToken,
            Runnable {
                if (pd.activeDragCount == 0) {
                    // Hide the window if another drag hasn't been started while animating the drop
                    pd.setWindowVisibility(View.INVISIBLE)
                }
            },
        )
    }
}
