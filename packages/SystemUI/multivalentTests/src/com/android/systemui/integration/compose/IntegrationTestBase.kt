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

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.android.systemui.SysuiTestCase
import com.android.systemui.compose.runTestWithSnapshots
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.defaultTestTimeout
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.testKosmos
import com.android.systemui.util.ScreenshotOnFailureRule
import com.android.systemui.util.WakeUpAndUnlockRule
import kotlin.time.Duration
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

    /**
     * Runs current coroutines on the test scheduler on the UI thread and waits for compose to be
     * idle.
     *
     * Executing [kosmos.runCurrent] on the main thread via [composeTestRule.runOnUiThread] prevents
     * [CalledFromWrongThreadException] when scheduled coroutines trigger Compose recomposition,
     * layout remeasurements, and [ViewRootImpl] traversals.
     */
    protected fun runCurrentAndIdle() {
        composeTestRule.runOnUiThread { kosmos.runCurrent() }
        composeTestRule.waitForIdle()
    }

    /**
     * Advances the test scheduler virtual clock by [duration] on the UI thread and waits for
     * Compose to become idle.
     */
    protected fun advanceTestTime(duration: Duration) {
        composeTestRule.runOnUiThread {
            kosmos.testScope.testScheduler.advanceTimeBy(duration.inWholeMilliseconds)
        }
        runCurrentAndIdle()
    }

    /**
     * Cleanly resets the activity's content view on the UI thread to dispose Compose content before
     * [kosmos.runTest] teardown.
     */
    protected fun cleanupComposeContent() {
        composeTestRule.runOnUiThread {
            composeTestRule.activity.setContentView(View(composeTestRule.activity))
        }
        runCurrentAndIdle()
    }

    /**
     * Scoped [Kosmos.runTest] for integration tests that guarantees Compose content is
     * automatically disposed in a [finally] block before coroutine scope validation.
     */
    protected fun Kosmos.runTest(
        timeout: Duration? = defaultTestTimeout,
        testBody: suspend Kosmos.() -> Unit,
    ) =
        testScope.runTestWithSnapshots(timeout) {
            try {
                testBody()
            } finally {
                cleanupComposeContent()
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

    /**
     * Sets the Compose content wrapped in a display-associated [Context].
     *
     * In Robolectric host tests, the test [androidx.activity.ComponentActivity]'s [LocalContext] is
     * not attached to a display by default. When composables (such as `ScreenDecorProvider`) call
     * `rememberScreenCornerRadius`, `Context.getDisplay()` throws [UnsupportedOperationException]
     * unless explicitly associated with a display via [Context.createDisplayContext].
     */
    protected fun setContentWithDisplay(content: @Composable () -> Unit) {
        val displayManager =
            composeTestRule.activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val displayContext = composeTestRule.activity.createDisplayContext(display)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalContext provides displayContext) { content() }
        }
    }
}
