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
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import com.android.systemui.SysuiTestCase
import com.android.systemui.fold.data.repository.foldPostureRepository
import com.android.systemui.keyguard.domain.interactor.keyguardServiceShowLockscreenInteractor
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useStandardTestDispatcher
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.shade.domain.interactor.configureSingleShadeResources
import com.android.systemui.shade.domain.interactor.configureSplitShadeResources
import com.android.systemui.testKosmos
import com.android.systemui.util.ScreenshotOnFailureRule
import com.android.systemui.window.layout.FakeWindowInfoTracker.Companion.createWindowLayoutInfo
import org.junit.Rule
import org.junit.rules.RuleChain

open class IntegrationTestBase : SysuiTestCase() {
    val kosmos = testKosmos().useStandardTestDispatcher()
    val composeTestRule =
        createAndroidComposeRule<ComponentActivity>(
            effectContext = kosmos.testScope.coroutineContext
        )
    val screenshotRule = ScreenshotOnFailureRule(composeTestRule)
    // Chain them together and annotate the chain as the JUnit Rule
    @get:Rule val chain: RuleChain = RuleChain.outerRule(composeTestRule).around(screenshotRule)

    /** Simulates unfolding behavior for System UI. */
    fun simulateUnfold() {
        composeTestRule.runOnUiThread {
            kosmos.foldPostureRepository.layoutInfo =
                createWindowLayoutInfo(
                    state = FoldingFeature.State.FLAT,
                    orientation = FoldingFeature.Orientation.HORIZONTAL,
                )
            kosmos.runCurrent()

            kosmos.configureSplitShadeResources()
            kosmos.powerInteractor.setAwakeForTest()
            kosmos.runCurrent()
        }
    }

    /** Simulates folding behavior for System UI. */
    fun simulateFold(behavior: FoldBehavior) {
        composeTestRule.runOnUiThread {
            kosmos.foldPostureRepository.layoutInfo = WindowLayoutInfo(listOf())
            kosmos.runCurrent()

            kosmos.configureSingleShadeResources()
            when (behavior) {
                FoldBehavior.ALWAYS -> {}
                FoldBehavior.SWIPE_TO_CONTINUE -> {
                    kosmos.keyguardServiceShowLockscreenInteractor
                        .onKeyguardServiceShowDismissibleKeyguard()
                }
                FoldBehavior.NEVER -> {
                    kosmos.powerInteractor.setAsleepForTest()
                    kosmos.runCurrent()
                    kosmos.powerInteractor.setAwakeForTest()
                    kosmos.runCurrent()
                }
            }
            kosmos.runCurrent()
        }
    }

    enum class FoldBehavior {
        ALWAYS,
        SWIPE_TO_CONTINUE,
        NEVER,
    }
}
