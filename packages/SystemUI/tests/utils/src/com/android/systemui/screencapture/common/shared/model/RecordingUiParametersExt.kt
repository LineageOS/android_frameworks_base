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
package com.android.systemui.screencapture.common.shared.model

import android.net.Uri
import com.android.systemui.screencapture.record.control.shared.model.BooleanSetting
import com.android.systemui.screencapture.record.control.shared.model.CallerParameters
import com.android.systemui.screencapture.record.control.shared.model.RecordingTarget
import com.android.systemui.screencapture.record.control.shared.model.RecordingUiParameters

fun recordingUiParameters(
    selfie: BooleanSetting = booleanSetting(),
    markup: BooleanSetting = booleanSetting(),
    touches: BooleanSetting = booleanSetting(),
    micAudio: BooleanSetting = booleanSetting(),
    deviceAudio: BooleanSetting = booleanSetting(),
    lowQuality: BooleanSetting = booleanSetting(),
    longerDuration: BooleanSetting = booleanSetting(),
    hevc: BooleanSetting = booleanSetting(),
    isScreenshotAllowed: Boolean = true,
    shouldShowPostRecording: Boolean = true,
    recordingTargets: Set<Int> = setOf(RecordingTarget.ENTIRE_SCREEN, RecordingTarget.SINGLE_APP),
    @RecordingTarget defaultRecordingTarget: Int? = null,
    caller: CallerParameters? = null,
    outputUri: Uri? = null,
): RecordingUiParameters =
    RecordingUiParameters(
        /* selfie= */ selfie,
        /* markup= */ markup,
        /* touches= */ touches,
        /* micAudio= */ micAudio,
        /* deviceAudio= */ deviceAudio,
        /* lowQuality= */ lowQuality,
        /* longerDuration= */ longerDuration,
        /* hevc= */ hevc,
        /* isScreenshotAllowed= */ isScreenshotAllowed,
        /* shouldShowPostRecording= */ shouldShowPostRecording,
        /* recordingTargets= */ recordingTargets,
        /* defaultRecordingTarget= */ defaultRecordingTarget,
        /* caller= */ caller,
        /* outputUri= */ outputUri,
    )
