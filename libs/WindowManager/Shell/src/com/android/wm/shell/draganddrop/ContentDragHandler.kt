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

import android.view.DragEvent

/**
 * Drag handler used when content (e.g. text, image) is being dragged. Content drags are handled by
 * whatever window they're on (e.g. drag text from app A to app B). SystemUI doesn't display drop
 * zones in response to this sort of drag, so this handler is mostly a no-op.
 */
class ContentDragHandler(val pd: DragAndDropController.PerDisplay) : DragHandler {

    override fun onDragStart(event: DragEvent) {}

    override fun onDragEntered(event: DragEvent) {}

    override fun onDragLocation(event: DragEvent) {}

    override fun onDrop(event: DragEvent): Boolean {
        return false
    }

    override fun onDragExited(event: DragEvent) {}

    override fun onDragEnded(event: DragEvent) {
        pd.activeDragCount--
    }
}
