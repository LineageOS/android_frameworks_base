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
import android.graphics.drawable.Icon
import android.os.IBinder
import android.service.personalcontext.builtin.IHaloBridge
import android.service.personalcontext.insight.ActionableInsight
import android.service.personalcontext.insight.ContextInsight
import android.service.personalcontext.insight.ContextInsightWrapper
import android.service.personalcontext.insight.DisplayInsight
import android.service.personalcontext.insight.HaloWhisperInsight
import android.service.personalcontext.insight.NoResultInsight
import android.view.autofill.AutofillId
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.qualifiers.Application
import java.util.Optional
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Service in SystemUI that acts as a bridge for screen whisper rendering requests from the system
 * server.
 */
class HaloBridgeService
@Inject
constructor(
    private val agentIconInteractor: Optional<AgentIconInteractor>,
    @Application private val backgroundScope: CoroutineScope,
) : Service() {

    private val binder =
        object : IHaloBridge.Stub() {
            override fun showRemoteAutofill(
                insight: ContextInsightWrapper,
                autofillId: AutofillId,
                activityToken: IBinder,
                taskId: Int,
            ) {
                val details = extractDetails(insight.contextInsight) ?: return
                publishToAgentIcon(details)
            }

            override fun showWhisper(insight: ContextInsightWrapper) {
                val details = extractDetails(insight.contextInsight) ?: return
                publishToAgentIcon(details)
            }

            private fun publishToAgentIcon(details: ExtractedDetails) {
                val interactor = agentIconInteractor.orElse(null) ?: return

                details.icon?.let { icon ->
                    val defaultState =
                        AgentDefaultStateModel(
                            packageName = packageName,
                            icon =
                                UntrustedIconModel(
                                    icon = icon,
                                    contentDescription = details.contentDescription,
                                    appPackageName = packageName,
                                ),
                            clickAction = null,
                        )
                    interactor.setDefaultAgentState(defaultState)
                }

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
                        clickAction = null,
                        contentDescription = details.contentDescription,
                    )

                backgroundScope.launch { interactor.publishContextualEvent(event) }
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

        val targetInsight = (contextInsight as? HaloWhisperInsight)?.childInsight ?: contextInsight

        val displayDetails =
            (targetInsight as? DisplayInsight)?.details
                ?: (targetInsight as? ActionableInsight)?.displayDetails
                ?: return null

        val title = displayDetails.title?.toString() ?: return null
        val icon = displayDetails.icon
        val contentDescription = displayDetails.contentDescription?.toString()
        return ExtractedDetails(title = title, icon = icon, contentDescription = contentDescription)
    }

    companion object {
        private const val TAG = "HaloBridgeService"
    }
}
