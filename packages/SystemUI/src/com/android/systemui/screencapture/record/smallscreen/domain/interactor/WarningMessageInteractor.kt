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
package com.android.systemui.screencapture.record.smallscreen.domain.interactor

import android.content.Context
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCapture
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.data.repository.ScreenCaptureLabelRepository
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsTargetModel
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

    suspend fun getMessage(target: RecordDetailsTargetModel): String {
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
            appLabel == null -> target.getWarningMessage()
            parameters.recordingUiParameters.outputUri == null -> target.getWarningMessage(appLabel)
            else -> target.getWarningMessageWithUri(appLabel)
        }
    }

    private fun RecordDetailsTargetModel.getWarningMessage(): String {
        return when (this) {
            is RecordDetailsTargetModel.EntireScreen ->
                context.getString(R.string.screenrecord_permission_dialog_warning_entire_screen)

            is RecordDetailsTargetModel.SingleApp ->
                context.getString(R.string.screenrecord_permission_dialog_warning_single_app)

            is RecordDetailsTargetModel.SingleAppNoRecents ->
                context.getString(R.string.screenrecord_permission_dialog_warning_single_app)
        }
    }

    private fun RecordDetailsTargetModel.getWarningMessage(appLabel: String): String {
        return when (this) {
            is RecordDetailsTargetModel.EntireScreen ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_entire_screen_with_app,
                    appLabel,
                )

            is RecordDetailsTargetModel.SingleApp ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app,
                    appLabel,
                )

            is RecordDetailsTargetModel.SingleAppNoRecents ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app,
                    appLabel,
                )
        }
    }

    private fun RecordDetailsTargetModel.getWarningMessageWithUri(appLabel: String): String {
        return when (this) {
            is RecordDetailsTargetModel.EntireScreen ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_entire_screen_with_app_and_uri,
                    appLabel,
                    appLabel,
                )

            is RecordDetailsTargetModel.SingleApp ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app_and_uri,
                    appLabel,
                    appLabel,
                )

            is RecordDetailsTargetModel.SingleAppNoRecents ->
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app_and_uri,
                    appLabel,
                    appLabel,
                )
        }
    }
}
