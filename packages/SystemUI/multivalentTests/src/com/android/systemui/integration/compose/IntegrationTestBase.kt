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

package com.android.systemui.integration.compose

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.testKosmos
import com.android.systemui.util.ScreenshotOnFailureRule
import com.android.systemui.util.WakeUpAndUnlockRule
import org.junit.Rule
import org.junit.rules.RuleChain

open class IntegrationTestBase : SysuiTestCase() {
    val kosmos = setUpKosmos(testKosmos().useStandardTestDispatcher())
    val composeTestRule =
        createAndroidComposeRule<ComponentActivity>(
            effectContext = kosmos.testScope.coroutineContext
        )
    val wakeUpRule = WakeUpAndUnlockRule()
    val screenshotRule = ScreenshotOnFailureRule(composeTestRule)
    // Chain them together and annotate the chain as the JUnit Rule
    @get:Rule
    val chain: RuleChain =
        RuleChain.outerRule(wakeUpRule).around(composeTestRule).around(screenshotRule)

    protected open fun setUpKosmos(kosmos: Kosmos): Kosmos {
        return kosmos
    }

    /** Runs current coroutines on the test scheduler and waits for compose to be idle. */
    protected fun runCurrentAndIdle() {
        kosmos.runCurrent()
        composeTestRule.waitForIdle()
    }

    /**
     * Cleanly resets the activity's content view on the UI thread to dispose Compose content before
     * [kosmos.runTest] teardown.
     */
    protected fun cleanupComposeContent() {
        composeTestRule.runOnUiThread {
            composeTestRule.activity.setContentView(View(composeTestRule.activity))
        }
    }

    /**
     * Asserts that at least one semantics node matching [contentDescription] is currently displayed
     * on screen.
     */
    protected fun assertAtLeastOneNodeIsDisplayed(contentDescription: String) {
        assertAtLeastOneNodeIsDisplayed(hasContentDescription(contentDescription))
    }

    /**
     * Asserts that at least one semantics node matching [matcher] is currently displayed on screen.
     *
     * In multi-scene containers (e.g. SceneContainer) and split-region element layouts, multiple
     * scene layers (such as Lockscreen, Shade, QuickSettings, and Gone) may concurrently mount
     * status bar headers with identical semantics. While inactive scene nodes remain in the
     * unmerged semantics tree, this helper locates and verifies the node that is actively laid out
     * and visible on the active scene.
     */
    protected fun assertAtLeastOneNodeIsDisplayed(matcher: SemanticsMatcher) {
        val nodes = composeTestRule.onAllNodes(matcher)
        val count = nodes.fetchSemanticsNodes(atLeastOneRootRequired = true).size
        (0 until count)
            .map { nodes[it] }
            .first { runCatching { it.assertIsDisplayed() }.isSuccess }
            .assertIsDisplayed()
    }
}
