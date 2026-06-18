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

package com.android.systemui.screencapture.record.camera.ui.viewmodel

import com.android.internal.logging.uiEventLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.screencapture.record.camera.domain.interactor.screenCaptureCameraTooltipsInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.screenCaptureCameraTransformationInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.screenRecordCameraInteractor
import com.android.systemui.screenrecord.domain.interactor.screenRecordingServiceInteractor

val Kosmos.screenCaptureCameraTransformationViewModel: ScreenCaptureCameraTransformationViewModel by
    Kosmos.Fixture { screenCaptureCameraTransformationViewModelFactory.create() }

val Kosmos.screenCaptureCameraTransformationViewModelFactory:
    ScreenCaptureCameraTransformationViewModel.Factory by
    Kosmos.Fixture {
        object : ScreenCaptureCameraTransformationViewModel.Factory {
            override fun create(): ScreenCaptureCameraTransformationViewModel =
                ScreenCaptureCameraTransformationViewModel(
                    screenRecordingServiceInteractor = screenRecordingServiceInteractor,
                    cameraInteractor = screenRecordCameraInteractor,
                    transformationInteractor = screenCaptureCameraTransformationInteractor,
                    screenCaptureCameraTooltipsInteractor = screenCaptureCameraTooltipsInteractor,
                    uiEventLogger = uiEventLogger,
                )
        }
    }
