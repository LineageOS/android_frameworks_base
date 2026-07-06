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

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.testKosmos
import com.android.systemui.util.ScreenshotOnFailureRule
import com.android.systemui.util.WakeUpAndUnlockRule
import org.junit.Rule
import org.junit.rules.RuleChain

open class IntegrationTestBase : SysuiTestCase() {
    val kosmos = testKosmos().useStandardTestDispatcher()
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

    /** Runs current coroutines on the test scheduler and waits for compose to be idle. */
    protected fun runCurrentAndIdle() {
        kosmos.runCurrent()
        composeTestRule.waitForIdle()
    }
}
