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

package com.android.systemui.integration

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import com.android.systemui.fold.data.repository.foldPostureRepository
import com.android.systemui.keyguard.domain.interactor.keyguardServiceShowLockscreenInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.shade.domain.interactor.configureSingleShadeResources
import com.android.systemui.shade.domain.interactor.configureSplitShadeResources
import com.android.systemui.window.layout.FakeWindowInfoTracker.Companion.createWindowLayoutInfo

enum class FoldBehavior {
    ALWAYS,
    SWIPE_TO_CONTINUE,
    NEVER,
}

/** Simulates unfolding behavior for System UI. */
fun Kosmos.simulateUnfold(composeTestRule: ComposeTestRule) {
    composeTestRule.runOnUiThread {
        this.foldPostureRepository.layoutInfo =
            createWindowLayoutInfo(
                state = FoldingFeature.State.FLAT,
                orientation = FoldingFeature.Orientation.HORIZONTAL,
            )
        this.runCurrent()

        this.configureSplitShadeResources()
        this.powerInteractor.setAwakeForTest()
        this.runCurrent()
    }
}

/** Simulates folding behavior for System UI. */
fun Kosmos.simulateFold(composeTestRule: ComposeTestRule, behavior: FoldBehavior) {
    composeTestRule.runOnUiThread {
        this.foldPostureRepository.layoutInfo = WindowLayoutInfo(listOf())
        this.runCurrent()

        this.configureSingleShadeResources()
        when (behavior) {
            FoldBehavior.ALWAYS -> {}
            FoldBehavior.SWIPE_TO_CONTINUE -> {
                this.keyguardServiceShowLockscreenInteractor
                    .onKeyguardServiceShowDismissibleKeyguard()
            }
            FoldBehavior.NEVER -> {
                this.powerInteractor.setAsleepForTest()
                this.runCurrent()
                this.powerInteractor.setAwakeForTest()
                this.runCurrent()
            }
        }
        this.runCurrent()
    }
}
