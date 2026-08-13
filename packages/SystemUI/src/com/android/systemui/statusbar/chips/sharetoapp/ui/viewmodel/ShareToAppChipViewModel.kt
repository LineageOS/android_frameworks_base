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

package com.android.systemui.statusbar.chips.sharetoapp.ui.viewmodel

import android.content.Context
import androidx.annotation.DrawableRes
import com.android.internal.jank.Cuj
import com.android.systemui.CoreStartable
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
import com.android.systemui.res.R
import com.android.systemui.statusbar.chips.StatusBarChipLogTags.pad
import com.android.systemui.statusbar.chips.StatusBarChipsLog
import com.android.systemui.statusbar.chips.mediaprojection.domain.interactor.MediaProjectionChipInteractor
import com.android.systemui.statusbar.chips.mediaprojection.domain.model.MediaProjectionStopDialogModel
import com.android.systemui.statusbar.chips.mediaprojection.domain.model.ProjectionChipModel
import com.android.systemui.statusbar.chips.mediaprojection.ui.view.EndMediaProjectionDialogHelper
import com.android.systemui.statusbar.chips.sharetoapp.ui.view.EndGenericShareToAppDialogDelegate
import com.android.systemui.statusbar.chips.sharetoapp.ui.view.EndShareScreenToAppDialogDelegate
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.viewmodel.ChipTransitionHelper
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipViewModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipViewModel.Companion.createDialogLaunchOnClickCallback
import com.android.systemui.statusbar.chips.uievents.StatusBarChipsUiEventLogger
import com.android.systemui.util.kotlin.sample
import com.android.systemui.util.time.SystemClock
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * View model for the share-to-app chip, shown when sharing your phone screen content to another app
 * on the same device. (Triggered from within each individual app.)
 */
