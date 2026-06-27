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

package com.android.systemui.screencapture.ui

import android.content.applicationContext
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.screencapture.common.screenCaptureUiComponentBuilder
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.ui.viewmodel.legacyScreenCaptureUiDialogViewModelFactory
import com.android.systemui.screencapture.ui.viewmodel.screenCaptureUiDialogViewModelFactory
import com.android.systemui.screencapture.ui.viewmodel.screenCaptureUiViewModelFactory
import com.android.systemui.statusbar.phone.systemUIDialogFactory

var Kosmos.screenCaptureUiDialogFactory by
    Kosmos.Fixture {
        ScreenCaptureUiDialogFactory(
            appContext = applicationContext,
            legacyDialogViewModelFactory = legacyScreenCaptureUiDialogViewModelFactory,
            dialogViewModelFactory = screenCaptureUiDialogViewModelFactory,
            viewModelFactory = screenCaptureUiViewModelFactory,
            componentBuilders =
                ScreenCaptureType.entries.associateWith { screenCaptureUiComponentBuilder(it) },
            dialogFactory = systemUIDialogFactory,
        )
    }
