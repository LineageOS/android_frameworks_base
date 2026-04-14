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
import android.tools.Rotation
import android.tools.device.apphelpers.StandardAppHelper
import androidx.test.filters.RequiresDevice
import com.android.server.wm.flicker.helpers.ShowWhenLockedAppHelper
import com.android.wm.shell.Flags
import com.android.wm.shell.Flags.FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING
import com.android.wm.shell.Flags.FLAG_ENABLE_BUBBLE_PINNING
import com.android.wm.shell.Utils.testSetupRule
import com.android.wm.shell.flicker.bubbles.testcase.EnterBubbleTestCases
import com.android.wm.shell.flicker.bubbles.testcase.TaskTrampolineBecomesExpandedTestCases
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.launchBubbleViaBubbleMenu
import com.android.wm.shell.flicker.bubbles.utils.RecordTraceWithTransitionRule
import com.android.wm.shell.flicker.bubbles.utils.RunOncePerParameterRule
import com.android.wm.shell.flicker.utils.SplitScreenUtils.enterSplit
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.runners.MethodSorters

/**
 * Test entering bubble for an app that launches via trampoline task. App was previously open in
 * split-screen. Bubble is launched via clicking bubble menu from the home screen.
 *
 * To run this test:
 * ```
 *     atest WMShellExplicitFlickerTestsBubbles:RelaunchSplitScreenToBubbleTrampolineTest
 * ```
 *
 * Pre-steps:
 * ```
 *     Put two apps to split-screen. One starts via trampoline app. Move split to background.
 * ```
 *
 * Actions:
 * ```
 *     Click the bubble menu to launch the app that launches via trampoline into bubble.
 * ```
 *
 * Verified tests:
 * - [BubbleFlickerTestBase]
 * - [EnterBubbleTestCases]
 * - [TaskTrampolineBecomesExpandedTestCases]
 */
// TODO(b/479182156) Remove FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING when bubbling is
//  supported in desktop mode.
// TODO(b/502625345) Migrate tests to execute with pinning enabled.
@RequiresFlagsDisabled(FLAG_DISABLE_BUBBLE_ANYTHING_DESKTOP_WINDOWING, FLAG_ENABLE_BUBBLE_PINNING)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
@RequiresDevice
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@Presubmit
class RelaunchSplitScreenToBubbleTrampolineTest :
    BubbleFlickerTrampolineTestBase(),
    EnterBubbleTestCases,
    TaskTrampolineBecomesExpandedTestCases {

    companion object {
        val testApp2: StandardAppHelper = ShowWhenLockedAppHelper(instrumentation)

        private val recordTraceWithTransitionRule =
            RecordTraceWithTransitionRule(
                setUpBeforeTransition = {
                    enterSplit(
                        wmHelper,
                        tapl,
                        uiDevice,
                        primaryApp = runningApp,
                        secondaryApp = testApp2,
                        Rotation.ROTATION_0,
                    )
                    tapl.goHome()
                },
                transition = {
                    launchBubbleViaBubbleMenu(
                        runningApp,
                        tapl,
                        wmHelper,
                        trampolineApp = trampolineApp,
                    )
                },
                tearDownAfterTransition = {
                    runningApp.exit(wmHelper)
                    testApp2.exit(wmHelper)
                },
            )
    }

    @get:Rule(order = 1)
    val setUpRule =
        RunOncePerParameterRule(
            testClass = this::class,
            wrappedRule = testSetupRule(NavBar.MODE_GESTURAL).around(recordTraceWithTransitionRule),
        )

    override val traceDataReader
        get() = recordTraceWithTransitionRule.reader
}