@SysUISingleton
class ShareToAppChipViewModel
@Inject
constructor(
    @Application private val scope: CoroutineScope,
    private val context: Context,
    private val mediaProjectionChipInteractor: MediaProjectionChipInteractor,
    private val systemClock: SystemClock,
    private val endMediaProjectionDialogHelper: EndMediaProjectionDialogHelper,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    @StatusBarChipsLog private val logger: LogBuffer,
    private val uiEventLogger: StatusBarChipsUiEventLogger,
) : OngoingActivityChipViewModel, CoreStartable {
    // There can only be 1 active cast-to-other-device chip at a time, so we can re-use the ID.
    private val instanceId = uiEventLogger.createNewInstanceId()

    /** The cross-container animation coordinator for the chip. */
    private val expandable = Expandable.empty()

    private val _stopDialogToShow: MutableStateFlow<MediaProjectionStopDialogModel> =
        MutableStateFlow(MediaProjectionStopDialogModel.Hidden)

    /**
     * Represents the current state of the media projection stop dialog. Emits
     * [MediaProjectionStopDialogModel.Shown] when the dialog should be displayed, and
     * [MediaProjectionStopDialogModel.Hidden] when it is dismissed.
     */
    val stopDialogToShow: StateFlow<MediaProjectionStopDialogModel> =
        _stopDialogToShow.asStateFlow()

    /**
     * Emits a [MediaProjectionStopDialogModel] based on the current projection state when a
     * projectionStartedDuringCallAndActivePostCallEvent event is emitted. If projecting, determines
     * the appropriate dialog type to show. Otherwise, emits a hidden dialog state.
     */
    private val stopDialogDueToCallEndedState: StateFlow<MediaProjectionStopDialogModel> =
        mediaProjectionChipInteractor.projectionStartedDuringCallAndActivePostCallEvent
            .sample(mediaProjectionChipInteractor.projection) { _, currentProjection ->
                when (currentProjection) {
                    is ProjectionChipModel.NotProjecting -> MediaProjectionStopDialogModel.Hidden
                    is ProjectionChipModel.Projecting -> {
                        when (currentProjection.receiver) {
                            ProjectionChipModel.Receiver.ShareToApp -> {
                                when (currentProjection.contentType) {
                                    ProjectionChipModel.ContentType.Screen ->
                                        createShareScreenToAppStopDialog(currentProjection)
                                    ProjectionChipModel.ContentType.Audio ->
                                        createGenericShareScreenToAppStopDialog(currentProjection)
                                }
                            }
                            ProjectionChipModel.Receiver.CastToOtherDevice ->
                                MediaProjectionStopDialogModel.Hidden
                        }
                    }
                }
            }
            .stateIn(scope, SharingStarted.WhileSubscribed(), MediaProjectionStopDialogModel.Hidden)

    /**
     * Initializes background flow collector during SysUI startup for events determining the
     * visibility of media projection stop dialogs.
     */
    override fun start() {
        if (com.android.media.projection.flags.Flags.showStopDialogPostCallEnd()) {
            scope.launch {
                stopDialogDueToCallEndedState.collect { event -> _stopDialogToShow.value = event }
            }
        }
    }

    private val internalChip =
        mediaProjectionChipInteractor.projection
            .map { projectionModel ->
                when (projectionModel) {
                    is ProjectionChipModel.NotProjecting -> OngoingActivityChipModel.Inactive()
                    is ProjectionChipModel.Projecting -> {
                        when (projectionModel.receiver) {
                            ProjectionChipModel.Receiver.ShareToApp -> {
                                when (projectionModel.contentType) {
                                    ProjectionChipModel.ContentType.Screen ->
                                        createShareScreenToAppChip(projectionModel)
                                    ProjectionChipModel.ContentType.Audio ->
                                        createIconOnlyShareToAppChip(projectionModel)
                                }
                            }
                            ProjectionChipModel.Receiver.CastToOtherDevice ->
                                OngoingActivityChipModel.Inactive()
                        }
                    }
                }
            }
            // See b/347726238 for [SharingStarted.Lazily] reasoning.
            .stateIn(scope, SharingStarted.Lazily, OngoingActivityChipModel.Inactive())

    private val chipTransitionHelper = ChipTransitionHelper(scope)

    override val chip: StateFlow<OngoingActivityChipModel> =
        if (context.resources.getBoolean(R.bool.config_largeScreenPrivacyIndicator)) {
            // The share-to-app chip is not used on large screens, as the privacy indicator is
            // handled by the large screen-specific privacy chip defined at
            // [ShareScreenPrivacyIndicatorViewModel].
            MutableStateFlow(OngoingActivityChipModel.Inactive()).asStateFlow()
        } else {
            combine(chipTransitionHelper.createChipFlow(internalChip), stopDialogToShow) {
                    currentChip,
                    stopDialog ->
                    if (
                        com.android.media.projection.flags.Flags.showStopDialogPostCallEnd() &&
                            stopDialog is MediaProjectionStopDialogModel.Shown
                    ) {
                        logger.log(
                            TAG,
                            LogLevel.INFO,
                            {},
                            { "Hiding the chip as stop dialog is being shown" },
                        )
                        OngoingActivityChipModel.Inactive()
                    } else {
                        currentChip
                    }
                }
                .stateIn(
                    scope,
                    SharingStarted.WhileSubscribed(),
                    OngoingActivityChipModel.Inactive(),
                )
        }

    /**
     * Notifies this class that the user just stopped a screen recording from the dialog that's
     * shown when you tap the recording chip.
     */
    fun onRecordingStoppedFromDialog() {
        // When a screen recording is active, share-to-app is also active (screen recording is just
        // a special case of share-to-app, where the specific app receiving the share is System UI).
        // When a screen recording is stopped, we immediately hide the screen recording chip in
        // [com.android.systemui.statusbar.chips.screenrecord.ui.viewmodel.ScreenRecordChipViewModel].
        // We *also* need to immediately hide the share-to-app chip so it doesn't briefly show.
        // See b/350891338.
        chipTransitionHelper.onActivityStoppedFromDialog()
    }

    /** Called when the stop dialog is dismissed or cancelled. */
    private fun onStopDialogDismissed() {
        logger.log(TAG, LogLevel.INFO, {}, { "The media projection stop dialog was dismissed" })
        _stopDialogToShow.value = MediaProjectionStopDialogModel.Hidden
    }

    /** Stops the currently active projection. */
    private fun stopProjectingFromDialog() {
        logger.log(TAG, LogLevel.INFO, {}, { "Stop sharing requested from dialog" })
        chipTransitionHelper.onActivityStoppedFromDialog()
        mediaProjectionChipInteractor.stopProjecting()
    }

    private fun createShareScreenToAppStopDialog(
        projectionModel: ProjectionChipModel.Projecting
    ): MediaProjectionStopDialogModel {
        val dialogDelegate = createShareScreenToAppDialogDelegate(context, projectionModel)
        return MediaProjectionStopDialogModel.Shown(
            dialogDelegate,
            onDismissAction = ::onStopDialogDismissed,
        )
    }

    private fun createGenericShareScreenToAppStopDialog(
        projectionModel: ProjectionChipModel.Projecting
    ): MediaProjectionStopDialogModel {
        val dialogDelegate = createGenericShareToAppDialogDelegate(context, projectionModel)
        return MediaProjectionStopDialogModel.Shown(
            dialogDelegate,
            onDismissAction = ::onStopDialogDismissed,
        )
    }

    private fun createShareScreenToAppChip(
        state: ProjectionChipModel.Projecting
    ): OngoingActivityChipModel.Active {
        return OngoingActivityChipModel.Active(
            key = KEY,
            notificationKey = null, // Not tied to a notification
            isImportantForPrivacy = state.isPrivacySensitive,
            icon =
                OngoingActivityChipModel.ChipIcon.SingleColorIcon(
                    Icon.Resource(
                        SHARE_TO_APP_ICON,
                        ContentDescription.Resource(R.string.share_to_app_chip_accessibility_label),
                    )
                ),
            content =
                OngoingActivityChipModel.Content.Timer(
                    // TODO(b/332662551): Maybe use a MediaProjection API to fetch this time.
                    value =
                        Chronometer.Running(
                            EventTime.ElapsedRealtime(systemClock.elapsedRealtime())
                        ),
                    timeSource = systemClock,
                ),
            colors = ColorsModel.Red,
            clickBehavior =
                OngoingActivityChipModel.ClickBehavior.ExpandAction(
                    onClick =
                        createDialogLaunchOnClickCallback(
                            { context -> createShareScreenToAppDialogDelegate(context, state) },
                            dialogTransitionAnimator,
                            DIALOG_CUJ,
                            key = KEY,
                            instanceId = instanceId,
                            uiEventLogger = uiEventLogger,
                            logger = logger,
                            tag = TAG,
                        )
                ),
            managingPackageName = state.projectionState.hostPackage,
            expandable =
                if (StatusBarHeadline.isEnabled) {
                    expandable
                } else {
                    null
                },
            instanceId = instanceId,
        )
    }

    private fun createIconOnlyShareToAppChip(
        state: ProjectionChipModel.Projecting
    ): OngoingActivityChipModel.Active {
        return OngoingActivityChipModel.Active(
            key = KEY,
            notificationKey = null, // Not tied to a notification
            isImportantForPrivacy = state.isPrivacySensitive,
            icon =
                OngoingActivityChipModel.ChipIcon.SingleColorIcon(
                    Icon.Resource(
                        SHARE_TO_APP_ICON,
                        ContentDescription.Resource(
                            R.string.share_to_app_chip_accessibility_label_generic
                        ),
                    )
                ),
            content = OngoingActivityChipModel.Content.IconOnly,
            colors = ColorsModel.Red,
            clickBehavior =
                OngoingActivityChipModel.ClickBehavior.ExpandAction(
                    createDialogLaunchOnClickCallback(
                        { context -> createGenericShareToAppDialogDelegate(context, state) },
                        dialogTransitionAnimator,
                        DIALOG_CUJ_AUDIO_ONLY,
                        key = KEY,
                        instanceId = instanceId,
                        uiEventLogger = uiEventLogger,
                        logger = logger,
                        tag = TAG,
                    )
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

    private fun createShareScreenToAppDialogDelegate(
        context: Context,
        state: ProjectionChipModel.Projecting,
    ) =
        EndShareScreenToAppDialogDelegate(
            endMediaProjectionDialogHelper,
            context,
            stopAction = this::stopProjectingFromDialog,
            state,
        )

    private fun createGenericShareToAppDialogDelegate(
        context: Context,
        state: ProjectionChipModel.Projecting,
    ) =
        EndGenericShareToAppDialogDelegate(
            endMediaProjectionDialogHelper,
            context,
            stopAction = this::stopProjectingFromDialog,
            state,
        )

    companion object {
        const val KEY = "ShareToApp"
        @DrawableRes val SHARE_TO_APP_ICON = R.drawable.ic_present_to_all
        private val DIALOG_CUJ =
            DialogCuj(Cuj.CUJ_STATUS_BAR_LAUNCH_DIALOG_FROM_CHIP, tag = "Share to app")
        private val DIALOG_CUJ_AUDIO_ONLY =
            DialogCuj(Cuj.CUJ_STATUS_BAR_LAUNCH_DIALOG_FROM_CHIP, tag = "Share to app audio only")
        private val TAG = "ShareToAppVM".pad()
    }
}
