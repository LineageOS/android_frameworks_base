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

import android.app.ActivityTaskManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.hardware.display.DisplayManager
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.Display
import android.view.DragEvent
import android.view.SurfaceControl
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.logging.InstanceId
import com.android.launcher3.icons.IconProvider
import com.android.wm.shell.Flags.FLAG_ENABLE_APP_BUBBLE_DRAG_MIME_VALIDATION
import com.android.wm.shell.bubbles.bar.DragToBubbleController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.shared.draganddrop.DragAndDropConstants.EXTRA_SHORTCUT_INFO
import com.android.wm.shell.splitscreen.SplitScreenController
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests for [DragLayout].
 *
 * Usage:
 * - Host-side: atest WMShellRobolectricTests:DragLayoutTest
 * - On-device: atest WMShellMultivalentTestsOnDevice:DragLayoutTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class DragLayoutTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var context: Context
    private val statusBarManager = mock<StatusBarManager>()
    private val splitScreenController = mock<SplitScreenController>()
    private val dragToBubbleController = mock<DragToBubbleController>()
    private val iconProvider = mock<IconProvider>()
    private val activityTaskManager = mock<ActivityTaskManager>()
    private val displayLayout = mock<DisplayLayout>()
    private val loggerSessionId = mock<InstanceId>()
    private val dragEvent = mock<DragEvent>()
    private val dragSurface = SurfaceControl.Builder().setName("TestDragSurface").build()
    private val shortcutInfo = mock<ShortcutInfo>()
    private val pendingIntent = mock<PendingIntent>()
    private val userHandle = mock<UserHandle>()

    private lateinit var dragLayout: DragLayout

    @Before
    fun setUp() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val displayManager = baseContext.getSystemService(DisplayManager::class.java)
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val displayContext = baseContext.createDisplayContext(display)
        context = spy(displayContext)
        context.stub {
            on { getSystemService(StatusBarManager::class.java) } doReturn statusBarManager
            on { getSystemService(Context.STATUS_BAR_SERVICE) } doReturn statusBarManager
        }
        dragLayout =
            DragLayout(context, splitScreenController, dragToBubbleController, iconProvider)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_BUBBLE_DRAG_MIME_VALIDATION)
    fun drop_withMimeValidationEnabled_shortcutMime_extractsShortcut() {
        prepareDragSession(ClipDescription.MIMETYPE_APPLICATION_SHORTCUT)
        dragOverBubbleBar()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            dragLayout.drop(dragEvent, dragSurface, null, null)
        }

        verify(dragToBubbleController).onItemDropped(shortcutInfo)
        verify(dragToBubbleController, never()).onItemDropped(any<PendingIntent>(), any())
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_BUBBLE_DRAG_MIME_VALIDATION)
    fun drop_withMimeValidationEnabled_activityMime_ignoresShortcut_fallsBackToIntent() {
        prepareDragSession(ClipDescription.MIMETYPE_APPLICATION_ACTIVITY)
        dragOverBubbleBar()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            dragLayout.drop(dragEvent, dragSurface, null, null)
        }

        verify(dragToBubbleController, never()).onItemDropped(any<ShortcutInfo>())
        verify(dragToBubbleController).onItemDropped(pendingIntent, userHandle)
    }

    @Test
    @DisableFlags(FLAG_ENABLE_APP_BUBBLE_DRAG_MIME_VALIDATION)
    fun drop_withMimeValidationDisabled_activityMime_stillExtractsShortcut() {
        prepareDragSession(ClipDescription.MIMETYPE_APPLICATION_ACTIVITY)
        dragOverBubbleBar()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            dragLayout.drop(dragEvent, dragSurface, null, null)
        }

        verify(dragToBubbleController).onItemDropped(shortcutInfo)
        verify(dragToBubbleController, never()).onItemDropped(any<PendingIntent>(), any())
    }

    private fun prepareDragSession(mimeType: String) {
        val appData = Intent()
        appData.putExtra(EXTRA_SHORTCUT_INFO, shortcutInfo)
        appData.putExtra(Intent.EXTRA_USER, userHandle)
        appData.putExtra(ClipDescription.EXTRA_PENDING_INTENT, pendingIntent)

        val clipDescription = ClipDescription("Drag Description", arrayOf(mimeType))
        val item = ClipData.Item(appData)
        val clipData = ClipData(clipDescription, item)

        val dragSession = DragSession(activityTaskManager, displayLayout, clipData, 0)
        dragSession.initialize(true /* skipUpdateRunningTask */)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            dragLayout.prepare(dragSession, loggerSessionId)
        }
    }

    private fun dragOverBubbleBar() {
        dragToBubbleController.stub { on { onDragUpdate(any(), any()) } doReturn true }
        dragEvent.stub {
            on { x } doReturn 100f
            on { y } doReturn 100f
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { dragLayout.update(dragEvent) }
    }
}
