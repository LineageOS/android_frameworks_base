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

package com.android.wm.shell.flicker.bubbles

import android.platform.test.annotations.Presubmit
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.tools.NavBar
import android.tools.device.apphelpers.MessagingAppHelper
import android.tools.traces.component.ComponentNameMatcher.Companion.LAUNCHER
import android.tools.traces.component.IComponentNameMatcher
import androidx.test.filters.RequiresDevice
import com.android.wm.shell.Flags
import com.android.wm.shell.Utils.testSetupRule
import com.android.wm.shell.flicker.bubbles.testcase.BubbleAlwaysVisibleTestCases
import com.android.wm.shell.flicker.bubbles.testcase.BubbleAppBecomesNotExpandedTestCases
import com.android.wm.shell.flicker.bubbles.utils.AssumptionRule
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.collapseBubbleAppViaTouchOutside
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.dismissBubbleAppViaBubbleBarItem
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.launchBubbleViaBubbleMenu
import com.android.wm.shell.flicker.bubbles.utils.RecordTraceWithTransitionRule
import com.android.wm.shell.flicker.bubbles.utils.RunOncePerParameterRule
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

/**
 * Test dismissing one of bubble apps by dragging a bubble item from bubble bar to dismiss view.
 *
 * To run this test:
 * ```
 *     atest  WMShellExplicitFlickerTestsBubbles:DismissExpandedBubbleViaBubbleBarTest
 * ```
 *
 * Pre-steps:
 * ```
 *     1. Launch [previousApp] into bubble and collapse.
 *     2. Launch [testApp] into bubble.
 * ```
 *
 * Actions:
 * ```
 *     Drag the [testApp] bubble bar item from the bubble bar to the dismiss view.
 *     [previousApp] will be expanded.
 * ```
 *
 * Verified tests:
 * - [BubbleFlickerTestBase]
 * - [BubbleAlwaysVisibleTestCases]
 * - [BubbleAppBecomesNotExpandedTestCases]
 */
// TODO(b/479182156) Remove Flags.FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING when bubbling is
//  supported in desktop mode.
// TODO(b/502625345) Migrate tests to execute with pinning enabled.
@RequiresFlagsDisabled(
    Flags.FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING,
    Flags.FLAG_ENABLE_BUBBLE_PINNING,
)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE, Flags.FLAG_ENABLE_BUBBLE_BAR)
@RequiresDevice
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@Presubmit
@RunWith(Parameterized::class)
class DismissExpandedBubbleViaBubbleBarTest(navBar: NavBar) :
    BubbleFlickerTestBase(), BubbleAlwaysVisibleTestCases, BubbleAppBecomesNotExpandedTestCases {

    companion object {
        private val previousApp = MessagingAppHelper(instrumentation)

        private val recordTraceWithTransitionRule =
            RecordTraceWithTransitionRule(
                setUpBeforeTransition = {
                    launchBubbleViaBubbleMenu(previousApp, tapl, wmHelper)
                    collapseBubbleAppViaTouchOutside(previousApp, wmHelper)
                    launchBubbleViaBubbleMenu(testApp, tapl, wmHelper)
                },
                transition = { dismissBubbleAppViaBubbleBarItem(testApp, wmHelper, previousApp) },
                tearDownAfterTransition = {
                    testApp.exit(wmHelper)
                    previousApp.exit(wmHelper)
                },
            )

        @Parameters(name = "{0}") @JvmStatic fun data(): List<NavBar> = NavBar.entries
    }

    @get:Rule(order = 1)
    val assumptionRule =
        AssumptionRule(
            condition = { tapl.launcherProcessInfo.isLargeScreen },
            message = "The bubble bar is only available on large screen devices",
        )

    @get:Rule(order = 2)
    val setUpRule =
        RunOncePerParameterRule(
            testClass = this::class,
            wrappedRule = testSetupRule(navBar).around(recordTraceWithTransitionRule),
            params = arrayOf(navBar),
        )

    override val traceDataReader
        get() = recordTraceWithTransitionRule.reader

    override val previousApp: IComponentNameMatcher = Companion.previousApp

    @Test
    override fun previousAppWindowReplacesTestAppAsTopWindow() {
        wmTraceSubject
            .isAppWindowOnTop(testApp)
            .then()
            // Launcher becomes the top when touching task bar
            .isAppWindowOnTop(LAUNCHER, isOptional = true)
            .then()
            .isAppWindowOnTop(previousApp)
            .forAllEntries()
    }

    @Test
    override fun focusChanges() {
        focusEventSubject.focusChanges(
            testApp.toWindowName(),
            // Launcher get focus when tapping bubble bar
            LAUNCHER.toWindowName(),
            previousApp.toWindowName(),
        )
    }
}
