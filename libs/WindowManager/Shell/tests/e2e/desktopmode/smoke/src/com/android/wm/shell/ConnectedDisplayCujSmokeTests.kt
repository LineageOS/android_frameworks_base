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

package com.android.wm.shell

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM
import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.app.WindowConfiguration.windowingModeToString
import android.content.Intent
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.hardware.display.DisplayTopology
import android.os.Bundle
import android.platform.helpers.SysuiRestarter
import android.platform.test.annotations.Presubmit
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.platform.test.rule.ScreenRecordRule
import android.platform.test.rule.SettingOverrideRule
import android.platform.uiautomatorhelpers.BetterSwipe
import android.platform.uiautomatorhelpers.DeviceHelpers
import android.platform.uiautomatorhelpers.DeviceHelpers.assertInvisible
import android.platform.uiautomatorhelpers.DeviceHelpers.assertVisible
import android.platform.uiautomatorhelpers.DurationUtils.platformAdjust
import android.platform.uiautomatorhelpers.WaitUtils
import android.provider.Settings
import android.tools.NavBar
import android.tools.Rotation
import android.tools.device.apphelpers.BrowserAppHelper
import android.tools.device.apphelpers.ClockAppHelper
import android.tools.device.apphelpers.StandardAppHelper
import android.tools.helpers.RecentTasksUtils
import android.tools.helpers.SYSTEMUI_PACKAGE
import android.tools.traces.component.ComponentNameMatcher
import android.tools.traces.component.IComponentNameMatcher
import android.tools.traces.parsers.WindowManagerStateHelper
import android.util.Log
import android.view.Display.DEFAULT_DISPLAY
import android.view.DisplayInfo
import android.view.KeyEvent
import androidx.test.filters.RequiresDevice
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.android.launcher3.tapl.LauncherInstrumentation
import com.android.launcher3.tapl.TestHelpers
import com.android.server.wm.flicker.helpers.KeyEventHelper
import com.android.settings.flags.Flags as SettingsFlags
import com.android.window.flags.Flags
import com.android.wm.shell.flicker.utils.SplitScreenUtils.withSplitScreenComplete
import com.android.wm.shell.shared.desktopmode.DesktopState
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.BlockJUnit4ClassRunner
import platform.test.desktop.DesktopMouseTestRule
import platform.test.desktop.LogicalDisplayPointPx
import platform.test.desktop.SimulatedConnectedDisplayTestRule

// TODO(b/416608975) - Move the utility methods to shared library or/and utilize existing library (
// e.g., sysui-tapl).
// TODO(b/416610249) - Support all form-factors
// TODO(b/418620154) - Use test apps instead of real apps.
// TODO(b/439962697) - Remove @RequiresDevice once cf phone supports desktop mode.
/** Tests to verify the smoke test scenario defined in go/cd-smoke. */
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_DESKTOP_WINDOWING_MODE)
@RunWith(BlockJUnit4ClassRunner::class)
@Presubmit
class ConnectedDisplayCujSmokeTests {

    private val context = instrumentation.targetContext
    private val tapl = LauncherInstrumentation()
    private val browserApp = BrowserAppHelper(instrumentation)
    private val clockApp = ClockAppHelper(instrumentation)
    private val desktopState = DesktopState.fromContext(context)
    private val canEnterExtended = desktopState.isDesktopModeSupportedOnDisplay(DEFAULT_DISPLAY)
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val activityManager = context.getSystemService(ActivityManager::class.java)

    @get:Rule(order = 0) val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    // This rule must have higher priority than other setup-related rules to skip certain tests on
    // the unsupported device as soon as possible.
    @get:Rule(order = 1) val desktopDeviceTypeRule = DesktopDeviceTypeRule()

    @get:Rule(order = 2)
    val screenRecordRule = ScreenRecordRule(/* keepTestLevelRecordingOnSuccess= */ false)

    @get:Rule(order = 3)
    val testSetupRule = Utils.testSetupRuleFunctional(NavBar.MODE_GESTURAL, Rotation.ROTATION_0)

    @get:Rule(order = 4)
    val includeDefaultDisplayInTopologyRule =
        SettingOverrideRule(Settings.Secure.INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY, "1")

