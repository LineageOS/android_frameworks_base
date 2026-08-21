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
package com.android.systemui.screencapture.record.domain.interactor

import android.content.Context
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.data.repository.ScreenCaptureLabelRepository
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.withContext

@ScreenCaptureUiScope
class WarningMessageInteractor
@Inject
constructor(
    @param:Application private val context: Context,
    @param:Background private val backgroundCoroutineContext: CoroutineContext,
    private val screenCaptureLabelRepository: ScreenCaptureLabelRepository,
    @param:ScreenCapture private val parameters: ScreenCaptureUiParameters.Record,
) {

    /**
     * @return the best guess what the message should be without resolving callers application name
     *   from the [ScreenCaptureUiParameters.Record]. This is useful for the initial state while
     *   waiting for [getMessage] to get a fully resolved message.
     */
    fun getInitialMessage(isEntireScreen: Boolean): String = getWarningMessage(isEntireScreen)

    suspend fun getMessage(isEntireScreen: Boolean): String {
        val appLabel: String? =
            parameters.recordingUiParameters.caller?.run {
                withContext(backgroundCoroutineContext) {
                    screenCaptureLabelRepository
                        .loadLabel(component = callingComponent, userId = callingUserId)
                        .getOrNull()
                        ?.toString()
                }
            }
        return when {
            appLabel == null -> getWarningMessage(isEntireScreen)
            parameters.recordingUiParameters.outputUri == null ->
                getWarningMessage(isEntireScreen, appLabel)
            else -> getWarningMessageWithUri(isEntireScreen, appLabel)
        }
    }

    private fun getWarningMessage(isEntireScreen: Boolean): String {
        return if (isEntireScreen) {
            context.getString(R.string.screenrecord_permission_dialog_warning_entire_screen)
        } else {
            context.getString(R.string.screenrecord_permission_dialog_warning_single_app)
        }
    }

    private fun getWarningMessage(isEntireScreen: Boolean, appLabel: String): String {
        return if (isEntireScreen) {
            context.getString(
                R.string.screenrecord_permission_dialog_warning_entire_screen_with_app,
                appLabel,
            )
        } else {
            context.getString(
                R.string.screenrecord_permission_dialog_warning_single_app_with_app,
                appLabel,
            )
        }
    }

    private fun getWarningMessageWithUri(isEntireScreen: Boolean, appLabel: String): String {
        return if (isEntireScreen) {
            context.getString(
                R.string.screenrecord_permission_dialog_warning_entire_screen_with_app_and_uri,
                appLabel,
                appLabel,
            )
        } else {
            context.getString(
                R.string.screenrecord_permission_dialog_warning_single_app_with_app_and_uri,
                appLabel,
                appLabel,
            )
        }
    }
}
