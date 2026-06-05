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

package com.android.systemui.screencapture.record.smallscreen.ui

import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.view.Display
import com.android.internal.logging.UiEventLogger
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.ScreenCaptureSnackbarDialogFactory
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureSnackbarVisuals
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.screencapture.record.shared.model.ScreenRecordEvent
import com.android.systemui.screenrecord.notification.ScreenRecordingServiceNotificationInteractor
import javax.inject.Inject

class PostRecordSnackbarDialogs
@Inject
constructor(
    @Application private val context: Context,
    private val activityStarter: ActivityStarter,
    private val screenCaptureRecordFeaturesInteractor: ScreenCaptureRecordFeaturesInteractor,
    private val screenRecordingServiceNotificationInteractor:
        ScreenRecordingServiceNotificationInteractor,
    private val uiEventLogger: UiEventLogger,
    private val snackbarDialogFactory: ScreenCaptureSnackbarDialogFactory,
) {

    fun showVideoSaved() {
        snackbarDialogFactory.show(
            visuals =
                ScreenCaptureSnackbarVisuals(
                    iconRes = R.drawable.ic_sync_saved_locally,
                    message = context.getString(R.string.screen_record_video_saved),
                ),
            isLargeScreen = screenCaptureRecordFeaturesInteractor.isLargeScreenRecordingEnabled,
        )
    }

    fun showVideoDeleted(
        uri: Uri,
        notificationId: Int,
        display: Display? = null,
        thumbnail: Icon? = null,
    ) {
        snackbarDialogFactory.show(
            display = display,
            visuals =
                ScreenCaptureSnackbarVisuals(
                    iconRes = R.drawable.ic_screenshot_delete,
                    message = context.getString(R.string.screen_record_video_deleted),
                    actionLabel = context.getString(R.string.screen_record_undo),
                ),
            isLargeScreen = screenCaptureRecordFeaturesInteractor.isLargeScreenRecordingEnabled,
            onActionPerformed = {
                if (!screenCaptureRecordFeaturesInteractor.isLargeScreenRecordingEnabled) {
                    activityStarter.startActivity(
                        SmallScreenPostRecordingActivity.showRecording(
                            context = context,
                            videoUri = uri,
                            notificationId = notificationId,
                        ),
                        true,
                    )
                }
            },
            onDismissed = {
                context.contentResolver.delete(uri, null)
                screenRecordingServiceNotificationInteractor.cancel(notificationId)
                uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_DELETE)
            },
        )
    }

    fun showScreenshotDeleted(uri: Uri, display: Display? = null) {
        snackbarDialogFactory.show(
            display = display,
            visuals =
                ScreenCaptureSnackbarVisuals(
                    iconRes = R.drawable.ic_screenshot_delete,
                    message = context.getString(R.string.screenshot_deleted),
                    actionLabel = context.getString(R.string.screen_record_undo),
                ),
            isLargeScreen = screenCaptureRecordFeaturesInteractor.isLargeScreenRecordingEnabled,
            onActionPerformed = {
                // Do nothing, ActionHandler will prevent onDismissed from being called.
            },
            onDismissed = { context.contentResolver.delete(uri, null) },
        )
    }
}
