/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext.attribution

import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.personalcontext.insight.ActionableInsight
import android.app.personalcontext.insight.ContextInsight
import android.content.Context
import android.util.Log

/** Utilities for Attribution UI handling. */
object AttributionUtils {
    private const val TAG = "AttributionUtils"

    /**
     * Handles incoming insights by extracting and executing any associated [PendingIntent] via
     * context with background activity start privileges.
     *
     * @return true if an intent was sent, false otherwise.
     */
    fun handleInsightAction(context: Context, insight: ContextInsight): Boolean {
        Log.i(TAG, "Handling insight in AttributionUtils: $insight")
        if (insight is ActionableInsight) {
            val pendingIntent =
                insight.actionDetails.pendingIntent
                    ?: insight.actionDetails.remoteAction?.actionIntent
            if (pendingIntent != null) {
                try {
                    val options =
                        ActivityOptions.makeBasic().apply {
                            setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                            )
                        }
                    context.startIntentSender(
                        pendingIntent.intentSender,
                        /* fillInIntent = */ null,
                        /* flagsMask = */ 0,
                        /* flagsValues = */ 0,
                        /* extraFlags = */ 0,
                        options.toBundle(),
                    )
                    return true
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start intent from insight", e)
                }
            }
        }
        return false
    }
}
