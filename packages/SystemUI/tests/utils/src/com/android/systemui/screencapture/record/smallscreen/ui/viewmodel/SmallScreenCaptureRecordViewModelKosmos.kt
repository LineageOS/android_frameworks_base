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

package com.android.systemui.screencapture.record.smallscreen.ui.viewmodel

import com.android.internal.logging.uiEventLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundCoroutineContext
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureMarkupInteractor
import com.android.systemui.screencapture.common.ui.viewmodel.drawableLoaderViewModel
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.screenCaptureCameraTooltipsInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.screenCaptureCameraTransformationInteractor
import com.android.systemui.screencapture.record.camera.domain.interactor.screenRecordCameraInteractor
import com.android.systemui.screencapture.record.domain.interactor.screenCaptureRecordFeaturesInteractor
import com.android.systemui.screencapture.record.smallscreen.domain.interactor.recordDetailsStateInteractor
import com.android.systemui.screencapture.record.smallscreen.domain.interactor.recordDetailsTargetInteractor
import com.android.systemui.screencapture.record.smallscreen.shared.model.Details
import com.android.systemui.screencapture.record.ui.viewmodel.screenCaptureRecordParametersViewModelFactory
import com.android.systemui.screenrecord.domain.interactor.screenRecordingServiceInteractor
import com.android.systemui.shared.system.activityManagerWrapper

fun Kosmos.smallScreenCaptureRecordViewModelFactory(
    defaultDetailsPopupType: Details
): SmallScreenCaptureRecordViewModel.Factory =
    object : SmallScreenCaptureRecordViewModel.Factory {
        override fun create(): SmallScreenCaptureRecordViewModel =
            SmallScreenCaptureRecordViewModel(
                bgContext = backgroundCoroutineContext,
                screenRecordingServiceInteractor = screenRecordingServiceInteractor,
                screenCaptureUiInteractor = screenCaptureUiInteractor,
                markupInteractor = screenCaptureMarkupInteractor,
                activityManager = activityManagerWrapper,
                recordDetailsAppSelectorViewModelFactory = recordDetailsAppSelectorViewModelFactory,
                screenCaptureRecordParametersViewModelFactory =
                    screenCaptureRecordParametersViewModelFactory,
                recordDetailsTargetViewModelFactory = recordDetailsTargetViewModelFactory,
                recordDetailsColorPickerViewModelFactory = recordDetailsColorPickerViewModelFactory,
                drawableLoaderViewModel = drawableLoaderViewModel,
                screenCaptureRecordFeaturesInteractor = screenCaptureRecordFeaturesInteractor,
                recordDetailsTargetInteractor = recordDetailsTargetInteractor,
                recordDetailsStateInteractor = recordDetailsStateInteractor,
                screenCaptureCameraTransformationInteractor =
                    screenCaptureCameraTransformationInteractor,
                screenRecordCameraInteractor = screenRecordCameraInteractor,
                cameraTooltipsInteractor = screenCaptureCameraTooltipsInteractor,
                uiEventLogger = uiEventLogger,
                defaultDetailsPopupType = defaultDetailsPopupType,
            )
    }

var Kosmos.smallScreenCaptureRecordViewModelFactory by
    Kosmos.Fixture { smallScreenCaptureRecordViewModelFactory(Details.Invisible) }
