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

package com.android.wm.shell.flicker.bubbles

import android.platform.test.annotations.Presubmit
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.tools.NavBar
import androidx.test.filters.RequiresDevice
import com.android.wm.shell.Flags.FLAG_BUBBLES_ANIMATE_SNAPSHOT_MANUALLY
import com.android.wm.shell.Flags.FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_PINNING
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_TO_FULLSCREEN
import com.android.wm.shell.Utils.testSetupRule
import com.android.wm.shell.flicker.bubbles.testcase.RelaunchVisibleAppToBubbleTestCases
import com.android.wm.shell.flicker.bubbles.utils.AssumptionRule
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.launchBubbleViaAppHandleMenu
import com.android.wm.shell.flicker.bubbles.utils.RecordTraceWithTransitionRule
import com.android.wm.shell.flicker.bubbles.utils.RunOncePerParameterRule
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

/**
 * Test entering bubble for an app that was previously open in fullscreen and visible. Bubble is
 * launched via clicking bubble option from the app handle menu.
 *
 * To run this test:
 * ```
 *     atest WMShellExplicitFlickerTestsBubbles:EnterBubbleViaAppHandleMenuTest
 * ```
 *
 * Pre-steps:
 * ```
 *     Start the app in fullscreen.
 * ```
 *
 * Actions:
 * ```
 *     Click the app handle to open the handle menu.
 *     Click the bubble button from the windowing pill to convert the app into a bubble.
 * ```
 *
 * Verified tests:
 * - [BubbleFlickerTestBase]
 * - [RelaunchVisibleAppToBubbleTestCases]
 */
// TODO(b/479182156) Remove FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING when bubbling is
//  supported in desktop mode.
// TODO(b/502625345) Migrate tests to execute with pinning enabled.
@RequiresFlagsDisabled(FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING, FLAG_ENABLE_BUBBLE_PINNING)
@RequiresFlagsEnabled(FLAG_ENABLE_BUBBLE_TO_FULLSCREEN, FLAG_BUBBLES_ANIMATE_SNAPSHOT_MANUALLY)
@RequiresDevice
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@Presubmit
@RunWith(Parameterized::class)
class EnterBubbleViaAppHandleMenuTest(navBar: NavBar) :
    BubbleFlickerTestBase(), RelaunchVisibleAppToBubbleTestCases {

    companion object {
        private val recordTraceWithTransitionRule =
            RecordTraceWithTransitionRule(
                setUpBeforeTransition = { testApp.launchViaIntent(wmHelper) },
                transition = { launchBubbleViaAppHandleMenu(testApp, uiDevice, wmHelper) },
                tearDownAfterTransition = { testApp.exit(wmHelper) },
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
}
