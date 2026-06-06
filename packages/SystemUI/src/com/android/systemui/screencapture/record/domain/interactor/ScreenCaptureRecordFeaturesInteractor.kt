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

package com.android.systemui.screencapture.record.domain.interactor

import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.screencapture.data.repository.ScreenCaptureDeviceStateRepository
import javax.inject.Inject

@SysUISingleton
class ScreenCaptureRecordFeaturesInteractor
@Inject
constructor(private val screenCaptureDeviceStateRepository: ScreenCaptureDeviceStateRepository) {

    private val isLargeScreen: Boolean
        get() = screenCaptureDeviceStateRepository.isLargeScreen.value

    val isSmallScreenRecordingEnabled: Boolean
        get() = Flags.newScreenRecordToolbar() && !isLargeScreen

    val isScreenReactionsEduEnabled: Boolean = Flags.screenReactionsNewEdu()

    fun isLargeScreenRecordingEnabled(isLargeScreen: Boolean): Boolean =
        Flags.largeScreenScreencapture() && isLargeScreen && Flags.largeScreenRecording()

    val isLargeScreenRecordingEnabled: Boolean
        get() = isLargeScreenRecordingEnabled(isLargeScreen)

    val isLargeScreenScreencaptureEnabled: Boolean
        get() = Flags.largeScreenScreencapture() && isLargeScreen

    val shouldShowNewRecordingToolbar: Boolean
        get() = isSmallScreenRecordingEnabled || isLargeScreenRecordingEnabled

    val isMarkupAvailable: Boolean
        get() = Flags.newScreenRecordToolbarMarkup() && isScreenReactionsEduEnabled

    val isSelfieAvailable: Boolean
        get() = Flags.newScreenRecordToolbarSelfie()
}
