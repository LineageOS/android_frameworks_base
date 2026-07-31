/*
 * Copyright (C) 2023 The Android Open Source Project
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
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.graphics.SfVsyncFrameCallbackProvider
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.MagnificationPanel.MagnificationSize
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.utils.windowmanager.WindowManagerProvider
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.eq

/** Tests [MagnificationPanelController]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class MagnificationPanelControllerTest : SysuiTestCase() {

    private lateinit var magnificationPanelController: MagnificationPanelController
    private lateinit var panelCallback: MagnificationPanelCallback

    @Mock private lateinit var panelControllerCallback: MagnificationPanelController.Callback

    @Mock private lateinit var magnificationPanel: MagnificationPanel

    @Mock private lateinit var sfVsyncFrameProvider: SfVsyncFrameCallbackProvider

    @Mock private lateinit var secureSettings: SecureSettings

    @Mock private lateinit var windowManagerProvider: WindowManagerProvider

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        magnificationPanelController =
            MagnificationPanelController(
                context,
                sfVsyncFrameProvider,
                panelControllerCallback,
                secureSettings,
                windowManagerProvider,
                magnificationPanel,
                /* accessibilityLogger= */ null,
            )
        panelCallback = magnificationPanelController.getPanelCallback()
    }

    @After
    fun tearDown() {
        magnificationPanelController.closePanel()
    }

    @Test
    fun testShowPanel() {
        magnificationPanelController.togglePanelVisibility()

        verify(magnificationPanel).togglePanelVisibility()
    }

    @Test
    fun testHidePanel() {
        magnificationPanelController.closePanel()

        verify(magnificationPanel).hidePanel()
    }

    @Test
    fun testSetMagnificationScale() {
        val scale = 3.0f
        magnificationPanelController.setMagnificationScale(scale)

        verify(magnificationPanel).setMagnificationScale(eq(scale))
    }

    @Test
    fun testOnConfigurationChanged_notifyPanel() {
        magnificationPanelController.onConfigurationChanged(ActivityInfo.CONFIG_DENSITY)

        verify(magnificationPanel).onConfigurationChanged(ActivityInfo.CONFIG_DENSITY)
    }

    @Test
    fun testPanelOnSetDiagonalScrolling_delegateToCallback() {
        val enable = true
        panelCallback.onSetDiagonalScrolling(enable)

        verify(panelControllerCallback).onSetDiagonalScrolling(eq(context.displayId), eq(enable))
    }

    @Test
    fun testPanelOnModeSwitch_delegateToCallback() {
        val newMode = ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        panelCallback.onModeSwitch(newMode)

        verify(panelControllerCallback).onModeSwitch(eq(context.displayId), eq(newMode))
    }

    @Test
    fun testPanelOnPanelVisibilityChanged_delegateToCallback() {
        val shown = true
        panelCallback.onPanelVisibilityChanged(shown)

        verify(panelControllerCallback).onPanelVisibilityChanged(eq(context.displayId), eq(shown))
    }

    @Test
    fun testPanelOnSetMagnifierSize_delegateToCallback() {
        @MagnificationSize val index = MagnificationSize.SMALL
        panelCallback.onSetMagnifierSize(index)

        verify(panelControllerCallback).onSetMagnifierSize(eq(context.displayId), eq(index))
    }

    @Test
    fun testPanelOnEditMagnifierSizeMode_delegateToCallback() {
        val enable = true
        panelCallback.onEditMagnifierSizeMode(enable)

        verify(panelControllerCallback).onEditMagnifierSizeMode(eq(context.displayId), eq(enable))
    }

    @Test
    fun testPanelOnMagnifierScale_delegateToCallback() {
        val scale = 3.0f
        val updatePersistence = true
        panelCallback.onMagnifierScale(scale, updatePersistence)

        verify(panelControllerCallback)
            .onMagnifierScale(eq(context.displayId), eq(scale), eq(updatePersistence))
    }
}
