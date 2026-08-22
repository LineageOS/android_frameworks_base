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

package com.android.systemui.usb

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbAuthorizationStatus
import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.DialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.SystemUIDialogManager
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.mock
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq

@RunWith(AndroidTestingRunner::class)
@TestableLooper.RunWithLooper
@SmallTest
class UsbAuthorizationActivityTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createEmptyComposeRule()

    private var realInstrumentation: Instrumentation? = null

    @get:Rule
    val captureInstrumentationRule = TestRule { base, _ ->
        realInstrumentation = InstrumentationRegistry.getInstrumentation()
        base
    }

    @Mock private lateinit var mockHelperFactory: UsbAuthorizationHelper.Factory
    @Mock private lateinit var mockHelper: UsbAuthorizationHelper
    @Mock private lateinit var mockDialogFactory: SystemUIDialogFactory

    @Mock private lateinit var mockDialogManager: SystemUIDialogManager
    @Mock private lateinit var mockDismissReceiverFactory: SystemUIDialog.DismissReceiver.Factory
    @Mock
    private lateinit var mockDialogTransitionAnimator:
        com.android.systemui.animation.DialogTransitionAnimator
    @Mock private lateinit var mockBlurInteractor: WindowRootViewBlurInteractor

    @Mock private lateinit var usbDevice1: UsbDevice
    @Mock private lateinit var usbDevice2: UsbDevice

    private lateinit var scenario: ActivityScenario<UsbAuthorizationActivityTestable>

    class UsbAuthorizationActivityTestable :
        UsbAuthorizationActivity(companionHelperFactory, companionDialogFactory)

    companion object {
        lateinit var companionHelperFactory: UsbAuthorizationHelper.Factory
        lateinit var companionDialogFactory: SystemUIDialogFactory
    }

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        realInstrumentation?.let {
            InstrumentationRegistry.registerInstance(it, InstrumentationRegistry.getArguments())
        }
        companionHelperFactory = mockHelperFactory
        companionDialogFactory = mockDialogFactory

        whenever(mockHelperFactory.create(any(), any())).thenReturn(mockHelper)

        whenever(usbDevice1.deviceName).thenReturn("/dev/bus/usb/001/001")
        whenever(usbDevice1.productName).thenReturn("Mouse")
        whenever(usbDevice2.deviceName).thenReturn("/dev/bus/usb/001/002")
        whenever(usbDevice2.productName).thenReturn("Keyboard")

        whenever(mockHelper.devices).thenReturn(listOf(usbDevice1))
        whenever(mockHelper.getDeviceDescription(usbDevice1))
            .thenReturn(DeviceDescription(UsbIconType.MOUSE, R.string.usb_known_interface_mouse))
        whenever(mockHelper.getDeviceDescription(usbDevice2))
            .thenReturn(
                DeviceDescription(UsbIconType.KEYBOARD, R.string.usb_known_interface_keyboard)
            )
        whenever(mockHelper.getProductNameString(usbDevice1)).thenReturn("Mock Mouse")
        whenever(mockHelper.getProductNameString(usbDevice2)).thenReturn("Mock Keyboard")
        whenever(mockHelper.isUntrusted).thenReturn(false)
        whenever(mockHelper.title).thenReturn("Test Title")
        whenever(mockHelper.message).thenReturn("Test Message")

        whenever(mockDialogFactory.create(any(), any(), any(), any(), any(), any())).thenAnswer {
            invocation ->
            val context = invocation.getArgument<Context>(0)
            val theme = invocation.getArgument<Int>(1)
            val dismissOnDeviceLock = invocation.getArgument<Boolean>(2)
            val refreshBackgroundOnThemeChange = invocation.getArgument<Boolean>(3)
            val delegate = invocation.getArgument<DialogDelegate<SystemUIDialog>>(4)
            val isTransient = invocation.getArgument<Boolean>(5)

            SystemUIDialog(
                context,
                theme,
                dismissOnDeviceLock,
                refreshBackgroundOnThemeChange,
                mockDialogManager,
                mockDismissReceiverFactory,
                mockDialogTransitionAnimator,
                mockBlurInteractor,
                delegate,
                true,
                isTransient,
                true,
            )
        }
    }

    @After
    fun tearDown() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    private fun startActivity(
        intent: Intent = Intent(context, UsbAuthorizationActivityTestable::class.java)
    ) {
        scenario = ActivityScenario.launch(intent)
    }

    @Test
    fun testDialogRendersCorrectly() {
        startActivity()

        composeTestRule.onNodeWithText("Test Title").assertIsDisplayed()
        composeTestRule.onNodeWithText("Test Message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mock Mouse").assertIsDisplayed()
    }

    @Test
    fun testDialogRendersUntrustedTextCorrectly() {
        whenever(mockHelper.isUntrusted).thenReturn(true)
        startActivity()

        val untrustedText = context.getString(R.string.usb_untrusted_info_single)
        composeTestRule.onNodeWithText(untrustedText).assertIsDisplayed()

        whenever(mockHelper.devices).thenReturn(listOf(usbDevice1, usbDevice2))
        scenario.onActivity { activity ->
            (activity as? UsbAuthorizationActivityTestable)?.updateAlert()
        }

        val untrustedMultiple = context.getString(R.string.usb_untrusted_info_multi)
        composeTestRule.onNodeWithText(untrustedMultiple).assertIsDisplayed()
    }

    @Test
    fun testClickAllow_triggersAuthorizedAndFinishes() {
        startActivity()

        val allowText = context.getString(R.string.usb_authorization_allow)
        composeTestRule.onNodeWithText(allowText).performClick()

        verify(mockHelper).sendResponse(UsbAuthorizationStatus.AUTHORIZED)

        scenario.onActivity { activity -> assertTrue(activity.isFinishing) }
    }

    @Test
    fun testClickDeny_triggersDeniedAndFinishes() {
        startActivity()

        val denyText = context.getString(R.string.usb_authorization_deny)
        composeTestRule.onNodeWithText(denyText).performClick()

        verify(mockHelper).sendResponse(UsbAuthorizationStatus.DENIED)

        scenario.onActivity { activity -> assertTrue(activity.isFinishing) }
    }

    @Test
    fun testMultipleDevices_scrollingWorks() {
        val devices =
            (1..10).map { id ->
                val dev = mock<UsbDevice>()
                whenever(dev.deviceName).thenReturn("/dev/bus/usb/001/$id")
                whenever(dev.productName).thenReturn("Device $id")
                dev
            }
        whenever(mockHelper.devices).thenReturn(devices)
        devices.forEachIndexed { index, dev ->
            val id = index + 1
            whenever(mockHelper.getDeviceDescription(dev))
                .thenReturn(
                    DeviceDescription(UsbIconType.GENERIC_USB, R.string.usb_known_interface_generic)
                )
            whenever(mockHelper.getProductNameString(dev)).thenReturn("Device $id")
        }

        startActivity()

        composeTestRule.onNodeWithText("Device 1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Device 10").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testRecreate_savesAndRestoresState() {
        startActivity()

        verify(mockHelper).newDeviceIntent(any())
        verify(mockHelper, never()).restoreState(any())

        scenario.recreate()

        val bundleCaptor = argumentCaptor<Bundle>()
        verify(mockHelper).saveState(bundleCaptor.capture())
        verify(mockHelper).restoreState(eq(bundleCaptor.firstValue))

        // Verify no response was sent during recreate
        verify(mockHelper, never()).sendResponse(any())

        scenario.onActivity { activity -> assertFalse(activity.isFinishing) }
    }
}
