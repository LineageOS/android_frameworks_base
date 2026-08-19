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

package com.android.systemui.screenshot

import android.content.applicationContext
import android.content.packageManager
import com.android.internal.logging.uiEventLogger
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.screencapture.record.smallscreen.ui.postRecordSnackbarDialogs
import com.android.systemui.screencapture.ui.confirmDeletionDialogsFactory

val Kosmos.defaultScreenshotActionsFactory by Kosmos.Fixture {
    object : DefaultScreenshotActions.Factory {
        override fun create(
            actionExecutor: ActionExecutor,
            request: ScreenshotData,
            defer: (suspend (ScreenshotSavedResult) -> Unit) -> Unit,
        ): DefaultScreenshotActions {
            return DefaultScreenshotActions(
                context = applicationContext,
                packageManager = packageManager,
                screenshotLogger = ScreenshotLogger(uiEventLogger),
                actionIntentCreator = actionIntentCreator,
                confirmDeletionDialogsFactory = confirmDeletionDialogsFactory,
                postRecordSnackbarDialogs = postRecordSnackbarDialogs,
                displayRepository = displayRepository,
                actionExecutor = actionExecutor,
                request = request,
                defer = defer,
            )
        }
    }
}
