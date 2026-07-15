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

package com.android.systemui.contextualcursor.domain.interactor

import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.cursorposition.domain.interactor.multiDisplayCursorPositionInteractor
import com.android.systemui.display.domain.interactor.displayWindowPropertiesInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.shared.settings.data.repository.secureSettingsRepository
import com.android.systemui.util.time.fakeSystemClock
import com.google.android.systemui.contextualcursor.data.repository.gestureDetectionRepository

val Kosmos.gestureDetectionInteractor by Fixture {
    GestureDetectionInteractor(
            multiDisplayCursorPositionInteractor,
            displayWindowPropertiesInteractor,
            fakeSystemClock,
            backgroundScope,
            gestureDetectionRepository,
            secureSettingsRepository,
        )
        .apply {
            detector =
                object : GestureDetectionInteractor.Detector {
                    override fun addSample(
                        pos: CursorPosition,
                        timestamp: Long,
                        density: Float,
                        inCooldownState: Boolean,
                    ): Boolean {
                        if (inCooldownState) return false
                        // Trigger on any sample for testing simplicity in integration tests.
                        return true
                    }

                    override fun reset() {}
                }
        }
}
