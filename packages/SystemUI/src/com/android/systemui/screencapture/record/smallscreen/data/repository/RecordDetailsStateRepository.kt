/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.record.smallscreen.data.repository

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.record.smallscreen.shared.model.Details
import com.android.systemui.screencapture.record.smallscreen.shared.model.Palette
import com.android.systemui.screencapture.record.smallscreen.shared.model.ScreenRecordingUiState
import com.android.systemui.screenrecord.data.repository.ScreenRecordingServiceRepository
import javax.inject.Inject

@ScreenCaptureUiScope
class RecordDetailsStateRepository
@Inject
constructor(screenRecordingServiceRepository: ScreenRecordingServiceRepository) {

    var state: ScreenRecordingUiState by
        mutableStateOf(
            ScreenRecordingUiState(
                palette = Palette.Invisible,
                details =
                    if (screenRecordingServiceRepository.status.value.isRecording) {
                        Details.Invisible
                    } else {
                        Details.Settings
                    },
            )
        )
}
