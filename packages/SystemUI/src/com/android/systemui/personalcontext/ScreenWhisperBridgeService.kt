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
import android.view.autofill.AutofillManager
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
    private val autofillManager: AutofillManager?,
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
                callback: IScreenWhisperBridgeCallback,
            ) {
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                val clickAction = EventClickAction.Callback {
                    try {
                        callback.onWhisperClicked()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send remote autofill click to renderer", e)
                    }
                }
                val attributionCallback: () -> Unit = {
                    try {
                        callback.onWhisperLongClicked()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send remote autofill long click to renderer", e)
                    }
                }
                publishToAgentIcon(details, clickAction, attributionCallback)
            }

            override fun showWhisper(
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                callback: IScreenWhisperBridgeCallback,
            ) {
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                val clickAction = EventClickAction.Callback {
                    try {
                        callback.onWhisperClicked()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send whisper click to renderer", e)
                    }
                }
                val attributionCallback: () -> Unit = {
                    try {
                        callback.onWhisperLongClicked()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send whisper long click to renderer", e)
                    }
                }
                publishToAgentIcon(details, clickAction, attributionCallback)
            }

            private fun publishToAgentIcon(
                details: ExtractedDetails,
                clickAction: EventClickAction? = null,
                attributionCallback: (() -> Unit)? = null,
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

                val event =
                    AgentContextualEventModel(
                        mainContent = mainContent,
                        background = null,
                        clickAction = clickAction,
                        contentDescription = details.contentDescription,
                        attributionCallback = attributionCallback,
                        instanceId = interactor.generateInstanceId(),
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

        val displayDetails =
            when (contextInsight) {
                is ScreenWhisperAutofillInsight ->
                    extractDisplayDetails(contextInsight.childInsight)
                is ScreenWhisperInsight -> extractDisplayDetails(contextInsight.childInsight)
                is DisplayInsight -> contextInsight.details
                is ActionableInsight -> contextInsight.displayDetails
                is PromptInsight -> contextInsight.details
                else -> null
            } ?: return null

        return ExtractedDetails(
            title = displayDetails.title.toString(),
            icon = displayDetails.icon,
            contentDescription = displayDetails.contentDescription?.toString(),
        )
    }

    private fun extractDisplayDetails(
        childInsight: ContextInsight?
    ): android.service.personalcontext.insight.InsightDisplayDetails? {
        return when (childInsight) {
            is DisplayInsight -> childInsight.details
            is ActionableInsight -> childInsight.displayDetails
            is PromptInsight -> childInsight.details
            else -> null
        }
    }

    companion object {
        private const val TAG = "ScreenWhisperBridgeService"
    }
}
