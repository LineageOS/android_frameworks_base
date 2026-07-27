/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.recordissue

import android.app.ActivityOptions
import android.app.IActivityManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.projection.StopReason
import android.net.Uri
import android.os.BugreportParams
import android.os.UserHandle
import android.provider.Settings
import android.tracing.Flags
import android.view.Display
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.screenrecord.ScreenRecordingAudioSource
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.screenrecord.shared.model.ScreenRecordingParameters
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.util.settings.GlobalSettings
import com.android.systemui.util.settings.SecureSettings
import com.android.traceur.PresetTraceConfigs
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SHELL_PACKAGE = "com.android.shell"
private const val NOTIFY_SESSION_ENDED_SETTING = "should_notify_trace_session_ended"
private const val DISABLED = 0

private const val BUGREPORT_MIMETYPE = "application/vnd.android.bugreport"
private const val EXTRA_BUGREPORT_TYPE = "android.intent.extra.BUGREPORT_TYPE"
private const val EXTRA_DEEPLINK = "EXTRA_DEEPLINK"
private const val EXTRA_REQUIRE_BUGREPORT = "EXTRA_REQUIRE_BUGREPORT"
private const val EXTRA_DELETE_ATTACHMENTS = "EXTRA_DELETE_ATTACHMENTS"

/**
 * This class exists to unit test the business logic encapsulated in IssueRecordingService. Android
 * specifically calls out that there is no supported way to test IntentServices here:
 * https://developer.android.com/training/testing/other-components/services, and mentions that the
 * best way to add unit tests, is to introduce a separate class containing the business logic of
 * that service, and test the functionality via that class.
 */
class IssueRecordingServiceSession(
    private val coroutineScope: CoroutineScope,
    private val backgroundContext: CoroutineContext,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    private val panelInteractor: PanelInteractor,
    private val traceurConnection: TraceurConnection,
    private val issueRecordingState: IssueRecordingState,
    private val iActivityManager: IActivityManager,
    private val notificationManager: NotificationManager,
    private val userContextProvider: UserContextProvider,
    private val startTimeStore: ScreenRecordingStartTimeStore,
    private val screenRecordingServiceInteractor: ScreenRecordingServiceInteractor,
    private val secureSettings: SecureSettings,
    private val globalSettings: GlobalSettings,
) {
    var takeBugReport = false
    var traceConfig = PresetTraceConfigs.getDefaultConfig()
    var screenRecord = false

    fun start(notificationId: Int) {
        coroutineScope.launch {
            withContext(backgroundContext) {
                traceurConnection.startTracing(traceConfig)
                issueRecordingState.isRecording = true
                startTimeStore.markStartTime()

                if (screenRecord) {
                    val params =
                        ScreenRecordingParameters(
                            captureTarget = null,
                            displayId = Display.DEFAULT_DISPLAY,
                            audioSource = ScreenRecordingAudioSource.NONE,
                            shouldShowTaps = true,
                            shouldShowSeconds = true,
                            notificationId = notificationId,
                            recordingStrings = IssueRecordingService.recordingServiceStrings,
                        )

                    screenRecordingServiceInteractor.startRecording(params)
                }
            }
        }
    }

    fun stop(@StopReason stopReason: Int) {
        coroutineScope.launch {
            withContext(backgroundContext) {
                if (traceConfig.longTrace) {
                    globalSettings.putInt(NOTIFY_SESSION_ENDED_SETTING, DISABLED)
                }
                traceurConnection.stopTracing()
                issueRecordingState.isRecording = false

                if (screenRecord) {
                    screenRecordingServiceInteractor.stopRecording(stopReason)
                }
            }
        }
    }

    fun share(notificationId: Int, screenRecording: Uri?) {
        coroutineScope.launch {
            withContext(backgroundContext) {
                notificationManager.cancelAsUser(
                    null,
                    notificationId,
                    UserHandle(userContextProvider.userContext.userId),
                )
                val screenRecordingUris: List<Uri> =
                    mutableListOf<Uri>().apply {
                        screenRecording?.let { add(it) }
                        if (traceConfig.winscope && screenRecord) {
                            startTimeStore.getFileUri(userContextProvider.userContext)?.let {
                                add(it)
                            }
                        }
                    }
                if (takeBugReport) {
                    traceurConnection.shareTraces(screenRecordingUris, onShare = ::handleBugReport)
                } else {
                    traceurConnection.shareTraces(screenRecordingUris)
                }
            }
        }

        dialogTransitionAnimator.disableAllCurrentDialogsExitAnimations()
        panelInteractor.collapsePanels()
    }

    fun shareTracesOnly(notificationId: Int) {
        coroutineScope.launch {
            withContext(backgroundContext) {
                notificationManager.cancelAsUser(
                    null,
                    notificationId,
                    UserHandle(userContextProvider.userContext.userId),
                )

                if (takeBugReport) {
                    traceurConnection.shareTraces(emptyList(), onShare = ::handleBugReport)
                } else {
                    traceurConnection.shareTraces(emptyList())
                }
            }

            dialogTransitionAnimator.disableAllCurrentDialogsExitAnimations()
            panelInteractor.collapsePanels()
        }
    }

    private fun handleBugReport(attachmentUris: List<Uri>) {
        val context = userContextProvider.userContext
        val handlerApp = getCustomHandlerApp(context, secureSettings)

        if (handlerApp != null) {
            val customHandlerIntent =
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    setPackage(handlerApp)
                    type = BUGREPORT_MIMETYPE
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

                    putExtra(EXTRA_DEEPLINK, true)
                    putExtra(EXTRA_REQUIRE_BUGREPORT, true)
                    putExtra(EXTRA_DELETE_ATTACHMENTS, true)
                    putExtra(EXTRA_BUGREPORT_TYPE, BugreportParams.BUGREPORT_MODE_INTERACTIVE)

                    if (attachmentUris.isNotEmpty()) {
                        val clipData =
                            ClipData(
                                null,
                                arrayOf(BUGREPORT_MIMETYPE, "*/*"),
                                ClipData.Item(attachmentUris[0]),
                            )
                        for (i in 1 until attachmentUris.size) {
                            clipData.addItem(ClipData.Item(attachmentUris[i]))
                        }
                        this.clipData = clipData
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(attachmentUris))
                    }
                }

            val matches =
                context.packageManager.queryIntentActivities(customHandlerIntent, /* flags= */ 0)
            if (matches.isNotEmpty()) {
                attachmentUris.forEach {
                    context.grantUriPermission(
                        handlerApp,
                        it,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val options = ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
                context.startActivity(customHandlerIntent, options)
                return
            }
        }

        attachmentUris.forEach {
            context.grantUriPermission(SHELL_PACKAGE, it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        iActivityManager.requestBugReportWithExtraAttachments(attachmentUris)
    }
}

internal fun getCustomHandlerApp(context: Context, secureSettings: SecureSettings): String? {
    val bugReportHandlerEnabled =
        context.resources.getBoolean(com.android.internal.R.bool.config_bugReportHandlerEnabled)
    if (!Flags.betterbugSeamlessIntegration() || !bugReportHandlerEnabled) {
        return null
    }

    val handlerApp =
        secureSettings.getString(Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP).takeUnless {
            it.isNullOrEmpty()
        }
            ?: context.resources.getString(
                com.android.internal.R.string.config_defaultBugReportHandlerApp
            )
    return handlerApp.takeIf {
        !it.isNullOrEmpty() && it != context.packageName && it != SHELL_PACKAGE
    }
}
