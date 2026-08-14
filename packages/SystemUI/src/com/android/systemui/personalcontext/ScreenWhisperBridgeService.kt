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
import android.app.personalcontext.builtin.IScreenWhisperBridge
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.IBinder
import android.os.RemoteException
import android.service.personalcontext.hint.HintConversionUtils
import android.service.personalcontext.insight.ActionableInsight
import android.service.personalcontext.insight.ContextInsight
import android.service.personalcontext.insight.DisplayInsight
import android.service.personalcontext.insight.NoResultInsight
import android.service.personalcontext.insight.PromptInsight
import android.service.personalcontext.insight.ScreenWhisperAutofillInsight
import android.service.personalcontext.insight.ScreenWhisperInsight
import android.util.Log
import android.view.autofill.AutofillId
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.qualifiers.Background
import java.util.Optional
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Service in SystemUI that acts as a bridge for Screen Whisper rendering requests from the system
 * server.
 */
class ScreenWhisperBridgeService
@Inject
constructor(
    private val agentIconInteractor: Optional<AgentIconInteractor>,
    @Background private val bgDispatcher: CoroutineDispatcher,
) : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(bgDispatcher + serviceJob)

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private val binder =
        object : IScreenWhisperBridge.Stub() {
            override fun showRemoteAutofill(
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                autofillId: AutofillId,
                activityToken: IBinder,
                taskId: Int,
            ) {
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                publishToAgentIcon(details, insight, callback = null)
            }

            override fun showWhisper(
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                callback: IScreenWhisperBridgeCallback,
            ) {
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                publishToAgentIcon(details, insight, callback)
            }

            private fun publishToAgentIcon(
                details: ExtractedDetails,
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                callback: IScreenWhisperBridgeCallback?,
            ) {
                val interactor = agentIconInteractor.orElse(null) ?: return

                val leadingIcons =
                    details.icon?.let { icon ->
                        listOf(
                            UntrustedIconModel(
                                icon = icon,
                                contentDescription = details.contentDescription,
                                appPackageName = packageName,
                            )
                        )
                    } ?: emptyList()

                val mainContent =
                    EventMainContentModel(
                        text = details.title,
                        leadingIcons = leadingIcons,
                        trailingIcons = emptyList(),
                    )

                val clickAction = callback?.let { cb ->
                    EventClickAction.Callback {
                        try {
                            cb.onWhisperClicked(insight)
                        } catch (e: RemoteException) {
                            Log.e(TAG, "Failed to send whisper click to renderer", e)
                        }
                    }
                }

                val event =
                    AgentContextualEventModel(
                        mainContent = mainContent,
                        background = null,
                        clickAction = clickAction,
                        contentDescription = details.contentDescription,
                    )

                serviceScope.launch { interactor.publishContextualEvent(event) }
            }
        }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    private data class ExtractedDetails(
        val title: String,
        val icon: Icon?,
        val contentDescription: String?,
    )

    private fun extractDetails(contextInsight: ContextInsight?): ExtractedDetails? {
        if (contextInsight == null || contextInsight is NoResultInsight) {
            return null
        }

        val targetInsight =
            (contextInsight as? ScreenWhisperInsight)?.childInsight
                ?: (contextInsight as? ScreenWhisperAutofillInsight)?.childInsight
                ?: contextInsight

        val displayDetails =
            (targetInsight as? DisplayInsight)?.details
                ?: (targetInsight as? ActionableInsight)?.displayDetails
                ?: (targetInsight as? PromptInsight)?.details
                ?: return null

        val title = displayDetails.title?.toString() ?: return null
        val icon = displayDetails.icon
        val contentDescription = displayDetails.contentDescription?.toString()
        return ExtractedDetails(title = title, icon = icon, contentDescription = contentDescription)
    }

    companion object {
        private const val TAG = "ScreenWhisperBridgeService"
    }
}
