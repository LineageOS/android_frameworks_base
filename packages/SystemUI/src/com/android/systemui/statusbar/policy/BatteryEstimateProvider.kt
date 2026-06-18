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

package com.android.systemui.statusbar.policy

import android.content.Context
import com.android.settingslib.fuelgauge.Estimate
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.power.EnhancedEstimates
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Provides battery estimate data on background thread.
 *
 * TODO(b/524640180): Move to BatteryRepository.
 */
@SysUISingleton
class BatteryEstimateProvider
@Inject
constructor(
    private val context: Context,
    private val enhancedEstimates: EnhancedEstimates,
    @Background private val bgContext: CoroutineContext,
) {
    val coroutineScope = CoroutineScope(bgContext)
    var existingJob: Job? = null

    /**
     * Retrieves the value on a background thread pool. Returns value on that same pool.
     *
     * Handles cache retrieval if necessary as well.
     *
     * @param callback Callback to be called - it won't be called if an existing request is in
     *   flight already.
     */
    fun getEstimate(callback: (Estimate?) -> Unit) {
        if (existingJob?.isActive == true) {
            return
        }

        existingJob =
            coroutineScope.launch {
                var estimate = Estimate.getCachedEstimateIfAvailable(context)
                if (estimate == null) {
                    // This can sometimes take a long time (e.g. system busy).
                    // This is why we need to run on a multithreaded dispatcher
                    // and cancel jobs if they're waiting.
                    estimate = enhancedEstimates.estimate
                    if (estimate != null) {
                        Estimate.storeCachedEstimate(context, estimate)
                    }
                }
                callback(estimate)
            }
    }
}
