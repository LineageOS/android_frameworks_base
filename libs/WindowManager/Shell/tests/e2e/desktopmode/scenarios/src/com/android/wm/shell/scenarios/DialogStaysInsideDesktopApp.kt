/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.scenarios

import android.Manifest
import android.app.Instrumentation
import android.tools.Rotation
import android.tools.traces.component.ComponentNameMatcher
import android.tools.traces.parsers.WindowManagerStateHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.server.wm.flicker.helpers.DesktopModeAppHelper
import com.android.server.wm.flicker.helpers.NotificationAppHelper
import com.android.server.wm.flicker.helpers.ShareAppHelper
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Test

/**
 * Base scenario test to test if the desktop app is moving, the system and app dialogs stay inside
 * the parent app in Desktop Mode.
 */
@Ignore("Test Base Class")
abstract class DialogStaysInsideDesktopApp(val rotation: Rotation = Rotation.ROTATION_0) :
    TestScenarioBase(rotation) {

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    private val wmHelper = WindowManagerStateHelper(instrumentation)
    private val device = UiDevice.getInstance(instrumentation)
    private val shareAppHelper = ShareAppHelper(instrumentation)
    val shareDesktopAppHelper = DesktopModeAppHelper(shareAppHelper)
    private val notificationAppHelper = NotificationAppHelper(instrumentation)
    val notificationDesktopAppHelper = DesktopModeAppHelper(notificationAppHelper)

    @Before
    fun setup() {
        shareAppHelper.launchViaIntent(wmHelper)
        shareDesktopAppHelper.enterDesktopMode(wmHelper, device)
    }

    @Test
    open fun triggerAppDialogAndDrag() {
        shareAppHelper.clickShareText(device)
        wmHelper
            .StateSyncBuilder()
            .withWindowSurfaceAppeared(ComponentNameMatcher.SHARE_CHOOSER_ACTIVITY)
            .waitForAndVerify()
        shareDesktopAppHelper.dragToSnapResizeRegion(
            wmHelper,
            device,
            instrumentation.context,
            isLeft = true,
        )
    }

    @Test
    open fun triggerSystemDialogAndDrag() {
        // Exit share app launched in setup to avoid interference
        shareDesktopAppHelper.exit(wmHelper)
        shareAppHelper.exit(wmHelper)

        // Revoke permission to ensure the dialog is triggered
        instrumentation.uiAutomation.revokeRuntimePermission(
            notificationAppHelper.packageName,
            Manifest.permission.POST_NOTIFICATIONS,
        )

        // Launch NotificationActivity and enter desktop mode
        notificationAppHelper.launchViaIntent(wmHelper)
        notificationDesktopAppHelper.enterDesktopMode(wmHelper, device)

        // The permission dialog should be triggered automatically on launch of NotificationActivity
        wmHelper
            .StateSyncBuilder()
            .withWindowSurfaceAppeared(ComponentNameMatcher.PERMISSION_DIALOG_ACTIVITY)
            .waitForAndVerify()

        // Drag the app window
        notificationDesktopAppHelper.dragToSnapResizeRegion(
            wmHelper,
            device,
            instrumentation.context,
            isLeft = true,
        )
    }

    @After
    fun teardown() {
        shareDesktopAppHelper.exit(wmHelper)
        notificationDesktopAppHelper.exit(wmHelper)
    }
}