    @get:Rule(order = 5) val connectedDisplayRule = SimulatedConnectedDisplayTestRule()

    @get:Rule(order = 6) val desktopMouseRule = DesktopMouseTestRule(/* deferSetup= */ true)

    @Before
    fun setup() {
        Assume.assumeTrue(desktopState.canEnterDesktopMode)

        Utils.clearAllRememberedDesktopBounds()
        browserApp.clearStorage()

        // Ensure rotation in launcher.
        tapl.launcherProcessInfo.setEnableRotation(true)
        tapl.setExpectedRotation(Rotation.ROTATION_0.value)

        // Ensure launcher is visible.
        device.pressHome()
        instrumentation.waitForIdleSync()
        By.pkg(device.launcherPackageName).depth(0).assertVisible()

        // Ensure the transient taskbar is disabled.
        tapl.launcherProcessInfo.enableTransientTaskbar(false)

        // Ensure all transitions are completed before running a test.
        wmHelper.StateSyncBuilder().withAppTransitionIdle().waitForAndVerify()
    }

    fun cuj1() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()
        desktopMouseRule.setupMouse()

        // Open settings.
        context.startActivity(
            Intent(Settings.ACTION_SETTINGS)
                .addCategory(Intent.CATEGORY_DEFAULT)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            createActivityOptions(DEFAULT_DISPLAY),
        )

        // Reset topology.
        resetTopology(externalDisplayId)

        // Navigate to display topology settings in Settings app
        if (shouldShowTopLevelDeviceCategory()) {
            DeviceHelpers.waitForObj(By.text(DEVICE_TEXT), timeout = UIAUTOMATOR_TIMEOUT) {
                    "Can't find a device on setting"
                }
                .click()
            DeviceHelpers.waitForObj(By.text(DISPLAY_TEXT), timeout = UIAUTOMATOR_TIMEOUT) {
                    "Can't find a display on setting"
                }
                .click()

            // The new external display section is a list of available external displays.
            val externalDisplay = displayManager.getDisplay(externalDisplayId)
            DeviceHelpers.waitForObj(By.text(externalDisplay.name), timeout = UIAUTOMATOR_TIMEOUT) {
                    "Can't find an external display on setting"
                }
                .click()
        } else {
            DeviceHelpers.waitForObj(
                    By.text(CONNECTED_DEVICES_TEXT),
                    timeout = UIAUTOMATOR_TIMEOUT,
                ) {
                    "Can't find a connected device on setting"
                }
                .click()
            DeviceHelpers.waitForObj(
                    By.text(EXTERNAL_DISPLAY_TEXT),
                    timeout = UIAUTOMATOR_TIMEOUT,
                ) {
                    "Can't find an external display on setting"
                }
                .click()
        }

        // Modify the topology.
        val paneObject =
            DeviceHelpers.waitForObj(
                By.res(SETTINGS_PACKAGE, DISPLAY_TOPOLOGY_PANE_CONTENT_RES_ID),
                timeout = UIAUTOMATOR_TIMEOUT,
            ) {
                "Can't find a display panel on setting"
            }

        val displayObjectToMove = paneObject.children.minByOrNull { it.visibleBounds.top }!!
        val originalTopology = displayManager.displayTopology
        BetterSwipe.swipe(
            start =
                PointF(
                    displayObjectToMove.visibleBounds.exactCenterX(),
                    displayObjectToMove.visibleBounds.exactCenterY(),
                ),
            end =
                PointF(
                    displayObjectToMove.visibleBounds.exactCenterX(),
                    paneObject.visibleBounds.bottom.toFloat() - 1f,
                ),
        )
        WaitUtils.ensureThat("Display topology changed", timeout = UIAUTOMATOR_TIMEOUT) {
            originalTopology != displayManager.displayTopology
        }

