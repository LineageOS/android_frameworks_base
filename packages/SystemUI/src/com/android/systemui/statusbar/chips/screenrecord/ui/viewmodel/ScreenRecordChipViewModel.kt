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

package com.android.systemui.statusbar.chips.screenrecord.ui.viewmodel

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.DrawableRes
import com.android.internal.jank.Cuj
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screenrecord.data.model.ScreenRecordModel.Starting.Companion.toCountdownSeconds
import com.android.systemui.statusbar.chips.StatusBarChipLogTags.pad
import com.android.systemui.statusbar.chips.StatusBarChipsLog
import com.android.systemui.statusbar.chips.mediaprojection.ui.view.EndMediaProjectionDialogHelper
import com.android.systemui.statusbar.chips.screenrecord.domain.interactor.ScreenRecordChipInteractor
import com.android.systemui.statusbar.chips.screenrecord.domain.model.ScreenRecordChipModel
import com.android.systemui.statusbar.chips.screenrecord.ui.view.EndScreenRecordingDialogDelegate
import com.android.systemui.statusbar.chips.sharetoapp.ui.viewmodel.ShareToAppChipViewModel
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.viewmodel.ChipTransitionHelper
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipViewModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipViewModel.Companion.createDialogLaunchOnClickCallback
import com.android.systemui.statusbar.chips.uievents.StatusBarChipsUiEventLogger
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.util.time.SystemClock
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** View model for the screen recording chip shown in the status bar. */
@SysUISingleton
class ScreenRecordChipViewModel
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    private val interactor: ScreenRecordChipInteractor,
    private val shareToAppChipViewModel: ShareToAppChipViewModel,
    private val systemClock: SystemClock,
    private val endMediaProjectionDialogHelper: EndMediaProjectionDialogHelper,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    @StatusBarChipsLog private val logger: LogBuffer,
    private val uiEventLogger: StatusBarChipsUiEventLogger,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
    private val activityStarter: ActivityStarter,
    private val screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
) : OngoingActivityChipViewModel {
    private val instanceId = uiEventLogger.createNewInstanceId()

    /** The cross-container animation coordinator for the chip. */
    private val expandable = Expandable.empty()

    /** A direct mapping from [ScreenRecordChipModel] to [OngoingActivityChipModel]. */
    private val simpleChip: StateFlow<OngoingActivityChipModel> =
        interactor.screenRecordState
            .map { state ->
                when (state) {
                    is ScreenRecordChipModel.DoingNothing -> OngoingActivityChipModel.Inactive()
                    is ScreenRecordChipModel.Starting -> state.toOngoingActivityChipModel()
                    is ScreenRecordChipModel.Recording -> state.toOngoingActivityChipModel()
                }
            }
            // See b/347726238 for [SharingStarted.Lazily] reasoning.
            .stateIn(scope, SharingStarted.Lazily, OngoingActivityChipModel.Inactive())

    /**
     * The screen record chip to show that also ensures that the start time doesn't change once we
     * enter the recording state. If we change the start time while we're recording, the chronometer
     * could skip a second. See b/349620526.
     */
    private val chipWithConsistentTimer: StateFlow<OngoingActivityChipModel> =
        simpleChip
            .pairwise(initialValue = OngoingActivityChipModel.Inactive())
            .map { (old, new) ->
                if (
                    old is OngoingActivityChipModel.Active && new is OngoingActivityChipModel.Active
                ) {
                    val oldContent = old.content
                    val newContent = new.content
                    if (
                        oldContent is OngoingActivityChipModel.Content.Timer &&
                            newContent is OngoingActivityChipModel.Content.Timer
                    ) {
                        new.copy(content = newContent.copy(value = oldContent.value))
                    } else {
                        new
                    }
                } else {
                    new
                }
            }
            // See b/347726238 for [SharingStarted.Lazily] reasoning.
            .stateIn(scope, SharingStarted.Lazily, OngoingActivityChipModel.Inactive())

    private val chipTransitionHelper = ChipTransitionHelper(scope)

    override val chip: StateFlow<OngoingActivityChipModel> =
        chipTransitionHelper.createChipFlow(chipWithConsistentTimer)

    private fun createDelegate(
        context: Context,
        recordedTask: ActivityManager.RunningTaskInfo?,
    ): EndScreenRecordingDialogDelegate {
        return EndScreenRecordingDialogDelegate(
            endMediaProjectionDialogHelper,
            context,
            stopAction = this::stopRecordingFromDialog,
            recordedTask,
        )
    }

    private fun stopRecordingFromDialog() {
        logger.log(TAG, LogLevel.INFO, {}, { "Stop recording requested from dialog" })
        chipTransitionHelper.onActivityStoppedFromDialog()
        shareToAppChipViewModel.onRecordingStoppedFromDialog()
        interactor.stopRecording()
    }

    private fun showScreenRecordingToolbar() {
        activityStarter.executeRunnableDismissingKeyguard(
            { screenCaptureUiInteractor.show(ScreenCaptureUiParameters.Record()) },
            /* cancelAction= */ null,
            /* dismissShade = */ true,
            /* afterKeyguardGone= */ true,
            /* deferred= */ false,
        )
    }

    private fun ScreenRecordChipModel.Starting.toOngoingActivityChipModel():
        OngoingActivityChipModel.Active {
        return OngoingActivityChipModel.Active(
            key = KEY,
            notificationKey = null, // Not tied to a notification
            isImportantForPrivacy = isPrivacySensitive,
            content =
                OngoingActivityChipModel.Content.Countdown(
                    secondsUntilStarted = millisUntilStarted.toCountdownSeconds()
                ),
            colors = ColorsModel.Red,
            instanceId = instanceId,
            icon =
                if (StatusBarHeadline.isEnabled) {
                    OngoingActivityChipModel.ChipIcon.SingleColorIcon(
                        Icon.Resource(
                            ICON,
                            ContentDescription.Resource(R.string.screenrecord_ongoing_screen_only),
                        )
                    )
                } else {
                    null
                },
            clickBehavior = OngoingActivityChipModel.ClickBehavior.None,
            expandable =
                if (StatusBarHeadline.isEnabled) {
                    expandable
                } else {
                    null
                },
        )
    }

    private fun ScreenRecordChipModel.Recording.toOngoingActivityChipModel():
        OngoingActivityChipModel.Active {
        return OngoingActivityChipModel.Active(
            key = KEY,
            notificationKey = null, // Not tied to a notification
            isImportantForPrivacy = isPrivacySensitive,
            icon =
                OngoingActivityChipModel.ChipIcon.SingleColorIcon(
                    Icon.Resource(
                        ICON,
                        ContentDescription.Resource(R.string.screenrecord_ongoing_screen_only),
                    )
                ),
            content =
                OngoingActivityChipModel.Content.Timer(
                    value =
                        Chronometer.Running(
                            EventTime.ElapsedRealtime(systemClock.elapsedRealtime())
                        ),
                    timeSource = systemClock,
                ),
            colors = ColorsModel.Red,
            clickBehavior =
                OngoingActivityChipModel.ClickBehavior.ExpandAction(
                    if (screenCaptureRecordFeaturesInteractor.shouldShowNewRecordingToolbar) {
                        { showScreenRecordingToolbar() }
                    } else {
                        createDialogLaunchOnClickCallback(
                            dialogDelegateCreator = { context ->
                                createDelegate(context, recordedTask)
                            },
                            dialogTransitionAnimator = dialogTransitionAnimator,
                            DIALOG_CUJ,
                            key = KEY,
                            instanceId = instanceId,
                            uiEventLogger = uiEventLogger,
                            logger = logger,
                            tag = TAG,
                        )
                    }
                ),
            expandable =
                if (StatusBarHeadline.isEnabled) {
                    expandable
                } else {
                    null
                },
            instanceId = instanceId,
        )
    }

    companion object {
        const val KEY = "ScreenRecord"
        @DrawableRes val ICON = R.drawable.ic_screenrecord
        private val DIALOG_CUJ =
            DialogCuj(Cuj.CUJ_STATUS_BAR_LAUNCH_DIALOG_FROM_CHIP, tag = "Screen record")
        private val TAG = "ScreenRecordVM".pad()
    }
}
