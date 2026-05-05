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

import android.platform.systemui_tapl.ui.Root
import android.platform.test.annotations.Presubmit
import android.platform.test.annotations.RequiresFlagsEnabled
import android.tools.NavBar
import android.tools.helpers.SYSTEMUI_PACKAGE
import androidx.test.filters.RequiresDevice
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.android.server.wm.flicker.helpers.ChatBubbleActivityHelper
import com.android.server.wm.flicker.helpers.LaunchBubbleHelper
import com.android.wm.shell.Flags
import com.android.wm.shell.Utils.testSetupRule
import com.android.wm.shell.flicker.bubbles.testcase.BubbleAppShowsAtEndTestCases
import com.android.wm.shell.flicker.bubbles.utils.AssumptionRule
import com.android.wm.shell.flicker.bubbles.utils.BubbleFlickerTestHelper.expandBubbleAppViaTapOnBubbleStack
import com.android.wm.shell.flicker.bubbles.utils.BubbleNotificationsEnabler
import com.android.wm.shell.flicker.bubbles.utils.RecordTraceWithTransitionRule
import com.android.wm.shell.flicker.bubbles.utils.RunOncePerParameterRule
import com.google.common.truth.Truth.assertWithMessage
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

/**
 * Test dismissing the bubble app handle menu via clicking outside the bubble.
 *
 * To run this test: `atest WMShellExplicitFlickerTestsBubbles:DismissBubbleMenuViaClickOutsideTest`
 */
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
@RequiresDevice
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
@Presubmit
@RunWith(Parameterized::class)
class DismissBubbleMenuViaClickOutsideTest(navBar: NavBar) :
    BubbleFlickerTestBase(), BubbleAppShowsAtEndTestCases {

    override val testApp = chatBubbleActivity

    companion object {
        private val launchBubbleApp = LaunchBubbleHelper(instrumentation)
        private val chatBubbleActivity = ChatBubbleActivityHelper(instrumentation)
        private val bubbleNotificationsEnabler =
            BubbleNotificationsEnabler(instrumentation, launchBubbleApp.packageName)

        private val recordTraceWithTransitionRule =
            RecordTraceWithTransitionRule(
                setUpBeforeTransition = {
                    bubbleNotificationsEnabler.enable()
                    launchBubbleApp.launchViaIntent(wmHelper)
                    addBubbleButton.click()
                    expandBubbleAppViaTapOnBubbleStack(chatBubbleActivity, wmHelper)
                    Root.get().expandedBubbleStack.bubbleBarHandle.openBubbleBarHandleMenu()
                },
                transition = {
                    // Click outside the bubble to dismiss the menu.
                    Root.get().expandedBubbleStack.clickOutside()
                    uiDevice.waitForIdle()
                },
                tearDownAfterTransition = {
                    bubbleNotificationsEnabler.disable()
                    Root.get().verifyBubbleBarIsHidden()
                    Root.get().verifyNoBubbleIsVisible()
                    launchBubbleApp.exit(wmHelper)
                    tapl.goHome()
                },
            )

        private val addBubbleButton: UiObject2
            get() =
                uiDevice.wait(Until.findObject(By.text("Add Bubble")), 4000)
                    ?: error("cannot find add button")

        @Parameters(name = "{0}") @JvmStatic fun data(): List<NavBar> = NavBar.entries
    }

    @get:Rule(order = 1)
    val assumptionRule =
        AssumptionRule(
            // Bubble bar is only enabled on large screen devices.
            condition = { tapl.launcherProcessInfo.isLargeScreen },
            message = "This test is for large screen devices",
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

    @Test
    fun verifyMenuIsDismissed() {
        assertWithMessage("Menu should be dismissed after clicking outside")
            .that(uiDevice.hasObject(By.res(SYSTEMUI_PACKAGE, "bubble_bar_menu_view")))
            .isFalse()
    }
}
