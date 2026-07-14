/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.screenrecord.ui.viewmodel

import android.media.projection.StopReason
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import com.android.internal.logging.UiEventLogger
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.shared.model.ScreenRecordEvent
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.screenrecord.shared.model.ScreenRecordingStatus
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.quickactions.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.shared.model.PopupChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipViewModel
import com.android.systemui.util.time.SystemClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** ViewModel used to display screen recording chip in the status bar. */
class LargeScreenRecordingChipViewModel
@AssistedInject
constructor(
    @Assisted private val displayId: Int,
    private val screenRecordingServiceInteractor: ScreenRecordingServiceInteractor,
    private val popupViewModelFactory: LargeScreenStopRecordingPopupViewModel.Factory,
    private val systemClock: SystemClock,
    private val uiEventLogger: UiEventLogger,
) : QuickActionChipViewModel, HydratedActivatable() {

    // A flow that emits a long (count down or timer base time) according to the recording status
    private val timerContent: Flow<Long?> =
        screenRecordingServiceInteractor.status.map { status ->
            when (status) {
                is ScreenRecordingStatus.Starting -> status.untilStarted.inWholeSeconds
                is ScreenRecordingStatus.Started -> systemClock.elapsedRealtime()
                else -> null
            }
        }

    override val chip: QuickActionChipModel by
        combine(screenRecordingServiceInteractor.status, timerContent) { status, timeValue ->
                val recordingDisplayId =
                    when (status) {
                        is ScreenRecordingStatus.Starting -> status.parameters.displayId
                        is ScreenRecordingStatus.Started -> status.parameters.displayId
                        else -> null
                    }

                if (recordingDisplayId == displayId) {
                    toPopupChipModel(status, timeValue)
                } else {
                    QuickActionChipModel.Hidden(QuickActionChipId.ScreenRecording)
                }
            }
            .hydratedStateOf(
                traceName = "chip",
                initialValue = QuickActionChipModel.Hidden(QuickActionChipId.ScreenRecording),
            )

    private fun toPopupChipModel(
        status: ScreenRecordingStatus,
        timeValue: Long?,
    ): QuickActionChipModel {
        return when (status) {
            is ScreenRecordingStatus.Starting -> {
                QuickActionChipModel.PopupChip(
                    chipId = QuickActionChipId.ScreenRecording,
                    icons = emptyList(),
                    chipContent =
                        PopupChipContent.Text(
                            text = (timeValue ?: 0L).toString(),
                            useTabularDigits = true,
                        ),
                    colors = ChipColors.AvControlsTheme,
                    contentDescription =
                        ContentDescription.Resource(R.string.screenrecord_start_description),
                    popupViewModelFactory = popupViewModelFactory,
                    startPadding = 12.dp,
                    endPadding = 12.dp,
                )
            }
            is ScreenRecordingStatus.Started -> {
                QuickActionChipModel.PopupChip(
                    chipId = QuickActionChipId.ScreenRecording,
                    icons =
                        listOf(
                            ChipIcon(
                                Icon.Resource(R.drawable.ic_screenrecord, null),
                                onClick = {
                                    uiEventLogger.log(
                                        ScreenRecordEvent
                                            .SCREEN_CAPTURE_LARGE_SCREEN_STOP_RECORDING_FROM_CHIP
                                    )
                                    screenRecordingServiceInteractor.stopRecording(
                                        StopReason.STOP_PRIVACY_CHIP
                                    )
                                },
                            )
                        ),
                    chipContent =
                        PopupChipContent.Timer(
                            chronometer =
                                Chronometer.Running(
                                    eventTime =
                                        EventTime.ElapsedRealtime(
                                            timeValue ?: systemClock.elapsedRealtime()
                                        )
                                ),
                            timeSource = systemClock,
                        ),
                    colors = ChipColors.AvControlsTheme,
                    contentDescription =
                        ContentDescription.Resource(R.string.screenrecord_ongoing_screen_only),
                    popupViewModelFactory = popupViewModelFactory,
                )
            }
            else -> {
                QuickActionChipModel.Hidden(QuickActionChipId.ScreenRecording)
            }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(displayId: Int): LargeScreenRecordingChipViewModel
    }
}
