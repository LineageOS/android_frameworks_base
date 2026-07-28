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

package com.android.systemui.screencapture

import android.content.applicationContext
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.applicationCoroutineScope
import com.android.systemui.plugins.activityStarter
import com.android.systemui.screencapture.domain.interactor.screenCaptureComponentInteractor
import com.android.systemui.screencapture.domain.interactor.screenCaptureTargetDisplayInteractor
import com.android.systemui.screencapture.domain.interactor.screenCaptureTracingInteractor
import com.android.systemui.screencapture.domain.interactor.screenCaptureUiInteractor
import com.android.systemui.screencapture.record.domain.interactor.screenCaptureRecordFeaturesInteractor
import com.android.systemui.screencapture.ui.postRecordingShelfFactory
import com.android.systemui.screenrecord.domain.interactor.screenRecordingServiceInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor

val Kosmos.screenCaptureCoreStartable: ScreenCaptureCoreStartable by Kosmos.Fixture {
    ScreenCaptureCoreStartable(
        applicationCoroutineScope,
        applicationContext,
        screenCaptureComponentInteractor,
        screenCaptureUiInteractor,
        screenCaptureTargetDisplayInteractor,
        screenRecordingServiceInteractor,
        postRecordingShelfFactory,
        activityStarter,
        headsUpNotificationInteractor,
        screenCaptureRecordFeaturesInteractor,
        screenCaptureTracingInteractor,
        broadcastDispatcher,
        screenCaptureUiReceiver,
        displayRepository,
    )
}
