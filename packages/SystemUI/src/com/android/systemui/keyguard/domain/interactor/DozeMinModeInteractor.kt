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

package com.android.systemui.keyguard.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.kairos.awaitClose
import com.android.systemui.minmode.MinModeManager
import com.android.systemui.util.kotlin.getOrNull
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.Optional
import javax.inject.Inject
import kotlinx.coroutines.flow.flowOf

/**
 * Logic for min mode, a feature that allows apps to render in a pared-down grayscale mode on AOD
 * when the device is asleep.
 */
@SysUISingleton
class DozeMinModeInteractor
@Inject
constructor(private val minModeManager: Optional<MinModeManager>) {
    /** Whether min mode is enabled and presently in use. */
    val minModeActive =
        if (minModeManager.isPresent) {

            conflatedCallbackFlow {
                val callback = MinModeManager.MinModeEventListener { event ->
                    trySend(event == MinModeManager.STATE_MINMODE_ACTIVE)
                }

                // Send the initial value (addListener does not immeditely trigger the callback).
                minModeManager.getOrNull()?.isMinModeEnabled()?.let { trySend(it) }

                minModeManager.getOrNull()?.addListener(callback)
                awaitClose { minModeManager.getOrNull()?.removeListener(callback) }
            }
        } else {
            flowOf(false)
        }
}
