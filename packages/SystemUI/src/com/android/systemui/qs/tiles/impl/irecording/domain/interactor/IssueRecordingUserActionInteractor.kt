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

package com.android.systemui.qs.tiles.impl.irecording.domain.interactor

import android.app.AlertDialog
import android.app.BroadcastOptions
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.Flags
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.qs.tiles.DELAY_MS
import com.android.systemui.qs.tiles.INTERVAL_MS
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.irecording.data.model.IssueRecordingModel
import com.android.systemui.recordissue.IssueRecordingService
import com.android.systemui.recordissue.IssueRecordingServiceConnection
import com.android.systemui.recordissue.IssueRecordingServiceLegacy
import com.android.systemui.recordissue.IssueRecordingState
import com.android.systemui.recordissue.RecordIssueDialogDelegate
import com.android.systemui.recordissue.RecordIssueModule.Companion.TILE_SPEC
import com.android.systemui.screenrecord.RecordingService
import com.android.systemui.screenrecord.ScreenRecordUxController
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.statusbar.phone.KeyguardDismissUtil
import com.android.systemui.statusbar.policy.KeyguardStateController
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class IssueRecordingUserActionInteractor
@Inject
constructor(
    @Main private val mainCoroutineContext: CoroutineContext,
    @Application private val applicationScope: CoroutineScope,
    private val state: IssueRecordingState,
    private val keyguardDismissUtil: KeyguardDismissUtil,
    private val keyguardStateController: KeyguardStateController,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    private val panelInteractor: PanelInteractor,
    private val userContextProvider: UserContextProvider,
    private val delegateFactory: RecordIssueDialogDelegate.Factory,
    private val screenRecordUxController: ScreenRecordUxController,
    irsConnProvider: IssueRecordingServiceConnection.Provider,
) : QSTileUserActionInteractor<IssueRecordingModel> {

    private val irsConnection: IssueRecordingServiceConnection = irsConnProvider.create()

    init {
        applicationScope.launch {
            state.isRecordingFlow.collect { isRecording ->
                if (!isRecording) {
                    irsConnection.doUnBind()
                }
            }
        }
    }

    override suspend fun handleInput(input: QSTileInput<IssueRecordingModel>) {
        if (input.action is QSTileUserAction.Click) {
            if (input.data.isRecording) {
                sendStopIntent()
            } else {
                withContext(mainCoroutineContext) { showPrompt(input.action.expandable) }
            }
        } else {
            Log.v(TAG, "the RecordIssueTile doesn't handle ${input.action} events yet.")
        }
    }

    private fun showPrompt(expandable: Expandable?) {
        irsConnection.doBind()

        val dialog: AlertDialog =
            delegateFactory
                .create(userContextProvider.userContext) {
                    startIssueRecordingService()
                    dialogTransitionAnimator.disableAllCurrentDialogsExitAnimations()
                    panelInteractor.collapsePanels()
                }
                .createDialog()
        val dismissAction =
            ActivityStarter.OnDismissAction {
                // We animate from the touched view only if we are not on the keyguard, given
                // that if we are we will dismiss it which will also collapse the shade.
                if (expandable != null && !keyguardStateController.isShowing) {
                    expandable
                        .dialogTransitionController(
                            DialogCuj(InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN, TILE_SPEC)
                        )
                        ?.let {
                            if (TransitionAnimator.dynamicTargetResolutionEnabled()) {
                                dialogTransitionAnimator.show(
                                    dialog,
                                    expandable::dialogTransitionController,
                                    it.cuj,
                                )
                            } else {
                                dialogTransitionAnimator.show(dialog, it)
                            }
                        } ?: dialog.show()
                } else {
                    dialog.show()
                }
                false
            }
        keyguardDismissUtil.executeWhenUnlocked(dismissAction, false, true)
    }

    private fun startIssueRecordingService() =
        screenRecordUxController.startCountdown(
            DELAY_MS,
            INTERVAL_MS,
            { sendStartIntent() },
            { sendStopIntent() },
        )

    private fun sendStopIntent() {
        val intent =
            if (Flags.issueRecordingUseScreenRecordingService()) {
                Log.d(TAG, "Sending stop intent for IssueRecordingService.")
                IssueRecordingService.Companion.getStopIntent(userContextProvider.userContext)
            } else {
                Log.d(TAG, "Sending stop intent for IssueRecordingServiceLegacy.")
                IssueRecordingServiceLegacy.Companion.getStopIntent(userContextProvider.userContext)
            }

        pendingServiceIntent(intent)
            .send(BroadcastOptions.makeBasic().apply { isInteractive = true }.toBundle())
    }

    private fun sendStartIntent() {
        val intent =
            if (Flags.issueRecordingUseScreenRecordingService()) {
                Log.d(TAG, "Sending start intent for IssueRecordingService.")
                IssueRecordingService.Companion.getStartIntent(
                    userContextProvider.userContext,
                    state.traceConfig,
                    state.recordScreen,
                    state.takeBugreport,
                )
            } else {
                Log.d(TAG, "Sending start intent for IssueRecordingServiceLegacy.")
                IssueRecordingServiceLegacy.Companion.getStartIntent(
                    userContextProvider.userContext,
                    state.traceConfig,
                    state.recordScreen,
                    state.takeBugreport,
                )
            }
        pendingServiceIntent(intent)
            .send(BroadcastOptions.makeBasic().apply { isInteractive = true }.toBundle())
    }

    private fun pendingServiceIntent(action: Intent) =
        PendingIntent.getService(
            userContextProvider.userContext,
            RecordingService.REQUEST_CODE,
            action,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        private const val TAG = "IRUserActionInteractor"
    }
}
