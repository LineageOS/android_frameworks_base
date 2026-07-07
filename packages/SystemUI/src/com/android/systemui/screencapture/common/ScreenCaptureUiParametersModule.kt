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
package com.android.systemui.screencapture.common

import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import dagger.Module
import dagger.Provides

@Module
interface ScreenCaptureUiParametersModule {

    companion object {
        @Provides
        @ScreenCapture
        fun provideScreenCaptureUiParametersRecord(
            @ScreenCapture params: ScreenCaptureUiParameters
        ): ScreenCaptureUiParameters.Record = params as ScreenCaptureUiParameters.Record

        @Provides
        @ScreenCapture
        fun provideScreenCaptureUiParametersCast(
            @ScreenCapture params: ScreenCaptureUiParameters
        ): ScreenCaptureUiParameters.Cast = params as ScreenCaptureUiParameters.Cast

        @Provides
        @ScreenCapture
        fun provideScreenCaptureUiParametersShareScreen(
            @ScreenCapture params: ScreenCaptureUiParameters
        ): ScreenCaptureUiParameters.ShareScreen = params as ScreenCaptureUiParameters.ShareScreen
    }
}
