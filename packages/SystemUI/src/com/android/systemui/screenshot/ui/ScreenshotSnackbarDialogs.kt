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

package com.android.systemui.screenshot.ui

import android.content.Context
import android.view.Display
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.ScreenCaptureSnackbarDialogFactory
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureSnackbarVisuals
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import javax.inject.Inject

class ScreenshotSnackbarDialogs
@Inject
constructor(
    @Application private val context: Context,
    private val screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    private val snackbarDialogFactory: ScreenCaptureSnackbarDialogFactory,
) {

    fun showScreenshotCopied(display: Display? = null) {
        snackbarDialogFactory.show(
            display = display,
            visuals =
                ScreenCaptureSnackbarVisuals(
                    message = context.getString(R.string.screenshot_copied_label)
                ),
            isLargeScreen = screenCaptureRecordFeaturesInteractor.isLargeScreenScreencaptureEnabled,
        )
    }
}
