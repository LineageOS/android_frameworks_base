/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.accessibility

import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.testing.TestableLooper
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.util.mockito.whenever
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.spy

/** Tests [MagnificationPanelButtonController]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class MagnificationPanelButtonControllerTest : SysuiTestCase() {

    @Mock private lateinit var displayManager: DisplayManager
    @Mock private lateinit var listener: MagnificationPanelButton.ClickListener

    private lateinit var supplier: FakeButtonSupplier
    private lateinit var button: MagnificationPanelButton
    private lateinit var controller: MagnificationPanelButtonController
    private lateinit var spyView: View

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        val display =
            context
                .getSystemService(DisplayManager::class.java)!!
                .getDisplay(Display.DEFAULT_DISPLAY)
        whenever(displayManager.getDisplay(anyInt())).thenReturn(display)

        supplier = FakeButtonSupplier(displayManager)
        controller = MagnificationPanelButtonController(supplier)
        controller.setClickListenerDelegate(listener)
        val wm = context.getSystemService(WindowManager::class.java)!!
        button = spy(MagnificationPanelButton(context, wm, controller))
        spyView = spy(View(context))
    }

    @After
    fun tearDown() {
        controller.removeButton(Display.DEFAULT_DISPLAY)
    }

    @Test
    fun testShowButton() {
        controller.showButton(
            Display.DEFAULT_DISPLAY,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        verify(button).showButton(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW)
    }

    @Test
    fun testRemoveButton() {
        controller.showButton(
            Display.DEFAULT_DISPLAY,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        controller.removeButton(Display.DEFAULT_DISPLAY)

        verify(button).removeButton()
    }

    @Test
    fun testControllerOnConfigurationChanged_notifyShowingButton() {
        controller.showButton(
            Display.DEFAULT_DISPLAY,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        controller.onConfigurationChanged(ActivityInfo.CONFIG_DENSITY)

        verify(button).onConfigurationChanged(ActivityInfo.CONFIG_DENSITY)
    }

    @Test
    fun testOnButtonClick_showFullscreenModeButton_invokeListener() {
        controller.showButton(
            Display.DEFAULT_DISPLAY,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )

        button.onSingleTap(spyView)

        verify(listener).onClick(context.displayId)
    }

    @Test
    fun testOnDisplayRemoved_instancesAreRemovedFromSupplier() {
        val originalCachedItemsSize = supplier.size
        val testDisplayId2 = 200
        val testDisplayId3 = 300
        // Make the button supplier add 2 new instance entries.
        controller.removeButton(testDisplayId2)
        controller.removeButton(testDisplayId3)
        // When displays are removed, the related instance caches should be removed too.
        controller.onDisplayRemoved(testDisplayId2)
        controller.onDisplayRemoved(testDisplayId3)
        assertThat(supplier.size).isEqualTo(originalCachedItemsSize)
    }

    private inner class FakeButtonSupplier(displayManager: DisplayManager) :
        DisplayIdIndexSupplier<MagnificationPanelButton>(displayManager) {

        override fun createInstance(display: Display): MagnificationPanelButton {
            return button
        }
    }
}