        // Ensure a cursor moves between displays.
        desktopMouseRule.move(
            LogicalDisplayPointPx(
                externalDisplayId,
                device.getDisplayWidth(externalDisplayId) / 2,
                device.getDisplayHeight(externalDisplayId) / 2,
            )
        )
        desktopMouseRule.move(
            LogicalDisplayPointPx(
                DEFAULT_DISPLAY,
                device.getDisplayWidth(DEFAULT_DISPLAY) / 2,
                device.getDisplayHeight(DEFAULT_DISPLAY) / 2,
            )
        )
    }

    // Extended: When a device is connected to ext.display, the user can change topology in Settings
    // > Connected devices > Connected Display
    @Test
    @ExtendedOnly
    fun cuj1e() {
        cuj1()
    }

    // Projected: When a device is connected to ext.display, the user can change topology in
    // Settings > Connected devices > Connected Display
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj1p() {
        cuj1()
    }

    // Extended: When an ext. display is connected, Taskbar shows on both displays
    @Test
    @ExtendedOnly
    fun cuj2e() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        assertTaskbarVisible(DEFAULT_DISPLAY)
        assertTaskbarVisible(externalDisplayId)
    }

    // Extended: When an ext. display is connected, apps can be opened via Taskbar or All Apps on
    // the external monitor and they default to Desktop Windowing mode
    @Test
    @ExtendedOnly
    fun cuj3e() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        launchAppFromTaskbar(externalDisplayId, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        browserApp.closePopupsIfNeeded(device)

        launchAppFromAllApps(externalDisplayId, clockApp)
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
    }

    // Projected: When an ext. display is connected, apps can be opened via Taskbar or All Apps on
    // the external monitor and they default to Desktop Windowing mode
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj3p() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        launchAppFromTaskbar(externalDisplayId, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        browserApp.closePopupsIfNeeded(device)

        launchAppFromAllApps(externalDisplayId, clockApp)
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
    }

    // Projected: When a phone / foldable is connected to a display, the phone / foldable state
    // remains unchanged and a blank desktop session starts on the external monitor
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj4p() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        assertTaskbarInvisible(DEFAULT_DISPLAY)
        assertTaskbarVisible(externalDisplayId)
        // Check that no task but fullscreen Launcher is visible on the external display.
        verifyActivityState(
            ComponentNameMatcher(device.launcherPackageName, className = ""),
            WINDOWING_MODE_FULLSCREEN,
            externalDisplayId,
            visible = true,
        )
    }

    // Extended: All apps can be invoked on either display at any time, but will only ever be shown
    // on one
    @Test
    @ExtendedOnly
    fun cuj5e() {
        // Specify launch windowing mode as desktop-first state is undefined here.
        context.startActivity(
            browserApp.openAppIntent,
            createActivityOptions(DEFAULT_DISPLAY, WINDOWING_MODE_FULLSCREEN),
        )
        verifyActivityState(browserApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)
        browserApp.closePopupsIfNeeded(device)
        verifyTaskCount(browserApp, expectedCount = 1)

        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        launchAppFromTaskbar(externalDisplayId, browserApp)
        // TODO(b/418620963) - Check the display id of the app window here.
        verifyTaskCount(browserApp, expectedCount = 1)
        browserApp.closePopupsIfNeeded(device)
    }

    // Projected: All apps can be invoked on either display at any time, but will only ever be shown
    // on one
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj5p() {
        launchAppFromAllApps(DEFAULT_DISPLAY, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)
        browserApp.closePopupsIfNeeded(device)
        verifyTaskCount(browserApp, expectedCount = 1)

        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        launchAppFromTaskbar(externalDisplayId, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        browserApp.closePopupsIfNeeded(device)
        verifyTaskCount(browserApp, expectedCount = 1)
    }

    fun cuj6() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()
        context.startActivity(clockApp.openAppIntent, createActivityOptions(externalDisplayId))
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)

        // Fullscreen via layout menu.
        if (Flags.enableConsolidatedWindowOptions()) {
            openMaximizeMenu(clockApp)
        } else {
            openAppHeaderMenuForTheApp(clockApp)
        }
        waitForSysUiObjectForTheApp(clockApp, FULLSCREEN_BUTTON_RES_ID).click()
        verifyActivityState(clockApp, WINDOWING_MODE_FULLSCREEN, externalDisplayId, visible = true)

        // Enter desktop via keyboard shortcut.
        val keyEventHelper = KeyEventHelper(instrumentation)
        keyEventHelper.press(
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
        )
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)

        // Enter split screen via layout menu.
        if (Flags.enableConsolidatedWindowOptions()) {
            openMaximizeMenu(clockApp)
        } else {
            openAppHeaderMenuForTheApp(clockApp)
        }
        waitForSysUiObjectForTheApp(clockApp, SPLIT_SCREEN_BUTTON_RES_ID).click()
        launchAppFromTaskbar(externalDisplayId, browserApp)
        wmHelper
            .StateSyncBuilder()
            .withSplitScreenComplete(clockApp, browserApp, externalDisplayId)
            .waitForAndVerify()
    }

    // Extended: All window modes are supported on the connected display, including split screen
    @Test
    @ExtendedOnly
    fun cuj6e() {
        cuj6()
    }

    // Projected: All window modes are supported on the connected display, including split screen
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj6p() {
        cuj6()
    }

    // Extended: Opening an app from a full screen view will switch back to the desktop session,
    // going to overview in this state will show the desktop view, with any full screen apps as
    // tiles to the left
    @Test
    @ExtendedOnly
    fun cuj7e() {
        // Specify launch windowing mode as desktop-first state is undefined here.
        context.startActivity(
            clockApp.openAppIntent,
            createActivityOptions(DEFAULT_DISPLAY, WINDOWING_MODE_FULLSCREEN),
        )
        verifyActivityState(clockApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)

        setupTestDisplayAndWaitForTransitions()

        // Start a freeform app.
        launchAppFromTaskbar(DEFAULT_DISPLAY, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, DEFAULT_DISPLAY, visible = true)
        browserApp.closePopupsIfNeeded(device)
        verifyActivityState(clockApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = false)

        // Open overview. If the device is not expected to have DesktopWallpaperActivity (i.e.,
        // `shouldShowHomeBehindDesktop` is true), we here use `tapl.workspace` because
        // `tapl.launchedAppState` expects any fullscreen app is visible and `tapl.workspace`
        // expects no fullscreen app is visible.
        val overview =
            if (desktopState.shouldShowHomeBehindDesktop(DEFAULT_DISPLAY)) {
                tapl.workspace.openOverviewFromActionPlusTabKeyboardShortcut()
            } else tapl.launchedAppState.switchToOverview()

        // Verify the overview has both the fullscreen app and the desktop.
        overview.flingBackward()
        assertTrue("Can't find a desktop overview item", overview.currentTask.isDesktop)
        overview.flingForward()
        assertOverviewItemVisible(clockApp, DEFAULT_DISPLAY)
    }

    // Projected: On the external display, opening an app from a full screen view will switch back
    // to the desktop session, going to overview in this state will show the desktop view, with any
    // full screen apps as tiles to the left
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj7p() {
        // Clear all tasks
        RecentTasksUtils.clearAllVisibleRecentTasks(instrumentation)

        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        // Start an app and make it fullscreen.
        context.startActivity(
            browserApp.openAppIntent,
            createActivityOptions(externalDisplayId, WINDOWING_MODE_FULLSCREEN),
        )
        verifyActivityState(
            browserApp,
            WINDOWING_MODE_FULLSCREEN,
            externalDisplayId,
            visible = true,
        )
        browserApp.closePopupsIfNeeded(device)

        // Start a freeform app. Specify launch windowing mode as by default an app opens in
        // fullscreen when another fullscreen app is on top even when desktop-first mode.
        context.startActivity(
            clockApp.openAppIntent,
            createActivityOptions(externalDisplayId, WINDOWING_MODE_FREEFORM),
        )
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        verifyActivityState(
            browserApp,
            WINDOWING_MODE_FULLSCREEN,
            externalDisplayId,
            visible = false,
        )

        // Verify the overview has both the fullscreen app and the desktop.
        // In projected mode, an external display's overview opens independently from the internal
        // display's one. So we here need to explicitly tap the recent button on the external
        // display.
        clickRecentsButton(externalDisplayId)
        assertOverviewDesktopItemVisible(externalDisplayId)
        assertOverviewItemVisible(browserApp, externalDisplayId)
    }

    // Extended: Desktop Windows can be dragged across displays using a cursor when external display
    // isn’t in fullscreen
    @Test
    @ExtendedOnly
    fun cuj8e() {
        val externalDisplayId = setupTestDisplayAndWaitForTransitions()
        desktopMouseRule.setupMouse()
        assertTaskbarVisible(DEFAULT_DISPLAY)

        launchAppFromAllApps(DEFAULT_DISPLAY, clockApp)
        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, DEFAULT_DISPLAY, visible = true)

        // Move the cursor to the caption.
        val captionBounds =
            checkNotNull(
                waitForSysUiObjectForTheApp(clockApp, OPEN_MENU_BUTTON_RES_ID).visibleBounds
            )
        desktopMouseRule.move(
            LogicalDisplayPointPx(DEFAULT_DISPLAY, captionBounds.centerX(), captionBounds.centerY())
        )

        // Drag the window to the external display.
        desktopMouseRule.startDrag()
        desktopMouseRule.move(
            LogicalDisplayPointPx(
                externalDisplayId,
                device.getDisplayWidth(externalDisplayId) / 2,
                device.getDisplayHeight(externalDisplayId) / 2,
            )
        )
        desktopMouseRule.stopDrag()
        wmHelper.StateSyncBuilder().withAppTransitionIdle().waitForAndVerify()

        verifyActivityState(clockApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
    }

    // Projected: If an app is open on a device, and selected on the other display on the taskbar,
    // it is moved across
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj9p() {
        browserApp.launchViaIntent()
        verifyActivityState(browserApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)
        browserApp.closePopupsIfNeeded(device)

        val externalDisplayId = setupTestDisplayAndWaitForTransitions()

        launchAppFromTaskbar(externalDisplayId, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        browserApp.closePopupsIfNeeded(device)

        launchAppFromAllApps(DEFAULT_DISPLAY, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)
        browserApp.closePopupsIfNeeded(device)
    }

    fun cuj10() {
        // Specify launch windowing mode as desktop-first state is undefined here.
        context.startActivity(
            clockApp.openAppIntent,
            createActivityOptions(DEFAULT_DISPLAY, WINDOWING_MODE_FULLSCREEN),
        )
        verifyActivityState(clockApp, WINDOWING_MODE_FULLSCREEN, DEFAULT_DISPLAY, visible = true)

        val externalDisplayId = setupTestDisplayAndWaitForTransitions()
        launchAppFromTaskbar(externalDisplayId, browserApp)
        verifyActivityState(browserApp, WINDOWING_MODE_FREEFORM, externalDisplayId, visible = true)
        browserApp.closePopupsIfNeeded(device)

        // Verify disconnecting a display doesn't crash.
        connectedDisplayRule.setupTestDisplays(0)
        // Disconnecting the external display may triggers transitions (e.g., display windowing mode
        // switch).
        wmHelper.StateSyncBuilder().withAppTransitionIdle(DEFAULT_DISPLAY).waitForAndVerify()
        instrumentation.waitForIdleSync()

        // Verify connecting the display doesn't crash.
        setupTestDisplayAndWaitForTransitions()
    }

    // Extended: Device state should be recoverable when connecting and disconnecting an
    // ext.display (i.e. does not crash)
    @Test
    @ExtendedOnly
    fun cuj10e() {
        cuj10()
    }

    // Projected: Device state should be recoverable when connecting and disconnecting an
    // ext.display (i.e. does not crash)
    @Test
    @ProjectedOnly
    @RequiresDevice
    fun cuj10p() {
        cuj10()
    }

    @After
    fun teardown() {
        activityManager.forceStopPackage(SETTINGS_PACKAGE)
        browserApp.exit(wmHelper)
        clockApp.exit(wmHelper)
        connectedDisplayRule.setupTestDisplays(0)
    }

    fun launchAppFromTaskbar(displayId: Int, appHelper: StandardAppHelper) {
        LauncherInstrumentation(displayId).launcherProcessInfo.showTaskbarIfHidden()
        assertTaskbarVisible(displayId)
        val selector = By.text(appHelper.appName).hasAncestor(taskbarSelector(displayId))
        val appName = appHelper.appName
        DeviceHelpers.waitForObj(selector, timeout = UIAUTOMATOR_TIMEOUT) {
                "Can't find an app icon of $appName on taskbar on display#$displayId"
            }
            .click()
    }

    fun openAllApps(displayId: Int) {
        if (!canEnterExtended && displayId == DEFAULT_DISPLAY) {
            val swipeY = device.getDisplayHeight(displayId) / 2f
            val swipeX = device.getDisplayWidth(displayId) / 2f
            BetterSwipe.swipe(
                start = PointF(swipeX, swipeY),
                end = PointF(swipeX, 0f),
                displayId = displayId,
            )
            instrumentation.uiAutomation.syncInputTransactions()
        } else {
            LauncherInstrumentation(displayId).launcherProcessInfo.showTaskbarIfHidden()
            assertTaskbarVisible(displayId)
            val taskbar =
                DeviceHelpers.waitForObj(
                    taskbarSelector(displayId),
                    timeout = UIAUTOMATOR_TIMEOUT,
                ) {
                    "Can't find a taskbar on display#$displayId"
                }
            taskbar.children.first().click()
        }
    }

    fun launchAppFromAllApps(displayId: Int, appHelper: StandardAppHelper) =
        launchAppFromAllApps(displayId, appHelper.appName)

    fun launchAppFromAllApps(displayId: Int, appName: String) {
        openAllApps(displayId)

        val appsListSelector = appsListSelector(displayId)
        val appsList = DeviceHelpers.waitForObj(appsListSelector, timeout = UIAUTOMATOR_TIMEOUT)

        // Wait for the All Apps list visible bounds to fully settle (stop moving) before clicking
        WaitUtils.waitForValueToSettle("All Apps list bounds") { appsList.visibleBounds }

        // Dismiss IME if it automatically opened and is blocking the click
        val imeShown =
            wmHelperQuick
                .StateSyncBuilder()
                .withImeShown(displayId)
                .add("imeHasHeight") { dump ->
                    val imeWindow = dump.wmState.inputMethodWindowState
                    val contentHeight =
                        imeWindow?.let { it.frame.height() - it.givenContentInsets.top } ?: 0
                    contentHeight > 0
                }
                .waitFor()
        if (imeShown) {
            Log.d(TAG, "IME is shown on display $displayId, dismissing it")
            device.pressBack()
            wmHelper.StateSyncBuilder().withImeGone(displayId).waitForAndVerify()
        }

        val appIconSelector = By.text(appName).hasParent(appsListSelector)

        // Scroll down All Apps until the app icon is visible.
        val appIcon =
            checkNotNull(
                (1..SCROLL_RETRY_MAX).firstNotNullOfOrNull {
                    DeviceHelpers.waitForNullableObj(appIconSelector)
                        ?: run {
                            BetterSwipe.swipe(
                                start =
                                    PointF(
                                        appsList.visibleBounds.exactCenterX(),
                                        appsList.visibleBounds.exactCenterY(),
                                    ),
                                end =
                                    PointF(
                                        appsList.visibleBounds.exactCenterX(),
                                        appsList.visibleBounds.top.toFloat() + 1f,
                                    ),
                                displayId = displayId,
                            )
                            instrumentation.uiAutomation.syncInputTransactions()
                            null
                        }
                }
            ) {
                "Can't find an app icon of $appName on all apps on display#$displayId"
            }
        appIcon.click()
    }

    fun assertTaskbarVisible(displayId: Int) =
        taskbarSelector(displayId).assertVisible(timeout = UIAUTOMATOR_TIMEOUT) {
            "Can't find a taskbar on display#$displayId"
        }

    fun assertTaskbarInvisible(displayId: Int) =
        taskbarSelector(displayId).assertInvisible(timeout = UIAUTOMATOR_TIMEOUT) {
            "A taskbar is visible unexpectedly on display#$displayId"
        }

    fun waitForSysUiObjectForTheApp(
        componentMatcher: IComponentNameMatcher,
        resId: String,
    ): UiObject2 {
        val objects =
            DeviceHelpers.waitForPossibleEmpty(
                By.res(SYSTEMUI_PACKAGE, resId),
                timeout = UIAUTOMATOR_TIMEOUT,
            )
        assertTrue("Unable to find view for $resId", objects.isNotEmpty())
        // TODO(b/416608975) - Check the app window bounds to filter out the uninteresting objects.
        return objects.first()
    }

    fun openAppHeaderMenuForTheApp(componentMatcher: IComponentNameMatcher) =
        waitForSysUiObjectForTheApp(componentMatcher, OPEN_MENU_BUTTON_RES_ID).click()

    fun openMaximizeMenu(componentMatcher: IComponentNameMatcher) =
        waitForSysUiObjectForTheApp(componentMatcher, MAXIMIZE_WINDOW_RES_ID).longClick()

    fun assertOverviewDesktopItemVisible(displayId: Int) =
        By.res(TestHelpers.getOverviewPackageName(), TASK_VIEW_DESKTOP_RES_ID)
            .displayId(displayId)
            .assertVisible(timeout = UIAUTOMATOR_TIMEOUT) { "Unable to find overview desktop item" }

    fun assertOverviewItemVisible(appHelper: StandardAppHelper, displayId: Int) =
        By.descEndsWith(appHelper.appName)
            .hasAncestor(
                By.res(TestHelpers.getOverviewPackageName(), TASK_VIEW_SINGLE_RES_ID)
                    .displayId(displayId)
            )
            .assertVisible(timeout = UIAUTOMATOR_TIMEOUT) {
                "Can't find overview item for ${appHelper.appName}"
            }

    fun verifyActivityState(
        componentMatcher: IComponentNameMatcher,
        windowingMode: Int,
        displayId: Int,
        visible: Boolean,
    ) {
        val packageName = componentMatcher.packageName
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle(displayId)
            .add("$packageName is on display#$displayId") { dump ->
                val display =
                    requireNotNull(dump.wmState.getDisplay(displayId)) {
                        "Display#$displayId not found"
                    }
                display.containsActivity(componentMatcher)
            }
            .add("$packageName is " + (if (visible) "visible" else "invisible")) { dump ->
                dump.wmState.isActivityVisible(componentMatcher) == visible
            }
            .add("$packageName is in ${windowingModeToString(windowingMode)}") { dump ->
                dump.wmState.getActivity(componentMatcher)?.windowingMode == windowingMode
            }
            .waitForAndVerify()
    }

    fun verifyTaskCount(componentMatcher: IComponentNameMatcher, expectedCount: Int) {
        wmHelper
            .StateSyncBuilder()
            .withAppTransitionIdle()
            .add("${componentMatcher.packageName} has $expectedCount tasks") { dump ->
                dump.wmState.rootTasks.count { it.containsActivity(componentMatcher) } ==
                    expectedCount
            }
            .waitForAndVerify()
    }

    fun resetTopology(externalDisplayId: Int) {
        val displayInfos =
            arrayListOf<DisplayInfo>(
                DisplayInfo().also {
                    displayManager.getDisplay(DEFAULT_DISPLAY).getDisplayInfo(it)
                },
                DisplayInfo().also {
                    displayManager.getDisplay(externalDisplayId).getDisplayInfo(it)
                },
            )
        val topology = DisplayTopology()
        for (info in displayInfos) {
            topology.addDisplay(
                info.displayId,
                info.logicalWidth,
                info.logicalHeight,
                info.logicalDensityDpi,
            )
        }
        displayManager.displayTopology = topology
        WaitUtils.ensureThat("Display topology updated", timeout = UIAUTOMATOR_TIMEOUT) {
            topology == displayManager.displayTopology
        }
    }

    fun clickRecentsButton(displayId: Int) {
        val selector =
            By.res(device.launcherPackageName, RECENTS_BUTTON_RES_ID).displayId(displayId)
        DeviceHelpers.waitForObj(selector, timeout = UIAUTOMATOR_TIMEOUT).click()
    }

    fun taskbarSelector(displayId: Int): BySelector =
        By.res(device.launcherPackageName, TASKBAR_RES_ID).displayId(displayId)

    fun appsListSelector(displayId: Int): BySelector =
        By.res(device.launcherPackageName, APPS_LIST_VIEW_RES_ID).displayId(displayId)

    fun createActivityOptions(
        launchDisplayId: Int,
        launchWindowingMode: Int = WINDOWING_MODE_UNDEFINED,
    ): Bundle {
        val options = ActivityOptions.makeBasic()
        options.setLaunchDisplayId(launchDisplayId)
        options.setLaunchWindowingMode(launchWindowingMode)
        return options.toBundle()
    }

    fun setupTestDisplayAndWaitForTransitions(): Int {
        val externalDisplayId = connectedDisplayRule.setupTestDisplay(1920, 1080)
        // This test suite assumes that the external display is in extended mode (instead of mirror
        // mode). So we always expect taskbar is shown on the display.
        assertTaskbarVisible(externalDisplayId)

        // Connecting an external display may triggers transitions (e.g., display windowing mode
        // switch).
        wmHelper.StateSyncBuilder().withAppTransitionIdle(externalDisplayId).waitForAndVerify()
        wmHelper.StateSyncBuilder().withAppTransitionIdle(DEFAULT_DISPLAY).waitForAndVerify()
        instrumentation.waitForIdleSync()

        return externalDisplayId
    }

    private fun shouldShowTopLevelDeviceCategory(): Boolean {
        val flagValue = SettingsFlags.showTopLevelDeviceCategory()
        val showCategory = Utils.getSettingsBoolean(CONFIG_SHOW_TOP_LEVEL_DEVICE) ?: false
        return flagValue && showCategory
    }

    private companion object {
        const val TASKBAR_RES_ID = "taskbar_view"
        const val OPEN_MENU_BUTTON_RES_ID = "open_menu_button"
        const val FULLSCREEN_BUTTON_RES_ID = "fullscreen_button"
        const val SPLIT_SCREEN_BUTTON_RES_ID = "split_screen_button"
        const val DESKTOP_BUTTON_RES_ID = "desktop_button"
        const val TASK_VIEW_SINGLE_RES_ID = "task_view_single"
        const val TASK_VIEW_DESKTOP_RES_ID = "task_view_desktop"
        const val APPS_LIST_VIEW_RES_ID = "apps_list_view"
        const val RECENTS_BUTTON_RES_ID = "recent_apps"
        const val DISPLAY_TOPOLOGY_PANE_CONTENT_RES_ID = "display_topology_pane_content"
        const val EXTERNAL_DISPLAY_TEXT = "External displays"
        const val CONNECTED_DEVICES_TEXT = "Connected devices"
        const val CONFIG_SHOW_TOP_LEVEL_DEVICE = "config_show_top_level_device_category"
        const val DEVICE_TEXT = "Device & accessories"
        const val DISPLAY_TEXT = "Display"
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val SCROLL_RETRY_MAX = 5
        const val MAXIMIZE_WINDOW_RES_ID = "maximize_window"
        const val WM_HELPER_QUICK_RETRY_LIMIT = 4
        val TAG = ConnectedDisplayCujSmokeTests::class.java.simpleName

        // Following timeouts are adjusted for each platform by [platformAdjust()].
        val FLICKER_LIB_RETRY_INTERVAL_MS = Duration.ofMillis(500).platformAdjust().toMillis()
        val UIAUTOMATOR_TIMEOUT = Duration.ofSeconds(10).platformAdjust()

        val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
        val wmHelper =
            WindowManagerStateHelper(
                instrumentation,
                retryIntervalMs = FLICKER_LIB_RETRY_INTERVAL_MS,
                ignoreLayersInVirtualDisplay = false,
            )

        // A WindowManagerStateHelper with a short timeout to quickly check the state.
        val wmHelperQuick =
            WindowManagerStateHelper(
                instrumentation,
                numRetries = WM_HELPER_QUICK_RETRY_LIMIT,
                retryIntervalMs = FLICKER_LIB_RETRY_INTERVAL_MS,
                ignoreLayersInVirtualDisplay = false,
            )

        val device = UiDevice.getInstance(instrumentation)

        @JvmStatic
        @BeforeClass
        fun setupClass() {
            // Restart SystemUI to ensure it's in a clean state.
            SysuiRestarter.restartSystemUI(true)

            // Ensure launcher is visible.
            instrumentation.waitForIdleSync()
            By.pkg(device.launcherPackageName).depth(0).assertVisible(timeout = UIAUTOMATOR_TIMEOUT)
            wmHelper.StateSyncBuilder().withAppTransitionIdle().waitForAndVerify()
        }
    }
}
