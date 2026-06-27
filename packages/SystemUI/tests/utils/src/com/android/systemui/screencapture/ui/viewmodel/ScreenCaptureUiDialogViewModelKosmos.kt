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

package com.android.systemui.screencapture.ui.viewmodel

import com.android.systemui.kosmos.Kosmos
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.domain.interactor.screenCaptureOverlayStateInteractor
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor

val Kosmos.legacyScreenCaptureUiDialogViewModelFactory by
    Kosmos.Fixture {
        object : LegacyScreenCaptureUiDialogViewModel.Factory {
            override fun create(): LegacyScreenCaptureUiDialogViewModel =
                LegacyScreenCaptureUiDialogViewModel(
                    interactor = screenCaptureUiInteractor,
                    overlayInteractor = screenCaptureOverlayStateInteractor,
                )
        }
    }

val Kosmos.screenCaptureUiDialogViewModelFactory by
    Kosmos.Fixture {
        object : ScreenCaptureUiDialogViewModelImpl.Factory {
            override fun create(type: ScreenCaptureType): ScreenCaptureUiDialogViewModelImpl =
                ScreenCaptureUiDialogViewModelImpl(
                    type = type,
                    interactor = screenCaptureUiInteractor,
                    overlayInteractor = screenCaptureOverlayStateInteractor,
                )
        }
    }

val Kosmos.screenCaptureUiDialogViewModel: ScreenCaptureUiDialogViewModel by
    Kosmos.Fixture { screenCaptureUiDialogViewModelFactory.create(ScreenCaptureType.RECORD) }
