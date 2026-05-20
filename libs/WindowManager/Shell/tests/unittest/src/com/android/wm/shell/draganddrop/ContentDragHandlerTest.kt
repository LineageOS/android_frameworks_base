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

import android.content.Context
import android.view.DragEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.draganddrop.DragAndDropController.PerDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class ContentDragHandlerTest : ShellTestCase() {
    private val context = mock<Context>()
    private val windowManager = mock<WindowManager>()
    private val rootView = mock<FrameLayout>()
    private val dragLayout = mock<DragLayoutProvider>()

    private lateinit var perDisplay: PerDisplay
    private lateinit var dragHandler: ContentDragHandler

    @Before
    fun setUp() {
        perDisplay = PerDisplay(0, context, windowManager, rootView, dragLayout)
        dragHandler = ContentDragHandler(perDisplay)
    }

    @Test
    fun onDrop_returnsFalse() {
        val dragEvent = mock<DragEvent>()
        val result = dragHandler.onDrop(dragEvent)

        assertFalse(result)
    }

    @Test
    fun onDragEnded_decrementsActiveDragCount() {
        val dragEvent = mock<DragEvent>()
        perDisplay.activeDragCount = 2

        dragHandler.onDragEnded(dragEvent)

        assertEquals(1, perDisplay.activeDragCount)
    }
}
