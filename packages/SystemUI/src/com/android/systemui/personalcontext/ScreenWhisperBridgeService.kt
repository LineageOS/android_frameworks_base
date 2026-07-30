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

package com.android.systemui.personalcontext

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.service.personalcontext.builtin.IScreenWhisperBridge
import android.service.personalcontext.insight.ActionableInsight
import android.service.personalcontext.insight.ContextInsightWrapper
import android.service.personalcontext.insight.DisplayInsight
import android.view.autofill.AutofillId
import android.widget.Toast
import javax.inject.Inject

/**
 * Service in SystemUI that acts as a bridge for Screen Whisper rendering requests from the system
 * server.
 */
class ScreenWhisperBridgeService @Inject constructor() : Service() {

    private val binder =
        object : IScreenWhisperBridge.Stub() {
            override fun showRemoteAutofill(
                insight: ContextInsightWrapper,
                autofillId: AutofillId,
                activityToken: IBinder,
                taskId: Int,
            ) {
                val contextInsight = insight.contextInsight
                val details =
                    (contextInsight as? DisplayInsight)?.details
                        ?: (contextInsight as? ActionableInsight)?.displayDetails

                val message =
                    "Remote Autofill: ${details?.title} [AutofillId: $autofillId, Token: $activityToken, TaskId: $taskId]"
                Toast.makeText(this@ScreenWhisperBridgeService, message, Toast.LENGTH_LONG).show()
            }

            override fun showWhisper(insight: ContextInsightWrapper) {
                val contextInsight = insight.contextInsight
                val details =
                    (contextInsight as? DisplayInsight)?.details
                        ?: (contextInsight as? ActionableInsight)?.displayDetails

                val message = "Whisper: ${details?.title}"
                Toast.makeText(this@ScreenWhisperBridgeService, message, Toast.LENGTH_LONG).show()
            }
        }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }
}
