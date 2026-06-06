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
import androidx.test.filters.RequiresDevice
import com.android.wm.shell.Flags
import com.android.wm.shell.Flags.FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_PINNING
import com.android.wm.shell.Utils.testSetupRule
import com.android.wm.shell.flicker.bubbles.testcase.ColdLaunchTaskTrampolineTestCases
import com.android.wm.shell.flicker.bubbles.testcase.EnterBubbleViaDragToBubbleBarTestCases
import com.android.wm.shell.flicker.bubbles.utils.AssumptionRule
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.launchBubbleViaDragToBubbleBar
import com.android.wm.shell.flicker.bubbles.utils.RecordTraceWithTransitionRule
import com.android.wm.shell.flicker.bubbles.utils.RunOncePerParameterRule
import com.android.wm.shell.flicker.utils.SplitScreenUtils
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

/**
 * Test entering bubble for an app that launches via trampoline task. Bubble is launched via
 * dragging the [testApp] icon from task bar to bubble bar location.
 *
 * To run this test:
 * ```
 *     atest WMShellExplicitFlickerTestsBubbles:EnterBubbleViaDragToBubbleBarTrampolineTest
 * ```
 *
 * Pre-steps:
 * ```
 *     Drag [TrampolineStartActivity] icon to hotseat
 * ```
 *
 * Actions:
 * ```
 *     Switch to overview to show task bar.
 *     Drag the [TrampolineStartActivity] icon from task bar to bubble bar location.
 * ```
 *
 * Verified tests:
 * - [ColdLaunchTaskTrampolineTestCases]
 * - [EnterBubbleViaDragToBubbleBarTestCases]
 */
// TODO(b/479182156) Remove FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING when bubbling is
//  supported in desktop mode.
// TODO(b/502625345) Migrate tests to execute with pinning enabled.
@RequiresFlagsDisabled(FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING, FLAG_ENABLE_BUBBLE_PINNING)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE, Flags.FLAG_ENABLE_BUBBLE_BAR)
@RequiresDevice
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@Presubmit
@RunWith(Parameterized::class)
class EnterBubbleViaDragToBubbleBarTrampolineTest(navBar: NavBar) :
    BubbleFlickerTrampolineTestBase(),
    EnterBubbleViaDragToBubbleBarTestCases,
    ColdLaunchTaskTrampolineTestCases {

    companion object {
        private val recordTraceWithTransitionRule =
            RecordTraceWithTransitionRule(
                setUpBeforeTransition = {
                    SplitScreenUtils.createShortcutOnHotseatIfNotExist(tapl, trampolineApp.appName)
                },
                transition = {
                    launchBubbleViaDragToBubbleBar(runningApp, tapl, wmHelper, trampolineApp)
                },
                tearDownAfterTransition = { runningApp.exit(wmHelper) },
            )

        @Parameters(name = "{0}") @JvmStatic fun data(): List<NavBar> = NavBar.entries
    }

    @get:Rule(order = 1)
    val assumptionRule =
        AssumptionRule(
            condition = { tapl.launcherProcessInfo.isLargeScreen },
            message = "Bubble and task bar are not available on phone",
        )

    @get:Rule(order = 2)
    val setUpRule: TestRule =
        RunOncePerParameterRule(
            testClass = this::class,
            wrappedRule = testSetupRule(navBar).around(recordTraceWithTransitionRule),
            params = arrayOf(navBar),
        )

    override val traceDataReader
        get() = recordTraceWithTransitionRule.reader
}
