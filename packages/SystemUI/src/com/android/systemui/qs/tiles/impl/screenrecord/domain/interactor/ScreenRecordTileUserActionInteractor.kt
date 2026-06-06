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

package com.android.systemui.qs.tiles.impl.screenrecord.domain.interactor

import android.media.projection.StopReason
import android.util.Log
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.mediaprojection.MediaProjectionMetricsLogger
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.screenrecord.domain.model.ScreenRecordTileModel
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiSource
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screenrecord.ScreenRecordUxController
import com.android.systemui.screenrecord.data.model.ScreenRecordModel
import com.android.systemui.screenrecord.data.repository.ScreenRecordRepository
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.statusbar.phone.KeyguardDismissUtil
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Handles screen recorder tile clicks. */
class ScreenRecordTileUserActionInteractor
@Inject
constructor(
    @Main private val mainContext: CoroutineContext,
    @Main private val mainDispatcher: CoroutineDispatcher,
    @Background private val backgroundContext: CoroutineContext,
    private val screenRecordRepository: ScreenRecordRepository,
    private val screenRecordUxController: ScreenRecordUxController,
    private val keyguardInteractor: KeyguardInteractor,
    private val activityStarter: ActivityStarter,
    private val keyguardDismissUtil: KeyguardDismissUtil,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    private val panelInteractor: PanelInteractor,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
    private val mediaProjectionMetricsLogger: MediaProjectionMetricsLogger,
    private val screenRecordingServiceInteractor: ScreenRecordingServiceInteractor,
    private val screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
) : QSTileUserActionInteractor<ScreenRecordTileModel> {
    override suspend fun handleInput(input: QSTileInput<ScreenRecordTileModel>): Unit =
        with(input) {
            when (action) {
                is QSTileUserAction.Click -> {
                    val screenRecordState = input.data.screenRecordModel
                    if (screenCaptureRecordFeaturesInteractor.shouldShowNewRecordingToolbar) {
                        if (screenRecordState is ScreenRecordModel.DoingNothing) {
                            withContext(mainDispatcher) {
                                activityStarter.executeRunnableDismissingKeyguard(
                                    {
                                        screenCaptureUiInteractor.show(
                                            ScreenCaptureUiParameters.Record(),
                                            ScreenCaptureUiSource.QUICK_SETTINGS_TILE,
                                        )
                                    },
                                    /* cancelAction= */ null,
                                    /* dismissShade= */ true,
                                    /* afterKeyguardGone= */ true,
                                    /* deferred= */ false,
                                )
                            }
                        } else {
                            screenRecordingServiceInteractor.stopRecording(StopReason.STOP_QS_TILE)
                        }
                    } else {
                        when (screenRecordState) {
                            is ScreenRecordModel.Starting -> {
                                Log.d(TAG, "Cancelling countdown")
                                withContext(backgroundContext) {
                                    screenRecordUxController.cancelCountdown()
                                }
                            }
                            is ScreenRecordModel.Recording -> {
                                withContext(backgroundContext) {
                                    screenRecordRepository.stopRecording(StopReason.STOP_QS_TILE)
                                }
                            }
                            is ScreenRecordModel.DoingNothing ->
                                withContext(mainContext) {
                                    showPrompt(action.expandable, user.identifier)
                                }
                        }
                    }
                }
                is QSTileUserAction.LongClick -> {} // no-op
                is QSTileUserAction.ToggleClick -> {}
            }
        }

    private fun showPrompt(expandable: Expandable?, userId: Int) {
        // Create the recording dialog that will collapse the shade only if we start the recording.
        val onStartRecordingClicked = Runnable {
            // We dismiss the shade. Since starting the recording will also dismiss the dialog, we
            // disable the exit animation which looks weird when it happens at the same time as the
            // shade collapsing.
            dialogTransitionAnimator.disableAllCurrentDialogsExitAnimations()
            panelInteractor.collapsePanels()
        }

        val dialog = screenRecordUxController.createScreenRecordDialog(onStartRecordingClicked)

        if (dialog == null) {
            Log.w(TAG, "showPrompt: dialog was null")
            return
        }

        // We animate from the touched expandable only if we are not on the keyguard, given that if
        // we are we will dismiss it which will also collapse the shade.
        val shouldAnimateFromExpandable =
            expandable != null && !keyguardInteractor.isKeyguardCurrentlyShowing()
        val dismissAction =
            ActivityStarter.OnDismissAction {
                if (shouldAnimateFromExpandable) {
                    val controller =
                        expandable?.dialogTransitionController(
                            DialogCuj(
                                InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN,
                                INTERACTION_JANK_TAG,
                            )
                        )
                    controller?.let {
                        if (TransitionAnimator.dynamicTargetResolutionEnabled()) {
                            dialogTransitionAnimator.show(
                                dialog,
                                expandable::dialogTransitionController,
                                it.cuj,
                                animateBackgroundBoundsChange = true,
                            )
                        } else {
                            dialogTransitionAnimator.show(
                                dialog,
                                it,
                                animateBackgroundBoundsChange = true,
                            )
                        }
                    } ?: dialog.show()
                } else {
                    dialog.show()
                }
                mediaProjectionMetricsLogger.notifyPermissionRequestDisplayed(userId)
                false
            }

        keyguardDismissUtil.executeWhenUnlocked(
            dismissAction,
            false, /* requiresShadeOpen */
            true, /* afterKeyguardDone */
        )
    }

    private companion object {
        const val TAG = "ScreenRecordTileUserActionInteractor"
        const val INTERACTION_JANK_TAG = "screen_record"
    }
}
