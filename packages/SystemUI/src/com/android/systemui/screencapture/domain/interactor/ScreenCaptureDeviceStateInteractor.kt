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

package com.android.systemui.screencapture.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.screencapture.data.repository.ScreenCaptureDeviceStateRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/**
 * Foundational interactor for checking device-level feature support within the screen capture
 * domain.
 */
@SysUISingleton
class ScreenCaptureDeviceStateInteractor
@Inject
constructor(private val repository: ScreenCaptureDeviceStateRepository) {

    /** Emits `true` if the device is currently in a large-screen configuration. */
    val isLargeScreen: StateFlow<Boolean> = repository.isLargeScreen

    /**
     * Emits `true` if the device is considered a small screen for screen capture purposes and the
     * new screen capture UI should be displayed.
     */
    val isNewSmallScreenSharingEnabled: StateFlow<Boolean> =
        repository.isNewSmallScreenSharingEnabled
}
