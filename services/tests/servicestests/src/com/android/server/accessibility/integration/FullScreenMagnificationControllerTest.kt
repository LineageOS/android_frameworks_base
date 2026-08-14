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
package com.android.server.accessibility.integration

import android.accessibility.cts.common.AccessibilityDumpOnFailureRule
import android.accessibility.cts.common.InstrumentedAccessibilityService
import android.accessibility.cts.common.InstrumentedAccessibilityServiceTestRule
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.MagnificationConfig
import android.app.Activity
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.Settings
import android.testing.PollingCheck
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compatibility.common.util.SettingsStateChangerRule
import com.android.compatibility.common.util.SystemUtil
import com.android.internal.accessibility.common.ShortcutConstants
import com.android.window.flags.Flags
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.AfterClass
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end tests for full screen magnification controller. */
@RunWith(AndroidJUnit4::class)
class FullScreenMagnificationControllerTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var uiAutomation: UiAutomation

    @get:Rule(order = 0)
    val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule(order = 1)
    val magnificationCapabilitySettingsRule =
        SettingsStateChangerRule(
            instrumentation.context,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL.toString()
        )

    @get:Rule(order = 2)
    val magnificationModeSettingsRule =
        SettingsStateChangerRule(
            instrumentation.context,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN.toString()
        )

    // So far the test cases are all for always on disabled scenarios
    @get:Rule(order = 3)
    val magnificationAlwaysOnSettingsRule =
        SettingsStateChangerRule(
            instrumentation.context,
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_ALWAYS_ON_ENABLED,
            "0"
        )

    @get:Rule(order = 4)
    val magnificationAccessibilityServiceRule =
        InstrumentedAccessibilityServiceTestRule<ControllerTestAccessibilityService>(
            ControllerTestAccessibilityService::class.java, false
        )

    @get:Rule(order = 5)
    val a11yDumpRule: AccessibilityDumpOnFailureRule = AccessibilityDumpOnFailureRule()

    private lateinit var service: ControllerTestAccessibilityService
    private lateinit var controller: AccessibilityService.MagnificationController
    private lateinit var am: AccessibilityManager
    private val displayId = Display.DEFAULT_DISPLAY
    private var activityScenario: ActivityScenario<TestActivity>? = null

    private val isAutomotive by lazy {
        instrumentation.context.packageManager.hasSystemFeature(
            PackageManager.FEATURE_AUTOMOTIVE
        )
    }

    @Before
    fun setUp() {
        uiAutomation =
            instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

        // Skip tests on Automotive OS (AAOS) because magnification features are unsupported.
        // - System UI components for magnification are not started in CarSystemUI.
        // - Programmatic fullscreen requests (Activity.requestFullscreenMode) are disabled.
        assumeFalse(isAutomotive)
        uiAutomation.serviceInfo =
            uiAutomation.serviceInfo!!.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
        uiAutomation.adoptShellPermissionIdentity(
            android.Manifest.permission.START_ANY_ACTIVITY,
            android.Manifest.permission.MANAGE_ACCESSIBILITY)

        activityScenario = ActivityScenario.launch(TestActivity::class.java)

        service = magnificationAccessibilityServiceRule.enableService()
        controller = service.getMagnificationController(displayId)
        am = instrumentation.context.getSystemService(AccessibilityManager::class.java)!!
    }

    @After
    fun cleanUp() {
        activityScenario?.close()
        uiAutomation.dropShellPermissionIdentity()
    }

    @Test
    fun testActivityTransition_alwaysOnDisabled_resetsMagnification() {
        scaleTo(2f)
        assertMagnification(activated = true, scale = 2f)

        val monitor = instrumentation.addMonitor(TestActivity::class.java.name, null, false)
        val intent = Intent(instrumentation.context, TestActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        executeAndWaitForWindowCondition(
            command = { instrumentation.context.startActivity(intent) },
            eventFilter = { event ->
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                        event.packageName?.toString() == instrumentation.context.packageName
            },
            windowStateCondition = {
                uiAutomation.windows.any {
                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                            it.root?.packageName?.toString() == instrumentation.context.packageName &&
                            it.isActive &&
                            it.isFocused
                }
            },
            description = "TestActivity to be focused"
        )
        assertWithMessage("TestActivity was not resumed")
            .that(instrumentation.waitForMonitorWithTimeout(monitor, MAGNIFICATION_TIMEOUT.inWholeMilliseconds))
            .isNotNull()

        assertMagnification(activated = false, scale = 1f)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_IGNORE_USER_CONTEXT_CHANGES_FOR_SPECIFIC_TRANSITIONS)
    @RequiresFlagsDisabled(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    fun testShortcutChooserTransition_alwaysOnDisabled_keepsMagnification() {
        verifyShortcutChooserTransition_keepsMagnification(
            ShortcutConstants.CHOOSER_PACKAGE_NAME,
            AccessibilityWindowInfo.TYPE_APPLICATION)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_IGNORE_USER_CONTEXT_CHANGES_FOR_SPECIFIC_TRANSITIONS,
        android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    fun testSysUiShortcutChooserTransition_alwaysOnDisabled_keepsMagnification() {
        verifyShortcutChooserTransition_keepsMagnification(
            instrumentation.targetContext.getString(
                com.android.internal.R.string.config_systemUi),
            AccessibilityWindowInfo.TYPE_SYSTEM)
    }

    fun verifyShortcutChooserTransition_keepsMagnification(
        packageName: String, expectedWindowType: Int) {
        scaleTo(2f)
        assertMagnification(activated = true, scale = 2f)

        enableHardwareShortcutChooser {
            // Perform hardware shortcut to trigger the shortcut chooser dialog
            executeAndWaitForWindowCondition(
                command = {
                    am.performAccessibilityShortcut(
                        Display.DEFAULT_DISPLAY,
                        ShortcutConstants.UserShortcutType.HARDWARE,
                        null
                    )
                },
                eventFilter = { event ->
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                            event.packageName?.toString() == packageName
                },
                windowStateCondition = {
                    uiAutomation.windows.any {
                        it.type == expectedWindowType &&
                                it.root?.packageName?.toString() == packageName && it.isFocused
                    }
                },
                description = "Shortcut Chooser to appear"
            )

            // Verify the dialog showing up does not cause the magnification reset
            assertMagnification(activated = true, scale = 2f)

            // Cannot directly finish AccessibilityShortcutChooserActivity, so perform gesture to
            // dismiss it. Wait for TestActivity to regain focus, which guarantees the dialog has
            // completely finished its exit animation and been removed from the screen before
            // the test finishes.
            val monitor = instrumentation.addMonitor(TestActivity::class.java.name, null, false)
            executeAndWaitForWindowCondition(
                command = { uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) },
                eventFilter = { event ->
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                            event.packageName?.toString() == instrumentation.context.packageName
                },
                windowStateCondition = {
                    uiAutomation.windows.any {
                        it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                                it.root?.packageName?.toString() == instrumentation.context.packageName &&
                                it.isActive &&
                                it.isFocused
                    }
                },
                description = "TestActivity to regain focus"
            )

            // Verify the dialog dismiss does not cause the magnification reset
            assertMagnification(activated = true, scale = 2f)
        }
    }

    private fun enableHardwareShortcutChooser(command: Runnable) {
        val serviceComponentName = ComponentName(
            instrumentation.context.packageName,
            ControllerTestAccessibilityService::class.java.name
        ).flattenToString()
        val magnificationTarget = "com.android.server.accessibility.MagnificationController"

        am.enableShortcutsForTargets(
            true,
            ShortcutConstants.UserShortcutType.HARDWARE,
            setOf(serviceComponentName, magnificationTarget),
            instrumentation.context.userId
        )

        PollingCheck.check(
            "Wait for hardware shortcut targets to be updated",
            MAGNIFICATION_TIMEOUT.inWholeMilliseconds
        ) {
            am.getAccessibilityShortcutTargets(ShortcutConstants.UserShortcutType.HARDWARE).containsAll(
                listOf(serviceComponentName, magnificationTarget)
            )
        }

        try {
            command.run()
        } finally {
            am.enableShortcutsForTargets(
                false,
                ShortcutConstants.UserShortcutType.HARDWARE,
                setOf(serviceComponentName, magnificationTarget),
                instrumentation.context.userId
            )
        }
    }

    private fun executeAndWaitForWindowCondition(
        command: Runnable,
        eventFilter: (AccessibilityEvent) -> Boolean,
        windowStateCondition: () -> Boolean,
        description: String
    ) {
        // First, wait for a relevant accessibility event
        val event = uiAutomation.executeAndWaitForEvent(
            command,
            eventFilter,
            MAGNIFICATION_TIMEOUT.inWholeMilliseconds
        )
        assertWithMessage("Expected event for $description was not received")
            .that(event)
            .isNotNull()

        // Then, poll to confirm the window state
        PollingCheck.check(
            "Wait for window state: $description",
            MAGNIFICATION_TIMEOUT.inWholeMilliseconds
        ) {
            windowStateCondition()
        }
    }

    private fun scaleTo(scale: Float) {
        val config =
            MagnificationConfig.Builder()
                .setActivated(true)
                .setMode(MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN)
                .setScale(scale)
                .build()
        val setResult = BooleanArray(1)
        service.runOnServiceSync { setResult[0] = controller.setMagnificationConfig(config, false) }
        assertThat(setResult[0]).isTrue()
    }

    private fun assertMagnification(activated: Boolean, scale: Float) {
        PollingCheck.check(
            "Wait for the magnification to be activated=$activated, scale=$scale",
            MAGNIFICATION_TIMEOUT.inWholeMilliseconds
        ) check@{
            val actual = controller.magnificationConfig ?: return@check false
            val result = actual.isActivated == activated &&
                    (actual.mode == MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN) &&
                    (abs(actual.scale - scale) < 0.01f)

            // Log check results during polling.
            if (!result) {
                Log.d(TAG, "Actual config: $actual")
            }

            result
        }
    }

    class ControllerTestAccessibilityService : InstrumentedAccessibilityService()

    class TestActivity : Activity()

    companion object {
        private val TAG = FullScreenMagnificationControllerTest::class.java.simpleName

        private val MAGNIFICATION_TIMEOUT = 3.seconds

        @BeforeClass
        @JvmStatic
        fun setupBeforeClass() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            // Disables showing an SDK version dialog to prevent it from interfering with the test.
            SystemUtil.runShellCommand(
                instrumentation,
                "setprop debug.wm.disable_deprecated_target_sdk_dialog 1"
            )
            // Polling check to confirm the property is updated to 1
            PollingCheck.check(
                "Wait for debug.wm.disable_deprecated_target_sdk_dialog to be 1",
                MAGNIFICATION_TIMEOUT.inWholeMilliseconds
            ) {
                SystemUtil.runShellCommand(
                    instrumentation,
                    "getprop debug.wm.disable_deprecated_target_sdk_dialog"
                ).trim() == "1"
            }
        }

        @AfterClass
        @JvmStatic
        fun teardownAfterClass() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            // Re-enable SDK version dialog.
            SystemUtil.runShellCommand(
                instrumentation,
                "setprop debug.wm.disable_deprecated_target_sdk_dialog 0"
            )
            // Polling check to confirm the property is updated to 0
            PollingCheck.check(
                "Wait for debug.wm.disable_deprecated_target_sdk_dialog to be 0",
                MAGNIFICATION_TIMEOUT.inWholeMilliseconds
            ) {
                SystemUtil.runShellCommand(
                    instrumentation,
                    "getprop debug.wm.disable_deprecated_target_sdk_dialog"
                ).trim() == "0"
            }
        }
    }
}
