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

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.Service
import android.app.personalcontext.builtin.IScreenWhisperBridge
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback
import android.content.Intent
import android.graphics.drawable.Icon
import android.inputmethodservice.InputMethodService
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
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.shared.system.TaskStackChangeListener
import com.android.systemui.shared.system.TaskStackChangeListeners
import com.android.systemui.statusbar.CommandQueue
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
    private val taskStackChangeListeners: TaskStackChangeListeners,
    private val commandQueue: CommandQueue,
    private val activityManagerWrapper: ActivityManagerWrapper,
    @Background private val bgDispatcher: CoroutineDispatcher,
) : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(bgDispatcher + serviceJob)

    private var currentTaskId: Int = ActivityTaskManager.INVALID_TASK_ID
    private var isWhisperActive: Boolean = false
    private var isAutofillWhisper: Boolean = false
    private var isImeVisible: Boolean = false
    private var currentWhisperId: Int = 0

    private val taskStackListener =
        object : TaskStackChangeListener {
            override fun onTaskMovedToFront(taskInfo: ActivityManager.RunningTaskInfo) {
                handleTaskChange(taskInfo.taskId)
            }

            override fun onTaskMovedToFront(taskId: Int) {
                handleTaskChange(taskId)
            }
        }

    private val commandQueueCallbacks =
        object : CommandQueue.Callbacks {
            override fun setImeWindowStatus(
                displayId: Int,
                vis: Int,
                backDisposition: Int,
                showImeSwitcherButton: Boolean,
            ) {
                isImeVisible = (vis and InputMethodService.IME_VISIBLE) != 0
                if (isImeVisible && isWhisperActive) {
                    dismissWhisperInternal(WhisperDismissReason.IME_VISIBLE)
                }
            }
        }

    override fun onCreate() {
        super.onCreate()
        taskStackChangeListeners.registerTaskStackListener(taskStackListener)
        commandQueue.addCallback(commandQueueCallbacks)
    }

    override fun onDestroy() {
        super.onDestroy()
        taskStackChangeListeners.unregisterTaskStackListener(taskStackListener)
        commandQueue.removeCallback(commandQueueCallbacks)
        serviceScope.cancel()
    }

    private fun handleTaskChange(newTaskId: Int) {
        if (
            isWhisperActive &&
                currentTaskId != ActivityTaskManager.INVALID_TASK_ID &&
                newTaskId != currentTaskId
        ) {
            dismissWhisperInternal(WhisperDismissReason.TASK_CHANGE)
        }
    }

    private fun dismissWhisperInternal(reason: WhisperDismissReason) {
        if (!isWhisperActive) {
            return
        }
        resetWhisperState(currentWhisperId)
        agentIconInteractor.orElse(null)?.dismissWhisper(reason)
    }

    private fun resetWhisperState(whisperId: Int) {
        if (whisperId == currentWhisperId) {
            isWhisperActive = false
            isAutofillWhisper = false
            currentTaskId = ActivityTaskManager.INVALID_TASK_ID
        }
    }

    private val binder =
        object : IScreenWhisperBridge.Stub() {
            private fun isTargetTaskMismatch(incomingTaskId: Int): Boolean {
                if (incomingTaskId == ActivityTaskManager.INVALID_TASK_ID) {
                    return false
                }
                val currentRunningTaskId =
                    activityManagerWrapper.runningTask?.taskId
                        ?: ActivityTaskManager.INVALID_TASK_ID
                if (currentRunningTaskId != incomingTaskId) {
                    Log.d(
                        TAG,
                        "Target task mismatch: incoming taskId=$incomingTaskId, " +
                            "currentRunningTaskId=$currentRunningTaskId. Not showing whisper.",
                    )
                    return true
                }
                return false
            }

            private fun shouldSuppressWhisper(taskId: Int): Boolean {
                if (isImeVisible) {
                    Log.d(TAG, "IME is currently visible. Suppressing whisper.")
                    return true
                }
                if (isTargetTaskMismatch(taskId)) {
                    return true
                }
                return false
            }

            override fun showRemoteAutofill(
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                autofillId: AutofillId,
                activityToken: IBinder,
                taskId: Int,
                callback: IScreenWhisperBridgeCallback,
            ) {
                if (shouldSuppressWhisper(taskId)) {
                    return
                }
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                currentTaskId = taskId
                isWhisperActive = true
                isAutofillWhisper = true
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
                val dismissCallback: () -> Unit = {
                    try {
                        callback.onWhisperDismissed()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send remote autofill dismiss to renderer", e)
                    }
                }
                publishToAgentIcon(details, clickAction, attributionCallback, dismissCallback)
            }

            override fun showWhisper(
                insight: android.app.personalcontext.insight.ContextInsightWrapper,
                taskId: Int,
                callback: IScreenWhisperBridgeCallback,
            ) {
                if (shouldSuppressWhisper(taskId)) {
                    return
                }
                val serviceInsight = HintConversionUtils.toService(insight.contextInsight) ?: return
                val details = extractDetails(serviceInsight) ?: return
                currentTaskId = taskId
                isWhisperActive = true
                isAutofillWhisper = false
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
                val dismissCallback: () -> Unit = {
                    try {
                        callback.onWhisperDismissed()
                    } catch (e: RemoteException) {
                        Log.e(TAG, "Failed to send whisper dismiss to renderer", e)
                    }
                }
                publishToAgentIcon(details, clickAction, attributionCallback, dismissCallback)
            }

            override fun dismissWhisper() {
                if (isWhisperActive && isAutofillWhisper) {
                    dismissWhisperInternal(WhisperDismissReason.CONVERSATION_EXIT)
                }
            }

            private fun publishToAgentIcon(
                details: ExtractedDetails,
                clickAction: EventClickAction? = null,
                attributionCallback: (() -> Unit)? = null,
                dismissCallback: (() -> Unit)? = null,
            ) {
                val interactor = agentIconInteractor.orElse(null) ?: return
                val whisperId = ++currentWhisperId

                val leadingIcons =
                    details.icon?.let { icon ->
                        listOf(
                            UntrustedIconModel(
                                icon = icon,
                                contentDescription = details.contentDescription,
                                appPackageName = packageName,
                                userId = userId,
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

                serviceScope.launch {
                    interactor.publishContextualEvent(event)
                    resetWhisperState(whisperId)
                    dismissCallback?.invoke()
                }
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
