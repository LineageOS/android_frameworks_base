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

import android.view.Display
import com.android.internal.logging.uiEventLogger
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor
import com.android.systemui.screenrecord.domain.interactor.screenRecordingServiceInteractor
import com.android.systemui.util.time.fakeSystemClock

var Kosmos.largeScreenRecordingChipViewModel by Fixture {
    LargeScreenRecordingChipViewModel(
        displayId = Display.DEFAULT_DISPLAY,
        screenRecordingServiceInteractor = screenRecordingServiceInteractor,
        popupViewModelFactory = largeScreenStopRecordingPopupViewModelFactory,
        systemClock = fakeSystemClock,
        uiEventLogger = uiEventLogger,
    )
}

var Kosmos.largeScreenStopRecordingPopupViewModelFactory by Fixture {
    object : LargeScreenStopRecordingPopupViewModel.Factory {
        override fun create(): LargeScreenStopRecordingPopupViewModel {
            return LargeScreenStopRecordingPopupViewModel(
                screenRecordingServiceInteractor = screenRecordingServiceInteractor,
                screenCaptureUiInteractor = screenCaptureUiInteractor,
                uiEventLogger = uiEventLogger,
            )
        }
    }
}

var Kosmos.largeScreenRecordingChipViewModelFactory:
    LargeScreenRecordingChipViewModel.Factory by Fixture {
    object : LargeScreenRecordingChipViewModel.Factory {
        override fun create(displayId: Int): LargeScreenRecordingChipViewModel {
            return LargeScreenRecordingChipViewModel(
                displayId = displayId,
                screenRecordingServiceInteractor = screenRecordingServiceInteractor,
                popupViewModelFactory = largeScreenStopRecordingPopupViewModelFactory,
                systemClock = fakeSystemClock,
                uiEventLogger = uiEventLogger,
            )
        }
    }
}
