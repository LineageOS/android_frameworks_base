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

package com.android.systemui.agenticon.ui.viewmodel

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import javax.inject.Inject

/** Helper class for common view model operations between agent icons and agent whispers. */
@SysUISingleton
class AgentIconViewModelHelper
@Inject
constructor(
    private val activityStarter: ActivityStarter,
    private val falsingManager: FalsingManager,
) {
    /**
     * Launches the given intent, filling in [bounds] as source bounds if provided.
     *
     * @return true if the intent was launched and false otherwise (e.g. if falsing was active so
     *   the intent was never launched).
     */
    fun launchAgentIntent(intent: PendingIntent, bounds: Rect?): Boolean {
        if (falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)) {
            return false
        }
        val fillInIntent = bounds?.let { Intent().apply { sourceBounds = it } }
        activityStarter.postStartActivityDismissingKeyguard(intent, fillInIntent)
        return true
    }
}
