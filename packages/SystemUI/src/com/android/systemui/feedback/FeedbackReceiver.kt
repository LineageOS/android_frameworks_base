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

package com.android.systemui.feedback

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.android.systemui.Flags
import javax.inject.Inject

/**
 * Intercepts bugreport and feedback intent broadcasts dispatched by system_server (e.g. via
 * hardware keyboard shortcut Ctrl + Launcher + Backspace) and routes execution to FeedbackLauncher.
 */
class FeedbackReceiver @Inject constructor(private val feedbackLauncher: FeedbackLauncher) :
    BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!Flags.globalActionsFeedbackActivityScreenshot()) {
            return
        }
        val action = intent.action
        // Intercept system_server bugreport / feedback trigger broadcasts and delegate
        // to FeedbackLauncher to capture multi-display screenshots and launch the
        // feedback Activity with read URI permissions.
        if (INTENT_BUGREPORT_REQUESTED == action || ACTION_REQUEST_FEEDBACK == action) {
            val pendingResult = goAsync()
            val fallbackReceiver = intent.component?.takeUnless { isFeedbackReceiver(context, it) }
            feedbackLauncher.launchFeedback(
                fallbackReceiver = fallbackReceiver,
                onComplete = { pendingResult?.finish() },
            )
        }
    }

    companion object {
        const val INTENT_BUGREPORT_REQUESTED: String =
            "com.android.internal.intent.action.BUGREPORT_REQUESTED"
        const val ACTION_REQUEST_FEEDBACK: String = Settings.ACTION_REQUEST_FEEDBACK

        private fun isFeedbackReceiver(context: Context, component: ComponentName): Boolean {
            return component.packageName == context.packageName &&
                component.className == FeedbackReceiver::class.java.name
        }
    }
}
